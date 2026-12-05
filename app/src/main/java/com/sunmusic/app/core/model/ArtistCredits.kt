package com.sunmusic.app.core.model

import kotlin.math.abs

object ArtistCredits {

    private val FEAT_PAREN_REGEX = Regex(
        pattern = "\\s*[(\\[](?:\\s*)((?:feat\\.?|ft\\.?|featuring)\\s+[^)\\]]+?)(?:\\s*)[)\\]]",
        option = RegexOption.IGNORE_CASE
    )
    private val FEAT_SPLIT_REGEX = Regex(
        pattern = "\\s+(?:feat\\.?|ft\\.?|featuring)\\s+",
        option = RegexOption.IGNORE_CASE
    )
    private val SEMICOLON_REGEX = Regex("\\s*;\\s*")
    private val FEAT_MULTI_REGEX = Regex("\\s*[;&]\\s*")
    private val FEAT_COMMA_REGEX = Regex(
        pattern = "\\s*,\\s*(?!(?:the\\s|(?:jr\\.?|sr\\.?|inc\\.?|esq\\.?|ii|iii|iv)\\b))",
        option = RegexOption.IGNORE_CASE
    )
    private val COMMA_THE_REGEX = Regex(",\\s*the\\s+", RegexOption.IGNORE_CASE)
    private val COMMA_SUFFIX_REGEX = Regex(
        pattern = ",\\s*(?:jr\\.?|sr\\.?|inc\\.?|esq\\.?|ii|iii|iv)\\s*$",
        option = RegexOption.IGNORE_CASE
    )
    private val WORD_AND_REGEX = Regex("\\band\\b", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("\\s+")

    private val LEADING_ARTICLES = listOf("the ", "a ", "an ")

    fun parseCredits(rawArtist: String): List<String> {
        val cleaned = rawArtist.trim()
        if (cleaned.isEmpty()) return listOf("Unknown Artist")

        // Unwrap only parenthetical/bracketed featuring clauses so non-feat parentheses stay intact
        // and no double spaces are introduced.
        val normalized = FEAT_PAREN_REGEX.replace(cleaned) { match ->
            " ${match.groupValues[1].trim()}"
        }.trim()

        val featSegments = normalized.split(FEAT_SPLIT_REGEX)
        val rawParts = mutableListOf<String>()

        // Main artist portion: split on semicolons, and on commas only when not a known single-entity pattern
        // such as "Tyler, The Creator" or "Earth, Wind & Fire".
        val mainPortion = featSegments.firstOrNull().orEmpty()
        for (semiChunk in mainPortion.split(SEMICOLON_REGEX)) {
            val trimmedChunk = semiChunk.trim()
            if (trimmedChunk.isEmpty()) continue
            if (',' in trimmedChunk &&
                '&' !in trimmedChunk &&
                !WORD_AND_REGEX.containsMatchIn(trimmedChunk) &&
                !COMMA_THE_REGEX.containsMatchIn(trimmedChunk) &&
                !COMMA_SUFFIX_REGEX.containsMatchIn(trimmedChunk)
            ) {
                trimmedChunk.split(',').forEach { part ->
                    val t = part.trim()
                    if (t.isNotEmpty()) rawParts.add(t)
                }
            } else {
                rawParts.add(trimmedChunk)
            }
        }

        // Featured portions: split on ';', '&', and non-article commas.
        for (featPortion in featSegments.drop(1)) {
            for (chunk in featPortion.split(FEAT_MULTI_REGEX)) {
                val trimmedChunk = chunk.trim()
                if (trimmedChunk.isEmpty()) continue
                for (part in trimmedChunk.split(FEAT_COMMA_REGEX)) {
                    val t = part.trim()
                    if (t.isNotEmpty()) rawParts.add(t)
                }
            }
        }

        val parts = rawParts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        return parts.ifEmpty { listOf(cleaned) }
    }

    fun primaryArtist(rawArtist: String): String =
        parseCredits(rawArtist).firstOrNull() ?: "Unknown Artist"

    fun sortKey(name: String): String {
        val lower = name.trim().lowercase()
        for (article in LEADING_ARTICLES) {
            if (lower.startsWith(article) && lower.length > article.length) {
                return lower.removePrefix(article).trimStart()
            }
        }
        return lower
    }

    fun indexLetter(name: String): String {
        val key = sortKey(name)
        val first = key.firstOrNull()?.uppercaseChar() ?: '#'
        return if (first in 'A'..'Z') first.toString() else "#"
    }

    /**
     * Generates a physical CD spine catalog code (e.g. "AV-260", "KS-170", "OM-250").
     */
    fun catalogCode(artist: String, year: Int?, title: String): String {
        val words = artist
            .replace("&", "")
            .trim()
            .split(WHITESPACE_REGEX)
            .filter { it.isNotBlank() && it.lowercase() != "the" }

        val prefix = when {
            words.size >= 2 -> "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
            words.size == 1 -> words[0].take(1).uppercase()
            else -> "SN"
        }

        val num = if (year != null && year in 1900..2100) {
            ((year % 100) * 10)
        } else {
            100 + (abs((artist + title).hashCode().toLong()) % 890L).toInt()
        }
        return "$prefix-${num.toString().padStart(3, '0')}"
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "$minutes:${seconds.toString().padStart(2, '0')}"
    }

    fun formatTotalMinutes(ms: Long): String {
        val mins = ((ms.coerceAtLeast(0L) + 30_000L) / 60_000L).toInt()
        return "$mins MIN"
    }
}
