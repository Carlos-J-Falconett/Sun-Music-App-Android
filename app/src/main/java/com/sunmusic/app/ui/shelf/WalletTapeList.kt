package com.sunmusic.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material3.Icon
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunColors
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Theme colours for content written on label tape: navy pen on cream paper, highlighter for the current one. */
internal fun SunColors.onTape(): SunColors = copy(
    card = TapePaper,
    cardBorder = Color.Transparent,
    ink = LabelInk,
    secondaryInk = LabelInk.copy(alpha = 0.72f),
    mutedInk = LabelInk.copy(alpha = 0.5f),
    accent = Color(0xFFC0392B),
    accentSoft = TapeHighlighter,
    pillDark = LabelInk,
    pillDarkContent = TapePaper
)

/** The zipped wallet cover filling the shelf, with [content] laid inside the zip. */
@Composable
internal fun WalletCoverBackdrop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.fillMaxSize()) {
        WalletCoverShell(modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 26.dp)) { content() }
    }
}

/** A–Z scrubber on its own vertical strip of tape, so it reads against the dark nylon. */
@Composable
internal fun TapeAlphabetScrubber(
    activeLetter: String,
    presentLetters: Set<String>,
    reversed: Boolean,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    CompositionLocalProvider(LocalSunColors provides colors.onTape()) {
        AlphabetScrubber(
            activeLetter = activeLetter,
            presentLetters = presentLetters,
            reversed = reversed,
            onSelectLetter = onSelectLetter,
            modifier = modifier
                .clip(RoundedCornerShape(3.dp))
                .background(TapePaper.copy(alpha = 0.92f))
                .padding(vertical = 4.dp)
        )
    }
}

private sealed interface TapeEntry {
    val key: String
    data object Badge : TapeEntry { override val key = "badge" }
    // Non-alphabetical sorts repeat letters, so the occurrence keeps LazyColumn keys unique
    data class Divider(val letter: String, val occurrence: Int) : TapeEntry { override val key = "divider-$letter-$occurrence" }
    data class Disc(val index: Int, val item: RackItem) : TapeEntry { override val key = "disc-${item.id}" }
}

/**
 * The cover screen's CD wallet: the closed wallet's cover with every album (or artist) written
 * on its own strip of label tape, letters on brown kraft tape between them.
 */
