package com.sunmusic.app.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StampedPathEffectStyle
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.ui.components.SunArtworkSurface
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.random.Random

// ---------------------------------------------------------------------------------------------
// The CD wallet's materials: padded nylon, the metal zip and its pull, clear sleeves, picture
// discs and paper label tape.
// ---------------------------------------------------------------------------------------------

internal val NylonBase = Color(0xFF1E2024)
internal val PageNylon = Color(0xFF26282C)
internal val ZipTape = Color(0xFF0D0E10)
internal val ZipMetal = Color(0xFFC4C7CE)
internal val ZipMetalDark = Color(0xFF7E828A)
internal val TapePaper = Color(0xFFF2EEE2)
internal val TapeKraft = Color(0xFFCDB487)
internal val TapeHighlighter = Color(0xFFFFF0A0)
internal val LabelInk = Color(0xFF283A73)

/** Which side of a wallet shell its binding is on; the zip runs round the other three. */
internal enum class SpineSide { NONE, LEFT, RIGHT }

// --- Nylon --------------------------------------------------------------------------------------

private data class WeaveCacheKey(val base: Color, val px: Int)
private val SharedWeaveBrushes = HashMap<WeaveCacheKey, ShaderBrush>()

/** A repeating basket-weave tile, shared across all wallet surfaces so each density builds one shader. */
@Composable
internal fun rememberWeaveBrush(base: Color, cell: Dp = 2.dp): Brush {
    val px = with(LocalDensity.current) { cell.roundToPx().coerceAtLeast(2) }
    return remember(base, px) {
        val key = WeaveCacheKey(base, px)
        synchronized(SharedWeaveBrushes) {
            SharedWeaveBrushes.getOrPut(key) {
                val tile = px * 2
                val bitmap = ImageBitmap(tile, tile)
                val canvas = androidx.compose.ui.graphics.Canvas(bitmap)
                val paint = Paint()
                paint.color = base
                canvas.drawRect(0f, 0f, tile.toFloat(), tile.toFloat(), paint)
                val light = Color.White.copy(alpha = 0.07f)
                val dark = Color.Black.copy(alpha = 0.22f)
                // Over-under: one cell of horizontal threads, the next vertical
                for (cx in 0..1) for (cy in 0..1) {
                    val l = cx * px.toFloat()
                    val t = cy * px.toFloat()
                    val horizontal = (cx + cy) % 2 == 0
                    paint.color = light
                    if (horizontal) canvas.drawRect(l, t, l + px, t + px / 2f, paint)
                    else canvas.drawRect(l, t, l + px / 2f, t + px, paint)
                    paint.color = dark
                    if (horizontal) canvas.drawRect(l, t + px - 1f, l + px, t + px.toFloat(), paint)
                    else canvas.drawRect(l + px - 1f, t, l + px.toFloat(), t + px, paint)
                }
                ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
            }
        }
    }
}

internal fun shellPath(size: Size, corner: Float, spine: SpineSide): Path = Path().apply {
    if (size.minDimension <= 1f) return@apply
    val safeCorner = corner.coerceIn(0f, size.minDimension * 0.5f)
    val outer = CornerRadius(safeCorner)
    val none = CornerRadius.Zero
    addRoundRect(
        RoundRect(
            rect = Rect(Offset.Zero, size),
            topLeft = if (spine == SpineSide.LEFT) none else outer,
            topRight = if (spine == SpineSide.RIGHT) none else outer,
            bottomRight = if (spine == SpineSide.RIGHT) none else outer,
            bottomLeft = if (spine == SpineSide.LEFT) none else outer
        )
    )
}

internal class CachedPaddedNylon(
    val path: Path,
    val weave: Brush,
    val puffBrush: Brush,
    val scuffs: List<Pair<Offset, Offset>>,
    val scuffStrokeWidth: Float
)

