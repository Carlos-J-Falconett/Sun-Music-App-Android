package com.sunmusic.app.ui.constellation

import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.Track
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.ln

// Timelines in ms (guide §9). Each layer reads its own (delay, duration, curve) window of the clock.
private const val SKY_TO_ARTIST_TOTAL = 1750f   // star glow ends at 750 + 1000
private const val ARTIST_TO_ALBUM_TOTAL = 2300f // orbits end at 1000 + 1300
private const val REDUCED_TOTAL = 200f
// Where the main motion of each flight ends; past this the clock only runs decorative tails (glow, orbits).
private const val SKY_ZOOM_END = 1250f
private const val ALBUM_MOTION_END = 1800f

// Going in: the camera leaves at once and settles gently, so a tap visibly starts the flight.
private val ZoomInEasing = androidx.compose.animation.core.CubicBezierEasing(0.25f, 0f, 0.1f, 1f)
private val CoverInEasing = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.15f, 1f)
// Coming out (the clock runs backwards): steep at the end of the curve, so the zoom-out moves from the
// first frame, and flat at the start, so it lands softly on the sky / artist.
private val ZoomOutEasing = androidx.compose.animation.core.CubicBezierEasing(0.3f, 0f, 0.85f, 0.6f)

private fun window(t: Float, delay: Float, duration: Float, easing: Easing): Float =
    easing.transform(((t - delay) / duration).coerceIn(0f, 1f))

/** Exponential interpolation so very large zoom factors still feel even. */
private fun logLerp(from: Float, to: Float, p: Float): Float = exp(ln(from) + (ln(to) - ln(from)) * p)

/**
 * Experimental Constellation library (Settings ▸ Experimental). Replaces the Shelf tab's root with the
 * night sky → artist constellation → album solar system flow; playback, the mini player, Now Playing
 * and every other tab keep working as before. Album and artist pages stay one tap away.
 */
