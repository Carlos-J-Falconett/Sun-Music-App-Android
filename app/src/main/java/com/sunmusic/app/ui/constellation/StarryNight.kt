package com.sunmusic.app.ui.constellation

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import com.sunmusic.app.ui.theme.SunColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/** The app palette recoloured for the constellation look: night-black surfaces, starlight text, warm star accent. */
fun spaceSunColors(base: SunColors): SunColors = base.copy(
    isDark = true,
    paper = Color(0xFF04050A),
    card = Color(0xFF101017),
    cardTranslucent = Color(0xFF0C0C13).copy(alpha = 0.74f),
    cardBorder = Color.White.copy(alpha = 0.10f),
    ink = SpaceTheme.textPrimary,
    secondaryInk = SpaceTheme.textMuted,
    mutedInk = SpaceTheme.textFaint,
    accent = SpaceTheme.accent,
    accentSoft = Color(0xFF2B2418),
    accentTextDark = SpaceTheme.onAccent,
    pillDark = SpaceTheme.accentSoft,
    pillDarkContent = SpaceTheme.onAccent,
    segmentTrack = Color(0xFF1C1C24),
    miniPlayerBg = Color(0xFF0B0B10),
    miniPlayerTitle = SpaceTheme.textPrimary,
    miniPlayerSubtitle = SpaceTheme.textMuted,
    accentInk = SpaceTheme.accentSoft
)

/**
 * For the disc stage on a night background: the user's own accent (so the disc and visualizer look
 * exactly as before) with light text that stays readable on the dark sky.
 */
fun spaceDiscColors(base: SunColors): SunColors = base.copy(
    isDark = true,
    paper = Color(0xFF04050A),
    ink = SpaceTheme.textPrimary,
    secondaryInk = SpaceTheme.textMuted,
    mutedInk = SpaceTheme.textFaint
)

/**
 * Black-and-white stars in an ink-and-screentone style: a grainy Milky Way crossing the screen with
 * clumps and dark rifts, crisp white stars of every size, nothing else. Baked once per screen size;
 * only a few bright stars twinkle on top. The constellation sky uses the same grain ([StarGrain]).
 */
/** The scene behind a tab, all in the same black-and-white grain. */
enum class SkyScene {
    /** Now Playing: a Milky Way corner to corner. */
    MILKY_WAY,
    /** Playlists: a wispy nebula with a dark dust lane. */
    NEBULA,
    /** Stats: a large tilted spiral galaxy. */
    GALAXY,
    /** Settings: a total solar eclipse, the corona streaming round a black moon. */
    ECLIPSE
}

