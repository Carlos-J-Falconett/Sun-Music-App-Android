package com.sunmusic.app.core.model

import java.util.UUID

/**
 * True when the song's audio is on this device: imported / linked / demo files, or a server song with a
 * downloaded offline copy. Stream-only server songs (and Apple Music) are not.
 */
val Track.isOnDevice: Boolean
    get() = when (source) {
        TrackSource.LOCAL_IMPORT, TrackSource.LINKED_FOLDER, TrackSource.DEMO -> true
        TrackSource.MEDIA_SERVER, TrackSource.PLEX -> relativePath.isNotBlank()
        TrackSource.APPLE_MUSIC -> false
    }

enum class TrackSource(val wireValue: String) {
    LOCAL_IMPORT("local_import"),
    LINKED_FOLDER("linked_folder"),
    DEMO("demo"),
    MEDIA_SERVER("media_server"),
    PLEX("plex"),
    APPLE_MUSIC("apple_music");

    companion object {
        fun fromWire(value: String?): TrackSource =
            entries.firstOrNull { it.wireValue == value } ?: LOCAL_IMPORT
    }
}

data class Track(
    val id: String = UUID.randomUUID().toString(),
    val relativePath: String = "",
    val contentUri: String? = null,
    val source: TrackSource = TrackSource.LOCAL_IMPORT,
    val sourceRef: String? = null,
    val title: String,
    val artist: String,
    val albumArtist: String? = null,
    val album: String,
    val genre: String = "",
    val genreOverride: String? = null,
    val autoGenre: String? = null,
    val suggestedGenre: String? = null,
    val genreSuggestionConfidence: Float? = null,
    val genreSuggestionSource: String? = null,
    val genreLookupKey: String? = null,
    val genreLookupAt: Long? = null,
    val language: String? = null,
    val languageOverride: String? = null,
    val serverLanguage: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val durationMs: Long = 0L,
    val artworkKey: String? = null,
    val favorite: Boolean = false,
    val favoritedAt: Long? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val codec: String? = null,
    val sampleRate: Double? = null,
    val bitDepth: Int? = null,
    val bitRateKbps: Int? = null,
    val eqGainsDb: List<Float>? = null,
    val serverId: String? = null,
    val serverKey: String? = null,
    val songId: String? = null,
    val lyricsHash: String? = null
) {
    /**
     * Effective genre precedence (ANDROID_PORT_GUIDE.md §4):
     * 1. User override
     * 2. Valid original file genre
     * 3. Automatically inferred genre
     * 4. "Unknown"
     */
    val effectiveGenre: String
        get() = resolveEffectiveGenre(
            genreOverride = genreOverride,
            originalGenre = genre,
            autoGenre = autoGenre
        )

    /**
     * Effective language precedence (ANDROID_PORT_GUIDE.md §4):
     * 1. User override
     * 2. Server language
     * 3. On-device detected language
     * 4. "Unknown"
     */
    val effectiveLanguage: String
        get() = resolveEffectiveLanguage(
            languageOverride = languageOverride,
            serverLanguage = serverLanguage,
            detectedLanguage = language
        )

    @Transient
    @Volatile
    private var cachedOwnerArtist: String? = null

    val ownerArtist: String
        get() {
            cachedOwnerArtist?.let { return it }
            val resolved = if (!albumArtist.isNullOrBlank()) {
                albumArtist.trim()
            } else {
                ArtistCredits.primaryArtist(artist)
            }
            cachedOwnerArtist = resolved
            return resolved
        }

    val isLossless: Boolean
        get() = codec?.uppercase() in LOSSLESS_CODECS

    val albumKey: String
        get() = "${ownerArtist.trim().lowercase()}::${album.trim().lowercase()}"

    val needsGenreReview: Boolean
        get() = genreOverride.isNullOrBlank() &&
            !isValidGenreTag(genre) &&
            genreSuggestionSource != "dismissed" &&
            (!suggestedGenre.isNullOrBlank() || autoGenre.isNullOrBlank())

    val technicalBadge: String?
        get() = buildList {
            codec?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
            bitDepth?.takeIf { it > 0 }?.let { add("${it}-bit") }
            sampleRate?.takeIf { it > 0.0 }?.let { sr ->
                val khz = sr / 1000.0
                val formatted = if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(java.util.Locale.US, "%.1f kHz", khz)
                add(formatted)
            }
            if ((bitDepth == null || bitDepth <= 0) && bitRateKbps != null && bitRateKbps > 0) {
                add("$bitRateKbps kbps")
            }
        }.takeIf { it.isNotEmpty() }?.joinToString(" · ")

    companion object {
        val LOSSLESS_CODECS = setOf(
            "FLAC", "ALAC", "WAV", "AIFF", "AIF", "PCM", "DSD", "DSF", "DFF", "APE", "WV"
        )

        private val PLACEHOLDER_GENRES = setOf(
            "", "unknown", "unknown genre", "other", "none", "n/a", "misc", "general", "genre", "undefined", "-", "music", "musica", "música"
        )

        fun isValidGenreTag(value: String?): Boolean {
            if (value == null) return false
            val normalized = value.trim().lowercase()
            return normalized.isNotEmpty() && normalized !in PLACEHOLDER_GENRES
        }

        fun isValidLanguageTag(value: String?): Boolean =
            com.sunmusic.app.core.metadata.MetadataTextAnalyzer.normalizeLanguageLabel(value) != null

        fun resolveEffectiveGenre(
            genreOverride: String?,
            originalGenre: String?,
            autoGenre: String?
        ): String {
            genreOverride?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            originalGenre?.trim()?.takeIf { isValidGenreTag(it) }?.let { return it }
            autoGenre?.trim()?.takeIf { isValidGenreTag(it) }?.let { return it }
            return "Unknown"
        }

        fun resolveEffectiveLanguage(
            languageOverride: String?,
            serverLanguage: String?,
            detectedLanguage: String?
        ): String {
            com.sunmusic.app.core.metadata.MetadataTextAnalyzer.normalizeLanguageLabel(languageOverride)?.let { return it }
            com.sunmusic.app.core.metadata.MetadataTextAnalyzer.normalizeLanguageLabel(serverLanguage)?.let { return it }
            com.sunmusic.app.core.metadata.MetadataTextAnalyzer.normalizeLanguageLabel(detectedLanguage)?.let { return it }
            return "Unknown"
        }
    }
}

