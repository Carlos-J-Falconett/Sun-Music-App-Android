package com.sunmusic.app.ui.details

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.CollectionKind
import com.sunmusic.app.ui.components.PrintableCdrDisc
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.nowplaying.CdDiscGraphic
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val CaseFrameColor = Color(0xFFDCDDD5)
private val BookletPaper = Color(0xFFF3F0E6)
private val BookletInk = Color(0xFF1B1C18)
private val BookletMutedInk = Color(0xFF6E6F66)

/**
 * Album / playlist header that physically opens like a CD jewel case: the closed case sits in the
 * middle, then the cover swings open on its left hinge like a book while the tray slides right,
 * revealing the liner notes inside the cover and the disc seated in its tray (which settles with a
 * small turn). Plays once per visit; returning to the page shows it already open.
 */
@Composable
fun OpeningJewelCase(
    collection: CollectionGroup,
    artworkCache: ArtworkCache,
    playlistCoverStyle: String?,
    modifier: Modifier = Modifier
) {
    val settings = LocalAppSettings.current
    var hasOpened by rememberSaveable(collection.id) { mutableStateOf(false) }
    val startOpen = hasOpened || settings.reducedMotion
    val open = remember(collection.id) { Animatable(if (startOpen) 1f else 0f) }
    val discSettle = remember(collection.id) { Animatable(if (startOpen) 1f else 0f) }

    LaunchedEffect(collection.id) {
        if (open.value >= 1f) return@LaunchedEffect
        // Let the page land before the lid starts moving
        delay(140L)
        coroutineScope {
            launch {
                open.animateTo(1f, tween(durationMillis = 820, easing = CubicBezierEasing(0.32f, 0f, 0.18f, 1f)))
            }
            launch {
                delay(560L)
                discSettle.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 120f))
            }
        }
        hasOpened = true
    }

    val seed = "${collection.subtitle} ${collection.title}"

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(2f)
            .graphicsLayer {
                // Starts lifted toward the viewer (closer to the size of the case on the shelf) and
                // settles into place as it opens
                val lift = 1.12f - 0.12f * open.value
                scaleX = lift
                scaleY = lift
            }
            .semantics { contentDescription = "CD case for ${collection.title}" }
    ) {
        val half = maxWidth / 2
        val halfPx = with(LocalDensity.current) { half.toPx() }
        val caseShape = RoundedCornerShape(6.dp)

        // Tray: closed it sits centred under the lid, open it occupies the right half
        Box(
            modifier = Modifier
                .size(half)
                .graphicsLayer {
                    translationX = halfPx * (0.5f + 0.5f * open.value)
                    shadowElevation = 8.dp.toPx()
                    shape = caseShape
                    clip = true
                }
                .background(CaseFrameColor)
                .border(1.dp, Color.White.copy(alpha = 0.65f), caseShape)
                .padding(3.dp)
        ) {
            CaseTray(
                discSize = half * 0.84f,
                disc = { discModifier ->
                    Box(
                        modifier = discModifier.graphicsLayer {
                            // The disc settles into the hub as the lid clears it
                            val s = discSettle.value
                            val scale = 0.95f + 0.05f * s
                            scaleX = scale
                            scaleY = scale
                        }
                    ) {
                        if (collection.kind == CollectionKind.PLAYLIST && playlistCoverStyle != null) {
                            PrintableCdrDisc(
                                title = collection.title,
                                isFavorites = false,
                                coverStyle = playlistCoverStyle,
                                size = half * 0.84f,
                                modifier = Modifier.graphicsLayer { rotationZ = 34f * discSettle.value }
                            )
                        } else {
                            CdDiscGraphic(
                                seed = seed,
                                artworkKey = collection.artworkKey,
                                artworkCache = artworkCache,
                                size = half * 0.84f,
                                rotationProvider = { 34f * discSettle.value }
                            )
                        }
                    }
                }
            )
            // Shade cast by the lid while it hangs over the tray
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = sin(PI * open.value).toFloat() * 0.45f }
                    .background(
                        Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))
                    )
            )
        }

        // Lid: hinged on its left edge (the tray's left edge), swings 180° over to the left half
        Box(
            modifier = Modifier
                .size(half)
                .graphicsLayer {
                    val p = open.value
                    translationX = halfPx * (0.5f + 0.5f * p)
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    rotationY = -180f * p
                    cameraDistance = 9f * density
                    shadowElevation = 8.dp.toPx() * (1f - sin(PI * p).toFloat() * 0.6f)
                    shape = caseShape
                    clip = true
                }
                .background(CaseFrameColor)
                .border(1.dp, Color.White.copy(alpha = 0.65f), caseShape)
                .padding(3.dp)
        ) {
            // Outside of the cover: visible for the first half of the swing
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (open.value < 0.5f) 1f else 0f }
            ) {
                CoverFront(seed = seed, collection = collection, artworkCache = artworkCache)
            }
            // Inside of the cover (liner notes): mirrored so it reads correctly once flipped over
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = if (open.value >= 0.5f) 1f else 0f
                        scaleX = -1f
                    }
            ) {
                LinerNotes(collection = collection, half = half)
            }
            // Light falloff as the lid turns edge-on
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val turn = sin(PI * open.value).toFloat()
                        alpha = turn * 0.5f
                    }
                    .background(Color.Black)
            )
        }
    }
}

