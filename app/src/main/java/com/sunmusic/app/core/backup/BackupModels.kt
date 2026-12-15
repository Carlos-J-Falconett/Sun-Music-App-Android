package com.sunmusic.app.core.backup

import com.sunmusic.app.core.model.AccentPreset
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.AppearanceMode
import com.sunmusic.app.core.model.ArtworkColorMode
import com.sunmusic.app.core.model.BackgroundStyle
import com.sunmusic.app.core.model.EqPreset
import com.sunmusic.app.core.model.PaperPreset
import com.sunmusic.app.core.model.ShelfMaterial
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.core.model.SpaceCollectionStyle
import com.sunmusic.app.core.model.SpaceStatsBackground
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.VisualizerStyle
import com.sunmusic.app.core.stats.YearlyRecap
import com.sunmusic.app.core.stats.YearlyRecapJsonCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs

enum class BackupImportMode {
    MERGE,
    REPLACE
}

data class BackupProgressState(
    val isRunning: Boolean = false,
    val phase: String = "",
    val completed: Int = 0,
    val total: Int = 0,
    val lastSummary: String? = null
)

data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String = "0.1.0",
    val exportedAtMs: Long = System.currentTimeMillis(),
    val trackStateCount: Int = 0,
    val playlistCount: Int = 0,
    val favoriteCount: Int = 0,
    val listenSessionCount: Int = 0,
    val hiddenArtistCount: Int = 0,
    val artistImageCount: Int = 0,
    val lyricsCount: Int = 0,
    val artworkCount: Int = 0,
    val yearlyRecapCount: Int = 0,
    val includesSettings: Boolean = true
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class BackupTrackState(
    val originalTrackId: String,
    val songId: String?,
    val relativePath: String?,
    val title: String,
    val artist: String,
    val albumArtist: String?,
    val album: String,
    val durationMs: Long,
    val favorite: Boolean,
    val favoritedAt: Long?,
    val genreOverride: String?,
    val autoGenre: String?,
    val language: String?,
    val languageOverride: String?,
    val artworkKey: String?,
    val eqGainsDb: List<Float>?
)

data class BackupPlaylistEntry(
    val position: Int,
    val originalTrackId: String,
    val songId: String? = null,
    val relativePath: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L
)

data class BackupPlaylist(
    val id: String,
    val name: String,
    val coverStyle: String,
    val createdAt: Long,
    val updatedAt: Long,
    val entries: List<BackupPlaylistEntry>
)

data class BackupListenSession(
    val id: String,
    val trackId: String,
    val trackTitle: String,
    val artist: String,
    val album: String,
    val effectiveGenre: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationHeardMs: Long,
    val trackDurationMs: Long,
    val qualifiedPlay: Boolean
)

data class BackupHiddenArtist(
    val normalizedName: String,
    val displayName: String,
    val hiddenAt: Long
)

data class BackupArtistGroupLink(
    val groupName: String,
    val memberName: String,
    val source: String
)

data class BackupArtistImage(
    val artistName: String,
    val artworkKey: String?,
    val backdropStyle: String?
)

data class BackupLyricsEntry(
    val trackId: String,
    val sourceName: String,
    val isSynchronized: Boolean,
    val rawContent: String,
    val contentHash: String?,
    val updatedAt: Long
)

data class BackupPayload(
    val manifest: BackupManifest,
    val tracks: List<BackupTrackState>,
    val playlists: List<BackupPlaylist>,
    val listenSessions: List<BackupListenSession>,
    val hiddenArtists: List<BackupHiddenArtist>,
    val artistGroupLinks: List<BackupArtistGroupLink>,
    val artistImages: List<BackupArtistImage>,
    val lyrics: List<BackupLyricsEntry>,
    val yearlyRecaps: List<YearlyRecap> = emptyList(),
    val settings: AppSettings?
)

data class BackupImportSummary(
    val matchedTracks: Int,
    val deferredTracks: Int,
    val playlistsRestored: Int,
    val sessionsRestored: Int,
    val artworkRestored: Int,
    val lyricsRestored: Int,
    val yearlyRecapsRestored: Int = 0,
    val settingsRestored: Boolean
) {
    fun formatMessage(): String = buildString {
        append("Restored $playlistsRestored playlist(s), $sessionsRestored play(s), $matchedTracks song state(s)")
        if (yearlyRecapsRestored > 0) {
            append(" · $yearlyRecapsRestored recap(s)")
        }
        if (deferredTracks > 0) {
            append(" · $deferredTracks waiting for songs to be added")
        }
        if (artworkRestored > 0) {
            append(" · $artworkRestored image(s)")
        }
        if (settingsRestored) {
            append(" · settings applied")
        }
    }
}

