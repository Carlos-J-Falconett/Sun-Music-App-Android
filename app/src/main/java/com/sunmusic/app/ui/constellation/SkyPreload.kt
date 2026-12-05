package com.sunmusic.app.ui.constellation

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The expensive, library-shaped part of the sky: computed once per library, off the main thread. Albums
 * and tracks are deliberately not kept here; the screen reads them live so likes and edits show at once.
 */
internal class SkyPrepared(val fingerprint: Long, val layout: SkyLayout)

/**
 * Gets the Constellation library ready before it is opened, so the Shelf tab shows the sky on its first
 * frame: the layout is computed (and kept) as soon as the library loads, the background is baked, and
 * every album's colour is sampled from a tiny thumbnail and remembered on disk across launches.
 */
internal object SkyPreload {
    private val mutex = Mutex()
    @Volatile private var prepared: SkyPrepared? = null

    private val _ready = MutableStateFlow<SkyPrepared?>(null)
    val ready: StateFlow<SkyPrepared?> = _ready.asStateFlow()

    /** Album primary colours by artwork key (ARGB), persisted in `files/sky_album_colors.json`. */
    private val colorByArtwork = ConcurrentHashMap<String, Int>()
    private val _colorsVersion = MutableStateFlow(0)
    val colorsVersion: StateFlow<Int> = _colorsVersion.asStateFlow()
    @Volatile private var colorsLoaded = false

    fun visibleArtists(artists: List<ArtistSummary>) = artists.filter { it.albums.isNotEmpty() }

    /** Cheap identity of everything the layout depends on (names, albums, song counts, years, added dates). */
    fun fingerprint(artists: List<ArtistSummary>): Long {
        var h = 1125899906842597L
        visibleArtists(artists).forEach { a ->
            h = 31 * h + a.name.hashCode()
            a.albums.forEach { al -> h = 31 * h + al.key.hashCode(); h = 31 * h + al.tracks.size; h = 31 * h + (al.year ?: 0); h = 31 * h + al.latestAddedAt.hashCode() }
        }
        return h
    }

    /** The prepared sky for exactly this library, if it is ready (usable on the first frame). */
    fun peek(artists: List<ArtistSummary>): SkyPrepared? {
        val p = prepared ?: return null
        return if (p.fingerprint == fingerprint(artists)) p else null
    }

    suspend fun loadSavedColors(context: Context) {
        if (colorsLoaded) return
        withContext(Dispatchers.IO) {
            if (colorsLoaded) return@withContext
            runCatching {
                val f = colorsFile(context)
                if (f.exists()) {
                    val o = JSONObject(f.readText())
                    o.keys().forEach { k -> colorByArtwork[k] = o.getInt(k) }
                }
            }
            colorsLoaded = true
            _colorsVersion.value++
        }
    }

    suspend fun prepare(context: Context, artists: List<ArtistSummary>, artworkCache: ArtworkCache): SkyPrepared {
        val list = visibleArtists(artists)
        val fp = fingerprint(artists)
        if (list.isEmpty()) {
            return SkyPrepared(fp, SkyLayout.EMPTY)
        }
        val result = withContext(Dispatchers.Default) {
            mutex.withLock {
                prepared?.takeIf { it.fingerprint == fp }?.let { return@withLock it }
                val layout = SkyLayoutEngine.compute(
                    list.map { a ->
                        SkyArtistInput(
                            id = SkyData.artistId(a.name),
                            name = a.name,
                            albums = a.albums.map { SkyAlbumInput(it.key, it.title, it.year, it.tracks.size, it.latestAddedAt) }
                        )
                    }
                )
                SkyPrepared(fp, layout).also { prepared = it }
            }
        }
        _ready.value = result
        // Bake the background and warm any unsampled album colors in parallel so neither blocks the other.
        coroutineScope {
            launch(Dispatchers.Default) { SkyBackground.bake(result.layout.worldWidth, result.layout.worldHeight) }
            launch { warmColors(context, list.flatMap { it.albums }, artworkCache) }
        }
        return result
    }

    fun colorFor(album: AlbumGroup): Color? = album.artworkKey?.let { colorByArtwork[it] }?.let { Color(it) }

    private fun colorsFile(context: Context) = File(context.applicationContext.filesDir, "sky_album_colors.json")

    // One sampler at a time: the sky is prepared from several places at startup, and parallel runs would
    // sample the same covers twice and write the colour file over each other.
    private val colorsMutex = Mutex()

    private suspend fun warmColors(context: Context, albums: Collection<AlbumGroup>, artworkCache: ArtworkCache) {
        loadSavedColors(context)
        colorsMutex.withLock { withContext(Dispatchers.IO) {
            var added = 0
            albums.forEach { album ->
                val key = album.artworkKey ?: return@forEach
                if (colorByArtwork.containsKey(key)) return@forEach
                val bytes = runCatching { artworkCache.loadArtworkBytes(key) }.getOrNull() ?: return@forEach
                val color = sampleThumbnailColor(bytes) ?: return@forEach
                colorByArtwork[key] = liftToMinimumLuminance(color).toArgbInt()
                if (++added % 12 == 0) _colorsVersion.value++
            }
            if (added > 0) {
                _colorsVersion.value++
                runCatching {
                    val o = JSONObject()
                    colorByArtwork.forEach { (k, v) -> o.put(k, v) }
                    // Write then rename, so a kill mid-write can't leave a half file that loses every colour.
                    val f = colorsFile(context)
                    val tmp = File(f.parentFile, f.name + ".tmp")
                    tmp.writeText(o.toString())
                    if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
                }
            }
        } }
    }

    private fun Color.toArgbInt(): Int =
        ((alpha * 255f).toInt() shl 24) or ((red * 255f).toInt() shl 16) or ((green * 255f).toInt() shl 8) or (blue * 255f).toInt()

    /**
     * The cover's main colour (guide §10): decoded at ~48 px, then the most weighted saturated hue
     * (vibrant first), skipping near-greys unless the cover has nothing else.
     */
    internal fun sampleThumbnailColor(bytes: ByteArray): Color? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 48 && bounds.outHeight / (sample * 2) >= 48) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val weights = FloatArray(24); val sats = FloatArray(24); val vals = FloatArray(24)
        val hsv = FloatArray(3)
        var grey = 0f; var n = 0
        val stepX = (bmp.width / 32).coerceAtLeast(1); val stepY = (bmp.height / 32).coerceAtLeast(1)
        for (y in 0 until bmp.height step stepY) for (x in 0 until bmp.width step stepX) {
            android.graphics.Color.colorToHSV(bmp.getPixel(x, y), hsv)
            grey += hsv[2]; n++
            if (hsv[1] < 0.15f || hsv[2] < 0.12f) continue
            val b = ((hsv[0] + 7.5f) / 15f).toInt() % 24
            val w = hsv[1] * hsv[2]
            weights[b] += w; sats[b] += hsv[1] * w; vals[b] += hsv[2] * w
        }
        bmp.recycle()
        val best = weights.indices.maxBy { weights[it] }
        val w = weights[best]
        return if (w > 0f) {
            Color.hsv(best * 15f, (sats[best] / w).coerceIn(0f, 1f), (vals[best] / w).coerceIn(0.55f, 1f))
        } else {
            val g = (grey / n.coerceAtLeast(1)).coerceIn(0.55f, 0.85f)
            Color(g, g, g)
        }
    }
}
