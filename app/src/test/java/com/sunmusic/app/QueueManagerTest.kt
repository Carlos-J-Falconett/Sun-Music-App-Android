package com.sunmusic.app

import com.sunmusic.app.core.media.QueueManager
import com.sunmusic.app.core.model.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueManagerTest {

    @Test
    fun duplicateTracksRetainDistinctStableEntryIds() {
        val qm = QueueManager(Random(42))
        val state = qm.setQueue(listOf("track-a", "track-b", "track-a"), startIndex = 0)
        assertEquals(3, state.entries.size)
        assertEquals("track-a", state.entries[0].trackId)
        assertEquals("track-a", state.entries[2].trackId)
        assertNotEquals(state.entries[0].entryId, state.entries[2].entryId)

        // Removing the second occurrence does not touch the active first occurrence
        val afterRemove = qm.removeEntry(state.entries[2].entryId)
        assertEquals(2, afterRemove.entries.size)
        assertEquals(0, afterRemove.currentIndex)
        assertEquals(state.entries[0].entryId, afterRemove.currentEntry?.entryId)
    }

    @Test
    fun shufflePreservesCurrentTrackAndRestoresOrder() {
        val qm = QueueManager(Random(7))
        qm.setQueue(listOf("t1", "t2", "t3", "t4", "t5"), startIndex = 2)
        val currentBefore = qm.state.currentEntry!!
        assertEquals("t3", currentBefore.trackId)

        val shuffled = qm.toggleShuffle()
        assertEquals(true, shuffled.shuffleEnabled)
        assertEquals(0, shuffled.currentIndex)
        assertEquals(currentBefore.entryId, shuffled.currentEntry?.entryId)

        val unshuffled = qm.toggleShuffle()
        assertEquals(false, unshuffled.shuffleEnabled)
        assertEquals(2, unshuffled.currentIndex)
        assertEquals(currentBefore.entryId, unshuffled.currentEntry?.entryId)
        assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), unshuffled.entries.map { it.trackId })
    }

    @Test
    fun reorderAndClearUpcomingDoNotInterruptCurrentItem() {
        val qm = QueueManager()
        qm.setQueue(listOf("t1", "t2", "t3", "t4"), startIndex = 0)
        val activeEntryId = qm.state.currentEntry!!.entryId

        qm.moveUpcoming(0, 2)
        assertEquals(listOf("t1", "t3", "t4", "t2"), qm.state.entries.map { it.trackId })
        assertEquals(activeEntryId, qm.state.currentEntry?.entryId)

        qm.playNext("t9")
        assertEquals(listOf("t1", "t9", "t3", "t4", "t2"), qm.state.entries.map { it.trackId })

        qm.clearUpcoming()
        assertEquals(listOf("t1"), qm.state.entries.map { it.trackId })
        assertEquals(activeEntryId, qm.state.currentEntry?.entryId)
    }

    @Test
    fun repeatOneAppliesToAutoCompletionWhileManualNextAdvances() {
        val qm = QueueManager()
        qm.setQueue(listOf("t1", "t2"), startIndex = 0)
        qm.cycleRepeatMode() // ALL
        qm.cycleRepeatMode() // ONE
        assertEquals(RepeatMode.ONE, qm.state.repeatMode)

        // Automatic track completion stays on t1
        val autoNext = qm.advance(automatic = true)
        assertEquals("t1", autoNext?.trackId)

        // Manual Next skips intentionally to t2
        val manualNext = qm.advance(automatic = false)
        assertEquals("t2", manualNext?.trackId)

        // Reaching end on Repeat One manual next returns null
        assertNull(qm.advance(automatic = false))
    }

    @Test
    fun shuffleAllWithNullStartIndexPicksRandomFirstTrackAndChangesOrder() {
        val tracks = (1..12).map { "t$it" }
        val firstTracksSeen = mutableSetOf<String>()
        for (seed in 1..20) {
            val qm = QueueManager(Random(seed))
            val state = qm.setQueue(tracks, startIndex = null, shuffle = true)
            assertEquals(true, state.shuffleEnabled)
            assertEquals(0, state.currentIndex)
            assertNotEquals(tracks, state.entries.map { it.trackId })
            firstTracksSeen += state.currentEntry!!.trackId
        }
        assertTrue(
            "Shuffle All should pick varied first tracks instead of always pinning t1, got $firstTracksSeen",
            firstTracksSeen.size >= 4
        )
    }

    @Test
    fun toggleShuffleAlwaysChangesSmallQueueOrderAndRestoresAfterRestart() {
        val qm = QueueManager(Random(1))
        qm.setQueue(listOf("t1", "t2", "t3"), startIndex = 0)
        val shuffled = qm.toggleShuffle()
        assertEquals("t1", shuffled.currentEntry?.trackId)
        assertEquals(listOf("t1", "t3", "t2"), shuffled.entries.map { it.trackId })

        // Simulate app restart persisting both shuffled queue and unshuffled order
        val restored = QueueManager(Random(2))
        restored.restore(
            trackIds = shuffled.entries.map { it.trackId },
            currentIndex = 1, // currently on t3
            shuffleEnabled = true,
            repeatMode = RepeatMode.OFF,
            sourceLabel = "ALBUM",
            unshuffledTrackIds = qm.unshuffledTrackIds
        )
        val unshuffled = restored.toggleShuffle()
        assertEquals(false, unshuffled.shuffleEnabled)
        assertEquals(listOf("t1", "t2", "t3"), unshuffled.entries.map { it.trackId })
        assertEquals("t3", unshuffled.currentEntry?.trackId)
        assertEquals(2, unshuffled.currentIndex)
    }

    @Test
    fun repeatAllReshufflesAtEndWithoutImmediateBackToBackRepeat() {
        val qm = QueueManager(Random(11))
        qm.setQueue(listOf("t1", "t2", "t3", "t4"), startIndex = null, shuffle = true)
        qm.cycleRepeatMode() // ALL
        assertEquals(RepeatMode.ALL, qm.state.repeatMode)

        // Advance to the last track
        repeat(3) { qm.advance(automatic = true) }
        val lastTrackBeforeWrap = qm.state.currentEntry!!.trackId

        // Wrap around on Repeat All -> reshuffles and avoids immediate repeat of lastTrackBeforeWrap
        val wrapped = qm.advance(automatic = true)!!
        assertEquals(0, qm.state.currentIndex)
        assertNotEquals(lastTrackBeforeWrap, wrapped.trackId)
    }
}