data class PendingPlaylistMembership(
    val playlistId: String,
    val position: Int
)

/**
 * Multi-tier deterministic track matcher for cross-device backup restoration.
 * Matches imported backup track fingerprints against the local device's track catalog even when
 * UUIDs differ across devices, folder paths, or media servers.
 */
object TrackMatcher {
    private const val DURATION_TOLERANCE_MS = 3_500L

    fun normalize(value: String?): String =
        value.orEmpty()
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ")

    fun fingerprint(title: String, artist: String): String =
        "${normalize(title)}::${normalize(artist)}"

    fun fileNameOf(relativePath: String?): String =
        relativePath.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .lowercase(Locale.ROOT)

    class Index(catalog: List<Track>) {
        private val byId = catalog.associateBy { it.id }
        private val bySongId = HashMap<String, Track>()
        private val byFileName = HashMap<String, MutableList<Track>>()
        private val byTitleArtistAlbum = HashMap<String, MutableList<Track>>()
        private val byTitleArtist = HashMap<String, MutableList<Track>>()

        init {
            for (t in catalog) {
                t.songId?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let {
                    bySongId.putIfAbsent(it, t)
                }
                val fileName = fileNameOf(t.relativePath)
                if (fileName.isNotEmpty()) {
                    byFileName.getOrPut(fileName) { mutableListOf() }.add(t)
                }
                val normTitle = normalize(t.title)
                if (normTitle.isNotEmpty()) {
                    val normAlbum = normalize(t.album)
                    val normOwner = normalize(t.ownerArtist)
                    val normArtist = normalize(t.artist)
                    if (normOwner.isNotEmpty()) {
                        byTitleArtistAlbum.getOrPut("$normTitle::$normOwner::$normAlbum") { mutableListOf() }.add(t)
                        byTitleArtist.getOrPut("$normTitle::$normOwner") { mutableListOf() }.add(t)
                    }
                    if (normArtist.isNotEmpty() && normArtist != normOwner) {
                        byTitleArtistAlbum.getOrPut("$normTitle::$normArtist::$normAlbum") { mutableListOf() }.add(t)
                        byTitleArtist.getOrPut("$normTitle::$normArtist") { mutableListOf() }.add(t)
                    }
                }
            }
        }

        fun match(
            originalTrackId: String?,
            songId: String?,
            relativePath: String?,
            title: String,
            artist: String,
            album: String,
            durationMs: Long
        ): Track? {
            if (!originalTrackId.isNullOrBlank()) {
                byId[originalTrackId]?.let { return it }
            }
            val cleanSongId = songId?.trim()?.lowercase(Locale.ROOT)
            if (!cleanSongId.isNullOrEmpty()) {
                bySongId[cleanSongId]?.let { return it }
            }
            val fileName = fileNameOf(relativePath)
            if (fileName.isNotEmpty()) {
                pickBest(byFileName[fileName], durationMs, requireDurationMatch = false)?.let { return it }
            }
            val normTitle = normalize(title)
            val normArtist = normalize(artist)
            val normAlbum = normalize(album)
            if (normTitle.isEmpty() || normArtist.isEmpty()) return null

            if (normAlbum.isNotEmpty() && normAlbum != "unknown album") {
                pickBest(byTitleArtistAlbum["$normTitle::$normArtist::$normAlbum"], durationMs, requireDurationMatch = false)
                    ?.let { return it }
            }
            return pickBest(byTitleArtist["$normTitle::$normArtist"], durationMs, requireDurationMatch = true)
        }