internal fun CacheDrawScope.cachePaddedNylon(
    weave: Brush,
    corner: Float,
    spine: SpineSide
): CachedPaddedNylon? {
    if (size.minDimension <= 1f) return null
    val path = shellPath(size, corner, spine)
    val puffBrush = Brush.radialGradient(
        0f to Color.White.copy(alpha = 0.07f),
        0.55f to Color.Transparent,
        1f to Color.Black.copy(alpha = 0.38f),
        center = Offset(size.width / 2f, size.height * 0.45f),
        radius = (maxOf(size.width, size.height) * 0.75f).coerceAtLeast(1f)
    )
    val random = Random(7)
    val dxScale = 40.dp.toPx()
    val dyScale = 10.dp.toPx()
    val scuffs = List(9) {
        val start = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
        val end = start + Offset((random.nextFloat() - 0.5f) * dxScale, (random.nextFloat() - 0.5f) * dyScale)
        start to end
    }
    return CachedPaddedNylon(path, weave, puffBrush, scuffs, 1.2.dp.toPx())
}

internal fun DrawScope.drawCachedPaddedNylon(cached: CachedPaddedNylon) {
    drawPath(cached.path, NylonBase)
    drawPath(cached.path, cached.weave, alpha = 0.9f)
    drawPath(cached.path, cached.puffBrush)
    val scuffColor = Color.White.copy(alpha = 0.035f)
    cached.scuffs.forEach { (start, end) ->
        drawLine(scuffColor, start, end, cached.scuffStrokeWidth, cap = StrokeCap.Round)
    }
}

/** Padded nylon: woven surface, puffed toward the middle, a few scuffs from use. */
internal fun DrawScope.drawPaddedNylon(weave: Brush, corner: Float, spine: SpineSide, seed: Int = 7) {
    if (size.minDimension <= 1f) return
    val path = shellPath(size, corner, spine)
    drawPath(path, NylonBase)
    drawPath(path, weave, alpha = 0.9f)
    drawPath(
        path,
        Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.07f),
            0.55f to Color.Transparent,
            1f to Color.Black.copy(alpha = 0.38f),
            center = Offset(size.width / 2f, size.height * 0.45f),
            radius = (maxOf(size.width, size.height) * 0.75f).coerceAtLeast(1f)
        )
    )
    val random = Random(seed)
    repeat(9) {
        val start = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
        val end = start + Offset((random.nextFloat() - 0.5f) * 40.dp.toPx(), (random.nextFloat() - 0.5f) * 10.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.035f), start, end, 1.2.dp.toPx(), cap = StrokeCap.Round)
    }
}

// --- Zip ----------------------------------------------------------------------------------------

/** The zip's route: a full loop, or a U running round the three edges away from the spine. */
internal fun zipPath(size: Size, inset: Float, corner: Float, spine: SpineSide): Path = Path().apply {
    if (size.width <= inset * 2f + 1f || size.height <= inset * 2f + 1f) return@apply
    val l = inset
    val t = inset
    val r = size.width - inset
    val b = size.height - inset
    val maxCornerY = (b - t) * 0.5f
    when (spine) {
        SpineSide.NONE -> {
            val c = (corner - inset).coerceIn(1f, minOf((r - l) * 0.5f, maxCornerY).coerceAtLeast(1f))
            addRoundRect(RoundRect(l, t, r, b, CornerRadius(c)))
        }
        SpineSide.LEFT -> {
            val c = (corner - inset).coerceIn(1f, minOf(r, maxCornerY).coerceAtLeast(1f))
            moveTo(0f, t)
            lineTo(r - c, t)
            arcTo(Rect(r - 2 * c, t, r, t + 2 * c), -90f, 90f, false)
            lineTo(r, b - c)
            arcTo(Rect(r - 2 * c, b - 2 * c, r, b), 0f, 90f, false)
            lineTo(0f, b)
        }
        SpineSide.RIGHT -> {
            val c = (corner - inset).coerceIn(1f, minOf(size.width - l, maxCornerY).coerceAtLeast(1f))
            moveTo(size.width, t)
            lineTo(l + c, t)
            arcTo(Rect(l, t, l + 2 * c, t + 2 * c), -90f, -90f, false)
            lineTo(l, b - c)
            arcTo(Rect(l, b - 2 * c, l + 2 * c, b), 180f, -90f, false)
            lineTo(size.width, b)
        }
    }
}

internal class CachedZipPull(
    val pos: Offset,
    val angle: Float,
    val metalBrush: Brush,
    val sliderTopLeft: Offset,
    val sliderSize: Size,
    val sliderCorner: CornerRadius,
    val tabTopLeft: Offset,
    val tabSize: Size,
    val tabCorner: CornerRadius,
    val holeCenter: Offset,
    val holeRadius: Float
)

