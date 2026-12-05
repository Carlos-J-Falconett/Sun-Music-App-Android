package com.sunmusic.app

import com.sunmusic.app.core.files.coverDuoTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverDuoToneTest {
    private fun cover(vararg parts: Pair<Int, Int>): IntArray =
        parts.flatMap { (color, n) -> List(n) { color } }.toIntArray()

    private fun hue(argb: Int): Float {
        val out = FloatArray(3)
        com.sunmusic.app.core.files.rgbToHsvForTest(argb, out)
        return out[0]
    }

    @Test
    fun mostCommonColourIsMainAndNextDifferentOneIsSecond() {
        // 60% blue, 25% light blue (same family as blue), 15% yellow
        val duo = coverDuoTone(cover(0xFF2050D0.toInt() to 60, 0xFF3060E0.toInt() to 25, 0xFFF0D020.toInt() to 15))!!
        assertTrue("main should be blue: ${hue(duo.main)}", hue(duo.main) in 200f..240f)
        assertTrue("second should be yellow: ${hue(duo.second)}", hue(duo.second) in 40f..65f)
        assertTrue(duo.hasSecond)
    }

    @Test
    fun blackIsIgnoredSoItNeverBecomesTheFlameColour() {
        val duo = coverDuoTone(cover(0xFF050505.toInt() to 80, 0xFFD02020.toInt() to 12, 0xFF20C040.toInt() to 8))!!
        assertTrue("main should be red: ${hue(duo.main)}", hue(duo.main) < 15f || hue(duo.main) > 345f)
        assertTrue("second should be green: ${hue(duo.second)}", hue(duo.second) in 100f..150f)
    }

    @Test
    fun whiteCanBeTheContrastingColour() {
        val duo = coverDuoTone(cover(0xFFE03080.toInt() to 70, 0xFFF4F4F4.toInt() to 30))!!
        assertTrue(duo.hasSecond)
        assertEquals(0xF4, (duo.second shr 16) and 0xFF)
    }

    @Test
    fun aOneColourCoverStillGetsADistinctSecond() {
        val duo = coverDuoTone(cover(0xFF20A040.toInt() to 100))!!
        assertFalse(duo.hasSecond)
        assertTrue(duo.main != duo.second)
    }

    @Test
    fun anAllBlackCoverHasNoColours() {
        assertNull(coverDuoTone(cover(0xFF000000.toInt() to 50)))
    }
}
