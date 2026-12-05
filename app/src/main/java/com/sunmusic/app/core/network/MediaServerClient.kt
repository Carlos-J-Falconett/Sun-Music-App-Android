package com.sunmusic.app.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID

enum class MediaServerProtocol(val label: String) {
    SUBSONIC("Subsonic / Navidrome"),
    JELLYFIN("Jellyfin"),
    PLEX("Plex"),
    SUN_SERVER("Sun / Custom")
}

enum class SunLibraryQuality(val wireValue: String, val label: String, val shortLabel: String) {
    LOWRES("lowres", "Low-Res (320k MP3)", "320k MP3"),
    HIRES("hires", "Hi-Res (FLAC)", "Hi-Res FLAC")
}

enum class CellularStreamingPolicy(val label: String) {
    ASK_FOR_HIRES("Ask Hi-Res"),
    ALWAYS_ALLOW("Always"),
    WIFI_ONLY("Wi-Fi Only")
}

data class MediaServerConfig(
    val serverUrl: String = "",
    val protocol: MediaServerProtocol = MediaServerProtocol.SUBSONIC,
    val username: String = "",
    val libraryQuality: SunLibraryQuality = SunLibraryQuality.LOWRES,
    val allowLocalNetworkHttp: Boolean = true,
    val cellularPolicy: CellularStreamingPolicy = CellularStreamingPolicy.ASK_FOR_HIRES,
    val lastSyncAt: Long? = null
) {
    val isConfigured: Boolean get() = serverUrl.isNotBlank()
    val serverId: String get() = MediaServerUrlValidator.serverIdFor(serverUrl)
}

data class ServerConnectionCheck(
    val ok: Boolean,
    val serverName: String,
    val version: String,
    val latencyMs: Long,
    val message: String,
    val libraries: List<String> = emptyList()
)

data class RemoteCatalogTrack(
    val itemId: String,
    val songId: String,
    val relPath: String,
    val fileSize: Long,
    val deleted: Boolean,
    val title: String,
    val artist: String,
    val albumArtist: String?,
    val album: String,
    val genre: String,
    val language: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val codec: String?,
    val bitRateKbps: Int?,
    val sampleRate: Double?,
    val bitDepth: Int?,
    val coverArtId: String?,
    val hasLyrics: Boolean,
    val lyricsHash: String?,
    val coverHash: String? = null
)

data class CatalogFetchResult(
    val tracks: List<RemoteCatalogTrack>,
    val nextCursor: Long
)

object MediaServerUrlValidator {
    /**
     * Validates and canonicalizes a user-supplied server URL.
     * Enforces HTTPS except for explicitly permitted local-network / loopback development endpoints.
     */
    fun canonicalize(rawInput: String, allowLocalNetworkHttp: Boolean): Result<String> {
        val trimmed = rawInput.trim().trimEnd('/')
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Server URL cannot be empty."))

        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }

        val uri = runCatching { URI(withScheme) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid URL syntax."))

        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()
            ?: return Result.failure(IllegalArgumentException("URL must include a valid host."))

        if (scheme != "https" && scheme != "http") {
            return Result.failure(IllegalArgumentException("Only HTTPS (or local-network HTTP) URLs are supported."))
        }

        if (scheme == "http") {
            if (!allowLocalNetworkHttp || !isLocalNetworkHost(host)) {
                return Result.failure(
                    IllegalArgumentException(
                        "HTTPS is required for remote servers. Enable 'Allow local HTTP' only for LAN/localhost endpoints."
                    )
                )
            }
        }

        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        val pathPart = uri.rawPath?.trimEnd('/').orEmpty()
        return Result.success("$scheme://$host$portPart$pathPart")
    }

