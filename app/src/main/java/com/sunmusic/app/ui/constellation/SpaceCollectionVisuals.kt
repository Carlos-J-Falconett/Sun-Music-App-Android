package com.sunmusic.app.ui.constellation

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.SpaceCollectionStyle
import java.util.Locale
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Renders a playlist, genre, or language artwork badge in the chosen [SpaceCollectionStyle].
 * [spin] (0..1) is read only during Canvas drawing so animated hero views never recompose per frame.
 */
@Composable
internal fun SpaceCollectionVisual(
    item: PlanetItem,
    style: SpaceCollectionStyle,
    size: Dp,
    spin: () -> Float,
    artworkCache: ArtworkCache? = null,
    isHero: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (style == SpaceCollectionStyle.PLANETS) {
        SpacePlanet(item = item, size = size, spin = spin, modifier = modifier)
        return
    }

    val colorsVersion by SkyPreload.colorsVersion.collectAsState()
    val palette = remember(item.id, item.tracks.size, colorsVersion) { resolveCollectionPalette(item) }

    // Load up to 4 real album covers for Playlists / Favorites telescope lenses.
    val needsCovers = item.kind == PlanetKind.PLAYLIST || item.kind == PlanetKind.FAVORITES
    val coverKeys = remember(item.id, item.tracks.size, needsCovers) {
        if (!needsCovers) emptyList()
        else item.tracks.mapNotNull { it.artworkKey }.distinct().take(4)
    }
    val covers = remember(item.id, needsCovers) { mutableStateListOf<ImageBitmap>() }
    LaunchedEffect(coverKeys, artworkCache) {
        covers.clear()
        if (!needsCovers || artworkCache == null) return@LaunchedEffect
        coverKeys.forEach { key ->
            val bmp = artworkCache.peekArtwork(key) ?: runCatching { artworkCache.loadArtwork(key) }.getOrNull()
            if (bmp != null) covers.add(bmp)
        }
    }

    when (item.kind) {
        PlanetKind.PLAYLIST, PlanetKind.FAVORITES ->
            TelescopeLensVisual(item, palette, covers, size, spin, modifier)
        PlanetKind.GENRE ->
            GenreStellarVisual(item, palette, size, spin, isHero, modifier)
        PlanetKind.LANGUAGE ->
            VoyagerGoldenRecordVisual(
                item = item,
                palette = palette,
                size = size,
                spin = spin,
                isHero = isHero,
                centerCode = if (isHero) {
                    item.title.trim().uppercase(Locale.getDefault()).ifEmpty { languageCode(item.title) }
                } else {
                    languageCode(item.title)
                },
                modifier = modifier
            )
    }
}

/** Pulls up to 6 lifted album colors from the tracks inside [item], falling back to seeded hues. */
private fun resolveCollectionPalette(item: PlanetItem): List<Color> {
    val result = ArrayList<Color>(6)
    val seenKeys = HashSet<String>()
    for (t in item.tracks) {
        val key = t.artworkKey ?: "${t.artist}:${t.album}"
        if (!seenKeys.add(key)) continue
        val sampled = SkyPreload.colorForArtworkKey(t.artworkKey)
            ?: liftToMinimumLuminance(ArtworkCache.paletteForSeed("${t.artist} ${t.album}").start, 0.18f)
        result.add(liftToMinimumLuminance(sampled, 0.20f))
        if (result.size >= 6) break
    }
    if (result.isEmpty()) {
        val base = liftToMinimumLuminance(item.color, 0.22f)
        result.add(base)
        result.add(lerp(base, SpaceTheme.accent, 0.45f))
        result.add(lerp(base, Color.White, 0.35f))
    } else if (result.size == 1) {
        val base = result[0]
        result.add(lerp(base, SpaceTheme.accent, 0.40f))
        result.add(lerp(base, Color.White, 0.30f))
    }
    return result
}

