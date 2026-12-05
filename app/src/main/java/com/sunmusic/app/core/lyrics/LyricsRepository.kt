package com.sunmusic.app.core.lyrics

import android.content.Context
import androidx.core.net.toUri
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.LyricsCacheEntity
import com.sunmusic.app.core.model.LyricLine
import com.sunmusic.app.core.model.LyricWord
import com.sunmusic.app.core.model.LyricsDocument
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.sync.MediaServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ParsedLyrics(
    val timing: String, // "word", "line", or "plain"
    val confidence: Float?,
    val lines: List<LyricLine>
) {
    val isSynchronized: Boolean get() = timing == "word" || timing == "line"
}

/**
 * Enhanced LRC parser supporting both `[timing:word]` (with `<mm:ss.xx>` word-start and explicit
 * word-end timestamps, A2 leading-word lines, backing vocals in parentheses, and instrumental `♪` breaks)
 * and `[timing:line]` / plain text fallbacks (ANDROID_LYRICS_GUIDE.md §3–§5).
 */
object EnhancedLrcParser {
    private val headerRegex = Regex("""^\[([a-zA-Z]+):(.*)]$""")
    private val lineTimestampPrefixRegex = Regex("""^\s*\[(\d{1,4}):(\d{2})(?:[.:](\d+))?]""")
    private val wordTagRegex = Regex("""<(\d{1,4}):(\d{2})(?:[.:](\d+))?>""")
    private val multiSpaceRegex = Regex(""" {2,}""")

    private val KNOWN_HEADER_KEYS = setOf(
        "ti", "ar", "al", "au", "lr", "length", "by", "offset",
        "re", "tool", "ve", "timing", "confidence", "id", "la", "language", "source", "sync"
    )

    private fun toMs(min: String, sec: String, frac: String?): Long {
        val m = min.toLongOrNull() ?: 0L
        val s = sec.toLongOrNull() ?: 0L
        val f = frac.orEmpty()
        val ms = when (f.length) {
            0 -> 0L
            1 -> (f.toLongOrNull() ?: 0L) * 100L
            2 -> (f.toLongOrNull() ?: 0L) * 10L
            else -> f.take(3).toLongOrNull() ?: 0L
        }
        return (m * 60L + s) * 1000L + ms
    }

