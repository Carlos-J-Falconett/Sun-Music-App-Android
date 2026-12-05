package com.sunmusic.app.ui.nowplaying

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Solar Flares visualizer.
 *
 * The disc is the Sun. Everything is drawn from soft glowing puffs added together (like fire), so
 * the edge reads as flame rather than lines:
 *  - Surface fire: flame tongues all round the edge that grow with the mids and highs, shedding rising blobs.
 *  - Arcs (bass): plasma loops that grow while the bass holds. One that climbs past the burst height
 *    breaks open: its plasma billows away as smoke-like debris with a flash and haze, and the region
 *    rests a moment before a new loop rises. If the bass lets go first, the loop sinks back.
 * Each band learns its own quiet floor and recent peak, so a quiet band shows nothing and a real
 * peak reaches full height.
 *
 * Geometry inside [SolarFlareState] is in limb units (the Sun's edge is radius 1, centre at 0,0), so
 * the dynamics and bursts are plain Kotlin and unit-testable; the draw code scales by the edge radius.
 */

/** Tunables, gathered so the on-device lab and the tests can adjust them in one place. */
internal object SolarTuning {
    /** Arc apex height (in reaches) at which it bursts. */
    var burstAt = 0.88f
    /** How fast an arc climbs toward its target height / sinks back (per second). */
    var arcRise = 2.6f
    var arcFall = 1.2f
    /** Seconds a region rests after a burst before a new loop can rise. */
    var arcCooldown = 1.0f
    /** Target arc height per unit of band level (in reaches). Above 1/[burstAt] strong bass bursts. */
    var arcGain = 1.25f
    /** Surface fire height (in reaches) at full level. */
    var furLength = 0.42f
    /** Band response (per second): rise and fall. */
    var attack = 30f
    var release = 8f
}

internal enum class FlareKind { ARC }

/** One active region on the limb, tied to one frequency band (0 = 38 Hz … 31 = 15.5 kHz). */
internal class FlareSite(
    val angle: Float, val band: Int, val kind: FlareKind, val seed: Float, val curl: Float,
    /** Per-region character so the loops are not identical petals: how strongly it reacts, how wide it spans. */
    val gain: Float = 1f, val width: Float = 0.62f
)

/** 8 bass arcs spaced round the Sun (the mids and highs drive the surface fire). */
internal val SOLAR_SITES: List<FlareSite> = run {
    val rnd = java.util.Random(0x501A7L)
    val arcBands = intArrayOf(0, 2, 4, 1, 6, 3, 8, 5)
    val kinds = arcBands.map { FlareKind.ARC to it }
    val n = kinds.size
    kinds.mapIndexed { k, (kind, band) ->
        FlareSite(
            angle = (-PI / 2.0).toFloat() + 2f * PI.toFloat() * k / n + (rnd.nextFloat() - 0.5f) * 0.12f,
            band = band,
            kind = kind,
            seed = rnd.nextFloat() * 10f,
            curl = (if (rnd.nextBoolean()) 1f else -1f) * (0.6f + rnd.nextFloat() * 0.6f),
            gain = 0.7f + rnd.nextFloat() * 0.5f,
            width = 0.4f + rnd.nextFloat() * 0.45f
        )
    }
}

private const val FIRE_COUNT = 96

/** Smoke-like debris and haze, in limb units. */
internal class SolarParticles(val capacity: Int = 260) {
    val x = FloatArray(capacity); val y = FloatArray(capacity)
    val vx = FloatArray(capacity); val vy = FloatArray(capacity)
    val size = FloatArray(capacity); val grow = FloatArray(capacity)
    val life = FloatArray(capacity); val age = FloatArray(capacity)
    val heat = FloatArray(capacity)
    /** Turning rate (rad/s): debris curls like the hooked plumes in a real eruption. */
    val spin = FloatArray(capacity)
    /** Sparks are tiny sharp points drawn with a motion streak; the rest are billowing smoke. */
    val spark = BooleanArray(capacity)
    var count = 0
        private set
    private var cursor = 0

    fun spawn(px: Float, py: Float, pvx: Float, pvy: Float, s: Float, g: Float, l: Float, h: Float, sp: Float = 0f, isSpark: Boolean = false) {
        val i = if (count < capacity) count++ else (cursor++ % capacity)
        x[i] = px; y[i] = py; vx[i] = pvx; vy[i] = pvy; size[i] = s; grow[i] = g; life[i] = l; age[i] = 0f; heat[i] = h; spin[i] = sp; spark[i] = isSpark
    }

    fun step(dt: Float) {
        val drag = exp(-dt * 0.9f)
        var i = 0
        while (i < count) {
            age[i] += dt
            if (age[i] >= life[i]) {
                val last = --count
                x[i] = x[last]; y[i] = y[last]; vx[i] = vx[last]; vy[i] = vy[last]
                size[i] = size[last]; grow[i] = grow[last]; life[i] = life[last]; age[i] = age[last]; heat[i] = heat[last]; spin[i] = spin[last]; spark[i] = spark[last]
                continue
            }
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
            if (spin[i] != 0f) {
                val c = cos(spin[i] * dt); val s = sin(spin[i] * dt)
                val nx = vx[i] * c - vy[i] * s
                vy[i] = vx[i] * s + vy[i] * c
                vx[i] = nx
            }
            vx[i] *= drag; vy[i] *= drag
            size[i] += grow[i] * dt
            i++
        }
    }

    fun clear() { count = 0 }
}

/** Point on an arc's spine, in limb units. [h] is the apex height in limb units, [u] runs foot to foot. */
internal fun arcPoint(site: FlareSite, h: Float, u: Float, lean: Float): Offset {
    val half = h * site.width + 0.035f
    val aA = site.angle - half
    val aB = site.angle + half
    val ctrl = 1f + h * 1.33f
    val w = 1f - u
    fun px(a: Float, r: Float) = cos(a) * r
    fun py(a: Float, r: Float) = sin(a) * r
    val c1a = aA + half * 0.35f + lean
    val c2a = aB - half * 0.35f + lean
    val x = px(aA, 1f) * w * w * w + px(c1a, ctrl) * 3f * w * w * u + px(c2a, ctrl) * 3f * w * u * u + px(aB, 1f) * u * u * u
    val y = py(aA, 1f) * w * w * w + py(c1a, ctrl) * 3f * w * w * u + py(c2a, ctrl) * 3f * w * u * u + py(aB, 1f) * u * u * u
    return Offset(x, y)
}

internal class SolarFlareState {
    val floor = FloatArray(32) { 0.2f }
    val ceil = FloatArray(32) { 0.5f }
    val shown = FloatArray(32)
    /** Per site: current arc height (in reaches) and when it may rise again. */
    val arcHeight = FloatArray(SOLAR_SITES.size)
    val arcRestUntil = FloatArray(SOLAR_SITES.size) { -1f }
    val particles = SolarParticles()
    /** Recent bursts: site angle, apex radius (limb units), time. */
    val flashes = ArrayList<FloatArray>(6)
    var bursts = 0
        private set
    var lastClock = Float.NaN
        private set
    private val rnd = java.util.Random(0xF1A2EL)

    fun level(band: Int): Float = maxOf(shown[band.coerceIn(0, 31)], shown[(band + 1).coerceAtMost(31)] * 0.8f)

    /**
     * Advances the Sun by one frame. [reachFrac] is the space beyond the edge in limb units;
     * [allowBursts] is false while paused / fading or with reduced motion.
     */
    fun update(levels: FloatArray, clock: Float, reachFrac: Float, allowBursts: Boolean, motion: Boolean) {
        val gap = clock - lastClock
        val dt = if (lastClock.isNaN() || gap <= 0f || gap > 0.5f) 1f / 60f else gap
        lastClock = clock
        val n = levels.size
        val floorDown = 1f - exp(-dt * 6f)
        val floorUp = 1f - exp(-dt * 0.4f)
        val ceilDown = 1f - exp(-dt * 0.35f)
        val attack = 1f - exp(-dt * SolarTuning.attack)
        val release = 1f - exp(-dt * SolarTuning.release)
        for (b in 0 until 32) {
            // The analyzer mirrors its 32 bands around 64 slots; read the right half.
            val lvl = if (n >= 32) levels[b] else if (n > 0) levels[b * n / 32] else 0f
            floor[b] += (lvl - floor[b]) * if (lvl < floor[b]) floorDown else floorUp
            ceil[b] = if (lvl > ceil[b]) lvl else ceil[b] + (maxOf(lvl, floor[b] + 0.15f) - ceil[b]) * ceilDown
            val range = (ceil[b] - floor[b]).coerceAtLeast(0.08f)
            val gate = 0.04f + range * 0.12f
            val norm = ((lvl - floor[b] - gate) / (range - gate).coerceAtLeast(0.05f)).coerceIn(0f, 1f)
            val target = norm * norm * 1.15f
            val s = shown[b]
            shown[b] = s + (target - s) * if (target > s) attack else release
        }

        SOLAR_SITES.forEachIndexed { i, site ->
            val v = level(site.band)
            when (site.kind) {
                FlareKind.ARC -> {
                    val target = if (clock < arcRestUntil[i]) 0f else v * SolarTuning.arcGain * site.gain
                    val rate = if (target > arcHeight[i]) SolarTuning.arcRise else SolarTuning.arcFall
                    arcHeight[i] += (target - arcHeight[i]) * (1f - exp(-dt * rate))
                    if (allowBursts && arcHeight[i] >= SolarTuning.burstAt) {
                        burst(site, arcHeight[i] * reachFrac, clock, motion)
                        arcHeight[i] = 0f
                        arcRestUntil[i] = clock + SolarTuning.arcCooldown
                    }
                }
            }
        }
        particles.step(dt)
        flashes.removeAll { clock - it[2] > 0.5f }
    }

    private fun spawnSmoke(x: Float, y: Float, vx: Float, vy: Float, s: Float, g: Float, l: Float, h: Float, spin: Float = 0f) =
        particles.spawn(x, y, vx, vy, s, g, l * (0.8f + rnd.nextFloat() * 0.4f), h, spin)

    /** The loop breaks open at its apex: the two halves fling outward and billow into smoke and haze. */
    private fun burst(site: FlareSite, hLimb: Float, clock: Float, motion: Boolean) {
        bursts++
        val lean = if (motion) 0.04f * sin(clock * 0.6f + site.seed) else 0f
        val pieces = 56
        // Each half of the broken loop curls away in its own direction
        val hook = (0.9f + rnd.nextFloat() * 0.8f) * site.curl.let { if (it < 0f) -1f else 1f }
        for (k in 0..pieces) {
            val u = k / pieces.toFloat()
            val p = arcPoint(site, hLimb, u, lean)
            val r = p.getDistance().coerceAtLeast(0.001f)
            val radial = Offset(p.x / r, p.y / r)
            val tangent = Offset(-radial.y, radial.x) * (if (u < 0.5f) -1f else 1f)
            val nearApex = 1f - kotlin.math.abs(u - 0.5f) * 2f
            // Billowing out and sideways along the limb, like the eruption in the reference
            val speed = (0.3f + 0.75f * nearApex) * (0.15f + hLimb)
            val spread = 0.7f + rnd.nextFloat() * 0.6f
            spawnSmoke(
                p.x + (rnd.nextFloat() - 0.5f) * 0.02f, p.y + (rnd.nextFloat() - 0.5f) * 0.02f,
                radial.x * speed + tangent.x * speed * spread,
                radial.y * speed + tangent.y * speed * spread,
                0.022f + 0.022f * nearApex, 0.085f + 0.06f * rnd.nextFloat(), 1.6f + nearApex, 0.6f + 0.4f * nearApex,
                spin = hook * (if (u < 0.5f) -1f else 1f) * (0.5f + nearApex)
            )
        }
        // A broad haze from the apex, like the blast in the reference
        val apex = arcPoint(site, hLimb, 0.5f, lean)
        val ar = apex.getDistance().coerceAtLeast(0.001f)
        repeat(10) {
            val a = site.angle + (rnd.nextFloat() - 0.5f) * 0.8f
            val sp = 0.12f + rnd.nextFloat() * 0.25f
            spawnSmoke(apex.x, apex.y, cos(a) * sp, sin(a) * sp, 0.08f, 0.14f, 2.0f, 0.4f, spin = hook * 0.4f)
        }
        // Bright sparks flung from the break, fastest near the top
        repeat(26) {
            val u = 0.2f + rnd.nextFloat() * 0.6f
            val p = arcPoint(site, hLimb, u, lean)
            val r = p.getDistance().coerceAtLeast(0.001f)
            val a = kotlin.math.atan2(p.y, p.x) + (rnd.nextFloat() - 0.5f) * 0.9f
            val sp = (0.5f + rnd.nextFloat() * 0.9f) * (0.2f + hLimb) * (0.6f + 0.4f * r)
            particles.spawn(p.x, p.y, cos(a) * sp, sin(a) * sp, 0.006f + rnd.nextFloat() * 0.004f, 0f,
                0.5f + rnd.nextFloat() * 0.6f, 1f, sp = hook * (rnd.nextFloat() - 0.3f) * 1.2f, isSpark = true)
        }
        flashes += floatArrayOf(site.angle, ar, clock)
    }
}

// ---- drawing ----

/**
 * The flare colours, from white-hot to cooled smoke. They are drawn additively, so they are fairly dark:
 * overlapping puffs build up toward the bright end like fire.
 */
internal class SolarPalette(val white: Color, val gold: Color, val orange: Color, val red: Color, val deep: Color) {
    companion object {
        val Sun = SolarPalette(
            white = Color(0xFFFFE6B0), gold = Color(0xFFE08A2A), orange = Color(0xFFC8501A),
            red = Color(0xFF8A2410), deep = Color(0xFF4A1008)
        )

        /**
         * The flares' colour for an album: a lighter shade of its main colour, so the arcs stand apart
         * from the surface fire without looking like a different colour.
         */
        fun flaresForCover(main: Color): SolarPalette {
            val c = com.sunmusic.app.ui.constellation.liftToMinimumLuminance(main, 0.18f)
            return fromCover(lerp(c, Color.White, 0.42f))
        }

        /** The album's colour as fire: its hot parts run toward white, its smoke toward dark. */
        fun fromCover(cover: Color): SolarPalette {
            val c = com.sunmusic.app.ui.constellation.liftToMinimumLuminance(cover, 0.18f)
            fun scale(x: Color, k: Float) = Color(x.red * k, x.green * k, x.blue * k)
            return SolarPalette(
                white = lerp(c, Color.White, 0.78f),
                gold = scale(lerp(c, Color.White, 0.38f), 0.9f),
                orange = scale(c, 0.8f),
                red = scale(c, 0.5f),
                deep = scale(c, 0.26f)
            )
        }
    }
}

private val tintCache = HashMap<Color, ColorFilter>()
private fun tint(c: Color): ColorFilter {
    if (tintCache.size > 96) tintCache.clear()
    return tintCache.getOrPut(c) { ColorFilter.tint(c, BlendMode.Modulate) }
}

private const val SPRITE = 128

private fun sprite(alphaAt: (Float) -> Float): ImageBitmap {
    val bmp = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ARGB_8888)
    val px = IntArray(SPRITE * SPRITE)
    for (y in 0 until SPRITE) for (x in 0 until SPRITE) {
        val dx = (x + 0.5f) / SPRITE * 2f - 1f
        val dy = (y + 0.5f) / SPRITE * 2f - 1f
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        val a = if (d >= 1f) 0f else alphaAt(d).coerceIn(0f, 1f)
        px[y * SPRITE + x] = ((a * 255f).roundToInt() shl 24) or 0xFFFFFF
    }
    bmp.setPixels(px, 0, SPRITE, 0, 0, SPRITE, SPRITE)
    return bmp.asImageBitmap()
}

