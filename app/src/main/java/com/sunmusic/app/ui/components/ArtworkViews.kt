package com.sunmusic.app.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.BackgroundStyle
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.LocalSunColors
import kotlin.math.abs

@Composable
fun rememberArtworkBitmap(
    artworkCache: ArtworkCache?,
    artworkKey: String?
): ImageBitmap? {
    var bitmap by remember(artworkCache, artworkKey) { mutableStateOf(artworkCache?.peekArtwork(artworkKey)) }
    LaunchedEffect(artworkCache, artworkKey) {
        if (bitmap != null) return@LaunchedEffect
        bitmap = if (artworkCache != null && !artworkKey.isNullOrBlank()) {
            artworkCache.loadArtwork(artworkKey)
        } else {
            null
        }
    }
    return bitmap
}

/**
 * Renders either decoded album artwork or Sun's signature gradient + translucent disc cover art.
 */
@Composable
fun SunArtworkSurface(
    seed: String,
    artworkKey: String?,
    artworkCache: ArtworkCache?,
    modifier: Modifier = Modifier,
    showSunCircle: Boolean = true
) {
    val bitmap = rememberArtworkBitmap(artworkCache, artworkKey)
    val palette = remember(seed) { ArtworkCache.paletteForSeed(seed) }

    Box(modifier = modifier) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(palette.start, palette.end),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
                if (showSunCircle) {
                    val radius = size.minDimension * 0.25f
                    drawCircle(
                        color = palette.accentCircle,
                        radius = radius,
                        center = Offset(size.width * 0.5f, size.height * 0.48f)
                    )
                }
            }
        }
    }
}

/**
 * Physical CD jewel case with frosted plastic border, subtle spine highlight, and optional banner.
 */