        private fun pickBest(
            candidates: List<Track>?,
            targetDurationMs: Long,
            requireDurationMatch: Boolean
        ): Track? {
            if (candidates.isNullOrEmpty()) return null
            if (targetDurationMs <= 0L) {
                return if (!requireDurationMatch || candidates.size == 1) candidates.first() else null
            }
            val matchingDuration = candidates.filter { c ->
                c.durationMs <= 0L || abs(c.durationMs - targetDurationMs) <= DURATION_TOLERANCE_MS
            }
            if (matchingDuration.isNotEmpty()) {
                return matchingDuration.minByOrNull { c ->
                    if (c.durationMs <= 0L) Long.MAX_VALUE else abs(c.durationMs - targetDurationMs)
                }
            }
            return if (!requireDurationMatch && candidates.size == 1) candidates.first() else null
        }
    }
}

object BackupJsonCodec {

    fun encodeManifest(manifest: BackupManifest): String = JSONObject().apply {
        put("schemaVersion", manifest.schemaVersion)
        put("appVersion", manifest.appVersion)
        put("exportedAtMs", manifest.exportedAtMs)
        put("trackStateCount", manifest.trackStateCount)
        put("playlistCount", manifest.playlistCount)
        put("favoriteCount", manifest.favoriteCount)
        put("listenSessionCount", manifest.listenSessionCount)
        put("hiddenArtistCount", manifest.hiddenArtistCount)
        put("artistImageCount", manifest.artistImageCount)
        put("lyricsCount", manifest.lyricsCount)
        put("artworkCount", manifest.artworkCount)
        put("yearlyRecapCount", manifest.yearlyRecapCount)
        put("includesSettings", manifest.includesSettings)
    }.toString(2)

    fun decodeManifest(raw: String): BackupManifest {
        val obj = JSONObject(raw)
        return BackupManifest(
            schemaVersion = obj.optInt("schemaVersion", BackupManifest.CURRENT_SCHEMA_VERSION),
            appVersion = obj.optClean("appVersion") ?: "0.1.0",
            exportedAtMs = obj.optLong("exportedAtMs", System.currentTimeMillis()),
            trackStateCount = obj.optInt("trackStateCount", 0),
            playlistCount = obj.optInt("playlistCount", 0),
            favoriteCount = obj.optInt("favoriteCount", 0),
            listenSessionCount = obj.optInt("listenSessionCount", 0),
            hiddenArtistCount = obj.optInt("hiddenArtistCount", 0),
            artistImageCount = obj.optInt("artistImageCount", 0),
            lyricsCount = obj.optInt("lyricsCount", 0),
            artworkCount = obj.optInt("artworkCount", 0),
            yearlyRecapCount = obj.optInt("yearlyRecapCount", 0),
            includesSettings = obj.optBoolean("includesSettings", false)
        )
    }

