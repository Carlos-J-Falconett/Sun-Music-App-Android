package com.sunmusic.app.ui.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sunmusic.app.core.media.PlaybackProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest

private fun computePositionMs(
    progress: PlaybackProgress,
    expectedEntryId: String?
): Long {
    if (expectedEntryId != null && progress.entryId != null && progress.entryId != expectedEntryId) {
        return 0L
    }
    return progress.positionAt(SystemClock.elapsedRealtime())
}

/**
 * Live playback position extrapolated from the latest [PlaybackProgress] sample.
 *
 * [everyFrame] ticks at display refresh rate (disc spin, progress ring); otherwise ~4x per second
 * (time labels, lyrics). Read the returned state inside draw / graphicsLayer lambdas where possible
 * so only drawing is invalidated, not composition. With [active] false the value is sampled once and
 * then held (e.g. while the consumer is hidden), so nothing ticks in the background.
 */
@Composable
fun rememberLivePositionMs(
    progress: PlaybackProgress,
    everyFrame: Boolean = false,
    active: Boolean = true
): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val position = remember {
        mutableLongStateOf(progress.positionAt(SystemClock.elapsedRealtime()))
    }
    remember(progress, active) {
        position.longValue = progress.positionAt(SystemClock.elapsedRealtime())
        Unit
    }
    LaunchedEffect(progress, everyFrame, active, lifecycleOwner) {
        position.longValue = progress.positionAt(SystemClock.elapsedRealtime())
        if (!progress.isPlaying || !active) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            position.longValue = progress.positionAt(SystemClock.elapsedRealtime())
            while (true) {
                if (everyFrame) withFrameMillis { } else delay(250L)
                position.longValue = progress.positionAt(SystemClock.elapsedRealtime())
            }
        }
    }
    return position
}

/**
 * Flow-backed variant of [rememberLivePositionMs] that collects [progressFlow] inside
 * `repeatOnLifecycle(STARTED)` so callers do not recompose on periodic progress samples.
 * When [expectedEntryId] does not match a non-null [PlaybackProgress.entryId], the reported
 * position resets to `0L` until the new entry's progress arrives.
 */
@Composable
fun rememberLivePositionMs(
    progressFlow: StateFlow<PlaybackProgress>,
    expectedEntryId: String? = null,
    everyFrame: Boolean = false,
    active: Boolean = true
): State<Long> {
    val lifecycleOwner = LocalLifecycleOwner.current
    val position = remember(progressFlow) {
        mutableLongStateOf(computePositionMs(progressFlow.value, expectedEntryId))
    }
    remember(progressFlow, expectedEntryId, active) {
        position.longValue = computePositionMs(progressFlow.value, expectedEntryId)
        Unit
    }
    LaunchedEffect(progressFlow, expectedEntryId, everyFrame, active, lifecycleOwner) {
        position.longValue = computePositionMs(progressFlow.value, expectedEntryId)
        if (!active) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            progressFlow.collectLatest { progress ->
                position.longValue = computePositionMs(progress, expectedEntryId)
                val entryMatches = expectedEntryId == null ||
                    progress.entryId == null ||
                    progress.entryId == expectedEntryId
                if (!progress.isPlaying || !entryMatches) return@collectLatest
                while (true) {
                    if (everyFrame) withFrameMillis { } else delay(250L)
                    position.longValue = computePositionMs(progress, expectedEntryId)
                }
            }
        }
    }
    return position
}
