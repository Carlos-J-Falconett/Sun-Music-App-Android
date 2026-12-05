package com.sunmusic.app.ui.shelf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

// ---------------------------------------------------------------------------------------------
// CD wallet: a zip-up binder of discs in clear sleeves. Open across the inner screen its binding
// sits on the fold and the wallet simply lies open, and pages curl around
// the binding. Too narrow for a spread (the cover screen), it shows the wallet's cover with the
// collection listed on label tape.
// ---------------------------------------------------------------------------------------------

private val WalletGutter = 26.dp
// Room for the zip and its stitching around the outer edges
private val WalletRim = 24.dp
private val WalletFooter = 28.dp
private val WalletTabWidth = 22.dp
// How far a dragged page must travel (of a full turn) to carry on over, or how fast a flick must be
private const val CommitFraction = 0.18f
private const val FlickDpPerSecond = 280f
internal val WalletTabColors = listOf(
    Color(0xFFE8B04A), Color(0xFF6FB98F), Color(0xFFE07A5F), Color(0xFF7DA8F5), Color(0xFFD889B0), Color(0xFFB3A6E8)
)

@Composable
internal fun CdWalletBinder(
    items: List<RackItem>,
    showLetterTabs: Boolean,
    bottomPaddingDp: Int,
    artworkCache: ArtworkCache,
    onOpenItem: (Int) -> Unit,
    modifier: Modifier = Modifier,
    reverseAlphabet: Boolean = false,
    // What the cover screen shows instead of the tape list of [items] (Songs has its own)
    narrowContent: (@Composable () -> Unit)? = null,
    tapAnimation: WalletTap = WalletTap.PULL_AND_FLY,
    songActions: WalletSongActions? = null
) {
    if (items.isEmpty()) return
    val tracker = remember { ShelfFoldTracker() }
    // The first album on show, shared by every layout so folding or unfolding opens on the same discs
    var anchor by rememberSaveable { mutableIntStateOf(0) }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bottomPaddingDp.dp)
            .then(tracker.modifier)
    ) {
        val fold = rememberShelfFold(tracker, maxWidth, maxHeight)
        // A fold running down the shelf always gets a spread; otherwise only when there's room for two pages
        val twoPage = fold?.vertical == true || maxWidth >= 600.dp
        if (!twoPage && narrowContent != null) {
            narrowContent()
            return@BoxWithConstraints
        }
        if (!twoPage) {
            WalletTapeList(
                items = items,
                fly = tapAnimation == WalletTap.PULL_AND_FLY,
                showLetterTabs = showLetterTabs,
                reverseAlphabet = reverseAlphabet,
                artworkCache = artworkCache,
                anchor = anchor.coerceIn(0, items.lastIndex),
                onAnchor = { anchor = it },
                onOpenItem = onOpenItem
            )
            return@BoxWithConstraints
        }
        // The binding is centred on the crease when there is one
        val spineX = (fold?.takeIf { it.vertical }?.position ?: (maxWidth / 2)).coerceIn(maxWidth * 0.3f, maxWidth * 0.7f)
        OpenWallet(
            items = items,
            showLetterTabs = showLetterTabs,
            artworkCache = artworkCache,
            width = maxWidth,
            height = maxHeight,
            spineX = spineX,
            anchor = anchor.coerceIn(0, items.lastIndex),
            onAnchor = { anchor = it },
            onOpenItem = onOpenItem,
            tapAnimation = tapAnimation,
            songActions = songActions
        )
    }
}

/** What tapping a disc looks like before its item opens. */
internal enum class WalletTap {
    /** Pulled out of its sleeve, then carried onto the album page's disc. */
    PULL_AND_FLY,
    /** Pulled out of its sleeve, for pages with no disc to land on. */
    PULL,
    /** Opens straight away. */
    NONE
}

/**
 * Songs in the wallet: the playing song's strip is highlighted, and holding a disc then sliding it
 * right queues the song, left plays it next.
 */
internal class WalletSongActions(
    val activeItemId: String?,
    val onQueue: (Int) -> Unit,
    val onPlayNext: (Int) -> Unit
)

