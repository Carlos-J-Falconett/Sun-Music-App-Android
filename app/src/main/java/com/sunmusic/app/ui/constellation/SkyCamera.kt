package com.sunmusic.app.ui.constellation

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The one camera that drives the sky (guide §5): a world point at the viewport centre ([cx], [cy]) and a
 * scale [s] in dp per world unit. Every glide, search, letter jump and recenter is just a new target.
 *
 * Values are plain snapshot state so gesture code can move them synchronously; animations run as a
 * single cancellable job so any touch stops them instantly.
 */
@Stable
class SkyCamera(cx: Float, cy: Float, s: Float) {
    var cx by mutableFloatStateOf(cx)
    var cy by mutableFloatStateOf(cy)
    var s by mutableFloatStateOf(s)

    /** Visible viewport in px (below the header, above the player). */
    var viewport by mutableStateOf(Rect.Zero)
    /** px per dp. */
    var density by mutableFloatStateOf(1f)
    var worldW = SpaceConstants.WORLD_W
    var worldH = SpaceConstants.WORLD_H

    private var job: Job? = null

    /** px per world unit */
    val pxPerUnit: Float get() = s * density

    fun toScreen(wx: Float, wy: Float): Offset = Offset(
        viewport.center.x + (wx - cx) * pxPerUnit,
        viewport.center.y + (wy - cy) * pxPerUnit
    )

    fun toWorld(p: Offset): Offset = Offset(
        cx + (p.x - viewport.center.x) / pxPerUnit,
        cy + (p.y - viewport.center.y) / pxPerUnit
    )

    /** The world area currently on screen, padded by [marginDp]. */
    fun visibleWorld(marginDp: Float = 0f): WorldRect {
        val tl = toWorld(Offset(viewport.left, viewport.top))
        val br = toWorld(Offset(viewport.right, viewport.bottom))
        val m = marginDp / s
        // The canvas spans the whole screen (behind the header and player too), so extend to it.
        val extra = 220f / s
        return WorldRect(tl.x - m, tl.y - m - extra, br.x + m, br.y + m + extra)
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /**
     * Smallest zoom: the sky always fills the viewport, so you can never see past its edges. Small
     * libraries (a sky smaller than the screen at the guide's 0.30 floor) get a higher floor.
     */
    val minScale: Float
        get() {
            if (viewport.width <= 0f || viewport.height <= 0f) return SpaceConstants.SCALE_MIN
            val fill = max(viewport.width / density / worldW, viewport.height / density / worldH)
            return max(SpaceConstants.SCALE_MIN, fill).coerceAtMost(SpaceConstants.SCALE_MAX)
        }

    /** Keeps the viewport inside the sky; if the sky is narrower than the viewport, centres it. */
    private fun clampAxis(c: Float, viewportPx: Float, world: Float, scale: Float): Float {
        val half = viewportPx / 2f / (scale * density)
        return if (half * 2f >= world) world / 2f else c.coerceIn(half, world - half)
    }

    private fun clampCentre() {
        if (viewport.width <= 0f) return
        cx = clampAxis(cx, viewport.width, worldW, s)
        cy = clampAxis(cy, viewport.height, worldH, s)
    }

    /** Re-applies the bounds after the viewport or the sky changes size (fold, rotate, new library). */
    fun enforceBounds() {
        if (job?.isActive == true) return
        if (viewport.width <= 0f || cx.isNaN()) return
        s = s.coerceIn(minScale, SpaceConstants.SCALE_MAX)
        clampCentre()
    }

    /** Pan by a screen delta and zoom by [zoom] around the screen point [focus]; allows 10% rubber band. */
    fun panZoom(pan: Offset, zoom: Float, focus: Offset) {
        val before = toWorld(focus)
        val lo = minScale * 0.9f
        val hi = SpaceConstants.SCALE_MAX * 1.1f
        s = (s * zoom).coerceIn(lo, hi)
        val after = toWorld(focus)
        cx += before.x - after.x
        cy += before.y - after.y
        cx -= pan.x / pxPerUnit
        cy -= pan.y / pxPerUnit
        clampCentre()
    }

    fun launchFling(scope: CoroutineScope, velocityPx: Offset) {
        stop()
        val speed = hypot(velocityPx.x, velocityPx.y)
        val needsSpring = s !in minScale..SpaceConstants.SCALE_MAX
        if (speed < 50f && !needsSpring) return
        job = scope.launch {
            if (needsSpring) launch { springScaleBack() }
            if (speed >= 50f) {
                val dirX = velocityPx.x / speed
                val dirY = velocityPx.y / speed
                var last = 0f
                AnimationState(0f, speed).animateDecay(exponentialDecay(frictionMultiplier = 2.5f)) {
                    val d = value - last
                    last = value
                    val wantX = cx - dirX * d / pxPerUnit
                    val wantY = cy - dirY * d / pxPerUnit
                    cx = wantX; cy = wantY
                    clampCentre()
                    // Stop at the edge of the sky instead of pushing against it.
                    val hitX = abs(cx - wantX) > 0.01f && abs(dirX) > 0.2f
                    val hitY = abs(cy - wantY) > 0.01f && abs(dirY) > 0.2f
                    if ((hitX && (abs(dirY) < 0.2f || hitY)) || (hitY && abs(dirX) < 0.2f)) cancelAnimation()
                }
            }
        }
    }

    private suspend fun springScaleBack() {
        val target = s.coerceIn(minScale, SpaceConstants.SCALE_MAX)
        val focus = viewport.center
        animate(s, target, animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f)) { v, _ ->
            val before = toWorld(focus)
            s = v
            val after = toWorld(focus)
            cx += before.x - after.x
            cy += before.y - after.y
            clampCentre()
        }
    }