    fun isLocalNetworkHost(host: String): Boolean {
        val h = host.trim().lowercase()
        if (h == "localhost" || h == "127.0.0.1" || h == "10.0.2.2" || h.endsWith(".local") || h.endsWith(".lan")) {
            return true
        }
        val octets = h.split(".").mapNotNull { it.toIntOrNull() }
        if (octets.size == 4 && octets.all { it in 0..255 }) {
            return octets[0] == 10 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31) ||
                (octets[0] == 100 && octets[1] in 64..127) // CGNAT / Mesh VPN range
        }
        return false
    }

    fun serverIdFor(canonicalUrl: String): String {
        val normalized = canonicalUrl.trim().lowercase().trimEnd('/')
        if (normalized.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
        return "srv_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}

class MediaServerClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 45_000
        private const val MAX_JSON_BYTES = 16 * 1024 * 1024
        private const val MAX_ARTWORK_BYTES = 5 * 1024 * 1024
    }

    suspend fun testConnection(config: MediaServerConfig, rawSecret: String): ServerConnectionCheck =
        withContext(Dispatchers.IO) {
            val baseUrl = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
                .getOrElse {
                    return@withContext ServerConnectionCheck(false, "", "", 0L, it.message ?: "Invalid server URL.")
                }

            val secret = rawSecret.trim()
            val start = System.currentTimeMillis()
            try {
                when (config.protocol) {
                    MediaServerProtocol.SUN_SERVER -> testSunServer(baseUrl, secret, start)
                    MediaServerProtocol.SUBSONIC -> {
                        val url = "$baseUrl/rest/ping.view?${subsonicAuthQuery(config.username.trim(), secret)}"
                        val resp = httpGetJson(url)
                        val latency = System.currentTimeMillis() - start
                        val sub = resp.optJSONObject("subsonic-response")
                        val status = sub?.optString("status")
                        if (status == "ok") {
                            val type = sub.optString("type", "Subsonic")
                            val version = sub.optString("serverVersion", sub.optString("version", "1.16"))
                            ServerConnectionCheck(true, type, version, latency, "Connected to $type $version in ${latency}ms")
                        } else {
                            val err = sub?.optJSONObject("error")?.optString("message") ?: "Authentication failed"
                            ServerConnectionCheck(false, "", "", latency, err)
                        }
                    }
                    MediaServerProtocol.JELLYFIN -> {
                        if (secret.isBlank()) {
                            return@withContext ServerConnectionCheck(
                                false, "Jellyfin", "", System.currentTimeMillis() - start,
                                "API key is required for Jellyfin."
                            )
                        }
                        val resp = httpGetJson("$baseUrl/System/Info", jellyfinToken = secret)
                        val latency = System.currentTimeMillis() - start
                        val name = resp.optString("ServerName", "Jellyfin")
                        val version = resp.optString("Version", "10.x")
                        ServerConnectionCheck(true, name, version, latency, "Connected to $name ($version) in ${latency}ms")
                    }
                    MediaServerProtocol.PLEX -> {
                        val resp = httpGetJson("$baseUrl/library/sections", plexToken = secret)
                        val latency = System.currentTimeMillis() - start
                        val container = resp.optJSONObject("MediaContainer")
                        val dirs = container?.optJSONArray("Directory")
                        val musicLibs = mutableListOf<String>()
                        if (dirs != null) {
                            for (i in 0 until dirs.length()) {
                                val d = dirs.optJSONObject(i) ?: continue
                                if (d.optString("type").equals("artist", ignoreCase = true)) {
                                    d.optString("title").takeIf { it.isNotBlank() }?.let { musicLibs += it }
                                }
                            }
                        }
                        val summary = if (musicLibs.isNotEmpty()) musicLibs.joinToString(", ") else "ready"
                        ServerConnectionCheck(
                            ok = true,
                            serverName = container?.optString("title1", "Plex Media Server")?.ifBlank { "Plex Media Server" } ?: "Plex Media Server",
                            version = summary,
                            latencyMs = latency,
                            message = "Connected to Plex ($summary) in ${latency}ms",
                            libraries = musicLibs
                        )
                    }
                }
            } catch (e: UnknownHostException) {
                val latency = System.currentTimeMillis() - start
                ServerConnectionCheck(false, "", "", latency, "Host unreachable. Check the server URL and your network or VPN connection.")
            } catch (e: SocketTimeoutException) {
                val latency = System.currentTimeMillis() - start
                ServerConnectionCheck(false, "", "", latency, "Connection timed out. Verify your network connection and that the server is running.")
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - start
                ServerConnectionCheck(false, "", "", latency, e.localizedMessage ?: "Connection failed")
            }
        }

    /**
     * Verifies both `/api/health` (reachability) and `/api/libraries` with `Authorization: Bearer <token>`
     * so invalid or missing tokens fail immediately with a clear diagnostic.
     */
    private fun testSunServer(baseUrl: String, token: String, startMs: Long): ServerConnectionCheck {
        // 1. Reachability check via unauthenticated /api/health
        val healthConn = openConnection("$baseUrl/api/health", method = "GET")
        val healthCode = try {
            healthConn.responseCode
        } finally {
            healthConn.disconnect()
        }

        if (healthCode == 502 || healthCode == 503 || healthCode == 504) {
            return ServerConnectionCheck(
                ok = false,
                serverName = "",
                version = "",
                latencyMs = System.currentTimeMillis() - startMs,
                message = "HTTP $healthCode: Proxy reached the host, but the media server is not responding."
            )
        }
        if (healthCode !in 200..299) {
            return ServerConnectionCheck(
                ok = false,
                serverName = "",
                version = "",
                latencyMs = System.currentTimeMillis() - startMs,
                message = "Health check failed (HTTP $healthCode). Verify the Server URL."
            )
        }

        if (token.isBlank()) {
            return ServerConnectionCheck(
                ok = false,
                serverName = "Sun Media Server",
                version = "",
                latencyMs = System.currentTimeMillis() - startMs,
                message = "Server is reachable, but no token is saved. Paste your device token and save."
            )
        }

        // 2. Authenticated check via GET /api/libraries
        val libConn = openConnection("$baseUrl/api/libraries", method = "GET", bearerToken = token)
        val (libCode, libBody) = try {
            val code = libConn.responseCode
            val body = if (code in 200..299) String(readBoundedBytes(libConn, MAX_JSON_BYTES), Charsets.UTF_8) else ""
            code to body
        } finally {
            libConn.disconnect()
        }

        val latency = System.currentTimeMillis() - startMs
        if (libCode == 401 || libCode == 403) {
            return ServerConnectionCheck(
                ok = false,
                serverName = "Sun Media Server",
                version = "",
                latencyMs = latency,
                message = "HTTP $libCode Unauthorized: Token rejected. Check for extra spaces or generate a new device token."
            )
        }
        if (libCode !in 200..299) {
            return ServerConnectionCheck(
                ok = false,
                serverName = "Sun Media Server",
                version = "",
                latencyMs = latency,
                message = "Server reached, but /api/libraries returned HTTP $libCode."
            )
        }

        val libraries = parseLibrariesList(libBody)
        val libSummary = if (libraries.isNotEmpty()) libraries.joinToString(", ") else "ready"
        return ServerConnectionCheck(
            ok = true,
            serverName = "Sun Media Server",
            version = libSummary,
            latencyMs = latency,
            message = "Connected ($libSummary) in ${latency}ms",
            libraries = libraries
        )
    }

    private fun parseLibrariesList(rawBody: String): List<String> {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            val names = mutableListOf<String>()
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i)
                    when (item) {
                        is String -> names.add(item)
                        is JSONObject -> item.optString("name", item.optString("id")).takeIf { it.isNotBlank() }?.let { names.add(it) }
                    }
                }
            } else if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                val arr = obj.optJSONArray("libraries") ?: obj.optJSONArray("items")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        when (item) {
                            is String -> names.add(item)
                            is JSONObject -> item.optString("name", item.optString("id")).takeIf { it.isNotBlank() }?.let { names.add(it) }
                        }
                    }
                }
            }
            names
        }.getOrDefault(emptyList())
    }

    suspend fun fetchCatalog(
        config: MediaServerConfig,
        rawSecret: String,
        sinceCursor: Long = 0L
    ): Result<CatalogFetchResult> = withContext(Dispatchers.IO) {
        val baseUrl = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
            .getOrElse { return@withContext Result.failure(it) }
        val secret = rawSecret.trim()

        runCatching {
            when (config.protocol) {
                MediaServerProtocol.SUN_SERVER -> fetchSunCatalog(
                    baseUrl = baseUrl,
                    token = secret,
                    library = config.libraryQuality.wireValue,
                    initialSince = sinceCursor
                )
                MediaServerProtocol.SUBSONIC -> CatalogFetchResult(
                    tracks = fetchSubsonicCatalog(baseUrl, config.username.trim(), secret),
                    nextCursor = System.currentTimeMillis()
                )
                MediaServerProtocol.JELLYFIN -> CatalogFetchResult(
                    tracks = fetchJellyfinCatalog(baseUrl, secret),
                    nextCursor = System.currentTimeMillis()
                )
                MediaServerProtocol.PLEX -> CatalogFetchResult(
                    tracks = fetchPlexCatalog(baseUrl, secret),
                    nextCursor = System.currentTimeMillis()
                )
            }
        }
    }

    fun buildStreamUrl(config: MediaServerConfig, rawSecret: String, itemId: String): String? {
        val baseUrl = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
            .getOrNull() ?: return null
        val secret = rawSecret.trim()
        val encodedId = URLEncoder.encode(itemId, "UTF-8")
        return when (config.protocol) {
            // ANDROID_GUIDE.md §5: GET /api/items/{item.id}/file with Authorization: Bearer <token> header in ExoPlayer
            MediaServerProtocol.SUN_SERVER -> "$baseUrl/api/items/$encodedId/file"
            MediaServerProtocol.SUBSONIC -> {
                "$baseUrl/rest/stream.view?id=$encodedId&${subsonicAuthQuery(config.username.trim(), secret)}"
            }
            MediaServerProtocol.JELLYFIN -> {
                "$baseUrl/Audio/$encodedId/stream?static=true&api_key=${URLEncoder.encode(secret, "UTF-8")}"
            }
            MediaServerProtocol.PLEX -> {
                val encToken = URLEncoder.encode(secret, "UTF-8")
                if (itemId.startsWith("/")) {
                    val sep = if ('?' in itemId) '&' else '?'
                    "$baseUrl$itemId${sep}X-Plex-Token=$encToken"
                } else {
                    "$baseUrl/library/parts/$encodedId/file?X-Plex-Token=$encToken"
                }
            }
        }
    }

    suspend fun fetchArtworkBytes(config: MediaServerConfig, rawSecret: String, coverArtId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            if (coverArtId.isBlank()) return@withContext null
            val baseUrl = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
                .getOrNull() ?: return@withContext null
            val secret = rawSecret.trim()
            val encodedId = URLEncoder.encode(coverArtId, "UTF-8")
            val urlStr = when (config.protocol) {
                // ANDROID_GUIDE.md §5: GET /api/items/{item.id}/cover with Authorization: Bearer <token>
                MediaServerProtocol.SUN_SERVER -> "$baseUrl/api/items/$encodedId/cover"
                MediaServerProtocol.SUBSONIC -> "$baseUrl/rest/getCoverArt.view?id=$encodedId&size=512&${subsonicAuthQuery(config.username.trim(), secret)}"
                MediaServerProtocol.JELLYFIN -> "$baseUrl/Items/$encodedId/Images/Primary?maxWidth=512&api_key=${URLEncoder.encode(secret, "UTF-8")}"
                MediaServerProtocol.PLEX -> {
                    val encToken = URLEncoder.encode(secret, "UTF-8")
                    if (coverArtId.startsWith("/")) {
                        val sep = if ('?' in coverArtId) '&' else '?'
                        "$baseUrl$coverArtId${sep}X-Plex-Token=$encToken"
                    } else {
                        "$baseUrl/library/metadata/$encodedId/thumb?X-Plex-Token=$encToken"
                    }
                }
            }
            runCatching {
                val conn = openConnection(
                    urlStr = urlStr,
                    bearerToken = if (config.protocol == MediaServerProtocol.SUN_SERVER) secret else null,
                    plexToken = if (config.protocol == MediaServerProtocol.PLEX) secret else null
                ).apply {
                    useCaches = false
                    setRequestProperty("Cache-Control", "no-cache")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    readBoundedBytes(conn, MAX_ARTWORK_BYTES)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }

    suspend fun fetchLyrics(config: MediaServerConfig, rawSecret: String, itemId: String): String? =
        withContext(Dispatchers.IO) {
            val baseUrl = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
                .getOrNull() ?: return@withContext null
            val secret = rawSecret.trim()
            val encodedId = URLEncoder.encode(itemId, "UTF-8")
            runCatching {
                when (config.protocol) {
                    // ANDROID_GUIDE.md §4: GET /api/items/{itemId}/lyrics returns enhanced LRC text (200) or 404
                    MediaServerProtocol.SUN_SERVER -> {
                        val conn = openConnection("$baseUrl/api/items/$encodedId/lyrics", bearerToken = secret)
                        try {
                            when (conn.responseCode) {
                                200 -> String(readBoundedBytes(conn, 2 * 1024 * 1024), Charsets.UTF_8).takeIf { it.isNotBlank() }
                                404 -> null
                                else -> null
                            }
                        } finally {
                            conn.disconnect()
                        }
                    }
                    MediaServerProtocol.SUBSONIC -> {
                        val json = httpGetJson("$baseUrl/rest/getLyricsBySongId.view?id=$encodedId&${subsonicAuthQuery(config.username.trim(), secret)}")
                        val list = json.optJSONObject("subsonic-response")
                            ?.optJSONObject("lyricsList")
                            ?.optJSONArray("structuredLyrics")
                        val first = list?.optJSONObject(0) ?: return@runCatching null
                        val lines = first.optJSONArray("line") ?: return@runCatching null
                        buildString {
                            for (i in 0 until lines.length()) {
                                val line = lines.optJSONObject(i) ?: continue
                                val startMs = line.optLong("start", -1L)
                                val value = line.optString("value").trim()
                                if (value.isEmpty()) continue
                                if (startMs >= 0L) {
                                    val mins = (startMs / 60_000L).toString().padStart(2, '0')
                                    val secs = ((startMs % 60_000L) / 1000L).toString().padStart(2, '0')
                                    val centis = ((startMs % 1000L) / 10L).toString().padStart(2, '0')
                                    appendLine("[$mins:$secs.$centis]$value")
                                } else {
                                    appendLine(value)
                                }
                            }
                        }.takeIf { it.isNotBlank() }
                    }
                    MediaServerProtocol.JELLYFIN, MediaServerProtocol.PLEX -> null
                }
            }.getOrNull()
        }

    /**
     * Resumable download into [destFile] using a `.part` temp file and HTTP Range header
     * (matching ANDROID_GUIDE.md §4).
     */
    suspend fun downloadAudioFile(
        config: MediaServerConfig,
        rawSecret: String,
        itemId: String,
        destFile: File,
        expectedSize: Long = -1L
    ): Boolean = withContext(Dispatchers.IO) {
        val streamUrl = buildStreamUrl(config, rawSecret, itemId) ?: return@withContext false
        val secret = rawSecret.trim()
        runCatching {
            destFile.parentFile?.mkdirs()
            val partFile = File(destFile.parentFile, "${destFile.name}.part")
            var have = if (partFile.exists()) partFile.length() else 0L
            if (expectedSize > 0L && have > expectedSize) {
                partFile.delete()
                have = 0L
            }

            if (expectedSize <= 0L || have < expectedSize) {
                var attemptedReset = false
                while (true) {
                    val conn = openConnection(
                        urlStr = streamUrl,
                        bearerToken = if (config.protocol == MediaServerProtocol.SUN_SERVER) secret else null
                    )
                    if (have > 0L && config.protocol == MediaServerProtocol.SUN_SERVER) {
                        conn.setRequestProperty("Range", "bytes=$have-")
                    }
                    val code = try {
                        val status = conn.responseCode
                        if (status == 200 || status == 206) {
                            val append = status == 206
                            BufferedInputStream(conn.inputStream).use { input ->
                                FileOutputStream(partFile, append).use { output ->
                                    input.copyTo(output, bufferSize = 64 * 1024)
                                }
                            }
                        }
                        status
                    } finally {
                        conn.disconnect()
                    }
                    if (code == 416 && have > 0L && !attemptedReset) {
                        partFile.delete()
                        have = 0L
                        attemptedReset = true
                        continue
                    }
                    if (code != 200 && code != 206) return@runCatching false
                    break
                }
            }

            if (expectedSize > 0L && partFile.length() != expectedSize) {
                return@runCatching false
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                partFile.delete()
            }
            destFile.exists() && destFile.length() > 0L
        }.getOrDefault(false)
    }

    /**
     * Paginated custom HTTP catalog sync via `GET /api/items?library=<lowres|hires>&since=<cursor>&limit=500`.
     */
    private fun fetchSunCatalog(
        baseUrl: String,
        token: String,
        library: String,
        initialSince: Long
    ): CatalogFetchResult {
        val collected = mutableListOf<RemoteCatalogTrack>()
        var cursor = initialSince
        var safetyPages = 0

        while (safetyPages < 200) {
            safetyPages++
            val url = "$baseUrl/api/items?library=${URLEncoder.encode(library, "UTF-8")}&since=$cursor&limit=500"
            val page = httpGetJson(url, bearerToken = token)
            val arr = page.optJSONArray("items") ?: JSONArray()

            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val kind = item.optString("kind", "audio")
                val deleted = item.optBoolean("deleted", false)
                if (!deleted && kind != "audio") continue

                val itemId = firstNonBlank(item, "id") ?: continue
                val songId = firstNonBlank(item, "song_id") ?: itemId
                val relPath = firstNonBlank(item, "rel_path").orEmpty()
                val size = item.optLong("size", 0L)
                val meta = item.optJSONObject("meta") ?: JSONObject()

                val fallbackTitle = relPath.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Untitled" }
                val durationSec = meta.optDouble("duration", 0.0)
                val durationMs = if (durationSec.isNaN() || durationSec <= 0.0) 0L else (durationSec * 1000.0).toLong()
                val rawBitrate = meta.optInt("bitrate", 0)
                val bitRateKbps = when {
                    rawBitrate <= 0 -> null
                    rawBitrate > 10_000 -> rawBitrate / 1000
                    else -> rawBitrate
                }

                collected.add(
                    RemoteCatalogTrack(
                        itemId = itemId,
                        songId = songId,
                        relPath = relPath,
                        fileSize = size,
                        deleted = deleted,
                        title = firstNonBlank(meta, "title") ?: fallbackTitle,
                        artist = firstNonBlank(meta, "artist") ?: "Unknown Artist",
                        albumArtist = firstNonBlank(meta, "album_artist", "albumArtist"),
                        album = firstNonBlank(meta, "album") ?: "Unknown Album",
                        genre = firstNonBlank(meta, "genre").orEmpty(),
                        language = firstNonBlank(meta, "language", "lang"),
                        year = meta.optInt("year", 0).takeIf { it > 0 },
                        trackNumber = meta.optInt("track_no", 0).takeIf { it > 0 },
                        durationMs = durationMs,
                        codec = firstNonBlank(meta, "codec")?.uppercase()
                            ?: relPath.substringAfterLast('.', "").uppercase().takeIf { it.isNotBlank() },
                        bitRateKbps = bitRateKbps,
                        sampleRate = meta.optDouble("sample_rate", 0.0).takeIf { !it.isNaN() && it > 0.0 },
                        bitDepth = meta.optInt("bit_depth", 0).takeIf { it > 0 },
                        coverArtId = itemId,
                        hasLyrics = meta.optBoolean("has_lyrics", false),
                        lyricsHash = firstNonBlank(meta, "lyrics_hash", "lyricsHash"),
                        coverHash = firstNonBlank(meta, "cover_hash", "coverHash", "artwork_hash", "cover_art_hash")
                    )
                )
            }

            val nextSince = page.optLong("next_since", cursor)
            val more = page.optBoolean("more", false)
            cursor = nextSince
            if (!more) break
        }

        return CatalogFetchResult(tracks = collected, nextCursor = cursor)
    }

    private fun fetchSubsonicCatalog(baseUrl: String, username: String, password: String): List<RemoteCatalogTrack> {
        val auth = subsonicAuthQuery(username, password)
        val tracks = mutableListOf<RemoteCatalogTrack>()
        val pageSize = 200
        var offset = 0
        var safetyPages = 0

        while (safetyPages < 200) {
            safetyPages++
            val albumsResp = httpGetJson("$baseUrl/rest/getAlbumList2.view?type=alphabeticalByName&size=$pageSize&offset=$offset&$auth")
            val subResp = albumsResp.optJSONObject("subsonic-response")
            val status = subResp?.optString("status")
            if (status != null && status != "ok") {
                val msg = subResp.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "Subsonic request failed." }
                throw IllegalStateException(msg)
            }
            val albumList = subResp
                ?.optJSONObject("albumList2")
                ?.optJSONArray("album")
                ?: break
            if (albumList.length() == 0) break

            for (i in 0 until albumList.length()) {
                val albumObj = albumList.optJSONObject(i) ?: continue
                val albumId = albumObj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val albumDetail = runCatching {
                    httpGetJson("$baseUrl/rest/getAlbum.view?id=${URLEncoder.encode(albumId, "UTF-8")}&$auth")
                }.getOrNull() ?: continue
                val songs = albumDetail.optJSONObject("subsonic-response")
                    ?.optJSONObject("album")
                    ?.optJSONArray("song") ?: continue

                for (s in 0 until songs.length()) {
                    val song = songs.optJSONObject(s) ?: continue
                    val id = song.optString("id").takeIf { it.isNotBlank() } ?: continue
                    tracks.add(
                        RemoteCatalogTrack(
                            itemId = id,
                            songId = id,
                            relPath = song.optString("path", ""),
                            fileSize = song.optLong("size", 0L),
                            deleted = false,
                            title = song.optString("title", "Untitled"),
                            artist = song.optString("artist", "Unknown Artist"),
                            albumArtist = albumObj.optString("artist").takeIf { it.isNotBlank() },
                            album = song.optString("album", albumObj.optString("name", "Unknown Album")),
                            genre = song.optString("genre", ""),
                            language = null,
                            year = song.optInt("year", 0).takeIf { it > 0 },
                            trackNumber = song.optInt("track", 0).takeIf { it > 0 },
                            durationMs = song.optLong("duration", 0L) * 1000L,
                            codec = song.optString("suffix").uppercase().takeIf { it.isNotBlank() },
                            bitRateKbps = song.optInt("bitRate", 0).takeIf { it > 0 },
                            sampleRate = song.optDouble("samplingRate", 0.0).takeIf { it > 0.0 },
                            bitDepth = song.optInt("bitDepth", 0).takeIf { it > 0 },
                            coverArtId = song.optString("coverArt").takeIf { it.isNotBlank() },
                            hasLyrics = false,
                            lyricsHash = null
                        )
                    )
                }
            }

            if (albumList.length() < pageSize) break
            offset += albumList.length()
        }
        return tracks
    }

    private fun fetchJellyfinCatalog(baseUrl: String, apiKey: String): List<RemoteCatalogTrack> {
        val collected = mutableListOf<RemoteCatalogTrack>()
        val pageSize = 500
        var startIndex = 0
        var safetyPages = 0

        while (safetyPages < 200) {
            safetyPages++
            val resp = httpGetJson(
                "$baseUrl/Items?IncludeItemTypes=Audio&Recursive=true&Fields=Genres,MediaSources&StartIndex=$startIndex&Limit=$pageSize",
                jellyfinToken = apiKey
            )
            val items = resp.optJSONArray("Items") ?: break
            if (items.length() == 0) break

            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                val id = obj.optString("Id").takeIf { it.isNotBlank() } ?: continue
                val artists = obj.optJSONArray("Artists")
                val primaryArtist = if (artists != null && artists.length() > 0) artists.optString(0) else obj.optString("AlbumArtist", "Unknown Artist")
                val genres = obj.optJSONArray("Genres")
                val primaryGenre = if (genres != null && genres.length() > 0) genres.optString(0) else ""
                val runTimeTicks = obj.optLong("RunTimeTicks", 0L)
                collected += RemoteCatalogTrack(
                    itemId = id,
                    songId = id,
                    relPath = "",
                    fileSize = 0L,
                    deleted = false,
                    title = obj.optString("Name", "Untitled"),
                    artist = primaryArtist.ifBlank { "Unknown Artist" },
                    albumArtist = obj.optString("AlbumArtist").takeIf { it.isNotBlank() },
                    album = obj.optString("Album", "Unknown Album"),
                    genre = primaryGenre,
                    language = null,
                    year = obj.optInt("ProductionYear", 0).takeIf { it > 0 },
                    trackNumber = obj.optInt("IndexNumber", 0).takeIf { it > 0 },
                    durationMs = runTimeTicks / 10_000L,
                    codec = obj.optString("Container").uppercase().takeIf { it.isNotBlank() },
                    bitRateKbps = null,
                    sampleRate = null,
                    bitDepth = null,
                    coverArtId = id,
                    hasLyrics = false,
                    lyricsHash = null
                )
            }

            val totalCount = resp.optInt("TotalRecordCount", 0)
            startIndex += items.length()
            if (items.length() < pageSize || (totalCount > 0 && startIndex >= totalCount)) break
        }
        return collected
    }

    private fun fetchPlexCatalog(baseUrl: String, plexToken: String): List<RemoteCatalogTrack> {
        val sectionsResp = httpGetJson("$baseUrl/library/sections", plexToken = plexToken)
        val dirs = sectionsResp.optJSONObject("MediaContainer")?.optJSONArray("Directory") ?: return emptyList()
        val collected = mutableListOf<RemoteCatalogTrack>()
        for (i in 0 until dirs.length()) {
            val dir = dirs.optJSONObject(i) ?: continue
            if (!dir.optString("type").equals("artist", ignoreCase = true)) continue
            val sectionKey = dir.optString("key").takeIf { it.isNotBlank() } ?: continue
            var start = 0
            val pageSize = 500
            var safety = 0
            while (safety < 40) {
                safety++
                val pageResp = httpGetJson(
                    "$baseUrl/library/sections/${URLEncoder.encode(sectionKey, "UTF-8")}/all?type=10&X-Plex-Container-Start=$start&X-Plex-Container-Size=$pageSize",
                    plexToken = plexToken
                )
                val parsed = parsePlexCatalogJson(pageResp)
                if (parsed.isEmpty()) break
                collected += parsed
                val totalSize = pageResp.optJSONObject("MediaContainer")?.optInt("totalSize", 0) ?: 0
                start += parsed.size
                if (parsed.size < pageSize || (totalSize > 0 && start >= totalSize)) break
            }
        }
        return collected
    }

    internal fun parsePlexCatalogJson(root: JSONObject): List<RemoteCatalogTrack> {
        val metaArr = root.optJSONObject("MediaContainer")?.optJSONArray("Metadata") ?: return emptyList()
        val list = mutableListOf<RemoteCatalogTrack>()
        for (i in 0 until metaArr.length()) {
            val obj = metaArr.optJSONObject(i) ?: continue
            val ratingKey = obj.optString("ratingKey").takeIf { it.isNotBlank() } ?: continue
            val media = obj.optJSONArray("Media")?.optJSONObject(0)
            val part = media?.optJSONArray("Part")?.optJSONObject(0)
            val partKey = part?.optString("key")?.takeIf { it.isNotBlank() } ?: ratingKey
            val filePath = part?.optString("file", "").orEmpty()
            val fileSize = part?.optLong("size", 0L) ?: 0L
            val albumArtist = obj.optString("grandparentTitle").takeIf { it.isNotBlank() }
            val trackArtist = obj.optString("originalTitle").takeIf { it.isNotBlank() }
                ?: albumArtist
                ?: "Unknown Artist"
            val album = obj.optString("parentTitle").takeIf { it.isNotBlank() } ?: "Unknown Album"
            val year = obj.optInt("parentYear", 0).takeIf { it > 0 }
                ?: obj.optInt("year", 0).takeIf { it > 0 }
            val codec = media?.optString("audioCodec")?.uppercase()?.takeIf { it.isNotBlank() }
                ?: part?.optString("container")?.uppercase()?.takeIf { it.isNotBlank() }
            val bitrate = media?.optInt("bitrate", 0)?.takeIf { it > 0 }
            val thumb = obj.optString("thumb").takeIf { it.isNotBlank() }
                ?: obj.optString("parentThumb").takeIf { it.isNotBlank() }
            val genre = obj.optJSONArray("Genre")?.optJSONObject(0)?.optString("tag").orEmpty()

            list += RemoteCatalogTrack(
                itemId = partKey,
                songId = "plex_$ratingKey",
                relPath = filePath,
                fileSize = fileSize,
                deleted = false,
                title = obj.optString("title", "Untitled").ifBlank { "Untitled" },
                artist = trackArtist,
                albumArtist = albumArtist,
                album = album,
                genre = genre,
                language = null,
                year = year,
                trackNumber = obj.optInt("index", 0).takeIf { it > 0 },
                durationMs = obj.optLong("duration", 0L),
                codec = codec,
                bitRateKbps = bitrate,
                sampleRate = null,
                bitDepth = null,
                coverArtId = thumb,
                hasLyrics = false,
                lyricsHash = null
            )
        }
        return list
    }

    private fun subsonicAuthQuery(username: String, password: String): String {
        val salt = UUID.randomUUID().toString().take(8)
        val md5 = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val u = URLEncoder.encode(username, "UTF-8")
        return "u=$u&t=$md5&s=$salt&v=1.16.1&c=SunMusicAndroid&f=json"
    }

    private fun httpGetJson(
        urlStr: String,
        bearerToken: String? = null,
        jellyfinToken: String? = null,
        plexToken: String? = null
    ): JSONObject {
        val conn = openConnection(
            urlStr = urlStr,
            method = "GET",
            bearerToken = bearerToken,
            jellyfinToken = jellyfinToken,
            plexToken = plexToken
        )
        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                throw IllegalStateException("HTTP $code Unauthorized — check your server token.")
            }
            if (code == 502 || code == 503 || code == 504) {
                throw IllegalStateException("HTTP $code — Proxy reached the host, but the media server is not responding.")
            }
            if (code !in 200..299) {
                throw IllegalStateException("Server returned HTTP $code")
            }
            val bytes = readBoundedBytes(conn, MAX_JSON_BYTES)
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(
        urlStr: String,
        method: String = "GET",
        bearerToken: String? = null,
        jellyfinToken: String? = null,
        plexToken: String? = null
    ): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "SunMusicAndroid/0.1")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer ${bearerToken.trim()}")
            }
            if (!jellyfinToken.isNullOrBlank()) {
                setRequestProperty("X-Emby-Token", jellyfinToken.trim())
            }
            if (!plexToken.isNullOrBlank()) {
                setRequestProperty("X-Plex-Token", plexToken.trim())
                setRequestProperty("X-Plex-Product", "Sun Music")
                setRequestProperty("X-Plex-Client-Identifier", "sun-music-android")
            }
        }
        return conn
    }

    private fun readBoundedBytes(conn: HttpURLConnection, maxBytes: Int): ByteArray {
        BufferedInputStream(conn.inputStream).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalStateException("Response exceeded safety limit (${maxBytes / (1024 * 1024)} MB).")
                }
                out.write(buf, 0, read)
            }
            return out.toByteArray()
        }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val s = obj.optString(k).trim()
                if (s.isNotEmpty() && s != "null") return s
            }
        }
        return null
    }
}