@Composable
private fun OpenWallet(
    items: List<RackItem>,
    showLetterTabs: Boolean,
    artworkCache: ArtworkCache,
    width: Dp,
    height: Dp,
    spineX: Dp,
    anchor: Int,
    onAnchor: (Int) -> Unit,
    onOpenItem: (Int) -> Unit,
    tapAnimation: WalletTap,
    songActions: WalletSongActions?
) {
    val settings = LocalAppSettings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val tabs = if (showLetterTabs) WalletTabWidth else 0.dp
    val pageTop = WalletRim
    val pageH = height - WalletRim * 2 - WalletFooter
    val pageW = min(spineX - WalletGutter / 2 - WalletRim, width - spineX - WalletGutter / 2 - WalletRim - tabs)
    val rightPageX = spineX + WalletGutter / 2
    val rightHalfW = width - spineX

    val cols = (pageW / 150.dp).toInt().coerceIn(2, 4)
    val cellW = pageW / cols
    val defaultCellH = cellW * 1.12f
    val minGapY = 4.dp
    // When the bottom Now Playing bar is hidden, the wallet claims that vertical space and adds an
    // extra row of discs per page, sizing each sleeve to fit cleanly without clipping.
    val rows = if (settings.hideBottomNowPlayingBar) {
        val naturalRows = (pageH / defaultCellH).toInt().coerceAtLeast(1)
        val rowsWithBar = ((pageH - 84.dp).coerceAtLeast(0.dp) / defaultCellH).toInt().coerceAtLeast(1)
        val maxRowsFit = (pageH / 84.dp).toInt().coerceAtLeast(1)
        maxOf(naturalRows, rowsWithBar + 1).coerceAtMost(maxRowsFit)
    } else {
        (pageH / defaultCellH).toInt().coerceAtLeast(1)
    }
    val cellH = min(defaultCellH, ((pageH - minGapY * (rows + 1)) / rows).coerceAtLeast(72.dp))
    val perPage = cols * rows
    val pages = remember(items.size, perPage) { items.indices.chunked(perPage) }
    val spreadCount = (pages.size + 1) / 2
    val perSpread = perPage * 2

    var spread by rememberSaveable(perPage) { mutableIntStateOf(anchor / perSpread) }
    if (spread > spreadCount - 1) spread = (spreadCount - 1).coerceAtLeast(0)
    LaunchedEffect(spread, perSpread) { onAnchor(spread * perSpread) }
    // -1..1: positive turns toward the next spread, negative back to the previous one
    val turn = remember(perPage) { Animatable(0f) }
    val pageWidthPx = with(density) { pageW.toPx() }


    val discPull = rememberDiscPull(items, onOpenItem, tapAnimation)

    fun finishTurn(direction: Int) {
        scope.launch {
            if (direction != 0 && !settings.reducedMotion) turn.animateTo(direction.toFloat(), tween(320, easing = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)))
            spread = (spread + direction).coerceIn(0, spreadCount - 1)
            if (direction == 0 && !settings.reducedMotion) turn.animateTo(0f, spring(stiffness = 500f)) else turn.snapTo(0f)
        }
    }

    fun pageOf(s: Int, rightSide: Boolean): List<Int>? = pages.getOrNull(s * 2 + if (rightSide) 1 else 0)

    val page: @Composable (List<Int>?) -> Unit = { indices ->
        WalletPage(indices, items, cols, rows, cellW, cellH, pageW, pageH, artworkCache, discPull, songActions)
    }
    // The turning leaf draws its own copies of pages; they mustn't stand in for the real sleeves' positions
    val leafPull = DiscPull(discPull.pulled, discPull.slide, onDiscPlaced = { _, _ -> }, onTap = discPull.onTap)
    val leafPage: @Composable (List<Int>?) -> Unit = { indices ->
        WalletPage(indices, items, cols, rows, cellW, cellH, pageW, pageH, artworkCache, leafPull, songActions)
    }
    val leftHalf: @Composable (Dp, Int) -> Unit = { halfWidth, s ->
        WalletHalf(isLeft = true, halfWidth = halfWidth, height = height, pageW = pageW, pageTop = pageTop, pageH = pageH, edges = (s * 2).coerceAtMost(6)) {
            page(pageOf(s, false))
        }
    }
    val rightHalf: @Composable (Int) -> Unit = { s ->
        WalletHalf(isLeft = false, halfWidth = rightHalfW, height = height, pageW = pageW, pageTop = pageTop, pageH = pageH, edges = (pages.size - 2 - s * 2).coerceIn(0, 6)) {
            page(pageOf(s, true))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                Modifier.pointerInput(spreadCount, pageWidthPx) {
                    // A short flick anywhere turns the page, so one thumb can do it: left or up for the
                    // next spread, right or down for the previous one. Half a page of drag is a full turn.
                    val velocity = VelocityTracker()
                    var vertical: Boolean? = null
                    val flick = FlickDpPerSecond.dp.toPx()
                    detectDragGestures(
                        onDragStart = {
                            velocity.resetTracking()
                            vertical = null
                        },
                        onDragEnd = {
                            val p = turn.value
                            val v = velocity.calculateVelocity()
                            val forwardSpeed = if (vertical == true) -v.y else -v.x
                            finishTurn(
                                when {
                                    p > CommitFraction || (p > 0f && forwardSpeed > flick) -> 1
                                    p < -CommitFraction || (p < 0f && forwardSpeed < -flick) -> -1
                                    else -> 0
                                }
                            )
                        },
                        onDragCancel = { finishTurn(0) },
                        onDrag = { change, drag ->
                            change.consume()
                            velocity.addPosition(change.uptimeMillis, change.position)
                            val axis = vertical ?: (abs(drag.y) > abs(drag.x)).also { vertical = it }
                            val forward = if (axis) -drag.y else -drag.x
                            val min = if (spread > 0) -1f else 0f
                            val max = if (spread < spreadCount - 1) 1f else 0f
                            scope.launch { turn.snapTo((turn.value + forward / (pageWidthPx * 0.5f)).coerceIn(min, max)) }
                        }
                    )
                }
            )
    ) {
            val p = turn.value
            Box(Modifier.width(spineX).height(height)) { leftHalf(spineX, if (p < 0f) spread - 1 else spread) }
            Box(Modifier.offset(x = spineX).width(rightHalfW).height(height)) { rightHalf(if (p > 0f) spread + 1 else spread) }
            BindingStrip(spineX, height)
            if (p != 0f) {
                // The leaf carries half the gutter on its binding side so it hinges on the spine itself
                val leafW = pageW + WalletGutter / 2
                val forward = p > 0f
                BendingLeaf(
                    progress = { abs(turn.value) },
                    fromRight = forward,
                    spine = spineX,
                    leafWidth = leafW,
                    leafHeight = pageH,
                    front = {
                        Box(Modifier.fillMaxSize().padding(start = if (forward) WalletGutter / 2 else 0.dp, end = if (forward) 0.dp else WalletGutter / 2)) {
                            leafPage(if (forward) pageOf(spread, true) else pageOf(spread, false))
                        }
                    },
                    back = {
                        Box(Modifier.fillMaxSize().padding(start = if (forward) 0.dp else WalletGutter / 2, end = if (forward) WalletGutter / 2 else 0.dp)) {
                            leafPage(if (forward) pageOf(spread + 1, false) else pageOf(spread - 1, true))
                        }
                    },
                    modifier = Modifier.offset(y = pageTop).width(width).height(pageH).zIndex(2f)
                )
            }

            if (showLetterTabs) {
                val activePage = pageOf(spread, true) ?: pageOf(spread, false)
                WalletLetterTabs(
                    items = items,
                    activeLetter = activePage?.firstOrNull()?.let { items[it].indexLetter },
                    modifier = Modifier
                        .offset(x = rightPageX + pageW, y = pageTop)
                        .width(WalletTabWidth)
                        .height(pageH),
                    onSelect = { idx ->
                        spread = (idx / perPage) / 2
                        scope.launch { turn.snapTo(0f) }
                    }
                )
            }

            Row(
                modifier = Modifier
                    .offset(y = pageTop + pageH)
                    .width(width)
                    .height(WalletFooter)
                    .padding(horizontal = WalletRim),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WalletTurnButton("‹", enabled = spread > 0) { finishTurn(-1) }
                val first = spread * 2 + 1
                val last = (spread * 2 + 2).coerceAtMost(pages.size)
                Text(
                    text = (if (first == last) "PAGE $first" else "PAGES $first–$last") + " OF ${pages.size} · ${items.size} DISCS",
                    style = SunMonoTinyStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                    color = Color(0xFFBFC1C7),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                WalletTurnButton("›", enabled = spread < spreadCount - 1) { finishTurn(1) }
            }
    }
}

