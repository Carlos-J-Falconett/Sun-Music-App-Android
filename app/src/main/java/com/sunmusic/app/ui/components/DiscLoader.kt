package com.sunmusic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

enum class LoaderEntrance { Drop, Pop }

/**
 * Minimal disc loader: a small ball orbits a CD, and the disc's shine follows the ball.
 *
 * isLoading = true  -> disc drops in, the ball follows a beat later, ball orbits endlessly
 * isLoading = false -> ball finishes its lap, leaves upward first, disc follows
 *
 *   DiscLoader(isLoading = uiState.isLoading)
 *
 * Pass entrance = LoaderEntrance.Pop to pop in place instead of dropping in.
 * Drawing isn't clipped to the composable's bounds, so the drop/rise happens above it.
 */
@Composable
fun DiscLoader(
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = MaterialTheme.colorScheme.primary,
    entrance: LoaderEntrance = LoaderEntrance.Drop,
    onHidden: () -> Unit = {},
) {
    val loading by rememberUpdatedState(isLoading)
    val hiddenCallback by rememberUpdatedState(onHidden)
    val pop by rememberUpdatedState(entrance == LoaderEntrance.Pop)

    var startNanos by remember { mutableStateOf<Long?>(null) }
    var stopSec by remember { mutableStateOf<Double?>(null) }
    var frame by remember { mutableStateOf<DiscFrame?>(null) }

    LaunchedEffect(isLoading) {
        val s = startNanos
        if (isLoading && s == null) {
            stopSec = null
            startNanos = withFrameNanos { it }
        } else if (!isLoading && s != null && stopSec == null) {
            stopSec = (withFrameNanos { it } - s) / 1e9
        }
    }

    LaunchedEffect(startNanos) {
        val s = startNanos ?: return@LaunchedEffect
        while (true) {
            val now = withFrameNanos { it }
            val f = DiscTimeline.frame((now - s) / 1e9, stopSec, pop)
            if (f == null) {
                frame = null
                stopSec = null
                if (loading) startNanos = now else { startNanos = null; hiddenCallback() }
                break
            }
            frame = f
        }
    }

    // Bright streak toward the ball (at 45° into the sweep) and a fainter one opposite.
    fun sheen(strength: Float): Brush {
        val clear = color.copy(alpha = 0f)
        return Brush.sweepGradient(
            0f to clear, 0.1f to clear,
            0.125f to color.copy(alpha = 0.38f * strength),
            0.15f to clear, 0.6f to clear,
            0.625f to color.copy(alpha = 0.16f * strength),
            0.65f to clear, 1f to clear,
        )
    }

    val active = isLoading || frame != null
    Box(
        modifier
            .size(size)
            .then(if (active) Modifier.semantics { contentDescription = "Loading" } else Modifier)
    ) {
        val f = frame ?: return@Box
        Canvas(Modifier.fillMaxSize()) {
            val s = this.size.minDimension
            val discR = s * 0.30f
            val holeR = discR * 0.22f
            val ballR = s * 0.05f
            val orbit = s * 0.45f       // leaves a clear gap between disc and ball
            val travel = s * 0.9f       // drop / rise distance
            val stroke = max(1.5.dp.toPx(), s * 0.04f)
            val angleDeg = f.angle

            // Disc
            translate(top = f.discOffset * travel) { scale(f.discScale) {
                rotate(angleDeg - 45f) {
                    drawCircle(
                        sheen(f.ballAlpha),
                        radius = (discR + holeR) / 2f,
                        style = Stroke(discR - holeR),
                        alpha = f.discAlpha
                    )
                }
                drawCircle(color, discR, style = Stroke(stroke), alpha = f.discAlpha)
                drawCircle(color, holeR, style = Stroke(stroke), alpha = f.discAlpha)
            } }

            // Ball
            val rad = Math.toRadians(angleDeg.toDouble())
            val pos = center + Offset(
                (cos(rad) * orbit).toFloat(),
                (sin(rad) * orbit).toFloat() + f.ballOffset * travel,
            )
            drawCircle(color, ballR * f.ballScale, pos, alpha = f.ballAlpha)
        }
    }
}

