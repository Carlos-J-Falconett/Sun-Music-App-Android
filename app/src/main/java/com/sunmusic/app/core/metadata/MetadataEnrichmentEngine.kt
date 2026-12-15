package com.sunmusic.app.core.metadata

import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.lyrics.LyricsRepository
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class MetadataEnrichmentProgress(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val currentTitle: String = "",
    val genresFilled: Int = 0,
    val languagesFilled: Int = 0,
    val coversFilled: Int = 0,
    val lastSummary: String? = null
)

data class TrackEnrichmentResult(
    val genre: String? = null,
    val language: String? = null,
    val artworkKey: String? = null
) {
    val anyUpdated: Boolean get() = genre != null || language != null || artworkKey != null
}

internal data class OnlineMetadataMatch(
    val genre: String? = null,
    val rawGenre: String? = null,
    val language: String? = null,
    val artworkUrl: String? = null,
    val recordingMbid: String? = null,
    val recordingMbids: List<String> = emptyList(),
    val releaseMbid: String? = null,
    val releaseGroupMbid: String? = null,
    val artistMbid: String? = null,
    val matchedNativeText: String? = null
)

internal data class LrclibLookupResult(
    val lyricsText: String? = null,
    val rawLrcOrPlain: String? = null,
    val isSynchronized: Boolean = false,
    val isInstrumental: Boolean = false
)

internal data class LastFmTagResult(
    val genre: String? = null,
    val languageHint: String? = null
)

internal data class DeezerSearchMatch(
    val albumId: Long? = null,
    val coverUrl: String? = null,
    val matchedNativeText: String? = null
)

/**
 * Multi-signal metadata enrichment engine for **genre**, **language**, and **cover art**:
 * - **Language**: local/embedded/server/cached lyrics & LRCLIB lyrics (with multi-chunk ML Kit
 *   neural ID + script + weighted lexicon + instrumental detection) -> unambiguous non-Latin
 *   script -> MusicBrainz Work true sung language -> online native-script titles -> Last.fm tags &
 *   regional genres (iTunes / Deezer / MusicBrainz) -> strong non-English title cues -> album
 *   majority consensus -> ambiguous CJK -> MusicBrainz artist origin country -> artist majority ->
 *   last-resort English title fallback.
 * - **Genre**: optional user-supplied Last.fm API key (rich community subgenres) -> MusicBrainz
 *   (Recording + Release-Group + Artist official genres) -> Deezer public API -> normalized iTunes ->
 *   majority-vote peers.
 * - **Cover art**: peer album cover -> iTunes / Deezer hi-res -> Cover Art Archive.
 */