/** One half of the open wallet: its padded shell and zip, the stack of pages beneath, and the page on top. */
@Composable
private fun WalletHalf(
    isLeft: Boolean,
    halfWidth: Dp,
    height: Dp,
    pageW: Dp,
    pageTop: Dp,
    pageH: Dp,
    edges: Int,
    page: @Composable () -> Unit
) {
    val weave = rememberWeaveBrush(NylonBase, cell = 2.dp)
    val pageX = if (isLeft) halfWidth - WalletGutter / 2 - pageW else WalletGutter / 2
    Box(Modifier.width(halfWidth).height(height)) {
        Canvas(Modifier.fillMaxSize()) {
            val spine = if (isLeft) SpineSide.RIGHT else SpineSide.LEFT
            val corner = 18.dp.toPx()
            drawPaddedNylon(weave, corner, spine, seed = if (isLeft) 3 else 11)
            val inset = 9.dp.toPx()
            drawZip(zipPath(size, inset, corner, spine), openFraction = 1f)
            // Pages already turned (left) or still to come (right), fanned toward the outer edge
            val step = 1.8.dp.toPx()
            for (e in edges downTo 1) {
                val dx = if (isLeft) -e * step else e * step
                drawRoundRect(
                    color = if (e % 2 == 0) Color(0xFF2E3034) else Color(0xFF232529),
                    topLeft = Offset(pageX.toPx() + dx, pageTop.toPx() + e * 0.6f),
                    size = Size(pageW.toPx(), pageH.toPx() - e * 1.2f),
                    cornerRadius = CornerRadius(6.dp.toPx())
                )
            }
        }
        Box(Modifier.offset(x = pageX, y = pageTop).width(pageW).height(pageH)) { page() }
    }
}