@Composable
internal fun WalletTapeList(
    items: List<RackItem>,
    showLetterTabs: Boolean,
    reverseAlphabet: Boolean,
    artworkCache: ArtworkCache,
    // Carry the tapped disc onto the album page (albums only; other pages have no disc to land on)
    fly: Boolean,
    anchor: Int,
    onAnchor: (Int) -> Unit,
    onOpenItem: (Int) -> Unit
) {
    val entries = remember(items, showLetterTabs) {
        buildList {
            add(TapeEntry.Badge)
            var letter: String? = null
            val seen = HashMap<String, Int>()
            items.forEachIndexed { i, item ->
                if (showLetterTabs && item.indexLetter != letter) {
                    letter = item.indexLetter
                    val occurrence = seen.getOrDefault(item.indexLetter, 0)
                    seen[item.indexLetter] = occurrence + 1
                    add(TapeEntry.Divider(item.indexLetter, occurrence))
                }
                add(TapeEntry.Disc(i, item))
            }
        }
    }
    // For each row, the first disc at or below it (badge and dividers belong to the disc after them)
    val discAtOrAfter = remember(entries) {
        val out = arrayOfNulls<TapeEntry.Disc>(entries.size)
        var next: TapeEntry.Disc? = null
        for (i in entries.indices.reversed()) {
            (entries[i] as? TapeEntry.Disc)?.let { next = it }
            out[i] = next
        }
        out
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (anchor <= 0) 0 else entries.indexOfFirst { it is TapeEntry.Disc && it.index == anchor }.coerceAtLeast(0)
    )
    val scope = rememberCoroutineScope()
    val flight = LocalDiscFlight.current
    val canFly = fly && !LocalAppSettings.current.reducedMotion
    LaunchedEffect(entries) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { first -> discAtOrAfter.getOrNull(first)?.let { onAnchor(it.index) } }
    }
    val presentLetters = remember(items) { items.map { it.indexLetter }.toSet() }
    val activeLetter by remember(entries) {
        derivedStateOf { discAtOrAfter.getOrNull(listState.firstVisibleItemIndex)?.item?.indexLetter ?: "#" }
    }

    WalletCoverBackdrop {
        Row(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 0.dp, end = 4.dp, top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(entries, key = { it.key }) { entry ->
                    when (entry) {
                        TapeEntry.Badge -> Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                            RubberPatch {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("SUN", fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 5.sp, color = Color(0xFF6A6D74))
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "${items.size} DISCS",
                                        style = SunMonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp),
                                        color = Color(0xFF7E828A)
                                    )
                                }
                            }
                        }
                        is TapeEntry.Divider -> TapeLabel(seed = entry.key, paper = TapeKraft, modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                entry.letter,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFF3B2A14)
                            )
                        }
                        is TapeEntry.Disc -> {
                            val disc = remember { arrayOfNulls<LayoutCoordinates>(1) }
                            TapeLabel(
                                seed = entry.key,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = "Open ${entry.item.title}") {
                                        // The little disc lifts off the tape and grows into the album page's disc
                                        disc[0]?.takeIf { canFly && it.isAttached }?.let { coords ->
                                            flight.launch(DiscFlight.Trip(entry.item.id, entry.item.artworkSeed, entry.item.artworkKey, coords.boundsInWindow()))
                                        }
                                        onOpenItem(entry.index)
                                    }
                            ) {
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .onGloballyPositioned { disc[0] = it }
                                        .graphicsLayer { alpha = if (flight.isCarrying(entry.item.id)) 0f else 1f }
                                ) { PictureDisc(entry.item, artworkCache) }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        entry.item.title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontStyle = FontStyle.Italic,
                                        color = LabelInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        entry.item.subtitle,
                                        fontSize = 12.sp,
                                        fontStyle = FontStyle.Italic,
                                        color = LabelInk.copy(alpha = 0.7f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (entry.item.yearLabel.isNotBlank() && entry.item.yearLabel != "----") {
                                    Text(
                                        entry.item.yearLabel,
                                        style = SunMonoTinyStyle,
                                        color = LabelInk.copy(alpha = 0.55f),
                                        modifier = Modifier.padding(start = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (showLetterTabs) {
                TapeAlphabetScrubber(
                    activeLetter = activeLetter,
                    presentLetters = presentLetters,
                    reversed = reverseAlphabet,
                    onSelectLetter = { letter ->
                        val target = entries.indexOfFirst { it is TapeEntry.Divider && it.letter == letter }
                        if (target >= 0) scope.launch { listState.scrollToItem(target) }
                    },
                    modifier = Modifier.width(22.dp).fillMaxHeight()
                )
            }
        }
    }
}

/**
 * A row that slides sideways like Spotify's queue gesture: past the mark, releasing to the right
 * adds the song to the queue and to the left plays it next. The action shows underneath as it slides.
 */
@Composable
internal fun QueueSwipeBox(
    onSwipeRight: () -> Unit,
    onSwipeLeft: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val mark = width * 0.26f
        val x = offset.value
        val armed = abs(x) > mark
        if (x != 0f) {
            val right = x > 0f
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(4.dp))
                    .background((if (right) Color(0xFF2E7D4F) else Color(0xFF3A5BA0)).copy(alpha = if (armed) 1f else 0.6f))
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (right) Arrangement.Start else Arrangement.End
            ) {
                Icon(
                    imageVector = if (right) Icons.AutoMirrored.Rounded.QueueMusic else Icons.Rounded.QueuePlayNext,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (right) "ADD TO QUEUE" else "PLAY NEXT",
                    style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val end = offset.value
                            if (abs(end) > mark) {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                if (end > 0f) onSwipeRight() else onSwipeLeft()
                            }
                            scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, spring(stiffness = 500f)) } },
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            val before = abs(offset.value) > mark
                            // Firm past the mark, so it doesn't run away under the thumb
                            val next = (offset.value + dx * if (before) 0.4f else 1f).coerceIn(-width * 0.6f, width * 0.6f)
                            scope.launch { offset.snapTo(next) }
                            if (before != abs(next) > mark) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    )
                }
        ) { content() }
    }
}