private fun languageCode(title: String): String {
    val clean = title.trim()
    if (clean.isEmpty()) return "??"
    val lower = clean.lowercase()
    return when {
        lower.startsWith("english") || lower == "en" -> "EN"
        lower.startsWith("spanish") || lower.startsWith("español") || lower.startsWith("espanol") || lower == "es" -> "ES"
        lower.startsWith("japanese") || lower.startsWith("日本語") || lower == "ja" || lower == "jp" -> "JP"
        lower.startsWith("korean") || lower.startsWith("한국") || lower == "ko" || lower == "kr" -> "KR"
        lower.startsWith("french") || lower.startsWith("français") || lower == "fr" -> "FR"
        lower.startsWith("german") || lower.startsWith("deutsch") || lower == "de" -> "DE"
        lower.startsWith("italian") || lower.startsWith("italiano") || lower == "it" -> "IT"
        lower.startsWith("portuguese") || lower.startsWith("português") || lower == "pt" -> "PT"
        lower.startsWith("chinese") || lower.startsWith("mandarin") || lower.startsWith("中文") || lower == "zh" -> "ZH"
        lower.startsWith("cantonese") -> "HK"
        lower.startsWith("russian") || lower == "ru" -> "RU"
        lower.startsWith("arabic") || lower == "ar" -> "AR"
        lower.startsWith("hindi") || lower == "hi" -> "HI"
        lower.startsWith("punjabi") || lower == "pa" -> "PA"
        lower.startsWith("bengali") || lower == "bn" -> "BN"
        lower.startsWith("tamil") || lower == "ta" -> "TA"
        lower.startsWith("telugu") || lower == "te" -> "TE"
        lower.startsWith("urdu") || lower == "ur" -> "UR"
        lower.startsWith("marathi") || lower == "mr" -> "MR"
        lower.startsWith("gujarati") || lower == "gu" -> "GU"
        lower.startsWith("persian") || lower.startsWith("farsi") || lower == "fa" -> "FA"
        lower.startsWith("ukrainian") || lower == "uk" -> "UK"
        lower.startsWith("instrumental") -> "IN"
        lower.startsWith("turkish") || lower == "tr" -> "TR"
        lower.startsWith("swedish") || lower == "sv" -> "SV"
        lower.startsWith("norwegian") || lower == "no" -> "NO"
        lower.startsWith("danish") || lower == "da" -> "DA"
        lower.startsWith("finnish") || lower == "fi" -> "FI"
        lower.startsWith("dutch") || lower == "nl" -> "NL"
        lower.startsWith("polish") || lower == "pl" -> "PL"
        lower.startsWith("czech") || lower == "cs" -> "CS"
        lower.startsWith("romanian") || lower == "ro" -> "RO"
        lower.startsWith("hungarian") || lower == "hu" -> "HU"
        lower.startsWith("thai") || lower == "th" -> "TH"
        lower.startsWith("vietnamese") || lower == "vi" -> "VI"
        lower.startsWith("greek") || lower == "el" -> "EL"
        lower.startsWith("hebrew") || lower == "he" -> "HE"
        lower.startsWith("indonesian") || lower == "id" -> "ID"
        lower.startsWith("malay") || lower == "ms" -> "MS"
        lower.startsWith("tagalog") || lower.startsWith("filipino") -> "TL"
        lower.startsWith("swahili") || lower == "sw" -> "SW"
        lower.startsWith("catalan") || lower == "ca" -> "CA"
        lower.startsWith("latin") -> "LA"
        lower.startsWith("unknown") || lower.startsWith("other") -> "—"
        else -> clean.filter { it.isLetterOrDigit() }.take(2).uppercase().ifEmpty { clean.take(2).uppercase() }
    }
}

internal fun DrawScope.drawStarSpikes(center: Offset, length: Float, strokeWidth: Float, color: Color) {
    drawLine(color, Offset(center.x - length, center.y), Offset(center.x + length, center.y), strokeWidth, cap = StrokeCap.Round)
    drawLine(color, Offset(center.x, center.y - length), Offset(center.x, center.y + length), strokeWidth, cap = StrokeCap.Round)
}

// =================================================================================================
// Shared Cosmic Building Blocks (used by Stellar Observatory & GenreStellarObjects)
// =================================================================================================