    fun parse(raw: String): ParsedLyrics {
        var confidence: Float? = null
        var offsetMs = 0L
        val rawTimedLines = mutableListOf<Pair<Long, String>>()
        val plainLines = mutableListOf<String>()

        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            // Support multi-timestamp lines such as [00:12.00][01:05.50]Chorus
            val timestamps = mutableListOf<Long>()
            var cursor = 0
            while (cursor < trimmed.length) {
                val match = lineTimestampPrefixRegex.find(trimmed.substring(cursor)) ?: break
                if (match.range.first != 0) break
                timestamps += toMs(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                cursor += match.range.last + 1
            }
            if (timestamps.isNotEmpty()) {
                val body = trimmed.substring(cursor).trim()
                for (ts in timestamps) {
                    rawTimedLines += ts to body
                }
                continue
            }

            val headerMatch = headerRegex.matchEntire(trimmed)
            if (headerMatch != null) {
                val key = headerMatch.groupValues[1].lowercase(Locale.US)
                if (key in KNOWN_HEADER_KEYS) {
                    val value = headerMatch.groupValues[2].trim()
                    when (key) {
                        "confidence" -> confidence = value.toFloatOrNull()
                        "offset" -> value.removePrefix("+").toLongOrNull()?.let { offsetMs = it }
                    }
                    continue
                }
            }

            // Preserve non-header bracketed lines (e.g. "[Verse 1]") as plain lyrics
            plainLines += trimmed
        }

        if (rawTimedLines.isEmpty()) {
            return ParsedLyrics(
                timing = "plain",
                confidence = null,
                lines = plainLines.map { LyricLine(startMs = -1L, endMs = -1L, text = it) }
            )
        }

        // Per LRC specification: positive [offset:+ms] shifts lyrics earlier (subtracts from timestamps), clamped >= 0
        fun applyOffset(ms: Long): Long = (ms - offsetMs).coerceAtLeast(0L)

        val sortedRaw = rawTimedLines
            .map { (rawStart, body) -> applyOffset(rawStart) to body }
            .sortedBy { it.first }

        // Precompute next strictly greater line start in O(n) so duplicate timestamps get a non-zero span
        val nextGreaterStart = LongArray(sortedRaw.size)
        var runningNext = -1L
        for (i in sortedRaw.lastIndex downTo 0) {
            val cur = sortedRaw[i].first
            if (i < sortedRaw.lastIndex && sortedRaw[i + 1].first > cur) {
                runningNext = sortedRaw[i + 1].first
            }
            nextGreaterStart[i] = if (runningNext > cur) runningNext else (cur + 5_000L)
        }

        val parsedLines = sortedRaw.mapIndexed { idx, (lineStartMs, body) ->
            val nextLineStartMs = nextGreaterStart[idx]

            if (body == "♪" || body.isEmpty()) {
                return@mapIndexed LyricLine(
                    startMs = lineStartMs,
                    endMs = nextLineStartMs,
                    text = "♪",
                    words = emptyList(),
                    isInstrumental = true
                )
            }

            val tags = wordTagRegex.findAll(body).toList()
            if (tags.isEmpty()) {
                return@mapIndexed LyricLine(
                    startMs = lineStartMs,
                    endMs = nextLineStartMs,
                    text = body,
                    words = emptyList()
                )
            }

            val words = mutableListOf<LyricWord>()
            var inParens = false

            fun appendWord(wordText: String, startMs: Long, endMs: Long) {
                val startsParen = wordText.startsWith("(")
                val endsParen = wordText.trimEnd(',', '.', '!', '?', ';', ':').endsWith(")")
                val backing = inParens || startsParen
                if (startsParen && !endsParen) inParens = true
                if (endsParen) inParens = false

                words += LyricWord(
                    text = wordText,
                    startMs = startMs,
                    endMs = maxOf(startMs, endMs),
                    isBackingVocal = backing
                )
            }

            // Preserve leading text before the first <...> tag on A2 ELRC lines
            // e.g. [00:12.00]Sunlight <00:12.40>across -> "Sunlight" from lineStartMs to 12_400L
            val firstTag = tags.first()
            if (firstTag.range.first > 0) {
                val leadingText = body.substring(0, firstTag.range.first).trim()
                if (leadingText.isNotEmpty()) {
                    val firstTagMs = applyOffset(
                        toMs(firstTag.groupValues[1], firstTag.groupValues[2], firstTag.groupValues[3])
                    )
                    appendWord(leadingText, lineStartMs, firstTagMs)
                }
            }

            for (i in tags.indices) {
                val tag = tags[i]
                val tagMs = applyOffset(toMs(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3]))
                val textStart = tag.range.last + 1
                val textEnd = tags.getOrNull(i + 1)?.range?.first ?: body.length
                val slice = body.substring(textStart, textEnd)
                val wordText = slice.trim()

                if (wordText.isEmpty()) {
                    if (words.isNotEmpty()) {
                        val prev = words.removeAt(words.lastIndex)
                        words += prev.copy(endMs = maxOf(prev.startMs, tagMs))
                    }
                    continue
                }

                val nextTag = tags.getOrNull(i + 1)
                val tentativeEndMs = if (nextTag != null) {
                    applyOffset(toMs(nextTag.groupValues[1], nextTag.groupValues[2], nextTag.groupValues[3]))
                } else {
                    nextLineStartMs
                }

                appendWord(wordText, tagMs, tentativeEndMs)
            }

            // Preserve original spacing between <...> tags so syllable/CJK ELRC has no spurious spaces
            val plainText = body.replace(wordTagRegex, "").trim().replace(multiSpaceRegex, " ")
            if (words.isEmpty() && (plainText.isEmpty() || plainText == "♪")) {
                return@mapIndexed LyricLine(
                    startMs = lineStartMs,
                    endMs = nextLineStartMs,
                    text = "♪",
                    words = emptyList(),
                    isInstrumental = true
                )
            }

            val lineEndMs = words.lastOrNull()?.endMs ?: nextLineStartMs
            LyricLine(
                startMs = lineStartMs,
                endMs = lineEndMs,
                text = plainText,
                words = words
            )
        }