data class AlbumGroup(
    val key: String,
    val title: String,
    val artist: String,
    val year: Int?,
    val artworkKey: String?,
    val tracks: List<Track>,
    val latestAddedAt: Long
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
    val catalogCode: String get() = ArtistCredits.catalogCode(artist, year, title)
    val indexLetter: String get() = ArtistCredits.indexLetter(title)
}

data class ArtistSummary(
    val name: String,
    val albums: List<AlbumGroup>,
    val tracks: List<Track>,
    val featuredTracks: List<Track> = emptyList(),
    val isHidden: Boolean = false,
    val customArtworkKey: String? = null,
    val linkedMembers: List<String> = emptyList(),
    val linkedGroups: List<String> = emptyList()
) {
    val representativeArtworkKey: String?
        get() = customArtworkKey
            ?: albums.firstNotNullOfOrNull { it.artworkKey }
            ?: tracks.firstNotNullOfOrNull { it.artworkKey }

    val yearRangeLabel: String
        get() {
            val years = tracks.mapNotNull { it.year }.distinct().sorted()
            return when {
                years.isEmpty() -> ""
                years.size == 1 -> years.first().toString()
                else -> "${years.first()}–${years.last()}"
            }
        }

    val latestYear: Int? get() = tracks.mapNotNull { it.year }.maxOrNull()
    val latestAddedAt: Long get() = tracks.maxOfOrNull { it.addedAt } ?: 0L
    val catalogCode: String get() = ArtistCredits.catalogCode(name, latestYear, name)
    val indexLetter: String get() = ArtistCredits.indexLetter(name)
}

enum class CollectionKind {
    ALBUM,
    PLAYLIST,
    FAVORITES,
    GENRE,
    LANGUAGE
}

data class CollectionGroup(
    val id: String,
    val kind: CollectionKind,
    val title: String,
    val subtitle: String,
    val artworkKey: String?,
    val tracks: List<Track>
) {
    val totalDurationMs: Long get() = tracks.sumOf { it.durationMs }
}

enum class PlaylistCoverStyle(val wireValue: String, val label: String) {
    CDR_CLASSIC("cdr_classic", "Silver CD-R"),
    AMBER_SUN("amber_sun", "Amber Sun"),
    MIDNIGHT_MATTE("midnight_matte", "Midnight"),
    ROSE_GOLD("rose_gold", "Rose Gold"),
    MINT_HOLO("mint_holo", "Mint Holo");

    companion object {
        fun fromWire(value: String?): PlaylistCoverStyle =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: CDR_CLASSIC
    }
}

data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val coverStyle: String = "cdr_classic",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val trackIds: List<String> = emptyList()
)

data class QueueEntry(
    val entryId: String = UUID.randomUUID().toString(),
    val trackId: String
)

enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

data class ListenSession(
    val id: String = UUID.randomUUID().toString(),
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
) {
    /**
     * Only sessions where the user listened for strictly more than half of the song's duration
     * count toward stats (falling back to [qualifiedPlay] only if legacy track duration is missing).
     */
    val countsForStats: Boolean
        get() = if (trackDurationMs > 0L) {
            durationHeardMs > trackDurationMs / 2L
        } else {
            qualifiedPlay
        }
}

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val isBackingVocal: Boolean = false
)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val isInstrumental: Boolean = false
) {
    val timestampMs: Long? get() = if (startMs >= 0L) startMs else null
}

