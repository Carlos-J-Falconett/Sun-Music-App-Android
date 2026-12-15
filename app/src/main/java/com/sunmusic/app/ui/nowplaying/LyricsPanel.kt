package com.sunmusic.app.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.lyrics.EnhancedLrcParser
import com.sunmusic.app.core.model.LyricLine
import com.sunmusic.app.core.model.LyricWord
import com.sunmusic.app.core.model.LyricsDocument
import com.sunmusic.app.ui.components.DiscLoader
import com.sunmusic.app.ui.components.LoaderEntrance
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.sin

private const val ManualScrollPauseMs = 4_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LyricsPanel(
    lyrics: LyricsDocument?,
    position: State<Long>,
    onSeekToMs: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false
) {
    val colors = LocalSunColors.current
    val listState = rememberLazyListState()
    val lyricsKey = lyrics?.let { it.trackId to it.contentHash }

    var isUserDragging by remember(lyricsKey) { mutableStateOf(false) }
    var userPausedAutoScroll by remember(lyricsKey) { mutableStateOf(false) }
    var dragReleaseNonce by remember(lyricsKey) { mutableIntStateOf(0) }

    LaunchedEffect(listState.interactionSource, lyricsKey) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    isUserDragging = true
                    userPausedAutoScroll = true
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    isUserDragging = false
                    dragReleaseNonce++
                }
            }
        }
    }

    LaunchedEffect(dragReleaseNonce, isUserDragging, lyricsKey) {
        if (userPausedAutoScroll && !isUserDragging && dragReleaseNonce > 0) {
            delay(ManualScrollPauseMs)
            userPausedAutoScroll = false
        }
    }

    val activeIdx by remember(lyrics, position) {
        derivedStateOf {
            if (lyrics != null && lyrics.isSynchronized) {
                EnhancedLrcParser.activeLineIndex(lyrics.lines, position.value)
            } else {
                -1
            }
        }
    }

    // Reset scroll position to the top when switching tracks (before/without an active later line).
    LaunchedEffect(lyrics?.trackId, lyrics?.contentHash) {
        if (activeIdx <= 0) {
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(lyrics?.trackId, lyrics?.contentHash, activeIdx, userPausedAutoScroll) {
        if (activeIdx >= 0 && !userPausedAutoScroll && !listState.isScrollInProgress) {
            val viewportHeight = listState.layoutInfo.viewportSize.height.takeIf { it > 0 }
                ?: snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
            listState.animateScrollToItem(activeIdx, scrollOffset = -(viewportHeight / 3))
        }
    }

    val litColor = colors.accentInk
    val upcomingColor = colors.ink.copy(alpha = if (colors.isDark) 0.56f else 0.48f)
    val inactiveColor = colors.ink.copy(alpha = if (colors.isDark) 0.42f else 0.40f)

    Column(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.card.copy(alpha = 0.84f))
            .border(1.dp, colors.cardBorder, RoundedCornerShape(24.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "LYRICS",
                style = SunMonoMicroStyle,
                color = colors.secondaryInk
            )
            if (lyrics != null && lyrics.timing == "word") {
                Text(
                    text = "WORD-SYNC",
                    style = SunMonoMicroStyle.copy(fontSize = 9.sp),
                    color = colors.accentInk
                )
            }
        }

        if (isLoading && lyrics == null) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DiscLoader(
                        isLoading = true,
                        size = 48.dp,
                        color = colors.accent,
                        entrance = LoaderEntrance.Drop
                    )
                    Text(
                        text = "Loading lyrics...",
                        color = colors.secondaryInk,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                }
            }
        } else if (lyrics == null || lyrics.lines.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No lyrics found for this track.\nLyrics load automatically from your media server, embedded audio tags, or local .lrc files.",
                    color = colors.secondaryInk,
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 28.dp, horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                itemsIndexed(
                    items = lyrics.lines,
                    key = { idx, line -> "${lyrics.trackId}_${idx}_${line.startMs}" }
                ) { idx, line ->
                    val isActive = idx == activeIdx
                    LyricLineItem(
                        line = line,
                        isActive = isActive,
                        isSynchronized = lyrics.isSynchronized,
                        position = position,
                        litColor = litColor,
                        upcomingColor = upcomingColor,
                        inactiveColor = inactiveColor,
                        onClick = {
                            if (line.startMs >= 0L) {
                                userPausedAutoScroll = false
                                onSeekToMs(line.startMs)
                            }
                        }
                    )
                }
            }

            if (lyrics.sourceName.isNotBlank()) {
                Text(
                    text = lyrics.sourceName,
                    fontSize = 11.sp,
                    color = colors.mutedInk,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricLineItem(
    line: LyricLine,
    isActive: Boolean,
    isSynchronized: Boolean,
    position: State<Long>,
    litColor: Color,
    upcomingColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit
) {
    val lineModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .clickable(enabled = line.startMs >= 0L, onClick = onClick)
        .padding(vertical = 3.dp, horizontal = 4.dp)

    if (line.isInstrumental) {
        Text(
            text = "♪",
            color = if (isActive) litColor else inactiveColor,
            fontSize = if (isActive) 24.sp else 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = lineModifier
        )
        return
    }

    // Word-by-word karaoke sweep for `[timing:word]` enhanced LRC lines.
    // Constant FontWeight within the active line keeps line-wrapping stable while singing,
    // and isolating progress reads inside LyricWordText keeps the FlowRow from recomposing per frame.
    if (line.words.isNotEmpty() && isSynchronized) {
        FlowRow(
            modifier = lineModifier,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            line.words.forEach { word ->
                LyricWordText(
                    word = word,
                    isActive = isActive,
                    position = position,
                    litColor = litColor,
                    upcomingColor = upcomingColor,
                    inactiveColor = inactiveColor
                )
            }
        }
    } else {
        // `[timing:line]` or plain text fallback
        Text(
            text = line.text,
            color = when {
                isActive -> litColor
                !isSynchronized -> upcomingColor.copy(alpha = 0.85f)
                else -> inactiveColor
            },
            fontSize = if (isActive) 20.sp else 18.sp,
            lineHeight = 26.sp,
            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = lineModifier
        )
    }
}

@Composable
private fun LyricWordText(
    word: LyricWord,
    isActive: Boolean,
    position: State<Long>,
    litColor: Color,
    upcomingColor: Color,
    inactiveColor: Color
) {
    val progressState = remember(word, isActive, position) {
        derivedStateOf {
            if (!isActive) 0f else EnhancedLrcParser.wordProgress(word, position.value)
        }
    }
    val progress = progressState.value
    val wordColor = when {
        !isActive -> inactiveColor.copy(alpha = if (word.isBackingVocal) 0.30f else inactiveColor.alpha)
        progress >= 1f -> litColor.copy(alpha = if (word.isBackingVocal) 0.78f else 1f)
        progress > 0f -> lerp(upcomingColor, litColor, progress).copy(
            alpha = if (word.isBackingVocal) 0.80f else 1f
        )
        else -> upcomingColor.copy(alpha = if (word.isBackingVocal) 0.36f else upcomingColor.alpha)
    }
    val fontSize = when {
        word.isBackingVocal -> if (isActive) 16.sp else 14.sp
        isActive -> 20.sp
        else -> 18.sp
    }

    Text(
        text = word.text,
        color = wordColor,
        fontSize = fontSize,
        lineHeight = 26.sp,
        fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
        modifier = Modifier.graphicsLayer {
            val p = progressState.value
            val s = if (isActive) 1f + 0.03f * sin(PI * p).toFloat() else 1f
            scaleX = s
            scaleY = s
        }
    )
}