        // Derive timing strictly from actual parsed content rather than trusting header claims
        val resolvedTiming = when {
            parsedLines.any { it.words.isNotEmpty() } -> "word"
            parsedLines.isNotEmpty() -> "line"
            else -> "plain"
        }

        return ParsedLyrics(timing = resolvedTiming, confidence = confidence, lines = parsedLines)
    }

    /** Binary search for the last line whose startMs <= posMs. */
    fun activeLineIndex(lines: List<LyricLine>, posMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var result = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val start = lines[mid].startMs
            if (start in 0L..posMs) {
                result = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return result
    }

    fun wordProgress(word: LyricWord, posMs: Long): Float {
        if (posMs <= word.startMs) return 0f
        if (posMs >= word.endMs) return 1f
        val span = (word.endMs - word.startMs).coerceAtLeast(1L)
        return ((posMs - word.startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
}

/** Backwards-compatible alias for existing tests and callers. */
object LrcParser {
    fun parse(raw: String): Pair<Boolean, List<LyricLine>> {
        val parsed = EnhancedLrcParser.parse(raw)
        return parsed.isSynchronized to parsed.lines
    }

    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int =
        EnhancedLrcParser.activeLineIndex(lines, positionMs)
}

class LyricsRepository(
    private val context: Context,
    private val metaDao: LibraryMetaDao,
    private val mediaServerRepository: MediaServerRepository? = null
) {
    companion object {
        const val SOURCE_MEDIA_SERVER = "Lyrics from your media server"
        private const val SOURCE_LOCAL_LRC = "Local .lrc"
        private const val SOURCE_EMBEDDED = "Embedded audio tags"
        private const val SOURCE_LRCLIB = "LRCLIB"
        private const val SOURCE_DEMO = "Demo matched lyrics"
        private const val DEMO_CONTENT_HASH = "demo-word-v2"

        private const val MAX_LRCLIB_BYTES = 2 * 1024 * 1024 // 2 MB cap
        private const val NEGATIVE_CACHE_TTL_MS = 10L * 60L * 1000L // 10 minutes
        private const val MAX_NEGATIVE_CACHE_ENTRIES = 2_000
    }

    private val negativeLookupCache = ConcurrentHashMap<String, Long>()

    private fun cacheKeyFor(track: Track): String = track.songId?.takeIf { it.isNotBlank() } ?: track.id

    private fun negativeCacheKeyFor(key: String, track: Track): String = "$key|${track.lyricsHash.orEmpty()}"

    suspend fun loadLyrics(track: Track): LyricsDocument? = withContext(Dispatchers.IO) {
        val key = cacheKeyFor(track)
        val negKey = negativeCacheKeyFor(key, track)

        // 1. Check Room cache keyed by song_id
        val cached = metaDao.getCachedLyrics(key)
        var fallbackCached: LyricsCacheEntity? = null
        if (cached != null) {
            val serverExpectsUpgrade = track.source == TrackSource.MEDIA_SERVER &&
                track.lyricsHash != null &&
                (cached.sourceName != SOURCE_MEDIA_SERVER || cached.contentHash != track.lyricsHash)
            val demoStale = track.source == TrackSource.DEMO && cached.contentHash != DEMO_CONTENT_HASH
            val localSidecarStale = track.source == TrackSource.LOCAL_IMPORT &&
                cached.sourceName == SOURCE_LOCAL_LRC &&
                resolveLocalSidecarHash(track)?.let { it != cached.contentHash } == true

            if (!serverExpectsUpgrade && !demoStale && !localSidecarStale) {
                val parsed = EnhancedLrcParser.parse(cached.rawContent)
                if (parsed.lines.isNotEmpty()) {
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        sourceName = cached.sourceName,
                        isSynchronized = parsed.isSynchronized,
                        timing = parsed.timing,
                        confidence = parsed.confidence,
                        lines = parsed.lines,
                        contentHash = cached.contentHash
                    )
                }
            } else if (serverExpectsUpgrade) {
                fallbackCached = cached
            }
        }

        // Fast-path negative lookup TTL cache for instrumental / unmatched tracks
        if (fallbackCached == null && track.source != TrackSource.DEMO && isNegativelyCached(negKey)) {
            return@withContext null
        }

        // 2. Check configured Media Server lyrics provider (`GET /api/items/{id}/lyrics`)
        if (track.source == TrackSource.MEDIA_SERVER && mediaServerRepository != null) {
            val serverRaw = mediaServerRepository.fetchServerLyrics(track)
            if (!serverRaw.isNullOrBlank()) {
                val parsed = EnhancedLrcParser.parse(serverRaw)
                if (parsed.lines.isNotEmpty()) {
                    negativeLookupCache.remove(negKey)
                    cacheLyrics(key, SOURCE_MEDIA_SERVER, parsed.isSynchronized, serverRaw, track.lyricsHash)
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        sourceName = SOURCE_MEDIA_SERVER,
                        isSynchronized = parsed.isSynchronized,
                        timing = parsed.timing,
                        confidence = parsed.confidence,
                        lines = parsed.lines,
                        contentHash = track.lyricsHash
                    )
                }
            }
            // If the media server is temporarily unreachable, serve any existing cached fallback
            // without overwriting its source-prefixed hash with track.lyricsHash.
            if (fallbackCached != null) {
                val parsed = EnhancedLrcParser.parse(fallbackCached.rawContent)
                if (parsed.lines.isNotEmpty()) {
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        sourceName = fallbackCached.sourceName,
                        isSynchronized = parsed.isSynchronized,
                        timing = parsed.timing,
                        confidence = parsed.confidence,
                        lines = parsed.lines,
                        contentHash = fallbackCached.contentHash
                    )
                }
            }
        }

        // 3. Check local sidecar .lrc next to imported audio (canonical path validated inside Music root)
        if (track.source == TrackSource.LOCAL_IMPORT && track.relativePath.isNotBlank()) {
            val lrcFile = resolveSafeSidecarLrcFile(track.relativePath)
            if (lrcFile != null && lrcFile.exists() && lrcFile.isFile && lrcFile.length() < 512_000L) {
                val raw = runCatching { lrcFile.readText() }.getOrNull()
                if (!raw.isNullOrBlank()) {
                    val parsed = EnhancedLrcParser.parse(raw)
                    if (parsed.lines.isNotEmpty()) {
                        val localHash = "local:${lrcFile.lastModified()}:${lrcFile.length()}"
                        negativeLookupCache.remove(negKey)
                        cacheLyrics(key, SOURCE_LOCAL_LRC, parsed.isSynchronized, raw, localHash)
                        return@withContext LyricsDocument(
                            trackId = track.id,
                            sourceName = SOURCE_LOCAL_LRC,
                            isSynchronized = parsed.isSynchronized,
                            timing = parsed.timing,
                            confidence = parsed.confidence,
                            lines = parsed.lines,
                            contentHash = localHash
                        )
                    }
                }
            }
        }

        // 3.2. Check embedded audio file tags (ID3v2 USLT/SYLT, FLAC Vorbis LYRICS, MP4/M4A ©lyr)
        val embeddedRaw = extractEmbeddedLyrics(track)
        if (!embeddedRaw.isNullOrBlank()) {
            val parsed = EnhancedLrcParser.parse(embeddedRaw)
            if (parsed.lines.isNotEmpty()) {
                val embeddedHash = "embedded:${shortSha256(embeddedRaw)}"
                negativeLookupCache.remove(negKey)
                cacheLyrics(key, SOURCE_EMBEDDED, parsed.isSynchronized, embeddedRaw, embeddedHash)
                return@withContext LyricsDocument(
                    trackId = track.id,
                    sourceName = SOURCE_EMBEDDED,
                    isSynchronized = parsed.isSynchronized,
                    timing = parsed.timing,
                    confidence = parsed.confidence,
                    lines = parsed.lines,
                    contentHash = embeddedHash
                )
            }
        }

        // 3.5. Online LRCLIB fallback for local or server tracks lacking local/server lyrics
        if (track.source != TrackSource.DEMO && track.title.isNotBlank() && track.artist.isNotBlank()) {
            val onlineRaw = fetchLrclibLyrics(track)
            if (!onlineRaw.isNullOrBlank()) {
                val parsed = EnhancedLrcParser.parse(onlineRaw)
                if (parsed.lines.isNotEmpty()) {
                    val lrclibHash = "lrclib:${shortSha256(onlineRaw)}"
                    negativeLookupCache.remove(negKey)
                    cacheLyrics(key, SOURCE_LRCLIB, parsed.isSynchronized, onlineRaw, lrclibHash)
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        sourceName = SOURCE_LRCLIB,
                        isSynchronized = parsed.isSynchronized,
                        timing = parsed.timing,
                        confidence = parsed.confidence,
                        lines = parsed.lines,
                        contentHash = lrclibHash
                    )
                }
            }
        }

        // 4. Generated word-timed demo lyrics for demo tracks so karaoke highlighting works out of the box
        if (track.source == TrackSource.DEMO) {
            val raw = buildWordTimedDemoLrc(track)
            val parsed = EnhancedLrcParser.parse(raw)
            cacheLyrics(key, SOURCE_DEMO, parsed.isSynchronized, raw, DEMO_CONTENT_HASH)
            return@withContext LyricsDocument(
                trackId = track.id,
                sourceName = SOURCE_DEMO,
                isSynchronized = parsed.isSynchronized,
                timing = parsed.timing,
                confidence = parsed.confidence,
                lines = parsed.lines,
                contentHash = DEMO_CONTENT_HASH
            )
        }

        recordNegativeLookup(negKey)
        null
    }

    private fun isNegativelyCached(negKey: String): Boolean {
        val ts = negativeLookupCache[negKey] ?: return false
        if (System.currentTimeMillis() - ts < NEGATIVE_CACHE_TTL_MS) {
            return true
        }
        negativeLookupCache.remove(negKey, ts)
        return false
    }

    private fun recordNegativeLookup(negKey: String) {
        val now = System.currentTimeMillis()
        if (negativeLookupCache.size >= MAX_NEGATIVE_CACHE_ENTRIES) {
            val cutoff = now - NEGATIVE_CACHE_TTL_MS
            negativeLookupCache.entries.removeIf { it.value < cutoff }
            if (negativeLookupCache.size >= MAX_NEGATIVE_CACHE_ENTRIES) {
                negativeLookupCache.clear()
            }
        }
        negativeLookupCache[negKey] = now
    }

    private fun resolveSafeMusicFile(relativePath: String): File? = runCatching {
        if (relativePath.isBlank()) return@runCatching null
        val musicRoot = File(context.applicationContext.filesDir, "Music").canonicalFile
        val target = File(musicRoot, relativePath).canonicalFile
        if (target.path.startsWith(musicRoot.path + File.separator)) target else null
    }.getOrNull()

    private fun resolveSafeSidecarLrcFile(relativePath: String): File? = runCatching {
        val musicRoot = File(context.applicationContext.filesDir, "Music").canonicalFile
        val musicFile = resolveSafeMusicFile(relativePath) ?: return@runCatching null
        val parent = musicFile.parentFile ?: return@runCatching null
        val lrcFile = File(parent, "${musicFile.nameWithoutExtension}.lrc").canonicalFile
        if (lrcFile.path.startsWith(musicRoot.path + File.separator)) lrcFile else null
    }.getOrNull()

    private fun resolveLocalSidecarHash(track: Track): String? {
        val lrcFile = resolveSafeSidecarLrcFile(track.relativePath) ?: return null
        if (!lrcFile.exists() || !lrcFile.isFile) return null
        return "local:${lrcFile.lastModified()}:${lrcFile.length()}"
    }

    private fun extractEmbeddedLyrics(track: Track): String? = runCatching {
        when (track.source) {
            TrackSource.LOCAL_IMPORT, TrackSource.MEDIA_SERVER, TrackSource.PLEX -> {
                val file = resolveSafeMusicFile(track.relativePath) ?: return@runCatching null
                EmbeddedLyricsExtractor.extractFromFile(file)
            }
            TrackSource.LINKED_FOLDER -> {
                val uriStr = track.contentUri?.takeIf { it.isNotBlank() } ?: return@runCatching null
                context.contentResolver.openInputStream(uriStr.toUri())?.use { stream ->
                    EmbeddedLyricsExtractor.extractFromInputStream(stream)
                }
            }
            else -> null
        }
    }.getOrNull()

    private suspend fun fetchLrclibLyrics(track: Track): String? {
        currentCoroutineContext().ensureActive()
        val enc = { s: String -> URLEncoder.encode(s.trim(), "UTF-8") }
        val params = buildList {
            add("track_name=${enc(track.title)}")
            add("artist_name=${enc(track.artist)}")
            if (track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
                add("album_name=${enc(track.album)}")
            }
            val durationSec = (track.durationMs + 500L) / 1000L
            if (durationSec > 10L) {
                add("duration=$durationSec")
            }
        }.joinToString("&")

        val conn = try {
            (URL("https://lrclib.net/api/get?$params").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", "SunMusicApp/0.1.0 (Android)")
                setRequestProperty("Accept", "application/json")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            return null
        }

        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { conn.disconnect() }
            }
        }

        return try {
            currentCoroutineContext().ensureActive()
            if (conn.responseCode !in 200..299) return null
            val body = readBoundedUtf8(conn, MAX_LRCLIB_BYTES)
            currentCoroutineContext().ensureActive()
            if (body.isBlank()) return null
            val json = org.json.JSONObject(body)
            val synced = if (json.has("syncedLyrics") && !json.isNull("syncedLyrics")) {
                json.optString("syncedLyrics", "").takeIf { it.isNotBlank() }
            } else null
            if (synced != null) return synced
            if (json.has("plainLyrics") && !json.isNull("plainLyrics")) {
                json.optString("plainLyrics", "").takeIf { it.isNotBlank() }
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        } finally {
            cancelHandle?.dispose()
            runCatching { conn.disconnect() }
        }
    }

    private fun readBoundedUtf8(conn: HttpURLConnection, maxBytes: Int): String {
        BufferedInputStream(conn.inputStream).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    throw IllegalStateException("LRCLIB response exceeded ${maxBytes / (1024 * 1024)} MB limit.")
                }
                out.write(buf, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    private fun shortSha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private suspend fun cacheLyrics(
        cacheKey: String,
        sourceName: String,
        isSynchronized: Boolean,
        rawContent: String,
        hash: String?
    ) {
        metaDao.upsertLyrics(
            LyricsCacheEntity(
                trackId = cacheKey,
                sourceName = sourceName,
                isSynchronized = isSynchronized,
                rawContent = rawContent,
                contentHash = hash,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun buildWordTimedDemoLrc(track: Track): String {
        val totalMs = track.durationMs.coerceAtLeast(24_000L)
        val phrases = listOf(
            "Sunlight across the wooden shelf",
            "${track.album} turning in the quiet air",
            "Satellites calling your name (${track.title})",
            "Warm lights on the windowpane",
            "The water we keep (${track.title})",
            "Spinning slow beneath the amber ring",
            "Hold the chorus till the needle lifts",
            "Fade into the evening glow"
        )
        val lineSpanMs = (totalMs / phrases.size).coerceAtLeast(3000L)
        return buildString {
            appendLine("[timing:word]")
            appendLine("[confidence:0.96]")
            phrases.forEachIndexed { i, line ->
                val startMs = i * lineSpanMs
                val words = line.split(" ").filter { it.isNotBlank() }
                val wordStep = ((lineSpanMs - 400L) / words.size.coerceAtLeast(1)).coerceAtLeast(220L)
                append("[${formatLrcTime(startMs)}]")
                words.forEachIndexed { wIdx, w ->
                    val wStart = startMs + wIdx * wordStep
                    append("<${formatLrcTime(wStart)}>$w")
                    if (wIdx < words.lastIndex) append(" ")
                }
                val endMs = startMs + words.size * wordStep
                appendLine("<${formatLrcTime(endMs)}>")
            }
        }
    }

    private fun formatLrcTime(ms: Long): String {
        val totalSec = ms / 1000L
        val mins = (totalSec / 60L).toString().padStart(2, '0')
        val secs = (totalSec % 60L).toString().padStart(2, '0')
        val centis = ((ms % 1000L) / 10L).toString().padStart(2, '0')
        return "$mins:$secs.$centis"
    }
}
