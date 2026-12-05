package com.sunmusic.app

import com.sunmusic.app.core.lyrics.EnhancedLrcParser
import com.sunmusic.app.core.lyrics.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {

    @Test
    fun parsesSynchronizedLrcAndFindsActiveLine() {
        val raw = """
            [ti:Undertow]
            [00:00.00]Sunlight across the shelf
            [00:05.50]Satellites calling your name
            [00:12.00]The water we keep
        """.trimIndent()

        val (isSynced, lines) = LrcParser.parse(raw)
        assertTrue(isSynced)
        assertEquals(3, lines.size)
        assertEquals(5_500L, lines[1].timestampMs)
        assertEquals(0, LrcParser.activeLineIndex(lines, 1_000L))
        assertEquals(1, LrcParser.activeLineIndex(lines, 7_000L))
        assertEquals(2, LrcParser.activeLineIndex(lines, 15_000L))
    }

    @Test
    fun parsesEnhancedWordTimedLrcWithExplicitEndsAndBackingVocals() {
        val raw = """
            [ti:Foreword]
            [timing:word]
            [confidence:0.93]
            [00:12.31]<00:12.31>Hold <00:12.70>on <00:13.05>to <00:13.38>me<00:16.90> <00:17.10>(hold <00:17.42>on)<00:17.95>
            [00:18.02]<00:18.02>Never <00:18.34>let <00:18.61>me <00:18.90>go<00:19.85>
            [00:25.00]♪
        """.trimIndent()

        val parsed = EnhancedLrcParser.parse(raw)
        assertEquals("word", parsed.timing)
        assertEquals(0.93f, parsed.confidence)
        assertEquals(3, parsed.lines.size)

        val firstLine = parsed.lines[0]
        assertEquals(6, firstLine.words.size)
        assertEquals("me", firstLine.words[3].text)
        assertEquals(13_380L, firstLine.words[3].startMs)
        assertEquals(16_900L, firstLine.words[3].endMs)
        assertFalse(firstLine.words[3].isBackingVocal)

        // Backing vocals inside parentheses
        assertEquals("(hold", firstLine.words[4].text)
        assertTrue(firstLine.words[4].isBackingVocal)
        assertEquals("on)", firstLine.words[5].text)
        assertTrue(firstLine.words[5].isBackingVocal)
        assertEquals(17_950L, firstLine.words[5].endMs)

        // Word progress interpolation
        val midProgress = EnhancedLrcParser.wordProgress(firstLine.words[0], 12_505L)
        assertTrue(midProgress in 0.45f..0.55f)

        // Instrumental break
        assertTrue(parsed.lines[2].isInstrumental)
    }
}
