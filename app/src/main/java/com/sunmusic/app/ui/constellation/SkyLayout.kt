package com.sunmusic.app.ui.constellation

import java.text.Normalizer
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Constellation sky's world layout (guide §4): pure Kotlin, no Compose, so it can be unit tested.
 *
 * Every artist becomes a constellation inside its A–Z region; every album one star. Placement is
 * seeded by the artist's identity, so the same library always produces the same sky.
 */

/** Axis-aligned box in world units. */
data class WorldRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    fun contains(x: Float, y: Float) = x in left..right && y in top..bottom
    fun pad(p: Float) = WorldRect(left - p, top - p, right + p, bottom + p)
    fun union(o: WorldRect) = WorldRect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
}

/** Minimal description of an album the layout needs; keeps the engine independent of the app models. */
/** [addedAt] (when it reached the library) orders albums released in the same year. */
data class SkyAlbumInput(val key: String, val title: String, val year: Int?, val trackCount: Int, val addedAt: Long = 0L)

data class SkyArtistInput(
    val id: String,
    val name: String,
    val albums: List<SkyAlbumInput>,
    val customShape: String? = null
)

/** One star. [albumIndex] indexes the artist's albums, newest first. */
data class SkyStar(val albumIndex: Int, val x: Float, val y: Float, val diameter: Float)

data class SkyConstellation(
    val artistId: String,
    val name: String,
    val letter: Char,
    /** Albums newest first: by year (latest first, unknown years last), then most recently added. */
    val albums: List<SkyAlbumInput>,
    /** Stars drawn in the sky: the newest [SpaceConstants.MAX_SKY_STARS] albums, newest first. */
    val stars: List<SkyStar>,
    /** Lines between stars, as indices into [stars]; the shape decides them (chain, loop, branches…). */
    val edges: List<Pair<Int, Int>>,
    /** The same lines for the artist view, as album indices (extra albums hang off the last star). */
    val albumEdges: List<Pair<Int, Int>>,
    /** Positions for every album (sky stars plus extra albums placed only for the artist view), by album index. */
    val artistViewPositions: List<Pair<Float, Float>>,
    val anchorX: Float,
    val anchorY: Float,
    /** Second spot kept for API compatibility; sky labels remain statically pinned at [anchorX]/[anchorY]. */
    val altAnchorX: Float,
    val altAnchorY: Float,
    val hitBox: WorldRect,
    /** Non-overlapping world-space box permanently reserved for this artist's name tag. */
    val labelBox: WorldRect = WorldRect(
        anchorX - SkyLayoutEngine.labelSize(name).first / 2f,
        anchorY - SkyLayoutEngine.labelSize(name).second / 2f,
        anchorX + SkyLayoutEngine.labelSize(name).first / 2f,
        anchorY + SkyLayoutEngine.labelSize(name).second / 2f
    ),
    /** The themed motif rendered for this constellation, or null if using a procedural star figure. */
    val motif: ConstellationMotif? = null
) {
    /** Bounding box of every album position, at least 60 × 60, used to fit the artist view. */
    val starBox: WorldRect
        get() {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            artistViewPositions.forEach { (x, y) -> l = min(l, x); t = min(t, y); r = max(r, x); b = max(b, y) }
            val cx = (l + r) / 2f; val cy = (t + b) / 2f
            val w = max(r - l, 60f); val h = max(b - t, 60f)
            return WorldRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        }

    val skyStarBox: WorldRect
        get() {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            stars.forEach { l = min(l, it.x); t = min(t, it.y); r = max(r, it.x); b = max(b, it.y) }
            return WorldRect(l, t, r, b)
        }
}

data class SkyRegion(val letter: Char, val rect: WorldRect)

data class SkyLayout(
    val worldWidth: Float,
    val worldHeight: Float,
    val regions: List<SkyRegion>,
    val constellations: List<SkyConstellation>
) {
    val lettersPresent: List<Char> by lazy {
        constellations.map { it.letter }.distinct().sortedBy { letterOrder(it) }
    }

    fun regionBox(letter: Char): WorldRect? =
        regions.filter { it.letter == letter }.map { it.rect }.reduceOrNull { a, b -> a.union(b) }

    companion object {
        val EMPTY = SkyLayout(SpaceConstants.WORLD_W, SpaceConstants.WORLD_H, emptyList(), emptyList())
    }
}