data class LyricsDocument(
    val trackId: String,
    val sourceName: String,
    val isSynchronized: Boolean,
    val timing: String = "line", // "word", "line", or "plain"
    val confidence: Float? = null,
    val lines: List<LyricLine>,
    val contentHash: String? = null
)

data class LinkedFolder(
    val id: String = UUID.randomUUID().toString(),
    val treeUri: String,
    val displayName: String,
    val addedAt: Long = System.currentTimeMillis(),
    val lastScannedAt: Long? = null,
    val trackCount: Int = 0
)

data class PlaybackIssue(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val trackId: String?,
    val trackTitle: String?,
    val category: String,
    val message: String
)

data class DuplicateGroup(
    val fingerprint: String,
    val title: String,
    val artist: String,
    val tracks: List<Track>
)

enum class EqPreset(val label: String, val gainsDb: List<Float>) {
    FLAT("Flat", listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)),
    WARM("Warm", listOf(3.5f, 3.0f, 2.0f, 1.0f, 0.5f, -0.5f, -1.0f, -0.5f, 0.5f, 1.0f)),
    BASS_BOOST("Bass", listOf(6.0f, 5.0f, 3.5f, 1.5f, 0f, 0f, 0f, 0.5f, 1.0f, 1.0f)),
    ACOUSTIC("Acoustic", listOf(2.5f, 2.0f, 1.0f, 0.5f, 1.5f, 2.0f, 2.5f, 3.0f, 2.5f, 1.5f)),
    ELECTRONIC("Electronic", listOf(4.5f, 4.0f, 1.5f, 0f, -1.5f, 1.0f, 2.5f, 3.5f, 4.5f, 5.0f)),
    VOCAL("Vocal", listOf(-2.0f, -1.5f, 0f, 2.5f, 4.0f, 4.0f, 2.5f, 1.0f, 0f, -1.0f)),
    ROCK("Rock", listOf(4.0f, 3.0f, 1.5f, 0f, -1.0f, 0.5f, 2.5f, 3.5f, 4.0f, 3.5f));

    companion object {
        val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    }
}

enum class AppearanceMode(val label: String) {
    AUTOMATIC("AUTOMATIC"),
    LIGHT("LIGHT"),
    DARK("DARK")
}

enum class BackgroundStyle(val label: String) {
    SOLID("SOLID"),
    GRADIENT("GRADIENT"),
    ARTWORK("ARTWORK"),
    TEXTURE("TEXTURE")
}

enum class ShelfMaterial(val label: String) {
    WOOD("WOOD"),
    GLASS("GLASS"),
    METAL("METAL"),
    MATTE("MATTE")
}

/** Shelf presentations, switchable live from Settings ▸ Shelf. */
enum class ShelfStyle(val label: String, val description: String) {
    STANDARD("Standard", "The rack of CD spines"),
    CD_WALLET("CD wallet", "A binder of discs in clear sleeves; on the inner screen the fold is its spine")
}


enum class AccentPreset(val label: String, val colorHex: Long) {
    AMBER("AMBER", 0xFFEB9A27),
    MINT("MINT", 0xFF48C794),
    CORAL("CORAL", 0xFFEA7352),
    SKY("SKY", 0xFF7DA8F5),
    ROSE("ROSE", 0xFFE67FA6),
    LILAC("LILAC", 0xFFA68CE8),
    LIME("LIME", 0xFFA0C928),
    TEAL("TEAL", 0xFF38B2BA)
}

enum class PaperPreset(
    val label: String,
    val lightPaperHex: Long,
    val lightCardHex: Long,
    val darkPaperHex: Long,
    val darkCardHex: Long
) {
    SAGE_PAPER("Sage", 0xFFE8EAD9, 0xFFF4F5EC, 0xFF171814, 0xFF22241E),
    WARM_CREAM("Cream", 0xFFF2EDE2, 0xFFFAF7F0, 0xFF1B1916, 0xFF272420),
    COOL_STONE("Stone", 0xFFE6E8EC, 0xFFF3F5F8, 0xFF15171A, 0xFF202328),
    BLUSH_LINEN("Linen", 0xFFF0E8E5, 0xFFFAF4F2, 0xFF1C1717, 0xFF282121),
    PURE_PAPER("Ivory", 0xFFF5F5F0, 0xFFFFFFFF, 0xFF121210, 0xFF1E1E1B)
}

enum class ShelfBrowseMode(val label: String) {
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    SONGS("Songs"),
    GENRES("Genres"),
    LANGUAGES("Languages")
}