@Composable
fun StarryNightBackground(
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
    scene: SkyScene = SkyScene.MILKY_WAY,
    /** Draw the sky up behind the status bar too (the screen's content still starts below it). */
    underStatusBar: Boolean = false,
    /** Let the sky drift with any vertical scrolling inside [content], at this fraction of the scroll. */
    scrollParallax: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    val topPad = if (underStatusBar) WindowInsets.statusBars.getTop(LocalDensity.current) else 0
    var size by remember { mutableStateOf(IntSize.Zero) }
    val stars by produceState<StarryNight?>(null, size, scene, topPad) {
        if (size.width > 0 && size.height > 0) {
            value = withContext(Dispatchers.Default) { StarryNight.bake(size.width, size.height + topPad, scene, topPad) }
        }
    }
    val twinkle = if (reducedMotion) null else rememberInfiniteTransition(label = "twinkle").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(12_000, easing = LinearEasing), RepeatMode.Restart),
        label = "twinkle"
    )
    // How far the content has scrolled (px), summed from what the scrollables inside report. Read only
    // while drawing, so scrolling redraws the sky without recomposing the screen.
    var scrolled by remember { mutableFloatStateOf(0f) }
    val scrollWatcher = remember(scrollParallax) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (scrollParallax != 0f && consumed.y != 0f) scrolled = (scrolled - consumed.y).coerceAtLeast(0f)
                return Offset.Zero
            }
        }
    }
    Box(
        modifier
            .background(Color.Black)
            .onSizeChanged { size = it }
            .nestedScroll(scrollWatcher)
    ) {
        Canvas(
            Modifier
                // Reach up behind the status bar: taller than the screen's box and placed above it.
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    val p = measurable.measure(Constraints.fixed(w, h + topPad))
                    layout(w, h) { p.place(0, -topPad) }
                }
                .clipToBounds()
        ) {
            drawRect(Color.Black)
            val sky = stars ?: return@Canvas
            val tileH = sky.image.height.toFloat()
            // The sky repeats downwards, every other copy mirrored so the seams are invisible.
            val shift = scrolled * scrollParallax
            val n0 = kotlin.math.floor(shift / tileH).toInt()
            val frac = shift - n0 * tileH
            val t = twinkle?.value ?: 0f
            for (k in 0..1) {
                val top = -frac + k * tileH
                if (top >= this.size.height) break
                val flipped = Math.floorMod(n0 + k, 2) == 1
                if (flipped) {
                    withTransform({ scale(1f, -1f, pivot = Offset(0f, top + tileH / 2f)) }) { drawImage(sky.image, Offset(0f, top)) }
                } else {
                    drawImage(sky.image, Offset(0f, top))
                }
                sky.bright.forEach { b ->
                    val y = top + if (flipped) tileH - b.y else b.y
                    if (y < -b.r * 6f || y > this.size.height + b.r * 6f) return@forEach
                    val pulse = 0.5f + 0.5f * sin(2f * PI.toFloat() * (t * b.speed + b.phase))
                    val c = Offset(b.x, y)
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f * pulse), Color.Transparent), center = c, radius = b.r * 4f), b.r * 4f, c)
                    drawCircle(Color.White.copy(alpha = 0.55f + 0.45f * pulse), b.r, c)
                    if (b.spikes) {
                        val l = b.r * 5f * pulse
                        val sc = Color.White.copy(alpha = 0.3f * pulse)
                        drawLine(sc, Offset(c.x - l, c.y), Offset(c.x + l, c.y), b.r * 0.3f)
                        drawLine(sc, Offset(c.x, c.y - l), Offset(c.x, c.y + l), b.r * 0.3f)
                    }
                }
            }
        }
        content()
    }
}

internal class StarryNight(val image: ImageBitmap, val bright: List<BrightStar>) {
    class BrightStar(val x: Float, val y: Float, val r: Float, val phase: Float, val speed: Float, val spikes: Boolean)

