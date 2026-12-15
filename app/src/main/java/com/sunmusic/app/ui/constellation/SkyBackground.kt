package com.sunmusic.app.ui.constellation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Black-and-white starfield, Milky Way, nebulae, galaxies and star clusters baked once into a bitmap (guide §4 "Background", §12 "Bake the
 * background"). They never animate, so the sky only ever draws this one image under the camera.
 */
object SkyBackground {
    /** Pixels per world unit of the baked image; drawn scaled under the camera. */
    const val BAKE_SCALE = 0.6f

    private val lock = Any()
    // The last baked image with the world size it covers. A smaller sky (e.g. Favorites) reuses it, cropped,
    // so switching filters never bakes a second big bitmap.
    private class Baked(val w: Int, val h: Int, val image: ImageBitmap)
    @Volatile private var cached: Baked? = null

    /** Drops the baked library background; it is baked again the next time the sky opens. */
    fun trimMemory() { cached = null }

    private fun Baked.covers(worldW: Float, worldH: Float) = w >= worldW.toInt() && h >= worldH.toInt()

    /** Image covering at least this world size; draw only its top-left world-size part (see [srcSizeFor]). */
    fun peek(worldW: Float, worldH: Float): ImageBitmap? = cached?.takeIf { it.covers(worldW, worldH) }?.image

    fun bake(worldW: Float, worldH: Float): ImageBitmap {
        cached?.let { if (it.covers(worldW, worldH)) return it.image }
        synchronized(lock) {
            cached?.let { if (it.covers(worldW, worldH)) return it.image }
            val img = render(worldW, worldH).asImageBitmap()
            cached = Baked(worldW.toInt(), worldH.toInt(), img)
            return img
        }
    }

    /** The part of [image] that belongs to a world of this size. */
    fun srcSizeFor(image: ImageBitmap, worldW: Float, worldH: Float) = androidx.compose.ui.unit.IntSize(
        (worldW * BAKE_SCALE).toInt().coerceIn(1, image.width),
        (worldH * BAKE_SCALE).toInt().coerceIn(1, image.height)
    )

    private fun render(worldW: Float, worldH: Float): Bitmap {
        val s = BAKE_SCALE
        val bmp = Bitmap.createBitmap((worldW * s).toInt(), (worldH * s).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(android.graphics.Color.BLACK)
        c.scale(s, s)
        // Black-and-white grain, the same style as Now Playing: the smallest grain is one baked pixel.
        val g = StarGrain(Random(0x5EA7L), 1f / s, worldW, worldH)
        // Deep-sky objects first, so the stars sit on top of them.
        DeepSky.paint(c, worldW, worldH, Random(0xDEE95L), g)
        // Milky Way along y = 0.85 H − 0.55 x, past both edges.
        g.milkyWay(
            c,
            center = { t -> val x = worldW * (-0.1f + 1.2f * t); androidx.compose.ui.geometry.Offset(x, 0.85f * worldH - 0.55f * x) },
            width = 560f,
            length = worldW * 1.2f * 1.14f
        )
        // Stars: about one per 1,300 square units.
        g.scatter(worldW * worldH / 1300f, 0f, 0f, worldW, worldH)
        g.flush(c)
        return bmp
    }

    internal fun gaussian(rng: Random): Float {
        // Box–Muller
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return (sqrt(-2.0 * ln(u1)) * cos(2.0 * Math.PI * u2)).toFloat()
    }

    internal fun argb(alpha: Float, rgb: Int): Int =
        ((alpha.coerceIn(0f, 1f) * 255f).toInt() shl 24) or (rgb and 0xFFFFFF)
}

@Composable
internal fun rememberSkyBackground(worldW: Float, worldH: Float): ImageBitmap? {
    val initial = remember(worldW, worldH) { SkyBackground.peek(worldW, worldH) }
    val img by produceState(initial, worldW, worldH) {
        if (value == null) {
            value = withContext(Dispatchers.Default) { SkyBackground.bake(worldW, worldH) }
        }
    }
    return img
}

/**
 * The sky's deep-sky objects in black and white, placed by a seeded random walk so every library gets
 * the same sky: nebulae as clouds of grain, spiral and elliptical galaxies, globular and open clusters,
 * and small planetary-nebula rings. Faint enough that constellations, names and lines stay the focus.
 */
private object DeepSky {
    private class Spot(val x: Float, val y: Float, val r: Float)

    fun paint(c: Canvas, w: Float, h: Float, rng: Random, g: StarGrain) {
        val area = w * h
        val taken = mutableListOf<Spot>()
        fun spot(r: Float): Spot? {
            repeat(40) {
                val x = r * 0.6f + rng.nextFloat() * (w - r * 1.2f)
                val y = r * 0.6f + rng.nextFloat() * (h - r * 1.2f)
                if (taken.none { kotlin.math.hypot(it.x - x, it.y - y) < (it.r + r) * 0.8f }) return Spot(x, y, r).also { taken += it }
            }
            return null
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun white(a: Float) = SkyBackground.argb(a, 0xFFFFFF)

        // Nebulae: grain clouds, a few lobes each so they are not perfect circles.
        repeat((area / 1_400_000f).toInt().coerceIn(3, 9)) {
            val sp = spot(300f + rng.nextFloat() * 260f) ?: return@repeat
            repeat(2 + rng.nextInt(3)) { k ->
                val dx = if (k == 0) 0f else SkyBackground.gaussian(rng) * sp.r * 0.35f
                val dy = if (k == 0) 0f else SkyBackground.gaussian(rng) * sp.r * 0.35f
                g.cloud(c, sp.x + dx, sp.y + dy, sp.r * (if (k == 0) 0.8f else 0.45f + rng.nextFloat() * 0.25f), 0.05f)
            }
        }
        // Spiral galaxies: a bright core and two grain arms
        repeat((area / 3_000_000f).toInt().coerceIn(2, 5)) {
            val sp = spot(120f + rng.nextFloat() * 70f) ?: return@repeat
            val r = sp.r * 0.7f
            val rot = rng.nextFloat() * PI.toFloat()
            val squash = 0.35f + rng.nextFloat() * 0.45f
            val twist = if (rng.nextBoolean()) 1f else -1f
            fun place(lx: Float, ly: Float): Pair<Float, Float> {
                val sy = ly * squash
                return (sp.x + lx * cos(rot) - sy * kotlin.math.sin(rot)) to (sp.y + lx * kotlin.math.sin(rot) + sy * cos(rot))
            }
            for (arm in 0 until 2) {
                var t = 0f
                while (t < 3.4f) {
                    val rad = r * 0.12f * kotlin.math.exp(0.62f * t)
                    if (rad > r) break
                    val a = arm * PI.toFloat() + twist * t
                    repeat(14) {
                        val (x, y) = place(cos(a) * rad + SkyBackground.gaussian(rng) * r * 0.05f, kotlin.math.sin(a) * rad + SkyBackground.gaussian(rng) * r * 0.05f)
                        g.add(x, y, rng.nextInt(2))
                    }
                    t += 0.06f
                }
            }
            paint.shader = RadialGradient(sp.x, sp.y, r * 0.25f, intArrayOf(white(0.55f), white(0.12f), 0), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(sp.x, sp.y, r * 0.25f, paint)
            paint.shader = null
        }
        // Elliptical galaxies: small fuzzy ovals
        repeat((area / 2_500_000f).toInt().coerceIn(2, 6)) {
            val sp = spot(60f) ?: return@repeat
            c.save()
            c.rotate(rng.nextFloat() * 180f, sp.x, sp.y)
            c.scale(1f, 0.45f + rng.nextFloat() * 0.35f, sp.x, sp.y)
            val r = 26f + rng.nextFloat() * 22f
            paint.shader = RadialGradient(sp.x, sp.y, r, intArrayOf(white(0.38f), white(0.10f), 0), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(sp.x, sp.y, r, paint)
            paint.shader = null
            c.restore()
        }
        // Globular clusters: dense balls of stars
        repeat((area / 2_800_000f).toInt().coerceIn(2, 5)) {
            val sp = spot(70f) ?: return@repeat
            paint.shader = RadialGradient(sp.x, sp.y, 34f, intArrayOf(white(0.22f), 0), null, Shader.TileMode.CLAMP)
            c.drawCircle(sp.x, sp.y, 34f, paint)
            paint.shader = null
            repeat(260) {
                val d = kotlin.math.abs(SkyBackground.gaussian(rng)) * 12f
                val a = rng.nextFloat() * 2f * PI.toFloat()
                g.add(sp.x + cos(a) * d, sp.y + kotlin.math.sin(a) * d, 1 + rng.nextInt(3))
            }
        }
        // Open clusters: a loose handful of bright stars
        repeat((area / 2_000_000f).toInt().coerceIn(3, 8)) {
            val sp = spot(80f) ?: return@repeat
            repeat(9 + rng.nextInt(8)) {
                g.add(sp.x + SkyBackground.gaussian(rng) * 26f, sp.y + SkyBackground.gaussian(rng) * 20f, 4 + rng.nextInt(2))
            }
        }
        // Planetary nebulae: tiny grey rings
        repeat((area / 4_000_000f).toInt().coerceIn(1, 4)) {
            val sp = spot(50f) ?: return@repeat
            val r = 14f + rng.nextFloat() * 8f
            c.save()
            c.rotate(rng.nextFloat() * 180f, sp.x, sp.y)
            c.scale(1f, 0.75f + rng.nextFloat() * 0.25f, sp.x, sp.y)
            paint.shader = RadialGradient(sp.x, sp.y, r * 1.6f,
                intArrayOf(white(0.06f), white(0.06f), white(0.45f), white(0.15f), 0),
                floatArrayOf(0f, 0.45f, 0.62f, 0.75f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(sp.x, sp.y, r * 1.6f, paint)
            paint.shader = null
            c.restore()
            g.add(sp.x, sp.y, 4)
        }
    }
}
