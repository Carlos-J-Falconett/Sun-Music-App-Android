package com.sunmusic.app

import com.sunmusic.app.ui.components.DiscTimeline
import com.sunmusic.app.ui.components.PopEase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscLoaderTimelineTest {

    @Test
    fun dropEntranceLandsDiscBeforeBallAndOrbitsContinuously() {
        val start = DiscTimeline.frame(t = 0.0, stopT = null, pop = false)
        assertNotNull(start)
        assertEquals(-1f, start!!.discOffset, 0.001f)
        assertEquals(0f, start.discAlpha, 0.001f)
        assertEquals(-1f, start.ballOffset, 0.001f)
        assertEquals(0f, start.ballAlpha, 0.001f)
        assertEquals(-90f, start.angle, 0.001f)

        // Disc lands at 0.4s while ball is still dropping
        val discLanded = DiscTimeline.frame(t = DiscTimeline.DISC_DROP, stopT = null, pop = false)!!
        assertEquals(0f, discLanded.discOffset, 0.001f)
        assertEquals(1f, discLanded.discAlpha, 0.001f)
        assertTrue(discLanded.ballOffset < 0f)

        // Quarter orbit after landing -> 0 degrees (3 o'clock)
        val land = DiscTimeline.BALL_DELAY + DiscTimeline.BALL_DROP
        val quarter = DiscTimeline.frame(t = land + DiscTimeline.PERIOD * 0.25, stopT = null, pop = false)!!
        assertEquals(0f, quarter.angle, 0.5f)
        assertEquals(0f, quarter.ballOffset, 0.001f)
        assertEquals(1f, quarter.ballAlpha, 0.001f)
    }

    @Test
    fun exitFinishesCurrentLapThenHidesBallBeforeDisc() {
        val land = DiscTimeline.BALL_DELAY + DiscTimeline.BALL_DROP
        // Stop halfway through the first lap -> exit begins at land + PERIOD
        val stopT = land + DiscTimeline.PERIOD * 0.5
        val expectedExit = land + DiscTimeline.PERIOD

        // Still orbiting just before lap finishes
        val preExit = DiscTimeline.frame(t = expectedExit - 0.05, stopT = stopT, pop = false)!!
        assertEquals(0f, preExit.ballOffset, 0.001f)
        assertEquals(0f, preExit.discOffset, 0.001f)

        // Ball starts rising at expectedExit while disc waits DISC_DELAY
        val midBallRise = DiscTimeline.frame(t = expectedExit + 0.06, stopT = stopT, pop = false)!!
        assertTrue(midBallRise.ballOffset < 0f)
        assertEquals(0f, midBallRise.discOffset, 0.001f)

        // Returns null once exit finishes
        val done = DiscTimeline.frame(
            t = expectedExit + DiscTimeline.DISC_DELAY + DiscTimeline.DISC_RISE,
            stopT = stopT,
            pop = false
        )
        assertNull(done)
    }

    @Test
    fun popEntranceScalesInAndOutCleanly() {
        assertEquals(0.0, PopEase.alphaIn(0.0), 0.001)
        assertEquals(1.0, PopEase.alphaIn(1.0), 0.001)
        assertEquals(1.0, PopEase.scaleIn(1.0), 0.001)
        assertEquals(0.0, PopEase.scaleOut(1.0), 0.001)
        assertEquals(0.0, PopEase.alphaOut(1.0), 0.001)

        val midPop = DiscTimeline.frame(t = 0.2, stopT = null, pop = true)!!
        assertEquals(0f, midPop.discOffset, 0.001f)
        assertTrue(midPop.discScale > 0.5f)
        assertTrue(midPop.discAlpha > 0.5f)
    }
}
