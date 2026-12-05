package com.sunmusic.app.core.media

import com.sunmusic.app.core.model.QueueEntry
import com.sunmusic.app.core.model.RepeatMode
import java.util.UUID
import kotlin.random.Random

data class QueueState(
    val entries: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val sourceLabel: String = "LIBRARY"
) {
    val currentEntry: QueueEntry?
        get() = entries.getOrNull(currentIndex)

    val previousEntry: QueueEntry?
        get() = when {
            entries.isEmpty() -> null
            currentIndex > 0 -> entries[currentIndex - 1]
            repeatMode == RepeatMode.ALL && entries.size > 1 -> entries.last()
            else -> null
        }

    val nextEntry: QueueEntry?
        get() = when {
            entries.isEmpty() -> null
            currentIndex + 1 < entries.size -> entries[currentIndex + 1]
            repeatMode == RepeatMode.ALL && entries.size > 1 -> entries.first()
            else -> null
        }

    val upcomingEntries: List<QueueEntry>
        get() = if (currentIndex in entries.indices && currentIndex + 1 < entries.size) {
            entries.subList(currentIndex + 1, entries.size)
        } else {
            emptyList()
        }
}

/**
 * Pure, deterministic playback queue manager preserving stable entry UUIDs so duplicate tracks
 * can coexist and be reordered/removed independently without interrupting the active track.
 */
