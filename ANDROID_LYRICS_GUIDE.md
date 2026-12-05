# Matched Lyrics Guide for the Android Music App

This guide explains how the Media Server's **matched (word-timed) lyrics** work and how to sync, parse, and render them in the Android music app.

---

## 1. How It Works End-to-End

You do **not** need to search LRCLIB or run any alignment on Android. The Windows PC server does all the heavy lifting:

1. The server collects lyrics for every song (from LRCLIB or Sun).
2. On its GPU, it separates the vocal track (Demucs) and **force-aligns every word** to the singer's voice (MMS forced aligner).
3. It saves **one enhanced `.lrc` file per song** on the PC (`L:\Lyrics`), shared by both the `lowres` (MP3) and `hires` (FLAC) versions.
4. Your Android app simply checks each song's `lyrics_hash` during sync, downloads the `.lrc` text when it changes, and highlights lines/words against `ExoPlayer.currentPosition`.

---

## 2. Detecting & Syncing Lyrics

Every audio item from `GET /api/items?library=lowres|hires&since=<cursor>` includes two lyrics fields in `meta`:

```json
{
  "id": "dd2a6ad03dba26be",
  "song_id": "a1b2c3d4e5f60718",
  "rel_path": "Tyler, The Creator/Scum Fuck Flower Boy/01 Foreword.mp3",
  "meta": {
    "title": "Foreword",
    "has_lyrics": true,
    "lyrics_hash": "c7c95c7ba0a98e47"
  }
}
```

