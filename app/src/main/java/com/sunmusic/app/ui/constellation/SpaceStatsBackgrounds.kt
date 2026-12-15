package com.sunmusic.app.ui.constellation

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.sunmusic.app.core.model.SpaceStatsBackground
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Renders the chosen [SpaceStatsBackground] behind the Stats screen, extending under the status bar
 * and reacting smoothly to vertical scroll without recomposing its child content.
 */
@Composable
fun SpaceStatsBackgroundContainer(
    style: SpaceStatsBackground,
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
    underStatusBar: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    if (style == SpaceStatsBackground.GALAXY) {
        StarryNightBackground(
            modifier = modifier,
            reducedMotion = reducedMotion,
            scene = SkyScene.GALAXY,
            underStatusBar = underStatusBar,
            scrollParallax = 0.5f,
            content = content
        )
        return
    }

    val density = LocalDensity.current
    val topPad = if (underStatusBar) WindowInsets.statusBars.getTop(density) else 0
    var scrolled by remember { mutableFloatStateOf(0f) }
    val scrollWatcher = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) scrolled = (scrolled - consumed.y).coerceAtLeast(0f)
                return Offset.Zero
            }
        }
    }

    val clockState = if (!reducedMotion) {
        rememberInfiniteTransition(label = "stats_bg").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(
                    durationMillis = if (style == SpaceStatsBackground.LIGHT_SPEED) 9_000 else 120_000,
                    easing = LinearEasing
                )
            ),
            label = "stats_bg"
        )
    } else null

    val starTrailsData = remember { buildStarTrails() }
    val warpStarsData = remember { buildWarpStars() }

    Box(
        modifier
            .background(Color(0xFF020307))
            .nestedScroll(scrollWatcher)
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    val p = measurable.measure(Constraints.fixed(w, h + topPad))
                    layout(w, h) { p.place(0, -topPad) }
                }
                .clipToBounds()
        ) {
            val phase = clockState?.value ?: 0f
            when (style) {
                SpaceStatsBackground.GALAXY -> Unit
                SpaceStatsBackground.STAR_TRAILS -> drawStarTrails(topPad.toFloat(), scrolled, phase, starTrailsData)
                SpaceStatsBackground.LIGHT_SPEED -> drawLightSpeed(topPad.toFloat(), scrolled, phase, warpStarsData)
            }
        }
        content()
    }
}

// =================================================================================================
// 1. STAR TRAILS — Long-exposure circumpolar sky arcs around Polaris
// =================================================================================================

private data class StarTrailArc(
    val radiusFrac: Float,
    val startDeg: Float,
    val sweepDeg: Float,
    val strokeDp: Float,
    val alpha: Float,
    val tempIdx: Int
)

private fun buildStarTrails(): List<StarTrailArc> {
    val rnd = Random(0x57A272A1L)
    return List(72) { i ->
        val r = 0.06f + (i / 72f) * 1.18f + (rnd.nextFloat() - 0.5f) * 0.02f
        val start = rnd.nextFloat() * 360f
        val sweep = 18f + rnd.nextFloat() * 64f
        val stroke = if (i % 7 == 0) 1.55f else 0.65f + rnd.nextFloat() * 0.65f
        val alpha = if (i % 7 == 0) 0.42f + rnd.nextFloat() * 0.26f else 0.12f + rnd.nextFloat() * 0.22f
        StarTrailArc(r, start, sweep, stroke, alpha, rnd.nextInt(4))
    }
}

private fun DrawScope.drawStarTrails(
    topPad: Float,
    scrolled: Float,
    phase: Float,
    trails: List<StarTrailArc>
) {
    val w = size.width
    val h = size.height
    val pole = Offset(w * 0.78f, topPad + h * 0.16f - scrolled * 0.08f)
    val maxR = hypot(w, h) * 0.95f

    drawRect(
        Brush.radialGradient(
            0f to Color(0xFF0A1224),
            0.48f to Color(0xFF050812),
            1f to Color(0xFF020307),
            center = pole,
            radius = maxR
        )
    )

    val hairline = 0.7.dp.toPx()
    for (m in 0 until 12) {
        val a = Math.toRadians(m * 30.0).toFloat()
        drawLine(
            Color.White.copy(alpha = 0.032f),
            pole,
            Offset(pole.x + cos(a) * maxR, pole.y + sin(a) * maxR),
            hairline
        )
    }

    val temps = arrayOf(
        Color(0xFFC4E0FF),
        Color(0xFFF5F5F7),
        SpaceTheme.accent,
        Color(0xFFFFB87A)
    )
    val rotDeg = phase * 360f + scrolled * 0.02f
    trails.forEach { arc ->
        val rr = arc.radiusFrac * maxR
        val col = temps[arc.tempIdx]
        val start = arc.startDeg + rotDeg
        val rect = Rect(pole.x - rr, pole.y - rr, pole.x + rr, pole.y + rr)
        drawArc(
            color = col.copy(alpha = arc.alpha),
            startAngle = start,
            sweepAngle = arc.sweepDeg,
            useCenter = false,
            topLeft = rect.topLeft,
            size = rect.size,
            style = Stroke(width = arc.strokeDp.dp.toPx(), cap = StrokeCap.Round)
        )
        if (arc.alpha > 0.36f) {
            val endRad = Math.toRadians((start + arc.sweepDeg).toDouble()).toFloat()
            val tip = Offset(pole.x + cos(endRad) * rr, pole.y + sin(endRad) * rr)
            drawCircle(col.copy(alpha = arc.alpha * 1.25f), arc.strokeDp.dp.toPx() * 1.15f, tip)
        }
    }

    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.65f), SpaceTheme.accent.copy(alpha = 0.22f), Color.Transparent), center = pole, radius = 24.dp.toPx()),
        24.dp.toPx(),
        pole
    )
    drawCircle(Color.White.copy(alpha = 0.92f), 2.4.dp.toPx(), pole)
    drawStarSpikes(pole, 11.dp.toPx(), 0.9.dp.toPx(), Color.White.copy(alpha = 0.55f))
}