// ---------------------------------------------------------------------------
// Timeline: pure function of elapsed time (and the time loading stopped).
// ---------------------------------------------------------------------------

internal data class DiscFrame(
    val discOffset: Float, // -1 = above, 0 = resting
    val discAlpha: Float,
    val ballOffset: Float,
    val ballAlpha: Float,
    val angle: Float,      // degrees, -90 = 12 o'clock, clockwise
    val discScale: Float = 1f,
    val ballScale: Float = 1f,
)

internal object DiscTimeline {
    const val DISC_DROP = 0.4
    const val BALL_DELAY = 0.12 // ball follows the disc
    const val BALL_DROP = 0.4
    const val PERIOD = 1.4      // one orbit
    const val BALL_RISE = 0.35
    const val DISC_DELAY = 0.12 // disc follows the ball
    const val DISC_RISE = 0.4
    private const val LAND = BALL_DELAY + BALL_DROP

    /** Ball finishes its current lap so it leaves from the top. */
    private fun exitStart(stopT: Double) = LAND + ceil(max(0.0, stopT - LAND) / PERIOD) * PERIOD

    fun frame(t: Double, stopT: Double?, pop: Boolean = false): DiscFrame? {
        val exit = stopT?.let { exitStart(it) }
        if (exit != null && t >= exit + DISC_DELAY + DISC_RISE) return null

        var discOffset = 0.0; var discAlpha = 1.0
        var ballOffset = 0.0; var ballAlpha = 1.0
        var discScale = 1.0; var ballScale = 1.0

        if (t < DISC_DROP) {
            val p = t / DISC_DROP
            if (pop) { discScale = PopEase.scaleIn(p); discAlpha = PopEase.alphaIn(p) }
            else { val e = easeOut(p); discOffset = -(1 - e); discAlpha = e }
        }
        if (t < LAND) {
            val p = ((t - BALL_DELAY) / BALL_DROP).coerceIn(0.0, 1.0)
            if (pop) { ballScale = PopEase.scaleIn(p); ballAlpha = PopEase.alphaIn(p) }
            else { val e = easeOut(p); ballOffset = -(1 - e); ballAlpha = e }
        }
        val orbitT = if (exit == null) t else minOf(t, exit)
        val angle = max(0.0, orbitT - LAND) / PERIOD * 360.0 - 90.0

        if (exit != null && t >= exit) {
            val p = ((t - exit) / BALL_RISE).coerceIn(0.0, 1.0)
            val q = ((t - exit - DISC_DELAY) / DISC_RISE).coerceIn(0.0, 1.0)
            if (pop) {
                ballScale = PopEase.scaleOut(p); ballAlpha = PopEase.alphaOut(p)
                discScale = PopEase.scaleOut(q); discAlpha = PopEase.alphaOut(q)
            } else {
                val bp = easeIn(p); ballOffset = -bp; ballAlpha = 1 - bp
                val dq = easeIn(q); discOffset = -dq; discAlpha = 1 - dq
            }
        }
        return DiscFrame(
            discOffset.toFloat(),
            discAlpha.toFloat(),
            ballOffset.toFloat(),
            ballAlpha.toFloat(),
            (angle % 360.0).toFloat(),
            discScale.toFloat(),
            ballScale.toFloat()
        )
    }
}

internal object PopEase {
    fun scaleIn(p: Double): Double {
        val x = p.coerceIn(0.0, 1.0) - 1.0
        val c1 = 1.70158
        val c3 = c1 + 1.0
        return (1.0 + c3 * x * x * x + c1 * x * x).coerceAtLeast(0.0)
    }

    fun alphaIn(p: Double): Double = easeOut(p.coerceIn(0.0, 1.0))

    fun scaleOut(p: Double): Double = (1.0 - easeIn(p.coerceIn(0.0, 1.0))).coerceAtLeast(0.0)

    fun alphaOut(p: Double): Double = (1.0 - easeIn(p.coerceIn(0.0, 1.0))).coerceAtLeast(0.0)
}

private fun easeOut(p: Double) = 1 - (1 - p).pow(3)
private fun easeIn(p: Double) = p * p * p