@Composable
fun CdJewelCaseCard(
    seed: String,
    artworkKey: String?,
    artworkCache: ArtworkCache?,
    modifier: Modifier = Modifier,
    bannerTitle: String? = null,
    showLeftSpine: Boolean = false
) {
    val frameColor = Color(0xFFDCDDD5)
    Box(
        modifier = modifier
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(6.dp),
                ambientColor = Color.Black.copy(alpha = 0.22f),
                spotColor = Color.Black.copy(alpha = 0.22f)
            )
            .clip(RoundedCornerShape(6.dp))
            .background(frameColor)
            .border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
            .padding(if (showLeftSpine) 3.dp else 7.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(3.dp))
        ) {
            SunArtworkSurface(
                seed = seed,
                artworkKey = artworkKey,
                artworkCache = artworkCache,
                modifier = Modifier.fillMaxSize()
            )

            if (showLeftSpine) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(10.dp)
                        .background(Color.Black.copy(alpha = 0.28f))
                        .align(Alignment.CenterStart)
                )
            }

            if (bannerTitle != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(Color(0xD91A1B16))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = bannerTitle,
                        color = Color(0xFFF6F7F0),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Printable silver-white CD-R disc with handwritten-style sharpie title (Favorites & user playlists).
 */
@Composable
fun PrintableCdrDisc(
    title: String,
    isFavorites: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp,
    coverStyle: String = "cdr_classic"
) {
    val style = remember(coverStyle) { com.sunmusic.app.core.model.PlaylistCoverStyle.fromWire(coverStyle) }
    val (discColors, labelColor, ringColor) = when (style) {
        com.sunmusic.app.core.model.PlaylistCoverStyle.CDR_CLASSIC -> Triple(
            listOf(Color(0xFFEBEDF2), Color(0xFFDCE0EA), Color(0xFFE9ECF2)),
            Color(0xFF283A73),
            Color(0xFF9EA6B8)
        )
        com.sunmusic.app.core.model.PlaylistCoverStyle.AMBER_SUN -> Triple(
            listOf(Color(0xFFF6D08A), Color(0xFFEB9A27), Color(0xFFF3C167)),
            Color(0xFF2B1C08),
            Color(0xFF9C6010)
        )
        com.sunmusic.app.core.model.PlaylistCoverStyle.MIDNIGHT_MATTE -> Triple(
            listOf(Color(0xFF2B2E36), Color(0xFF1A1C21), Color(0xFF343842)),
            Color(0xFFF2F3EB),
            Color(0xFF6B7080)
        )
        com.sunmusic.app.core.model.PlaylistCoverStyle.ROSE_GOLD -> Triple(
            listOf(Color(0xFFF4D9D5), Color(0xFFE5A49B), Color(0xFFF1CCC6)),
            Color(0xFF5A1D24),
            Color(0xFFB5726B)
        )
        com.sunmusic.app.core.model.PlaylistCoverStyle.MINT_HOLO -> Triple(
            listOf(Color(0xFFD6F1E6), Color(0xFF8CD9BC), Color(0xFFC5ECE0)),
            Color(0xFF124637),
            Color(0xFF4CA888)
        )
    }

    val strokeScale = (size.value / 148f).coerceIn(0.45f, 1.2f)

    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.16f)
            )
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f
            val holeR = r * 0.125f
            drawCircle(
                brush = Brush.linearGradient(
                    colors = discColors,
                    start = Offset(0f, 0f),
                    end = Offset(this.size.width, this.size.height)
                ),
                radius = r
            )
            // Subtle concentric disc tracks
            for (i in 1..6) {
                drawCircle(
                    color = ringColor.copy(alpha = 0.16f),
                    radius = r * (0.42f + i * 0.085f),
                    style = Stroke(width = (1f * strokeScale).dp.toPx())
                )
            }
            // Outer rim highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.65f),
                radius = r - (1f * strokeScale).dp.toPx(),
                style = Stroke(width = (2f * strokeScale).dp.toPx())
            )
            // Inner frosted plastic ring
            drawCircle(
                color = ringColor.copy(alpha = 0.45f),
                radius = r * 0.29f,
                style = Stroke(width = (1.5f * strokeScale).dp.toPx())
            )
            // Real transparent center spindle hole so tray hub teeth / paper show through
            drawCircle(
                color = Color.Black,
                radius = holeR,
                center = c,
                blendMode = BlendMode.Clear
            )
            drawCircle(
                color = ringColor.copy(alpha = 0.8f),
                radius = holeR,
                center = c,
                style = Stroke(width = (1f * strokeScale).dp.toPx())
            )
        }

        // Sharpie handwritten label on upper arc (scaled proportionally; hidden on tiny swatches)
        if (size >= 64.dp) {
            val labelHorizontalPad = size * 0.14f
            val labelFontSize = (size.value * 0.075f).coerceIn(6f, 13f).sp
            Text(
                text = title.uppercase(),
                color = labelColor,
                fontSize = labelFontSize,
                fontWeight = FontWeight.Black,
                fontStyle = FontStyle.Italic,
                fontFamily = FontFamily.SansSerif,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = size * 0.19f, start = labelHorizontalPad, end = labelHorizontalPad)
                    .rotate(-5f)
            )
        }

        if (isFavorites) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = null,
                tint = Color(0xFFA6291D),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = size * 0.16f)
                    .size(size * 0.175f)
            )
        }
    }
}

/**
 * Stylized geometric vinyl/CD disc used for Genres and Languages rows in Playlists.
 */
@Composable
fun StylizedCollectionDisc(
    seed: String,
    modifier: Modifier = Modifier,
    size: Dp = 116.dp
) {
    val styleVariant = remember(seed) { (abs(seed.hashCode().toLong()) % 3L).toInt() }
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 6.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.18f),
                spotColor = Color.Black.copy(alpha = 0.18f)
            )
            .clip(CircleShape)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            val r = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            when (styleVariant) {
                0 -> {
                    // Deep navy + coral rising sun + horizon line (matching Electronic/Folk screenshot!)
                    drawCircle(color = Color(0xFF243B5E), radius = r)
                    drawCircle(
                        color = Color(0xFFF17D59),
                        radius = r * 0.56f,
                        center = Offset(this.size.width * 0.66f, this.size.height * 0.36f)
                    )
                    drawLine(
                        color = Color(0xFFE9ECF2),
                        start = Offset(0f, this.size.height * 0.68f),
                        end = Offset(this.size.width, this.size.height * 0.68f),
                        strokeWidth = 2.dp.toPx()
                    )
                }
                1 -> {
                    // Golden amber + charcoal inner square (matching Indie Pop screenshot!)
                    drawCircle(color = Color(0xFFE4B443), radius = r)
                    val sq = this.size.minDimension * 0.54f
                    drawRect(
                        color = Color(0xFF2B2B27),
                        topLeft = Offset((this.size.width - sq) / 2f, (this.size.height - sq) / 2f),
                        size = Size(sq, sq)
                    )
                }
                else -> {
                    // Sage-teal + warm ochre sun
                    drawCircle(color = Color(0xFF285957), radius = r)
                    drawCircle(
                        color = Color(0xFFEB9A27),
                        radius = r * 0.50f,
                        center = Offset(this.size.width * 0.35f, this.size.height * 0.42f)
                    )
                }
            }

            // Grooves
            for (i in 1..7) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.09f),
                    radius = r * (0.38f + i * 0.08f),
                    style = Stroke(width = 0.9.dp.toPx())
                )
            }
            // Translucent hub
            drawCircle(
                color = Color.White.copy(alpha = 0.32f),
                radius = r * 0.27f,
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.55f),
                radius = r * 0.27f,
                center = center,
                style = Stroke(width = 1.2.dp.toPx())
            )
            // Real transparent center spindle hole
            drawCircle(
                color = Color.Black,
                radius = r * 0.105f,
                center = center,
                blendMode = BlendMode.Clear
            )
        }
    }
}