/** The stitched binding down the middle, sitting on the fold. */
@Composable
private fun BindingStrip(spineX: Dp, height: Dp) {
    Canvas(
        Modifier
            .offset(x = spineX - WalletGutter / 2)
            .width(WalletGutter)
            .height(height)
    ) {
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color(0xFF34363B), Color(0xFF2A2C30), Color.Black.copy(alpha = 0.55f)))
        )
        listOf(5.dp.toPx(), size.width - 5.dp.toPx()).forEach { x ->
            drawLine(
                Color.White.copy(alpha = 0.28f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            )
        }
    }
}

@Composable
internal fun WalletTurnButton(glyph: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(glyph, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (enabled) Color(0xFFE8E9EC) else Color(0xFF55575D))
    }
}

/** One nylon page: a grid of clear sleeves, each holding a picture disc over a handwritten index strip. */
@Composable
private fun WalletPage(
    page: List<Int>?,
    items: List<RackItem>,
    cols: Int,
    rows: Int,
    cellW: Dp,
    cellH: Dp,
    width: Dp,
    height: Dp,
    artworkCache: ArtworkCache,
    discPull: DiscPull,
    songActions: WalletSongActions?
) {
    val weave = rememberWeaveBrush(PageNylon, cell = 1.dp)
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(PageNylon)
            .background(weave)
    ) {
        if (page == null) return@Box
        val gapY = ((height - cellH * rows) / (rows + 1)).coerceAtLeast(0.dp)
        val gapX = ((width - cellW * cols) / 2).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier.padding(horizontal = gapX, vertical = gapY),
            verticalArrangement = Arrangement.spacedBy(gapY)
        ) {
            for (r in 0 until rows) {
                val rowItems = (0 until cols).map { c -> page.getOrNull(r * cols + c) }
                // The row holding a disc that's being pulled out draws over its neighbours
                Row(Modifier.zIndex(if (discPull.pulled != null && discPull.pulled in rowItems) 1f else 0f)) {
                    rowItems.forEach { idx ->
                        WalletSleeve(
                            item = idx?.let { items[it] },
                            artworkCache = artworkCache,
                            slide = if (idx != null && idx == discPull.pulled) discPull.slide else 0f,
                            onDiscPlaced = { coords -> idx?.let { discPull.onDiscPlaced(it, coords) } },
                            active = idx != null && songActions?.activeItemId == items[idx].id,
                            onSlideAway = songActions?.let { actions ->
                                { toRight: Boolean -> idx?.let { if (toRight) actions.onQueue(it) else actions.onPlayNext(it) } }
                            },
                            modifier = Modifier
                                .width(cellW)
                                .height(cellH)
                                .zIndex(if (idx != null && idx == discPull.pulled) 1f else 0f),
                            onClick = { idx?.let(discPull.onTap) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletSleeve(
    item: RackItem?,
    artworkCache: ArtworkCache,
    slide: Float,
    onDiscPlaced: (LayoutCoordinates) -> Unit,
    active: Boolean,
    onSlideAway: ((toRight: Boolean) -> Unit)?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val flight = LocalDiscFlight.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // Held and slid sideways: the disc follows the finger; past the mark it queues or plays next
    val heldX = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(done) {
        if (done != null) {
            delay(1100)
            done = null
        }
    }
    BoxWithConstraints(modifier = modifier.zIndex(if (held) 2f else 0f).padding(5.dp)) {
        val labelH = 20.dp
        val disc = min(maxWidth, maxHeight - labelH) - 10.dp
        // Shadowed inside of the pocket
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(Color.Black.copy(alpha = 0.2f), cornerRadius = CornerRadius(8.dp.toPx()))
        }
        if (item != null) {
            // Handwritten index strip at the bottom of the pocket
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(labelH)
                    .padding(horizontal = 3.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (active || done != null) TapeHighlighter else TapePaper),
                contentAlignment = Alignment.Center
            ) {
                val sliding = held && abs(heldX.value) > 4f
                Text(
                    text = when {
                        done != null -> done!!
                        sliding && heldX.value > 0f -> "QUEUE ›"
                        sliding -> "‹ PLAY NEXT"
                        else -> item.title
                    },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic,
                    color = LabelInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
            val pulled = slide > 0f
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .size(disc)
                    // Behind the plastic until it's pulled out in front of it
                    .zIndex(if (pulled) 3f else 1f)
                    .graphicsLayer {
                        // Slides up out of the pocket with a wobble; from there it flies on to the album page
                        translationY = -disc.toPx() * 0.42f * slide - if (held) disc.toPx() * 0.12f else 0f
                        translationX = heldX.value
                        // Straight at rest and once out; tilts only mid-pull for the wobble
                        rotationZ = slide * (1f - slide) * -28f + heldX.value / disc.toPx() * 40f
                        val lift = if (held) 1.08f else 1f
                        scaleX = lift
                        scaleY = lift
                        alpha = if (flight.isCarrying(item.id)) 0f else 1f
                    }
                    .onGloballyPositioned(onDiscPlaced)
                    .then(
                        if (onSlideAway == null) Modifier else Modifier.pointerInput(item.id) {
                            val mark = disc.toPx() * 0.45f
                            fun settle() {
                                held = false
                                scope.launch { heldX.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 600f)) }
                            }
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    held = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDragEnd = {
                                    val x = heldX.value
                                    if (abs(x) > mark) {
                                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                        onSlideAway(x > 0f)
                                        done = if (x > 0f) "QUEUED" else "PLAYING NEXT"
                                    }
                                    settle()
                                },
                                onDragCancel = { settle() },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val before = abs(heldX.value) > mark
                                    scope.launch { heldX.snapTo((heldX.value + drag.x).coerceIn(-mark * 1.6f, mark * 1.6f)) }
                                    if (before != abs(heldX.value + drag.x) > mark) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            )
                        }
                    )
                    .clickable(onClickLabel = if (onSlideAway != null) "Play ${item.title}" else "Open ${item.title}", onClick = onClick)
            ) {
                PictureDisc(item, artworkCache)
            }
        }
        // The clear pocket front, over the disc
        Canvas(Modifier.fillMaxSize().zIndex(2f)) {
            drawSleevePlastic(8.dp.toPx())
        }
    }
}

/** Coloured index tabs sticking out of the page edge, one per letter in the collection. */
@Composable
private fun WalletLetterTabs(
    items: List<RackItem>,
    activeLetter: String?,
    modifier: Modifier,
    onSelect: (Int) -> Unit
) {
    val letters = remember(items) {
        items.withIndex().distinctBy { it.value.indexLetter }.map { it.value.indexLetter to it.index }
    }
    BoxWithConstraints(modifier = modifier) {
        val tabH = (maxHeight / letters.size.coerceAtLeast(1)).coerceAtMost(34.dp)
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            letters.forEachIndexed { i, (letter, firstIdx) ->
                val active = letter == activeLetter
                Box(
                    modifier = Modifier
                        .height(tabH)
                        .fillMaxWidth()
                        .padding(vertical = 1.dp)
                        .offset(x = if (active) 0.dp else (-4).dp)
                        .clip(RoundedCornerShape(topEnd = 5.dp, bottomEnd = 5.dp))
                        .background(WalletTabColors[i % WalletTabColors.size].copy(alpha = if (active) 1f else 0.75f))
                        .clickable(onClickLabel = "Jump to $letter") { onSelect(firstIdx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = letter,
                        fontSize = if (tabH < 16.dp) 7.sp else 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF1B1C1F)
                    )
                }
            }
        }
    }
}

/**
 * The disc currently coming out of its sleeve: [slide] lifts it out, overshooting into a wobble,
 * then it is handed to the [DiscFlight] and carried to the album page as the page opens.
 * Each sleeve reports its disc through [onDiscPlaced], so the tapped one's live position is at hand.
 */
internal class DiscPull(
    val pulled: Int?,
    val slide: Float,
    val onDiscPlaced: (Int, LayoutCoordinates) -> Unit,
    val onTap: (Int) -> Unit
)

@Composable
internal fun rememberDiscPull(items: List<RackItem>, onOpenItem: (Int) -> Unit, tap: WalletTap = WalletTap.PULL_AND_FLY): DiscPull {
    val settings = LocalAppSettings.current
    val flight = LocalDiscFlight.current
    val scope = rememberCoroutineScope()
    var pulled by remember { mutableStateOf<Int?>(null) }
    val slide = remember { Animatable(0f) }
    val discs = remember { HashMap<Int, LayoutCoordinates>() }
    return DiscPull(pulled, slide.value, onDiscPlaced = { idx, coords -> discs[idx] = coords }) { idx ->
        if (settings.reducedMotion || tap == WalletTap.NONE) {
            onOpenItem(idx)
            return@DiscPull
        }
        if (pulled != null) return@DiscPull
        scope.launch {
            pulled = idx
            slide.snapTo(0f)
            launch { slide.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 520f)) }
            delay(300)
            val item = items[idx]
            discs[idx]?.takeIf { tap == WalletTap.PULL_AND_FLY && it.isAttached }?.let { coords ->
                flight.launch(DiscFlight.Trip(item.id, item.artworkSeed, item.artworkKey, coords.boundsInWindow()))
            }
            onOpenItem(idx)
            delay(350)
            slide.snapTo(0f)
            pulled = null
        }
    }
}