    /** Glide to a target with the shared curve; scale moves in log space so zoom speed feels even. */
    suspend fun glide(
        x: Float,
        y: Float,
        scale: Float,
        durationMs: Int = SpaceConstants.GLIDE_MS,
        easing: Easing = SpaceTheme.glideEasing
    ) {
        val fx = cx; val fy = cy; val fs = s
        val ts = scale.coerceIn(minScale, SpaceConstants.SCALE_MAX)
        // Targets near the edge of the sky are pulled in so the glide never shows past it.
        val tx = if (viewport.width > 0f) clampAxis(x, viewport.width, worldW, ts) else x
        val ty = if (viewport.width > 0f) clampAxis(y, viewport.height, worldH, ts) else y
        animate(0f, 1f, animationSpec = tween(durationMs, easing = easing)) { p, _ ->
            cx = fx + (tx - fx) * p
            cy = fy + (ty - fy) * p
            s = exp(ln(fs) + (ln(ts) - ln(fs)) * p)
        }
    }

    fun launchGlide(scope: CoroutineScope, x: Float, y: Float, scale: Float, durationMs: Int = SpaceConstants.GLIDE_MS) {
        stop()
        job = scope.launch { glide(x, y, scale, durationMs) }
    }

    /** Glide to a letter region first, pause, then on to the final target: search's two-stage flight. */
    fun launchTwoStage(scope: CoroutineScope, first: Triple<Float, Float, Float>, second: Triple<Float, Float, Float>, durationMs: Int) {
        stop()
        job = scope.launch {
            glide(first.first, first.second, first.third, durationMs)
            delay(SpaceConstants.SEARCH_LETTER_PAUSE_MS)
            glide(second.first, second.second, second.third, durationMs)
        }
    }

    /** Camera target that fits [box] in the viewport: f = 1.0 for one artist, 0.85 otherwise. */
    fun fit(box: WorldRect, f: Float): Triple<Float, Float, Float> {
        val vw = viewport.width / density
        val vh = viewport.height / density
        val scale = (min(vw / max(box.width, 1f), vh / max(box.height, 1f)) * f)
            .coerceIn(minScale, SpaceConstants.SCALE_MAX)
        return Triple(box.centerX, box.centerY, scale)
    }

    companion object {
        val Saver: Saver<SkyCamera, FloatArray> = Saver(
            save = { floatArrayOf(it.cx, it.cy, it.s) },
            restore = { SkyCamera(it[0], it[1], it[2]) }
        )
    }
}
