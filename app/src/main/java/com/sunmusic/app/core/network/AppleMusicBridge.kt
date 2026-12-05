package com.sunmusic.app.core.network

import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.toEntity
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class AppleMusicCatalogItem(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val artworkUrl: String?,
    val previewUrl: String
)

/**
 * Apple Music / iTunes Catalog search & preview bridge.
 *
 * Allows searching Apple's public music catalog and importing playable 30s AAC preview entries
 * (`TrackSource.APPLE_MUSIC`) complete with cover art and metadata. Full DRM Apple Music playback
 * requires Apple's proprietary MusicKit for Android SDK & an Apple Developer MusicKit token.
 */
class AppleMusicBridge(
    private val trackDao: TrackDao,
    private val artworkCache: ArtworkCache
) {
    suspend fun searchCatalog(query: String, limit: Int = 20): Result<List<AppleMusicCatalogItem>> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext Result.success(emptyList())
            runCatching {
                val encoded = URLEncoder.encode(q, "UTF-8")
                val conn = (URL("https://itunes.apple.com/search?term=$encoded&media=music&entity=song&limit=$limit").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("User-Agent", "SunMusicApp/0.1.0 (Android)")
                    setRequestProperty("Accept", "application/json")
                }
                val body = try {
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("Apple catalog returned HTTP ${conn.responseCode}")
                    }
                    conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
                parseCatalogSearchJson(body)
            }
        }

    suspend fun addPreviewToLibrary(item: AppleMusicCatalogItem): Track = withContext(Dispatchers.IO) {
        val artworkKey = item.artworkUrl?.let { urlStr ->
            runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 6_000
                }
                try {
                    if (conn.responseCode in 200..299) {
                        artworkCache.saveArtworkBytes(conn.inputStream.readBytes())
                    } else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

        val track = Track(
            id = "am_${item.trackId}",
            relativePath = "",
            contentUri = item.previewUrl,
            source = TrackSource.APPLE_MUSIC,
            sourceRef = item.previewUrl,
            title = item.title,
            artist = item.artist,
            albumArtist = item.artist,
            album = item.album,
            genre = item.genre,
            year = item.year,
            trackNumber = item.trackNumber,
            durationMs = item.durationMs.coerceAtLeast(30_000L),
            artworkKey = artworkKey,
            favorite = false,
            addedAt = System.currentTimeMillis(),
            codec = "AAC",
            bitRateKbps = 256,
            songId = "am_${item.trackId}"
        )
        trackDao.upsert(track.toEntity())
        track
    }

    companion object {
        fun parseCatalogSearchJson(rawJson: String): List<AppleMusicCatalogItem> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return emptyList()
            val results = root.optJSONArray("results") ?: return emptyList()
            val list = mutableListOf<AppleMusicCatalogItem>()
            for (i in 0 until results.length()) {
                val obj = results.optJSONObject(i) ?: continue
                val previewUrl = obj.optString("previewUrl", "").trim()
                if (previewUrl.isEmpty()) continue
                val id = obj.optLong("trackId", 0L).takeIf { it > 0L }?.toString() ?: continue
                val title = obj.optString("trackName", "").trim().ifEmpty { continue }
                val artist = obj.optString("artistName", "Unknown Artist").trim()
                val album = obj.optString("collectionName", "Single").trim()
                val genre = obj.optString("primaryGenreName", "").trim()
                val year = obj.optString("releaseDate", "").take(4).toIntOrNull()
                val trackNo = obj.optInt("trackNumber", 0).takeIf { it > 0 }
                val durationMs = obj.optLong("trackTimeMillis", 30_000L)
                val artSmall = obj.optString("artworkUrl100", "").trim()
                val artHiRes = if (artSmall.isNotEmpty()) artSmall.replace("100x100bb", "600x600bb") else null
                list += AppleMusicCatalogItem(
                    trackId = id,
                    title = title,
                    artist = artist,
                    album = album,
                    genre = genre,
                    year = year,
                    trackNumber = trackNo,
                    durationMs = durationMs,
                    artworkUrl = artHiRes,
                    previewUrl = previewUrl
                )
            }
            return list
        }
    }
}