    fun encodePayload(payload: BackupPayload): String = JSONObject().apply {
        put("manifest", JSONObject(encodeManifest(payload.manifest)))
        put("tracks", JSONArray().apply {
            payload.tracks.forEach { t ->
                put(JSONObject().apply {
                    put("originalTrackId", t.originalTrackId)
                    putNullable("songId", t.songId)
                    putNullable("relativePath", t.relativePath)
                    put("title", t.title)
                    put("artist", t.artist)
                    putNullable("albumArtist", t.albumArtist)
                    put("album", t.album)
                    put("durationMs", t.durationMs)
                    put("favorite", t.favorite)
                    if (t.favoritedAt != null) put("favoritedAt", t.favoritedAt)
                    putNullable("genreOverride", t.genreOverride)
                    putNullable("autoGenre", t.autoGenre)
                    putNullable("language", t.language)
                    putNullable("languageOverride", t.languageOverride)
                    putNullable("artworkKey", t.artworkKey)
                    if (t.eqGainsDb != null && t.eqGainsDb.size == 10) {
                        put("eqGainsDb", JSONArray().apply { t.eqGainsDb.forEach { put(it.toDouble()) } })
                    }
                })
            }
        })
        put("playlists", JSONArray().apply {
            payload.playlists.forEach { pl ->
                put(JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("coverStyle", pl.coverStyle)
                    put("createdAt", pl.createdAt)
                    put("updatedAt", pl.updatedAt)
                    put("entries", JSONArray().apply {
                        pl.entries.forEach { e ->
                            put(JSONObject().apply {
                                put("position", e.position)
                                put("originalTrackId", e.originalTrackId)
                                putNullable("songId", e.songId)
                                putNullable("relativePath", e.relativePath)
                                put("title", e.title)
                                put("artist", e.artist)
                                put("album", e.album)
                                put("durationMs", e.durationMs)
                            })
                        }
                    })
                })
            }
        })
        put("listenSessions", JSONArray().apply {
            payload.listenSessions.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("trackId", s.trackId)
                    put("trackTitle", s.trackTitle)
                    put("artist", s.artist)
                    put("album", s.album)
                    put("effectiveGenre", s.effectiveGenre)
                    put("startedAt", s.startedAt)
                    put("endedAt", s.endedAt)
                    put("durationHeardMs", s.durationHeardMs)
                    put("trackDurationMs", s.trackDurationMs)
                    put("qualifiedPlay", s.qualifiedPlay)
                })
            }
        })
        put("hiddenArtists", JSONArray().apply {
            payload.hiddenArtists.forEach { h ->
                put(JSONObject().apply {
                    put("normalizedName", h.normalizedName)
                    put("displayName", h.displayName)
                    put("hiddenAt", h.hiddenAt)
                })
            }
        })
        put("artistGroupLinks", JSONArray().apply {
            payload.artistGroupLinks.forEach { g ->
                put(JSONObject().apply {
                    put("groupName", g.groupName)
                    put("memberName", g.memberName)
                    put("source", g.source)
                })
            }
        })
        put("artistImages", JSONArray().apply {
            payload.artistImages.forEach { img ->
                put(JSONObject().apply {
                    put("artistName", img.artistName)
                    putNullable("artworkKey", img.artworkKey)
                    putNullable("backdropStyle", img.backdropStyle)
                })
            }
        })
        put("lyrics", JSONArray().apply {
            payload.lyrics.forEach { l ->
                put(JSONObject().apply {
                    put("trackId", l.trackId)
                    put("sourceName", l.sourceName)
                    put("isSynchronized", l.isSynchronized)
                    put("rawContent", l.rawContent)
                    putNullable("contentHash", l.contentHash)
                    put("updatedAt", l.updatedAt)
                })
            }
        })
        if (payload.yearlyRecaps.isNotEmpty()) {
            put("yearlyRecaps", JSONArray().apply {
                payload.yearlyRecaps.forEach { r -> put(YearlyRecapJsonCodec.toJsonObject(r)) }
            })
        }
        payload.settings?.let { put("settings", encodeSettings(it)) }
    }.toString()

    fun decodePayload(raw: String): BackupPayload {
        val root = JSONObject(raw)
        val tracks = buildList {
            val arr = root.optJSONArray("tracks") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val origId = o.optClean("originalTrackId") ?: continue
                val eq = o.optJSONArray("eqGainsDb")?.let { eqArr ->
                    if (eqArr.length() == 10) {
                        List(10) { idx -> eqArr.optDouble(idx, 0.0).toFloat() }
                    } else null
                }
                add(
                    BackupTrackState(
                        originalTrackId = origId,
                        songId = o.optClean("songId"),
                        relativePath = o.optClean("relativePath"),
                        title = o.optClean("title").orEmpty(),
                        artist = o.optClean("artist").orEmpty(),
                        albumArtist = o.optClean("albumArtist"),
                        album = o.optClean("album").orEmpty(),
                        durationMs = o.optLong("durationMs", 0L),
                        favorite = o.optBoolean("favorite", false),
                        favoritedAt = if (o.has("favoritedAt") && !o.isNull("favoritedAt")) o.optLong("favoritedAt") else null,
                        genreOverride = o.optClean("genreOverride"),
                        autoGenre = o.optClean("autoGenre"),
                        language = o.optClean("language"),
                        languageOverride = o.optClean("languageOverride"),
                        artworkKey = o.optClean("artworkKey"),
                        eqGainsDb = eq
                    )
                )
            }
        }
        val playlists = buildList {
            val arr = root.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optClean("id") ?: continue
                val entriesArr = o.optJSONArray("entries") ?: JSONArray()
                val entries = buildList {
                    for (j in 0 until entriesArr.length()) {
                        val eo = entriesArr.optJSONObject(j) ?: continue
                        val tid = eo.optClean("originalTrackId") ?: continue
                        add(
                            BackupPlaylistEntry(
                                position = eo.optInt("position", j),
                                originalTrackId = tid,
                                songId = eo.optClean("songId"),
                                relativePath = eo.optClean("relativePath"),
                                title = eo.optClean("title").orEmpty(),
                                artist = eo.optClean("artist").orEmpty(),
                                album = eo.optClean("album").orEmpty(),
                                durationMs = eo.optLong("durationMs", 0L)
                            )
                        )
                    }
                }.sortedBy { it.position }
                add(
                    BackupPlaylist(
                        id = id,
                        name = o.optClean("name") ?: "Restored Playlist",
                        coverStyle = o.optClean("coverStyle") ?: "cdr_classic",
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
                        entries = entries
                    )
                )
            }
        }
        val sessions = buildList {
            val arr = root.optJSONArray("listenSessions") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optClean("id") ?: continue
                add(
                    BackupListenSession(
                        id = id,
                        trackId = o.optClean("trackId").orEmpty(),
                        trackTitle = o.optClean("trackTitle") ?: "Unknown Track",
                        artist = o.optClean("artist") ?: "Unknown Artist",
                        album = o.optClean("album") ?: "Unknown Album",
                        effectiveGenre = o.optClean("effectiveGenre") ?: "Unknown",
                        startedAt = o.optLong("startedAt", 0L),
                        endedAt = o.optLong("endedAt", 0L),
                        durationHeardMs = o.optLong("durationHeardMs", 0L),
                        trackDurationMs = o.optLong("trackDurationMs", 0L),
                        qualifiedPlay = o.optBoolean("qualifiedPlay", true)
                    )
                )
            }
        }
        val hiddenArtists = buildList {
            val arr = root.optJSONArray("hiddenArtists") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val norm = o.optClean("normalizedName") ?: continue
                add(
                    BackupHiddenArtist(
                        normalizedName = norm,
                        displayName = o.optClean("displayName") ?: norm,
                        hiddenAt = o.optLong("hiddenAt", System.currentTimeMillis())
                    )
                )
            }
        }
        val groupLinks = buildList {
            val arr = root.optJSONArray("artistGroupLinks") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val group = o.optClean("groupName") ?: continue
                val member = o.optClean("memberName") ?: continue
                add(
                    BackupArtistGroupLink(
                        groupName = group,
                        memberName = member,
                        source = o.optClean("source") ?: "backup"
                    )
                )
            }
        }
        val artistImages = buildList {
            val arr = root.optJSONArray("artistImages") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optClean("artistName") ?: continue
                add(
                    BackupArtistImage(
                        artistName = name,
                        artworkKey = o.optClean("artworkKey"),
                        backdropStyle = o.optClean("backdropStyle")
                    )
                )
            }
        }
        val lyrics = buildList {
            val arr = root.optJSONArray("lyrics") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val tid = o.optClean("trackId") ?: continue
                val rawContent = o.optString("rawContent", "")
                if (rawContent.isBlank()) continue
                add(
                    BackupLyricsEntry(
                        trackId = tid,
                        sourceName = o.optClean("sourceName") ?: "Restored lyrics",
                        isSynchronized = o.optBoolean("isSynchronized", false),
                        rawContent = rawContent,
                        contentHash = o.optClean("contentHash"),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
        }
        val yearlyRecaps = buildList {
            val arr = root.optJSONArray("yearlyRecaps") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                runCatching { YearlyRecapJsonCodec.fromJsonObject(o) }.getOrNull()?.let { add(it) }
            }
        }
        val settings = root.optJSONObject("settings")?.let(::decodeSettings)
        val manifest = root.optJSONObject("manifest")?.let { decodeManifest(it.toString()) }
            ?: BackupManifest(
                trackStateCount = tracks.size,
                playlistCount = playlists.size,
                favoriteCount = tracks.count { it.favorite },
                listenSessionCount = sessions.size,
                hiddenArtistCount = hiddenArtists.size,
                artistImageCount = artistImages.size,
                lyricsCount = lyrics.size,
                yearlyRecapCount = yearlyRecaps.size,
                includesSettings = settings != null
            )

        return BackupPayload(
            manifest = manifest,
            tracks = tracks,
            playlists = playlists,
            listenSessions = sessions,
            hiddenArtists = hiddenArtists,
            artistGroupLinks = groupLinks,
            artistImages = artistImages,
            lyrics = lyrics,
            yearlyRecaps = yearlyRecaps,
            settings = settings
        )
    }

    fun encodePlaylistMemberships(memberships: List<PendingPlaylistMembership>): String? {
        if (memberships.isEmpty()) return null
        return JSONArray().apply {
            memberships.forEach { m ->
                put(JSONObject().apply {
                    put("playlistId", m.playlistId)
                    put("position", m.position)
                })
            }
        }.toString()
    }

    fun decodePlaylistMemberships(raw: String?): List<PendingPlaylistMembership> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val plId = o.optClean("playlistId") ?: continue
                    add(PendingPlaylistMembership(playlistId = plId, position = o.optInt("position", 0)))
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeSettings(s: AppSettings): JSONObject = JSONObject().apply {
        put("appearanceMode", s.appearanceMode.name)
        put("backgroundStyle", s.backgroundStyle.name)
        put("shelfMaterial", s.shelfMaterial.name)
        put("shelfStyle", s.shelfStyle.name)
        put("shelfStyleSwitcher", s.shelfStyleSwitcher)
        put("accentPreset", s.accentPreset.name)
        put("paperPreset", s.paperPreset.name)
        put("discSpinningEnabled", s.discSpinningEnabled)
        put("nowPlayingTimeBarColorMode", s.nowPlayingTimeBarColorMode.name)
        put("nowPlayingButtonColorMode", s.nowPlayingButtonColorMode.name)
        put("visualizerColorMode", s.visualizerColorMode.name)
        put("visualizerStyle", s.visualizerStyle.name)
        put("visualizerEnabled", s.visualizerEnabled)
        put("reducedMotion", s.reducedMotion)
        put("landscapeRightMiniPlayer", s.landscapeRightMiniPlayer)
        put("hideBottomNowPlayingBar", s.hideBottomNowPlayingBar)
        put("previewYearlyRecapEarly", s.previewYearlyRecapEarly)
        put("constellationLibrary", s.constellationLibrary)
        put("constellationSongNamesOnPlanets", s.constellationSongNamesOnPlanets)
        put("constellationFavoritesOnly", s.constellationFavoritesOnly)
        put("constellationLetterIndex", s.constellationLetterIndex)
        put("constellationCollectionStyle", s.constellationCollectionStyle.name)
        put("constellationScienceBookPlaylists", s.constellationScienceBookPlaylists)
        put("constellationStatsBackground", s.constellationStatsBackground.name)
        put("libraryIncludesStreamable", s.libraryIncludesStreamable)
        put("eqEnabled", s.eqEnabled)
        if (s.globalEqGainsDb.size == 10) {
            put("globalEqGainsDb", JSONArray().apply { s.globalEqGainsDb.forEach { put(it.toDouble()) } })
        }
    }

    private fun decodeSettings(o: JSONObject): AppSettings {
        val gains = o.optJSONArray("globalEqGainsDb")?.let { arr ->
            if (arr.length() == 10) List(10) { i -> arr.optDouble(i, 0.0).toFloat() } else null
        } ?: EqPreset.FLAT.gainsDb
        return AppSettings(
            appearanceMode = enumOrDefault(o.optClean("appearanceMode"), AppearanceMode.AUTOMATIC),
            backgroundStyle = enumOrDefault(o.optClean("backgroundStyle"), BackgroundStyle.SOLID),
            shelfMaterial = enumOrDefault(o.optClean("shelfMaterial"), ShelfMaterial.WOOD),
            shelfStyle = enumOrDefault(o.optClean("shelfStyle"), ShelfStyle.STANDARD),
            shelfStyleSwitcher = o.optBoolean("shelfStyleSwitcher", false),
            accentPreset = enumOrDefault(o.optClean("accentPreset"), AccentPreset.AMBER),
            paperPreset = enumOrDefault(o.optClean("paperPreset"), PaperPreset.SAGE_PAPER),
            discSpinningEnabled = o.optBoolean("discSpinningEnabled", true),
            nowPlayingTimeBarColorMode = enumOrDefault(o.optClean("nowPlayingTimeBarColorMode"), ArtworkColorMode.DEFAULT),
            nowPlayingButtonColorMode = enumOrDefault(o.optClean("nowPlayingButtonColorMode"), ArtworkColorMode.DEFAULT),
            visualizerColorMode = enumOrDefault(o.optClean("visualizerColorMode"), ArtworkColorMode.DEFAULT),
            visualizerStyle = enumOrDefault(o.optClean("visualizerStyle"), VisualizerStyle.CANDLE_FLARE),
            visualizerEnabled = o.optBoolean("visualizerEnabled", true),
            reducedMotion = o.optBoolean("reducedMotion", false),
            landscapeRightMiniPlayer = o.optBoolean("landscapeRightMiniPlayer", false),
            hideBottomNowPlayingBar = o.optBoolean("hideBottomNowPlayingBar", false),
            previewYearlyRecapEarly = o.optBoolean("previewYearlyRecapEarly", false),
            constellationLibrary = o.optBoolean("constellationLibrary", false),
            constellationSongNamesOnPlanets = o.optBoolean("constellationSongNamesOnPlanets", false),
            constellationFavoritesOnly = o.optBoolean("constellationFavoritesOnly", false),
            constellationLetterIndex = o.optBoolean("constellationLetterIndex", true),
            constellationCollectionStyle = enumOrDefault(o.optClean("constellationCollectionStyle"), SpaceCollectionStyle.STELLAR_OBSERVATORY),
            constellationScienceBookPlaylists = o.optBoolean("constellationScienceBookPlaylists", true),
            constellationStatsBackground = enumOrDefault(o.optClean("constellationStatsBackground"), SpaceStatsBackground.GALAXY),
            libraryIncludesStreamable = o.optBoolean("libraryIncludesStreamable", true),
            eqEnabled = o.optBoolean("eqEnabled", false),
            globalEqGainsDb = gains
        )
    }

    private fun JSONObject.putNullable(key: String, value: String?) {
        if (!value.isNullOrBlank()) put(key, value)
    }

    private fun JSONObject.optClean(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, fallback: T): T {
        if (name.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
    }
}