// =================================================================================================
// 2. LIGHT SPEED — Hyperspace warp travel streaks radiating from a deep-space vanishing point
// =================================================================================================

private data class WarpStar(
    val cosA: Float,
    val sinA: Float,
    val phaseOffset: Float,
    val speedCycles: Int,    // integer cycles per loop so animation wraps seamlessly
    val streakSpan: Float,   // how long the warp streak stretches
    val strokeDp: Float,
    val maxAlpha: Float,
    val tempIdx: Int
)

private fun buildWarpStars(): List<WarpStar> {
    val rnd = Random(0x1164759EL)
    return List(128) { i ->
        val angle = rnd.nextFloat() * 2f * PI.toFloat()
        val fast = i % 5 == 0
        val cycles = when {
            fast -> 3
            i % 2 == 0 -> 2
            else -> 1
        }
        WarpStar(
            cosA = cos(angle),
            sinA = sin(angle),
            phaseOffset = rnd.nextFloat(),
            speedCycles = cycles,
            streakSpan = if (fast) 0.14f + rnd.nextFloat() * 0.10f else 0.08f + rnd.nextFloat() * 0.08f,
            strokeDp = if (fast) 1.55f + rnd.nextFloat() * 0.55f else 0.70f + rnd.nextFloat() * 0.65f,
            maxAlpha = if (fast) 0.62f + rnd.nextFloat() * 0.28f else 0.24f + rnd.nextFloat() * 0.34f,
            tempIdx = when {
                i % 9 == 0 -> 2 // warm starlight gold accent streak
                i % 3 == 0 -> 0 // cool hyperspace blue-white
                else -> 1       // pure starlight white
            }
        )
    }
}

private fun DrawScope.drawLightSpeed(
    topPad: Float,
    scrolled: Float,
    phase: Float,
    stars: List<WarpStar>
) {
    val w = size.width
    val h = size.height
    // Vanishing point slightly above center, drifting gently with scroll
    val vp = Offset(w * 0.50f, topPad + h * 0.28f - (scrolled * 0.06f).coerceAtMost(h * 0.12f))
    val maxR = hypot(maxOf(vp.x, w - vp.x), maxOf(vp.y, h - vp.y)) * 1.12f

    // Deep hyperspace radial backdrop
    drawRect(
        Brush.radialGradient(
            0f to Color(0xFF0C1730),
            0.22f to Color(0xFF060B18),
            0.58f to Color(0xFF03050C),
            1f to Color(0xFF010205),
            center = vp,
            radius = maxR
        )
    )

    // Soft hyperspace vanishing-point bloom
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFF9CD4FF).copy(alpha = 0.22f),
            0.40f to SpaceTheme.accent.copy(alpha = 0.08f),
            1f to Color.Transparent,
            center = vp,
            radius = minOf(w, h) * 0.30f
        ),
        radius = minOf(w, h) * 0.30f,
        center = vp
    )

    val colors = arrayOf(
        Color(0xFF8FD4FF), // Cool hyperspace blue-white
        Color(0xFFF2F6FF), // Crisp starlight white
        SpaceTheme.accent  // Warm starlight gold
    )

    stars.forEach { st ->
        // Seamless cyclic depth z in [0, 1) accelerating outward (perspective projection)
        val zHead = (st.phaseOffset + phase * st.speedCycles) % 1f
        val zTail = (zHead - st.streakSpan * (0.35f + 0.65f * zHead)).coerceAtLeast(0f)

        val rHead = maxR * zHead.pow(2.35f)
        val rTail = maxR * zTail.pow(2.35f)
        if (rHead - rTail < 1.5f) return@forEach

        val head = Offset(vp.x + st.cosA * rHead, vp.y + st.sinA * rHead)
        val tail = Offset(vp.x + st.cosA * rTail, vp.y + st.sinA * rTail)

        // Smooth fade-in near the vanishing point, peak luminosity as it rushes past
        val fadeIn = (zHead / 0.22f).coerceIn(0f, 1f)
        val fadeOut = if (zHead > 0.90f) ((1f - zHead) / 0.10f).coerceIn(0f, 1f) else 1f
        val alpha = st.maxAlpha * fadeIn * fadeOut
        if (alpha <= 0.01f) return@forEach

        val col = colors[st.tempIdx]
        val strokePx = st.strokeDp.dp.toPx() * (0.45f + 0.75f * zHead)

        drawLine(
            brush = Brush.linearGradient(
                0f to Color.Transparent,
                0.65f to col.copy(alpha = alpha * 0.55f),
                1f to Color.White.copy(alpha = (alpha * 1.15f).coerceAtMost(0.95f)),
                start = tail,
                end = head
            ),
            start = tail,
            end = head,
            strokeWidth = strokePx,
            cap = StrokeCap.Round
        )

        // Crisp glowing leading star-head for prominent foreground warp streaks
        if (alpha > 0.40f && zHead > 0.35f) {
            drawCircle(col.copy(alpha = alpha * 0.45f), strokePx * 1.9f, head)
            drawCircle(Color.White.copy(alpha = alpha), strokePx * 0.62f, head)
        }
    }
}