    companion object {
        private val cache = java.util.concurrent.ConcurrentHashMap<Triple<IntSize, SkyScene, Int>, StarryNight>()

        /** Drops the baked skies (each is a full-screen bitmap); screens on show keep theirs until they leave. */
        fun trimMemory() = cache.clear()

        /** [topPad]: px of the image that sit behind the status bar (scene features stay clear of it). */
        fun bake(w: Int, h: Int, scene: SkyScene = SkyScene.MILKY_WAY, topPad: Int = 0): StarryNight {
            val key = Triple(IntSize(w, h), scene, topPad)
            cache[key]?.let { return it }
            // Keep only the latest size of each scene (rotation / folding changes the size)
            cache.keys.removeAll { it.second == scene }
            val wf = w.toFloat(); val hf = h.toFloat()
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            c.drawColor(android.graphics.Color.BLACK)
            // About one dp in pixels on a phone, so the grain looks the same at any resolution.
            val u = (minOf(w, h) / 400f).coerceAtLeast(1f)
            val g = StarGrain(Random(0x57A2L + scene.ordinal), u, wf, hf)
            val rng = Random(0xB417L + scene.ordinal)
            val m = minOf(wf, hf)
            val bright: List<BrightStar>
            when (scene) {
                SkyScene.MILKY_WAY -> {
                    // The band runs corner to corner, gently wavering.
                    val band = { t: Float -> Offset(wf * (0.18f + 0.64f * t) + wf * 0.05f * sin(t * 4f), hf * (-0.05f + 1.1f * t)) }
                    g.milkyWay(c, band, width = m * 0.30f, length = hf * 1.15f)
                    g.scatter(wf * hf / (u * u) * 0.022f, x0 = 0f, y0 = 0f, x1 = wf, y1 = hf)
                    g.flush(c)
                    bright = List((wf * hf / (u * u) / 9000f).toInt().coerceIn(14, 48)) { i ->
                        val p = if (i % 2 == 0) band(rng.nextFloat()).let { Offset(it.x + g.gaussian() * wf * 0.12f, it.y) } else Offset(rng.nextFloat() * wf, rng.nextFloat() * hf)
                        BrightStar(p.x, p.y, u * (0.9f + rng.nextFloat() * 0.8f), rng.nextFloat(), 1f + rng.nextInt(3), i % 5 == 0)
                    }
                }
                SkyScene.NEBULA -> {
                    val cx = wf * 0.6f; val cy = hf * 0.4f
                    g.nebula(c, cx, cy, r = maxOf(wf, hf) * 0.42f, angleDeg = -35f)
                    g.scatter(wf * hf / (u * u) * 0.014f, 0f, 0f, wf, hf)
                    g.flush(c)
                    bright = List((wf * hf / (u * u) / 11000f).toInt().coerceIn(12, 40)) { i ->
                        // Young stars sit in the cloud
                        val p = if (i % 2 == 0) Offset(cx + g.gaussian() * wf * 0.22f, cy + g.gaussian() * hf * 0.16f) else Offset(rng.nextFloat() * wf, rng.nextFloat() * hf)
                        BrightStar(p.x, p.y, u * (0.9f + rng.nextFloat() * 0.9f), rng.nextFloat(), 1f + rng.nextInt(3), i % 4 == 0)
                    }
                }
                SkyScene.GALAXY -> {
                    val cx = wf * 0.7f; val cy = hf * 0.2f
                    g.spiral(c, cx, cy, r = m * 0.62f, tiltDeg = -28f, squash = 0.45f)
                    g.scatter(wf * hf / (u * u) * 0.016f, 0f, 0f, wf, hf)
                    g.flush(c)
                    bright = List((wf * hf / (u * u) / 12000f).toInt().coerceIn(10, 36)) { i ->
                        BrightStar(rng.nextFloat() * wf, rng.nextFloat() * hf, u * (0.9f + rng.nextFloat() * 0.8f), rng.nextFloat(), 1f + rng.nextInt(3), i % 5 == 0)
                    }
                }
                SkyScene.ECLIPSE -> {
                    // Up in the header's empty corner, clear of the cards
                    // u is about a dp on a phone: the moon sits level with the screen title, above the cards
                    val moon = m * 0.04f
                    // The sky starts below the status bar, so this is just under it, beside the title
                    val cx = wf - moon * 3.5f; val cy = 26f * u + topPad
                    g.corona(c, cx, cy, moon)
                    g.scatter(wf * hf / (u * u) * 0.012f, 0f, 0f, wf, hf)
                    g.flush(c)
                    // The moon covers the Sun; its edge glows faintly
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    paint.color = android.graphics.Color.BLACK
                    c.drawCircle(cx, cy, moon, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.2f * u
                    paint.color = (0x99 shl 24) or 0xFFFFFF
                    c.drawCircle(cx, cy, moon + 0.6f * u, paint)
                    val list = ArrayList<BrightStar>()
                    // The "diamond ring": one bright bead of sunlight on the moon's edge
                    list += BrightStar(cx - moon * 0.64f, cy + moon * 0.77f, u * 2.2f, 0f, 1f, false)
                    repeat((wf * hf / (u * u) / 12000f).toInt().coerceIn(10, 34)) { i ->
                        var p: Offset
                        do { p = Offset(rng.nextFloat() * wf, rng.nextFloat() * hf) } while (kotlin.math.hypot(p.x - cx, p.y - cy) < moon * 2.6f)
                        list += BrightStar(p.x, p.y, u * (0.9f + rng.nextFloat() * 0.8f), rng.nextFloat(), 1f + rng.nextInt(3), i % 5 == 0)
                    }
                    bright = list
                }
            }
            return StarryNight(bmp.asImageBitmap(), bright).also { cache[key] = it }
        }
    }
}

/**
 * Monochrome star grain, shared by Now Playing and the constellation sky: points are collected per
 * brightness level and drawn in a few batched calls. [u] is the size of one grain unit in pixels.
 */
internal class StarGrain(val rng: Random, val u: Float, val w: Float, val h: Float) {
    private val levels = 6
    private val pts = Array(levels) { FloatList() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun add(x: Float, y: Float, lvl: Int) {
        if (x < 0f || x >= w || y < 0f || y >= h) return
        pts[lvl].add(x, y)
    }

    /**
     * A Milky Way along the curve [center] (t in 0..1) of the given [width]: a soft grey glow, then dense
     * grain clumped by noise (bright knots, dark rifts), then a sprinkling of small stars along it.
     */
    fun milkyWay(c: android.graphics.Canvas, center: (Float) -> Offset, width: Float, length: Float) {
        // Glow: overlapping soft grey blobs
        val steps = (length / (width * 0.25f)).toInt().coerceIn(8, 200)
        for (i in 0..steps) {
            val p = center(i / steps.toFloat())
            val r = width * (0.45f + 0.25f * noise(p.x / width, p.y / width))
            paint.shader = RadialGradient(p.x, p.y, r, intArrayOf(gray(0.07f), gray(0.025f), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(p.x, p.y, r, paint)
        }
        paint.shader = null
        // Grain
        val grains = (length * width / (u * u) * 0.9f).toInt().coerceIn(15_000, 400_000)
        val nScale = 60f * u
        repeat(grains) {
            val (x, y) = acrossBand(center, width * 0.32f, width * 0.04f)
            val n = noise(x / nScale, y / nScale) * 0.65f + noise(x / (nScale * 0.3f), y / (nScale * 0.3f)) * 0.35f
            if (rng.nextFloat() > n * n * 1.6f) return@repeat
            add(x, y, if (rng.nextFloat() < 0.85f) rng.nextInt(2) else 2 + rng.nextInt(2))
        }
        // Stars that crowd the band
        repeat((grains / 25).coerceAtLeast(400)) {
            val (x, y) = acrossBand(center, width * 0.45f, width * 0.05f)
            add(x, y, starLevel())
        }
    }

    /** A random point near the band: spread [across] its direction, jittered a little [along] it. */
    private fun acrossBand(center: (Float) -> Offset, across: Float, along: Float): Pair<Float, Float> {
        val t = rng.nextFloat()
        val p = center(t)
        val q = center(if (t < 0.99f) t + 0.01f else t - 0.01f)
        var tx = q.x - p.x; var ty = q.y - p.y
        val len = kotlin.math.hypot(tx, ty)
        if (len < 1e-3f) { tx = 0f; ty = 1f } else { tx /= len; ty /= len }
        val a = gaussian() * across
        val b = gaussian() * along
        return (p.x - ty * a + tx * b) to (p.y + tx * a + ty * b)
    }

    /** A cloud of grain (a nebula in this style) centred on [cx], [cy]. */
    fun cloud(c: android.graphics.Canvas, cx: Float, cy: Float, r: Float, density: Float) {
        paint.shader = RadialGradient(cx, cy, r, intArrayOf(gray(0.06f), gray(0.02f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null
        val n = (r * r / (u * u) * density).toInt().coerceIn(500, 60_000)
        val ns = r * 0.35f
        repeat(n) {
            val x = cx + gaussian() * r * 0.42f
            val y = cy + gaussian() * r * 0.42f
            val k = noise(x / ns + 31f, y / ns + 17f)
            if (rng.nextFloat() > k * k * 1.8f) return@repeat
            add(x, y, if (rng.nextFloat() < 0.8f) rng.nextInt(2) else 2)
        }
    }

    /**
     * A wispy emission nebula: an elongated cloud of grain with bright filaments (ridges of noise) and a
     * dark dust lane winding through it, tilted by [angleDeg].
     */
    fun nebula(c: android.graphics.Canvas, cx: Float, cy: Float, r: Float, angleDeg: Float) {
        val a = Math.toRadians(angleDeg.toDouble())
        val ca = kotlin.math.cos(a).toFloat(); val sa = kotlin.math.sin(a).toFloat()
        // Soft glow in a few overlapping lobes
        for (k in 0 until 5) {
            val along = (k - 2) * r * 0.28f
            val px = cx + ca * along; val py = cy + sa * along
            val rr = r * (0.55f - 0.07f * kotlin.math.abs(k - 2))
            paint.shader = RadialGradient(px, py, rr, intArrayOf(gray(0.075f), gray(0.025f), 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(px, py, rr, paint)
        }
        paint.shader = null
        val n = (r * r / (u * u) * 1.6f).toInt().coerceIn(20_000, 420_000)
        val s1 = r * 0.22f; val s2 = r * 0.09f
        repeat(n) {
            val lx = gaussian() * r * 0.55f
            val ly = gaussian() * r * 0.28f
            val x = cx + lx * ca - ly * sa
            val y = cy + lx * sa + ly * ca
            val d = noise(x / s1 + 5f, y / s1 + 9f)
            val ridge = 1f - kotlin.math.abs(noise(x / s2 + 40f, y / s2 + 3f) * 2f - 1f)
            // Dust lane: a wavy line along the cloud's length
            val lane = kotlin.math.abs(ly - r * 0.08f * sin(lx / r * 4f)) / r
            val dust = ((lane - 0.02f) / 0.07f).coerceIn(0.12f, 1f)
            val p = (d * d * 1.3f + ridge * ridge * ridge * ridge * 0.7f) * dust
            if (rng.nextFloat() > p) return@repeat
            add(x, y, if (rng.nextFloat() < 0.82f) rng.nextInt(2) else 2 + rng.nextInt(2))
        }
    }

    /**
     * A spiral galaxy seen at an angle: a bright core, two arms winding out with dust lanes on their
     * inner edges and knots of stars, inside a faint disc. [squash] flattens it, [tiltDeg] turns it.
     */
    fun spiral(c: android.graphics.Canvas, cx: Float, cy: Float, r: Float, tiltDeg: Float, squash: Float) {
        val t = Math.toRadians(tiltDeg.toDouble())
        val ct = kotlin.math.cos(t).toFloat(); val st = kotlin.math.sin(t).toFloat()
        fun put(lx: Float, ly: Float, lvl: Int) {
            val y2 = ly * squash
            add(cx + lx * ct - y2 * st, cy + lx * st + y2 * ct, lvl)
        }
        // Glow of the disc and the core, flattened like the galaxy
        c.save()
        c.translate(cx, cy)
        c.rotate(tiltDeg)
        c.scale(1f, squash)
        paint.shader = RadialGradient(0f, 0f, r, intArrayOf(gray(0.09f), gray(0.03f), 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, r, paint)
        paint.shader = RadialGradient(0f, 0f, r * 0.22f, intArrayOf(gray(0.55f), gray(0.14f), 0), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, r * 0.22f, paint)
        paint.shader = null
        c.restore()
        // Bulge
        repeat((r * r / (u * u) * 0.12f).toInt().coerceIn(4000, 60_000)) {
            put(gaussian() * r * 0.09f, gaussian() * r * 0.09f, if (rng.nextFloat() < 0.6f) 1 else 2 + rng.nextInt(2))
        }
        // Arms
        val arms = (r * r / (u * u) * 0.5f).toInt().coerceIn(15_000, 260_000)
        repeat(arms) {
            val arm = rng.nextInt(2)
            val th = rng.nextFloat() * 3.4f * PI.toFloat()
            val rad = r * 0.1f * kotlin.math.exp(0.21f * th)
            if (rad > r) return@repeat
            val off = gaussian() * rad * 0.13f
            // Dust lane on the inner edge of the arm
            val rel = off / rad
            if (rel in -0.11f..-0.04f && rng.nextFloat() < 0.85f) return@repeat
            val ang = th + arm * PI.toFloat() + gaussian() * 0.06f
            val rr = rad + off
            val knot = noise(th * 2.2f + arm * 13f, 3f)
            val lvl = when {
                knot > 0.78f && rng.nextFloat() < 0.4f -> 3 + rng.nextInt(2)
                rng.nextFloat() < 0.85f -> rng.nextInt(2)
                else -> 2
            }
            put(kotlin.math.cos(ang) * rr, kotlin.math.sin(ang) * rr, lvl)
        }
        // Faint disc between the arms
        repeat((r * r / (u * u) * 0.08f).toInt().coerceIn(3000, 50_000)) {
            val rr = -kotlin.math.ln(rng.nextFloat().coerceAtLeast(1e-4f)) * r * 0.28f
            if (rr > r) return@repeat
            val ang = rng.nextFloat() * 2f * PI.toFloat()
            put(kotlin.math.cos(ang) * rr, kotlin.math.sin(ang) * rr, 0)
        }
    }

    /**
     * The Sun's corona round a moon of radius [moon] (the moon itself is drawn after [flush]): a bright
     * inner ring and long streamers whose strength varies with angle.
     */
    fun corona(c: android.graphics.Canvas, cx: Float, cy: Float, moon: Float) {
        paint.shader = RadialGradient(cx, cy, moon * 4.2f, intArrayOf(gray(0.5f), gray(0.16f), gray(0.04f), 0), floatArrayOf(0.22f, 0.3f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, moon * 4.2f, paint)
        paint.shader = null
        fun streamer(a: Float): Float {
            val n = noise(kotlin.math.cos(a) * 2.3f + 7f, kotlin.math.sin(a) * 2.3f + 7f)
            val fine = noise(kotlin.math.cos(a) * 9f + 3f, kotlin.math.sin(a) * 9f + 3f)
            return (0.2f + 0.8f * n * n * n) * (0.7f + 0.3f * fine)
        }
        val n = (moon * moon / (u * u) * 9f).toInt().coerceIn(20_000, 300_000)
        repeat(n) {
            val a = rng.nextFloat() * 2f * PI.toFloat()
            val s = streamer(a)
            // Brightness falls off steeply with distance; streamers reach much further out
            val reach = -kotlin.math.ln(rng.nextFloat().coerceAtLeast(1e-4f)) * moon * (0.25f + 1.6f * s)
            val rr = moon * 1.02f + reach
            if (rng.nextFloat() > 0.35f + 0.65f * s) return@repeat
            val lvl = if (reach < moon * 0.12f) 2 + rng.nextInt(2) else if (rng.nextFloat() < 0.8f) rng.nextInt(2) else 2
            add(cx + kotlin.math.cos(a) * rr, cy + kotlin.math.sin(a) * rr, lvl)
        }
    }

    /** [count] stars scattered over a rectangle. */
    fun scatter(count: Float, x0: Float, y0: Float, x1: Float, y1: Float) {
        repeat(count.toInt().coerceIn(500, 40_000)) {
            add(x0 + rng.nextFloat() * (x1 - x0), y0 + rng.nextFloat() * (y1 - y0), starLevel())
        }
    }

    fun starLevel(): Int {
        val r = rng.nextFloat()
        return when {
            r < 0.55f -> 2
            r < 0.85f -> 3
            r < 0.97f -> 4
            else -> 5
        }
    }

    /** Draws everything collected: levels 0–1 are grain, 2–3 small stars, 4–5 bigger ones. */
    fun flush(c: android.graphics.Canvas) {
        paint.shader = null
        paint.strokeCap = Paint.Cap.ROUND
        val sizes = floatArrayOf(0.45f, 0.55f, 0.6f, 0.85f, 1.25f, 1.8f)
        val alphas = floatArrayOf(0.22f, 0.38f, 0.55f, 0.8f, 0.92f, 1f)
        for (l in 0 until levels) {
            val list = pts[l]
            if (list.size == 0) continue
            paint.strokeWidth = (sizes[l] * u).coerceAtLeast(1f)
            paint.color = gray(alphas[l])
            c.drawPoints(list.data, 0, list.size, paint)
            list.size = 0
        }
    }

    fun gaussian(): Float {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return (kotlin.math.sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)).toFloat()
    }

    private fun gray(alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255f).toInt() shl 24) or 0xFFFFFF

    companion object {
        /** Smooth value noise in [0, 1]. */
        fun noise(x: Float, y: Float): Float {
            val xi = kotlin.math.floor(x).toInt(); val yi = kotlin.math.floor(y).toInt()
            val fx = x - xi; val fy = y - yi
            val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy)
            fun hsh(a: Int, b: Int): Float {
                var hh = a * 374761393 + b * 668265263
                hh = (hh xor (hh ushr 13)) * 1274126177
                return ((hh xor (hh ushr 16)) and 0xFFFF) / 65535f
            }
            val top = hsh(xi, yi) + (hsh(xi + 1, yi) - hsh(xi, yi)) * sx
            val bottom = hsh(xi, yi + 1) + (hsh(xi + 1, yi + 1) - hsh(xi, yi + 1)) * sx
            return top + (bottom - top) * sy
        }
    }

    /** A growable float array of x, y pairs for drawPoints. */
    private class FloatList {
        var data = FloatArray(1024)
        var size = 0
        fun add(x: Float, y: Float) {
            if (size + 2 > data.size) data = data.copyOf(data.size * 2)
            data[size++] = x; data[size++] = y
        }
    }
}

private fun noise(x: Float, y: Float) = StarGrain.noise(x, y)
