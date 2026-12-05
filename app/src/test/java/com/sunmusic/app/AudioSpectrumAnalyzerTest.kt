package com.sunmusic.app

import com.sunmusic.app.core.media.AudioSpectrumAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AudioSpectrumAnalyzerTest {

    @Test
    fun silenceDecaysToZero() {
        val analyzer = AudioSpectrumAnalyzer(fftSize = 1024, radialBandCount = 64)
        analyzer.configure(44_100)

        val silence = FloatArray(4096) { 0f }
        analyzer.pushMonoSamples(silence)
        val snap = analyzer.snapshot()

        assertEquals(64, snap.levels.size)
        assertTrue("All bands should be silent", snap.levels.all { it < 0.01f })
        assertTrue("Bass should be silent", snap.bass < 0.01f)
        assertTrue("RMS should be silent", snap.rms < 0.01f)
    }

    @Test
    fun lowFrequencySineActivatesBassMoreThanTreble() {
        val sampleRate = 44_100
        val analyzer = AudioSpectrumAnalyzer(fftSize = 1024, radialBandCount = 64)
        analyzer.configure(sampleRate)

        val bassWave = FloatArray(4096) { n ->
            (0.8 * sin(2.0 * PI * 90.0 * n / sampleRate)).toFloat()
        }
        assertTrue(analyzer.pushMonoSamples(bassWave))
        val snap = analyzer.snapshot()

        assertTrue("Bass energy (${snap.bass}) should be strong", snap.bass > 0.35f)
        assertTrue(
            "Bass (${snap.bass}) should dominate treble (${snap.treble}) for 90Hz tone",
            snap.bass > snap.treble * 2f
        )
        // Radial symmetry check: left & right semicircles mirror smoothly without a seam
        assertEquals(snap.levels[0], snap.levels[63], 0.05f)
        assertEquals(snap.levels[10], snap.levels[53], 0.05f)
    }

    @Test
    fun highFrequencySineActivatesTrebleMoreThanBass() {
        val sampleRate = 48_000
        val analyzer = AudioSpectrumAnalyzer(fftSize = 1024, radialBandCount = 64)
        analyzer.configure(sampleRate)

        val trebleWave = FloatArray(4096) { n ->
            (0.7 * sin(2.0 * PI * 6_000.0 * n / sampleRate)).toFloat()
        }
        assertTrue(analyzer.pushMonoSamples(trebleWave))
        val snap = analyzer.snapshot()

        assertTrue("Treble energy (${snap.treble}) should be strong", snap.treble > 0.30f)
        assertTrue(
            "Treble (${snap.treble}) should dominate bass (${snap.bass}) for 6kHz tone",
            snap.treble > snap.bass * 2f
        )
    }

    @Test
    fun resetClearsPreviousEnergyImmediately() {
        val sampleRate = 44_100
        val analyzer = AudioSpectrumAnalyzer(fftSize = 1024, radialBandCount = 64)
        analyzer.configure(sampleRate)

        val loudWave = FloatArray(2048) { n ->
            (0.9 * sin(2.0 * PI * 440.0 * n / sampleRate)).toFloat()
        }
        analyzer.pushMonoSamples(loudWave)
        assertTrue(analyzer.snapshot().mid > 0.25f)

        analyzer.reset()
        val afterReset = analyzer.snapshot()
        assertTrue(afterReset.levels.all { it == 0f })
        assertEquals(0f, afterReset.bass, 0.0001f)
        assertEquals(0f, afterReset.mid, 0.0001f)
        assertEquals(0f, afterReset.treble, 0.0001f)
    }
}