class QueueManager(
    private val random: Random = Random.Default
) {
    private var unshuffledOrder: List<QueueEntry> = emptyList()
    var state: QueueState = QueueState()
        private set

    val unshuffledTrackIds: List<String>
        get() = unshuffledOrder.ifEmpty { state.entries }.map { it.trackId }

    /**
     * Replaces the queue with [trackIds].
     * - When [shuffle] is `true` and [startIndex] is `null` (Shuffle / Shuffle All buttons),
     *   the entire queue is shuffled so a genuinely random track starts first.
     * - When [shuffle] is `true` and [startIndex] is non-null (user picked a specific track while
     *   shuffle is active), that chosen track plays first and all remaining tracks are shuffled.
     */
    fun setQueue(
        trackIds: List<String>,
        startIndex: Int? = 0,
        sourceLabel: String = "LIBRARY",
        shuffle: Boolean = false
    ): QueueState {
        if (trackIds.isEmpty()) {
            unshuffledOrder = emptyList()
            state = QueueState(sourceLabel = sourceLabel, repeatMode = state.repeatMode)
            return state
        }

        val entries = trackIds.map { QueueEntry(entryId = UUID.randomUUID().toString(), trackId = it) }
        unshuffledOrder = entries

        state = if (shuffle && entries.size > 1) {
            val shuffledEntries = if (startIndex == null) {
                shuffleAvoidingSameOrder(entries)
            } else {
                val clampedStart = startIndex.coerceIn(0, entries.lastIndex)
                val current = entries[clampedStart]
                val rest = entries.filterIndexed { i, _ -> i != clampedStart }
                listOf(current) + shuffleAvoidingSameOrder(rest)
            }
            QueueState(
                entries = shuffledEntries,
                currentIndex = 0,
                shuffleEnabled = true,
                repeatMode = state.repeatMode,
                sourceLabel = sourceLabel
            )
        } else {
            val clampedStart = (startIndex ?: 0).coerceIn(0, entries.lastIndex)
            QueueState(
                entries = entries,
                currentIndex = clampedStart,
                shuffleEnabled = shuffle,
                repeatMode = state.repeatMode,
                sourceLabel = sourceLabel
            )
        }
        return state
    }

    fun restore(
        trackIds: List<String>,
        currentIndex: Int,
        shuffleEnabled: Boolean,
        repeatMode: RepeatMode,
        sourceLabel: String,
        unshuffledTrackIds: List<String> = emptyList()
    ): QueueState {
        if (trackIds.isEmpty()) return state
        val entries = trackIds.map { QueueEntry(entryId = UUID.randomUUID().toString(), trackId = it) }
        unshuffledOrder = if (shuffleEnabled && unshuffledTrackIds.size == entries.size) {
            // Reconstruct unshuffledOrder reusing the exact QueueEntry instances so entryIds match on unshuffle
            val buckets = entries.groupBy { it.trackId }.mapValues { ArrayDeque(it.value) }
            val rebuilt = mutableListOf<QueueEntry>()
            var matchedAll = true
            for (tid in unshuffledTrackIds) {
                val entry = buckets[tid]?.removeFirstOrNull()
                if (entry == null) {
                    matchedAll = false
                    break
                }
                rebuilt += entry
            }
            if (matchedAll && rebuilt.size == entries.size) rebuilt else entries
        } else {
            entries
        }
        state = QueueState(
            entries = entries,
            currentIndex = currentIndex.coerceIn(0, entries.lastIndex),
            shuffleEnabled = shuffleEnabled,
            repeatMode = repeatMode,
            sourceLabel = sourceLabel
        )
        return state
    }

    fun playNext(trackId: String): QueueState {
        val newEntry = QueueEntry(entryId = UUID.randomUUID().toString(), trackId = trackId)
        if (state.entries.isEmpty()) {
            unshuffledOrder = listOf(newEntry)
            state = state.copy(entries = listOf(newEntry), currentIndex = 0)
            return state
        }
        val insertIndex = (state.currentIndex + 1).coerceIn(0, state.entries.size)
        val mutable = state.entries.toMutableList()
        mutable.add(insertIndex, newEntry)

        val currentId = state.currentEntry?.entryId
        val unshuffledMutable = unshuffledOrder.toMutableList()
        val unshuffledCurrentIdx = currentId?.let { id -> unshuffledMutable.indexOfFirst { it.entryId == id } } ?: -1
        if (unshuffledCurrentIdx >= 0) {
            unshuffledMutable.add(unshuffledCurrentIdx + 1, newEntry)
        } else {
            unshuffledMutable.add(newEntry)
        }
        unshuffledOrder = unshuffledMutable

        state = state.copy(entries = mutable)
        return state
    }

    fun addToQueue(trackId: String): QueueState {
        val newEntry = QueueEntry(entryId = UUID.randomUUID().toString(), trackId = trackId)
        if (state.entries.isEmpty()) {
            unshuffledOrder = listOf(newEntry)
            state = state.copy(entries = listOf(newEntry), currentIndex = 0)
            return state
        }
        unshuffledOrder = unshuffledOrder + newEntry
        state = state.copy(entries = state.entries + newEntry)
        return state
    }

    fun removeEntry(entryId: String): QueueState {
        val idx = state.entries.indexOfFirst { it.entryId == entryId }
        if (idx < 0 || idx == state.currentIndex) return state
        val mutable = state.entries.toMutableList()
        mutable.removeAt(idx)
        val adjustedCurrent = if (idx < state.currentIndex) state.currentIndex - 1 else state.currentIndex
        unshuffledOrder = unshuffledOrder.filterNot { it.entryId == entryId }
        state = state.copy(entries = mutable, currentIndex = adjustedCurrent)
        return state
    }

    fun moveUpcoming(fromUpcomingIndex: Int, toUpcomingIndex: Int): QueueState {
        if (fromUpcomingIndex < 0 || toUpcomingIndex < 0 || fromUpcomingIndex == toUpcomingIndex) {
            return state
        }
        if (state.currentIndex !in state.entries.indices) return state
        val base = state.currentIndex + 1
        val fromIdx = base + fromUpcomingIndex
        val toIdx = base + toUpcomingIndex
        if (fromIdx !in state.entries.indices || toIdx !in state.entries.indices) {
            return state
        }
        val mutable = state.entries.toMutableList()
        val item = mutable.removeAt(fromIdx)
        mutable.add(toIdx, item)
        if (!state.shuffleEnabled) {
            unshuffledOrder = mutable.toList()
        }
        state = state.copy(entries = mutable)
        return state
    }

    fun moveUpcomingByEntryId(fromEntryId: String, toEntryId: String): QueueState {
        if (fromEntryId == toEntryId || state.currentIndex !in state.entries.indices) {
            return state
        }
        val base = state.currentIndex + 1
        val fromIdx = state.entries.indexOfFirst { it.entryId == fromEntryId }
        val toIdx = state.entries.indexOfFirst { it.entryId == toEntryId }
        if (fromIdx < base || toIdx < base) return state
        return moveUpcoming(fromIdx - base, toIdx - base)
    }

    fun clearUpcoming(): QueueState {
        if (state.currentIndex !in state.entries.indices) return state
        val kept = state.entries.subList(0, state.currentIndex + 1).toList()
        val keptIds = kept.map { it.entryId }.toSet()
        unshuffledOrder = unshuffledOrder.filter { it.entryId in keptIds }
        state = state.copy(entries = kept)
        return state
    }

    fun jumpToEntry(entryId: String): QueueState {
        val idx = state.entries.indexOfFirst { it.entryId == entryId }
        if (idx in state.entries.indices) {
            state = state.copy(currentIndex = idx)
        }
        return state
    }

    fun toggleShuffle(): QueueState {
        val current = state.currentEntry
        if (current == null) {
            state = state.copy(shuffleEnabled = !state.shuffleEnabled)
            return state
        }
        return if (!state.shuffleEnabled) {
            unshuffledOrder = state.entries
            val others = state.entries.filterNot { it.entryId == current.entryId }
            val shuffledOthers = shuffleAvoidingSameOrder(others)
            state = state.copy(
                entries = listOf(current) + shuffledOthers,
                currentIndex = 0,
                shuffleEnabled = true
            )
            state
        } else {
            val restored = unshuffledOrder.ifEmpty { state.entries }
            val restoredIndex = restored.indexOfFirst { it.entryId == current.entryId }.coerceAtLeast(0)
            state = state.copy(
                entries = restored,
                currentIndex = restoredIndex,
                shuffleEnabled = false
            )
            state
        }
    }

    fun cycleRepeatMode(): QueueState {
        state = state.copy(repeatMode = state.repeatMode.next())
        return state
    }

    /**
     * Advances to the next entry.
     * - When [automatic] is true and RepeatMode is ONE, stays on the current item (caller replays it).
     * - When [automatic] is false (user tapped Next), advances past Repeat One intentionally.
     * - When wrapping at the end on RepeatMode.ALL with shuffle enabled, generates a fresh shuffle
     *   order that avoids repeating the track that just finished back-to-back.
     */
    fun advance(automatic: Boolean): QueueEntry? {
        if (state.entries.isEmpty()) return null
        if (automatic && state.repeatMode == RepeatMode.ONE) {
            return state.currentEntry
        }
        val nextIdx = state.currentIndex + 1
        return when {
            nextIdx < state.entries.size -> {
                state = state.copy(currentIndex = nextIdx)
                state.currentEntry
            }
            state.repeatMode == RepeatMode.ALL -> {
                if (state.shuffleEnabled && state.entries.size > 1) {
                    val lastTrackId = state.currentEntry?.trackId
                    val reshuffled = shuffleAvoidingSameOrder(state.entries, avoidFirstTrackId = lastTrackId)
                    state = state.copy(entries = reshuffled, currentIndex = 0)
                } else {
                    state = state.copy(currentIndex = 0)
                }
                state.currentEntry
            }
            else -> null
        }
    }

    fun previous(): QueueEntry? {
        if (state.entries.isEmpty()) return null
        val prevIdx = state.currentIndex - 1
        return when {
            prevIdx >= 0 -> {
                state = state.copy(currentIndex = prevIdx)
                state.currentEntry
            }
            state.repeatMode == RepeatMode.ALL -> {
                state = state.copy(currentIndex = state.entries.lastIndex)
                state.currentEntry
            }
            else -> state.currentEntry
        }
    }

    private fun shuffleAvoidingSameOrder(
        list: List<QueueEntry>,
        avoidFirstTrackId: String? = null
    ): List<QueueEntry> {
        if (list.size <= 1) return list
        val hasDistinctFirstCandidate = avoidFirstTrackId != null && list.any { it.trackId != avoidFirstTrackId }
        // For a 2-track queue under RepeatMode.ALL + shuffle, avoiding an immediate back-to-back
        // repeat of the track that just ended takes precedence over avoiding the previous order.
        val mustAvoidSameOrder = !(list.size == 2 && hasDistinctFirstCandidate)
        var candidate = list.shuffled(random)
        var attempts = 0
        while (attempts < 8 && (
                (mustAvoidSameOrder && isSameOrder(candidate, list)) ||
                    (hasDistinctFirstCandidate && candidate.first().trackId == avoidFirstTrackId)
                )
        ) {
            candidate = list.shuffled(random)
            attempts++
        }
        if (hasDistinctFirstCandidate && candidate.first().trackId == avoidFirstTrackId) {
            val swapIdx = candidate.indexOfFirst { it.trackId != avoidFirstTrackId }
            if (swapIdx > 0) {
                val mutable = candidate.toMutableList()
                val tmp = mutable[0]
                mutable[0] = mutable[swapIdx]
                mutable[swapIdx] = tmp
                candidate = mutable
            }
        }
        if (mustAvoidSameOrder && isSameOrder(candidate, list) && candidate.size >= 2) {
            val mutable = candidate.toMutableList()
            val swapA = if (hasDistinctFirstCandidate && mutable.size >= 3) 1 else 0
            val lastIdx = mutable.lastIndex
            val tmp = mutable[swapA]
            mutable[swapA] = mutable[lastIdx]
            mutable[lastIdx] = tmp
            candidate = mutable
        }
        return candidate
    }

    private fun isSameOrder(a: List<QueueEntry>, b: List<QueueEntry>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i].entryId != b[i].entryId) return false
        }
        return true
    }
}