@Composable
private fun CaseTray(
    discSize: Dp,
    disc: @Composable (Modifier) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(3.dp))
            .background(
                Brush.radialGradient(listOf(Color(0xFF45463F), Color(0xFF1C1D1A)))
            ),
        contentAlignment = Alignment.Center
    ) {
        // Moulded hub teeth the disc clips onto
        Canvas(modifier = Modifier.size(discSize)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            drawCircle(Color.White.copy(alpha = 0.08f), radius = r, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.18f), radius = r * 0.2f, center = c)
            for (i in 0 until 8) {
                val a = i * (2 * PI / 8)
                val inner = Offset(c.x + cos(a).toFloat() * r * 0.08f, c.y + sin(a).toFloat() * r * 0.08f)
                val outer = Offset(c.x + cos(a).toFloat() * r * 0.19f, c.y + sin(a).toFloat() * r * 0.19f)
                drawLine(Color.White.copy(alpha = 0.35f), inner, outer, strokeWidth = 2.dp.toPx())
            }
        }
        disc(Modifier)
        // Hinge on the tray's left edge
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(7.dp)
                .background(Color.Black.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun CoverFront(
    seed: String,
    collection: CollectionGroup,
    artworkCache: ArtworkCache
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(3.dp))
    ) {
        SunArtworkSurface(
            seed = seed,
            artworkKey = collection.artworkKey,
            artworkCache = artworkCache,
            modifier = Modifier.fillMaxSize()
        )
        // Spine side of the cover
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(9.dp)
                .background(Color.Black.copy(alpha = 0.28f))
        )
        // Plastic sheen
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.Transparent, Color.White.copy(alpha = 0.06f))
                    )
                )
        )
    }
}

@Composable
private fun LinerNotes(collection: CollectionGroup, half: Dp) {
    val titleSize = (half.value * 0.085f).coerceIn(13f, 22f).sp
    val kindLabel = when (collection.kind) {
        CollectionKind.PLAYLIST -> "PLAYLIST"
        else -> collection.kind.name
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(3.dp))
            .background(BookletPaper)
            .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = kindLabel,
            style = SunMonoTinyStyle.copy(fontSize = 8.sp),
            color = BookletMutedInk
        )
        Text(
            text = collection.title,
            color = BookletInk,
            fontSize = titleSize,
            lineHeight = titleSize * 1.1f,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Box(
            modifier = Modifier
                .padding(vertical = 2.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(BookletInk.copy(alpha = 0.14f))
        )
        // Track listing, as much as fits on the booklet page
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds(),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            collection.tracks.take(12).forEachIndexed { index, track ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "%02d".format(index + 1),
                        style = SunMonoTinyStyle.copy(fontSize = 8.sp, letterSpacing = 0.sp),
                        color = BookletMutedInk
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = track.title,
                        color = BookletInk,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Text(
            text = "${collection.tracks.size} TRACKS · ${ArtistCredits.formatTotalMinutes(collection.totalDurationMs)}",
            style = SunMonoTinyStyle.copy(fontSize = 8.sp, letterSpacing = 0.4.sp),
            color = BookletMutedInk,
            maxLines = 1
        )
    }
}