data class DecodedBackupArchive(
    val manifest: BackupManifest,
    val payload: BackupPayload,
    val artworkByKey: Map<String, ByteArray>
)

/**
 * Pure-JVM ZIP serializer/deserializer for `.sunbackup.zip` archives with strict Zip-Slip and
 * zip-bomb limits so untrusted backup files cannot exhaust memory or write outside cache bounds.
 */
object BackupZipCodec {
    const val ENTRY_MANIFEST = "manifest.json"
    const val ENTRY_DATA = "data.json"
    const val ARTWORK_PREFIX = "artwork/"

    private const val MAX_ENTRIES = 10_000
    private const val MAX_JSON_BYTES = 32 * 1024 * 1024
    private const val MAX_ARTWORK_ENTRY_BYTES = 5 * 1024 * 1024
    private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 150L * 1024L * 1024L
    private val VALID_ARTWORK_ENTRY = Regex("""^artwork/([0-9a-f]{16,64})\.jpg$""")

    fun writeArchive(
        outputStream: OutputStream,
        payload: BackupPayload,
        artworkByKey: Map<String, ByteArray>
    ) {
        writeArchiveStreaming(
            outputStream = outputStream,
            payload = payload,
            artworkKeys = artworkByKey.keys,
            loadArtwork = { key -> artworkByKey[key] }
        )
    }