object SpaceConstants {
    const val WORLD_W = 3120f
    const val WORLD_H = 2300f
    const val REGION_W = 520f
    const val REGION_H = 460f
    const val GRID_COLUMNS = 6
    /** Empty sky kept around the content so no constellation sits on the edge of the world. */
    const val WORLD_MARGIN_X = 360f
    const val WORLD_MARGIN_Y = 400f
    const val STEP_MIN = 72f
    const val STEP_MAX = 100f
    const val MIN_SPACING = 76f
    const val FIRST_STAR_SPACING = 90f
    const val MAX_SKY_STARS = 12
    const val SCALE_MIN = 0.30f
    // The guide stops at 1.40; we zoom further so constellations open up into their album covers.
    const val SCALE_MAX = 2.40f
    const val DEFAULT_SCALE = 0.62f
    /** Maximum screen width of a constellation name tag pill (dp); keeps even long names inside their cell. */
    const val MAX_TAG_WIDTH_DP = 220f

    const val GLIDE_MS = 1400
    const val SEARCH_LETTER_PAUSE_MS = 1100L
    const val LEVEL_ZOOM_MS = 1250
    const val DISC_SPIN_MS = 4000
}

/** Region letters in order: A–Z, then '#' for names starting with a digit or symbol. */
internal const val REGION_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#"

internal fun letterOrder(c: Char): Int = REGION_LETTERS.indexOf(c).let { if (it < 0) REGION_LETTERS.length else it }

