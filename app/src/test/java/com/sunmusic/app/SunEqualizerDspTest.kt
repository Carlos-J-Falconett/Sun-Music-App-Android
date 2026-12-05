package com.sunmusic.app

import com.sunmusic.app.core.media.TenBandBiquadEq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SunEqualizerDspTest {

    private fun rmsOfSineThroughEq(eq: TenBandBiquadEq, freqHz: Double, sampleRate: Int = 44_100): Double {
        eq.resetState()
        val warmup = 4096
        val measure = 4096
        var sumSq = 0.0
        for (n in 0 until warmup + measure) {
            val input = (0.25 * sin(2.0 * PI * freqHz * n / sampleRate)).toFloat()
            val out = eq.processSample(input, 0).toDouble()
            if (n >= warmup) {
                sumSq += out * out
            }
        }
        return sqrt(sumSq / measure)
    }

    @Test
    fun flatEqActsAsBitTransparentPassthrough() {
        val eq = TenBandBiquadEq()
        eq.configure(44_100, 2)
        eq.setGainsDb(FloatArray(10) { 0f })

        assertFalse(eq.hasActiveBands())
        val out = eq.processSample(0.42f, 0)
        assertEquals(0.42f, out, 1e-5f)
    }

    @Test
    fun bassBoostRaisesLowFrequenciesRelativeToHighs() {
        val eq = TenBandBiquadEq()
        eq.configure(44_100, 2)
        // Boost 62 Hz band (+10 dB), keep 8 kHz flat
        val gains = floatArrayOf(0f, 10f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        eq.setGainsDb(gains)

        assertTrue(eq.hasActiveBands())
        val lowRms = rmsOfSineThroughEq(eq, 62.0)
        val highRms = rmsOfSineThroughEq(eq, 8_000.0)
        // +10 dB is ~3.16x amplitude ratio between boosted 62 Hz and flat 8 kHz
        assertTrue("Expected lowRms ($lowRms) >> highRms ($highRms)", lowRms > highRms * 2.5)
    }

    @Test
    fun trebleBoostRaisesHighFrequenciesRelativeToLows() {
        val eq = TenBandBiquadEq()
        eq.configure(44_100, 2)
        // Boost 8 kHz band (+10 dB), keep 62 Hz flat
        val gains = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 10f, 0f)
        eq.setGainsDb(gains)

        val lowRms = rmsOfSineThroughEq(eq, 62.0)
        val highRms = rmsOfSineThroughEq(eq, 8_000.0)
        assertTrue("Expected highRms ($highRms) >> lowRms ($lowRms)", highRms > lowRms * 2.5)
    }

    @Test
    fun softLimiterPreventsClippingOnExtremeBoost() {
        val eq = TenBandBiquadEq()
        eq.configure(44_100, 1)
        eq.setGainsDb(FloatArray(10) { 12f })

        var peak = 0f
        for (n in 0 until 2048) {
            val input = (0.95 * sin(2.0 * PI * 1000.0 * n / 44_100.0)).toFloat()
            val out = eq.processSample(input, 0)
            assertFalse("Output must not be NaN", out.isNaN())
            peak = maxOf(peak, abs(out))
        }
        assertTrue("Output peak ($peak) must stay within [-1, 1]", peak <= 1.0f)
    }
}
