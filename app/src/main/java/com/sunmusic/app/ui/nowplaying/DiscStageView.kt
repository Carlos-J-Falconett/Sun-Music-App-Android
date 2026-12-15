package com.sunmusic.app.ui.nowplaying

import android.os.SystemClock
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.Job
import androidx.compose.runtime.derivedStateOf
import com.sunmusic.app.core.model.ArtworkColorMode
import com.sunmusic.app.core.model.VisualizerStyle
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.ui.components.DiscLoader
import com.sunmusic.app.ui.components.LoaderEntrance
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.media.PlaybackProgress
import com.sunmusic.app.core.media.PlaybackUiState
import com.sunmusic.app.core.media.SunAudioSpectrumBus
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.components.rememberLivePositionMs
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.constellation.softTextBacking
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

private enum class DiscGestureMode {
    UNDECIDED,
    SWIPE,
    SCRUB,
    // Disc held still then turned: clockwise moves forward through the song, counter-clockwise back
    SPIN
}

/** How long the disc has to be held still before turning it moves through the song. */
private const val DiscGrabHoldMs = 280L

/** Song time per degree of turn: the same 9 s a revolution the disc spins at while playing, so it stays under the finger. */
private const val SpinMsPerDegree = 9000f / 360f

/** A grab of the disc that may outlive the gesture while a flung spin slows down. */
private class DiscSpinSession {
    var flingJob: Job? = null
    // Playback was running when the disc was grabbed and resumes once it's let go
    var resumeAfter = false
}

private data class DiscTransform(
    val offset: Offset,
    val scale: Float,
    val alpha: Float,
    val zIndex: Float,
    val spinOffsetDegrees: Float = 0f,
    val veilAlpha: Float = 0f,
    val labelAlpha: Float = 0f
)