private data class ClusterStar(val x: Float, val y: Float, val radius: Float, val colorIdx: Int, val spiked: Boolean)
private data class ClusterData(val stars: List<ClusterStar>, val edges: List<Pair<Int, Int>>, val cloudOffsets: List<Offset>)

private data class GalaxyGrain(val lx: Float, val ly: Float, val size: Float, val alpha: Float, val colorIdx: Int, val isKnot: Boolean)
private data class GalaxyData(val tiltDeg: Float, val squash: Float, val grains: List<GalaxyGrain>)

private data class NebulaLobe(val dx: Float, val dy: Float, val rx: Float, val ry: Float, val colorIdx: Int, val alpha: Float)
private data class NebulaFilament(val angle: Float, val bend: Float, val radius: Float, val colorIdx: Int)
private data class NebulaData(val angleDeg: Float, val lobes: List<NebulaLobe>, val filaments: List<NebulaFilament>, val stars: List<ClusterStar>)

@Composable
internal fun ClusterVisual(item: PlanetItem, palette: List<Color>, size: Dp, spin: () -> Float, modifier: Modifier) {
    val data = remember(item.id, item.tracks.size) { buildClusterData(item.seed, item.tracks.size) }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.44f
        val angle = spin() * 360f
        data.cloudOffsets.forEachIndexed { i, off ->
            val col = palette[i % palette.size]
            val gc = Offset(c.x + off.x * r, c.y + off.y * r)
            drawCircle(
                Brush.radialGradient(listOf(col.copy(alpha = 0.24f), Color.Transparent), center = gc, radius = r * 0.85f),
                radius = r * 0.85f,
                center = gc
            )
        }
        rotate(angle * 0.35f, pivot = c) {
            val lineStroke = (r * 0.018f).coerceAtLeast(1f)
            data.edges.forEach { (a, b) ->
                val sa = data.stars[a]
                val sb = data.stars[b]
                drawLine(
                    Color.White.copy(alpha = 0.24f),
                    Offset(c.x + sa.x * r, c.y + sa.y * r),
                    Offset(c.x + sb.x * r, c.y + sb.y * r),
                    strokeWidth = lineStroke
                )
            }
            data.stars.forEach { s ->
                val p = Offset(c.x + s.x * r, c.y + s.y * r)
                val sr = s.radius * r
                val col = palette[s.colorIdx % palette.size]
                drawCircle(
                    Brush.radialGradient(listOf(col.copy(alpha = 0.55f), Color.Transparent), center = p, radius = sr * 3.4f),
                    radius = sr * 3.4f,
                    center = p
                )
                drawCircle(lerp(col, Color.White, 0.55f), sr, p)
                drawCircle(Color.White.copy(alpha = 0.9f), sr * 0.48f, p)
                if (s.spiked) {
                    drawStarSpikes(p, sr * 3.8f, (sr * 0.32f).coerceAtLeast(1f), lerp(col, Color.White, 0.6f).copy(alpha = 0.65f))
                }
            }
        }
    }
}