class MetadataEnrichmentEngine(
    private val trackDao: TrackDao,
    private val metaDao: LibraryMetaDao,
    private val artworkCache: ArtworkCache,
    private val genreInferenceEngine: GenreInferenceEngine,
    private val lastFmApiKeyProvider: suspend () -> String = { "" },
    private val languageIdentifier: TextLanguageIdentifier = MlKitLanguageIdentifier(),
    private val localLyricsProvider: (suspend (Track) -> String?)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runMutex = Mutex()
    private val musicBrainzGate = Mutex()
    private var lastMusicBrainzRequestMs = Long.MIN_VALUE
    @Volatile
    private var activeBatchJob: Job? = null

    private val _progress = MutableStateFlow(MetadataEnrichmentProgress())
    val progressFlow: StateFlow<MetadataEnrichmentProgress> = _progress.asStateFlow()

    fun cancelActiveEnrichment() {
        activeBatchJob?.cancel()
        activeBatchJob = null
    }

    /**
     * Launches a cancellable background pass across tracks needing metadata.
     * When [recheckAutoDetected] is true, re-evaluates previously auto-detected genres and languages
     * (never overwriting manual [Track.genreOverride], [Track.languageOverride], valid embedded file
     * genres, or valid server-supplied languages).
     */
    fun startBatchEnrichment(
        allTracks: List<Track>,
        recheckAutoDetected: Boolean = false,
        onComplete: (String) -> Unit = {}
    ) {
        if (activeBatchJob?.isActive == true || _progress.value.isRunning) return
        _progress.value = MetadataEnrichmentProgress(
            isRunning = true,
            currentTitle = if (recheckAutoDetected) "Re-scanning auto-detected metadata..." else "Preparing metadata scan..."
        )
        activeBatchJob = scope.launch {
            val summary = enrichTracks(allTracks, recheckAutoDetected = recheckAutoDetected)
            withContext(Dispatchers.Main) {
                onComplete(summary)
            }
        }
    }

    /**
     * Enriches a single track (used by the Edit Metadata modal's "Fetch Online" action) and persists
     * any newly found genre, language, or cover art immediately to Room.
     */
    suspend fun enrichSingleTrack(track: Track, catalog: List<Track>): TrackEnrichmentResult =
        withContext(Dispatchers.IO) {
            val peers = PeerMetadataIndex(catalog)
            val missingGenre = !Track.isValidGenreTag(track.effectiveGenre)
            val missingLanguage = !Track.isValidLanguageTag(track.effectiveLanguage)
            val missingCover = track.artworkKey.isNullOrBlank()
            if (!missingGenre && !missingLanguage && !missingCover) {
                return@withContext TrackEnrichmentResult()
            }

            val lastFmKey = runCatching { lastFmApiKeyProvider().trim() }.getOrDefault("")
            val caches = RunCaches()
            val resolved = resolveTrackMetadata(
                track = track,
                catalog = catalog,
                needGenre = missingGenre,
                needLanguage = missingLanguage,
                needCover = missingCover,
                allowPeerSeedBeforeOnline = true,
                lastFmApiKey = lastFmKey,
                peers = peers,
                caches = caches
            )

            if (resolved.anyUpdated) {
                trackDao.applyEnrichedMetadata(
                    trackId = track.id,
                    autoGenre = resolved.genre,
                    language = resolved.language,
                    artworkKey = resolved.artworkKey
                )
            }
            resolved
        }

    suspend fun enrichMissingTracks(allTracks: List<Track>): String =
        enrichTracks(allTracks, recheckAutoDetected = false)

    suspend fun enrichTracks(allTracks: List<Track>, recheckAutoDetected: Boolean = false): String =
        withContext(Dispatchers.IO) {
            runMutex.withLock {
                val candidates = allTracks.filter { track ->
                    if (track.source == TrackSource.DEMO) return@filter false
                    if (recheckAutoDetected) {
                        canRefreshAutoGenre(track) || canRefreshAutoLanguage(track) || track.artworkKey.isNullOrBlank()
                    } else {
                        !Track.isValidGenreTag(track.effectiveGenre) ||
                            !Track.isValidLanguageTag(track.effectiveLanguage) ||
                            track.artworkKey.isNullOrBlank()
                    }
                }
                if (candidates.isEmpty()) {
                    val msg = if (recheckAutoDetected) {
                        "All songs already have manual or embedded genre, language, and cover art."
                    } else {
                        "All songs already have genre, language, and cover art."
                    }
                    _progress.value = MetadataEnrichmentProgress(isRunning = false, lastSummary = msg)
                    return@withLock msg
                }

                val lastFmKey = runCatching { lastFmApiKeyProvider().trim() }.getOrDefault("")
                val total = candidates.size
                var processed = 0
                var genresFilled = 0
                var languagesFilled = 0
                var coversFilled = 0
                var tracksUpdated = 0

                _progress.value = MetadataEnrichmentProgress(
                    isRunning = true,
                    processed = 0,
                    total = total,
                    currentTitle = candidates.first().title
                )

                // In recheck mode, seed PeerMetadataIndex ONLY from authoritative manual/embedded tags
                // so previously bad auto-detected values cannot poison the re-fetch pass.
                val seedTracks = if (recheckAutoDetected) {
                    allTracks.map { t ->
                        t.copy(
                            autoGenre = if (canRefreshAutoGenre(t)) null else t.autoGenre,
                            language = if (canRefreshAutoLanguage(t)) null else t.language
                        )
                    }
                } else {
                    allTracks
                }
                val peers = PeerMetadataIndex(seedTracks)
                val caches = RunCaches()

                try {
                    for (track in candidates) {
                        currentCoroutineContext().ensureActive()
                        _progress.value = MetadataEnrichmentProgress(
                            isRunning = true,
                            processed = processed,
                            total = total,
                            currentTitle = "${track.artist} — ${track.title}",
                            genresFilled = genresFilled,
                            languagesFilled = languagesFilled,
                            coversFilled = coversFilled
                        )

                        val needGenre = if (recheckAutoDetected) {
                            canRefreshAutoGenre(track)
                        } else {
                            !Track.isValidGenreTag(track.effectiveGenre)
                        }
                        val needLanguage = if (recheckAutoDetected) {
                            canRefreshAutoLanguage(track)
                        } else {
                            !Track.isValidLanguageTag(track.effectiveLanguage)
                        }
                        val needCover = track.artworkKey.isNullOrBlank()

                        val resolved = resolveTrackMetadata(
                            track = track,
                            catalog = seedTracks,
                            needGenre = needGenre,
                            needLanguage = needLanguage,
                            needCover = needCover,
                            allowPeerSeedBeforeOnline = !recheckAutoDetected,
                            lastFmApiKey = lastFmKey,
                            peers = peers,
                            caches = caches
                        )

                        val normalizedCurrentLang = MetadataTextAnalyzer.normalizeLanguageLabel(track.language)
                        val genreChanged = resolved.genre != null &&
                            (!recheckAutoDetected || !resolved.genre.equals(track.autoGenre, ignoreCase = true))
                        val langChanged = resolved.language != null &&
                            (!recheckAutoDetected || !resolved.language.equals(normalizedCurrentLang, ignoreCase = true))
                        val coverChanged = resolved.artworkKey != null

                        if (genreChanged || langChanged || coverChanged) {
                            if (recheckAutoDetected) {
                                trackDao.replaceAutoEnrichedMetadata(
                                    trackId = track.id,
                                    updateGenre = genreChanged,
                                    autoGenre = resolved.genre,
                                    updateLanguage = langChanged,
                                    language = resolved.language,
                                    artworkKey = resolved.artworkKey
                                )
                            } else {
                                trackDao.applyEnrichedMetadata(
                                    trackId = track.id,
                                    autoGenre = resolved.genre,
                                    language = resolved.language,
                                    artworkKey = resolved.artworkKey
                                )
                            }
                            tracksUpdated++
                            if (genreChanged) {
                                genresFilled++
                                peers.recordGenre(track, resolved.genre)
                            }
                            if (langChanged) {
                                languagesFilled++
                                peers.recordLanguage(track, resolved.language)
                            }
                            if (coverChanged) {
                                coversFilled++
                                val savedKey = resolved.artworkKey
                                if (hasShareableAlbum(track)) caches.albumArtwork[track.albumKey] = savedKey
                                peers.recordArtwork(track, savedKey)
                            }
                        } else {
                            // Still record unchanged valid results into peers during recheck so siblings benefit
                            resolved.genre?.let { peers.recordGenre(track, it) }
                            resolved.language?.let { peers.recordLanguage(track, it) }
                        }
                        processed++
                    }

                    val sourceNote = if (lastFmKey.isNotEmpty()) " (with Last.fm)" else ""
                    val summary = if (tracksUpdated > 0) {
                        "Updated $tracksUpdated song(s)$sourceNote: $genresFilled genre(s), $languagesFilled language(s), $coversFilled cover(s)."
                    } else {
                        "Checked $processed song(s)$sourceNote; no additional changes needed."
                    }
                    _progress.value = MetadataEnrichmentProgress(
                        isRunning = false,
                        processed = processed,
                        total = total,
                        genresFilled = genresFilled,
                        languagesFilled = languagesFilled,
                        coversFilled = coversFilled,
                        lastSummary = summary
                    )
                    summary
                } catch (ce: CancellationException) {
                    val summary = "Stopped after $processed of $total song(s) ($genresFilled genres, $languagesFilled languages, $coversFilled covers saved)."
                    _progress.value = MetadataEnrichmentProgress(
                        isRunning = false,
                        processed = processed,
                        total = total,
                        genresFilled = genresFilled,
                        languagesFilled = languagesFilled,
                        coversFilled = coversFilled,
                        lastSummary = summary
                    )
                    throw ce
                } finally {
                    activeBatchJob = null
                }
            }
        }

    private fun canRefreshAutoGenre(track: Track): Boolean =
        track.genreOverride.isNullOrBlank() && !Track.isValidGenreTag(track.genre)

    private fun canRefreshAutoLanguage(track: Track): Boolean =
        track.languageOverride.isNullOrBlank() && !Track.isValidLanguageTag(track.serverLanguage)

    /**
     * Core multi-signal resolution pipeline for a single track.
     */
    private suspend fun resolveTrackMetadata(
        track: Track,
        catalog: List<Track>,
        needGenre: Boolean,
        needLanguage: Boolean,
        needCover: Boolean,
        allowPeerSeedBeforeOnline: Boolean,
        lastFmApiKey: String,
        peers: PeerMetadataIndex,
        caches: RunCaches
    ): TrackEnrichmentResult {
        val shareableAlbum = hasShareableAlbum(track)
        val albumKey = track.albumKey
        val searchArtist = searchArtistForTrack(track)
        val artistKey = MetadataTextAnalyzer.foldForCompare(searchArtist)

        var foundGenre: String? = null
        var foundLanguage: String? = null
        var foundArtworkKey: String? = if (needCover && shareableAlbum) {
            caches.albumArtwork[albumKey] ?: peers.albumArtwork(track)
        } else null

        // ---- 1. HIGHEST-AUTHORITY LANGUAGE SIGNALS (Lyrics + Unambiguous Non-Latin Script) ----
        var lyricsLanguage: String? = null
        if (needLanguage) {
            // 1A. Local / embedded / media-server lyrics first (instant & offline)
            // Online LRCLIB lookups are used strictly in-memory for language detection and are
            // NEVER saved into the Now Playing lyrics cache.
            var rawLyrics = loadAvailableLocalLyrics(track)
            if (rawLyrics == null && track.source != TrackSource.DEMO) {
                val lrclib = lookupLrclib(track, searchArtist, caches)
                if (lrclib?.isInstrumental == true) {
                    lyricsLanguage = "Instrumental"
                } else if (lrclib != null && !lrclib.rawLrcOrPlain.isNullOrBlank()) {
                    rawLyrics = lrclib.rawLrcOrPlain
                }
            }
            if (lyricsLanguage == null && !rawLyrics.isNullOrBlank()) {
                lyricsLanguage = MetadataTextAnalyzer.identifyLyricsLanguage(rawLyrics, languageIdentifier)
            }
            if (lyricsLanguage != null) {
                foundLanguage = lyricsLanguage
            } else {
                // 1B. Unambiguous non-Latin script in title/album (Kana, Hangul, Devanagari, Arabic,
                // Cyrillic, Thai, etc.). Pure Kanji/Han is deferred until after MusicBrainz & genres!
                foundLanguage = MetadataTextAnalyzer.detectLanguageFromScript(
                    "${track.title} ${track.album}",
                    allowAmbiguousCjk = false
                )
            }
        }

        // Fast peer seed for album genre only (never bypasses per-track lyrics/script for language!)
        if (allowPeerSeedBeforeOnline && shareableAlbum && needGenre && foundGenre == null) {
            foundGenre = peers.albumGenre(track)
        }

        // ---- 2. ONLINE STRUCTURED PROVIDERS (Last.fm -> iTunes -> Deezer -> MusicBrainz) ----
        // Always gather structured genre/work/native-title/artist-country signals BEFORE any
        // short-title English guessing, so English-titled K-Pop / J-Pop / Latin songs resolve accurately!
        var lastFmLangHint: String? = null
        var itunesRawGenre: String? = null
        var deezerRawGenre: String? = null
        var mbRgGenre: String? = null
        var mbArtistGenre: String? = null
        var mbWorkLang: String? = null
        var mbReleaseLang: String? = null
        var artistCountryLang: String? = null
        val onlineNativeSnippets = ArrayList<String>(3)

        if (track.source != TrackSource.DEMO) {
            // 2A. Optional User-Supplied Last.fm API (richest subgenres + language tag hints)
            if (lastFmApiKey.isNotEmpty() && ((needGenre && foundGenre == null) || (needLanguage && foundLanguage == null))) {
                val lfm = lookupLastFm(track, searchArtist, lastFmApiKey, shareableAlbum, albumKey, artistKey, caches)
                if (needGenre && foundGenre == null && lfm?.genre != null) {
                    foundGenre = lfm.genre
                }
                if (lfm?.languageHint != null) {
                    lastFmLangHint = lfm.languageHint
                }
            }

            // 2B. iTunes Search API (fast, normalized matching + duration validation + native titles + hi-res artwork)
            val needItunesGenre = needGenre && foundGenre == null
            val needItunesCover = needCover && foundArtworkKey == null
            val needItunesForLang = needLanguage && foundLanguage == null
            if (needItunesGenre || needItunesCover || needItunesForLang) {
                val cachedItunes = if (shareableAlbum) caches.albumItunes[albumKey] else null
                val canReuse = cachedItunes != null &&
                    !needItunesForLang &&
                    (!needItunesGenre || cachedItunes.genre != null) &&
                    (!needItunesCover || cachedItunes.artworkUrl != null)
                val itunes = if (canReuse) {
                    cachedItunes
                } else {
                    throttle(caches.lastItunesCallMs, ITUNES_MIN_INTERVAL_MS)
                    caches.lastItunesCallMs = System.currentTimeMillis()
                    lookupItunes(track, searchArtist).also { m ->
                        if (shareableAlbum && m != null) caches.albumItunes[albumKey] = m
                    }
                }
                if (itunes != null) {
                    if (needItunesGenre && itunes.genre != null) foundGenre = itunes.genre
                    if (itunes.rawGenre != null) itunesRawGenre = itunes.rawGenre
                    if (!itunes.matchedNativeText.isNullOrBlank()) onlineNativeSnippets.add(itunes.matchedNativeText)
                    if (needItunesCover && itunes.artworkUrl != null) {
                        foundArtworkKey = downloadAndSaveArtwork(itunes.artworkUrl)
                    }
                }
            }

            // 2C. Deezer Public API (keyless, strong Latin/international/Asian genres + native titles + cover art)
            val needDeezerGenre = needGenre && (foundGenre == null || MetadataTextAnalyzer.isBroadGenre(foundGenre))
            val needDeezerCover = needCover && foundArtworkKey == null
            val needDeezerForLang = needLanguage && foundLanguage == null &&
                lastFmLangHint == null &&
                MetadataTextAnalyzer.inferLanguageFromGenre(itunesRawGenre) == null &&
                onlineNativeSnippets.none { MetadataTextAnalyzer.detectLanguageFromScript(it, allowAmbiguousCjk = false) != null }
            if (needDeezerGenre || needDeezerCover || needDeezerForLang) {
                val deezer = lookupDeezer(track, searchArtist, shareableAlbum, albumKey, caches)
                if (deezer != null) {
                    if (needGenre && deezer.genre != null &&
                        (foundGenre == null || (MetadataTextAnalyzer.isBroadGenre(foundGenre) && !MetadataTextAnalyzer.isBroadGenre(deezer.genre)))
                    ) {
                        foundGenre = deezer.genre
                    }
                    if (deezer.rawGenre != null) deezerRawGenre = deezer.rawGenre
                    if (!deezer.matchedNativeText.isNullOrBlank()) onlineNativeSnippets.add(deezer.matchedNativeText)
                    if (needDeezerCover && deezer.artworkUrl != null) {
                        foundArtworkKey = downloadAndSaveArtwork(deezer.artworkUrl)
                    }
                }
            }

            // 2D. MusicBrainz Multi-Level Lookup (Recording -> Work true sung language + Release-Group/Artist official genres & country + CAA)
            val needMbGenre = needGenre && (foundGenre == null || (lastFmApiKey.isEmpty() && MetadataTextAnalyzer.isBroadGenre(foundGenre)))
            val needMbLang = needLanguage && foundLanguage == null
            val needMbCover = needCover && foundArtworkKey == null
            if (needMbGenre || needMbLang || needMbCover) {
                val mb = lookupMusicBrainzRecording(track, searchArtist)
                if (mb != null) {
                    if (needGenre && mb.genre != null &&
                        (foundGenre == null || (MetadataTextAnalyzer.isBroadGenre(foundGenre) && !MetadataTextAnalyzer.isBroadGenre(mb.genre)))
                    ) {
                        foundGenre = mb.genre
                    }
                    if (needMbLang && mb.language != null && mb.language != "English") {
                        mbReleaseLang = mb.language
                    }
                    if (!mb.matchedNativeText.isNullOrBlank()) {
                        onlineNativeSnippets.add(mb.matchedNativeText)
                    }

                    // Query MusicBrainz Work relation (trying top 2 matching recordings) for the true sung language!
                    if (needMbLang) {
                        val recIds = mb.recordingMbids.ifEmpty { listOfNotNull(mb.recordingMbid) }
                        for (recId in recIds.take(2)) {
                            val wl = lookupMusicBrainzWorkLanguage(recId)
                            if (wl != null) {
                                mbWorkLang = wl
                                break
                            }
                        }
                    }

                    // Query Release-Group official genres (cached per release-group) — useful for BOTH genre & language!
                    if ((needGenre && (foundGenre == null || MetadataTextAnalyzer.isBroadGenre(foundGenre)) ||
                            (needMbLang && mbWorkLang == null)) &&
                        !mb.releaseGroupMbid.isNullOrBlank()
                    ) {
                        val rgGenre = lookupMusicBrainzEntityGenre("release-group", mb.releaseGroupMbid, caches)
                        if (rgGenre != null) {
                            mbRgGenre = rgGenre
                            if (needGenre && (foundGenre == null || !MetadataTextAnalyzer.isBroadGenre(rgGenre))) {
                                foundGenre = rgGenre
                            }
                        }
                    }

                    // Query Artist official genres + origin country (cached per artist MBID)
                    if (!mb.artistMbid.isNullOrBlank() &&
                        ((needGenre && (foundGenre == null || MetadataTextAnalyzer.isBroadGenre(foundGenre))) ||
                            (needMbLang && mbWorkLang == null))
                    ) {
                        val (artGenre, artCountryLang) = lookupMusicBrainzArtistInfo(mb.artistMbid, caches)
                        if (artGenre != null) {
                            mbArtistGenre = artGenre
                            if (needGenre && (foundGenre == null || (MetadataTextAnalyzer.isBroadGenre(foundGenre) && !MetadataTextAnalyzer.isBroadGenre(artGenre)))) {
                                foundGenre = artGenre
                            }
                        }
                        if (artCountryLang != null) artistCountryLang = artCountryLang
                    }

                    // Cover Art Archive fallback
                    if (needMbCover && !mb.releaseMbid.isNullOrBlank()) {
                        foundArtworkKey = downloadAndSaveArtwork(
                            "https://coverartarchive.org/release/${mb.releaseMbid}/front-500"
                        )
                    }
                }

                // If recording search missed (e.g. remix, live cut, obscure album track) and we still
                // need artist origin/genre, do ONE cached MusicBrainz Artist-only search per artist!
                if (artistCountryLang == null && mbArtistGenre == null &&
                    (needMbGenre || (needMbLang && mbWorkLang == null)) &&
                    searchArtist.isNotBlank() && artistKey.isNotEmpty()
                ) {
                    val (artGenre, artCountryLang) = lookupMusicBrainzArtistByName(searchArtist, artistKey, caches)
                    if (artGenre != null) {
                        mbArtistGenre = artGenre
                        if (needGenre && (foundGenre == null || (MetadataTextAnalyzer.isBroadGenre(foundGenre) && !MetadataTextAnalyzer.isBroadGenre(artGenre)))) {
                            foundGenre = artGenre
                        }
                    }
                    if (artCountryLang != null) artistCountryLang = artCountryLang
                }
            }
        }

        // ---- 3. FINAL STRUCTURED RESOLUTION (Genre + Evidence-Ordered Language Waterfall) ----
        if (needGenre && foundGenre == null) {
            foundGenre = (if (shareableAlbum) peers.albumGenre(track) else null)
                ?: peers.artistGenre(track)
                ?: genreInferenceEngine.inferGenre(track, catalog)?.genre
        }

        if (needLanguage && foundLanguage == null) {
            val combinedNativeText = onlineNativeSnippets.joinToString(" ").takeIf { it.isNotBlank() }
            foundLanguage = resolveLanguageFromSignals(
                title = track.title,
                album = track.album,
                hasShareableAlbum = shareableAlbum,
                lyricsLanguage = lyricsLanguage,
                mbWorkLanguage = mbWorkLang,
                onlineNativeText = combinedNativeText,
                mbReleaseLanguage = mbReleaseLang,
                lastFmLanguageHint = lastFmLangHint,
                genreHints = listOf(
                    itunesRawGenre,
                    deezerRawGenre,
                    mbRgGenre,
                    mbArtistGenre,
                    foundGenre,
                    track.effectiveGenre
                ),
                albumPeerLanguage = if (shareableAlbum) peers.albumLanguage(track) else null,
                artistCountryLanguage = artistCountryLang,
                artistPeerLanguage = peers.artistLanguage(track),
                languageIdentifier = languageIdentifier
            )
        }

        return TrackEnrichmentResult(
            genre = foundGenre,
            language = MetadataTextAnalyzer.normalizeLanguageLabel(foundLanguage),
            artworkKey = foundArtworkKey
        )
    }

    private suspend fun loadAvailableLocalLyrics(track: Track): String? {
        localLyricsProvider?.let { provider ->
            val provided = runCatching { provider(track) }.getOrNull()
            if (!provided.isNullOrBlank()) return provided
        }
        val keys = listOfNotNull(
            track.songId?.takeIf { it.isNotBlank() },
            track.id
        ).distinct()
        for (k in keys) {
            val cached = metaDao.getCachedLyrics(k) ?: continue
            if (cached.sourceName == LyricsRepository.SOURCE_LRCLIB) continue
            if (cached.rawContent.isNotBlank()) return cached.rawContent
        }
        return null
    }

    // =============================================================================================
    // ONLINE PROVIDER 1: LRCLIB (Keyless lyrics + instrumental detection)
    // =============================================================================================

    private suspend fun lookupLrclib(track: Track, searchArtist: String, caches: RunCaches): LrclibLookupResult? {
        if (track.title.isBlank() || searchArtist.isBlank()) return null
        val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
        val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(searchArtist)
        return try {
            currentCoroutineContext().ensureActive()
            throttle(caches.lastLrclibCallMs, LRCLIB_MIN_INTERVAL_MS)
            caches.lastLrclibCallMs = System.currentTimeMillis()

            val enc = { s: String -> URLEncoder.encode(s.trim(), "UTF-8") }
            val getParams = buildList {
                add("track_name=${enc(cleanTitle)}")
                add("artist_name=${enc(cleanArtist)}")
                if (hasShareableAlbum(track)) add("album_name=${enc(track.album)}")
                val durSec = (track.durationMs + 500L) / 1000L
                if (durSec > 10L) add("duration=$durSec")
            }.joinToString("&")

            val directBody = httpGetString("https://lrclib.net/api/get?$getParams")
            parseLrclibSingleJson(directBody)?.let { return it }

            // Fallback 1: structured LRCLIB search
            throttle(caches.lastLrclibCallMs, LRCLIB_MIN_INTERVAL_MS)
            caches.lastLrclibCallMs = System.currentTimeMillis()
            val searchParams = "track_name=${enc(cleanTitle)}&artist_name=${enc(cleanArtist)}"
            val searchBody = httpGetString("https://lrclib.net/api/search?$searchParams")
            parseLrclibSearchJson(searchBody, cleanArtist, cleanTitle, track.durationMs)?.let { return it }

            // Fallback 2: free-text `q` search (handles diacritics, collaborations, & punctuation mismatches)
            throttle(caches.lastLrclibCallMs, LRCLIB_MIN_INTERVAL_MS)
            caches.lastLrclibCallMs = System.currentTimeMillis()
            val qCombined = enc("$cleanArtist $cleanTitle")
            val combinedBody = httpGetString("https://lrclib.net/api/search?q=$qCombined")
            parseLrclibSearchJson(combinedBody, cleanArtist, cleanTitle, track.durationMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    // =============================================================================================
    // ONLINE PROVIDER 2: LAST.FM (Optional user-supplied free API key)
    // =============================================================================================

    private suspend fun lookupLastFm(
        track: Track,
        searchArtist: String,
        apiKey: String,
        shareableAlbum: Boolean,
        albumKey: String,
        artistKey: String,
        caches: RunCaches
    ): LastFmTagResult? {
        if (apiKey.isBlank() || track.title.isBlank() || searchArtist.isBlank()) return null
        val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(searchArtist)
        val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
        val enc = { s: String -> URLEncoder.encode(s.trim(), "UTF-8") }
        val keyEnc = enc(apiKey)

        return try {
            currentCoroutineContext().ensureActive()
            // 1. Track-level top tags
            throttle(caches.lastLastFmCallMs, LASTFM_MIN_INTERVAL_MS)
            caches.lastLastFmCallMs = System.currentTimeMillis()
            val trackUrl = "https://ws.audioscrobbler.com/2.0/?method=track.getTopTags&artist=${enc(cleanArtist)}&track=${enc(cleanTitle)}&autocorrect=1&api_key=$keyEnc&format=json"
            val trackRes = httpGetString(trackUrl)?.let { parseLastFmTagsJson(it, cleanArtist) }
            if (trackRes != null && trackRes.genre != null && trackRes.languageHint != null) {
                return trackRes
            }

            // 2. Album-level top tags (cached per non-compilation album)
            var albumRes: LastFmTagResult? = null
            if (shareableAlbum) {
                albumRes = if (caches.albumLastFm.containsKey(albumKey)) {
                    caches.albumLastFm[albumKey]
                } else {
                    throttle(caches.lastLastFmCallMs, LASTFM_MIN_INTERVAL_MS)
                    caches.lastLastFmCallMs = System.currentTimeMillis()
                    val albumUrl = "https://ws.audioscrobbler.com/2.0/?method=album.getTopTags&artist=${enc(cleanArtist)}&album=${enc(track.album)}&autocorrect=1&api_key=$keyEnc&format=json"
                    httpGetString(albumUrl)?.let { parseLastFmTagsJson(it, cleanArtist) }
                        .also { caches.albumLastFm[albumKey] = it }
                }
                val mergedGenre = trackRes?.genre ?: albumRes?.genre
                val mergedLang = trackRes?.languageHint ?: albumRes?.languageHint
                if (mergedGenre != null && mergedLang != null) {
                    return LastFmTagResult(genre = mergedGenre, languageHint = mergedLang)
                }
            }

            // 3. Artist-level top tags (cached per artist)
            val artistRes = if (artistKey.isNotEmpty() && caches.artistLastFm.containsKey(artistKey)) {
                caches.artistLastFm[artistKey]
            } else {
                throttle(caches.lastLastFmCallMs, LASTFM_MIN_INTERVAL_MS)
                caches.lastLastFmCallMs = System.currentTimeMillis()
                val artistUrl = "https://ws.audioscrobbler.com/2.0/?method=artist.getTopTags&artist=${enc(cleanArtist)}&autocorrect=1&api_key=$keyEnc&format=json"
                httpGetString(artistUrl)?.let { parseLastFmTagsJson(it, cleanArtist) }
                    .also { if (artistKey.isNotEmpty()) caches.artistLastFm[artistKey] = it }
            }

            val mergedGenre = trackRes?.genre ?: albumRes?.genre ?: artistRes?.genre
            val mergedLang = trackRes?.languageHint ?: albumRes?.languageHint ?: artistRes?.languageHint
            if (mergedGenre == null && mergedLang == null) null
            else LastFmTagResult(genre = mergedGenre, languageHint = mergedLang)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    // =============================================================================================
    // ONLINE PROVIDER 3: DEEZER PUBLIC API (Keyless album genres, native titles & cover art)
    // =============================================================================================

    private suspend fun lookupDeezer(
        track: Track,
        searchArtist: String,
        shareableAlbum: Boolean,
        albumKey: String,
        caches: RunCaches
    ): OnlineMetadataMatch? {
        if (track.title.isBlank() || searchArtist.isBlank()) return null
        if (shareableAlbum && caches.albumDeezer.containsKey(albumKey)) {
            return caches.albumDeezer[albumKey]
        }
        val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(searchArtist)
        val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
        return try {
            currentCoroutineContext().ensureActive()
            throttle(caches.lastDeezerCallMs, DEEZER_MIN_INTERVAL_MS)
            caches.lastDeezerCallMs = System.currentTimeMillis()
            val q = URLEncoder.encode("$cleanArtist $cleanTitle", "UTF-8")
            val body = httpGetString("https://api.deezer.com/search?q=$q&limit=6") ?: return null
            val hit = parseDeezerSearchJson(body, cleanArtist, cleanTitle, track.album, track.durationMs)
                ?: return null

            var genre: String? = null
            var rawGenre: String? = null
            if (hit.albumId != null) {
                val cachedDetail = if (caches.deezerAlbumGenre.containsKey(hit.albumId)) {
                    caches.deezerAlbumGenre[hit.albumId]
                } else {
                    throttle(caches.lastDeezerCallMs, DEEZER_MIN_INTERVAL_MS)
                    caches.lastDeezerCallMs = System.currentTimeMillis()
                    httpGetString("https://api.deezer.com/album/${hit.albumId}")
                        ?.let { parseDeezerAlbumGenreDetailJson(it, cleanArtist) }
                        .also { caches.deezerAlbumGenre[hit.albumId] = it }
                }
                genre = cachedDetail?.first
                rawGenre = cachedDetail?.second
            }
            val result = if (genre == null && rawGenre == null && hit.coverUrl == null && hit.matchedNativeText == null) null
            else OnlineMetadataMatch(
                genre = genre,
                rawGenre = rawGenre,
                artworkUrl = hit.coverUrl,
                matchedNativeText = hit.matchedNativeText
            )
            if (shareableAlbum) caches.albumDeezer[albumKey] = result
            result
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    // =============================================================================================
    // ONLINE PROVIDER 4: iTUNES SEARCH API (Upgraded normalized matching + duration check)
    // =============================================================================================

    private suspend fun lookupItunes(track: Track, searchArtist: String): OnlineMetadataMatch? {
        if (track.title.isBlank() || searchArtist.isBlank()) return null
        val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(searchArtist)
        val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
        return try {
            currentCoroutineContext().ensureActive()
            val term = URLEncoder.encode("$cleanArtist $cleanTitle", "UTF-8")
            val body = httpGetString("https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=6")
                ?: return null
            parseItunesMetadataJson(body, cleanArtist, cleanTitle, track.album, track.durationMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    // =============================================================================================
    // ONLINE PROVIDER 5: MUSICBRAINZ (Recording + Work Language + Release-Group & Artist Genres)
    // =============================================================================================

    private suspend fun gateMusicBrainz() {
        musicBrainzGate.withLock {
            val nowMs = System.nanoTime() / 1_000_000L
            if (lastMusicBrainzRequestMs != Long.MIN_VALUE) {
                val waitMs = MUSICBRAINZ_MIN_INTERVAL_MS - (nowMs - lastMusicBrainzRequestMs)
                if (waitMs > 0L) delay(waitMs)
            }
            lastMusicBrainzRequestMs = System.nanoTime() / 1_000_000L
        }
    }

    private suspend fun lookupMusicBrainzRecording(track: Track, searchArtist: String): OnlineMetadataMatch? {
        if (track.title.isBlank() || searchArtist.isBlank()) return null
        val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
        val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(searchArtist)
        return try {
            currentCoroutineContext().ensureActive()
            gateMusicBrainz()
            val escapedTitle = GenreInferenceEngine.escapeLucene(cleanTitle)
            val escapedArtist = GenreInferenceEngine.escapeLucene(cleanArtist)

            // 1. Strict phrase match first
            val strictQ = URLEncoder.encode("recording:\"$escapedTitle\" AND artist:\"$escapedArtist\"", "UTF-8")
            val strictBody = httpGetString("https://musicbrainz.org/ws/2/recording/?query=$strictQ&fmt=json&limit=5")
            strictBody?.let { parseMusicBrainzMetadataJson(it, cleanArtist, cleanTitle, track.durationMs) }
                ?.let { return it }

            // 2. Relaxed token query fallback (catches curly quotes, subtitle differences, diacritics, featured credits)
            gateMusicBrainz()
            val relaxedQ = URLEncoder.encode("recording:($escapedTitle) AND artist:($escapedArtist)", "UTF-8")
            val relaxedBody = httpGetString("https://musicbrainz.org/ws/2/recording/?query=$relaxedQ&fmt=json&limit=5")
                ?: return null
            parseMusicBrainzMetadataJson(relaxedBody, cleanArtist, cleanTitle, track.durationMs)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun lookupMusicBrainzWorkLanguage(recordingMbid: String): String? {
        return try {
            currentCoroutineContext().ensureActive()
            gateMusicBrainz()
            val body = httpGetString("https://musicbrainz.org/ws/2/recording/$recordingMbid?inc=work-rels&fmt=json")
                ?: return null
            parseMusicBrainzWorkLanguageJson(body)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun lookupMusicBrainzEntityGenre(
        entityType: String,
        mbid: String,
        caches: RunCaches
    ): String? {
        val cacheKey = "$entityType:$mbid"
        if (caches.mbEntityGenre.containsKey(cacheKey)) return caches.mbEntityGenre[cacheKey]
        return try {
            currentCoroutineContext().ensureActive()
            gateMusicBrainz()
            val body = httpGetString("https://musicbrainz.org/ws/2/$entityType/$mbid?inc=genres+tags&fmt=json")
            val genre = body?.let { parseMusicBrainzEntityGenreJson(it) }
            caches.mbEntityGenre[cacheKey] = genre
            genre
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun lookupMusicBrainzArtistInfo(
        artistMbid: String,
        caches: RunCaches
    ): Pair<String?, String?> {
        caches.mbArtistInfo[artistMbid]?.let { return it }
        return try {
            currentCoroutineContext().ensureActive()
            gateMusicBrainz()
            val body = httpGetString("https://musicbrainz.org/ws/2/artist/$artistMbid?inc=genres+tags&fmt=json")
            val res = body?.let { parseMusicBrainzArtistJson(it) } ?: (null to null)
            caches.mbArtistInfo[artistMbid] = res
            res
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null to null
        }
    }

    private suspend fun lookupMusicBrainzArtistByName(
        artistName: String,
        artistKey: String,
        caches: RunCaches
    ): Pair<String?, String?> {
        caches.mbArtistByName[artistKey]?.let { return it }
        return try {
            currentCoroutineContext().ensureActive()
            gateMusicBrainz()
            val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(artistName)
            val escapedArtist = GenreInferenceEngine.escapeLucene(cleanArtist)
            val q = URLEncoder.encode("artist:\"$escapedArtist\"", "UTF-8")
            val body = httpGetString("https://musicbrainz.org/ws/2/artist/?query=$q&fmt=json&limit=3")
            val res = body?.let { parseMusicBrainzArtistSearchJson(it, cleanArtist) } ?: (null to null)
            caches.mbArtistByName[artistKey] = res
            res
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null to null
        }
    }

    private suspend fun throttle(lastCallMs: Long, minIntervalMs: Long) {
        if (lastCallMs <= 0L) return
        val elapsed = System.currentTimeMillis() - lastCallMs
        if (elapsed < minIntervalMs) delay(minIntervalMs - elapsed)
    }

    private suspend fun downloadAndSaveArtwork(urlStr: String): String? {
        return try {
            currentCoroutineContext().ensureActive()
            val bytes = httpGetBytes(urlStr, maxBytes = MAX_ARTWORK_BYTES) ?: return null
            artworkCache.saveArtworkBytes(bytes)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun httpGetString(urlStr: String): String? =
        httpGetBytes(urlStr, maxBytes = MAX_JSON_BYTES)?.let { String(it, Charsets.UTF_8) }

    private suspend fun httpGetBytes(urlStr: String, maxBytes: Int): ByteArray? {
        currentCoroutineContext().ensureActive()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 5_000
            readTimeout = 7_000
            setRequestProperty("User-Agent", "SunMusicApp/0.1.0 (https://sunmusic.app)")
            setRequestProperty("Accept", "application/json")
        }
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        return try {
            currentCoroutineContext().ensureActive()
            if (conn.responseCode !in 200..299) return null
            BufferedInputStream(conn.inputStream).use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    private class RunCaches {
        val albumArtwork = HashMap<String, String>()
        val albumItunes = HashMap<String, OnlineMetadataMatch?>()
        val albumDeezer = HashMap<String, OnlineMetadataMatch?>()
        val deezerAlbumGenre = HashMap<Long, Pair<String?, String?>?>()
        val albumLastFm = HashMap<String, LastFmTagResult?>()
        val artistLastFm = HashMap<String, LastFmTagResult?>()
        val mbEntityGenre = HashMap<String, String?>()
        val mbArtistInfo = HashMap<String, Pair<String?, String?>>()
        val mbArtistByName = HashMap<String, Pair<String?, String?>>()
        var lastItunesCallMs = 0L
        var lastDeezerCallMs = 0L
        var lastLastFmCallMs = 0L
        var lastLrclibCallMs = 0L
    }

    /**
     * Majority-vote peer index: prevents a single misclassified track from poisoning an entire album
     * or bilingual artist, and never pools votes across "Various Artists" / compilation albums.
     */
    private class PeerMetadataIndex(catalog: List<Track>) {
        private val genreVotesByAlbum = HashMap<String, MutableMap<String, Int>>()
        private val genreVotesByArtist = HashMap<String, MutableMap<String, Int>>()
        private val langVotesByAlbum = HashMap<String, MutableMap<String, Int>>()
        private val langVotesByArtist = HashMap<String, MutableMap<String, Int>>()
        private val artByAlbum = HashMap<String, String>()

        init {
            for (t in catalog) {
                if (Track.isValidGenreTag(t.effectiveGenre)) {
                    recordGenre(t, t.effectiveGenre)
                }
                if (Track.isValidLanguageTag(t.effectiveLanguage)) {
                    recordLanguage(t, t.effectiveLanguage)
                }
                if (hasShareableAlbum(t) && !t.artworkKey.isNullOrBlank()) {
                    artByAlbum.putIfAbsent(t.albumKey, t.artworkKey)
                }
            }
        }

        private fun pickMajority(votes: Map<String, Int>?, minShare: Float): String? {
            if (votes.isNullOrEmpty()) return null
            val total = votes.values.sum()
            if (total <= 0) return null
            val sorted = votes.entries.sortedByDescending { it.value }
            val top = sorted.first()
            val runnerUp = sorted.getOrNull(1)?.value ?: 0
            if (top.value <= runnerUp && runnerUp > 0) return null
            return if (top.value.toFloat() / total.toFloat() >= minShare) top.key else null
        }

        fun albumGenre(t: Track): String? =
            if (hasShareableAlbum(t)) pickMajority(genreVotesByAlbum[t.albumKey], minShare = 0.50f) else null

        fun artistGenre(t: Track): String? {
            val k = MetadataTextAnalyzer.foldForCompare(searchArtistForTrack(t))
            return if (k.isEmpty()) null else pickMajority(genreVotesByArtist[k], minShare = 0.60f)
        }

        fun albumLanguage(t: Track): String? =
            if (hasShareableAlbum(t)) pickMajority(langVotesByAlbum[t.albumKey], minShare = 0.60f) else null

        // Require >= 75% consensus across an artist's tracks so bilingual artists don't overwrite each other
        fun artistLanguage(t: Track): String? {
            val k = MetadataTextAnalyzer.foldForCompare(searchArtistForTrack(t))
            return if (k.isEmpty()) null else pickMajority(langVotesByArtist[k], minShare = 0.75f)
        }

        fun albumArtwork(t: Track): String? = if (hasShareableAlbum(t)) artByAlbum[t.albumKey] else null

        fun recordGenre(t: Track, genre: String) {
            if (hasShareableAlbum(t)) {
                val map = genreVotesByAlbum.getOrPut(t.albumKey) { HashMap() }
                map[genre] = (map[genre] ?: 0) + 1
            }
            val k = MetadataTextAnalyzer.foldForCompare(searchArtistForTrack(t))
            if (k.isNotEmpty()) {
                val map = genreVotesByArtist.getOrPut(k) { HashMap() }
                map[genre] = (map[genre] ?: 0) + 1
            }
        }

        fun recordLanguage(t: Track, language: String) {
            if (hasShareableAlbum(t)) {
                val map = langVotesByAlbum.getOrPut(t.albumKey) { HashMap() }
                map[language] = (map[language] ?: 0) + 1
            }
            val k = MetadataTextAnalyzer.foldForCompare(searchArtistForTrack(t))
            if (k.isNotEmpty()) {
                val map = langVotesByArtist.getOrPut(k) { HashMap() }
                map[language] = (map[language] ?: 0) + 1
            }
        }

        fun recordArtwork(t: Track, key: String) {
            if (hasShareableAlbum(t)) {
                artByAlbum.putIfAbsent(t.albumKey, key)
            }
        }
    }

    companion object {
        private const val ITUNES_MIN_INTERVAL_MS = 160L
        private const val DEEZER_MIN_INTERVAL_MS = 140L
        private const val LRCLIB_MIN_INTERVAL_MS = 180L
        private const val LASTFM_MIN_INTERVAL_MS = 280L
        private const val MUSICBRAINZ_MIN_INTERVAL_MS = 1_100L
        private const val MAX_JSON_BYTES = 2 * 1024 * 1024
        private const val MAX_ARTWORK_BYTES = 5 * 1024 * 1024

        private val GENERIC_ARTISTS = setOf(
            "", "various artists", "various", "va", "v a", "compilation", "soundtrack",
            "original soundtrack", "ost", "varios artistas", "unknown artist", "unknown"
        )
        private val GENERIC_ALBUMS = setOf(
            "", "unknown album", "singles", "single", "downloads", "download", "music", "various"
        )

        private fun JSONObject.optCleanString(key: String): String =
            if (has(key) && !isNull(key)) optString(key, "").trim().takeIf { !it.equals("null", ignoreCase = true) }.orEmpty() else ""

        internal fun stripLrcTimestamps(raw: String): String = MetadataTextAnalyzer.stripLrcTimestamps(raw)
        internal fun detectLanguageFromScript(text: String?): String? = MetadataTextAnalyzer.detectLanguageFromScript(text)
        internal fun detectLanguageFromText(text: String?, strictShortText: Boolean = false): String? =
            MetadataTextAnalyzer.detectLanguageFromText(text, strictShortText)
        internal fun inferLanguageFromGenre(genre: String?): String? = MetadataTextAnalyzer.inferLanguageFromGenre(genre)

        /**
         * Returns the track's performing artist for online lookups, avoiding generic album-artist
         * placeholders like `"Various Artists"` or `"Soundtrack"` on compilation albums.
         */
        internal fun searchArtistForTrack(track: Track): String {
            val primaryFromTrack = ArtistCredits.primaryArtist(track.artist).trim()
            if (primaryFromTrack.isNotEmpty() && MetadataTextAnalyzer.foldForCompare(primaryFromTrack) !in GENERIC_ARTISTS) {
                return primaryFromTrack
            }
            val owner = track.ownerArtist.trim()
            if (owner.isNotEmpty() && MetadataTextAnalyzer.foldForCompare(owner) !in GENERIC_ARTISTS) {
                return owner
            }
            return track.artist.trim()
        }

        /**
         * True only when [track] belongs to a real, single-artist album (never `"Unknown Album"`,
         * `"Downloads"`, or a `"Various Artists"` compilation) so album-level caches & peer votes
         * cannot cross-contaminate multi-artist / multi-language compilations.
         */
        internal fun hasShareableAlbum(track: Track): Boolean {
            val foldedAlbum = MetadataTextAnalyzer.foldForCompare(track.album)
            if (foldedAlbum in GENERIC_ALBUMS) return false
            val foldedOwner = MetadataTextAnalyzer.foldForCompare(track.ownerArtist)
            val foldedAlbumArtist = MetadataTextAnalyzer.foldForCompare(track.albumArtist.orEmpty())
            if (foldedOwner in GENERIC_ARTISTS || foldedAlbumArtist in GENERIC_ARTISTS) return false
            return true
        }

        /**
         * Evidence-ordered language resolution waterfall:
         * Lyrics -> MusicBrainz Work -> Unambiguous Non-Latin Script (local or online) ->
         * Non-English Release Metadata -> Last.fm / Regional Genres -> Non-English Short Title ->
         * Album Peer Consensus -> Pure CJK (Chinese) -> Artist Origin Country -> Artist Peer ->
         * Last-Resort English / Multi-Word Title.
         */
        internal suspend fun resolveLanguageFromSignals(
            title: String,
            album: String,
            hasShareableAlbum: Boolean,
            lyricsLanguage: String? = null,
            mbWorkLanguage: String? = null,
            onlineNativeText: String? = null,
            mbReleaseLanguage: String? = null,
            lastFmLanguageHint: String? = null,
            genreHints: List<String?> = emptyList(),
            albumPeerLanguage: String? = null,
            artistCountryLanguage: String? = null,
            artistPeerLanguage: String? = null,
            languageIdentifier: TextLanguageIdentifier? = null
        ): String? {
            // 1. Actual sung lyrics (or LRCLIB instrumental)
            MetadataTextAnalyzer.normalizeLanguageLabel(lyricsLanguage)?.let { return it }

            // 2. MusicBrainz Work true sung language
            MetadataTextAnalyzer.normalizeLanguageLabel(mbWorkLanguage)?.let { return it }

            // 3. Unambiguous non-Latin script in local title/album (Kana, Hangul, Devanagari, Arabic, Cyrillic, Thai...)
            MetadataTextAnalyzer.detectLanguageFromScript("$title $album", allowAmbiguousCjk = false)?.let { return it }

            // 4. Unambiguous non-Latin script returned by online catalogs (rescues Romanized local tags!)
            MetadataTextAnalyzer.detectLanguageFromScript(onlineNativeText, allowAmbiguousCjk = false)?.let { return it }

            // 5. Non-English MusicBrainz release text-representation
            MetadataTextAnalyzer.normalizeLanguageLabel(mbReleaseLanguage)
                ?.takeIf { it != "English" }
                ?.let { return it }

            // 6. Last.fm explicit language/regional tag
            MetadataTextAnalyzer.normalizeLanguageLabel(lastFmLanguageHint)?.let { return it }

            // 7. Regional genres (K-Pop -> Korean, J-Pop/Anime -> Japanese, Reggaeton/Urbano -> Spanish, Bollywood -> Hindi, etc.)
            for (g in genreHints) {
                MetadataTextAnalyzer.inferLanguageFromGenre(g)?.let { return it }
            }

            // 8. High-precision non-English short-title cues (never returns English here!)
            val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(title)
            MetadataTextAnalyzer.detectNonEnglishShortTitle(cleanTitle)?.let { return it }
            if (hasShareableAlbum && album.isNotBlank()) {
                MetadataTextAnalyzer.detectNonEnglishShortTitle("$cleanTitle $album")?.let { return it }
            }

            // 9. Album majority consensus (>= 60% on non-compilation albums)
            if (hasShareableAlbum) {
                MetadataTextAnalyzer.normalizeLanguageLabel(albumPeerLanguage)?.let { return it }
            }

            // 10. Ambiguous pure CJK (Han/Kanji without Kana -> Chinese now that Japanese Work/Genre/Script ran)
            MetadataTextAnalyzer.detectLanguageFromScript("$title $album", allowAmbiguousCjk = true)?.let { return it }
            MetadataTextAnalyzer.detectLanguageFromScript(onlineNativeText, allowAmbiguousCjk = true)?.let { return it }

            // 11. MusicBrainz artist origin country tie-breaker
            MetadataTextAnalyzer.normalizeLanguageLabel(artistCountryLanguage)?.let { return it }

            // 12. Artist catalog majority consensus (>= 75%)
            MetadataTextAnalyzer.normalizeLanguageLabel(artistPeerLanguage)?.let { return it }

            // 13. Last-resort English / multi-word title check (only after every authoritative signal missed)
            MetadataTextAnalyzer.detectEnglishShortTitle(cleanTitle)?.let { return it }
            if (languageIdentifier != null) {
                val titleWordCount = cleanTitle.trim().split(Regex("""\s+""")).count { it.any { c -> c.isLetter() } }
                if (titleWordCount >= 3) {
                    runCatching { languageIdentifier.identify(cleanTitle, minConfidence = 0.88f)?.first }
                        .getOrNull()
                        ?.let { MetadataTextAnalyzer.normalizeLanguageLabel(it) }
                        ?.let { return it }
                }
            }
            return null
        }

        /**
         * Parses Last.fm `track.getTopTags`, `album.getTopTags`, or `artist.getTopTags` JSON.
         * Prefers specific subgenres over overly broad parent tags when the subgenre has strong votes.
         */
        internal fun parseLastFmTagsJson(rawJson: String, artistName: String = ""): LastFmTagResult? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            if (root.has("error")) return null
            val topTags = root.optJSONObject("toptags") ?: return null
            val tagsArr = topTags.optJSONArray("tag") ?: return null

            val rawTags = ArrayList<Pair<String, Int>>(tagsArr.length())
            val genreCandidates = ArrayList<Pair<String, Int>>()
            for (i in 0 until tagsArr.length()) {
                val obj = tagsArr.optJSONObject(i) ?: continue
                val name = obj.optCleanString("name")
                val count = obj.optInt("count", 0)
                if (name.isEmpty() || count <= 0) continue
                rawTags.add(name to count)
                val normalized = MetadataTextAnalyzer.normalizeGenreLabel(name, artistName)
                if (normalized != null) {
                    genreCandidates.add(normalized to count)
                }
            }
            if (rawTags.isEmpty()) return null

            val langHint = MetadataTextAnalyzer.inferLanguageFromTags(rawTags)
            val bestGenre = selectBestGenreFromWeightedTags(genreCandidates)
            if (bestGenre == null && langHint == null) return null
            return LastFmTagResult(genre = bestGenre, languageHint = langHint)
        }

        internal fun selectBestGenreFromWeightedTags(candidates: List<Pair<String, Int>>): String? {
            if (candidates.isEmpty()) return null
            val merged = LinkedHashMap<String, Int>()
            for ((g, c) in candidates) {
                merged[g] = (merged[g] ?: 0) + c
            }
            val sorted = merged.entries.sortedByDescending { it.value }
            val top = sorted.first()
            if (MetadataTextAnalyzer.isBroadGenre(top.key)) {
                val specific = sorted.firstOrNull { entry ->
                    !MetadataTextAnalyzer.isBroadGenre(entry.key) &&
                        entry.value >= (top.value * 0.35f).toInt().coerceAtLeast(1)
                }
                if (specific != null) return specific.key
            }
            return top.key
        }

        internal fun parseLrclibSingleJson(rawJson: String?): LrclibLookupResult? {
            if (rawJson.isNullOrBlank()) return null
            val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            return extractLrclibObject(obj)
        }

        internal fun parseLrclibSearchJson(
            rawJson: String?,
            targetArtist: String,
            targetTitle: String,
            targetDurationMs: Long = 0L
        ): LrclibLookupResult? {
            if (rawJson.isNullOrBlank()) return null
            val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return null
            var bestScore = -1f
            var bestResult: LrclibLookupResult? = null

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                // Skip rows that have neither lyrics nor instrumental flag so they never mask a real hit!
                val extracted = extractLrclibObject(obj) ?: continue

                val candArtist = obj.optCleanString("artistName")
                val candTitle = obj.optCleanString("trackName")
                val artistSim = MetadataTextAnalyzer.tokenSimilarity(targetArtist, candArtist)
                val titleSim = MetadataTextAnalyzer.tokenSimilarity(targetTitle, candTitle)
                if (artistSim < 0.72f || titleSim < 0.72f) continue

                val durMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                val durDelta = MetadataTextAnalyzer.durationScoreDelta(targetDurationMs, durMs)
                if (durDelta < 0) continue

                // Prefer real lyrics over instrumental-only rows if both match
                val lyricsBonus = if (!extracted.isInstrumental) 0.45f else 0f
                val score = artistSim * 2f + titleSim * 2f + durDelta * 0.5f + lyricsBonus
                if (score > bestScore) {
                    bestScore = score
                    bestResult = extracted
                }
            }
            return bestResult
        }

        private fun extractLrclibObject(obj: JSONObject): LrclibLookupResult? {
            val instrumental = obj.optBoolean("instrumental", false)
            val synced = obj.optCleanString("syncedLyrics")
            val plain = obj.optCleanString("plainLyrics")
            return when {
                synced.isNotEmpty() -> LrclibLookupResult(
                    lyricsText = stripLrcTimestamps(synced),
                    rawLrcOrPlain = synced,
                    isSynchronized = true,
                    isInstrumental = false
                )
                plain.isNotEmpty() -> LrclibLookupResult(
                    lyricsText = plain,
                    rawLrcOrPlain = plain,
                    isSynchronized = false,
                    isInstrumental = false
                )
                instrumental -> LrclibLookupResult(isInstrumental = true)
                else -> null
            }
        }

        internal fun parseDeezerSearchJson(
            rawJson: String,
            targetArtist: String,
            targetTitle: String,
            targetAlbum: String = "",
            targetDurationMs: Long = 0L
        ): DeezerSearchMatch? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val data = root.optJSONArray("data") ?: return null

            var bestScore = 0f
            var bestAlbumId: Long? = null
            var bestCover: String? = null
            var bestNativeText: String? = null

            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val itemTitle = item.optCleanString("title")
                val itemArtist = item.optJSONObject("artist")?.optCleanString("name").orEmpty()
                val albumObj = item.optJSONObject("album")
                val itemAlbum = albumObj?.optCleanString("title").orEmpty()

                val artistSim = MetadataTextAnalyzer.tokenSimilarity(targetArtist, itemArtist)
                val titleSim = MetadataTextAnalyzer.tokenSimilarity(targetTitle, itemTitle)
                if (artistSim < 0.55f || titleSim < 0.55f) continue

                val albumSim = if (targetAlbum.isNotBlank() && !targetAlbum.equals("Unknown Album", ignoreCase = true)) {
                    MetadataTextAnalyzer.tokenSimilarity(targetAlbum, itemAlbum)
                } else 0f
                val durMs = item.optLong("duration", 0L) * 1000L
                val durDelta = MetadataTextAnalyzer.durationScoreDelta(targetDurationMs, durMs)
                if (durDelta < 0) continue

                val score = artistSim * 2.5f + titleSim * 2.5f + albumSim + durDelta * 0.6f
                if (score > bestScore) {
                    bestScore = score
                    bestAlbumId = albumObj?.optLong("id", 0L)?.takeIf { it > 0L }
                    bestCover = albumObj?.optCleanString("cover_big")?.takeIf { it.isNotEmpty() }
                        ?: albumObj?.optCleanString("cover_xl")?.takeIf { it.isNotEmpty() }
                    val candidateText = "$itemTitle $itemAlbum".trim()
                    bestNativeText = candidateText.takeIf { MetadataTextAnalyzer.containsNonLatinLetters(it) }
                }
            }
            if (bestAlbumId == null && bestCover == null && bestNativeText == null) return null
            return DeezerSearchMatch(albumId = bestAlbumId, coverUrl = bestCover, matchedNativeText = bestNativeText)
        }

        internal fun parseDeezerAlbumGenreJson(rawJson: String, artistName: String = ""): String? =
            parseDeezerAlbumGenreDetailJson(rawJson, artistName)?.first

        internal fun parseDeezerAlbumGenreDetailJson(rawJson: String, artistName: String = ""): Pair<String?, String?>? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val genres = root.optJSONObject("genres")?.optJSONArray("data") ?: return null
            val candidates = ArrayList<Pair<String, Int>>()
            val rawNames = ArrayList<String>()
            for (i in 0 until genres.length()) {
                val gObj = genres.optJSONObject(i) ?: continue
                val rawName = gObj.optCleanString("name")
                if (rawName.isNotEmpty()) rawNames.add(rawName)
                val norm = MetadataTextAnalyzer.normalizeGenreLabel(rawName, artistName)
                if (norm != null) {
                    candidates.add(norm to (100 - i * 10).coerceAtLeast(10))
                }
            }
            val bestGenre = selectBestGenreFromWeightedTags(candidates)
            val rawJoined = rawNames.joinToString(" / ").takeIf { it.isNotBlank() }
            if (bestGenre == null && rawJoined == null) return null
            return bestGenre to rawJoined
        }

        internal fun parseItunesMetadataJson(
            rawJson: String,
            targetArtist: String,
            targetTitle: String,
            targetAlbum: String = "",
            targetDurationMs: Long = 0L
        ): OnlineMetadataMatch? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val results = root.optJSONArray("results") ?: return null
            val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(targetArtist)
            val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(targetTitle)

            var bestScore = 0f
            var bestGenre: String? = null
            var bestRawGenre: String? = null
            var bestArtwork: String? = null
            var bestNativeText: String? = null

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val itemArtist = item.optCleanString("artistName")
                val itemTitle = item.optCleanString("trackName")
                val itemAlbum = item.optCleanString("collectionName")

                val artistSim = MetadataTextAnalyzer.tokenSimilarity(cleanArtist, itemArtist)
                val titleSim = MetadataTextAnalyzer.tokenSimilarity(cleanTitle, itemTitle)
                val albumSim = if (targetAlbum.isNotBlank() && !targetAlbum.equals("Unknown Album", ignoreCase = true)) {
                    MetadataTextAnalyzer.tokenSimilarity(targetAlbum, itemAlbum)
                } else 0f

                var score = 0f
                val artistMatched = artistSim >= 0.55f
                val titleMatched = titleSim >= 0.55f
                if (artistMatched) score += 2f * artistSim
                if (titleMatched) score += 2f * titleSim
                if (albumSim >= 0.55f) score += albumSim

                val itemDurMs = item.optLong("trackTimeMillis", 0L)
                val durDelta = MetadataTextAnalyzer.durationScoreDelta(targetDurationMs, itemDurMs)
                score += durDelta * 0.5f

                if (score < 1.5f) continue

                val rawGenre = item.optCleanString("primaryGenreName").takeIf { it.isNotEmpty() }
                val genre = MetadataTextAnalyzer.normalizeGenreLabel(rawGenre, cleanArtist)
                val artSmall = item.optCleanString("artworkUrl100")
                val strongMatch = artistMatched && (titleMatched || albumSim >= 0.55f) && durDelta >= 0
                val artHiRes = if (strongMatch && artSmall.isNotEmpty()) {
                    artSmall.replace("100x100bb", "600x600bb")
                } else null
                val nativeText = if (strongMatch) {
                    "$itemTitle $itemAlbum".trim().takeIf { MetadataTextAnalyzer.containsNonLatinLetters(it) }
                } else null

                if (genre == null && artHiRes == null && rawGenre == null && nativeText == null) continue

                if (score > bestScore) {
                    bestScore = score
                    bestGenre = genre
                    bestRawGenre = rawGenre
                    bestArtwork = artHiRes
                    bestNativeText = nativeText
                }
            }
            if (bestScore < 1.5f || (bestGenre == null && bestArtwork == null && bestNativeText == null)) return null
            return OnlineMetadataMatch(
                genre = bestGenre,
                rawGenre = bestRawGenre,
                artworkUrl = bestArtwork,
                matchedNativeText = bestNativeText
            )
        }

        internal fun parseMusicBrainzMetadataJson(
            rawJson: String,
            targetArtist: String = "",
            targetTitle: String = "",
            targetDurationMs: Long = 0L
        ): OnlineMetadataMatch? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val recordings = root.optJSONArray("recordings") ?: return null

            var bestGenre: String? = null
            var bestLanguage: String? = null
            val scoredRecordingIds = ArrayList<Pair<String, Float>>()
            var bestReleaseMbid: String? = null
            var bestReleaseGroupMbid: String? = null
            var bestArtistMbid: String? = null
            var bestNativeText: String? = null

            for (i in 0 until recordings.length()) {
                val rec = recordings.optJSONObject(i) ?: continue
                val recScore = if (rec.has("score") && !rec.isNull("score")) rec.optInt("score", 100) else 100
                if (recScore < 65) continue

                val recTitle = rec.optCleanString("title")
                val titleSim = if (targetTitle.isNotBlank() && recTitle.isNotEmpty()) {
                    MetadataTextAnalyzer.tokenSimilarity(targetTitle, recTitle)
                } else 1f
                if (targetTitle.isNotBlank() && recTitle.isNotEmpty() && titleSim < 0.45f) continue

                var durDelta = 0
                if (targetDurationMs > 10_000L) {
                    val recLen = rec.optLong("length", 0L)
                    durDelta = MetadataTextAnalyzer.durationScoreDelta(targetDurationMs, recLen)
                    if (durDelta < 0) continue
                }

                if (bestNativeText == null && recTitle.isNotEmpty() && MetadataTextAnalyzer.containsNonLatinLetters(recTitle)) {
                    bestNativeText = recTitle
                }

                val id = rec.optCleanString("id")
                if (id.length == 36) {
                    val rank = (recScore / 100f) + titleSim * 2f + durDelta * 0.5f
                    scoredRecordingIds.add(id to rank)
                }

                if (bestArtistMbid == null) {
                    val credits = rec.optJSONArray("artist-credit")
                    val firstArtist = credits?.optJSONObject(0)?.optJSONObject("artist")
                    val aId = firstArtist?.optCleanString("id").orEmpty()
                    if (aId.length == 36) bestArtistMbid = aId
                }

                // Recording tags
                if (bestGenre == null) {
                    val tags = rec.optJSONArray("tags")
                    if (tags != null) {
                        val cands = ArrayList<Pair<String, Int>>()
                        for (t in 0 until tags.length()) {
                            val tObj = tags.optJSONObject(t) ?: continue
                            val count = tObj.optInt("count", 0)
                            if (count <= 0) continue
                            val norm = MetadataTextAnalyzer.normalizeGenreLabel(tObj.optCleanString("name"), targetArtist)
                            if (norm != null) cands.add(norm to count)
                        }
                        bestGenre = selectBestGenreFromWeightedTags(cands)
                    }
                }

                val releases = rec.optJSONArray("releases") ?: continue
                for (r in 0 until releases.length()) {
                    val rel = releases.optJSONObject(r) ?: continue
                    if (bestReleaseMbid == null) {
                        val rid = rel.optCleanString("id")
                        if (rid.length == 36) bestReleaseMbid = rid
                    }
                    if (bestReleaseGroupMbid == null) {
                        val rgId = rel.optJSONObject("release-group")?.optCleanString("id").orEmpty()
                        if (rgId.length == 36) bestReleaseGroupMbid = rgId
                    }
                    if (bestLanguage == null) {
                        val textRep = rel.optJSONObject("text-representation")
                        val code = textRep?.optCleanString("language")?.lowercase(Locale.US)
                        val mapped = MetadataTextAnalyzer.codeToLanguage(code)
                        // Ignore "eng" on release packaging metadata (international releases of Spanish/foreign
                        // songs frequently default text-representation.language to "eng").
                        if (mapped != null && mapped != "English") {
                            bestLanguage = mapped
                        }
                    }
                }
            }

            val topRecordingIds = scoredRecordingIds
                .sortedByDescending { it.second }
                .map { it.first }
                .distinct()
                .take(2)
            val bestRecordingMbid = topRecordingIds.firstOrNull()

            if (bestGenre == null && bestLanguage == null && bestReleaseMbid == null &&
                bestRecordingMbid == null && bestReleaseGroupMbid == null && bestArtistMbid == null &&
                bestNativeText == null
            ) {
                return null
            }
            return OnlineMetadataMatch(
                genre = bestGenre,
                language = bestLanguage,
                recordingMbid = bestRecordingMbid,
                recordingMbids = topRecordingIds,
                releaseMbid = bestReleaseMbid,
                releaseGroupMbid = bestReleaseGroupMbid,
                artistMbid = bestArtistMbid,
                matchedNativeText = bestNativeText
            )
        }

        /** Extracts the true sung language(s) from a MusicBrainz `/ws/2/recording/{id}?inc=work-rels` response. */
        internal fun parseMusicBrainzWorkLanguageJson(rawJson: String): String? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val relations = root.optJSONArray("relations") ?: return null
            for (i in 0 until relations.length()) {
                val rel = relations.optJSONObject(i) ?: continue
                val work = rel.optJSONObject("work") ?: continue
                val langs = work.optJSONArray("languages")
                if (langs != null) {
                    for (l in 0 until langs.length()) {
                        val mapped = MetadataTextAnalyzer.codeToLanguage(langs.optString(l, ""))
                        if (mapped != null) return mapped
                    }
                }
                val singleLang = work.optCleanString("language")
                MetadataTextAnalyzer.codeToLanguage(singleLang)?.let { return it }
            }
            return null
        }

        /** Extracts official MusicBrainz `genres` (preferred) or `tags` from a Release-Group or Artist JSON. */
        internal fun parseMusicBrainzEntityGenreJson(rawJson: String): String? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            return extractEntityGenreFromObject(root)
        }

        private fun extractEntityGenreFromObject(root: JSONObject): String? {
            val genreCandidates = ArrayList<Pair<String, Int>>()
            val genresArr = root.optJSONArray("genres")
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val obj = genresArr.optJSONObject(i) ?: continue
                    val count = obj.optInt("count", 1).coerceAtLeast(1)
                    val norm = MetadataTextAnalyzer.normalizeGenreLabel(obj.optCleanString("name"))
                    if (norm != null) genreCandidates.add(norm to count * 2)
                }
            }
            val tagsArr = root.optJSONArray("tags")
            if (tagsArr != null) {
                for (i in 0 until tagsArr.length()) {
                    val obj = tagsArr.optJSONObject(i) ?: continue
                    val count = obj.optInt("count", 0)
                    if (count <= 0) continue
                    val norm = MetadataTextAnalyzer.normalizeGenreLabel(obj.optCleanString("name"))
                    if (norm != null) genreCandidates.add(norm to count)
                }
            }
            return selectBestGenreFromWeightedTags(genreCandidates)
        }

        /** Extracts (genre, country-based language tie-breaker) from a MusicBrainz `/ws/2/artist/{id}?inc=genres+tags` response. */
        internal fun parseMusicBrainzArtistJson(rawJson: String): Pair<String?, String?> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null to null
            val genre = extractEntityGenreFromObject(root)
            val country = root.optCleanString("country")
            val countryLang = MetadataTextAnalyzer.countryToLanguage(country)
            return genre to countryLang
        }

        /** Parses a MusicBrainz `/ws/2/artist/?query=...` search response for an artist's genre & country. */
        internal fun parseMusicBrainzArtistSearchJson(rawJson: String, targetArtist: String): Pair<String?, String?> {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null to null
            val artists = root.optJSONArray("artists") ?: return null to null
            for (i in 0 until artists.length()) {
                val obj = artists.optJSONObject(i) ?: continue
                if (obj.optInt("score", 0) < 85) continue
                val name = obj.optCleanString("name")
                val sortName = obj.optCleanString("sort-name")
                val nameMatches = MetadataTextAnalyzer.tokenSimilarity(targetArtist, name) >= 0.75f ||
                    MetadataTextAnalyzer.tokenSimilarity(targetArtist, sortName) >= 0.75f
                var aliasMatches = false
                if (!nameMatches) {
                    val aliases = obj.optJSONArray("aliases")
                    if (aliases != null) {
                        for (a in 0 until aliases.length()) {
                            val aName = aliases.optJSONObject(a)?.optCleanString("name").orEmpty()
                            if (MetadataTextAnalyzer.tokenSimilarity(targetArtist, aName) >= 0.80f) {
                                aliasMatches = true
                                break
                            }
                        }
                    }
                }
                if (!nameMatches && !aliasMatches) continue

                val genre = extractEntityGenreFromObject(obj)
                val country = obj.optCleanString("country")
                val countryLang = MetadataTextAnalyzer.countryToLanguage(country)
                if (genre != null || countryLang != null) {
                    return genre to countryLang
                }
            }
            return null to null
        }
    }
}