internal class CachedZip(
    val path: Path,
    val tapeStroke: Stroke,
    val teethBrush: Brush,
    val teethStroke: Stroke,
    val pull: CachedZipPull?
)

internal fun CacheDrawScope.cacheZip(
    path: Path,
    pullAt: Float? = null
): CachedZip? {
    if (size.minDimension <= 1f || path.isEmpty) return null
    val tapeStroke = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Butt)
    val tooth = Path().apply { addRect(Rect(-1.3.dp.toPx(), -2.8.dp.toPx(), 1.3.dp.toPx(), 2.8.dp.toPx())) }
    val teethBrush = Brush.verticalGradient(listOf(ZipMetal, ZipMetalDark, ZipMetal))
    val teethStroke = Stroke(
        width = 1f,
        pathEffect = PathEffect.stampedPathEffect(tooth, 3.4.dp.toPx(), 0f, StampedPathEffectStyle.Rotate)
    )
    val measure = PathMeasure().apply { setPath(path, false) }
    val length = measure.length
    val pull = if (length > 2f && pullAt != null) {
        val distance = (length * pullAt).coerceIn(1f, length - 1f)
        val pos = measure.getPosition(distance)
        val tangent = measure.getTangent(distance)
        val angle = Math.toDegrees(atan2(tangent.y, tangent.x).toDouble()).toFloat()
        // Keep the pull tab aligned along the zip track so it never overlaps cover content inside the stitching
        val metal = Brush.linearGradient(
            listOf(Color(0xFFF2F3F6), ZipMetalDark),
            start = pos - Offset(18.dp.toPx(), 5.dp.toPx()),
            end = pos + Offset(8.dp.toPx(), 5.dp.toPx())
        )
        CachedZipPull(
            pos = pos,
            angle = angle,
            metalBrush = metal,
            sliderTopLeft = pos - Offset(7.dp.toPx(), 5.dp.toPx()),
            sliderSize = Size(14.dp.toPx(), 10.dp.toPx()),
            sliderCorner = CornerRadius(3.dp.toPx()),
            tabTopLeft = pos + Offset(-20.dp.toPx(), -3.5.dp.toPx()),
            tabSize = Size(15.dp.toPx(), 7.dp.toPx()),
            tabCorner = CornerRadius(3.5.dp.toPx()),
            holeCenter = pos + Offset(-16.dp.toPx(), 0f),
            holeRadius = 1.6.dp.toPx()
        )
    } else null
    return CachedZip(path, tapeStroke, teethBrush, teethStroke, pull)
}

internal fun DrawScope.drawCachedZip(cached: CachedZip) {
    drawPath(cached.path, ZipTape, style = cached.tapeStroke)
    drawPath(cached.path, cached.teethBrush, style = cached.teethStroke)
    cached.pull?.let { p ->
        rotate(p.angle, pivot = p.pos) {
            drawRoundRect(
                brush = p.metalBrush,
                topLeft = p.tabTopLeft,
                size = p.tabSize,
                cornerRadius = p.tabCorner
            )
            drawCircle(ZipTape, radius = p.holeRadius, center = p.holeCenter)
            drawRoundRect(
                brush = p.metalBrush,
                topLeft = p.sliderTopLeft,
                size = p.sliderSize,
                cornerRadius = p.sliderCorner
            )
        }
    }
}

/**
 * Zip tape and metal teeth; [openFraction] of the route is parted.
 */
internal fun DrawScope.drawZip(path: Path, openFraction: Float = 0f) {
    if (size.minDimension <= 1f || path.isEmpty) return
    drawPath(path, ZipTape, style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Butt))
    val tooth = Path().apply { addRect(Rect(-1.3.dp.toPx(), -2.8.dp.toPx(), 1.3.dp.toPx(), 2.8.dp.toPx())) }
    drawPath(
        path,
        Brush.verticalGradient(listOf(ZipMetal, ZipMetalDark, ZipMetal)),
        style = Stroke(
            width = 1f,
            pathEffect = PathEffect.stampedPathEffect(tooth, 3.4.dp.toPx(), 0f, StampedPathEffectStyle.Rotate)
        )
    )
    if (openFraction > 0f) {
        val measure = PathMeasure().apply { setPath(path, false) }
        val length = measure.length
        if (length > 2f) {
            val parted = Path()
            measure.getSegment(0f, length * openFraction.coerceIn(0f, 1f), parted, true)
            drawPath(parted, Color.Black.copy(alpha = 0.9f), style = Stroke(width = 2.6.dp.toPx()))
        }
    }
}