@Composable
fun ConstellationLibraryScreen(
    snapshot: LibrarySnapshot,
    isLibraryLoaded: Boolean = true,
    sessions: List<ListenSession>,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    isWide: Boolean,
    reducedMotionSetting: Boolean,
    songNamesOnPlanets: Boolean,
    backEnabled: Boolean,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlayTracks: (tracks: List<Track>, startIndex: Int?, label: String, shuffle: Boolean?) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onOpenAlbumPage: (AlbumGroup) -> Unit,
    onOpenArtistPage: (String) -> Unit,
    onShuffleAll: () -> Unit = {},
    onHideArtist: (String) -> Unit = {},
    /** Show only favorited songs (and the albums / artists that have them). */
    favoritesOnly: Boolean = false,
    onSetFavoritesOnly: (Boolean) -> Unit = {},
    showLetterIndex: Boolean = true,
    artistShapeOverrides: Map<String, String> = emptyMap(),
    onSetArtistShape: (artistId: String, shapeWire: String?) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val systemReduced = remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val reduced = reducedMotionSetting || systemReduced

    // ---- Data ----
    // Never flash "The sky is empty" before Room has delivered the first library snapshot.
    if (!isLibraryLoaded) {
        Box(Modifier.fillMaxSize().background(SpaceTheme.space), contentAlignment = Alignment.Center) {
            com.sunmusic.app.ui.components.DiscLoader(
                isLoading = true,
                size = 56.dp,
                color = SpaceTheme.accent,
                entrance = com.sunmusic.app.ui.components.LoaderEntrance.Drop
            )
        }
        return
    }
    val skyArtists = remember(snapshot.artists, favoritesOnly) { SkyPreload.skyArtists(snapshot.artists, favoritesOnly) }
    val visibleArtists = remember(skyArtists) { SkyPreload.visibleArtists(skyArtists) }
    if (visibleArtists.isEmpty()) {
        val noFavorites = favoritesOnly && SkyPreload.visibleArtists(snapshot.artists).isNotEmpty()
        Box(Modifier.fillMaxSize().background(SpaceTheme.space), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (noFavorites) "No favorites yet" else "The sky is empty", style = SpaceTheme.screenTitle)
                Text(
                    if (noFavorites) "Favorite songs and their artists and albums will appear here as constellations."
                    else "Import music in Settings and every artist will appear here as a constellation.",
                    style = SpaceTheme.meta,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
                if (noFavorites) {
                    PillButton("Show all songs", null, primary = true, enabled = true, onClick = { onSetFavoritesOnly(false) })
                }
            }
        }
        return
    }
    // The layout is prepared in the background as soon as the library loads (SunApplication warms it up),
    // so normally it is already there on the first frame; otherwise it is computed now, off the main thread.
    val fingerprint = remember(skyArtists, artistShapeOverrides) { SkyPreload.fingerprint(skyArtists, artistShapeOverrides) }
    val latestPrepared by SkyPreload.ready.collectAsState()
    // While a new layout computes, the previous one stands in, but only if every album it shows is still
    // in this library / filter (never the All-songs sky with Favorites' albums, or the other way round).
    val albumKeys = remember(visibleArtists) { visibleArtists.flatMapTo(HashSet()) { a -> a.albums.map { it.key } } }
    val prepared = SkyPreload.peek(skyArtists, artistShapeOverrides) ?: latestPrepared?.takeIf { p ->
        p.layout.constellations.isNotEmpty() && p.layout.constellations.all { c -> c.albums.all { it.key in albumKeys } }
    }
    LaunchedEffect(fingerprint) {
        if (SkyPreload.peek(skyArtists, artistShapeOverrides) == null) {
            SkyPreload.prepare(context, skyArtists, artworkCache, artistShapes = artistShapeOverrides)
        }
    }
    // Albums, artists and plays are read live from the library (cheap), never from the cached layout.
    val data: SkyData? = remember(prepared, visibleArtists, sessions) {
        val layout = prepared?.layout ?: return@remember null
        val albumsByKey = visibleArtists.flatMap { it.albums }.associateBy { it.key }
        val albumByTrack = HashMap<String, String>()
        visibleArtists.forEach { a -> a.albums.forEach { al -> al.tracks.forEach { albumByTrack[it.id] = al.key } } }
        val albumPlays = HashMap<String, Int>()
        sessions.forEach { s ->
            if (s.countsForStats) albumByTrack[s.trackId]?.let { albumPlays[it] = (albumPlays[it] ?: 0) + 1 }
        }
        SkyData(
            layout = layout,
            albumsByKey = albumsByKey,
            artistsById = visibleArtists.associateBy { SkyData.artistId(it.name) },
            albumPlays = albumPlays,
            artistPlays = visibleArtists.associate { a -> SkyData.artistId(a.name) to a.albums.sumOf { albumPlays[it.key] ?: 0 } },
            now = System.currentTimeMillis()
        )
    }
    val sky = data
    if (sky == null) {
        Box(Modifier.fillMaxSize().background(SpaceTheme.space), contentAlignment = Alignment.Center) {
            com.sunmusic.app.ui.components.DiscLoader(
                isLoading = true,
                size = 56.dp,
                color = SpaceTheme.accent,
                entrance = com.sunmusic.app.ui.components.LoaderEntrance.Drop
            )
        }
        return
    }

    // Colours come from the persisted thumbnail samples; covers not sampled yet use their seed colour.
    val colorsVersion by SkyPreload.colorsVersion.collectAsState()
    val albumColors = remember(sky, colorsVersion) {
        sky.albumsByKey.mapValues { (_, a) -> SkyPreload.colorFor(a) ?: albumSeedColor(a) }
    }

    // ---- Navigation state (survives tab switches and fold/unfold through the saveable holder) ----
    val camera = rememberSaveable(saver = SkyCamera.Saver) { SkyCamera(Float.NaN, Float.NaN, SpaceConstants.DEFAULT_SCALE) }
    val ui = remember { SkyUiState() }
    var artistId by rememberSaveable { mutableStateOf<String?>(null) }
    var albumIndex by rememberSaveable { mutableIntStateOf(-1) }
    // True when an album was opened straight from a cover in the sky: no artist view in between.
    var direct by rememberSaveable { mutableStateOf(false) }
    val skyT = remember { Animatable(if (artistId != null && !direct) SKY_TO_ARTIST_TOTAL else 0f) }
    val albumT = remember { Animatable(if (albumIndex >= 0) ARTIST_TO_ALBUM_TOTAL else 0f) }
    var busy by remember { mutableStateOf(false) }
    // Derived so the screen recomposes only when the sky appears or disappears, not on every zoom frame.
    val skyStillVisible by remember { derivedStateOf { skyT.value < SKY_TO_ARTIST_TOTAL } }
    val albumFullyOpen by remember { derivedStateOf { albumT.value >= ARTIST_TO_ALBUM_TOTAL } }
    val scope = rememberCoroutineScope()
    // True while flying back out; picks the easing that starts moving immediately in reverse.
    var outbound by remember { mutableStateOf(false) }
    var flightJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    /** Runs one flight; a newer flight (e.g. back pressed mid-zoom) cancels it and carries on from where it is. */
    fun launchFlight(block: suspend () -> Unit) {
        flightJob?.cancel()
        busy = true
        val holder = arrayOfNulls<kotlinx.coroutines.Job>(1)
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try { block() } finally { if (flightJob === holder[0]) busy = false }
        }
        holder[0] = job
        flightJob = job
        job.start()
    }

    LaunchedEffect(sky) {
        if (camera.cx.isNaN()) {
            val h = homeTarget(sky, isWide)
            camera.cx = h.first; camera.cy = h.second; camera.s = h.third
        }
        // The artist may have left the library while we were away.
        if (artistId != null && sky.constellationById[artistId] == null) {
            artistId = null; albumIndex = -1; direct = false
            skyT.snapTo(0f); albumT.snapTo(0f)
        }
        // Or just the album (e.g. its last favorite was un-favorited in the Favorites view).
        val c = artistId?.let { sky.constellationById[it] }
        if (c != null && albumIndex >= c.albums.size) {
            if (direct) { artistId = null; direct = false; ui.hiddenAlbumKey = null; skyT.snapTo(0f) }
            albumIndex = -1
            albumT.snapTo(0f)
        }
    }
    if (camera.cx.isNaN()) {
        val h = homeTarget(sky, isWide)
        camera.cx = h.first; camera.cy = h.second; camera.s = h.third
    }

    val constellation = artistId?.let { sky.constellationById[it] }
    val selectedAlbum = constellation?.takeIf { albumIndex in it.albums.indices }?.let { sky.albumsByKey[it.albums[albumIndex].key] }
    val artist = artistId?.let { sky.artistsById[it] }
    val playingAlbumKey = remember(currentTrackId, sky) {
        currentTrackId?.let { id -> sky.albumsByKey.values.firstOrNull { a -> a.tracks.any { it.id == id } }?.key }
    }

    fun skyTotal() = if (reduced) REDUCED_TOTAL else SKY_TO_ARTIST_TOTAL
    fun albumTotal() = if (reduced) REDUCED_TOTAL else ARTIST_TO_ALBUM_TOTAL

    // The sky→artist zoom starts with every cover looking like a bright star; when the sky was already
    // zoomed into covers there is no star to grow from, so the glow starts that much weaker.
    var glowStart by remember { mutableFloatStateOf(1f) }

    /**
     * Turning around mid-flight swaps the zoom-in curve for the zoom-out one; move the clock to the spot on the
     * new curve that shows the same picture, so nothing jumps.
     */
    suspend fun turnAround(clock: Animatable<Float, *>, span: Float, inEasing: Easing) {
        if (outbound) return
        outbound = true
        val v = clock.value
        if (v <= 0f || v >= span) return
        val target = inEasing.transform(v / span)
        var lo = 0f; var hi = 1f
        repeat(24) { val mid = (lo + hi) / 2f; if (ZoomOutEasing.transform(mid) < target) lo = mid else hi = mid }
        clock.snapTo((lo + hi) / 2f * span)
    }

    /** Album in at an even pace; back works once the sun and orbits are in place, while the orbits settle. */
    suspend fun animateAlbumIn() {
        if (reduced) { albumT.animateTo(ARTIST_TO_ALBUM_TOTAL, tween(200, easing = LinearEasing)); return }
        albumT.animateTo(ALBUM_MOTION_END, tween(ALBUM_MOTION_END.toInt(), easing = LinearEasing))
        busy = false
        albumT.animateTo(ARTIST_TO_ALBUM_TOTAL, tween((ARTIST_TO_ALBUM_TOTAL - ALBUM_MOTION_END).toInt(), easing = LinearEasing))
    }

    /** Album out: fast past the orbit tail (nothing visible happens there), then the fold and flight back. */
    suspend fun reverseAlbumClock() {
        turnAround(albumT, 1150f, CoverInEasing)
        if (reduced) { albumT.animateTo(0f, tween(200, easing = LinearEasing)); return }
        if (albumT.value > ALBUM_MOTION_END) albumT.animateTo(ALBUM_MOTION_END, tween(110, easing = LinearEasing))
        albumT.animateTo(0f, tween((1100 * albumT.value / ALBUM_MOTION_END).toInt().coerceAtLeast(1), easing = LinearEasing))
    }

    fun openArtist(c: SkyConstellation) {
        if (busy || artistId != null) return
        camera.stop()
        glowStart = 1f - skyCoverAlpha(camera.s)
        outbound = false
        artistId = c.artistId
        albumIndex = -1
        launchFlight {
            skyT.snapTo(0f)
            if (reduced) {
                skyT.animateTo(SKY_TO_ARTIST_TOTAL, tween(200, easing = LinearEasing))
            } else {
                // Same speed throughout; back works as soon as the zoom has landed, while the glow finishes.
                skyT.animateTo(SKY_ZOOM_END, tween(SKY_ZOOM_END.toInt(), easing = LinearEasing))
                busy = false
                skyT.animateTo(SKY_TO_ARTIST_TOTAL, tween((SKY_TO_ARTIST_TOTAL - SKY_ZOOM_END).toInt(), easing = LinearEasing))
            }
        }
    }

    /**
     * A cover tapped in the zoomed-in sky: skip the artist view and fly that cover straight into the sun of
     * its album. The sky zooms past it and fades while the sun ignites and the orbits unfold.
     */
    fun openAlbumFromSky(c: SkyConstellation, index: Int) {
        if (busy || artistId != null) return
        camera.stop()
        outbound = false
        direct = true
        artistId = c.artistId
        albumIndex = index
        ui.hiddenAlbumKey = c.albums[index].key
        launchFlight {
            skyT.snapTo(0f)
            albumT.snapTo(0f)
            animateAlbumIn()
        }
    }

    /** Back from an album opened straight from the sky: the same flight in reverse, back to the sky. */
    suspend fun reverseDirectToSky() {
        reverseAlbumClock()
        albumIndex = -1
        artistId = null
        direct = false
        ui.hiddenAlbumKey = null
    }

    suspend fun reverseToSky() {
        turnAround(skyT, SKY_ZOOM_END, ZoomInEasing)
        if (reduced) skyT.animateTo(0f, tween(200, easing = LinearEasing)) else {
            // Skip the glow tail quickly so the zoom-out itself starts right away.
            if (skyT.value > SKY_ZOOM_END) skyT.animateTo(SKY_ZOOM_END, tween(110, easing = LinearEasing))
            skyT.animateTo(0f, tween((1050 * skyT.value / SKY_ZOOM_END).toInt().coerceAtLeast(1), easing = LinearEasing))
        }
        artistId = null
    }

    suspend fun reverseToArtist() {
        reverseAlbumClock()
        albumIndex = -1
    }

    /** From a direct album to its artist (breadcrumb): the artist view appears under the sun, then the album folds into it. */
    suspend fun directToArtist() {
        direct = false
        ui.hiddenAlbumKey = null
        glowStart = 0f
        skyT.snapTo(SKY_TO_ARTIST_TOTAL)
        reverseToArtist()
    }

    fun openAlbum(i: Int) {
        if (busy) return
        outbound = false
        albumIndex = i
        launchFlight {
            albumT.snapTo(0f)
            animateAlbumIn()
        }
    }

    /** Back always answers at once, even mid-flight: the current flight turns around from where it is. */
    fun back() {
        if (artistId == null) return
        launchFlight {
            when {
                direct -> reverseDirectToSky()
                albumIndex >= 0 -> reverseToArtist()
                artistId != null -> reverseToSky()
            }
        }
    }

    fun toSky() {
        if (artistId == null) return
        launchFlight {
            if (direct) {
                reverseDirectToSky()
            } else if (albumIndex >= 0) {
                reverseToArtist()
                delay(250)
            }
            if (artistId != null) reverseToSky()
        }
    }

    // Hiding an artist: confirm, fly back to the sky, then hide (the constellation disappears from it).
    var confirmHide by remember { mutableStateOf<String?>(null) }
    fun hideArtist(name: String) {
        launchFlight {
            if (direct) reverseDirectToSky() else {
                if (albumIndex >= 0) reverseToArtist()
                if (artistId != null) reverseToSky()
            }
            onHideArtist(name)
        }
    }
    confirmHide?.let { name ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmHide = null },
            containerColor = SpaceTheme.surfaceCard,
            title = { Text("Hide $name?", style = SpaceTheme.body15.copy(fontSize = 18.sp)) },
            text = {
                Text(
                    "Their constellation leaves the sky, and their songs leave the Shelf and Shuffle All. You can bring them back in Settings ▸ Hidden artists.",
                    style = SpaceTheme.meta
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { confirmHide = null; hideArtist(name) }) {
                    Text("Hide", color = SpaceTheme.accent)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmHide = null }) {
                    Text("Cancel", color = SpaceTheme.textLabel)
                }
            }
        )
    }

    fun toArtist() {
        launchFlight {
            if (direct) directToArtist() else reverseToArtist()
        }
    }

    BackHandler(enabled = backEnabled && artistId != null) { back() }
    val artistIdState: () -> String? = { artistId }

    fun playAlbum(a: AlbumGroup, shuffle: Boolean) = onPlayTracks(a.tracks, if (shuffle) null else 0, "ALBUM · ${a.title}", shuffle)
    fun playAlbumNext(a: AlbumGroup) = a.tracks.asReversed().forEach(onPlayNext)
    fun queueAlbum(a: AlbumGroup) = a.tracks.forEach(onAddToQueue)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(SpaceTheme.space)
            // Left-edge swipe goes up one level (start ≤ 32 dp, dx > 60 dp, |dy| < 80 dp). Observes only,
            // so buttons near the edge still get their taps.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.position.x > 32.dp.toPx()) return@awaitEachGesture
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val d = ch.position - down.position
                        if (kotlin.math.abs(d.y) >= 80.dp.toPx()) break
                        if (d.x > 60.dp.toPx()) {
                            if (artistIdState() != null) back()
                            break
                        }
                    }
                }
            }
    ) {
        val wDp = maxWidth.value
        val hDp = maxHeight.value
        val expanded = wDp >= 600f
        val density = LocalDensity.current.density
        val baseArtistGeo = remember(constellation, wDp, hDp, bottomPaddingDp, expanded) {
            constellation?.let { artistGeometry(it, wDp, hDp, bottomPaddingDp.toFloat(), expanded) }
        }
        // Where the albums have been dragged (dp) and zoomed to; a new artist starts on an album near its middle
        var artistPan by remember(constellation?.artistId, baseArtistGeo) { mutableStateOf(baseArtistGeo?.startPan ?: Offset.Zero) }
        var artistZoom by remember(constellation?.artistId, baseArtistGeo) { mutableFloatStateOf(1f) }
        val artistGeo = baseArtistGeo?.view(artistPan, artistZoom)
        val albumGeo = remember(wDp, hDp, bottomPaddingDp, expanded, songNamesOnPlanets) {
            albumGeometry(wDp, hDp, bottomPaddingDp.toFloat(), expanded, sideList = !songNamesOnPlanets)
        }

        // Where the tapped constellation sits on screen right now (M) and the star → cover factor (Z).
        fun zoomM(): Offset? = constellation?.let { c -> camera.toScreen(c.starBox.centerX, c.starBox.centerY) }
        fun zoomZ(): Float = artistGeo?.let { it.k / camera.s } ?: 1f

        fun tSky() = if (reduced) skyT.value / SKY_TO_ARTIST_TOTAL * REDUCED_TOTAL else skyT.value
        fun tAlbum() = if (reduced) albumT.value / ARTIST_TO_ALBUM_TOTAL * REDUCED_TOTAL else albumT.value
        fun zoomP(): Float = if (reduced) 0f else window(skyT.value, 0f, SKY_ZOOM_END, if (outbound) ZoomOutEasing else ZoomInEasing)

        // Screen position and size of the tapped cover in the sky (direct album flight).
        fun coverStart(): Pair<Offset, Float>? {
            val c = constellation ?: return null
            val st = c.stars.firstOrNull { it.albumIndex == albumIndex } ?: return null
            val d = skyCoverDiameter(c.albums[albumIndex].trackCount) * (0.6f + 0.4f * skyCoverAlpha(camera.s)) * camera.pxPerUnit
            return camera.toScreen(st.x, st.y) to d
        }
        fun coverP(): Float = window(albumT.value, 0f, 1150f, if (outbound) ZoomOutEasing else CoverInEasing)
        fun directP(): Float = if (reduced) 0f else coverP()

        // ---- Sky ----
        val showSky = if (direct) !albumFullyOpen else (skyStillVisible || artistId == null)
        if (showSky) {
            ConstellationSky(
                onShuffleAll = onShuffleAll,
                data = sky,
                albumColors = albumColors,
                camera = camera,
                ui = ui,
                bottomPaddingDp = bottomPaddingDp,
                isWide = isWide,
                reducedMotion = reduced,
                interactive = artistId == null && !busy,
                geometryModifier = Modifier.graphicsLayer {
                    if (direct) {
                        // Zoom past the tapped cover toward the sun's spot.
                        val (pc, _) = coverStart() ?: return@graphicsLayer
                        val p = directP()
                        transformOrigin = TransformOrigin(pc.x / size.width, pc.y / size.height)
                        translationX = (albumGeo.sunX * density - pc.x) * p
                        translationY = (albumGeo.sunY * density - pc.y) * p
                        val sc = logLerp(1f, 2.2f, p)
                        scaleX = sc; scaleY = sc
                        return@graphicsLayer
                    }
                    val m = zoomM() ?: return@graphicsLayer
                    val geo = artistGeo ?: return@graphicsLayer
                    val p = zoomP()
                    val ax = geo.anchorX * density
                    val ay = geo.anchorY * density
                    transformOrigin = TransformOrigin(m.x / size.width, m.y / size.height)
                    translationX = (ax - m.x) * p
                    translationY = (ay - m.y) * p
                    val s = logLerp(1f, zoomZ(), p)
                    scaleX = s; scaleY = s
                },
                geometryAlpha = {
                    when {
                        direct && reduced -> 1f - tAlbum() / REDUCED_TOTAL
                        direct -> 1f - window(albumT.value, 200f, 650f, SpaceTheme.ease)
                        reduced -> 1f - tSky() / REDUCED_TOTAL
                        else -> 1f - window(skyT.value, 300f, 650f, SpaceTheme.ease)
                    }
                },
                chromeAlpha = {
                    when {
                        direct && reduced -> 1f - tAlbum() / REDUCED_TOTAL
                        direct -> 1f - window(albumT.value, 0f, 400f, SpaceTheme.ease)
                        reduced -> 1f - tSky() / REDUCED_TOTAL
                        else -> 1f - window(skyT.value, 0f, 400f, SpaceTheme.ease)
                    }
                },
                artworkCache = artworkCache,
                onOpenArtist = ::openArtist,
                onOpenAlbumFromSky = ::openAlbumFromSky,
                onPlayAlbum = ::playAlbum,
                onPlayAlbumNext = ::playAlbumNext,
                onQueueAlbum = ::queueAlbum,
                onOpenAlbumPage = onOpenAlbumPage,
                favoritesOnly = favoritesOnly,
                onSetFavoritesOnly = onSetFavoritesOnly,
                showLetterIndex = showLetterIndex
            )
        }

        // ---- Direct flight: the tapped cover becomes the sun ----
        if (direct && !reduced && selectedAlbum != null && !albumFullyOpen) {
            val coverArt = com.sunmusic.app.ui.components.rememberArtworkBitmap(artworkCache, selectedAlbum.artworkKey)
            val coverColor = albumColors[selectedAlbum.key] ?: SpaceTheme.accent
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val (from, fromD) = coverStart() ?: return@Canvas
                val p = directP()
                val to = Offset(albumGeo.sunX * density, albumGeo.sunY * density)
                val c = Offset(from.x + (to.x - from.x) * p, from.y + (to.y - from.y) * p)
                val d = fromD + (albumGeo.sunDiameter * density - fromD) * p
                val r = d / 2f
                val clip = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
                rotate(200f * p, c) {
                    clipPath(clip) {
                        drawCircle(coverColor, r, c)
                        if (coverArt != null) {
                            withTransform({
                                translate(c.x - r, c.y - r)
                                scale(d / coverArt.width, d / coverArt.height, pivot = Offset.Zero)
                            }) { drawImage(coverArt, Offset.Zero) }
                        }
                    }
                }
                drawCircle(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.2f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
        }

        // ---- Artist ----
        if (constellation != null && artistGeo != null && !direct) {
            ConstellationArtistView(
                c = constellation,
                artist = artist,
                data = sky,
                albumColors = albumColors,
                artworkCache = artworkCache,
                geometry = artistGeo,
                expanded = expanded,
                playingAlbumKey = playingAlbumKey,
                geometryModifier = Modifier.graphicsLayer {
                    val m = zoomM() ?: return@graphicsLayer
                    val p = zoomP()
                    val ax = artistGeo.anchorX * density
                    val ay = artistGeo.anchorY * density
                    transformOrigin = TransformOrigin(ax / size.width, ay / size.height)
                    translationX = (m.x - ax) * (1f - p)
                    translationY = (m.y - ay) * (1f - p)
                    val s = logLerp(1f / zoomZ(), 1f, p)
                    scaleX = s; scaleY = s
                },
                geometryAlpha = {
                    if (reduced) tSky() / REDUCED_TOTAL * (1f - tAlbum() / REDUCED_TOTAL) else window(skyT.value, 300f, 800f, SpaceTheme.ease)
                },
                starGlow = {
                    if (reduced) 0f else glowStart * (1f - window(skyT.value, 750f, 1000f, SpaceTheme.ease))
                },
                chromeAlpha = {
                    val inA = if (reduced) tSky() / REDUCED_TOTAL else window(skyT.value, 700f, 600f, SpaceTheme.ease)
                    val outB = if (reduced) tAlbum() / REDUCED_TOTAL else window(albumT.value, 0f, 400f, SpaceTheme.ease)
                    inA * (1f - outB)
                },
                flight = {
                    // Reduced motion: no flight; the whole artist layer fades instead (geometryAlpha).
                    if (albumIndex < 0 || reduced) CoverFlight.NONE else {
                        CoverFlight(
                            selectedIndex = albumIndex,
                            coverP = coverP(),
                            othersAlpha = 1f - window(albumT.value, 0f, 600f, SpaceTheme.ease),
                            linesAlpha = 1f - window(albumT.value, 0f, 350f, SpaceTheme.ease),
                            sunCenter = Offset(albumGeo.sunX, albumGeo.sunY),
                            sunDiameter = albumGeo.sunDiameter
                        )
                    }
                },
                interactive = albumIndex < 0 && !busy,
                onBack = ::back,
                onSky = ::toSky,
                onPlayAll = { shuffle ->
                    val tracks = constellation.albums.mapNotNull { sky.albumsByKey[it.key] }.flatMap { it.tracks }
                    onPlayTracks(tracks, if (shuffle) null else 0, "ARTIST · ${constellation.name}", shuffle)
                },
                onOpenAlbum = ::openAlbum,
                onPlayAlbum = ::playAlbum,
                onPlayAlbumNext = ::playAlbumNext,
                onQueueAlbum = ::queueAlbum,
                onOpenAlbumPage = onOpenAlbumPage,
                onOpenArtistPage = { onOpenArtistPage(artist?.name ?: constellation.name) },
                onHide = { confirmHide = artist?.name ?: constellation.name },
                shapeOverride = artistShapeOverrides[constellation.artistId],
                onSetShape = { wire -> onSetArtistShape(constellation.artistId, wire) },
                onTransform = { focus, drag, factor ->
                    val cur = baseArtistGeo?.view(artistPan, artistZoom)
                    if (cur == null) false else {
                        val next = cur.zoomedAt(focus, factor, drag)
                        val changed = next.pan != cur.pan || next.zoom != cur.zoom
                        artistPan = next.pan
                        artistZoom = next.zoom
                        changed
                    }
                }
            )
        }

        // ---- Album ----
        if (constellation != null && selectedAlbum != null) {
            ConstellationAlbumView(
                album = selectedAlbum,
                artistName = artist?.name ?: constellation.name,
                artworkCache = artworkCache,
                primary = albumColors[selectedAlbum.key] ?: SpaceTheme.accent,
                geometry = albumGeo,
                expanded = expanded,
                artistTracks = artist?.tracks.orEmpty(),
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                reducedMotion = reduced,
                songNamesOnPlanets = songNamesOnPlanets,
                sunAlpha = {
                    if (reduced) tAlbum() / REDUCED_TOTAL else window(albumT.value, 950f, 450f, SpaceTheme.ease)
                },
                orbitsP = { if (reduced) 1f else window(albumT.value, 1000f, 1300f, SpaceTheme.orbitsUnfoldEasing) },
                orbitsAlpha = {
                    if (reduced) tAlbum() / REDUCED_TOTAL else window(albumT.value, 1000f, 800f, SpaceTheme.ease)
                },
                chromeAlpha = {
                    if (reduced) tAlbum() / REDUCED_TOTAL else window(albumT.value, 700f, 600f, SpaceTheme.ease)
                },
                interactive = !busy,
                onBack = ::back,
                onSky = ::toSky,
                onArtist = ::toArtist,
                onPlayTrack = { i -> onPlayTracks(selectedAlbum.tracks, i, "ALBUM · ${selectedAlbum.title}", null) },
                onPlayOtherTrack = { t ->
                    // A version from another album plays within its own album.
                    val home = sky.albumsByKey.values.firstOrNull { a -> a.tracks.any { it.id == t.id } }
                    if (home != null) onPlayTracks(home.tracks, home.tracks.indexOfFirst { it.id == t.id }, "ALBUM · ${home.title}", null)
                    else onPlayTracks(listOf(t), 0, "ALBUM · ${selectedAlbum.title}", null)
                },
                onPlayAlbum = { shuffle -> playAlbum(selectedAlbum, shuffle) },
                onOpenAlbumPage = { onOpenAlbumPage(selectedAlbum) }
            )
        }

    }
}
