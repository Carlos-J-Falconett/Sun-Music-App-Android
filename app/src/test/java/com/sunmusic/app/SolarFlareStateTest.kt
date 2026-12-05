package com.sunmusic.app

import com.sunmusic.app.ui.nowplaying.FlareKind
import com.sunmusic.app.ui.nowplaying.SOLAR_SITES
import com.sunmusic.app.ui.nowplaying.SolarFlareState
import com.sunmusic.app.ui.nowplaying.SolarTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SolarFlareStateTest {
    private val reach = 0.45f

    /** Runs [seconds] of frames at 60 fps, filling the analyzer's 64 mirrored slots from [bands]. */
    private fun SolarFlareState.run(seconds: Float, from: Float = lastClock.takeIf { !it.isNaN() } ?: 0f, bands: (Int, Float) -> Float) {
        val levels = FloatArray(64)
        var t = from
        val end = from + seconds
        while (t < end) {
            t += 1f / 60f
            for (b in 0 until 32) { val v = bands(b, t); levels[b] = v; levels[63 - b] = v }
            update(levels, t, reach, allowBursts = true, motion = true)
        }
    }

    private val arcSites = SOLAR_SITES.indices.filter { SOLAR_SITES[it].kind == FlareKind.ARC }

    @Test
    fun quietMusicShowsNothing() {
        val s = SolarFlareState()
        // A noisy background level, like the analyzer gives between notes
        s.run(4f) { b, t -> 0.35f + 0.03f * kotlin.math.sin(t * 7f + b) }
        assertTrue("bands should rest at zero: ${s.shown.max()}", s.shown.all { it < 0.05f })
        assertEquals(0, s.bursts)
        assertTrue(arcSites.all { s.arcHeight[it] < 0.05f })
    }

    @Test
    fun aPeakReachesFullHeight() {
        val s = SolarFlareState()
        s.run(3f) { _, _ -> 0.35f }
        s.run(0.15f) { b, _ -> if (b == 15) 0.95f else 0.35f }
        assertTrue("peak should reach the top: ${s.shown[15]}", s.shown[15] > 0.9f)
        assertTrue(s.shown[3] < 0.05f)
    }

    @Test
    fun sustainedBassGrowsAnArcThatBurstsThenRests() {
        val s = SolarFlareState()
        s.run(3f) { _, _ -> 0.35f }
        var maxH = 0f
        // Bass swells and holds
        s.run(2.5f) { b, t ->
            arcSites.forEach { maxH = maxOf(maxH, s.arcHeight[it]) }
            if (b < 10) 0.35f + 0.6f * ((t - 3f) / 1f).coerceIn(0f, 1f) else 0.35f
        }
        assertTrue("an arc should have burst (max height $maxH)", s.bursts > 0)
        assertTrue("debris should be flying", s.particles.count > 20)
        // Right after a burst the region rests: its arc is back near the surface
        assertTrue(arcSites.any { s.arcHeight[it] < SolarTuning.burstAt * 0.5f })
    }

    @Test
    fun anArcThatLosesItsBassSinksWithoutBursting() {
        val s = SolarFlareState()
        s.run(3f) { _, _ -> 0.35f }
        // Some short loud kicks first, so the bass bands know what a peak sounds like (as in a song)
        s.run(3f) { b, t -> if (b < 10 && (t % 0.5f) < 0.06f) 0.95f else 0.35f }
        val before = s.bursts
        // A moderate bass swell: the loop rises, but not to the burst height, then the bass stops
        var risen = 0f
        s.run(1.2f) { b, _ ->
            arcSites.forEach { risen = maxOf(risen, s.arcHeight[it]) }
            if (b < 10) 0.62f else 0.35f
        }
        s.run(3f) { _, _ -> 0.35f }
        assertTrue("the loop should have risen: $risen", risen > 0.1f)
        assertEquals(before, s.bursts)
        assertTrue(arcSites.all { s.arcHeight[it] < 0.1f })
    }

    @Test
    fun debrisFadesAway() {
        val s = SolarFlareState()
        s.run(3f) { _, _ -> 0.35f }
        s.run(2.5f) { b, t -> if (b < 10) 0.35f + 0.6f * ((t - 3f) / 1f).coerceIn(0f, 1f) else 0.35f }
        s.run(5f) { _, _ -> 0.35f }
        assertEquals(0, s.particles.count)
    }
}