/** Soft glow: fades all the way from the centre. Only for haze and halos. */
private val glowSprite: ImageBitmap by lazy { sprite { d -> (1f - d).pow(1.7f) } }

/** Flame body: a solid centre with a short, defined falloff, so shapes keep a crisp edge. */
private val bodySprite: ImageBitmap by lazy {
    sprite { d ->
        val x = ((1f - d) / 0.42f).coerceIn(0f, 1f)
        x * x * (3f - 2f * x)
    }
}

private fun DrawScope.blot(sprite: ImageBitmap, c: Offset, radius: Float, color: Color, alpha: Float) {
    if (alpha <= 0.01f || radius < 0.5f) return
    val d = (radius * 2f).roundToInt().coerceAtLeast(2)
    drawImage(
        sprite,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(SPRITE, SPRITE),
        dstOffset = IntOffset((c.x - d / 2f).roundToInt(), (c.y - d / 2f).roundToInt()),
        dstSize = IntSize(d, d),
        alpha = alpha.coerceAtMost(1f),
        colorFilter = tint(color),
        blendMode = BlendMode.Plus
    )
}

private fun DrawScope.glow(c: Offset, radius: Float, color: Color, alpha: Float) = blot(glowSprite, c, radius, color, alpha)
private fun DrawScope.body(c: Offset, radius: Float, color: Color, alpha: Float) = blot(bodySprite, c, radius, color, alpha)

