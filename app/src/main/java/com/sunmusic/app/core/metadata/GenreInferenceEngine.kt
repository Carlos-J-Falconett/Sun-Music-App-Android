package com.sunmusic.app.core.metadata

import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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

data class GenreSuggestionResult(
    val genre: String,
    val confidence: Float,
    val source: String
)

/**
 * Non-destructive genre inference engine combining:
 * 1. On-device album & artist peer heuristics
 * 2. Curated word-boundary keyword heuristics
 * 3. Online keyless metadata providers (iTunes Search API -> MusicBrainz fallback)
 *
 * Never overwrites original file tags; writes suggestions to dedicated Room columns for user review.
 */
class GenreInferenceEngine(
    private val trackDao: TrackDao
) {
    private val scanMutex = Mutex()
    private val musicBrainzGate = Mutex()
    private var lastMusicBrainzRequestMs = Long.MIN_VALUE

    suspend fun scanMissingGenres(allTracks: List<Track>, allowOnlineLookup: Boolean = true): Int =
        withContext(Dispatchers.IO) {
            scanMutex.withLock {
                val now = System.currentTimeMillis()
                val candidates = allTracks.filter { track ->
                    val lookupKey = lookupKeyFor(track)
                    val recentlyLookedUp = track.genreLookupKey == lookupKey &&
                        track.genreLookupAt != null &&
                        (now - track.genreLookupAt) < RECENT_LOOKUP_TTL_MS

                    track.genreOverride.isNullOrBlank() &&
                        !Track.isValidGenreTag(track.genre) &&
                        track.autoGenre.isNullOrBlank() &&
                        track.suggestedGenre.isNullOrBlank() &&
                        track.genreSuggestionSource != "dismissed" &&
                        !recentlyLookedUp
                }

                var suggested = 0
                var onlineLookupsUsed = 0
                // Built once per scan: per-candidate scans of the whole catalog were O(n²) on large libraries
                val peers = PeerGenreIndex(allTracks)

                for (track in candidates) {
                    currentCoroutineContext().ensureActive()
                    val lookupKey = lookupKeyFor(track)
                    // 1. High-confidence peer heuristics first (same album/artist already tagged)
                    var suggestion = inferPeerGenre(track, peers)
                    var attemptedOnline = false

                    // 2. Online iTunes / MusicBrainz lookup BEFORE keyword fallback so real songs like
                    // "Purple Rain" or "Undertow" aren't misclassified by local keyword rules.
                    if (suggestion == null && allowOnlineLookup && track.source != TrackSource.DEMO && onlineLookupsUsed < MAX_ONLINE_LOOKUPS_PER_SCAN) {
                        attemptedOnline = true
                        suggestion = lookupOnlineGenre(track)
                        onlineLookupsUsed++
                        if (onlineLookupsUsed < MAX_ONLINE_LOOKUPS_PER_SCAN) delay(250L)
                    }

                    // 3. Keyword fallback ONLY for built-in demo tracks (never misclassify real library tracks)
                    if (suggestion == null && track.source == TrackSource.DEMO) {
                        suggestion = inferKeywordGenre(track)
                    }

                    if (suggestion != null) {
                        trackDao.saveGenreSuggestion(
                            trackId = track.id,
                            suggestedGenre = suggestion.genre,
                            confidence = suggestion.confidence,
                            source = suggestion.source,
                            lookupKey = lookupKey,
                            lookupAt = now
                        )
                        suggested++
                    } else if (attemptedOnline) {
                        // Persist lookupKey & timestamp on misses too so unmatched tracks aren't re-queried repeatedly
                        trackDao.saveGenreSuggestion(
                            trackId = track.id,
                            suggestedGenre = null,
                            confidence = null,
                            source = null,
                            lookupKey = lookupKey,
                            lookupAt = now
                        )
                    }
                }
                suggested
            }
        }

    fun inferGenre(track: Track, catalog: List<Track>): GenreSuggestionResult? =
        inferGenre(track, PeerGenreIndex(catalog))

    private fun inferGenre(track: Track, peers: PeerGenreIndex): GenreSuggestionResult? =
        inferPeerGenre(track, peers) ?: if (track.source == TrackSource.DEMO) inferKeywordGenre(track) else null

    private fun inferPeerGenre(track: Track, peers: PeerGenreIndex): GenreSuggestionResult? {
        // 1. Check sibling tracks on the same album or artist that already have a valid genre
        peers.albumGenre(track)?.let { genre ->
            return GenreSuggestionResult(
                genre = genre,
                confidence = 0.94f,
                source = "Album Peer Heuristic"
            )
        }

        peers.artistGenre(track)?.let { genre ->
            return GenreSuggestionResult(
                genre = genre,
                confidence = 0.88f,
                source = "Artist Peer Heuristic"
            )
        }
        return null
    }

    private fun inferKeywordGenre(track: Track): GenreSuggestionResult? {
        // 2. Word-boundary keyword heuristic fallback (prevents false matches like "Vampire"->"amp" or "Train"->"rain")
        val haystack = "${track.title} ${track.artist} ${track.album}"
        for ((pattern, result) in KEYWORD_RULES) {
            if (pattern.containsMatchIn(haystack)) {
                return GenreSuggestionResult(
                    genre = result.first,
                    confidence = result.second,
                    source = "On-Device Heuristic"
                )
            }
        }

        return null
    }

    /**
     * Queries public keyless iTunes Search API first, falling back to MusicBrainz recording tags.
     * Gracefully returns null when offline or unmatched.
     */
    suspend fun lookupOnlineGenre(track: Track): GenreSuggestionResult? = withContext(Dispatchers.IO) {
        if (track.title.isBlank() || track.artist.isBlank()) return@withContext null

        // 1. iTunes Search API
        val itunesResult = try {
            currentCoroutineContext().ensureActive()
            val cleanArtist = MetadataTextAnalyzer.cleanArtistForSearch(track.ownerArtist)
            val cleanTitle = MetadataTextAnalyzer.cleanTitleForSearch(track.title)
            val term = URLEncoder.encode("$cleanArtist $cleanTitle", "UTF-8")
            val body = httpGetString("https://itunes.apple.com/search?term=$term&media=music&entity=song&limit=5")
            if (!body.isNullOrBlank()) {
                parseItunesGenreJson(body, cleanArtist, cleanTitle)
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
        if (itunesResult != null) return@withContext itunesResult

        // 2. MusicBrainz Recording Search API (allows at most 1 request/second per client)
        try {
            currentCoroutineContext().ensureActive()
            musicBrainzGate.withLock {
                val nowMs = System.nanoTime() / 1_000_000L
                if (lastMusicBrainzRequestMs != Long.MIN_VALUE) {
                    val elapsedMs = nowMs - lastMusicBrainzRequestMs
                    val waitMs = MUSICBRAINZ_MIN_INTERVAL_MS - elapsedMs
                    if (waitMs > 0L) delay(waitMs)
                }
                lastMusicBrainzRequestMs = System.nanoTime() / 1_000_000L
            }
            val escapedTitle = escapeLucene(MetadataTextAnalyzer.cleanTitleForSearch(track.title))
            val escapedArtist = escapeLucene(MetadataTextAnalyzer.cleanArtistForSearch(track.ownerArtist))
            val q = URLEncoder.encode("recording:\"$escapedTitle\" AND artist:\"$escapedArtist\"", "UTF-8")
            val body = httpGetString("https://musicbrainz.org/ws/2/recording/?query=$q&fmt=json&limit=3")
            if (!body.isNullOrBlank()) {
                parseMusicBrainzGenreJson(body)
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private fun lookupKeyFor(track: Track): String =
        "${track.artist.trim().lowercase(Locale.US)}::${track.album.trim().lowercase(Locale.US)}::${track.title.trim().lowercase(Locale.US)}"

    /**
     * First track (in catalog order) with a valid genre per album and per owner artist, keeping a
     * runner-up so a track never counts as its own peer.
     */
    private class PeerGenreIndex(catalog: List<Track>) {
        private val byAlbum = HashMap<String, MutableList<Track>>()
        private val byArtist = HashMap<String, MutableList<Track>>()

        init {
            for (t in catalog) {
                if (!Track.isValidGenreTag(t.effectiveGenre)) continue
                byAlbum.getOrPut(t.albumKey) { ArrayList(2) }.let { if (it.size < 2) it.add(t) }
                val artistKey = t.ownerArtist.trim().lowercase(Locale.US)
                if (artistKey.isNotEmpty()) {
                    byArtist.getOrPut(artistKey) { ArrayList(2) }.let { if (it.size < 2) it.add(t) }
                }
            }
        }

        fun albumGenre(track: Track): String? =
            byAlbum[track.albumKey]?.firstOrNull { it.id != track.id }?.effectiveGenre

        fun artistGenre(track: Track): String? {
            val artistKey = track.ownerArtist.trim().lowercase(Locale.US)
            if (artistKey.isEmpty()) return null
            return byArtist[artistKey]?.firstOrNull { it.id != track.id }?.effectiveGenre
        }
    }

    private suspend fun httpGetString(urlStr: String): String? {
        currentCoroutineContext().ensureActive()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 6_000
            setRequestProperty("User-Agent", "SunMusicApp/0.1.0 (https://sunmusic.app)")
            setRequestProperty("Accept", "application/json")
        }
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { conn.disconnect() }
            }
        }
        return try {
            currentCoroutineContext().ensureActive()
            if (conn.responseCode !in 200..299) {
                null
            } else {
                BufferedInputStream(conn.inputStream).use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_HTTP_BYTES) return null
                        out.write(buf, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    suspend fun approveSuggestion(trackId: String, genre: String) {
        trackDao.approveGenreSuggestion(trackId, genre.trim())
    }

    suspend fun rejectSuggestion(trackId: String) {
        trackDao.dismissGenreSuggestion(trackId)
    }

    companion object {
        private const val MUSICBRAINZ_MIN_INTERVAL_MS = 1_100L
        private const val MAX_HTTP_BYTES = 2 * 1024 * 1024 // 2 MB cap
        private const val MAX_ONLINE_LOOKUPS_PER_SCAN = 25
        private const val RECENT_LOOKUP_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days

        private val LUCENE_SPECIAL_CHARS = setOf(
            '\\', '"', '+', '-', '!', '(', ')', '{', '}', '[', ']', '^', '~', '*', '?', ':', '/'
        )

        private val NON_GENRE_TAGS = setOf(
            "seen live", "favorite", "favorites", "favourite", "favourites",
            "usa", "uk", "american", "british", "english",
            "male vocalists", "female vocalists", "spotify", "albums i own",
            "love", "awesome", "beautiful", "my favorite"
        )

        private val KEYWORD_RULES: List<Pair<Regex, Pair<String, Float>>> = listOf(
            compileKeywordRegex("shinjuku", "rain", "neon", "platform", "drift", "static") to ("Ambient" to 0.84f),
            compileKeywordRegex("calor", "brisa", "noche", "verano", "luz", "santos") to ("Latin Indie" to 0.88f),
            compileKeywordRegex("bass", "subsurface", "synth", "satellite", "undertow", "corridor") to ("Electronic" to 0.86f),
            compileKeywordRegex("tide", "harbor", "cedar", "pine", "lantern", "ridge") to ("Folk" to 0.82f),
            compileKeywordRegex("prism", "spectrum", "velvet", "retro") to ("Synthwave" to 0.80f),
            compileKeywordRegex("iron", "pulse", "amp", "echo", "mice") to ("Rock" to 0.79f),
            compileKeywordRegex("piano", "sonata", "nocturne", "symphony") to ("Classical" to 0.85f),
            compileKeywordRegex("jazz", "quartet", "blue note", "swing") to ("Jazz" to 0.85f)
        )

        private fun compileKeywordRegex(vararg keywords: String): Regex {
            val joined = keywords.joinToString("|") { Regex.escape(it) }
            return Regex("""\b(?:$joined)\b""", RegexOption.IGNORE_CASE)
        }

        private fun JSONObject.optCleanString(key: String): String =
            if (has(key) && !isNull(key)) optString(key, "").trim() else ""

        internal fun escapeLucene(raw: String): String {
            val sb = StringBuilder(raw.length + 8)
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if ((c == '&' && i + 1 < raw.length && raw[i + 1] == '&') ||
                    (c == '|' && i + 1 < raw.length && raw[i + 1] == '|')
                ) {
                    sb.append('\\').append(c).append(c)
                    i += 2
                    continue
                }
                if (c in LUCENE_SPECIAL_CHARS) {
                    sb.append('\\')
                }
                sb.append(c)
                i++
            }
            return sb.toString()
        }

        fun parseItunesGenreJson(rawJson: String, targetArtist: String, targetTitle: String): GenreSuggestionResult? {
            val match = MetadataEnrichmentEngine.parseItunesMetadataJson(rawJson, targetArtist, targetTitle) ?: return null
            val matched = match.genre ?: return null
            return GenreSuggestionResult(genre = matched, confidence = 0.88f, source = "iTunes Search")
        }

        fun parseMusicBrainzGenreJson(rawJson: String): GenreSuggestionResult? {
            val match = MetadataEnrichmentEngine.parseMusicBrainzMetadataJson(rawJson) ?: return null
            val matched = match.genre ?: return null
            return GenreSuggestionResult(genre = matched, confidence = 0.82f, source = "MusicBrainz")
        }
    }
}