@Composable
fun DiscStageView(
    playbackState: PlaybackUiState,
    progress: PlaybackProgress,
    artworkCache: ArtworkCache,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onSeekToMs: (Long) -> Unit = {},
    // Wide stages keep animating behind the panel. Covered stages cannot receive disc gestures.
    isObscured: Boolean = false,
    // Wide screens: previous / next sit level with the spindle either side of it (labels below)
    // instead of tucked up behind its shoulders
    horizontalRow: Boolean = false
) {
    val colors = LocalSunColors.current
    val settings = LocalAppSettings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val track = playbackState.currentTrack
    val prevTrack = playbackState.previousTrack
    val nextTrack = playbackState.nextTrack

    // Position-driven rotation so pause/resume/seek stay synchronized. The live position is read only
    // inside graphicsLayer / Canvas draw lambdas, so spinning never recomposes the stage.
    val spinEnabled = settings.discSpinningEnabled && !settings.reducedMotion
    val animateStage = horizontalRow || !isObscured
    val livePosition = rememberLivePositionMs(progress, everyFrame = true, active = animateStage)
    // While the disc is held and turned, the position under the finger (ahead of the throttled seeks)
    var spinPreviewMs by remember { mutableStateOf<Long?>(null) }
    var spinDirection by remember { mutableIntStateOf(0) }
    val spinSession = remember { DiscSpinSession() }
    val isPlayingNow by rememberUpdatedState(playbackState.isPlaying)
    val progressNow by rememberUpdatedState(progress)
    val haptics = LocalHapticFeedback.current
    val lastRestingSpin = remember { FloatArray(1) }
    val discRotationProvider: () -> Float = {
        val position = spinPreviewMs ?: livePosition.value
        if (spinEnabled) ((position % 9000L) / 9000f) * 360f else 0f
    }
    val progressFractionProvider: () -> Float = {
        val dur = progress.durationMs
        val position = spinPreviewMs ?: livePosition.value
        if (dur > 0L) (position.toFloat() / dur).coerceIn(0f, 1f) else 0f
    }

    val visualizerActive = settings.visualizerEnabled && animateStage
    val matchVisualizer = settings.visualizerEnabled &&
        settings.visualizerColorMode == ArtworkColorMode.COVER_ART
    val matchTimeBar = settings.nowPlayingTimeBarColorMode == ArtworkColorMode.COVER_ART
    val coverAccent = if ((matchVisualizer || matchTimeBar) && track != null) rememberCoverAccent(track, artworkCache) else null
    // Solar Flares in cover colours is based on the cover's most common colour
    val coverDuo = if (matchVisualizer && settings.visualizerStyle == VisualizerStyle.SOLAR_FLARE && track != null) {
        rememberCoverDuoTone(track, artworkCache)
    } else null

    // Smooth expansion of audio-reactive solar flames while playing vs resting ember ring when paused
    val flameExpansion by animateFloatAsState(
        targetValue = if (playbackState.isPlaying && visualizerActive) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessLow),
        label = "flameExpansion"
    )

    // Display-refresh-rate (60-120fps) real-time audio spectrum reader fed by SunSpectrumAudioProcessor.
    // Stored as State<Int> and read ONLY inside Canvas draw scope so layout/artwork never recomposes per frame!
    val liveLevels = remember { FloatArray(64) }
    var liveBass by remember { mutableFloatStateOf(0f) }
    var animClockSec by remember { mutableFloatStateOf(0f) }
    val visualizerFrameTickState = remember { mutableIntStateOf(0) }

    LaunchedEffect(playbackState.isPlaying, visualizerActive) {
        if (!visualizerActive) {
            liveLevels.fill(0f)
            liveBass = 0f
            visualizerFrameTickState.intValue++
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            var anyEnergy = false
            withFrameNanos { frameNanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = frameNanos
                if (playbackState.isPlaying) {
                    animClockSec += dt
                }

                val snap = if (playbackState.isPlaying) SunAudioSpectrumBus.readAlignedSnapshot() else null

                // Frame-rate independent attack/release envelope
                val attackRate = 1f - kotlin.math.exp(-dt * 34f)
                val releaseRate = 1f - kotlin.math.exp(-dt * 11f)

                if (snap != null) {
                    val src = snap.levels
                    for (i in liveLevels.indices) {
                        val target = src.getOrElse(i) { 0f }
                        val prev = liveLevels[i]
                        val rate = if (target > prev) attackRate else releaseRate
                        val next = (prev + (target - prev) * rate).coerceIn(0f, 1f)
                        liveLevels[i] = next
                        if (next > 0.004f) anyEnergy = true
                    }
                    val bassRate = if (snap.bass > liveBass) attackRate else releaseRate
                    liveBass = (liveBass + (snap.bass - liveBass) * bassRate).coerceIn(0f, 1f)
                } else {
                    val decay = kotlin.math.exp(-dt * 9.5f)
                    for (i in liveLevels.indices) {
                        val next = liveLevels[i] * decay
                        liveLevels[i] = if (next < 0.003f) 0f else next
                        if (liveLevels[i] > 0f) anyEnergy = true
                    }
                    liveBass = if (liveBass * decay < 0.003f) 0f else liveBass * decay
                }

                visualizerFrameTickState.intValue++
                if (!playbackState.isPlaying && !anyEnergy && flameExpansion <= 0.01f) {
                    lastNanos = 0L
                }
            }
            if (!playbackState.isPlaying && !anyEnergy && liveBass <= 0.001f && flameExpansion <= 0.01f) {
                break
            }
        }
    }

    // Queue conveyor: every queue entry has a fixed place in a row of discs (history to the left,
    // upcoming to the right) and [queueScroll] is the fractional queue position shown on the spindle.
    // Skips, queue jumps and finger drags all just move queueScroll, so each disc visibly travels from
    // its queue slot to the next one instead of cross-fading between three fixed discs.
    val queue = playbackState.queueTracks
    val currentIndex = playbackState.currentQueueIndex
    val queueScroll = remember { Animatable(currentIndex.coerceAtLeast(0).toFloat()) }
    // Queue position / entry the stage last settled on: the reference for drags and transitions
    var settledIndex by remember { mutableIntStateOf(currentIndex) }
    var settledEntryId by remember { mutableStateOf(playbackState.currentEntryId) }
    // Rotation each disc keeps after leaving the spindle, so it never snaps back to 0°
    val restingSpinByEntry = remember { mutableMapOf<String, Float>() }
    // A fresh queue (new album / playlist started) drops its first disc onto the spindle instead
    val dropIn = remember { Animatable(1f) }
    var isDragging by remember { mutableStateOf(false) }

    // Brief center-hub icon flash on tap (play/pause) or skip
    var hubFeedbackIcon by remember { mutableStateOf<ImageVector?>(null) }
    var hubFeedbackNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(hubFeedbackNonce) {
        if (hubFeedbackIcon != null) {
            delay(420L)
            hubFeedbackIcon = null
        }
    }

    fun flashHub(icon: ImageVector) {
        hubFeedbackIcon = icon
        hubFeedbackNonce++
    }

    var flashedNonce by remember { mutableIntStateOf(playbackState.trackTransitionNonce) }
    LaunchedEffect(playbackState.trackTransitionNonce) {
        val dir = playbackState.trackTransitionDirection
        if (playbackState.trackTransitionNonce != flashedNonce && dir != 0) {
            flashHub(if (dir > 0) Icons.Rounded.SkipNext else Icons.Rounded.SkipPrevious)
        }
        flashedNonce = playbackState.trackTransitionNonce
    }

    LaunchedEffect(playbackState.currentEntryId, queue) {
        val newEntryId = playbackState.currentEntryId
        val newIndex = currentIndex
        if (newIndex < 0 || newEntryId == settledEntryId) {
            // Same disc on the spindle; only the queue around it changed (added, removed, shuffled)
            settledIndex = newIndex
            settledEntryId = newEntryId
            if (newIndex >= 0 && !isDragging) queueScroll.snapTo(newIndex.toFloat())
            return@LaunchedEffect
        }
        val oldIndex = queue.indexOfFirst { it.first.entryId == settledEntryId }
        val dragOffset = (queueScroll.value - settledIndex).coerceIn(-1f, 1f)
        settledEntryId?.let { restingSpinByEntry[it] = lastRestingSpin[0] }
        settledIndex = newIndex
        settledEntryId = newEntryId
        if (settings.reducedMotion) {
            queueScroll.snapTo(newIndex.toFloat())
            return@LaunchedEffect
        }
        if (oldIndex < 0) {
            restingSpinByEntry.clear()
            queueScroll.snapTo(newIndex.toFloat())
            dropIn.snapTo(0f)
            dropIn.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 260f))
            return@LaunchedEffect
        }
        val dir = playbackState.trackTransitionDirection
        var start = oldIndex + dragOffset
        val delta = newIndex - oldIndex
        // Repeat-all wrap (last -> first): slide one place in the skip direction, don't rewind the queue
        if (dir != 0 && delta != 0 && sign(delta.toFloat()).toInt() != dir) start = (newIndex - dir).toFloat()
        // Long jumps (tapping a song far down the queue) roll through at most 5 places
        if (abs(newIndex - start) > 5f) start = newIndex - 5f * sign(newIndex - start)
        queueScroll.snapTo(start)
        val distance = abs(newIndex - start)
        queueScroll.animateTo(
            targetValue = newIndex.toFloat(),
            animationSpec = if (distance <= 1.05f) {
                spring(dampingRatio = 0.80f, stiffness = 175f)
            } else {
                tween(durationMillis = (320 + 110 * distance).toInt().coerceAtMost(900), easing = FastOutSlowInEasing)
            }
        )
    }

    // Resolve the frame a new state arrives on synchronously, so discs never jump for a frame before
    // the effect above takes over.
    val entryChanged = playbackState.currentEntryId != settledEntryId
    val pendingFreshQueue = entryChanged && currentIndex >= 0 &&
        queue.none { it.first.entryId == settledEntryId }
    val scrollPos = when {
        pendingFreshQueue -> currentIndex.toFloat()
        !entryChanged && currentIndex >= 0 && currentIndex != settledIndex ->
            queueScroll.value + (currentIndex - settledIndex)
        else -> queueScroll.value
    }
    val dropInValue = if (pendingFreshQueue && !settings.reducedMotion) 0f else dropIn.value
    val isConveyorResting = !isDragging && !queueScroll.isRunning && !entryChanged &&
        abs(scrollPos - currentIndex) < 0.001f
    val motionDirection = when {
        queueScroll.isRunning -> sign(queueScroll.targetValue - queueScroll.value)
        else -> 0f
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        // Leave generous breathing room so tall expressive candle-flame peaks never clip
        // Solar Flares reach further out so the music's peaks can stand tall.
        val maxFlameReach = if (settings.visualizerEnabled && settings.visualizerStyle == VisualizerStyle.SOLAR_FLARE) 58.dp else 44.dp
        val ringGap = 10.dp
        // Short stages (landscape cover screen, split-screen) may shrink the disc below the portrait
        // minimum so the ring and flames never clip off the bottom of the window.
        val maxHeroByWidth = (maxWidth - (ringGap + maxFlameReach) * 2).coerceAtLeast(120.dp)
        val maxHeroByHeight = minOf(maxHeight * 0.65f, maxHeight - 90.dp).coerceAtLeast(120.dp)
        val backDiscRatio = if (horizontalRow) 0.48f else 0.62f
        val flameMargin = (ringGap + maxFlameReach) * 2
        val activeDiscSize = if (horizontalRow) {
            val previousRowDiameter = (maxWidth / 2.06f).coerceIn(150.dp, 420.dp)
            // Grow the main disc by up to 75%, keeping the entire visualizer inside the stage.
            minOf(previousRowDiameter * 1.75f, maxWidth - flameMargin, maxHeight - flameMargin - 8.dp)
                .coerceAtLeast(120.dp)
        } else {
            minOf(maxHeroByWidth, maxHeroByHeight).coerceIn(120.dp, 274.dp)
        }
        val labelWidth = minOf(164.dp, maxWidth / 2f)
        // The lower corners can use the space beneath the side rails.
        val maxLabelOffset = with(density) { ((maxWidth - labelWidth) / 2 + 48.dp).toPx() }
        val wideLabelY = with(density) {
            minOf(activeDiscSize / 2 + 40.dp, maxHeight / 2 - 26.dp).toPx()
        }
        val stageHeight = maxHeight
        val ringDiameter = activeDiscSize + ringGap * 2
        val flameStageSize = ringDiameter + maxFlameReach * 2

        val activeDiscPx = with(density) { activeDiscSize.toPx() }
        val ringRadiusPx = with(density) { (ringDiameter / 2f).toPx() }
        val heroCenterOffsetYPx = if (horizontalRow) 0f else activeDiscPx * 0.095f
        val forwardArcDipPx = with(density) { 22.dp.toPx() }
        val retreatArcLiftPx = with(density) { -20.dp.toPx() }

        // Conveyor slots relative to stage center (in px): spindle, the neighbours either side
        // (previous / next in the queue) and the far slots discs enter and leave through
        val centerSlot = Offset(0f, heroCenterOffsetYPx)
        val neighbourX = if (horizontalRow) {
            // Let the side discs extend behind the rails.
            (((maxWidth - activeDiscSize * backDiscRatio) / 2f + 48.dp) / activeDiscSize).coerceAtMost(1.10f)
        } else {
            0.46f
        }
        val neighbourLift = if (horizontalRow) 0f else 0.36f
        val farX = if (horizontalRow) 1.3f else 1.12f
        val farLift = if (horizontalRow) 0f else 0.52f
        val prevSlot = Offset(-activeDiscPx * neighbourX, heroCenterOffsetYPx - activeDiscPx * neighbourLift)
        val nextSlot = Offset(+activeDiscPx * neighbourX, heroCenterOffsetYPx - activeDiscPx * neighbourLift)
        val farLeftSlot = Offset(-activeDiscPx * farX, heroCenterOffsetYPx - activeDiscPx * farLift)
        val farRightSlot = Offset(+activeDiscPx * farX, heroCenterOffsetYPx - activeDiscPx * farLift)

        fun lerpFloat(a: Float, b: Float, f: Float): Float = a + (b - a) * f

        fun arcLerpOffset(a: Offset, b: Offset, f: Float, arcDipY: Float = 0f): Offset {
            val arc = sin(PI * f.coerceIn(0f, 1f)).toFloat() * arcDipY
            return Offset(
                x = a.x + (b.x - a.x) * f,
                y = a.y + (b.y - a.y) * f + arc
            )
        }

        // Transform of a disc sitting [f] queue places from the spindle (negative = already played).
        // Discs heading for the spindle dip forward under the ring; discs leaving it lift back.
        fun conveyorTransform(f: Float): DiscTransform {
            val a = abs(f)
            val towardSpindle = motionDirection != 0f && sign(f) == motionDirection
            val offset = if (a <= 1f) {
                val arc = when {
                    motionDirection == 0f -> 0f
                    towardSpindle -> forwardArcDipPx
                    else -> retreatArcLiftPx
                }
                arcLerpOffset(centerSlot, if (f >= 0f) nextSlot else prevSlot, a, arc)
            } else {
                arcLerpOffset(
                    if (f > 0f) nextSlot else prevSlot,
                    if (f > 0f) farRightSlot else farLeftSlot,
                    (a - 1f).coerceAtMost(1f)
                )
            }
            val far = (a - 1f).coerceIn(0f, 1f)
            return DiscTransform(
                offset = offset,
                scale = if (a <= 1f) lerpFloat(1f, backDiscRatio, a) else lerpFloat(backDiscRatio, 0.36f, far),
                alpha = if (a <= 1f) lerpFloat(1f, 0.84f, a) else lerpFloat(0.84f, 0f, far),
                // In front of the ring (z 2.5) only while close to the spindle
                zIndex = 3.4f - a,
                // Rolling: a disc travelling left turns counter-clockwise
                spinOffsetDegrees = f * 60f,
                veilAlpha = lerpFloat(0f, 0.16f, a.coerceAtMost(1f)),
                labelAlpha = (1f - abs(a - 1f) / 0.4f).coerceIn(0f, 1f)
            )
        }

        // Subtle ring breathing dip while a disc travels across the spindle
        val travelFraction = scrollPos - kotlin.math.floor(scrollPos)
        val ringSwapScale = 1f - 0.045f * sin(PI * travelFraction).toFloat()

        // Full-stage gesture handler:
        // - Touch starting near circular ring -> scrub track
        // - Horizontal swipe anywhere on stage -> drag the disc row along the queue & commit a skip
        // - Tap on center disc -> play/pause + hub flash
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    if (isObscured) return@semantics
                    contentDescription = if (track != null) {
                        "Active disc: ${track.title} by ${track.artist}. Tap disc to ${if (playbackState.isPlaying) "pause" else "play"}, swipe left or right to change discs, drag ring to scrub, hold and turn the disc to move through the song."
                    } else {
                        "Active disc"
                    }
                    customActions = listOf(
                        CustomAccessibilityAction("Play or pause") { onTogglePlayPause(); true },
                        CustomAccessibilityAction("Next track") { onSkipNext(); true },
                        CustomAccessibilityAction("Previous track") { onSkipPrevious(); true }
                    )
                }
                .pointerInput(
                    track?.id,
                    prevTrack?.id,
                    nextTrack?.id,
                    activeDiscPx,
                    ringRadiusPx,
                    settings.reducedMotion,
                    isObscured
                ) {
                    if (isObscured) return@pointerInput
                    val heroCenter = Offset(size.width / 2f, size.height / 2f + heroCenterOffsetYPx)
                    val ringBandHalfWidthPx = 28.dp.toPx()
                    val swipeCommitPx = 48.dp.toPx()
                    val fullSwipeSpanPx = (activeDiscPx * 0.95f).coerceAtLeast(180f)
                    // Angles too close to the spindle are noise
                    val minSpinRadiusPx = 22.dp.toPx()
                    var lastSeekAt = 0L

                    fun seekSpin(positionMs: Long, force: Boolean = false) {
                        spinPreviewMs = positionMs
                        val now = SystemClock.uptimeMillis()
                        if (force || now - lastSeekAt >= 32L) {
                            onSeekToMs(positionMs)
                            lastSeekAt = now
                        }
                    }

                    fun endSpin() {
                        spinPreviewMs?.let { seekSpin(it, force = true) }
                        spinPreviewMs = null
                        spinDirection = 0
                        spinSession.flingJob = null
                        if (spinSession.resumeAfter) {
                            spinSession.resumeAfter = false
                            onTogglePlayPause()
                        }
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        val downRadius = hypot(startPos.x - heroCenter.x, startPos.y - heroCenter.y)
                        val startedOnRing = abs(downRadius - ringRadiusPx) <= ringBandHalfWidthPx
                        val startedInsideHero = downRadius <= (activeDiscPx / 2f)

                        var totalDx = 0f
                        var totalDy = 0f
                        var mode = if (startedOnRing) DiscGestureMode.SCRUB else DiscGestureMode.UNDECIDED

                        // Holding the disc still for a moment grabs it, like stopping a record with a finger
                        val durationMs = progressNow.durationMs
                        if (mode == DiscGestureMode.UNDECIDED && startedInsideHero && durationMs > 0L) {
                            var releasedEarly: PointerInputChange? = null
                            val held = withTimeoutOrNull(DiscGrabHoldMs) {
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull() ?: break
                                    if (!change.pressed) {
                                        releasedEarly = change
                                        break
                                    }
                                    val delta = change.positionChange()
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (hypot(totalDx, totalDy) > 16f) break
                                }
                            } == null
                            releasedEarly?.let { up ->
                                if (hypot(totalDx, totalDy) < 22f && !up.isConsumed) {
                                    flashHub(if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow)
                                    onTogglePlayPause()
                                }
                                return@awaitEachGesture
                            }
                            if (held) {
                                mode = DiscGestureMode.SPIN
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val flinging = spinSession.flingJob?.isActive == true
                                spinSession.flingJob?.cancel()
                                spinSession.flingJob = null
                                // Grabbing a disc that's still coasting keeps the earlier grab's resume
                                if (!flinging) {
                                    spinSession.resumeAfter = isPlayingNow
                                    if (isPlayingNow) onTogglePlayPause()
                                }
                                if (spinPreviewMs == null) spinPreviewMs = progressNow.positionAt(SystemClock.elapsedRealtime())
                            }
                        }
                        val spinBaseMs = spinPreviewMs ?: 0L
                        var spinDegrees = 0f
                        var lastAngle = Float.NaN
                        var lastSpinAt = 0L
                        var spinVelocity = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                when (mode) {
                                    DiscGestureMode.UNDECIDED -> {
                                        if (hypot(totalDx, totalDy) < 22f && startedInsideHero && !change.isConsumed) {
                                            flashHub(if (isPlayingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow)
                                            onTogglePlayPause()
                                        }
                                    }
                                    DiscGestureMode.SWIPE -> {
                                        isDragging = false
                                        val commitForward = totalDx < -swipeCommitPx && nextTrack != null
                                        val commitBackward = totalDx > swipeCommitPx && prevTrack != null
                                        when {
                                            // The row keeps its dragged position; the skip continues from there
                                            commitForward -> onSkipNext()
                                            commitBackward -> onSkipPrevious()
                                            else -> scope.launch {
                                                queueScroll.animateTo(
                                                    targetValue = settledIndex.toFloat(),
                                                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 380f)
                                                )
                                            }
                                        }
                                    }
                                    DiscGestureMode.SCRUB -> Unit
                                    DiscGestureMode.SPIN -> {
                                        val coasting = abs(spinVelocity) > 120f && change.uptimeMillis - lastSpinAt < 90L
                                        if (coasting && !settings.reducedMotion) {
                                            // A flick keeps the disc turning, slowing to a stop
                                            val startDegrees = spinDegrees
                                            spinSession.flingJob = scope.launch {
                                                animateDecay(startDegrees, spinVelocity, FloatExponentialDecaySpec(frictionMultiplier = 0.6f)) { value, _ ->
                                                    seekSpin((spinBaseMs + value * SpinMsPerDegree).toLong().coerceIn(0L, durationMs))
                                                }
                                                endSpin()
                                            }
                                        } else {
                                            endSpin()
                                        }
                                    }
                                }
                                break
                            }

                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y
                            val dist = hypot(totalDx, totalDy)

                            if (mode == DiscGestureMode.UNDECIDED && dist > 16f) {
                                mode = if (abs(totalDx) > abs(totalDy) * 1.12f) {
                                    DiscGestureMode.SWIPE
                                } else if (startedOnRing) {
                                    DiscGestureMode.SCRUB
                                } else {
                                    DiscGestureMode.UNDECIDED
                                }
                            }

                            if (mode == DiscGestureMode.SPIN) {
                                change.consume()
                                val dx = change.position.x - heroCenter.x
                                val dy = change.position.y - heroCenter.y
                                if (hypot(dx, dy) < minSpinRadiusPx) {
                                    // Re-anchor once the finger leaves the spindle instead of jumping
                                    lastAngle = Float.NaN
                                } else {
                                    val angle = atan2(dy, dx)
                                    if (!lastAngle.isNaN()) {
                                        var step = angle - lastAngle
                                        if (step > PI) step -= (2 * PI).toFloat()
                                        if (step < -PI) step += (2 * PI).toFloat()
                                        val stepDegrees = Math.toDegrees(step.toDouble()).toFloat()
                                        spinDegrees += stepDegrees
                                        val dt = (change.uptimeMillis - lastSpinAt).coerceAtLeast(1L)
                                        spinVelocity = spinVelocity * 0.6f + (stepDegrees / dt * 1000f) * 0.4f
                                        if (stepDegrees != 0f) spinDirection = sign(stepDegrees).toInt()
                                        val target = (spinBaseMs + spinDegrees * SpinMsPerDegree).toLong().coerceIn(0L, durationMs)
                                        // A soft tick every 5 seconds of song
                                        if (target / 5000L != (spinPreviewMs ?: target) / 5000L) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        seekSpin(target)
                                    }
                                    lastAngle = angle
                                    lastSpinAt = change.uptimeMillis
                                }
                            } else if (mode == DiscGestureMode.SCRUB) {
                                change.consume()
                                val angleRad = atan2(
                                    (change.position.y - heroCenter.y).toDouble(),
                                    (change.position.x - heroCenter.x).toDouble()
                                )
                                var normalized = ((angleRad + PI / 2.0) / (2.0 * PI)).toFloat()
                                if (normalized < 0f) normalized += 1f
                                onSeekFraction(normalized.coerceIn(0f, 1f))
                            } else if (mode == DiscGestureMode.SWIPE) {
                                change.consume()
                                if (!settings.reducedMotion && settledIndex >= 0) {
                                    isDragging = true
                                    val rawProgress = (-totalDx / fullSwipeSpanPx)
                                    val hasTarget = (rawProgress > 0f && nextTrack != null) ||
                                        (rawProgress < 0f && prevTrack != null)
                                    val damped = if (hasTarget) {
                                        rawProgress.coerceIn(-0.6f, 0.6f)
                                    } else {
                                        // Gentle rubber-band feedback at start/end of queue
                                        (rawProgress * 0.22f).coerceIn(-0.10f, 0.10f)
                                    }
                                    scope.launch { queueScroll.snapTo(settledIndex + damped) }
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // 1. The disc row: every queue entry within two places of the spindle
            if (queue.isNotEmpty()) {
                val firstVisible = (kotlin.math.floor(scrollPos).toInt() - 2).coerceAtLeast(0)
                val lastVisible = (kotlin.math.ceil(scrollPos).toInt() + 2).coerceAtMost(queue.lastIndex)
                for (i in firstVisible..lastVisible) {
                    val (entry, discTrack) = queue[i]
                    val f = i - scrollPos
                    if (abs(f) >= 2f) continue
                    val isCurrent = i == currentIndex
                    val base = conveyorTransform(f)
                    val dropScale = if (isCurrent) lerpFloat(0.82f, 1f, dropInValue) else 1f
                    val transform = base.copy(
                        scale = base.scale * dropScale,
                        alpha = base.alpha * dropInValue,
                        labelAlpha = base.labelAlpha * dropInValue
                    )
                    key(entry.entryId) {
                        Box(
                            modifier = Modifier
                                .zIndex(transform.zIndex)
                                .offset { IntOffset(transform.offset.x.roundToInt(), transform.offset.y.roundToInt()) }
                                .scale(transform.scale)
                                .discAlpha(transform.alpha)
                                .let { m ->
                                    // Neighbouring discs are tap targets (no rectangular ripple on a round disc)
                                    if (!isObscured && abs(f) in 0.5f..1.5f) {
                                        m.clickable(interactionSource = null, indication = null) {
                                            if (f > 0f) onSkipNext() else onSkipPrevious()
                                        }
                                    } else m
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            val rollDegrees = transform.spinOffsetDegrees
                            val restingSpin = restingSpinByEntry[entry.entryId]
                                ?: if (entry.entryId == settledEntryId) lastRestingSpin[0] else 0f
                            CdDiscGraphic(
                                seed = "${discTrack.artist} ${discTrack.album}",
                                artworkKey = discTrack.artworkKey,
                                artworkCache = artworkCache,
                                size = activeDiscSize,
                                rotationProvider = if (isCurrent) {
                                    {
                                        val spin = discRotationProvider()
                                        if (isConveyorResting) lastRestingSpin[0] = spin
                                        spin + rollDegrees
                                    }
                                } else {
                                    { restingSpin + rollDegrees }
                                },
                                alpha = if (isCurrent && abs(f) < 0.5f) 1f else 0.88f
                            )
                            if (transform.veilAlpha > 0.005f) {
                                Box(
                                    modifier = Modifier
                                        .size(activeDiscSize)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = transform.veilAlpha))
                                )
                            }
                            if (!horizontalRow && transform.labelAlpha > 0.02f) {
                                DiscSlotPillBadge(
                                    text = "${if (f < 0f) "PREV" else "NEXT"} · ${discTrack.title.uppercase()}",
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 28.dp)
                                        .alpha(transform.labelAlpha)
                                )
                            }
                        }
                        if (horizontalRow && transform.labelAlpha > 0.02f) {
                            DiscSlotPillBadge(
                                text = "${if (f < 0f) "PREV" else "NEXT"} · ${discTrack.title.uppercase()}",
                                wide = true,
                                modifier = Modifier
                                    .zIndex(3.8f)
                                    .offset {
                                        IntOffset(
                                            transform.offset.x.coerceIn(-maxLabelOffset, maxLabelOffset).roundToInt(),
                                            wideLabelY.roundToInt()
                                        )
                                    }
                                    .widthIn(max = labelWidth)
                                    .alpha(transform.labelAlpha)
                            )
                        }
                    }
                }
            }

            // 2. Real-Time Audio-Reactive Solar Flame Visualizer + Progress Ring + Scrub Thumb
            Box(
                modifier = Modifier
                    .zIndex(2.5f)
                    .offset { IntOffset(centerSlot.x.roundToInt(), centerSlot.y.roundToInt()) }
                    .requiredSize(flameStageSize)
                    .scale(ringSwapScale),
                contentAlignment = Alignment.Center
            ) {
                CircularVisualizerCanvas(
                    progressProvider = progressFractionProvider,
                    visualizerLevels = liveLevels,
                    visualizerStyle = settings.visualizerStyle.takeIf { settings.visualizerEnabled },
                    bassEnergyProvider = { liveBass },
                    frameTickProvider = { visualizerFrameTickState.intValue },
                    flameExpansion = flameExpansion,
                    animClockSecProvider = { animClockSec },
                    reducedMotion = settings.reducedMotion,
                    ringDiameter = ringDiameter,
                    accentColor = colors.accent,
                    coverAccent = if (matchVisualizer) coverAccent else null,
                    coverDuo = coverDuo,
                    progressColor = if (matchTimeBar) coverAccent ?: colors.accent else colors.accent,
                    thumbStrokeColor = colors.ink,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 3. Brief tactile center-hub feedback badge on tap/skip + buffering DiscLoader
            var showBufferingLoader by remember { mutableStateOf(playbackState.isBuffering) }
            LaunchedEffect(playbackState.isBuffering) {
                if (playbackState.isBuffering) showBufferingLoader = true
            }
            Box(
                modifier = Modifier
                    .zIndex(4f)
                    .offset { IntOffset(centerSlot.x.roundToInt(), centerSlot.y.roundToInt()) },
                contentAlignment = Alignment.Center
            ) {
                if (showBufferingLoader && hubFeedbackIcon == null) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(Color(0xA8141412)),
                        contentAlignment = Alignment.Center
                    ) {
                        DiscLoader(
                            isLoading = playbackState.isBuffering,
                            size = 44.dp,
                            color = Color.White,
                            entrance = LoaderEntrance.Pop,
                            onHidden = { showBufferingLoader = false }
                        )
                    }
                }
                AnimatedVisibility(
                    visible = hubFeedbackIcon != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    hubFeedbackIcon?.let { icon ->
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(CircleShape)
                                .background(Color(0xA8141412)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }

            // Song position while the disc is held and turned
            spinPreviewMs?.let { position ->
                Box(
                    modifier = Modifier
                        .zIndex(5f)
                        .offset { IntOffset(centerSlot.x.roundToInt(), (centerSlot.y + activeDiscPx * 0.3f).roundToInt()) }
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xD0141412))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = when (spinDirection) {
                            -1 -> "◀◀  "
                            else -> ""
                        } + "${ArtistCredits.formatDuration(position)} / ${ArtistCredits.formatDuration(progress.durationMs)}" + when (spinDirection) {
                            1 -> "  ▶▶"
                            else -> ""
                        },
                        style = SunMonoTinyStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                        color = Color.White
                    )
                }
            }

            // 4. Wide screens: the row is limited by width, so a tall stage (the unfolded inner screen
            //    held upright) has room below the flames for a large elapsed / total readout
            val readoutTop = ringDiameter / 2 + maxFlameReach + 34.dp
            if (horizontalRow && stageHeight / 2 > readoutTop + 40.dp) {
                val elapsedSeconds by remember { derivedStateOf { (spinPreviewMs ?: livePosition.value) / 1000L } }
                Text(
                    text = "${ArtistCredits.formatDuration(elapsedSeconds * 1000L)} / ${ArtistCredits.formatDuration(playbackState.durationMs)}",
                    style = SunMonoTinyStyle.copy(fontSize = 15.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Medium),
                    color = colors.secondaryInk,
                    modifier = Modifier
                        .offset(y = readoutTop)
                        .alpha(if (isObscured) 0f else 1f)
                        .softTextBacking(LocalAppSettings.current.constellationLibrary)
                )
            }
        }
    }
}