/** Reused paths for the fine filaments (drawing happens on the UI thread only). */
private val hotThreads by lazy { Path() }
private val warmThreads by lazy { Path() }
private val sparkTrails by lazy { Path() }

private fun DrawScope.threads(path: Path, color: Color, alpha: Float, width: Float) {
    if (path.isEmpty || alpha <= 0.01f) return
    drawPath(
        path, color, alpha.coerceAtMost(1f),
        style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round),
        blendMode = BlendMode.Plus
    )
}

/**
 * Draws the Sun's flares around a disc whose rim is at [ringRadius] (px) from [center], using all the
 * space the canvas leaves beyond it. [expansion] fades everything while paused. [palette] colours the
 * Sun's surface (glow, fire, rim) and [flarePalette] the arcs and what they throw off; with album
 * colours they are the cover's main and contrasting colours so the flares stand out.
 */
internal fun DrawScope.drawSolarFlares(
    state: SolarFlareState,
    levels: FloatArray,
    expansion: Float,
    center: Offset,
    ringRadius: Float,
    clock: Float,
    reducedMotion: Boolean,
    palette: SolarPalette = SolarPalette.Sun,
    flarePalette: SolarPalette = palette
) {
    val limb = ringRadius + 2.dp.toPx()
    val reachPx = (size.minDimension / 2f - limb).coerceAtLeast(20.dp.toPx())
    val reachFrac = reachPx / limb
    val e = expansion
    state.update(levels, clock, reachFrac, allowBursts = !reducedMotion && e > 0.5f, motion = !reducedMotion)
    val t = if (reducedMotion) 0f else clock
    val pal = palette
    fun at(p: Offset) = center + p * limb
    val unit = limb
    val hair = 0.7.dp.toPx()

    var total = 0f
    for (b in 0 until 32) total += state.shown[b]
    val energy = (total / 32f).coerceIn(0f, 1f)

    // 1. Corona glow, always there, swelling with the music (clear over the disc itself)
    val coronaR = limb + reachPx * (0.3f + 0.4f * energy * e)
    val f0 = (ringRadius / coronaR).coerceIn(0f, 0.98f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            (f0 - 0.005f).coerceAtLeast(0f) to Color.Transparent,
            f0 to pal.gold.copy(alpha = 0.5f),
            (f0 + (1f - f0) * 0.2f) to pal.orange.copy(alpha = 0.3f + 0.2f * energy * e),
            (f0 + (1f - f0) * 0.55f) to pal.red.copy(alpha = 0.1f + 0.1f * energy * e),
            1f to Color.Transparent,
            center = center, radius = coronaR
        ),
        radius = coronaR, center = center
    )

    // 2. Surface fire: wavering flame tongues all round the edge that grow taller and wider with
    //    the mids and highs, with blobs of flame breaking off their tips and rising away.
    for (j in 0 until FIRE_COUNT) {
        val a0 = 2f * PI.toFloat() * j / FIRE_COUNT + 0.03f * sin(j * 7.3f)
        val lv = state.level(12 + (j * 7) % 20)
        val own = 0.55f + 0.45f * frac(sin(j * 12.9898f) * 43758.547f)
        val flick = 0.8f + 0.2f * sin(t * 6.1f + j * 2.17f) * sin(t * 2.3f + j * 0.91f)
        val grow = 0.25f + 0.75f * lv * e
        val height = (0.07f + SolarTuning.furLength * reachFrac * 1.3f * grow) * own * flick
        val width = unit * (0.05f + 0.035f * grow) * (0.7f + 0.3f * own)
        val fade = 0.65f + 0.35f * e
        val dir = if (j % 2 == 0) 1f else -1f
        // Overlapping puffs along the tongue, so it is one continuous flame rather than beads
        for (k in 0 until 8) {
            val u = k / 7f
            // Fire sways more toward its tip
            val sway = dir * u * u * (0.035f + 0.05f * sin(t * 3.7f + j * 1.3f + u * 2.5f))
            val a = a0 + sway
            val c = at(Offset(cos(a), sin(a)) * (1f - 0.02f + height * u))
            val rad = width * (1f - 0.78f * u)
            if (k % 2 == 0 && k < 6) glow(c, rad * 2f, pal.red, 0.12f * fade)
            val col = when { u < 0.3f -> pal.gold; u < 0.75f -> pal.orange; else -> pal.red }
            body(c, rad, col, (0.32f - 0.12f * u) * fade)
        }
        // A blob of flame leaves the tip, rises, shrinks and cools
        val phase = frac(t * (0.9f + 0.6f * own) + j * 0.618f)
        val ua = 0.7f + phase * 0.9f
        val a = a0 + dir * (0.05f + 0.03f * sin(t * 2.9f + j)) * ua
        val c = at(Offset(cos(a), sin(a)) * (1f + height * ua))
        glow(c, width * 0.9f * (1f - phase), if (phase < 0.4f) pal.orange else pal.red, 0.5f * (1f - phase) * grow * fade)
    }

    val fp = flarePalette
    // 3. Arcs: soft glow underneath, crisp bodies, and braided bright strands, in the flare colour
    val hot = hotThreads
    val warm = warmThreads
    hot.reset(); warm.reset()
    SOLAR_SITES.forEachIndexed { i, site ->
        when (site.kind) {
            FlareKind.ARC -> {
                val h = state.arcHeight[i] * e
                if (h < 0.03f) return@forEachIndexed
                val hLimb = h * reachFrac
                val lean = 0.04f * sin(t * 0.6f + site.seed)
                // Strain before bursting: the loop swells and brightens near the top
                val strain = ((h / SolarTuning.burstAt - 0.75f) / 0.25f).coerceIn(0f, 1f)
                val fade = minOf(1f, h * 3f)
                val steps = 44
                val thick = 0.032f + 0.06f * hLimb
                for (k in 0..steps) {
                    val u = k / steps.toFloat()
                    val p = arcSpine(site, hLimb, u, lean, t)
                    val apexness = 1f - kotlin.math.abs(u - 0.5f) * 2f
                    val rad = unit * thick * (0.7f + 0.3f * sin(t * 3f + u * 9f + site.seed)) * (1f + 0.4f * strain * apexness)
                    if (k % 2 == 0) glow(at(p), rad * 2.4f, fp.red, (0.16f + 0.1f * strain) * fade)
                    body(at(p), rad, fp.orange, 0.24f * fade)
                }
                // Magnetic strands: three threads braided along the loop
                for (strand in 0 until 3) {
                    val path = if (strand == 1) hot else warm
                    for (k in 0..steps) {
                        val u = k / steps.toFloat()
                        val spine = arcSpine(site, hLimb, u, lean, t)
                        val r = spine.getDistance().coerceAtLeast(0.001f)
                        val off = thick * (0.5f * (strand - 1) + 0.28f * sin(u * 13f + t * 2.2f + strand * 2.1f + site.seed))
                        val p = at(spine + Offset(-spine.y / r, spine.x / r) * off * 0.6f + Offset(spine.x / r, spine.y / r) * off * 0.4f)
                        if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                }
                if (strain > 0f) body(at(arcSpine(site, hLimb, 0.5f, lean, t)), unit * thick * 1.2f, fp.white, 0.35f * strain * fade)
                // Bright footpoints
                for (u in floatArrayOf(0f, 1f)) body(at(arcPoint(site, hLimb, u, lean)), unit * 0.035f, fp.gold, 0.6f * fade)
            }
        }
    }
    threads(warm, fp.gold, 0.5f, hair * 1.3f)
    threads(hot, fp.white, 0.55f, hair)

    // 4. Debris, haze and sparks from bursts: smoke cools from gold to deep red as it billows out
    val ps = state.particles
    val trails = sparkTrails
    trails.reset()
    // Smoke may drift a little past the visualizer's own space (nothing clips it), then fades out
    // softly before it can wander over the rest of the screen
    val edge = size.minDimension / 2f / limb + 0.32f
    for (i in 0 until ps.count) {
        val life = ps.age[i] / ps.life[i]
        val c = at(Offset(ps.x[i], ps.y[i]))
        val dist = kotlin.math.sqrt(ps.x[i] * ps.x[i] + ps.y[i] * ps.y[i])
        val gap = edge - dist
        if (gap <= 0f) continue
        val room = (gap / 0.25f).coerceIn(0f, 1f)
        // Near the edge a puff shrinks to fit, so it fades out round instead of being cut off
        val fit = minOf(ps.size[i], gap / 1.8f)
        if (ps.spark[i]) {
            val a = (1f - life) * e * room
            body(c, unit * fit * 1.6f, fp.white, a)
            // A short streak behind it, along its motion
            val tail = at(Offset(ps.x[i] - ps.vx[i] * 0.06f, ps.y[i] - ps.vy[i] * 0.06f))
            trails.moveTo(tail.x, tail.y); trails.lineTo(c.x, c.y)
            continue
        }
        val heat = ps.heat[i] * (1f - life)
        val col = when {
            heat > 0.6f -> fp.gold
            heat > 0.35f -> fp.orange
            heat > 0.15f -> fp.red
            else -> fp.deep
        }
        val alpha = (1f - life).pow(1.3f) * 0.45f * e * room
        glow(c, unit * fit * 1.8f, fp.deep, alpha * 0.5f)
        // Big haze stays soft; smaller debris keeps a defined body
        if (fit > 0.07f) { glow(c, unit * fit * 1.2f, col, alpha * 0.5f); continue }
        body(c, unit * fit, col, alpha * 0.6f)
        // A hot knot inside the young debris keeps it textured instead of a plain blur
        if (heat > 0.4f) body(c, unit * fit * 0.4f, fp.gold, alpha * heat)
    }
    threads(trails, fp.gold, 0.7f * e, hair)

    // 5. Flashes where loops tore open
    for (f in state.flashes) {
        val age = (clock - f[2]) / 0.5f
        val c = at(Offset(cos(f[0]), sin(f[0])) * f[1])
        glow(c, unit * (0.12f + 0.2f * age), fp.white, (1f - age) * 0.8f)
        body(c, unit * 0.04f * (1f - age), fp.white, (1f - age))
    }

    // 6. The bright rim of the Sun
    drawCircle(pal.orange.copy(alpha = 0.7f), limb - 1.dp.toPx(), center, style = Stroke(3.dp.toPx()))
    drawCircle(pal.white.copy(alpha = 0.5f + 0.3f * energy * e), limb - 1.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
}

/** An arc's spine with its writhing turbulence applied (limb units). */
private fun arcSpine(site: FlareSite, hLimb: Float, u: Float, lean: Float, t: Float): Offset {
    val p = arcPoint(site, hLimb, u, lean)
    val r = p.getDistance().coerceAtLeast(0.001f)
    val tw = sin(t * 1.8f + u * 10f + site.seed) * 0.014f * (1f + hLimb * 3f)
    return p + Offset(-p.y / r, p.x / r) * tw * 0.6f + Offset(p.x / r, p.y / r) * tw * 0.4f
}

private fun frac(v: Float): Float = (v % 1f).let { if (it < 0f) it + 1f else it }