/** Name without a leading "The " and with accents folded: "The Low Orbit" → "low orbit", "Élan" → "elan". */
fun skySortKey(name: String): String {
    val trimmed = name.trim()
    val withoutThe = if (trimmed.length > 4 && trimmed.startsWith("the ", ignoreCase = true)) trimmed.substring(4) else trimmed
    val folded = Normalizer.normalize(withoutThe, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
    return folded.lowercase().trim()
}

fun skyLetter(name: String): Char {
    val c = skySortKey(name).firstOrNull()?.uppercaseChar() ?: return '#'
    return if (c in 'A'..'Z') c else '#'
}

/** Star core diameter in world units: round(4 + 0.45 × songs). */
fun starDiameter(songs: Int): Float = (4f + 0.45f * songs).roundToInt().toFloat()

/** A stable 64-bit seed from the artist id (FNV-1a), the same on every device and launch. */
internal fun stableSeed(id: String): Long {
    var h = -0x340d631b7bdddcdbL
    id.forEach { ch ->
        h = h xor ch.code.toLong()
        h *= 0x100000001b3L
    }
    return h
}

/**
 * Everything already placed in the sky (stars and name boxes), bucketed in a coarse grid so collision
 * checks only look at the neighbourhood instead of the whole library.
 */
internal class Occupancy {
    private val cell = 128f
    private val stars = HashMap<Long, MutableList<FloatArray>>()
    private val labels = HashMap<Long, MutableList<WorldRect>>()

    private fun key(gx: Int, gy: Int) = (gx.toLong() shl 32) or (gy.toLong() and 0xffffffffL)
    private fun g(v: Float) = kotlin.math.floor(v / cell).toInt()

    fun addStar(x: Float, y: Float) {
        stars.getOrPut(key(g(x), g(y))) { ArrayList() } += floatArrayOf(x, y)
    }

    fun addLabel(r: WorldRect) {
        for (gx in g(r.left)..g(r.right)) for (gy in g(r.top)..g(r.bottom)) labels.getOrPut(key(gx, gy)) { ArrayList() } += r
    }

    /** No star within [spacing] and not inside any name box (padded by 14). */
    fun starFree(x: Float, y: Float, spacing: Float): Boolean {
        val reach = max(spacing, 14f)
        for (gx in g(x - reach)..g(x + reach)) for (gy in g(y - reach)..g(y + reach)) {
            stars[key(gx, gy)]?.forEach { if (hypot(it[0] - x, it[1] - y) < spacing) return false }
        }
        labels[key(g(x), g(y))]?.forEach { if (it.pad(14f).contains(x, y)) return false }
        for (gx in g(x - 14f)..g(x + 14f)) for (gy in g(y - 14f)..g(y + 14f)) {
            labels[key(gx, gy)]?.forEach { if (it.pad(14f).contains(x, y)) return false }
        }
        return true
    }

    /** No other name box overlaps [b] and no star sits inside it (padded by 6). */
    fun labelFree(b: WorldRect): Boolean {
        val padded = b.pad(6f)
        for (gx in g(padded.left)..g(padded.right)) for (gy in g(padded.top)..g(padded.bottom)) {
            labels[key(gx, gy)]?.forEach { o ->
                if (o.left < b.right && b.left < o.right && o.top < b.bottom && b.top < o.bottom) return false
            }
            stars[key(gx, gy)]?.forEach { if (padded.contains(it[0], it[1])) return false }
        }
        return true
    }
}

/** Constellation figures: chosen per artist (seeded), so the sky is not a field of identical wiggles. */
internal enum class ConstellationShape { WALK, ZIGZAG, ARC, LOOP, DIPPER, BRANCH }

object SkyLayoutEngine {

    /** Scale the name reservation is sized for: at the default zoom no two names touch. */
    private const val LABEL_SCALE = SpaceConstants.DEFAULT_SCALE

    /**
     * Estimated name-tag size in world units (pill: 10 + dot 7 + gap 6 + text + 10 dp, 26 dp tall),
     * accounting for wide / CJK glyphs and capped to [SpaceConstants.MAX_TAG_WIDTH_DP] so every
     * artist gets a guaranteed non-overlapping static world box inside its region cell.
     */
    internal fun labelSize(name: String): Pair<Float, Float> {
        var textWidthDp = 0f
        for (ch in name) {
            textWidthDp += when {
                ch.code >= 0x2E80 -> 13.5f // CJK / Kana / Hangul wide glyphs
                ch == 'W' || ch == 'M' || ch == 'm' || ch == 'w' -> 9.0f
                ch.isUpperCase() -> 8.2f
                ch == 'i' || ch == 'l' || ch == 'I' || ch == ' ' || ch == '.' || ch == '\'' -> 4.5f
                else -> 7.4f
            }
        }
        val pillWidthDp = (33f + textWidthDp).coerceAtMost(SpaceConstants.MAX_TAG_WIDTH_DP)
        return (pillWidthDp / LABEL_SCALE + 14f) to (26f / LABEL_SCALE + 14f)
    }

    fun compute(artists: List<SkyArtistInput>): SkyLayout {
        val byLetter = artists
            .filter { it.albums.isNotEmpty() }
            .groupBy { skyLetter(it.name) }

        // Letter areas are packed in reading order into a 6-column grid: only letters that have artists get
        // one, and a crowded letter takes the next cells, so each letter's artists stay together and the
        // sky has no empty letter areas to fly across.
        var nextCell = 0
        fun cellRect(i: Int): WorldRect {
            val col = i % SpaceConstants.GRID_COLUMNS
            val row = i / SpaceConstants.GRID_COLUMNS
            return WorldRect(
                col * SpaceConstants.REGION_W, row * SpaceConstants.REGION_H,
                (col + 1) * SpaceConstants.REGION_W, (row + 1) * SpaceConstants.REGION_H
            )
        }
        val regionCells = mutableListOf<Pair<SkyRegion, Int>>()
        val occ = Occupancy()
        val placed = mutableListOf<Pair<SkyConstellation, Int>>() // constellation, cell index

        REGION_LETTERS.forEach { letter ->
            val list = byLetter[letter].orEmpty().sortedWith(compareBy({ skySortKey(it.name) }, { it.id }))
            if (list.isEmpty()) return@forEach
            val cells = mutableListOf(nextCell++)
            regionCells += SkyRegion(letter, cellRect(cells[0])) to cells[0]
            val artistsInCell = mutableListOf(0)
            // A cell that turned an artist away is full: later artists of the letter skip it (this keeps big
            // libraries fast — they never retry every crowded cell).
            val full = mutableListOf(false)
            list.forEach { artist ->
                var result: SkyConstellation? = null
                var attemptRegion = 0
                while (result == null) {
                    if (attemptRegion >= cells.size) {
                        val cell = nextCell++
                        cells += cell
                        regionCells += SkyRegion(letter, cellRect(cell)) to cell
                        artistsInCell += 0
                        full += false
                    }
                    if (full[attemptRegion]) { attemptRegion++; continue }
                    // A name must never land on another; only an artist alone in a fresh cell (a name too long
                    // for any spot) is accepted as is, and the screen decluttering hides its tag if needed.
                    val lastChance = artistsInCell[attemptRegion] == 0
                    result = place(artist, letter, cellRect(cells[attemptRegion]), occ, lastChance)
                    if (result != null) {
                        artistsInCell[attemptRegion]++
                        placed += result to cells[attemptRegion]
                    } else {
                        full[attemptRegion] = true
                    }
                    attemptRegion++
                }
            }
        }

        // Balance and frame the sky: a part-filled last row is centred under the rows above, and an empty
        // margin goes all round, so no constellation is left on the edge and any of them can be centred.
        val cellCount = nextCell.coerceAtLeast(1)
        val cols = min(cellCount, SpaceConstants.GRID_COLUMNS)
        val rows = (cellCount + SpaceConstants.GRID_COLUMNS - 1) / SpaceConstants.GRID_COLUMNS
        val lastRowCount = cellCount - (rows - 1) * SpaceConstants.GRID_COLUMNS
        val lastRowShift = if (rows > 1 && lastRowCount < cols) (cols - lastRowCount) * SpaceConstants.REGION_W / 2f else 0f
        fun dxFor(cell: Int) = SpaceConstants.WORLD_MARGIN_X + if (cell / SpaceConstants.GRID_COLUMNS == rows - 1) lastRowShift else 0f
        val dy = SpaceConstants.WORLD_MARGIN_Y

        val regions = regionCells.map { (r, cell) -> SkyRegion(r.letter, r.rect.shift(dxFor(cell), dy)) }
        val constellations = placed.map { (c, cell) -> c.shift(dxFor(cell), dy) }
        return SkyLayout(
            cols * SpaceConstants.REGION_W + 2f * SpaceConstants.WORLD_MARGIN_X,
            rows * SpaceConstants.REGION_H + 2f * SpaceConstants.WORLD_MARGIN_Y,
            regions,
            constellations
        )
    }

    private fun WorldRect.shift(dx: Float, dy: Float) = WorldRect(left + dx, top + dy, right + dx, bottom + dy)

    private fun SkyConstellation.shift(dx: Float, dy: Float) = copy(
        stars = stars.map { it.copy(x = it.x + dx, y = it.y + dy) },
        artistViewPositions = artistViewPositions.map { (x, y) -> (x + dx) to (y + dy) },
        anchorX = anchorX + dx, anchorY = anchorY + dy,
        altAnchorX = altAnchorX + dx, altAnchorY = altAnchorY + dy,
        hitBox = hitBox.shift(dx, dy),
        labelBox = labelBox.shift(dx, dy)
    )


    private data class LabelChoice(val box: WorldRect, val free: Boolean)

    /** Name tag spot: above the stars, else below, else nudged sideways; never outside the letter's cell. */
    private fun chooseLabel(
        name: String,
        pts: List<FloatArray>,
        region: WorldRect,
        occ: Occupancy
    ): LabelChoice {
        val (w, h) = labelSize(name)
        val minX = pts.minOf { it[0] }; val maxX = pts.maxOf { it[0] }
        val minY = pts.minOf { it[1] }; val maxY = pts.maxOf { it[1] }
        val cx = (minX + maxX) / 2f
        fun box(x: Float, y: Float): WorldRect {
            val left = (x - w / 2f).coerceIn(region.left + 4f, max(region.left + 4f, region.right - 4f - w))
            return WorldRect(left, y - h / 2f, left + w, y + h / 2f)
        }
        val above = minY - 42f
        val below = maxY + 42f
        val topSafeY = region.top + 2f + h / 2f
        val bottomSafeY = region.bottom - 2f - h / 2f
        val candidates = listOf(
            box(cx, above), box(cx, below),
            box(cx - w / 3f, above), box(cx + w / 3f, above),
            box(cx - w / 3f, below), box(cx + w / 3f, below),
            box(cx, minY - 56f), box(cx, maxY + 56f),
            box(cx, topSafeY), box(cx, bottomSafeY)
        )
        fun free(b: WorldRect): Boolean {
            if (b.top < region.top + 2f || b.bottom > region.bottom - 2f) return false
            if (!occ.labelFree(b)) return false
            val padded = b.pad(6f)
            if (pts.any { padded.contains(it[0], it[1]) }) return false
            return true
        }
        val chosen = candidates.firstOrNull { free(it) }
        val fallbackY = above.coerceIn(topSafeY, max(topSafeY, bottomSafeY))
        return LabelChoice(chosen ?: box(cx, fallbackY), chosen != null)
    }

    private class Figure(val pts: ArrayList<FloatArray>, val edges: ArrayList<Pair<Int, Int>>, val heading: Float)

    private fun pickShape(n: Int, rng: Random): ConstellationShape {
        val options = when {
            n <= 2 -> listOf(ConstellationShape.WALK)
            n == 3 -> listOf(ConstellationShape.WALK, ConstellationShape.ZIGZAG, ConstellationShape.ARC, ConstellationShape.LOOP)
            n == 4 -> listOf(ConstellationShape.WALK, ConstellationShape.ZIGZAG, ConstellationShape.ARC, ConstellationShape.LOOP, ConstellationShape.BRANCH)
            else -> ConstellationShape.entries
        }
        return options[rng.nextInt(options.size)]
    }

    /**
     * Draws one attempt of [shape] starting at [start]. Step-by-step figures (walk, zigzag, arc, the
     * dipper's handle) keep what they could place; whole figures (loop, branch, the dipper's bowl) are
     * all-or-nothing.
     */
    private fun figure(
        shape: ConstellationShape,
        wanted: Int,
        start: FloatArray,
        rng: Random,
        ok: (Float, Float, List<FloatArray>) -> Boolean
    ): Figure? {
        val pts = arrayListOf(start)
        val edges = ArrayList<Pair<Int, Int>>()
        val stepBase = if (wanted >= 9) 79f + rng.nextFloat() * 14f else 80f + rng.nextFloat() * 28f
        fun step() = (stepBase * (0.88f + rng.nextFloat() * 0.26f)).coerceAtLeast(SpaceConstants.MIN_SPACING + 2f)
        var heading = rng.nextFloat() * (2f * PI.toFloat())

        fun walkFrom(turn: (Int) -> Float, grow: Float = 1f) {
            var scale = 1f
            while (pts.size < wanted) {
                var next: FloatArray? = null
                var tries = 0
                while (next == null && tries < 40) {
                    tries++
                    val h = heading + turn(pts.size)
                    val st = step() * scale
                    val prev = pts.last()
                    val x = prev[0] + cos(h) * st
                    val y = prev[1] + sin(h) * st
                    if (ok(x, y, pts)) { next = floatArrayOf(x, y); heading = h }
                }
                if (next == null) return
                edges += (pts.size - 1) to pts.size
                pts += next
                scale *= grow
            }
        }

        when (shape) {
            ConstellationShape.WALK -> {
                val maxTurn = if (wanted >= 9) 1.15f else 0.75f
                walkFrom({ (rng.nextFloat() * 2f - 1f) * maxTurn })
            }
            ConstellationShape.ZIGZAG -> {
                val amp = 0.6f + rng.nextFloat() * 0.4f
                val base = heading
                walkFrom({ i -> (base - heading) + (if (i % 2 == 0) amp else -amp) + (rng.nextFloat() * 2f - 1f) * 0.15f })
            }
            ConstellationShape.ARC -> {
                val dir = if (rng.nextBoolean()) 1f else -1f
                val turn = 0.45f + rng.nextFloat() * 0.35f
                walkFrom({ dir * turn + (rng.nextFloat() * 2f - 1f) * 0.1f }, grow = 1.05f)
            }
            ConstellationShape.LOOP -> {
                val n = wanted
                val r = max(stepBase * 0.75f, 84f / (2f * sin(PI.toFloat() / n))) * (1f + rng.nextFloat() * 0.2f)
                val aspect = 0.65f + rng.nextFloat() * 0.35f
                val rot = rng.nextFloat() * 2f * PI.toFloat()
                // The first star sits on the ring; the ring's centre is one radius away from it.
                val cx = start[0] - cos(rot) * r
                val cy = start[1] - sin(rot) * r
                pts.clear()
                for (i in 0 until n) {
                    val a = 2f * PI.toFloat() * i / n + if (i == 0) 0f else (rng.nextFloat() * 2f - 1f) * 0.12f
                    val rr = r * (if (i == 0) 1f else 0.92f + rng.nextFloat() * 0.16f)
                    val lx = cos(a) * rr
                    val ly = sin(a) * rr * aspect
                    val x = cx + lx * cos(rot) - ly * sin(rot)
                    val y = cy + lx * sin(rot) + ly * cos(rot)
                    if (!ok(x, y, pts)) return null
                    pts += floatArrayOf(x, y)
                    if (i > 0) edges += (i - 1) to i
                }
                if (n >= 3) edges += (n - 1) to 0
            }
            ConstellationShape.DIPPER -> {
                // A four-star bowl (skewed quadrilateral) with a handle trailing from one corner.
                val s1 = step(); val s2 = step() * (0.8f + rng.nextFloat() * 0.3f)
                val theta = 1.3f + rng.nextFloat() * 0.5f
                val v1x = cos(heading) * s1; val v1y = sin(heading) * s1
                val v2x = cos(heading + theta) * s2; val v2y = sin(heading + theta) * s2
                val p0 = start
                val bowl = listOf(
                    floatArrayOf(p0[0] + v1x, p0[1] + v1y),
                    floatArrayOf(p0[0] + v1x + v2x * 1.1f, p0[1] + v1y + v2y * 1.1f),
                    floatArrayOf(p0[0] + v2x, p0[1] + v2y)
                )
                for (b in bowl) {
                    if (!ok(b[0], b[1], pts)) return null
                    pts += b
                }
                edges += 0 to 1; edges += 1 to 2; edges += 2 to 3; edges += 3 to 0
                // Handle continues from the last bowl star, heading away from the bowl.
                heading = kotlin.math.atan2(-v1y, -v1x)
                val handle = ArrayList<FloatArray>()
                var from = 3
                while (pts.size < wanted) {
                    var next: FloatArray? = null
                    var tries = 0
                    while (next == null && tries < 40) {
                        tries++
                        val h = heading + (rng.nextFloat() * 2f - 1f) * 0.45f
                        val st = step()
                        val prev = pts[from]
                        val x = prev[0] + cos(h) * st
                        val y = prev[1] + sin(h) * st
                        if (ok(x, y, pts)) { next = floatArrayOf(x, y); heading = h }
                    }
                    if (next == null) break
                    edges += from to pts.size
                    from = pts.size
                    pts += next
                    handle += next
                }
            }
            ConstellationShape.BRANCH -> {
                // A hub star with two or three arms, like a figure's limbs.
                val arms = min(3, wanted - 1)
                val lengths = IntArray(arms)
                for (i in 0 until wanted - 1) lengths[i % arms]++
                val base = heading
                for (a in 0 until arms) {
                    var h = base + a * (2f * PI.toFloat() / arms) + (rng.nextFloat() * 2f - 1f) * 0.35f
                    var from = 0
                    for (j in 0 until lengths[a]) {
                        h += (rng.nextFloat() * 2f - 1f) * 0.25f
                        val st = step()
                        val prev = pts[from]
                        val x = prev[0] + cos(h) * st
                        val y = prev[1] + sin(h) * st
                        if (!ok(x, y, pts)) return null
                        edges += from to pts.size
                        from = pts.size
                        pts += floatArrayOf(x, y)
                    }
                }
            }
        }
        return Figure(pts, edges, heading)
    }

    /**
     * Places a handcrafted [ConstellationMotif] upright inside [usable] using exact uniform scaling
     * so the recognizable figure proportions and [SpaceConstants.MIN_SPACING] are strictly preserved.
     */
    private fun placeMotif(
        artistName: String,
        motif: ConstellationMotif,
        wanted: Int,
        region: WorldRect,
        usable: WorldRect,
        rng: Random,
        occ: Occupancy
    ): Pair<Figure, LabelChoice>? {
        val tpl = motif.layoutForCount(wanted)
        val minScale = (SpaceConstants.MIN_SPACING + 2f) / tpl.minPairwiseDist
        val availW = usable.width - 2f
        val availH = usable.height - 2f

        fun rotateAndCenter(tilt: Float): Triple<List<Pair<Float, Float>>, Float, Float> {
            val c = cos(tilt)
            val s = sin(tilt)
            val rot = tpl.points.map { (x, y) -> (x * c - y * s) to (x * s + y * c) }
            val minX = rot.minOf { it.first }; val maxX = rot.maxOf { it.first }
            val minY = rot.minOf { it.second }; val maxY = rot.maxOf { it.second }
            val cx = (minX + maxX) / 2f; val cy = (minY + maxY) / 2f
            val centered = rot.map { (x, y) -> (x - cx) to (y - cy) }
            return Triple(centered, max(0.01f, maxX - minX), max(0.01f, maxY - minY))
        }

        // Subtle seeded upright tilt (±4.6°) so shapes feel organic while remaining unmistakably upright.
        val rawTilt = (rng.nextFloat() * 2f - 1f) * 0.08f
        var (unitPts, rotW, rotH) = rotateAndCenter(rawTilt)
        var maxFitScale = min(availW / rotW, availH / rotH)
        if (minScale > maxFitScale) {
            val straight = rotateAndCenter(0f)
            unitPts = straight.first; rotW = straight.second; rotH = straight.third
            maxFitScale = min(availW / rotW, availH / rotH)
        }
        if (minScale > maxFitScale) return null

        val desiredScale = max(minScale * 1.04f, min(168f, 118f + wanted * 4f))
        val preferredScale = desiredScale.coerceIn(minScale, maxFitScale)
        val scalesToTry = if (preferredScale > minScale * 1.015f) {
            listOf(preferredScale, minScale)
        } else {
            listOf(preferredScale)
        }

        val lastIdx = wanted - 1
        val prevIdx = tpl.edges.lastOrNull { it.first == lastIdx || it.second == lastIdx }
            ?.let { if (it.first == lastIdx) it.second else it.first }
            ?: (lastIdx - 1).coerceAtLeast(0)
        val heading = kotlin.math.atan2(
            unitPts[lastIdx].second - unitPts[prevIdx].second,
            unitPts[lastIdx].first - unitPts[prevIdx].first
        )

        var bestFig: Figure? = null
        var bestLabel: LabelChoice? = null
        var bestScore = -1

        for ((scalePass, scale) in scalesToTry.withIndex()) {
            val halfW = rotW * scale / 2f + 0.5f
            val halfH = rotH * scale / 2f + 0.5f
            val minCx = usable.left + halfW
            val maxCx = max(minCx, usable.right - halfW)
            val minCy = usable.top + halfH
            val maxCy = max(minCy, usable.bottom - halfH)

            val spanX = maxCx - minCx
            val spanY = maxCy - minCy
            val midCx = (minCx + maxCx) / 2f
            val midCy = (minCy + maxCy) / 2f

            val deterministicCenters = listOf(
                (midCx + (rng.nextFloat() * 2f - 1f) * spanX * 0.25f) to (midCy + (rng.nextFloat() * 2f - 1f) * spanY * 0.25f),
                midCx to maxCy,
                midCx to minCy,
                minCx to maxCy,
                maxCx to maxCy,
                minCx to minCy,
                maxCx to minCy
            )
            val randomTries = if (scalePass == 0) 40 else 20
            val totalTries = deterministicCenters.size + randomTries

            for (attempt in 0 until totalTries) {
                val (cx, cy) = if (attempt < deterministicCenters.size) {
                    deterministicCenters[attempt]
                } else {
                    (minCx + rng.nextFloat() * spanX) to (minCy + rng.nextFloat() * spanY)
                }

                var valid = true
                val pts = ArrayList<FloatArray>(wanted)
                for (i in 0 until wanted) {
                    val x = cx + unitPts[i].first * scale
                    val y = cy + unitPts[i].second * scale
                    if (!usable.contains(x, y) || !occ.starFree(x, y, SpaceConstants.MIN_SPACING)) {
                        valid = false
                        break
                    }
                    pts += floatArrayOf(x, y)
                }
                if (!valid) continue

                val label = chooseLabel(artistName, pts, region, occ)
                val score = (if (label.free) 100 else 10) + if (scalePass == 0) 5 else 0
                if (score > bestScore) {
                    bestFig = Figure(pts, ArrayList(tpl.edges), heading)
                    bestLabel = label
                    bestScore = score
                }
                if (label.free) return bestFig!! to bestLabel!!
            }
        }
        return if (bestFig != null && bestLabel != null) bestFig to bestLabel else null
    }

    private fun place(
        artist: SkyArtistInput,
        letter: Char,
        region: WorldRect,
        occ: Occupancy,
        lastChance: Boolean
    ): SkyConstellation? {
        // Newest first: the constellation starts at the latest release and ends at the oldest. Songs only
        // carry a year, so albums from the same year go by when they were added to the library.
        val albums = artist.albums.sortedWith(
            compareBy<SkyAlbumInput> { if (it.year == null) 1 else 0 }
                .thenByDescending { it.year ?: 0 }
                .thenByDescending { it.addedAt }
                .thenBy { it.title.lowercase() }
        )
        // Up to MAX_SKY_STARS (12) stars in the sky: the newest releases. Older albums continue the chain
        // in the artist view only, so it reads newest → oldest from end to end.
        val skyIndices = albums.indices.take(SpaceConstants.MAX_SKY_STARS)

        val usable = WorldRect(region.left + 50f, region.top + 60f, region.right - 50f, region.bottom - 60f)
        val rng = Random(stableSeed(artist.id))
        val wanted = skyIndices.size
        val minimum = min(3, wanted)
        val resolvedMotif = ConstellationMotifs.resolve(artist.name, artist.customShape)

        var chosenFig: Figure? = null
        var chosenLabel: LabelChoice? = null
        var usedMotif = false

        if (resolvedMotif != null && wanted >= 2) {
            val placedMotif = placeMotif(artist.name, resolvedMotif, wanted, region, usable, rng, occ)
            if (placedMotif != null && (placedMotif.second.free || lastChance)) {
                chosenFig = placedMotif.first
                chosenLabel = placedMotif.second
                usedMotif = true
            } else if (!lastChance) {
                // Cell is too crowded for this artist's themed motif; let compute() open a fresh cell.
                return null
            }
        }

        if (chosenFig == null) {
            val preferred = pickShape(wanted, rng)
            val ok: (Float, Float, List<FloatArray>) -> Boolean = { x, y, own ->
                usable.contains(x, y) && own.all { hypot(it[0] - x, it[1] - y) >= SpaceConstants.MIN_SPACING } &&
                    occ.starFree(x, y, SpaceConstants.MIN_SPACING)
            }

            // Several attempts (deterministic per seed); after half of them a figure that will not fit gives way
            // to a plain walk. Best = most stars, then a name tag spot that collides with nothing.
            var best: Figure? = null
            var bestLabel: LabelChoice? = null
            var bestScore = -1
            for (attempt in 0 until 40) {
                val shape = if (attempt < 24) preferred else ConstellationShape.WALK
                var first: FloatArray? = null
                repeat(60) {
                    if (first == null) {
                        val x = usable.left + rng.nextFloat() * usable.width
                        val y = usable.top + rng.nextFloat() * usable.height
                        if (occ.starFree(x, y, SpaceConstants.FIRST_STAR_SPACING)) first = floatArrayOf(x, y)
                    }
                }
                val start = first ?: continue
                val fig = figure(shape, wanted, start, rng, ok) ?: continue
                if (fig.pts.size < minimum) continue
                val label = chooseLabel(artist.name, fig.pts, region, occ)
                val score = fig.pts.size * 10 + if (label.free) 5 else 0
                if (score > bestScore) {
                    best = fig; bestLabel = label; bestScore = score
                }
                if (fig.pts.size == wanted && label.free) break
            }
            val fig = best ?: return null
            val label = bestLabel!!
            // A full cell should hand the artist to the next cell rather than crowd a name on top of another
            // or drop sky stars, unless this artist is the first in a fresh cell.
            if ((!label.free || fig.pts.size < wanted) && !lastChance) return null
            chosenFig = fig
            chosenLabel = label
        }

        val fig = chosenFig
        val label = chosenLabel!!
        val pts = fig.pts

        val minX = pts.minOf { it[0] }; val maxX = pts.maxOf { it[0] }
        val minY = pts.minOf { it[1] }; val maxY = pts.maxOf { it[1] }
        val starList = pts.mapIndexed { i, p ->
            val albumIndex = skyIndices[i]
            SkyStar(albumIndex, p[0], p[1], starDiameter(albums[albumIndex].trackCount))
        }
        val albumEdges = fig.edges.map { (a, b) -> starList[a].albumIndex to starList[b].albumIndex }.toMutableList()
        // Albums without a sky star continue a walk from the last star, for the artist view only; they never
        // reserve sky space.
        val positions = arrayOfNulls<Pair<Float, Float>>(albums.size)
        starList.forEach { positions[it.albumIndex] = it.x to it.y }
        var last = pts.last()
        var lastIndex = starList.last().albumIndex
        var h2 = fig.heading
        albums.indices.forEach { i ->
            if (positions[i] == null) {
                var p: FloatArray? = null
                var tries = 0
                while (p == null && tries < 50) {
                    tries++
                    val step = SpaceConstants.STEP_MIN + rng.nextFloat() * (SpaceConstants.STEP_MAX - SpaceConstants.STEP_MIN)
                    val h = h2 + (rng.nextFloat() * 2f - 1f) * 1.2f
                    val x = last[0] + cos(h) * step
                    val y = last[1] + sin(h) * step
                    if (tries == 50 || positions.all { it == null || hypot(it.first - x, it.second - y) >= SpaceConstants.MIN_SPACING }) {
                        p = floatArrayOf(x, y); h2 = h
                    }
                }
                positions[i] = p!![0] to p[1]
                albumEdges += lastIndex to i
                last = p
                lastIndex = i
            }
        }

        starList.forEach { occ.addStar(it.x, it.y) }
        occ.addLabel(label.box)

        val hit = WorldRect(minX, minY, maxX, maxY).union(label.box).pad(30f)
        return SkyConstellation(
            artistId = artist.id,
            name = artist.name,
            letter = letter,
            albums = albums,
            stars = starList,
            edges = fig.edges,
            albumEdges = albumEdges,
            artistViewPositions = positions.map { it!! },
            anchorX = label.box.centerX,
            anchorY = label.box.centerY,
            altAnchorX = label.box.centerX,
            altAnchorY = label.box.centerY,
            hitBox = hit,
            labelBox = label.box,
            motif = if (usedMotif || (resolvedMotif != null && wanted == 1)) resolvedMotif else null
        )
    }
}
