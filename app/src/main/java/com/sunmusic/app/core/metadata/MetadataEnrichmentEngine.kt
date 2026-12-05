package com.sunmusic.app.core.metadata

import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.files.ArtworkCache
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
    val language: String? = null,
    val artworkUrl: String? = null,
    val releaseMbid: String? = null
)

/**
 * In-app metadata enrichment engine that fills missing **genre**, **language**, and **cover art**
 * directly from on-device signals (sibling peers, cached lyrics, script/stopword analysis) and
 * keyless public online APIs (iTunes Search API + MusicBrainz + Cover Art Archive), persisting
 * results cleanly to Room and persistent [ArtworkCache] without modifying original audio files.
 */
class MetadataEnrichmentEngine(
    private val trackDao: TrackDao,
    private val metaDao: LibraryMetaDao,
    private val artworkCache: ArtworkCache,
    private val genreInferenceEngine: GenreInferenceEngine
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
     * Launches a cancellable background pass across all tracks missing genre, language, or cover art.
     * Progress and final summary are exposed via [progressFlow].
     */
    fun startBatchEnrichment(allTracks: List<Track>, onComplete: (String) -> Unit = {}) {
        if (activeBatchJob?.isActive == true || _progress.value.isRunning) return
        _progress.value = MetadataEnrichmentProgress(isRunning = true, currentTitle = "Preparing metadata scan...")
        activeBatchJob = scope.launch {
            val summary = enrichMissingTracks(allTracks)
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
            val missingLanguage = !Track.isValidGenreTag(track.effectiveLanguage)
            val missingCover = track.artworkKey.isNullOrBlank()
            if (!missingGenre && !missingLanguage && !missingCover) {
                return@withContext TrackEnrichmentResult()
            }

            val cachedLyrics = loadCachedLyricsText(track)
            var foundGenre = if (missingGenre) peers.albumGenre(track) ?: peers.artistGenre(track) else null
            var foundLanguage = if (missingLanguage) {
                detectLanguageFromText(cachedLyrics)
                    ?: detectLanguageFromScript("${track.title} ${track.album} ${track.artist}")
                    ?: peers.albumLanguage(track)
            } else null
            var foundArtworkKey = if (missingCover) peers.albumArtwork(track) else null

            val stillNeedsGenre = missingGenre && foundGenre == null
            val stillNeedsLanguage = missingLanguage && foundLanguage == null
            val stillNeedsCover = missingCover && foundArtworkKey == null

            if (track.source != TrackSource.DEMO && (stillNeedsGenre || stillNeedsLanguage || stillNeedsCover)) {
                val itunes = lookupItunes(track)
                if (stillNeedsGenre && itunes?.genre != null) foundGenre = itunes.genre
                if (stillNeedsCover && itunes?.artworkUrl != null) {
                    foundArtworkKey = downloadAndSaveArtwork(itunes.artworkUrl)
                }

                val needMbGenre = missingGenre && foundGenre == null
                val needMbLang = missingLanguage && foundLanguage == null
                val needMbCover = missingCover && foundArtworkKey == null
                if (needMbGenre || needMbLang || needMbCover) {
                    val mb = lookupMusicBrainz(track)
                    if (needMbGenre && mb?.genre != null) foundGenre = mb.genre
                    if (needMbLang && mb?.language != null) foundLanguage = mb.language
                    val releaseMbid = mb?.releaseMbid
                    if (needMbCover && !releaseMbid.isNullOrBlank()) {
                        foundArtworkKey = downloadAndSaveArtwork(
                            "https://coverartarchive.org/release/$releaseMbid/front-500"
                        )
                    }
                }
            }

            // On-device fallbacks when online lookup didn't supply a match
            if (missingGenre && foundGenre == null) {
                foundGenre = genreInferenceEngine.inferGenre(track, catalog)?.genre
            }
            if (missingLanguage && foundLanguage == null) {
                val effectiveGenreNow = foundGenre ?: track.effectiveGenre
                foundLanguage = inferLanguageFromGenre(effectiveGenreNow)
                    ?: detectLanguageFromText(track.title, strictShortText = true)
                    ?: peers.artistLanguage(track)
            }

            if (foundGenre != null || foundLanguage != null || foundArtworkKey != null) {
                trackDao.applyEnrichedMetadata(
                    trackId = track.id,
                    autoGenre = foundGenre,
                    language = foundLanguage,
                    artworkKey = foundArtworkKey
                )
            }

            TrackEnrichmentResult(
                genre = foundGenre,
                language = foundLanguage,
                artworkKey = foundArtworkKey
            )
        }

    suspend fun enrichMissingTracks(allTracks: List<Track>): String = withContext(Dispatchers.IO) {
        runMutex.withLock {
            val candidates = allTracks.filter { track ->
                track.source != TrackSource.DEMO && (
                    !Track.isValidGenreTag(track.effectiveGenre) ||
                        !Track.isValidGenreTag(track.effectiveLanguage) ||
                        track.artworkKey.isNullOrBlank()
                    )
            }
            if (candidates.isEmpty()) {
                val msg = "All songs already have genre, language, and cover art."
                _progress.value = MetadataEnrichmentProgress(isRunning = false, lastSummary = msg)
                return@withLock msg
            }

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

            // Live peer & album caches so fetching cover/genre/language for track 1 of an album
            // immediately enriches sibling tracks without redundant network calls.
            val peers = PeerMetadataIndex(allTracks)
            val albumArtworkCache = HashMap<String, String>()
            val albumItunesCache = HashMap<String, OnlineMetadataMatch?>()
            val albumMbCache = HashMap<String, OnlineMetadataMatch?>()
            var lastItunesCallMs = 0L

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

                    val missingGenre = !Track.isValidGenreTag(track.effectiveGenre)
                    val missingLanguage = !Track.isValidGenreTag(track.effectiveLanguage)
                    val missingCover = track.artworkKey.isNullOrBlank()

                    val hasRealAlbum = track.album.isNotBlank() &&
                        !track.album.equals("Unknown Album", ignoreCase = true)
                    val albumKey = track.albumKey

                    val cachedLyrics = if (missingLanguage) loadCachedLyricsText(track) else null
                    var foundGenre = if (missingGenre) peers.albumGenre(track) ?: peers.artistGenre(track) else null
                    var foundLanguage = if (missingLanguage) {
                        detectLanguageFromText(cachedLyrics)
                            ?: detectLanguageFromScript("${track.title} ${track.album} ${track.artist}")
                            ?: peers.albumLanguage(track)
                    } else null
                    var foundArtworkKey = if (missingCover) {
                        albumArtworkCache[albumKey] ?: peers.albumArtwork(track)
                    } else null

                    val needOnlineGenre = missingGenre && foundGenre == null
                    val needOnlineLang = missingLanguage && foundLanguage == null
                    val needOnlineCover = missingCover && foundArtworkKey == null

                    if (needOnlineGenre || needOnlineLang || needOnlineCover) {
                        // 1. iTunes Search API (gives genre + hi-res cover art in a single request)
                        if (needOnlineGenre || needOnlineCover) {
                            val cachedItunes = if (hasRealAlbum) albumItunesCache[albumKey] else null
                            val canReuseCachedItunes = cachedItunes != null &&
                                (!needOnlineGenre || cachedItunes.genre != null) &&
                                (!needOnlineCover || cachedItunes.artworkUrl != null)
                            val itunes = if (canReuseCachedItunes) {
                                cachedItunes
                            } else {
                                val elapsed = System.currentTimeMillis() - lastItunesCallMs
                                if (lastItunesCallMs > 0L && elapsed < ITUNES_MIN_INTERVAL_MS) {
                                    delay(ITUNES_MIN_INTERVAL_MS - elapsed)
                                }
                                lastItunesCallMs = System.currentTimeMillis()
                                lookupItunes(track).also { match ->
                                    if (hasRealAlbum && match != null) albumItunesCache[albumKey] = match
                                }
                            }
                            if (needOnlineGenre && itunes?.genre != null) {
                                foundGenre = itunes.genre
                            }
                            if (needOnlineCover && itunes?.artworkUrl != null) {
                                foundArtworkKey = downloadAndSaveArtwork(itunes.artworkUrl)
                            }
                        }

                        // 2. MusicBrainz + Cover Art Archive (fallback for genre, language, and cover art)
                        val stillNeedGenre = missingGenre && foundGenre == null
                        val stillNeedLang = missingLanguage && foundLanguage == null
                        val stillNeedCover = missingCover && foundArtworkKey == null
                        if (stillNeedGenre || stillNeedLang || stillNeedCover) {
                            val cachedMb = if (hasRealAlbum) albumMbCache[albumKey] else null
                            val canReuseCachedMb = cachedMb != null &&
                                (!stillNeedGenre || cachedMb.genre != null) &&
                                (!stillNeedLang || cachedMb.language != null) &&
                                (!stillNeedCover || !cachedMb.releaseMbid.isNullOrBlank())
                            val mb = if (canReuseCachedMb) {
                                cachedMb
                            } else {
                                lookupMusicBrainz(track).also { match ->
                                    if (hasRealAlbum && match != null) albumMbCache[albumKey] = match
                                }
                            }
                            if (stillNeedGenre && mb?.genre != null) {
                                foundGenre = mb.genre
                            }
                            if (stillNeedLang && mb?.language != null) {
                                foundLanguage = mb.language
                            }
                            val releaseMbid = mb?.releaseMbid
                            if (stillNeedCover && !releaseMbid.isNullOrBlank()) {
                                foundArtworkKey = downloadAndSaveArtwork(
                                    "https://coverartarchive.org/release/$releaseMbid/front-500"
                                )
                            }
                        }
                    }

                    // 3. On-device fallbacks
                    if (missingGenre && foundGenre == null) {
                        foundGenre = genreInferenceEngine.inferGenre(track, allTracks)?.genre
                    }
                    if (missingLanguage && foundLanguage == null) {
                        val genreNow = foundGenre ?: track.effectiveGenre
                        foundLanguage = inferLanguageFromGenre(genreNow)
                            ?: detectLanguageFromText(track.title, strictShortText = true)
                            ?: peers.artistLanguage(track)
                    }

                    if (foundGenre != null || foundLanguage != null || foundArtworkKey != null) {
                        trackDao.applyEnrichedMetadata(
                            trackId = track.id,
                            autoGenre = foundGenre,
                            language = foundLanguage,
                            artworkKey = foundArtworkKey
                        )
                        tracksUpdated++
                        if (foundGenre != null) {
                            genresFilled++
                            peers.recordGenre(track, foundGenre)
                        }
                        if (foundLanguage != null) {
                            languagesFilled++
                            peers.recordLanguage(track, foundLanguage)
                        }
                        if (foundArtworkKey != null) {
                            coversFilled++
                            if (hasRealAlbum) albumArtworkCache[albumKey] = foundArtworkKey
                            peers.recordArtwork(track, foundArtworkKey)
                        }
                    }
                    processed++
                }

                val summary = if (tracksUpdated > 0) {
                    "Updated $tracksUpdated song(s): $genresFilled genre(s), $languagesFilled language(s), $coversFilled cover(s)."
                } else {
                    "Checked $processed song(s); no additional matches found."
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

    private suspend fun loadCachedLyricsText(track: Track): String? {
        val keys = listOfNotNull(
            track.songId?.takeIf { it.isNotBlank() },
            track.id
        ).distinct()
        for (k in keys) {
            val raw = metaDao.getCachedLyrics(k)?.rawContent
            if (!raw.isNullOrBlank()) {
                return stripLrcTimestamps(raw)
            }
        }
        return null
    }

    private suspend fun lookupItunes(track: Track): OnlineMetadataMatch? {
        if (track.title.isBlank() || track.artist.isBlank()) return null
        return try {
            currentCoroutineContext().ensureActive()
            val queryParts = buildString {
                append(track.ownerArtist.trim())
                append(' ')
                append(track.title.trim())
            }
            val term = URLEncoder.encode(queryParts, "UTF-8")
            val body = httpGetString("https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=5")
                ?: return null
            parseItunesMetadataJson(body, track.ownerArtist, track.title, track.album)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun lookupMusicBrainz(track: Track): OnlineMetadataMatch? {
        if (track.title.isBlank() || track.artist.isBlank()) return null
        return try {
            currentCoroutineContext().ensureActive()
            musicBrainzGate.withLock {
                val nowMs = System.nanoTime() / 1_000_000L
                if (lastMusicBrainzRequestMs != Long.MIN_VALUE) {
                    val waitMs = MUSICBRAINZ_MIN_INTERVAL_MS - (nowMs - lastMusicBrainzRequestMs)
                    if (waitMs > 0L) delay(waitMs)
                }
                lastMusicBrainzRequestMs = System.nanoTime() / 1_000_000L
            }
            val escapedTitle = GenreInferenceEngine.escapeLucene(track.title.trim())
            val escapedArtist = GenreInferenceEngine.escapeLucene(track.ownerArtist.trim())
            val q = URLEncoder.encode("recording:\"$escapedTitle\" AND artist:\"$escapedArtist\"", "UTF-8")
            val body = httpGetString("https://musicbrainz.org/ws/2/recording/?query=$q&fmt=json&limit=3")
                ?: return null
            parseMusicBrainzMetadataJson(body)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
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

    private class PeerMetadataIndex(catalog: List<Track>) {
        private val genreByAlbum = HashMap<String, String>()
        private val genreByArtist = HashMap<String, String>()
        private val langByAlbum = HashMap<String, String>()
        private val langByArtist = HashMap<String, String>()
        private val artByAlbum = HashMap<String, String>()

        init {
            for (t in catalog) {
                val hasAlbum = t.album.isNotBlank() && !t.album.equals("Unknown Album", ignoreCase = true)
                val artistKey = t.ownerArtist.trim().lowercase(Locale.US)
                if (Track.isValidGenreTag(t.effectiveGenre)) {
                    if (hasAlbum) genreByAlbum.putIfAbsent(t.albumKey, t.effectiveGenre)
                    if (artistKey.isNotEmpty()) genreByArtist.putIfAbsent(artistKey, t.effectiveGenre)
                }
                if (Track.isValidGenreTag(t.effectiveLanguage)) {
                    if (hasAlbum) langByAlbum.putIfAbsent(t.albumKey, t.effectiveLanguage)
                    if (artistKey.isNotEmpty()) langByArtist.putIfAbsent(artistKey, t.effectiveLanguage)
                }
                if (hasAlbum && !t.artworkKey.isNullOrBlank()) {
                    artByAlbum.putIfAbsent(t.albumKey, t.artworkKey)
                }
            }
        }

        fun albumGenre(t: Track): String? = genreByAlbum[t.albumKey]
        fun artistGenre(t: Track): String? = genreByArtist[t.ownerArtist.trim().lowercase(Locale.US)]
        fun albumLanguage(t: Track): String? = langByAlbum[t.albumKey]
        fun artistLanguage(t: Track): String? = langByArtist[t.ownerArtist.trim().lowercase(Locale.US)]
        fun albumArtwork(t: Track): String? = artByAlbum[t.albumKey]

        fun recordGenre(t: Track, genre: String) {
            if (t.album.isNotBlank() && !t.album.equals("Unknown Album", ignoreCase = true)) {
                genreByAlbum.putIfAbsent(t.albumKey, genre)
            }
            val artistKey = t.ownerArtist.trim().lowercase(Locale.US)
            if (artistKey.isNotEmpty()) genreByArtist.putIfAbsent(artistKey, genre)
        }

        fun recordLanguage(t: Track, language: String) {
            if (t.album.isNotBlank() && !t.album.equals("Unknown Album", ignoreCase = true)) {
                langByAlbum.putIfAbsent(t.albumKey, language)
            }
            val artistKey = t.ownerArtist.trim().lowercase(Locale.US)
            if (artistKey.isNotEmpty()) langByArtist.putIfAbsent(artistKey, language)
        }

        fun recordArtwork(t: Track, key: String) {
            if (t.album.isNotBlank() && !t.album.equals("Unknown Album", ignoreCase = true)) {
                artByAlbum.putIfAbsent(t.albumKey, key)
            }
        }
    }

    companion object {
        private const val ITUNES_MIN_INTERVAL_MS = 160L
        private const val MUSICBRAINZ_MIN_INTERVAL_MS = 1_100L
        private const val MAX_JSON_BYTES = 2 * 1024 * 1024
        private const val MAX_ARTWORK_BYTES = 5 * 1024 * 1024

        private val LRC_TAG_REGEX = Regex("""\[[^\]]*\]|<[^>]*>""")
        private val WORD_REGEX = Regex("""[\p{L}']+""")

        private val ISO_639_TO_LANGUAGE = mapOf(
            "eng" to "English", "en" to "English",
            "spa" to "Spanish", "es" to "Spanish",
            "jpn" to "Japanese", "ja" to "Japanese",
            "kor" to "Korean", "ko" to "Korean",
            "fra" to "French", "fre" to "French", "fr" to "French",
            "por" to "Portuguese", "pt" to "Portuguese",
            "deu" to "German", "ger" to "German", "de" to "German",
            "ita" to "Italian", "it" to "Italian",
            "zho" to "Chinese", "chi" to "Chinese", "cmn" to "Chinese", "yue" to "Chinese", "zh" to "Chinese",
            "rus" to "Russian", "ru" to "Russian",
            "ara" to "Arabic", "ar" to "Arabic",
            "hin" to "Hindi", "hi" to "Hindi",
            "tha" to "Thai", "th" to "Thai",
            "nld" to "Dutch", "dut" to "Dutch", "nl" to "Dutch",
            "swe" to "Swedish", "sv" to "Swedish",
            "pol" to "Polish", "pl" to "Polish",
            "tur" to "Turkish", "tr" to "Turkish",
            "vie" to "Vietnamese", "vi" to "Vietnamese",
            "ind" to "Indonesian", "id" to "Indonesian",
            "tgl" to "Tagalog", "fil" to "Tagalog",
            "ell" to "Greek", "gre" to "Greek", "el" to "Greek",
            "heb" to "Hebrew", "he" to "Hebrew",
            "zxx" to "Instrumental"
        )

        private val STOPWORDS: Map<String, Set<String>> = mapOf(
            "English" to setOf(
                "the", "you", "and", "that", "with", "your", "this", "from", "have", "just",
                "know", "like", "what", "when", "love", "don't", "i'm", "can't", "we're",
                "never", "heart", "night", "been", "they", "there", "where", "would", "could"
            ),
            "Spanish" to setOf(
                "que", "los", "las", "una", "por", "con", "para", "pero", "como", "todo",
                "esta", "estoy", "quiero", "tengo", "amor", "vida", "noche", "siempre",
                "cuando", "corazón", "sin", "más", "también", "eres", "contigo", "nada"
            ),
            "Portuguese" to setOf(
                "você", "não", "com", "uma", "para", "por", "mais", "como", "tudo", "meu",
                "minha", "quando", "sempre", "coração", "saudade", "estou", "então", "também",
                "agora", "quero", "nosso", "nossa", "onde", "assim"
            ),
            "French" to setOf(
                "les", "des", "une", "dans", "pour", "avec", "pas", "plus", "tout", "mais",
                "suis", "sont", "c'est", "moi", "toi", "nous", "vous", "toujours", "jamais",
                "cœur", "coeur", "nuit", "amour", "rien", "encore", "sans"
            ),
            "Italian" to setOf(
                "che", "non", "per", "una", "con", "sono", "come", "tutto", "sempre", "quando",
                "amore", "cuore", "notte", "vita", "ancora", "senza", "perché", "questo",
                "quella", "della", "siamo", "voglio"
            ),
            "German" to setOf(
                "und", "ich", "nicht", "die", "der", "das", "ein", "eine", "mit", "für",
                "auf", "ist", "sind", "aber", "wenn", "noch", "mein", "dein", "dich", "mich",
                "herz", "nacht", "liebe", "wir", "hier", "jetzt"
            )
        )

        private fun JSONObject.optCleanString(key: String): String =
            if (has(key) && !isNull(key)) optString(key, "").trim().takeIf { !it.equals("null", ignoreCase = true) }.orEmpty() else ""

        internal fun stripLrcTimestamps(raw: String): String =
            raw.replace(LRC_TAG_REGEX, " ")

        internal fun parseItunesMetadataJson(
            rawJson: String,
            targetArtist: String,
            targetTitle: String,
            targetAlbum: String = ""
        ): OnlineMetadataMatch? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val results = root.optJSONArray("results") ?: return null
            val normArtist = targetArtist.trim().lowercase(Locale.US)
            val normTitle = targetTitle.trim().lowercase(Locale.US)
            val normAlbum = targetAlbum.trim().lowercase(Locale.US)

            var bestScore = 0
            var bestGenre: String? = null
            var bestArtwork: String? = null

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val itemArtist = item.optCleanString("artistName").lowercase(Locale.US)
                val itemTitle = item.optCleanString("trackName").lowercase(Locale.US)
                val itemAlbum = item.optCleanString("collectionName").lowercase(Locale.US)
                var score = 0
                var artistMatched = false
                if (normArtist.isNotEmpty() && itemArtist.isNotEmpty() &&
                    (itemArtist.contains(normArtist) || normArtist.contains(itemArtist))
                ) {
                    score += 2
                    artistMatched = true
                }
                if (normTitle.isNotEmpty() && itemTitle.isNotEmpty() &&
                    (itemTitle.contains(normTitle) || normTitle.contains(itemTitle))
                ) {
                    score += 2
                }
                if (normAlbum.isNotEmpty() && normAlbum != "unknown album" && itemAlbum.isNotEmpty() &&
                    (itemAlbum.contains(normAlbum) || normAlbum.contains(itemAlbum))
                ) {
                    score += 1
                }
                if (score < 2) continue

                val genre = item.optCleanString("primaryGenreName").takeIf { Track.isValidGenreTag(it) }
                val artSmall = item.optCleanString("artworkUrl100")
                // Require artist + (title or album) match (score >= 3) before adopting cover art so
                // weak artist-only or title-only hits never attach the wrong album cover.
                val artHiRes = if (artistMatched && score >= 3 && artSmall.isNotEmpty()) {
                    artSmall.replace("100x100bb", "600x600bb")
                } else null
                if (genre == null && artHiRes == null) continue

                if (score > bestScore) {
                    bestScore = score
                    bestGenre = genre
                    bestArtwork = artHiRes
                }
            }
            if (bestScore < 2 || (bestGenre == null && bestArtwork == null)) return null
            return OnlineMetadataMatch(genre = bestGenre, artworkUrl = bestArtwork)
        }

        internal fun parseMusicBrainzMetadataJson(rawJson: String): OnlineMetadataMatch? {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
            val genre = GenreInferenceEngine.parseMusicBrainzGenreJson(rawJson)?.genre
            val recordings = root.optJSONArray("recordings") ?: return genre?.let { OnlineMetadataMatch(genre = it) }

            var language: String? = null
            var releaseMbid: String? = null

            for (i in 0 until recordings.length()) {
                val rec = recordings.optJSONObject(i) ?: continue
                if (rec.has("score") && !rec.isNull("score") && rec.optInt("score", 100) < 65) continue
                val releases = rec.optJSONArray("releases") ?: continue
                for (r in 0 until releases.length()) {
                    val rel = releases.optJSONObject(r) ?: continue
                    if (releaseMbid == null) {
                        val id = rel.optCleanString("id")
                        if (id.length == 36) releaseMbid = id
                    }
                    if (language == null) {
                        val textRep = rel.optJSONObject("text-representation")
                        val code = textRep?.optCleanString("language")?.lowercase(Locale.US)
                        if (!code.isNullOrBlank()) {
                            language = ISO_639_TO_LANGUAGE[code]
                        }
                    }
                }
            }
            if (genre == null && language == null && releaseMbid == null) return null
            return OnlineMetadataMatch(genre = genre, language = language, releaseMbid = releaseMbid)
        }

        internal fun detectLanguageFromScript(text: String?): String? {
            if (text.isNullOrBlank()) return null
            var kana = 0
            var hangul = 0
            var cjk = 0
            var cyrillic = 0
            var arabic = 0
            var devanagari = 0
            var thai = 0
            var greek = 0
            var hebrew = 0
            for (ch in text) {
                when (ch) {
                    in '\u3040'..'\u30FF' -> kana++
                    in '\uAC00'..'\uD7AF' -> hangul++
                    in '\u4E00'..'\u9FFF' -> cjk++
                    in '\u0400'..'\u04FF' -> cyrillic++
                    in '\u0600'..'\u06FF' -> arabic++
                    in '\u0900'..'\u097F' -> devanagari++
                    in '\u0E00'..'\u0E7F' -> thai++
                    in '\u0370'..'\u03FF' -> greek++
                    in '\u0590'..'\u05FF' -> hebrew++
                }
            }
            return when {
                kana >= 2 -> "Japanese"
                hangul >= 2 -> "Korean"
                cjk >= 2 -> "Chinese"
                cyrillic >= 3 -> "Russian"
                arabic >= 3 -> "Arabic"
                devanagari >= 3 -> "Hindi"
                thai >= 3 -> "Thai"
                greek >= 3 -> "Greek"
                hebrew >= 3 -> "Hebrew"
                else -> null
            }
        }

        internal fun detectLanguageFromText(text: String?, strictShortText: Boolean = false): String? {
            if (text.isNullOrBlank()) return null
            detectLanguageFromScript(text)?.let { return it }

            val words = WORD_REGEX.findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
            val minWords = if (strictShortText) 3 else 6
            if (words.size < minWords) return null

            val scores = HashMap<String, Int>()
            for ((lang, set) in STOPWORDS) {
                var hits = 0
                for (w in words) {
                    if (w in set) hits++
                }
                if (hits > 0) scores[lang] = hits
            }
            // Unique diacritic tie-breakers
            if (text.any { it in "ñ¿¡" }) scores["Spanish"] = (scores["Spanish"] ?: 0) + 2
            if (text.any { it in "ãõ" }) scores["Portuguese"] = (scores["Portuguese"] ?: 0) + 2
            if (text.any { it in "ßäöü" }) scores["German"] = (scores["German"] ?: 0) + 2
            if (text.any { it in "œ" }) scores["French"] = (scores["French"] ?: 0) + 2

            val sorted = scores.entries.sortedByDescending { it.value }
            val top = sorted.firstOrNull() ?: return null
            val runnerUp = sorted.getOrNull(1)?.value ?: 0
            val minHits = if (strictShortText) 2 else 3
            if (top.value < minHits || top.value <= runnerUp) return null
            return top.key
        }

        internal fun inferLanguageFromGenre(genre: String?): String? {
            val g = genre?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() } ?: return null
            return when {
                "k-pop" in g || "kpop" in g || "korean" in g -> "Korean"
                "j-pop" in g || "jpop" in g || "j-rock" in g || "anime" in g || "enka" in g || "japanese" in g -> "Japanese"
                "c-pop" in g || "mandopop" in g || "cantopop" in g || "chinese" in g -> "Chinese"
                "latin" in g || "reggaeton" in g || "bachata" in g || "salsa" in g || "regional mexican" in g || "español" in g || "spanish" in g -> "Spanish"
                "bossa" in g || "mpb" in g || "sertanejo" in g || "brazilian" in g || "portuguese" in g -> "Portuguese"
                "french" in g || "chanson" in g -> "French"
                "bollywood" in g || "hindi" in g -> "Hindi"
                "italian" in g -> "Italian"
                "german" in g -> "German"
                else -> null
            }
        }
    }
}