/**
 * Per-draw alpha without an offscreen layer: cheaper, and it doesn't clip the disc's drop shadow
 * to a visible rectangle the way [Modifier.alpha] does.
 */
private fun Modifier.discAlpha(value: Float): Modifier = graphicsLayer {
    alpha = value
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

@Composable
private fun DiscSlotPillBadge(
    text: String,
    modifier: Modifier = Modifier,
    wide: Boolean = false
) {
    val colors = LocalSunColors.current
    val bg = if (colors.isDark) Color(0xCC161614) else Color(0xEBF6F7F0)
    val fg = if (colors.isDark) Color(0xFFF6F7F0) else Color(0xFF191916)
    Box(
        modifier = modifier
            .shadow(4.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(alpha = 0.14f))
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .padding(horizontal = if (wide) 8.dp else 13.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            style = SunMonoTinyStyle.copy(fontSize = if (wide) 13.sp else 11.sp, fontWeight = FontWeight.Bold),
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = if (wide) 2 else 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Real-time audio-reactive candle-flame radial visualizer + circular progress ring + scrub thumb.
 *
 * Driven directly by live 64-band FFT audio spectrum snapshots from [SunSpectrumAudioProcessor]
 * inside ExoPlayer's audio sink. Each audio peak blooms into a sculpted multi-layered teardrop
 * candle flame (warm amber-crimson outer body, luminous gold mid-tongue, incandescent white-gold
 * inner core, and drifting ember sparks on big beats) with organic breeze sway and vertical flicker.
 */
@Composable
private fun CircularVisualizerCanvas(
    progressProvider: () -> Float,
    visualizerLevels: FloatArray,
    visualizerStyle: VisualizerStyle?,
    bassEnergyProvider: () -> Float,
    frameTickProvider: () -> Int,
    flameExpansion: Float,
    animClockSecProvider: () -> Float,
    reducedMotion: Boolean,
    ringDiameter: Dp,
    accentColor: Color,
    coverAccent: Color?,
    coverDuo: com.sunmusic.app.core.files.CoverDuoTone? = null,
    progressColor: Color,
    thumbStrokeColor: Color,
    modifier: Modifier = Modifier
) {
    val effectColor = coverAccent ?: accentColor
    val deepFlameColor = remember(effectColor, coverAccent) {
        lerp(effectColor, if (coverAccent == null) Color(0xFFCC3308) else Color.Black, 0.56f)
    }
    val warmGoldColor = remember(effectColor, coverAccent) {
        lerp(effectColor, if (coverAccent == null) Color(0xFFFFD85A) else Color.White, 0.62f)
    }
    val whiteHotCoreColor = remember(effectColor, coverAccent) {
        lerp(effectColor, if (coverAccent == null) Color(0xFFFFFBE6) else Color.White, 0.88f)
    }
    val outerPath = remember { Path() }
    val midPath = remember { Path() }
    val corePath = remember { Path() }
    val solarState = remember { SolarFlareState() }
    // Cover-art colour mode: the flares burn in the album's colour; otherwise they are sun-orange
    val solarPalette = remember(coverAccent, coverDuo) {
        coverDuo?.let { SolarPalette.fromCover(Color(it.main)) } ?: coverAccent?.let { SolarPalette.fromCover(it) } ?: SolarPalette.Sun
    }
    // Flares: a lighter shade of the same main colour (sun-orange stays one palette)
    val solarFlarePalette = remember(coverDuo, coverAccent) {
        val main = coverDuo?.let { Color(it.main) } ?: coverAccent
        main?.let { SolarPalette.flaresForCover(it) } ?: SolarPalette.Sun
    }

    Canvas(modifier = modifier) {
        // Read live frame state inside DrawScope so only Canvas redraws at 60-120fps
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTickProvider()
        val bassEnergy = bassEnergyProvider()
        val animClockSec = animClockSecProvider()

        val center = Offset(size.width / 2f, size.height / 2f)
        val ringRadius = ringDiameter.toPx() / 2f
        val timeSec = if (reducedMotion) 0.0 else animClockSec.toDouble()
        val flameCount = 48
        val baseRadius = ringRadius + 1.5.dp.toPx()

        if (visualizerStyle == VisualizerStyle.CANDLE_FLARE) {
            // 1. Subtle resting amber ember ticks & guide ring (visible when paused, matching Sun's CD aesthetic)
            val restingVisibility = (1f - flameExpansion * 0.72f).coerceIn(0.18f, 1f)
            drawCircle(
                color = effectColor.copy(alpha = 0.24f * restingVisibility),
                radius = ringRadius + 4.dp.toPx(),
                center = center,
                style = Stroke(
                    width = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 9f), 0f)
                )
            )

            val tickStart = ringRadius + 5.5.dp.toPx()
            val restingTickLen = 4.dp.toPx()
            for (i in 0 until flameCount) {
                val theta = (-PI / 2.0) + (2.0 * PI * i / flameCount)
                val cosT = cos(theta).toFloat()
                val sinT = sin(theta).toFloat()
                val tilt = 0.045
                val cosTip = cos(theta + tilt).toFloat()
                val sinTip = sin(theta + tilt).toFloat()
                drawLine(
                    color = effectColor.copy(alpha = (0.58f * restingVisibility).coerceIn(0.12f, 0.72f)),
                    start = Offset(center.x + cosT * tickStart, center.y + sinT * tickStart),
                    end = Offset(center.x + cosTip * (tickStart + restingTickLen), center.y + sinTip * (tickStart + restingTickLen)),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 2. Expressive Audio-Reactive Candle-Flame Corona (real FFT peaks shaped like living candle flames!)
            if (flameExpansion > 0.01f) {
                var energySum = 0f
                for (i in visualizerLevels.indices) energySum += visualizerLevels[i]
                val avgEnergy = if (visualizerLevels.isNotEmpty()) energySum / visualizerLevels.size else 0f
                val activeAudioEnergy = (avgEnergy * 0.58f + bassEnergy * 0.42f).coerceIn(0f, 1f)

                // Warm candlelight radial glow breathing directly with bass & overall loudness
                if (activeAudioEnergy > 0.01f) {
                    val glowFlicker = if (reducedMotion) 1f else (1f + 0.07f * sin(timeSec * 8.5).toFloat())
                    val haloReach = (16.dp.toPx() + 34.dp.toPx() * (0.28f + 0.72f * bassEnergy)) * flameExpansion * glowFlicker
                    val haloRadius = ringRadius + haloReach
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.68f to Color.Transparent,
                            0.78f to effectColor.copy(alpha = (0.16f + 0.34f * activeAudioEnergy) * flameExpansion),
                            0.89f to deepFlameColor.copy(alpha = (0.08f + 0.22f * bassEnergy) * flameExpansion),
                            1.00f to Color.Transparent,
                            center = center,
                            radius = haloRadius.coerceAtLeast(ringRadius + 1f)
                        ),
                        radius = haloRadius,
                        center = center
                    )
                }

                // Helper to sculpt a true teardrop candle-flame path:
                // plump rounded belly around ~28% height, subtle S-curve waist around ~66%, dancing pointed tip.
                fun buildCandleFlamePath(
                    path: Path,
                    theta: Double,
                    flameBaseRadius: Float,
                    height: Float,
                    bellyHalfWidthAngle: Double,
                    bellySwayAngle: Double,
                    tipSwayAngle: Double
                ): Offset {
                    val cosB = cos(theta).toFloat()
                    val sinB = sin(theta).toFloat()
                    val baseX = center.x + cosB * flameBaseRadius
                    val baseY = center.y + sinB * flameBaseRadius

                    val tipAngle = theta + tipSwayAngle
                    val tipR = flameBaseRadius + height
                    val tipX = center.x + (cos(tipAngle) * tipR).toFloat()
                    val tipY = center.y + (sin(tipAngle) * tipR).toFloat()

                    // Plump lower candle belly (~26% up, widest point)
                    val bellyR = flameBaseRadius + height * 0.27f
                    val bellyLeftAngle = theta - bellyHalfWidthAngle + bellySwayAngle * 0.45
                    val bellyRightAngle = theta + bellyHalfWidthAngle + bellySwayAngle * 0.45
                    val bellyLeftX = center.x + (cos(bellyLeftAngle) * bellyR).toFloat()
                    val bellyLeftY = center.y + (sin(bellyLeftAngle) * bellyR).toFloat()
                    val bellyRightX = center.x + (cos(bellyRightAngle) * bellyR).toFloat()
                    val bellyRightY = center.y + (sin(bellyRightAngle) * bellyR).toFloat()

                    // Slender S-curved upper neck (~68% up, tapering cleanly into the dancing flame tip)
                    val neckR = flameBaseRadius + height * 0.68f
                    val neckHalfWidth = bellyHalfWidthAngle * 0.36
                    val neckCenterAngle = theta + bellySwayAngle * 0.25 + tipSwayAngle * 0.62
                    val neckLeftX = center.x + (cos(neckCenterAngle - neckHalfWidth) * neckR).toFloat()
                    val neckLeftY = center.y + (sin(neckCenterAngle - neckHalfWidth) * neckR).toFloat()
                    val neckRightX = center.x + (cos(neckCenterAngle + neckHalfWidth) * neckR).toFloat()
                    val neckRightY = center.y + (sin(neckCenterAngle + neckHalfWidth) * neckR).toFloat()

                    path.rewind()
                    path.moveTo(baseX, baseY)
                    path.cubicTo(bellyLeftX, bellyLeftY, neckLeftX, neckLeftY, tipX, tipY)
                    path.cubicTo(neckRightX, neckRightY, bellyRightX, bellyRightY, baseX, baseY)
                    path.close()
                    return Offset(tipX, tipY)
                }

                val slotStep = (2.0 * PI) / flameCount
                val maxOuterReach = 41.dp.toPx()
                val minCandleStub = 4.5.dp.toPx()
                val levelsCount = visualizerLevels.size

                for (i in 0 until flameCount) {
                    // Sample live FFT band cleanly with local peak emphasis so real musical peaks leap out!
                    val rawLvl = if (levelsCount > 0) {
                        val mapped = (i.toFloat() / flameCount.toFloat()) * levelsCount
                        val idx0 = mapped.toInt() % levelsCount
                        val idx1 = (idx0 + 1) % levelsCount
                        val frac = mapped - mapped.toInt()
                        visualizerLevels[idx0] * (1f - frac) + visualizerLevels[idx1] * frac
                    } else 0f

                    // Expressive peak shaping: exaggerate local peaks above ambient floor + bass kick surge
                    val localExcess = (rawLvl - avgEnergy * 0.72f).coerceAtLeast(0f)
                    val expressiveIntensity = (
                        rawLvl.pow(1.25f) * 0.78f +
                            localExcess * 0.85f +
                            bassEnergy * rawLvl * 0.28f
                        ).coerceIn(0f, 1.35f)

                    // Organic candle-flame breathing & vertical stretch flicker
                    val draftPhase = timeSec * 2.4 + i * 0.63
                    val flutterPhase = timeSec * 6.8 - i * 1.47
                    val heightFlicker = if (reducedMotion) {
                        1f
                    } else {
                        1f + (0.09f * sin(draftPhase * 1.4) + 0.11f * sin(flutterPhase) * cos(draftPhase * 0.7)).toFloat() *
                            (0.35f + 0.65f * rawLvl)
                    }

                    val flameHeight = (
                        minCandleStub * (0.35f + 0.65f * activeAudioEnergy) +
                            maxOuterReach * expressiveIntensity
                        ) * flameExpansion * heightFlicker
                    if (flameHeight < 2f) continue

                    val theta = (-PI / 2.0) + (slotStep * i)

                    // Candle S-curve draft physics: belly leans gently while upper tip whips & dances!
                    val intensityFactor = (0.30 + 0.95 * expressiveIntensity.coerceAtMost(1.2f))
                    val bellySway = if (reducedMotion) 0.0 else {
                        sin(draftPhase) * (slotStep * 0.24 * intensityFactor)
                    }
                    val tipSway = if (reducedMotion) 0.0 else {
                        val primaryLean = sin(draftPhase + 0.55) * (slotStep * 0.48)
                        val tipFlicker = sin(flutterPhase) * (slotStep * 0.34)
                        (primaryLean + tipFlicker) * intensityFactor
                    }

                    // Plump teardrop belly scales slightly wider on tall powerful peaks
                    val bellyHalfAngle = slotStep * (0.56 + 0.26 * rawLvl)
                    val baseMid = Offset(
                        center.x + (cos(theta) * baseRadius).toFloat(),
                        center.y + (sin(theta) * baseRadius).toFloat()
                    )

                    // Layer A: Outer fiery orange-crimson candle teardrop
                    val outerTip = buildCandleFlamePath(
                        path = outerPath,
                        theta = theta,
                        flameBaseRadius = baseRadius,
                        height = flameHeight,
                        bellyHalfWidthAngle = bellyHalfAngle,
                        bellySwayAngle = bellySway,
                        tipSwayAngle = tipSway
                    )
                    val outerAlpha = (0.52f + 0.46f * expressiveIntensity).coerceIn(0.40f, 0.98f)
                    drawPath(
                        path = outerPath,
                        brush = Brush.linearGradient(
                            0.00f to effectColor.copy(alpha = outerAlpha),
                            0.45f to deepFlameColor.copy(alpha = outerAlpha * 0.92f),
                            0.82f to deepFlameColor.copy(alpha = outerAlpha * 0.45f),
                            1.00f to deepFlameColor.copy(alpha = 0.02f),
                            start = baseMid,
                            end = outerTip
                        )
                    )

                    // Layer B: Luminous golden-yellow mid-flame nested inside the teardrop
                    if (expressiveIntensity > 0.10f) {
                        val midHeight = flameHeight * (0.64f + 0.10f * rawLvl)
                        val midTip = buildCandleFlamePath(
                            path = midPath,
                            theta = theta,
                            flameBaseRadius = baseRadius + 0.6.dp.toPx(),
                            height = midHeight,
                            bellyHalfWidthAngle = bellyHalfAngle * 0.64,
                            bellySwayAngle = bellySway * 0.85,
                            tipSwayAngle = tipSway * 0.72
                        )
                        drawPath(
                            path = midPath,
                            brush = Brush.linearGradient(
                                0.00f to warmGoldColor.copy(alpha = (0.65f + 0.33f * rawLvl).coerceAtMost(0.98f)),
                                0.62f to effectColor.copy(alpha = 0.78f * rawLvl.coerceAtLeast(0.35f)),
                                1.00f to effectColor.copy(alpha = 0.0f),
                                start = baseMid,
                                end = midTip
                            )
                        )
                    }

                    // Layer C: Incandescent white-gold candle wick core at the heart of strong flames
                    if (expressiveIntensity > 0.24f) {
                        val coreHeight = flameHeight * 0.36f
                        val coreTip = buildCandleFlamePath(
                            path = corePath,
                            theta = theta,
                            flameBaseRadius = baseRadius + 1.dp.toPx(),
                            height = coreHeight,
                            bellyHalfWidthAngle = bellyHalfAngle * 0.36,
                            bellySwayAngle = bellySway * 0.50,
                            tipSwayAngle = tipSway * 0.38
                        )
                        drawPath(
                            path = corePath,
                            brush = Brush.linearGradient(
                                0.00f to whiteHotCoreColor.copy(alpha = (0.72f + 0.26f * rawLvl).coerceAtMost(0.98f)),
                                0.70f to warmGoldColor.copy(alpha = 0.55f),
                                1.00f to warmGoldColor.copy(alpha = 0.0f),
                                start = baseMid,
                                end = coreTip
                            )
                        )
                    }

                    // Layer D: Floating glowing candle ember spark detaching above expressive audio peaks!
                    if (!reducedMotion && expressiveIntensity > 0.68f) {
                        val sparkPhase = ((timeSec * 2.2 + i * 0.37) % 1.0).toFloat()
                        val sparkDist = flameHeight + (3.dp.toPx() + 10.dp.toPx() * sparkPhase)
                        val sparkAngle = theta + tipSway * (1.15 + 0.4 * sparkPhase)
                        val sparkAlpha = ((1f - sparkPhase) * (expressiveIntensity - 0.58f) * 1.4f).coerceIn(0f, 0.88f)
                        val sparkRadius = (1.3.dp.toPx() + 1.1.dp.toPx() * (1f - sparkPhase)) * flameExpansion
                        if (sparkAlpha > 0.05f) {
                            drawCircle(
                                color = warmGoldColor.copy(alpha = sparkAlpha),
                                radius = sparkRadius,
                                center = Offset(
                                    center.x + (cos(sparkAngle) * (baseRadius + sparkDist)).toFloat(),
                                    center.y + (sin(sparkAngle) * (baseRadius + sparkDist)).toFloat()
                                )
                            )
                        }
                    }
                }
            }
        } else if (visualizerStyle == VisualizerStyle.SOLAR_FLARE) {
            drawSolarFlares(solarState, visualizerLevels, flameExpansion, center, ringRadius, animClockSec, reducedMotion, solarPalette, solarFlarePalette)
        } else if (visualizerStyle != null && flameExpansion > 0.01f) {
            drawCircularSpectrum(
                visualizerStyle, visualizerLevels, flameExpansion, center, ringRadius, effectColor, outerPath
            )
        }

        // 3. Background Time Track Ring
        val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
        val arcSize = Size(ringRadius * 2f, ringRadius * 2f)
        drawArc(
            color = progressColor.copy(alpha = 0.34f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
        )

        // 4. Active Progress Arc
        val progress = progressProvider()
        drawArc(
            color = progressColor,
            startAngle = -90f,
            sweepAngle = (progress * 360f).coerceAtLeast(1.5f),
            useCenter = false,
            topLeft = arcTopLeft,
            size = arcSize,
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
        )

        // 5. Crisp dark-rimmed amber scrub thumb dot (matching Sun's disc ring aesthetic)
        val thumbAngle = (-PI / 2.0) + (progress * 2.0 * PI)
        val tx = center.x + (cos(thumbAngle) * ringRadius).toFloat()
        val ty = center.y + (sin(thumbAngle) * ringRadius).toFloat()
        drawCircle(
            color = thumbStrokeColor,
            radius = 8.2.dp.toPx(),
            center = Offset(tx, ty)
        )
        drawCircle(
            color = progressColor,
            radius = 5.6.dp.toPx(),
            center = Offset(tx, ty)
        )
    }
}

private fun DrawScope.drawCircularSpectrum(
    style: VisualizerStyle,
    levels: FloatArray,
    expansion: Float,
    center: Offset,
    ringRadius: Float,
    accent: Color,
    wave: Path
) {
    val baseRadius = ringRadius + 7.dp.toPx()
    val reach = 32.dp.toPx()
    val strokeWidth = 2.dp.toPx()
    wave.rewind()

    levels.forEachIndexed { index, level ->
        val angle = -PI / 2 + 2 * PI * index / levels.size
        val radial = Offset(cos(angle).toFloat(), sin(angle).toFloat())
        val height = reach * level * expansion
        val inner = center + radial * baseRadius
        val outer = center + radial * (baseRadius + height)
        val color = accent.copy(alpha = ((0.28f + level * 0.72f) * expansion).coerceIn(0f, 1f))
        when (style) {
            VisualizerStyle.SPECTRAL_BARS -> drawLine(
                color, inner, outer + radial * strokeWidth, strokeWidth, StrokeCap.Round
            )
            VisualizerStyle.ORBIT_DOTS -> drawCircle(
                color, (1.3.dp.toPx() + strokeWidth * level) * expansion, outer
            )
            VisualizerStyle.WAVE_RING -> if (index == 0) wave.moveTo(outer.x, outer.y) else wave.lineTo(outer.x, outer.y)
            VisualizerStyle.CANDLE_FLARE, VisualizerStyle.SOLAR_FLARE -> Unit
        }
    }

    if (style == VisualizerStyle.WAVE_RING) {
        wave.close()
        drawPath(wave, accent.copy(alpha = expansion * 0.86f), style = Stroke(width = strokeWidth))
    }
}

@Composable
fun CdDiscGraphic(
    seed: String,
    artworkKey: String?,
    artworkCache: ArtworkCache?,
    size: Dp,
    rotationDegrees: Float = 0f,
    rotationProvider: (() -> Float)? = null,
    alpha: Float = 1f
) {
    val colors = LocalSunColors.current
    Box(
        modifier = Modifier
            .size(size)
            .shadow(14.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.28f))
            .clip(CircleShape)
            .graphicsLayer { rotationZ = rotationProvider?.invoke() ?: rotationDegrees },
        contentAlignment = Alignment.Center
    ) {
        SunArtworkSurface(
            seed = seed,
            artworkKey = artworkKey,
            artworkCache = artworkCache,
            showSunCircle = false,
            modifier = Modifier.fillMaxSize()
        )

        // Metallic optical grooves, specular sheen, inner frosted clamping ring, and spindle hole
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f

            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.20f * alpha),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.14f * alpha),
                        Color.White.copy(alpha = 0.14f * alpha)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(this.size.width, this.size.height)
                ),
                radius = r
            )

            for (i in 1..12) {
                drawCircle(
                    color = Color.White.copy(alpha = if (i % 3 == 0) 0.13f else 0.06f),
                    radius = r * (0.36f + i * 0.052f),
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }

            drawCircle(
                color = Color.White.copy(alpha = 0.62f),
                radius = r - 1.dp.toPx(),
                style = Stroke(width = 2.dp.toPx())
            )

            drawCircle(
                color = Color(0xFFDCDED4).copy(alpha = 0.56f),
                radius = r * 0.30f,
                center = c
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = r * 0.30f,
                center = c,
                style = Stroke(width = 1.4.dp.toPx())
            )

            drawCircle(
                color = Color(0xFFBAC0B4).copy(alpha = 0.45f),
                radius = r * 0.20f,
                center = c,
                style = Stroke(width = 2.dp.toPx())
            )

            drawCircle(
                color = colors.paper,
                radius = r * 0.11f,
                center = c
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.18f),
                radius = r * 0.11f,
                center = c,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}