    /**
     * Streams artwork entries directly into [outputStream] one file at a time so large libraries
     * never hold all cover images in RAM simultaneously.
     */
    fun writeArchiveStreaming(
        outputStream: OutputStream,
        payload: BackupPayload,
        artworkKeys: Collection<String>,
        loadArtwork: (String) -> ByteArray?,
        onArtworkWritten: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): Int {
        var writtenArtwork = 0
        val total = artworkKeys.size
        ZipOutputStream(outputStream.buffered()).use { zos ->
            zos.putNextEntry(ZipEntry(ENTRY_MANIFEST))
            zos.write(BackupJsonCodec.encodeManifest(payload.manifest).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ENTRY_DATA))
            zos.write(BackupJsonCodec.encodePayload(payload).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            var processed = 0
            for (key in artworkKeys) {
                processed++
                val entryName = "$ARTWORK_PREFIX$key.jpg"
                if (!VALID_ARTWORK_ENTRY.matches(entryName)) continue
                val bytes = loadArtwork(key)
                if (bytes == null || bytes.isEmpty() || bytes.size > MAX_ARTWORK_ENTRY_BYTES) continue
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(bytes)
                zos.closeEntry()
                writtenArtwork++
                if (processed == 1 || processed % 10 == 0 || processed == total) {
                    onArtworkWritten(processed, total)
                }
            }
        }
        return writtenArtwork
    }