@Composable
internal fun GalaxyVisual(item: PlanetItem, palette: List<Color>, size: Dp, spin: () -> Float, isHero: Boolean, modifier: Modifier) {
    val data = remember(item.id, isHero) { buildGalaxyData(item.seed, count = if (isHero) 420 else 220) }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val primary = palette[0]
        val secondary = palette[1 % palette.size]
        val spinRad = spin() * 2f * PI.toFloat()
        val cs = cos(spinRad); val sn = sin(spinRad)

        rotate(data.tiltDeg, pivot = c) {
            drawOval(
                Brush.radialGradient(
                    0f to lerp(primary, Color.White, 0.45f).copy(alpha = 0.42f),
                    0.45f to primary.copy(alpha = 0.16f),
                    1f to Color.Transparent,
                    center = c,
                    radius = r * 1.05f
                ),
                topLeft = Offset(c.x - r, c.y - r * data.squash),
                size = Size(r * 2f, r * 2f * data.squash)
            )
            data.grains.forEach { g ->
                val rx = g.lx * cs - g.ly * sn
                val ry = g.lx * sn + g.ly * cs
                val px = c.x + rx * r
                val py = c.y + ry * r * data.squash
                val baseCol = palette[g.colorIdx % palette.size]
                val dist = hypot(g.lx, g.ly)
                val col = lerp(Color.White, baseCol, (dist * 1.15f).coerceIn(0.15f, 0.9f))
                val dotR = g.size * r
                if (g.isKnot) {
                    drawCircle(
                        Brush.radialGradient(listOf(col.copy(alpha = g.alpha * 0.6f), Color.Transparent), center = Offset(px, py), radius = dotR * 3.2f),
                        radius = dotR * 3.2f,
                        center = Offset(px, py)
                    )
                }
                drawCircle(col.copy(alpha = g.alpha), dotR, Offset(px, py))
            }
            drawOval(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.95f),
                    0.35f to lerp(secondary, Color.White, 0.65f).copy(alpha = 0.65f),
                    1f to Color.Transparent,
                    center = c,
                    radius = r * 0.34f
                ),
                topLeft = Offset(c.x - r * 0.34f, c.y - r * 0.34f * data.squash.coerceAtLeast(0.55f)),
                size = Size(r * 0.68f, r * 0.68f * data.squash.coerceAtLeast(0.55f))
            )
        }
    }
}