/**
 * Full-screen reactive paper / gradient / blurred-artwork / subtle texture background.
 */
@Composable
fun SunBackgroundLayer(
    currentTrackSeed: String?,
    modifier: Modifier = Modifier,
    artworkKey: String? = null,
    artworkCache: ArtworkCache? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalSunColors.current
    val settings = LocalAppSettings.current
    val palette = remember(currentTrackSeed) {
        ArtworkCache.paletteForSeed(currentTrackSeed ?: "sun")
    }
    val canBlurArtwork = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val artworkBitmap = if (settings.backgroundStyle == BackgroundStyle.ARTWORK && canBlurArtwork) {
        rememberArtworkBitmap(artworkCache, artworkKey)
    } else {
        null
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .background(colors.paper)
    ) {
        when (settings.backgroundStyle) {
            BackgroundStyle.SOLID -> Unit
            BackgroundStyle.GRADIENT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.14f),
                                    colors.paper,
                                    colors.paper
                                )
                            )
                        )
                )
            }
            BackgroundStyle.ARTWORK -> {
                if (artworkBitmap != null && canBlurArtwork) {
                    val imgMod = Modifier
                        .fillMaxSize()
                        .scale(1.18f)
                        .blur(38.dp)
                        .alpha(if (colors.isDark) 0.34f else 0.28f)
                    Image(
                        bitmap = artworkBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = imgMod
                    )
                    // Soft readability veil blending blurred cover into paper tone
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        colors.paper.copy(alpha = if (colors.isDark) 0.56f else 0.62f),
                                        colors.paper.copy(alpha = if (colors.isDark) 0.72f else 0.76f),
                                        colors.paper.copy(alpha = if (colors.isDark) 0.88f else 0.90f)
                                    )
                                )
                            )
                    )
                } else {
                    val gradStart = palette.start.copy(alpha = if (colors.isDark) 0.26f else 0.24f)
                    val gradEnd = palette.end.copy(alpha = if (colors.isDark) 0.14f else 0.12f)
                    val paperColor = colors.paper
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val radius = (size.maxDimension * 0.85f).coerceAtLeast(1f)
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(gradStart, gradEnd, paperColor),
                                        center = Offset(size.width * 0.5f, size.height * 0.35f),
                                        radius = radius
                                    )
                                )
                            }
                    )
                }
            }
            BackgroundStyle.TEXTURE -> {
                val dotColor = colors.ink.copy(alpha = if (colors.isDark) 0.045f else 0.035f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val step = 18.dp.toPx().coerceAtLeast(1f)
                            val strokeWidth = 2.dp.toPx()
                            val points = ArrayList<Offset>()
                            var y = 0f
                            var row = 0
                            while (y < size.height) {
                                var x = if (row % 2 == 0) 0f else step / 2f
                                while (x < size.width) {
                                    points.add(Offset(x, y))
                                    x += step
                                }
                                y += step
                                row++
                            }
                            onDrawBehind {
                                drawPoints(
                                    points = points,
                                    pointMode = PointMode.Points,
                                    color = dotColor,
                                    strokeWidth = strokeWidth,
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                )
            }
        }
        content()
    }
}