### Sync rules
- Whenever lyrics are added, re-matched, or edited on the PC, the server bumps the item's `seq` and updates `meta.lyrics_hash`.
- During your normal `/api/items` sync loop:
  1. Compare `item.meta.lyrics_hash` with the `lyricsHash` stored locally for that song.
  2. If `has_lyrics == true` and the hash differs (or you don't have the lyrics yet), fetch:
     ```
     GET /api/items/{item.id}/lyrics
     Authorization: Bearer <token>
     ```
     Response is UTF-8 `text/plain` (`200`), or `404` if none exist.
  3. Save the text and the new `lyrics_hash`.
  4. If `has_lyrics == false`, delete any locally cached lyrics for that song.
- **Storage key:** Key local lyrics by `song_id` (in Room) or by `<rel_path without extension>.lrc` on disk so switching between `lowres` and `hires` never loses or duplicates lyrics.

---

## 3. The Enhanced LRC Format

Here is what `GET /api/items/{id}/lyrics` returns:

```lrc
[ti:Foreword]
[ar:Tyler, The Creator]
[al:Scum Fuck Flower Boy]
[length:03:14]
[re:Media Server]
[source:lrclib]
[timing:word]
[confidence:0.93]
[00:12.31]<00:12.31>Hold <00:12.70>on <00:13.05>to <00:13.38>me<00:16.90> <00:17.10>(hold <00:17.42>on)<00:17.95>
[00:18.02]<00:18.02>Never <00:18.34>let <00:18.61>me <00:18.90>go<00:19.85>
```

### Header tags
Strip these from display (use `timing` and `confidence` if helpful):
- `[ti:]`, `[ar:]`, `[al:]`, `[length:]`, `[re:Media Server]`, `[source:]` — metadata.
- `[timing:word]` — every word has `<mm:ss.xx>` timestamps (karaoke mode).
- `[timing:line]` — fallback when word alignment failed; only `[mm:ss.xx]` line timestamps are present.
- `[confidence:0.93]` — 0.0 to 1.0 mean alignment score.

### Line & word timestamp rules
- **`[mm:ss.xx]`** at the start of a line is the line's start time (same as its first word).
- **`<mm:ss.xx>` before a word** is when the singer starts that word.
- **When a word ends:**
  - If there is an explicit `<mm:ss.xx>` **immediately after** the word (before a space or at the end of the line), such as `me<00:16.90> ` or `on)<00:17.95>`, the word ends at that timestamp (used for pauses, held notes, and the final word of every line).
  - Otherwise, the word ends when the **next word starts**.
- **Backing vocals:** Words wrapped in parentheses like `(hold on)` are backing vocals / chorus parts. They are timed just like lead vocals; you can render them slightly smaller or dimmer.
- **Instrumental gaps:** A line like `[01:12.00]♪` marks an instrumental break.

---

## 4. Drop-in Kotlin Parser (`EnhancedLrcParser.kt`)

Handles both `[timing:word]` (with explicit word-end tags) and `[timing:line]` fallbacks:

```kotlin
package com.example.music.lyrics

data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val isBackingVocal: Boolean = false,
)

data class LyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<LyricWord>, // empty for [timing:line] fallback or instrumental "♪"
    val isInstrumental: Boolean = false,
)

data class ParsedLyrics(
    val timing: String,         // "word" or "line"
    val confidence: Float?,
    val lines: List<LyricLine>,
)

object EnhancedLrcParser {
    private val headerRegex = Regex("""^\[([a-zA-Z]+):(.*)]$""")
    private val lineRegex = Regex("""^\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?](.*)$""")
    private val wordTagRegex = Regex("""<(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?>""")

    private fun toMs(min: String, sec: String, frac: String?): Long {
        val m = min.toLong()
        val s = sec.toLong()
        val ms = when (frac?.length ?: 0) {
            0 -> 0L
            1 -> frac!!.toLong() * 100L
            2 -> frac!!.toLong() * 10L
            else -> frac!!.take(3).toLong()
        }
        return (m * 60 + s) * 1000L + ms
    }

    fun parse(raw: String): ParsedLyrics {
        var timing = "line"
        var confidence: Float? = null
        val rawLines = mutableListOf<Pair<Long, String>>()

        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val lineMatch = lineRegex.matchEntire(trimmed)
            if (lineMatch != null) {
                val startMs = toMs(lineMatch.groupValues[1], lineMatch.groupValues[2], lineMatch.groupValues[3])
                rawLines += startMs to lineMatch.groupValues[4].trim()
                continue
            }

            val headerMatch = headerRegex.matchEntire(trimmed)
            if (headerMatch != null) {
                when (headerMatch.groupValues[1].lowercase()) {
                    "timing" -> timing = headerMatch.groupValues[2].trim().lowercase()
                    "confidence" -> confidence = headerMatch.groupValues[2].trim().toFloatOrNull()
                }
            }
        }

        val parsedLines = rawLines.mapIndexed { idx, (lineStartMs, body) ->
            val nextLineStartMs = rawLines.getOrNull(idx + 1)?.first ?: (lineStartMs + 5_000L)

            if (body == "♪" || body.isEmpty()) {
                return@mapIndexed LyricLine(
                    startMs = lineStartMs,
                    endMs = nextLineStartMs,
                    text = "♪",
                    words = emptyList(),
                    isInstrumental = true,
                )
            }

            val tags = wordTagRegex.findAll(body).toList()
            if (tags.isEmpty()) {
                // [timing:line] fallback
                return@mapIndexed LyricLine(
                    startMs = lineStartMs,
                    endMs = nextLineStartMs,
                    text = body,
                    words = emptyList(),
                )
            }

            // Build words from consecutive <mm:ss.xx> tags.
            // A tag followed immediately by non-empty text starts a word.
            // A tag followed only by whitespace or end-of-line is an explicit end-time for the previous word.
            val words = mutableListOf<LyricWord>()
            var inParens = false

            for (i in tags.indices) {
                val tag = tags[i]
                val tagMs = toMs(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3])
                val textStart = tag.range.last + 1
                val textEnd = tags.getOrNull(i + 1)?.range?.first ?: body.length
                val slice = body.substring(textStart, textEnd)
                val wordText = slice.trim()

                if (wordText.isEmpty()) {
                    // Explicit end timestamp for the previous word (pause or end of line)
                    if (words.isNotEmpty()) {
                        val prev = words.removeAt(words.lastIndex)
                        words += prev.copy(endMs = maxOf(prev.startMs, tagMs))
                    }
                    continue
                }

                val startsParen = wordText.startsWith("(")
                val endsParen = wordText.endsWith(")")
                val backing = inParens || startsParen
                if (startsParen && !endsParen) inParens = true
                if (endsParen) inParens = false

                // Tentative end time: next tag's timestamp (updated if next tag is an explicit end tag)
                val nextTag = tags.getOrNull(i + 1)
                val tentativeEndMs = if (nextTag != null) {
                    toMs(nextTag.groupValues[1], nextTag.groupValues[2], nextTag.groupValues[3])
                } else {
                    nextLineStartMs
                }

                words += LyricWord(
                    text = wordText,
                    startMs = tagMs,
                    endMs = maxOf(tagMs, tentativeEndMs),
                    isBackingVocal = backing,
                )
            }

            val lineEndMs = words.lastOrNull()?.endMs ?: nextLineStartMs
            val plainText = words.joinToString(" ") { it.text }
            if (words.isNotEmpty()) timing = "word"

            LyricLine(
                startMs = lineStartMs,
                endMs = lineEndMs,
                text = plainText,
                words = words,
            )
        }

        return ParsedLyrics(timing = timing, confidence = confidence, lines = parsedLines)
    }
}
```

---

## 5. Rendering Synced Lyrics in Jetpack Compose + ExoPlayer

### 1. Track playback position smoothly
While the lyrics screen is visible, sample `player.currentPosition` every **33–50 ms** (20–30 fps is plenty for smooth word sweeps without draining battery):

```kotlin
val positionMs by produceState(initialValue = 0L, key1 = player, key2 = isPlaying) {
    while (true) {
        value = player.currentPosition
        delay(if (isPlaying) 33L else 250L)
    }
}
```

### 2. Find the active line & per-word progress
```kotlin
fun activeLineIndex(lines: List<LyricLine>, posMs: Long): Int {
    // Last line whose startMs <= posMs
    var lo = 0
    var hi = lines.lastIndex
    var result = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].startMs <= posMs) {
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
    return (posMs - word.startMs).toFloat() / span.toFloat()
}
```

### 3. UI behavior
- **Word-timed (`line.words.isNotEmpty()`):** Render each `LyricWord` in a `FlowRow` (or `AnnotatedString`). Words with `progress == 1f` are fully lit, `0f < progress < 1f` are currently being sung (highlight or animate fill/scale), and `0f` are upcoming. Style `word.isBackingVocal` slightly smaller/dimmer.
- **Line-timed fallback (`line.words.isEmpty()`):** Highlight the entire active `LyricLine` in full opacity and dim inactive lines.
- **Auto-scroll:** Use `LaunchedEffect(activeIndex)` with `listState.animateScrollToItem(activeIndex)` (paused briefly if the user is manually scrolling).
- **Tap to seek:** Clicking any line calls `player.seekTo(line.startMs)`.

---

## 6. Optional: Triggering a Re-match from Android

If a song's lyrics are ever noticeably out of sync (e.g., LRCLIB originally had timing for a different version), the server supports a free re-match job (`docs/LYRICS_SYNC_SPEC.md` §3):

1. Check `GET /api/lyrics-sync` — confirm `spec_version == 1` and `"free"` + `"redo"` are in `features`.
2. Compute `lyrics_hash` (first 16 lowercase hex chars of SHA-1 over whitespace-collapsed non-empty, non-`♪` lines joined by `\n`).
3. Submit `POST /api/lyrics-sync/jobs` with `"timing": "free"`, `"redo": true`, and `"priority": 95`.
4. Once the server finishes aligning the song on the GPU, it updates `L:\Lyrics` and bumps the song's `seq` — your normal `/api/items` sync will automatically pick up the new `lyrics_hash` and download the updated `.lrc`.