    fun inspectManifest(inputStream: InputStream): BackupManifest {
        var dataJson: String? = null
        var entries = 0
        ZipInputStream(inputStream.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries++
                require(entries <= MAX_ENTRIES) { "Backup archive has too many entries." }
                val name = sanitizeEntryName(entry.name)
                when (name) {
                    ENTRY_MANIFEST -> {
                        val rawManifest = readBounded(zis, MAX_JSON_BYTES).toString(Charsets.UTF_8)
                        return BackupJsonCodec.decodeManifest(rawManifest)
                    }
                    ENTRY_DATA -> {
                        if (dataJson == null) {
                            dataJson = readBounded(zis, MAX_JSON_BYTES).toString(Charsets.UTF_8)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        dataJson?.let { return BackupJsonCodec.decodePayload(it).manifest }
        throw IllegalArgumentException("Not a valid Sun Music backup file (missing manifest.json / data.json).")
    }

    fun readArchive(inputStream: InputStream): DecodedBackupArchive {
        val artwork = LinkedHashMap<String, ByteArray>()
        val (manifest, payload) = readArchiveStreaming(inputStream) { key, bytes ->
            artwork[key] = bytes
        }
        return DecodedBackupArchive(
            manifest = manifest,
            payload = payload,
            artworkByKey = artwork
        )
    }

    /**
     * Streams each `artwork/<key>.jpg` entry directly to [onArtworkEntry] as the ZIP is read so
     * large archives never hold all decoded artwork in heap simultaneously.
     */
    fun readArchiveStreaming(
        inputStream: InputStream,
        onArtworkEntry: (key: String, bytes: ByteArray) -> Unit
    ): Pair<BackupManifest, BackupPayload> {
        var manifest: BackupManifest? = null
        var payload: BackupPayload? = null
        var entries = 0
        var totalBytes = 0L

        ZipInputStream(inputStream.buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries++
                require(entries <= MAX_ENTRIES) { "Backup archive exceeds maximum entry limit." }
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val name = sanitizeEntryName(entry.name)
                when {
                    name == ENTRY_MANIFEST -> {
                        val bytes = readBounded(zis, MAX_JSON_BYTES)
                        totalBytes += bytes.size
                        require(totalBytes <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "Backup archive exceeds maximum size." }
                        manifest = BackupJsonCodec.decodeManifest(bytes.toString(Charsets.UTF_8))
                    }
                    name == ENTRY_DATA -> {
                        val bytes = readBounded(zis, MAX_JSON_BYTES)
                        totalBytes += bytes.size
                        require(totalBytes <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "Backup archive exceeds maximum size." }
                        payload = BackupJsonCodec.decodePayload(bytes.toString(Charsets.UTF_8))
                    }
                    name.startsWith(ARTWORK_PREFIX) -> {
                        val match = VALID_ARTWORK_ENTRY.matchEntire(name)
                        if (match != null) {
                            val bytes = readBounded(zis, MAX_ARTWORK_ENTRY_BYTES)
                            totalBytes += bytes.size
                            require(totalBytes <= MAX_TOTAL_UNCOMPRESSED_BYTES) { "Backup archive exceeds maximum size." }
                            onArtworkEntry(match.groupValues[1], bytes)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        val decodedPayload = payload
            ?: throw IllegalArgumentException("Invalid Sun Music backup archive (missing data.json).")
        val resolvedManifest = manifest ?: decodedPayload.manifest
        require(resolvedManifest.schemaVersion <= BackupManifest.CURRENT_SCHEMA_VERSION) {
            "This backup was created by a newer version of Sun Music (schema v${resolvedManifest.schemaVersion})."
        }
        return resolvedManifest to decodedPayload
    }

    private fun sanitizeEntryName(rawName: String): String {
        val clean = rawName.replace('\\', '/').trimStart('/')
        require(!clean.contains("..")) { "Unsafe path in backup archive: $rawName" }
        return clean
    }

    private fun readBounded(zis: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = zis.read(buf)
            if (n <= 0) break
            total += n
            require(total <= maxBytes) { "Backup entry exceeds size limit (${maxBytes / (1024 * 1024)} MB)." }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