internal class CachedStitching(val path: Path, val stroke: Stroke)

internal fun CacheDrawScope.cacheStitching(path: Path): CachedStitching? {
    if (size.minDimension <= 1f || path.isEmpty) return null
    val stroke = Stroke(
        width = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
    )
    return CachedStitching(path, stroke)
}

internal fun DrawScope.drawCachedStitching(cached: CachedStitching) {
    drawPath(cached.path, Color(0xFF9EA1A8).copy(alpha = 0.5f), style = cached.stroke)
}

/**
 * The outside of the wallet: padded nylon zipped all round with a stitched inner seam.
 */
@Composable
internal fun WalletCoverShell(
    modifier: Modifier = Modifier
) {
    val weave = rememberWeaveBrush(NylonBase, cell = 2.dp)
    Box(
        modifier = modifier.drawWithCache {
            if (size.minDimension <= 1f) return@drawWithCache onDrawBehind {}
            val corner = 18.dp.toPx()
            val inset = 9.dp.toPx()
            val stitchInset = inset + 8.dp.toPx()
            val nylon = cachePaddedNylon(weave, corner, SpineSide.NONE)
            val zip = cacheZip(zipPath(size, inset, corner, SpineSide.NONE), pullAt = 0.97f)
            // Keep concentric rounded corners on the stitching inside the zip tape
            val stitching = cacheStitching(zipPath(size, stitchInset, stitchInset + 5.dp.toPx(), SpineSide.NONE))
            onDrawBehind {
                nylon?.let { drawCachedPaddedNylon(it) }
                zip?.let { drawCachedZip(it) }
                stitching?.let { drawCachedStitching(it) }
            }
        }
    )
}

/** The rubber badge on the front of the wallet. */
@Composable
internal fun RubberPatch(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .shadow(3.dp, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF34363B), Color(0xFF232428))))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}

// --- Discs --------------------------------------------------------------------------------------

/** A printed disc: album art on the face, a fixed band of light, clear hub and transparent spindle hole. */
@Composable
internal fun PictureDisc(seed: String, artworkKey: String?, artworkCache: ArtworkCache, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .shadow(6.dp, CircleShape, clip = false)
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                shape = CircleShape
                clip = true
            }
            .drawWithCache {
                val r = size.minDimension * 0.5f
                val rimInset = 1.dp.toPx()
                val rimStroke = Stroke(1.5.dp.toPx())
                val hubStroke = Stroke(1.dp.toPx())
                val spindleStroke = Stroke(0.75.dp.toPx())
                val sheen = Brush.linearGradient(
                    0f to Color.Transparent,
                    0.48f to Color.White.copy(alpha = 0.16f),
                    0.52f to Color.White.copy(alpha = 0.16f),
                    1f to Color.Transparent,
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                onDrawWithContent {
                    drawContent()
                    if (r <= 1f) return@onDrawWithContent
                    drawCircle(sheen, radius = r)
                    drawCircle(
                        Color.White.copy(alpha = 0.5f),
                        radius = (r - rimInset).coerceAtLeast(0.5f),
                        style = rimStroke
                    )
                    drawCircle(Color(0xFFD9DCE2).copy(alpha = 0.85f), radius = r * 0.2f)
                    drawCircle(Color.White.copy(alpha = 0.6f), radius = r * 0.2f, style = hubStroke)
                    // Punch a real transparent spindle hole so light paper or dark nylon shows through naturally
                    drawCircle(Color.Black, radius = r * 0.075f, blendMode = BlendMode.Clear)
                    drawCircle(Color.White.copy(alpha = 0.45f), radius = r * 0.075f, style = spindleStroke)
                }
            }
    ) {
        SunArtworkSurface(
            seed = seed,
            artworkKey = artworkKey,
            artworkCache = artworkCache,
            modifier = Modifier.fillMaxSize(),
            showSunCircle = false
        )
    }
}

@Composable
internal fun PictureDisc(item: RackItem, artworkCache: ArtworkCache, modifier: Modifier = Modifier) =
    PictureDisc(item.artworkSeed, item.artworkKey, artworkCache, modifier)