@Composable
internal fun NebulaVisual(item: PlanetItem, palette: List<Color>, size: Dp, spin: () -> Float, modifier: Modifier) {
    val data = remember(item.id) { buildNebulaData(item.seed) }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.45f
        val drift = sin(spin() * 2f * PI.toFloat())
        rotate(data.angleDeg + drift * 6f, pivot = c) {
            data.lobes.forEach { lobe ->
                val col = palette[lobe.colorIdx % palette.size]
                val lc = Offset(c.x + lobe.dx * r, c.y + lobe.dy * r)
                val maxR = maxOf(lobe.rx, lobe.ry) * r
                drawOval(
                    Brush.radialGradient(
                        0f to lerp(col, Color.White, 0.25f).copy(alpha = lobe.alpha),
                        0.55f to col.copy(alpha = lobe.alpha * 0.45f),
                        1f to Color.Transparent,
                        center = lc,
                        radius = maxR
                    ),
                    topLeft = Offset(lc.x - lobe.rx * r, lc.y - lobe.ry * r),
                    size = Size(lobe.rx * 2f * r, lobe.ry * 2f * r)
                )
            }
            data.filaments.forEach { fil ->
                val col = lerp(palette[fil.colorIdx % palette.size], Color.White, 0.5f)
                val p = Path().apply {
                    val sx = c.x - r * fil.radius * 0.85f
                    val ex = c.x + r * fil.radius * 0.85f
                    val sy = c.y + fil.angle * r * 0.25f
                    moveTo(sx, sy)
                    cubicTo(
                        c.x - r * 0.25f, c.y + fil.bend * r * 0.45f,
                        c.x + r * 0.25f, c.y - fil.bend * r * 0.45f,
                        ex, c.y - fil.angle * r * 0.25f
                    )
                }
                drawPath(p, col.copy(alpha = 0.16f), style = Stroke(width = r * 0.10f, cap = StrokeCap.Round))
                drawPath(p, col.copy(alpha = 0.42f), style = Stroke(width = (r * 0.024f).coerceAtLeast(1.2f), cap = StrokeCap.Round))
            }
            drawOval(
                Brush.radialGradient(
                    0f to Color.Black.copy(alpha = 0.58f),
                    0.65f to Color.Black.copy(alpha = 0.22f),
                    1f to Color.Transparent,
                    center = c,
                    radius = r * 0.62f
                ),
                topLeft = Offset(c.x - r * 0.62f, c.y - r * 0.13f),
                size = Size(r * 1.24f, r * 0.26f)
            )
            data.stars.forEach { s ->
                val p = Offset(c.x + s.x * r, c.y + s.y * r)
                val sr = s.radius * r
                drawCircle(Color.White.copy(alpha = 0.25f), sr * 2.5f, p)
                drawCircle(Color.White.copy(alpha = 0.92f), sr, p)
                if (s.spiked) {
                    drawStarSpikes(p, sr * 3.5f, (sr * 0.35f).coerceAtLeast(0.9f), Color.White.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@Composable
internal fun TelescopeLensVisual(
    item: PlanetItem,
    palette: List<Color>,
    covers: List<ImageBitmap>,
    size: Dp,
    spin: () -> Float,
    modifier: Modifier
) {
    val fallbackCluster = remember(item.id, item.tracks.size) { buildClusterData(item.seed, item.tracks.size) }
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.40f
        val thin = (r * 0.022f).coerceAtLeast(1.1f)
        val primary = palette[0]
        val secondary = palette[1 % palette.size]

        drawCircle(
            Brush.radialGradient(
                0.68f to primary.copy(alpha = 0.36f),
                0.88f to secondary.copy(alpha = 0.14f),
                1f to Color.Transparent,
                center = c,
                radius = r * 1.24f
            ),
            radius = r * 1.24f,
            center = c
        )

        val lensPath = Path().apply { addOval(Rect(c, r)) }
        clipPath(lensPath) {
            drawCircle(Color(0xFF0A0B10), r, c)
            val left = (c.x - r).roundToInt()
            val top = (c.y - r).roundToInt()
            val side = (r * 2f).roundToInt().coerceAtLeast(1)
            when {
                covers.size >= 4 -> {
                    val half = (side / 2).coerceAtLeast(1)
                    drawCoverTile(covers[0], IntOffset(left, top), IntSize(half, half))
                    drawCoverTile(covers[1], IntOffset(left + half, top), IntSize(side - half, half))
                    drawCoverTile(covers[2], IntOffset(left, top + half), IntSize(half, side - half))
                    drawCoverTile(covers[3], IntOffset(left + half, top + half), IntSize(side - half, side - half))
                }
                covers.size >= 2 -> {
                    val half = (side / 2).coerceAtLeast(1)
                    drawCoverTile(covers[0], IntOffset(left, top), IntSize(half, side))
                    drawCoverTile(covers[1], IntOffset(left + half, top), IntSize(side - half, side))
                }
                covers.size == 1 -> {
                    drawCoverTile(covers[0], IntOffset(left, top), IntSize(side, side))
                }
                else -> {
                    fallbackCluster.stars.forEach { s ->
                        val p = Offset(c.x + s.x * r * 0.85f, c.y + s.y * r * 0.85f)
                        val col = palette[s.colorIdx % palette.size]
                        drawCircle(col.copy(alpha = 0.45f), s.radius * r * 2.5f, p)
                        drawCircle(Color.White.copy(alpha = 0.9f), s.radius * r * 0.8f, p)
                    }
                }
            }

            drawCircle(
                Brush.radialGradient(
                    0.55f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.58f),
                    center = c,
                    radius = r
                ),
                radius = r,
                center = c
            )
            drawLine(Color.Black.copy(alpha = 0.55f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), thin * 0.9f)
            drawLine(Color.Black.copy(alpha = 0.55f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), thin * 0.9f)
            drawLine(Color.White.copy(alpha = 0.22f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), thin * 0.45f)
            drawLine(Color.White.copy(alpha = 0.22f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), thin * 0.45f)
            drawCircle(Color.White.copy(alpha = 0.24f), r * 0.22f, c, style = Stroke(width = thin * 0.7f))
        }

        drawCircle(Color.White.copy(alpha = 0.42f), r, c, style = Stroke(width = thin * 1.1f))
        rotate(spin() * 360f * 0.25f, pivot = c) {
            val outer = r * 1.10f
            drawCircle(
                SpaceTheme.accent.copy(alpha = 0.35f),
                outer,
                c,
                style = Stroke(width = thin * 0.65f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(r * 0.18f, r * 0.16f)))
            )
            for (k in 0 until 4) {
                val a = k * (PI.toFloat() / 2f)
                drawLine(
                    SpaceTheme.accent.copy(alpha = 0.8f),
                    Offset(c.x + cos(a) * r * 0.98f, c.y + sin(a) * r * 0.98f),
                    Offset(c.x + cos(a) * r * 1.15f, c.y + sin(a) * r * 1.15f),
                    strokeWidth = thin * 1.1f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
internal fun VoyagerGoldenRecordVisual(
    item: PlanetItem,
    palette: List<Color>,
    size: Dp,
    spin: () -> Float,
    isHero: Boolean,
    centerCode: String? = null,
    modifier: Modifier = Modifier
) {
    val pulsarLines = remember(item.id) {
        val rnd = Random(item.seed.toLong() xor 0x706147L)
        List(9) { i ->
            val a = i * (2f * PI.toFloat() / 9f) + (rnd.nextFloat() - 0.5f) * 0.28f
            val len = 0.34f + rnd.nextFloat() * 0.42f
            a to len
        }
    }
    val codePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
            isFakeBoldText = true
        }
    }
    val heroLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    val fullLabel = centerCode?.takeIf { isHero && it.length > 2 }
    val showFullLabel = fullLabel != null
    Canvas(modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.42f
        val thin = (r * 0.016f).coerceAtLeast(1f)
        val goldBright = Color(0xFFFFE4A8)
        val goldMid = Color(0xFFD4A24E)
        val goldDark = Color(0xFF6B4D1E)

        drawCircle(
            Brush.radialGradient(listOf(goldMid.copy(alpha = 0.30f), Color.Transparent), center = c, radius = r * 1.24f),
            radius = r * 1.24f,
            center = c
        )

        rotate(spin() * 360f, pivot = c) {
            drawCircle(
                Brush.sweepGradient(
                    0.0f to goldDark,
                    0.18f to goldBright,
                    0.38f to goldMid,
                    0.52f to goldDark,
                    0.72f to goldBright,
                    0.88f to goldMid,
                    1.0f to goldDark,
                    center = c
                ),
                radius = r,
                center = c
            )
            val grooveCount = if (isHero) 12 else 7
            val startFrac = when {
                showFullLabel -> 0.52f
                centerCode != null -> 0.44f
                else -> 0.34f
            }
            for (g in 1..grooveCount) {
                val gr = r * (startFrac + (0.96f - startFrac) * (g.toFloat() / grooveCount))
                drawCircle(Color.Black.copy(alpha = 0.22f), gr, c, style = Stroke(width = thin * 0.75f))
            }
            val origin = Offset(c.x - r * 0.36f, c.y + r * 0.22f)
            pulsarLines.forEach { (ang, len) ->
                val ex = origin.x + cos(ang) * r * len * 0.52f
                val ey = origin.y + sin(ang) * r * len * 0.52f
                drawLine(Color(0xFF2B1C08).copy(alpha = 0.65f), origin, Offset(ex, ey), thin * 0.85f)
                drawCircle(Color(0xFFFFF3D1).copy(alpha = 0.75f), thin * 1.1f, Offset(ex, ey))
            }
            val diag = Offset(c.x + r * 0.36f, c.y - r * 0.34f)
            drawCircle(Color(0xFF2B1C08).copy(alpha = 0.65f), r * 0.13f, diag, style = Stroke(width = thin))
            drawCircle(Color(0xFF2B1C08).copy(alpha = 0.75f), r * 0.038f, diag)
        }

        val centerR = when {
            showFullLabel -> r * 0.46f
            centerCode != null -> r * 0.36f
            else -> r * 0.22f
        }
        drawCircle(Color(0xFF14110B), centerR, c)
        drawCircle(
            if (centerCode != null) goldBright.copy(alpha = 0.75f) else palette[0].copy(alpha = 0.65f),
            centerR,
            c,
            style = Stroke(width = thin * 1.4f)
        )
        if (fullLabel != null) {
            drawCircle(
                goldBright.copy(alpha = 0.32f),
                centerR * 0.88f,
                c,
                style = Stroke(width = thin * 0.75f)
            )
            // Subtle Voyager plaque accents above and below the full language name
            drawCircle(goldBright.copy(alpha = 0.55f), thin * 1.15f, Offset(c.x, c.y - centerR * 0.52f))
            drawCircle(goldBright.copy(alpha = 0.55f), thin * 1.15f, Offset(c.x, c.y + centerR * 0.52f))

            heroLabelPaint.color = SpaceTheme.accentSoft.toArgb()
            heroLabelPaint.letterSpacing = if (fullLabel.length <= 7) 0.08f else 0.04f

            val lines = if (fullLabel.length > 13 && ' ' in fullLabel) {
                val splitIdx = fullLabel.indexOf(' ', fullLabel.length / 2).takeIf { it > 0 }
                    ?: fullLabel.lastIndexOf(' ')
                if (splitIdx > 0) {
                    listOf(fullLabel.substring(0, splitIdx).trim(), fullLabel.substring(splitIdx + 1).trim())
                } else listOf(fullLabel)
            } else {
                listOf(fullLabel)
            }

            val maxWidth = if (lines.size > 1) centerR * 1.42f else centerR * 1.54f
            val baseSize = if (lines.size > 1) centerR * 0.30f else centerR * 0.40f
            heroLabelPaint.textSize = baseSize
            val widest = lines.maxOf { heroLabelPaint.measureText(it) }
            if (widest > maxWidth && widest > 0f) {
                heroLabelPaint.textSize = baseSize * (maxWidth / widest)
            }
            val fm = heroLabelPaint.fontMetrics
            drawIntoCanvas { canvas ->
                if (lines.size == 1) {
                    canvas.nativeCanvas.drawText(
                        lines[0],
                        c.x,
                        c.y - (fm.ascent + fm.descent) / 2f,
                        heroLabelPaint
                    )
                } else {
                    val lineGap = (fm.descent - fm.ascent) * 0.56f
                    val midY = -(fm.ascent + fm.descent) / 2f
                    canvas.nativeCanvas.drawText(lines[0], c.x, c.y - lineGap + midY, heroLabelPaint)
                    canvas.nativeCanvas.drawText(lines[1], c.x, c.y + lineGap + midY, heroLabelPaint)
                }
            }
        } else if (centerCode != null) {
            codePaint.textSize = centerR * 0.96f
            codePaint.letterSpacing = 0.10f
            codePaint.color = SpaceTheme.accentSoft.toArgb()
            val fm = codePaint.fontMetrics
            drawIntoCanvas {
                it.nativeCanvas.drawText(centerCode, c.x, c.y - (fm.ascent + fm.descent) / 2f, codePaint)
            }
        } else {
            drawCircle(Color(0xFF040509), r * 0.08f, c)
        }

        drawCircle(goldBright.copy(alpha = 0.7f), r, c, style = Stroke(width = thin * 1.1f))
    }
}

private fun DrawScope.drawCoverTile(image: ImageBitmap, dstOffset: IntOffset, dstSize: IntSize) {
    val side = min(image.width, image.height)
    val sx = (image.width - side) / 2
    val sy = (image.height - side) / 2
    drawImage(
        image = image,
        srcOffset = IntOffset(sx, sy),
        srcSize = IntSize(side, side),
        dstOffset = dstOffset,
        dstSize = dstSize
    )
}

private fun buildClusterData(seed: Int, trackCount: Int): ClusterData {
    val rnd = Random(seed.toLong() xor 0x31F9A2L)
    val count = (trackCount.coerceIn(5, 16) + 3).coerceAtMost(18)
    val stars = ArrayList<ClusterStar>(count)
    repeat(count) { i ->
        var x = 0f
        var y = 0f
        repeat(16) {
            val ang = rnd.nextFloat() * 2f * PI.toFloat()
            val rad = sqrt(rnd.nextFloat()) * 0.82f
            val cx = cos(ang) * rad
            val cy = sin(ang) * rad
            if (stars.none { hypot(it.x - cx, it.y - cy) < 0.20f }) {
                x = cx; y = cy; return@repeat
            }
            x = cx; y = cy
        }
        val major = i < 4
        val radius = if (major) 0.055f + rnd.nextFloat() * 0.032f else 0.022f + rnd.nextFloat() * 0.024f
        stars.add(ClusterStar(x, y, radius, i, spiked = i < 2))
    }
    val anchorCount = min(stars.size, 7)
    val edges = ArrayList<Pair<Int, Int>>()
    val visited = BooleanArray(anchorCount)
    visited[0] = true
    repeat(anchorCount - 1) {
        var bestA = 0
        var bestB = 0
        var bestD = Float.MAX_VALUE
        for (a in 0 until anchorCount) {
            if (!visited[a]) continue
            for (b in 0 until anchorCount) {
                if (visited[b]) continue
                val d = hypot(stars[a].x - stars[b].x, stars[a].y - stars[b].y)
                if (d < bestD) { bestD = d; bestA = a; bestB = b }
            }
        }
        visited[bestB] = true
        edges.add(bestA to bestB)
    }
    val clouds = List(3) {
        Offset((rnd.nextFloat() - 0.5f) * 0.55f, (rnd.nextFloat() - 0.5f) * 0.55f)
    }
    return ClusterData(stars, edges, clouds)
}

private fun buildGalaxyData(seed: Int, count: Int): GalaxyData {
    val rnd = Random(seed.toLong() xor 0x67A11BL)
    val tiltDeg = -34f + rnd.nextFloat() * 68f
    val squash = 0.36f + rnd.nextFloat() * 0.22f
    val arms = if ((seed ushr 2) % 3 == 0) 3 else 2
    val winding = 2.6f + rnd.nextFloat() * 1.4f
    val grains = ArrayList<GalaxyGrain>(count)
    repeat(count) { i ->
        val t = rnd.nextFloat().pow(0.75f)
        val arm = i % arms
        val baseAngle = arm * (2f * PI.toFloat() / arms) + t * winding
        val spread = (0.12f + 0.28f * t) * rnd.nextGaussian().toFloat()
        val ang = baseAngle + spread
        val rad = (0.06f + 0.88f * t + rnd.nextGaussian().toFloat() * 0.05f).coerceIn(0.02f, 0.98f)
        val knot = i % 19 == 0 && t in 0.2f..0.8f
        val size = if (knot) 0.028f + rnd.nextFloat() * 0.018f else 0.008f + rnd.nextFloat() * 0.016f
        val alpha = (0.95f - t * 0.55f).coerceIn(0.22f, 0.92f)
        grains.add(GalaxyGrain(cos(ang) * rad, sin(ang) * rad, size, alpha, arm + (i % 3), knot))
    }
    return GalaxyData(tiltDeg, squash, grains)
}

private fun buildNebulaData(seed: Int): NebulaData {
    val rnd = Random(seed.toLong() xor 0x9934E1L)
    val angleDeg = -45f + rnd.nextFloat() * 90f
    val lobes = List(7) { i ->
        val along = (i - 3) * 0.16f + (rnd.nextFloat() - 0.5f) * 0.14f
        val across = (rnd.nextFloat() - 0.5f) * 0.38f
        NebulaLobe(
            dx = along,
            dy = across,
            rx = 0.34f + rnd.nextFloat() * 0.34f,
            ry = 0.22f + rnd.nextFloat() * 0.28f,
            colorIdx = i,
            alpha = 0.28f + rnd.nextFloat() * 0.24f
        )
    }
    val filaments = List(3) { i ->
        NebulaFilament(
            angle = (rnd.nextFloat() - 0.5f) * 1.1f,
            bend = (if (i % 2 == 0) 1f else -1f) * (0.4f + rnd.nextFloat() * 0.6f),
            radius = 0.65f + rnd.nextFloat() * 0.28f,
            colorIdx = i
        )
    }
    val stars = List(10) { i ->
        ClusterStar(
            x = (rnd.nextFloat() - 0.5f) * 1.35f,
            y = (rnd.nextFloat() - 0.5f) * 0.85f,
            radius = if (i < 2) 0.042f else 0.016f + rnd.nextFloat() * 0.018f,
            colorIdx = i,
            spiked = i == 0
        )
    }
    return NebulaData(angleDeg, lobes, filaments, stars)
}
