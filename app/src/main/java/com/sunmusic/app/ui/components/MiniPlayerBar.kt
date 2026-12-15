package com.sunmusic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.sunmusic.app.ui.constellation.SpaceTheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.media.PlaybackProgress
import com.sunmusic.app.core.media.PlaybackUiState
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.flow.StateFlow

@Composable
fun MiniPlayerBar(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    // Wide layouts float a bar in the theme's contrasting pill colour (cream on dark, ink on light)
    inverted: Boolean = false,
    active: Boolean = true,
    // Constellation look: the cover becomes a planet with the song's progress as a moon on its orbit.
    spaceStyle: Boolean = false,
    artworkCache: ArtworkCache? = null
) {
    val track = playbackState.currentTrack ?: return
    val colors = LocalSunColors.current
    val livePosition = rememberLivePositionMs(
        progressFlow = progressFlow,
        expectedEntryId = playbackState.currentEntryId,
        everyFrame = false,
        active = active
    )
    val durationMs = playbackState.durationMs
    if (spaceStyle) {
        SpaceMiniPlayerBar(playbackState, livePosition, compact, artworkCache, onOpenNowPlaying, onTogglePlayPause, onSkipPrevious, onSkipNext, modifier)
        return
    }
    val playButtonSize = if (compact) 38.dp else 44.dp
    val titleColor = if (inverted) colors.pillDarkContent else colors.miniPlayerTitle
    val subtitleColor = if (inverted) colors.pillDarkContent.copy(alpha = 0.66f) else colors.miniPlayerSubtitle
    val controlTint = if (inverted) colors.pillDarkContent else Color.White
    // In dark mode, inverted pillDark is light cream (#F2F3EA), so darken accent for WCAG AA contrast.
    val accentOnBar = if (inverted && colors.isDark) {
        lerp(colors.accent, Color(0xFF1A1710), 0.50f)
    } else {
        colors.accent
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = Color.Black.copy(alpha = 0.25f),
                spotColor = Color.Black.copy(alpha = 0.25f)
            )
            .clip(RoundedCornerShape(22.dp))
            .background(if (inverted) colors.pillDark else colors.miniPlayerBg)
            .clickable(role = Role.Button, onClick = onOpenNowPlaying)
            .semantics {
                contentDescription = if (playbackState.heldByCall) {
                    "Mini player: ${track.title} by ${track.artist}, held by call"
                } else {
                    "Mini player: ${track.title} by ${track.artist}"
                }
            }
    ) {
        // Thin accent progress line inset past the 22dp corners with rounded caps
        // (drawn from live position without recomposing the bar)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 18.dp, top = 2.dp)
                .height(3.dp)
                .drawBehind {
                    val strokeWidth = size.height
                    val halfStroke = strokeWidth / 2f
                    val y = size.height / 2f
                    val startX = halfStroke
                    val endX = (size.width - halfStroke).coerceAtLeast(startX)
                    drawLine(
                        color = controlTint.copy(alpha = 0.12f),
                        start = Offset(startX, y),
                        end = Offset(endX, y),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                    val frac = if (durationMs > 0L) {
                        (livePosition.value.toFloat() / durationMs).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    if (frac > 0f) {
                        drawLine(
                            color = accentOnBar,
                            start = Offset(startX, y),
                            end = Offset(startX + (endX - startX) * frac, y),
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round
                        )
                    }
                }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 18.dp,
                    end = 10.dp,
                    top = if (compact) 4.dp else 8.dp,
                    bottom = if (compact) 6.dp else 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.title,
                    color = titleColor,
                    fontSize = if (compact) 14.sp else 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // Artist ellipsizes first so the elapsed / total time always stays readable on narrow screens
                // (tighter tracking than the shared mono style so typical artist names fit at 360dp)
                val subtitleStyle = SunMonoTinyStyle.copy(letterSpacing = 0.6.sp)
                if (playbackState.heldByCall) {
                    Text(
                        text = "HELD BY CALL · RESUMES AFTER",
                        style = subtitleStyle,
                        color = accentOnBar,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track.artist.uppercase(),
                        style = subtitleStyle,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    MiniPlayerDurationText(
                        livePosition = livePosition,
                        durationMs = durationMs,
                        style = subtitleStyle,
                        color = subtitleColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = controlTint,
                    modifier = Modifier.size(24.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(playButtonSize)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .clickable(role = Role.Button, onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center
            ) {
                if (playbackState.isBuffering) {
                    DiscLoader(
                        isLoading = true,
                        size = if (compact) 26.dp else 30.dp,
                        color = colors.accentTextDark,
                        entrance = LoaderEntrance.Pop
                    )
                } else {
                    Icon(
                        imageVector = if (playbackState.isPlaying || playbackState.heldByCall) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = when {
                            playbackState.heldByCall -> "Don't resume after the call"
                            playbackState.isPlaying -> "Pause"
                            else -> "Play"
                        },
                        tint = colors.accentTextDark,
                        modifier = Modifier.size(if (compact) 23.dp else 26.dp)
                    )
                }
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    tint = controlTint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerDurationText(
    livePosition: State<Long>,
    durationMs: Long,
    style: TextStyle,
    color: Color
) {
    val elapsedSeconds by remember(livePosition) {
        derivedStateOf { livePosition.value / 1000L }
    }
    Text(
        text = " · ${ArtistCredits.formatDuration(elapsedSeconds * 1000L)} / ${ArtistCredits.formatDuration(durationMs)}",
        style = style,
        color = color,
        maxLines = 1,
        softWrap = false
    )
}

/**
 * Right-edge vertical mini player rail used in phone landscape when
 * `settings.landscapeRightMiniPlayer` is enabled.
 */
@Composable
fun VerticalMiniPlayerRail(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    artworkCache: ArtworkCache,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    spaceStyle: Boolean = false
) {
    val track = playbackState.currentTrack ?: return
    val sunColors = LocalSunColors.current
    // The constellation look only swaps colours here: dark glass, warm star accent.
    val colors = if (spaceStyle) sunColors.copy(
        miniPlayerBg = Color(0xFF0B0B10).copy(alpha = 0.92f),
        miniPlayerTitle = SpaceTheme.textPrimary,
        accent = SpaceTheme.accent,
        accentTextDark = SpaceTheme.onAccent
    ) else sunColors
    val livePosition = rememberLivePositionMs(
        progressFlow = progressFlow,
        expectedEntryId = playbackState.currentEntryId,
        everyFrame = false,
        active = active
    )
    val durationMs = playbackState.durationMs

    Row(
        modifier = modifier
            .width(84.dp)
            .fillMaxHeight()
            .shadow(
                elevation = 14.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = Color.Black.copy(alpha = 0.25f),
                spotColor = Color.Black.copy(alpha = 0.25f)
            )
            .clip(RoundedCornerShape(22.dp))
            .background(colors.miniPlayerBg)
            .let { if (spaceStyle) it.border(1.dp, SpaceTheme.glassBorder.copy(alpha = 0.12f), RoundedCornerShape(22.dp)) else it }
            .clickable(role = Role.Button, onClick = onOpenNowPlaying)
            .semantics {
                contentDescription = if (playbackState.heldByCall) {
                    "Landscape mini player: ${track.title} by ${track.artist}, held by call"
                } else {
                    "Landscape mini player: ${track.title} by ${track.artist}"
                }
            }
    ) {
        // Vertical accent progress indicator inset past the 22dp corners with rounded caps
        Box(
            modifier = Modifier
                .padding(start = 2.dp, top = 18.dp, bottom = 18.dp)
                .width(3.dp)
                .fillMaxHeight()
                .drawBehind {
                    val strokeWidth = size.width
                    val halfStroke = strokeWidth / 2f
                    val x = size.width / 2f
                    val topY = halfStroke
                    val bottomY = (size.height - halfStroke).coerceAtLeast(topY)
                    drawLine(
                        color = Color.White.copy(alpha = 0.12f),
                        start = Offset(x, topY),
                        end = Offset(x, bottomY),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                    val frac = if (durationMs > 0L) {
                        (livePosition.value.toFloat() / durationMs).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    if (frac > 0f) {
                        drawLine(
                            color = colors.accent,
                            start = Offset(x, bottomY),
                            end = Offset(x, bottomY - (bottomY - topY) * frac),
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round
                        )
                    }
                }
        )

        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val isShort = maxHeight < 250.dp
            val isVeryShort = maxHeight < 200.dp
            val artSize = when {
                isVeryShort -> 30.dp
                isShort -> 36.dp
                else -> 48.dp
            }
            val verticalPad = if (isShort) 6.dp else 12.dp
            val controlSpacing = if (isShort) 2.dp else 4.dp
            val skipBtnSize = if (isShort) 28.dp else 34.dp
            val skipIconSize = if (isShort) 18.dp else 22.dp
            val playBtnSize = if (isShort) 34.dp else 42.dp
            val playIconSize = if (isShort) 20.dp else 24.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = verticalPad),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    SunArtworkSurface(
                        seed = "${track.artist} ${track.album}",
                        artworkKey = track.artworkKey,
                        artworkCache = artworkCache,
                        modifier = Modifier
                            .size(artSize)
                            .clip(CircleShape)
                    )
                    Spacer(modifier = Modifier.height(if (isShort) 3.dp else 6.dp))
                    Text(
                        text = track.title,
                        color = colors.miniPlayerTitle,
                        fontSize = if (isShort) 10.sp else 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = if (isShort || playbackState.heldByCall) 1 else 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (playbackState.heldByCall) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isShort) "HELD" else "CALL HOLD",
                            style = SunMonoTinyStyle.copy(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            ),
                            color = colors.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(controlSpacing)
                ) {
                    IconButton(
                        onClick = onSkipPrevious,
                        modifier = Modifier.size(skipBtnSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous track",
                            tint = Color.White,
                            modifier = Modifier.size(skipIconSize)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(playBtnSize)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .clickable(role = Role.Button, onClick = onTogglePlayPause),
                        contentAlignment = Alignment.Center
                    ) {
                        if (playbackState.isBuffering) {
                            DiscLoader(
                                isLoading = true,
                                size = if (isShort) 24.dp else 28.dp,
                                color = colors.accentTextDark,
                                entrance = LoaderEntrance.Pop
                            )
                        } else {
                            Icon(
                                imageVector = if (playbackState.isPlaying || playbackState.heldByCall) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = when {
                                    playbackState.heldByCall -> "Don't resume after the call"
                                    playbackState.isPlaying -> "Pause"
                                    else -> "Play"
                                },
                                tint = colors.accentTextDark,
                                modifier = Modifier.size(playIconSize)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier.size(skipBtnSize)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next track",
                            tint = Color.White,
                            modifier = Modifier.size(skipIconSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpaceMiniPlayerBar(
    playbackState: PlaybackUiState,
    livePosition: State<Long>,
    compact: Boolean,
    artworkCache: ArtworkCache?,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier
) {
    val track = playbackState.currentTrack ?: return
    val durationMs = playbackState.durationMs
    val shape = RoundedCornerShape(26.dp)
    val planetBox = if (compact) 44.dp else 52.dp
    val coverSize = if (compact) 30.dp else 36.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 16.dp, shape = shape, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f))
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Color(0xFF15151C).copy(alpha = 0.94f), Color(0xFF09090D).copy(alpha = 0.94f))))
            .border(1.dp, SpaceTheme.glassBorder.copy(alpha = 0.12f), shape)
            .clickable(role = Role.Button, onClick = onOpenNowPlaying)
            .semantics {
                contentDescription = if (playbackState.heldByCall) {
                    "Mini player: ${track.title} by ${track.artist}, held by call"
                } else {
                    "Mini player: ${track.title} by ${track.artist}"
                }
            }
            .padding(start = 8.dp, end = 8.dp, top = if (compact) 5.dp else 8.dp, bottom = if (compact) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The cover as a planet; progress is a moon travelling its orbit (drawn without recomposing).
        Box(Modifier.size(planetBox), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val c = center
                val r = size.minDimension / 2f - 3.dp.toPx()
                val frac = if (durationMs > 0L) (livePosition.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.18f), Color.Transparent), center = c, radius = r * 1.2f), r * 1.2f, c)
                drawCircle(SpaceTheme.orbitLine.copy(alpha = 0.35f), r, c, style = Stroke(1.dp.toPx()))
                if (frac > 0f) {
                    drawArc(
                        SpaceTheme.accent.copy(alpha = 0.85f), -90f, 360f * frac, false,
                        topLeft = Offset(c.x - r, c.y - r), size = androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                        style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                val a = (-90f + 360f * frac) * (Math.PI / 180.0).toFloat()
                val moon = Offset(c.x + kotlin.math.cos(a) * r, c.y + kotlin.math.sin(a) * r)
                drawCircle(Brush.radialGradient(listOf(SpaceTheme.accentSoft.copy(alpha = 0.7f), Color.Transparent), center = moon, radius = 6.dp.toPx()), 6.dp.toPx(), moon)
                drawCircle(SpaceTheme.accentSoft, 2.6.dp.toPx(), moon)
            }
            if (artworkCache != null) {
                SunArtworkSurface(
                    seed = "${track.artist} ${track.album}",
                    artworkKey = track.artworkKey,
                    artworkCache = artworkCache,
                    modifier = Modifier.size(coverSize).clip(CircleShape)
                )
            } else {
                Box(
                    Modifier
                        .size(coverSize)
                        .clip(CircleShape)
                        .background(Brush.radialGradient(listOf(SpaceTheme.accentSoft, SpaceTheme.accent, Color(0xFF6B4A1E))))
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = track.title,
                style = SpaceTheme.body15.copy(fontSize = if (compact) 14.sp else 15.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playbackState.heldByCall) {
                Text("Held by call · resumes after", style = SpaceTheme.meta12, color = SpaceTheme.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.artist,
                    style = SpaceTheme.meta12,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                MiniPlayerDurationText(livePosition, durationMs, SpaceTheme.meta12, SpaceTheme.textFaint)
            }
        }

        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onSkipPrevious, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track", tint = SpaceTheme.textLabel, modifier = Modifier.size(22.dp))
        }
        val playSize = if (compact) 38.dp else 42.dp
        Box(
            modifier = Modifier
                .size(playSize)
                .shadow(10.dp, CircleShape, ambientColor = SpaceTheme.accent, spotColor = SpaceTheme.accent)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(SpaceTheme.accentSoft, SpaceTheme.accent)))
                .clickable(role = Role.Button, onClick = onTogglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            if (playbackState.isBuffering) {
                DiscLoader(
                    isLoading = true,
                    size = if (compact) 26.dp else 30.dp,
                    color = SpaceTheme.onAccent,
                    entrance = LoaderEntrance.Pop
                )
            } else {
                Icon(
                    imageVector = if (playbackState.isPlaying || playbackState.heldByCall) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = when {
                        playbackState.heldByCall -> "Don't resume after the call"
                        playbackState.isPlaying -> "Pause"
                        else -> "Play"
                    },
                    tint = SpaceTheme.onAccent,
                    modifier = Modifier.size(if (compact) 22.dp else 24.dp)
                )
            }
        }
        IconButton(onClick = onSkipNext, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Next track", tint = SpaceTheme.textLabel, modifier = Modifier.size(22.dp))
        }
    }
}