/** Clear PVC over a pocket: welded seams, the thumb notch, and a streak of glare. */
internal fun DrawScope.drawSleevePlastic(corner: Float) {
    val inset = 3.dp.toPx()
    if (size.minDimension <= 1f || size.width <= inset * 2f || size.height <= inset * 2f) return
    val safeCorner = corner.coerceIn(0f, size.minDimension * 0.5f)
    val outerRadius = CornerRadius(safeCorner)
    val weld = Color.White.copy(alpha = 0.2f)
    drawRoundRect(Color.White.copy(alpha = 0.045f), cornerRadius = outerRadius)
    drawRoundRect(weld, cornerRadius = outerRadius, style = Stroke(1.dp.toPx()))
    drawRoundRect(
        weld.copy(alpha = 0.1f),
        topLeft = Offset(inset, inset),
        size = Size(size.width - inset * 2f, size.height - inset * 2f),
        cornerRadius = CornerRadius((safeCorner - inset).coerceAtLeast(0f)),
        style = Stroke(1.dp.toPx())
    )
    // Thumb notch cut into the pocket's opening
    val notchR = minOf(9.dp.toPx(), size.width * 0.2f)
    val edgePad = minOf(10.dp.toPx(), size.width * 0.2f)
    drawArc(
        Color.Black.copy(alpha = 0.35f),
        0f,
        180f,
        true,
        topLeft = Offset(size.width / 2f - notchR, -notchR),
        size = Size(notchR * 2f, notchR * 2f)
    )
    if (size.width / 2f - notchR > edgePad) {
        drawLine(Color.White.copy(alpha = 0.32f), Offset(edgePad, 4.dp.toPx()), Offset(size.width / 2f - notchR, 4.dp.toPx()), 1.5.dp.toPx())
        drawLine(Color.White.copy(alpha = 0.32f), Offset(size.width / 2f + notchR, 4.dp.toPx()), Offset(size.width - edgePad, 4.dp.toPx()), 1.5.dp.toPx())
    }
    // Glare clipped inside the rounded pocket corners
    val cx = size.width * 0.3f
    drawRoundRect(
        brush = Brush.linearGradient(
            0f to Color.Transparent,
            0.5f to Color.White.copy(alpha = 0.1f),
            1f to Color.Transparent,
            start = Offset(cx - 40.dp.toPx(), 0f),
            end = Offset(cx + 40.dp.toPx(), size.height)
        ),
        cornerRadius = outerRadius
    )
}

// --- Label tape ---------------------------------------------------------------------------------

/** A strip of label tape: torn into shallow zigzags at both ends. */
internal val TapeShape = GenericShape { size, _ ->
    if (size.width <= 0f || size.height <= 0f) return@GenericShape
    val depth = (size.height * 0.09f).coerceAtMost(minOf(size.height * 0.14f, size.width * 0.2f))
    val teeth = 6
    val step = size.height / teeth
    moveTo(depth, 0f)
    lineTo(size.width - depth, 0f)
    for (i in 1..teeth) lineTo(if (i % 2 == 1) size.width else size.width - depth, step * i)
    lineTo(depth, size.height)
    for (i in teeth - 1 downTo 0) lineTo(if (i % 2 == 1) 0f else depth, step * i)
    close()
}

/** Deterministic crooked tape tilt that safely handles Int.MIN_VALUE hash codes. */
internal fun tapeTiltAngle(seed: String): Float =
    ((abs(seed.hashCode().toLong()) % 9L).toInt() - 4) * 0.16f

/** A row on its own strip of tape, stuck on slightly crooked; [seed] keeps each strip's angle steady. */
@Composable
internal fun TapeLabel(
    seed: String,
    modifier: Modifier = Modifier,
    paper: Color = TapePaper,
    content: @Composable RowScope.() -> Unit
) {
    val angle = remember(seed) { tapeTiltAngle(seed) }
    Row(
        modifier = modifier
            .graphicsLayer { rotationZ = angle }
            .shadow(2.dp, TapeShape)
            .clip(TapeShape)
            .background(Brush.verticalGradient(listOf(paper, paper.copy(red = paper.red * 0.95f, green = paper.green * 0.95f, blue = paper.blue * 0.93f))))
            .padding(start = 8.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}