/** Alphabetical orders sort by the name of what's on show: song titles, album titles or artist names. */
enum class ShelfSortOrder(val label: String) {
    NAME_AZ("A–Z"),
    NAME_ZA("Z–A"),
    NEWEST_RELEASES("Newest releases"),
    RECENTLY_ADDED("Recently added")
}

enum class StatsTimeframe(val label: String, val days: Int) {
    WEEK("WEEK", 7),
    MONTH("MONTH", 30),
    YEAR("YEAR", 365)
}

enum class VisualizerStyle(val label: String) {
    CANDLE_FLARE("Candle Flare"),
    SPECTRAL_BARS("Spectral Bars"),
    ORBIT_DOTS("Orbit Dots"),
    WAVE_RING("Wave Ring"),
    SOLAR_FLARE("Solar Flares")
}

enum class ArtworkColorMode(val label: String) {
    DEFAULT("Default"),
    COVER_ART("Cover art")
}

enum class SpaceCollectionStyle(val label: String, val description: String) {
    STELLAR_OBSERVATORY(
        "Stellar observatory",
        "Telescope lenses for playlists, stellar objects by genre (asteroids, meteors, pulsars…), Voyager golden records for languages"
    ),
    PLANETS(
        "Planets",
        "Gas giants, ringed worlds and rocky globes"
    )
}

enum class SpaceStatsBackground(val label: String, val description: String) {
    GALAXY(
        "Spiral galaxy",
        "Monochrome ink-and-grain spiral galaxy (classic)"
    ),
    STAR_TRAILS(
        "Star trails",
        "Long-exposure circumpolar star arcs sweeping around the celestial pole"
    ),
    LIGHT_SPEED(
        "Light speed",
        "Warp-speed starlight streaks radiating outward from a deep-space vanishing point"
    )
}

data class AppSettings(
    val appearanceMode: AppearanceMode = AppearanceMode.AUTOMATIC,
    val backgroundStyle: BackgroundStyle = BackgroundStyle.SOLID,
    val shelfMaterial: ShelfMaterial = ShelfMaterial.WOOD,
    val shelfStyle: ShelfStyle = ShelfStyle.STANDARD,
    // Experimental: a ‹ style › switcher above the shelf for cycling through the shelf styles
    val shelfStyleSwitcher: Boolean = false,
    val accentPreset: AccentPreset = AccentPreset.AMBER,
    val paperPreset: PaperPreset = PaperPreset.SAGE_PAPER,
    val discSpinningEnabled: Boolean = true,
    val visualizerEnabled: Boolean = true,
    val reducedMotion: Boolean = false,
    val landscapeRightMiniPlayer: Boolean = false,
    // Experimental: hides the bottom mini player bar and expands the CD wallet with an extra row
    val hideBottomNowPlayingBar: Boolean = false,
    // Dev/preview toggle: unlocks the current year's Yearly Recap story before December
    val previewYearlyRecapEarly: Boolean = false,
    // Experimental: the Shelf tab becomes the Constellation sky (artists as constellations, albums as stars)
    val constellationLibrary: Boolean = false,
    // Constellation album view: song names next to each planet (true) or as a song list beside the system (false)
    val constellationSongNamesOnPlanets: Boolean = false,
    /** Constellation library shows only artists / albums / songs that are favorited. */
    val constellationFavoritesOnly: Boolean = false,
    /** Constellation library shows the A–Z letter index on the left edge. */
    val constellationLetterIndex: Boolean = true,
    /** Constellation Playlists tab: visual style for playlists, genres, and languages. */
    val constellationCollectionStyle: SpaceCollectionStyle = SpaceCollectionStyle.STELLAR_OBSERVATORY,
    /** Constellation Playlists tab: astronomy science book background and specimen-description song view. */
    val constellationScienceBookPlaylists: Boolean = true,
    /** Constellation Stats tab: space background style. */
    val constellationStatsBackground: SpaceStatsBackground = SpaceStatsBackground.GALAXY,
    // Library (Shelf and the Constellation sky): also show server songs that are only streamable (true),
    // or only songs downloaded to this device (false)
    val libraryIncludesStreamable: Boolean = true,
    val eqEnabled: Boolean = false,
    val globalEqGainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    val visualizerStyle: VisualizerStyle = VisualizerStyle.CANDLE_FLARE,
    val visualizerColorMode: ArtworkColorMode = ArtworkColorMode.DEFAULT,
    val nowPlayingTimeBarColorMode: ArtworkColorMode = ArtworkColorMode.DEFAULT,
    // Shuffle, repeat, playlist, panel tabs and dismiss; the favorite heart keeps its own colours
    val nowPlayingButtonColorMode: ArtworkColorMode = ArtworkColorMode.DEFAULT,
    // Optional user-supplied Last.fm API key for richer subgenre and tag metadata lookups
    val lastFmApiKey: String = ""
)
