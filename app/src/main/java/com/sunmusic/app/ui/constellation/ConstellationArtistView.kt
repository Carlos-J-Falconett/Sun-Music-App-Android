package com.sunmusic.app.ui.constellation

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.ui.components.rememberArtworkBitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where each album cover sits in the artist view, in dp. Shared by the view and the zoom transitions.
 * The view can be dragged ([pan]) and pinch-zoomed ([zoom]); [centers], [diameters], [anchorX]/[anchorY]
 * and [k] already include both, so everything that reads them follows what is on screen.
 */
internal data class ArtistGeometry(
    val anchorX: Float,
    val anchorY: Float,
    /** dp per world unit (guide's K), including the zoom. */
    val k: Float,
    val centers: List<Offset>,
    val diameters: List<Float>,
    val boxTop: Float,
    val boxBottom: Float,
    /** How far the albums can be dragged at this zoom (dp); both zero on an axis where everything fits. */
    val panMin: Offset = Offset.Zero,
    val panMax: Offset = Offset.Zero,
    val pan: Offset = Offset.Zero,
    /** Where a freshly opened artist starts: centred on an album near the middle of the constellation. */
    val startPan: Offset = Offset.Zero,
    val zoom: Float = 1f,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    /** The unzoomed, undragged layout everything above is derived from. */
    private val base: Base? = null
) {
    internal class Base(
        val anchor: Offset, val k: Float, val centers: List<Offset>, val diameters: List<Float>,
        /** Zoom origin: the middle of the albums' area. */
        val origin: Offset,
        /** Albums with their titles (l, t, r, b) and the visible area, both in dp. */
        val content: FloatArray, val view: FloatArray
    )

    /** True when the albums reach past the screen at this zoom, so they can be dragged around. */
    val pannable: Boolean get() = panMin != panMax

    private fun limits(z: Float): Pair<Offset, Offset> {
        val b = base ?: return Offset.Zero to Offset.Zero
        val o = b.origin
        val l = if (z == 1f) b.content[0] else o.x + (b.content[0] - o.x) * z
        val r = if (z == 1f) b.content[2] else o.x + (b.content[2] - o.x) * z
        val t = if (z == 1f) b.content[1] else o.y + (b.content[1] - o.y) * z
        val bt = if (z == 1f) b.content[3] else o.y + (b.content[3] - o.y) * z
        fun range(lo: Float, hi: Float, vLo: Float, vHi: Float): Pair<Float, Float> =
            if (lo >= vLo && hi <= vHi) 0f to 0f
            else minOf(0f, vHi - 24f - hi) to maxOf(0f, vLo + 24f - lo)
        val (x0, x1) = range(l, r, b.view[0], b.view[2])
        val (y0, y1) = range(t, bt, b.view[1], b.view[3])
        return Offset(x0, y0) to Offset(x1, y1)
    }

    fun clampPan(p: Offset, z: Float = zoom): Offset {
        val (lo, hi) = limits(z)
        return Offset(p.x.coerceIn(lo.x, hi.x), p.y.coerceIn(lo.y, hi.y))
    }

    /** The layout dragged by [p] and zoomed to [z] (both clamped). */
    fun view(p: Offset, z: Float): ArtistGeometry {
        val b = base ?: return this
        val zz = z.coerceIn(minZoom, maxZoom)
        val q = clampPan(p, zz)
        val o = b.origin
        fun map(c: Offset) = o + (c - o) * zz + q
        val (lo, hi) = limits(zz)
        val a = map(b.anchor)
        return copy(
            anchorX = a.x, anchorY = a.y, k = b.k * zz,
            centers = b.centers.map(::map), diameters = b.diameters.map { it * zz },
            panMin = lo, panMax = hi, pan = q, zoom = zz
        )
    }

    fun panned(p: Offset): ArtistGeometry = view(p, zoom)

    /** Zooms by [factor] keeping the point under [focus] (dp) still, then drags by [drag]. */
    fun zoomedAt(focus: Offset, factor: Float, drag: Offset): ArtistGeometry {
        val b = base ?: return this
        val o = b.origin
        val z2 = (zoom * factor).coerceIn(minZoom, maxZoom)
        val under = o + (focus - pan - o) / zoom
        val p2 = focus - o - (under - o) * z2 + drag
        return view(p2, z2)
    }
}

/** Space under a cover for its title (dp): gap, line height, and half the label's width. */
private const val LABEL_GAP = 8f
private const val ALBUM_GAP = 14f

internal fun artistGeometry(c: SkyConstellation, widthDp: Float, heightDp: Float, bottomPadDp: Float, expanded: Boolean): ArtistGeometry {
    val box = c.starBox
    val boxTop: Float
    val boxW: Float
    val boxH: Float
    val boxLeft: Float
    if (expanded) {
        boxTop = 310f
        boxW = min(widthDp - 48f, 640f)
        boxH = (heightDp - bottomPadDp - 36f - boxTop).coerceIn(180f, 420f)
        boxLeft = (widthDp - boxW) / 2f
    } else {
        boxTop = 300f
        boxW = widthDp
        boxH = (heightDp - bottomPadDp - 30f - boxTop).coerceAtLeast(150f)
        boxLeft = 0f
    }
    val kMax = if (expanded) 3.2f else 2.4f
    val diameters = c.albums.map { a -> ((26f + 3f * a.trackCount) * if (expanded) 1.25f else 1f).coerceIn(40f, if (expanded) 120f else 96f) }
    // Leave room for the biggest cover so the outer ones are not cut off.
    val margin = diameters.maxOrNull() ?: 56f
    val kFit = min(min(0.80f * (boxW - margin * 0.4f) / box.width, 0.74f * (boxH - margin * 0.6f) / box.height), kMax).coerceAtLeast(0.2f)

    // Each album takes its cover plus the title under it. The pattern is first scaled evenly to a size
    // that gives most albums room next to their nearest neighbour, then the few that still touch are
    // nudged apart, so the constellation keeps its shape without being blown up by one tight pair.
    // If the result is bigger than the screen, the view can be dragged around.
    val labelHalf = if (expanded) 64f else 56f
    val labelH = if (expanded) 20f else 17f
    val halfW = diameters.map { maxOf(it / 2f, labelHalf) }
    val above = diameters.map { it / 2f }
    val below = diameters.map { it / 2f + LABEL_GAP + labelH }
    val pos = c.artistViewPositions
    val n = pos.size
    fun pairK(i: Int, j: Int): Float {
        val dx = abs(pos[j].first - pos[i].first)
        val dy = pos[j].second - pos[i].second
        val needX = halfW[i] + halfW[j] + ALBUM_GAP
        val needY = (if (dy >= 0f) below[i] + above[j] else below[j] + above[i]) + ALBUM_GAP
        val kx = if (dx > 0.01f) needX / dx else Float.MAX_VALUE
        val ky = if (abs(dy) > 0.01f) needY / abs(dy) else Float.MAX_VALUE
        return min(kx, ky)
    }
    val nearestK = (0 until n).mapNotNull { i ->
        (0 until n).filter { it != i }.minByOrNull { j -> hypot(pos[j].first - pos[i].first, pos[j].second - pos[i].second) }?.let { pairK(i, it) }
    }.sorted()
    val kSpread = if (nearestK.isEmpty()) 0f else nearestK[nearestK.size / 2]
    val k = maxOf(kFit, kSpread.coerceAtMost(if (expanded) 5f else 4f))

    val ax = boxLeft + boxW / 2f
    val ay = boxTop + 0.46f * boxH
    val cx = FloatArray(n) { ax + (pos[it].first - box.centerX) * k }
    val cy = FloatArray(n) { ay + (pos[it].second - box.centerY) * k }
    // Nudge apart any albums that still touch, along whichever axis needs the smaller move
    for (iter in 0 until 400) {
        var moved = false
        for (i in 0 until n) for (j in i + 1 until n) {
            val dx = cx[j] - cx[i]
            val dy = cy[j] - cy[i]
            val ox = halfW[i] + halfW[j] + ALBUM_GAP - abs(dx)
            val oy = (if (dy >= 0f) below[i] + above[j] else below[j] + above[i]) + ALBUM_GAP - abs(dy)
            if (ox <= 0f || oy <= 0f) continue
            moved = true
            if (ox < oy) {
                val sgn = if (dx > 0f || (dx == 0f && j > i)) 1f else -1f
                cx[i] -= sgn * (ox / 2f + 0.5f); cx[j] += sgn * (ox / 2f + 0.5f)
            } else {
                val sgn = if (dy > 0f || (dy == 0f && j > i)) 1f else -1f
                cy[i] -= sgn * (oy / 2f + 0.5f); cy[j] += sgn * (oy / 2f + 0.5f)
            }
        }
        if (!moved) break
    }
    val centers = (0 until n).map { Offset(cx[it], cy[it]) }

    // Drag limits: the albums may be moved until their outer edge comes 24 dp inside the screen.
    var cl = Float.MAX_VALUE; var cr = -Float.MAX_VALUE; var ct = Float.MAX_VALUE; var cb = -Float.MAX_VALUE
    centers.forEachIndexed { i, p ->
        cl = min(cl, p.x - halfW[i]); cr = maxOf(cr, p.x + halfW[i])
        ct = min(ct, p.y - above[i]); cb = maxOf(cb, p.y + below[i])
    }
    val viewL = 8f; val viewR = widthDp - 8f
    val viewT = boxTop; val viewB = boxTop + boxH
    fun range(lo: Float, hi: Float, vLo: Float, vHi: Float): Pair<Float, Float> =
        if (lo >= vLo && hi <= vHi) 0f to 0f
        else minOf(0f, vHi - 24f - hi) to maxOf(0f, vLo + 24f - lo)
    val (pxMin, pxMax) = range(cl, cr, viewL, viewR)
    val (pyMin, pyMax) = range(ct, cb, viewT, viewB)
    val panMin = Offset(pxMin, pyMin)
    val panMax = Offset(pxMax, pyMax)
    // Start on the album closest to the middle of them all, so the view never opens on empty space
    val start = if (n == 0 || panMin == panMax) Offset.Zero else {
        val mx = cx.average().toFloat(); val my = cy.average().toFloat()
        val i = (0 until n).minBy { hypot(cx[it] - mx, cy[it] - my) }
        val want = Offset(ax - cx[i], (viewT + viewB) / 2f - cy[i])
        Offset(want.x.coerceIn(panMin.x, panMax.x), want.y.coerceIn(panMin.y, panMax.y))
    }
    // Pinch zoom: out until all the albums fit (never below 0.25), in up to 2.5×
    val fitZ = min((viewR - viewL) / (cr - cl).coerceAtLeast(1f), (viewB - viewT) / (cb - ct).coerceAtLeast(1f)) * 0.95f
    val base = ArtistGeometry.Base(
        anchor = Offset(ax, ay), k = k, centers = centers, diameters = diameters,
        origin = Offset(ax, (viewT + viewB) / 2f),
        content = floatArrayOf(cl, ct, cr, cb), view = floatArrayOf(viewL, viewT, viewR, viewB)
    )
    return ArtistGeometry(
        ax, ay, k, centers, diameters, boxTop, boxTop + boxH, panMin, panMax,
        startPan = start, minZoom = min(1f, fitZ).coerceAtLeast(0.25f), maxZoom = 2.5f, base = base
    )
}

/** Values of the artist → album flight for the artist layer (guide §9 "Artist → album"). */
internal data class CoverFlight(
    val selectedIndex: Int,
    /** 0 → 1 position of the tapped cover on its way to the sun. */
    val coverP: Float,
    val othersAlpha: Float,
    val linesAlpha: Float,
    val sunCenter: Offset,
    val sunDiameter: Float) {
    companion object {
        val NONE = CoverFlight(-1, 0f, 1f, 1f, Offset.Zero, 0f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConstellationArtistView(
    c: SkyConstellation,
    artist: ArtistSummary?,
    data: SkyData,
    albumColors: Map<String, Color>,
    artworkCache: ArtworkCache,
    geometry: ArtistGeometry,
    expanded: Boolean,
    playingAlbumKey: String?,
    geometryModifier: Modifier,
    geometryAlpha: () -> Float,
    starGlow: () -> Float,
    chromeAlpha: () -> Float,
    flight: () -> CoverFlight,
    interactive: Boolean,
    onBack: () -> Unit,
    onSky: () -> Unit,
    onPlayAll: (Boolean) -> Unit,
    onOpenAlbum: (Int) -> Unit,
    onPlayAlbum: (AlbumGroup, Boolean) -> Unit,
    onPlayAlbumNext: (AlbumGroup) -> Unit,
    onQueueAlbum: (AlbumGroup) -> Unit,
    onOpenAlbumPage: (AlbumGroup) -> Unit,
    onOpenArtistPage: () -> Unit,
    onHide: () -> Unit = {},
    shapeOverride: String? = null,
    onSetShape: (String?) -> Unit = {},
    /**
     * Pinch/drag: zoom by the factor around the focus (dp) and drag by the offset (dp). Returns true when
     * the view actually changed.
     */
    onTransform: (focus: Offset, drag: Offset, factor: Float) -> Boolean = { _, _, _ -> false }
) {
    val density = LocalDensity.current.density
    val panScope = rememberCoroutineScope()
    var flingJob by remember { mutableStateOf<Job?>(null) }
    val artistColor = AlbumColors(albumColors[data.newestAlbumKey(c)] ?: SpaceTheme.accent).star
    val songCount = c.albums.sumOf { it.trackCount }
    val genre = artist?.tracks?.groupingBy { it.effectiveGenre }?.eachCount()?.maxByOrNull { it.value }?.key?.takeIf { it != "Unknown" }
    var quickMenu by remember { mutableStateOf<Pair<AlbumGroup, Offset>?>(null) }
    var showShapePicker by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        // Soft starfield behind everything
        val bg = rememberSkyBackground(data.layout.worldWidth, data.layout.worldHeight)
        if (bg != null) {
            Image(
                bg, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.75f * geometryAlpha() }
            )
        }

        // ---- Geometry: covers in constellation shape ----
        Box(
            Modifier
                .fillMaxSize()
                .then(geometryModifier)
                .graphicsLayer {
                    alpha = geometryAlpha()
                    // The edge fade below needs its own layer to cut into
                    if (geometry.pannable || geometry.zoom > 1f) compositingStrategy = CompositingStrategy.Offscreen
                }
                .then(
                    if (!geometry.pannable && geometry.zoom <= 1f) Modifier else Modifier.drawWithContent {
                        drawContent()
                        // Albums beyond the visible area fade out softly instead of running under the header
                        val top = geometry.boxTop * density
                        // Fully faded just above the hint line under the albums
                        val bottom = (geometry.boxBottom + 2f) * density
                        val fade = 28f * density
                        val h = size.height
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                ((top - fade) / h).coerceIn(0f, 1f) to Color.Transparent,
                                (top / h).coerceIn(0f, 1f) to Color.Black,
                                ((bottom - fade) / h).coerceIn(0f, 1f) to Color.Black,
                                (bottom / h).coerceIn(0f, 1f) to Color.Transparent,
                                1f to Color.Transparent
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    }
                )
                .then(
                    if (!interactive) Modifier else Modifier.pointerInput(Unit) {
                        // Drag to look around, pinch to zoom; a one-finger drag glides on after letting go.
                        // Moves are only taken when they change the view, so at the edge of the drag range
                        // the left-edge back swipe still works.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            flingJob?.cancel()
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var pastSlop = false
                            var multi = false
                            var zoomAcc = 1f
                            var panAcc = Offset.Zero
                            val slop = viewConfiguration.touchSlop
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.count { it.pressed } > 1) multi = true
                                val zoomCh = ev.calculateZoom()
                                val panCh = ev.calculatePan()
                                if (!pastSlop) {
                                    zoomAcc *= zoomCh
                                    panAcc += panCh
                                    val span = ev.calculateCentroidSize(useCurrent = false)
                                    pastSlop = abs(1f - zoomAcc) * span > slop || panAcc.getDistance() > slop
                                }
                                if (pastSlop && (zoomCh != 1f || panCh != Offset.Zero)) {
                                    val focus = ev.calculateCentroid(useCurrent = false)
                                    val changed = onTransform(focus / density, panCh / density, zoomCh)
                                    if (changed) ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                                ev.changes.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                                if (ev.changes.none { it.pressed }) break
                            }
                            if (pastSlop && !multi) {
                                val v = tracker.calculateVelocity()
                                val start = Offset(v.x, v.y) / density
                                val speed = start.getDistance()
                                if (speed >= 50f) flingJob = panScope.launch {
                                    var last = 0f
                                    val dir = start / speed
                                    AnimationState(0f, speed).animateDecay(exponentialDecay(frictionMultiplier = 2.2f)) {
                                        onTransform(Offset.Zero, dir * (value - last), 1f)
                                        last = value
                                    }
                                }
                            }
                        }
                    }
                )
        ) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = flight().linesAlpha }) {
                for ((ia, ib) in c.albumEdges) {
                    val a = geometry.centers[ia] * density
                    val b = geometry.centers[ib] * density
                    val ga = 0.72f * geometry.diameters[ia] * density
                    val gb = 0.72f * geometry.diameters[ib] * density
                    val len = hypot(b.x - a.x, b.y - a.y)
                    if (len <= ga + gb) continue
                    val u = Offset((b.x - a.x) / len, (b.y - a.y) / len)
                    drawLine(SpaceTheme.lineSelected.copy(alpha = 0.55f), a + u * ga, b - u * gb, strokeWidth = 1f * density)
                }
            }

            c.albums.forEachIndexed { i, input ->
                val album = data.albumsByKey[input.key] ?: return@forEachIndexed
                val center = geometry.centers[i]
                val d = geometry.diameters[i]
                val color = albumColors[input.key] ?: SpaceTheme.accent
                Box(
                    Modifier
                        .offset { IntOffset(((center.x - d / 2f) * density).roundToInt(), ((center.y - d / 2f) * density).roundToInt()) }
                        .size(d.dp)
                        .graphicsLayer {
                            // Flight: tapped cover → sun (translate, rotate 200°, scale); others drift outward and fade.
                            val f = flight()
                            val p = f.coverP
                            when {
                                f.selectedIndex < 0 -> Unit
                                f.selectedIndex == i -> {
                                    translationX = (f.sunCenter.x - center.x) * p * density
                                    translationY = (f.sunCenter.y - center.y) * p * density
                                    val sc = 1f + (f.sunDiameter / d - 1f) * p
                                    scaleX = sc; scaleY = sc
                                    rotationZ = 200f * p
                                }
                                else -> {
                                    val g = geometry.centers[f.selectedIndex]
                                    translationX = 0.9f * (center.x - g.x) * p * density
                                    translationY = 0.9f * (center.y - g.y) * p * density
                                    scaleX = 1f + 0.25f * p; scaleY = scaleX
                                    alpha = f.othersAlpha
                                }
                            }
                        }
                ) {
                    AlbumCoverDisc(
                        album = album,
                        artworkCache = artworkCache,
                        color = color,
                        playing = album.key == playingAlbumKey,
                        starGlow = starGlow,
                        isNew = data.isNew(album.key),
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics { contentDescription = "${album.title}, ${album.year ?: ""}, ${album.tracks.size} songs. Open" }
                            .combinedClickable(
                                enabled = interactive,
                                role = Role.Button,
                                onLongClick = { quickMenu = album to Offset((center.x * density), (center.y * density)) },
                                onClick = { onOpenAlbum(i) }
                            )
                    )
                }
                // Label under the cover
                Box(
                    Modifier
                        .offset { IntOffset(((center.x - 70f) * density).roundToInt(), ((center.y + d / 2f + 8f) * density).roundToInt()) }
                        .width(140.dp)
                        .graphicsLayer {
                            val f = flight()
                            // Titles fade when zoomed far out, so they never pile on top of each other
                            val zoomFade = ((geometry.zoom - 0.6f) / 0.25f).coerceIn(0f, 1f)
                            alpha = zoomFade * if (f.selectedIndex < 0) 1f else f.linesAlpha
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = SpaceTheme.textPrimary, fontWeight = FontWeight.SemiBold)) { append(album.title) }
                            album.year?.let { withStyle(SpanStyle(color = SpaceTheme.textMuted, fontWeight = FontWeight.Normal)) { append(" $it") } }
                        },
                        fontSize = if (expanded) 13.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // ---- Chrome ----
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = chromeAlpha() }) {
            Row(
                Modifier.padding(start = 16.dp, top = 20.dp, end = 16.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to the sky", interactive, keyPress = true, onClick = onBack)
                Spacer(Modifier.width(12.dp))
                Breadcrumb(listOf("Sky" to onSky, c.letter.toString() to onSky, c.name to null), interactive, Modifier.weight(1f))
                RoundIconButton(Icons.Rounded.VisibilityOff, "Hide from library", interactive, onHide)
                Spacer(Modifier.width(8.dp))
                RoundIconButton(Icons.Rounded.Info, "Artist page", interactive, onOpenArtistPage)
            }

            val photoSize = if (expanded) 128 else 96
            Row(
                Modifier.padding(start = 16.dp, top = 84.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val photo = rememberArtworkBitmap(artworkCache, artist?.representativeArtworkKey)
                Box(
                    Modifier
                        .size(photoSize.dp)
                        .drawBehind {
                            drawCircle(Brush.radialGradient(listOf(artistColor.copy(alpha = 0.35f), Color.Transparent), radius = size.minDimension * 0.5f + 40.dp.toPx()), radius = size.minDimension * 0.5f + 40.dp.toPx())
                        }
                        .clip(CircleShape)
                        .border(3.dp, artistColor.copy(alpha = 0.55f), CircleShape)
                        .background(SpaceTheme.surfaceRaised),
                    contentAlignment = Alignment.Center
                ) {
                    if (photo != null) {
                        Image(photo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
                    } else {
                        Text(c.name.take(1).uppercase(), style = SpaceTheme.artistTitle, color = artistColor)
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        c.name,
                        style = SpaceTheme.artistTitle.copy(fontSize = if (expanded) 36.sp else 30.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(genre, "${c.albums.size} album${if (c.albums.size == 1) "" else "s"}", "$songCount songs").joinToString(" · "),
                        style = SpaceTheme.meta.copy(fontSize = 14.sp)
                    )
                }
            }

            FlowRow(
                Modifier
                    .padding(start = 16.dp, end = 16.dp, top = if (expanded) 236.dp else 204.dp)
                    .then(if (expanded) Modifier.width(300.dp) else Modifier.fillMaxWidth()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PillButton("Play all", Icons.Rounded.PlayArrow, primary = true, enabled = interactive, modifier = Modifier.weight(1f)) { onPlayAll(false) }
                PillButton("Shuffle", Icons.Rounded.Shuffle, primary = false, enabled = interactive, modifier = Modifier.weight(1f)) { onPlayAll(true) }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = (geometry.boxTop - 30f).dp)
                    .graphicsLayer { alpha = flight().linesAlpha },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "ALBUMS · NEWEST FIRST",
                    style = SpaceTheme.caption
                )
                val activeMotif = c.motif ?: ConstellationMotifs.resolve(c.name, shapeOverride)
                val chipLabel = activeMotif?.displayName ?: "Classic"
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (activeMotif != null) SpaceTheme.accentTint else SpaceTheme.surfaceRaised.copy(alpha = 0.8f))
                        .border(
                            width = 1.dp,
                            color = if (activeMotif != null) SpaceTheme.accent.copy(alpha = 0.48f) else SpaceTheme.border,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = interactive, role = Role.Button) { showShapePicker = true }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = if (activeMotif != null) SpaceTheme.accent else SpaceTheme.textMuted,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = chipLabel,
                        style = SpaceTheme.meta12.copy(
                            color = if (activeMotif != null) SpaceTheme.accentSoft else SpaceTheme.textLabel,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Choose constellation shape",
                        tint = if (activeMotif != null) SpaceTheme.accent.copy(alpha = 0.8f) else SpaceTheme.textFaint,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            Text(
                if (geometry.pannable) "Drag to look around · pinch to zoom · tap an album" else "Tap an album to open it · pinch to zoom",
                style = SpaceTheme.meta12.copy(color = SpaceTheme.textFaint),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = (geometry.boxBottom + 4f).dp)
                    .graphicsLayer { alpha = flight().linesAlpha }
            )

            quickMenu?.let { (album, at) ->
                Box(Modifier.offset { IntOffset(at.x.toInt(), at.y.toInt()) }) {
                    AlbumQuickMenu(
                        album = album,
                        onDismiss = { quickMenu = null },
                        onPlay = { onPlayAlbum(album, false) },
                        onShuffle = { onPlayAlbum(album, true) },
                        onPlayNext = { onPlayAlbumNext(album) },
                        onQueue = { onQueueAlbum(album) },
                        onOpenPage = { onOpenAlbumPage(album) }
                    )
                }
            }

            if (showShapePicker) {
                ConstellationShapePickerDialog(
                    artistName = c.name,
                    albumCount = c.albums.size,
                    currentOverride = shapeOverride,
                    onSelect = { wire ->
                        onSetShape(wire)
                        showShapePicker = false
                    },
                    onDismiss = { showShapePicker = false }
                )
            }
        }
    }
}

@Composable
private fun ConstellationShapePickerDialog(
    artistName: String,
    albumCount: Int,
    currentOverride: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val autoMotif = remember(artistName) { ConstellationMotifs.match(artistName) }
    val isAutoSelected = currentOverride == null
    val isProceduralSelected = currentOverride.equals(ConstellationMotifs.OVERRIDE_PROCEDURAL, ignoreCase = true)
    val previewStarCount = if (albumCount >= 5) albumCount.coerceAtMost(SpaceConstants.MAX_SKY_STARS) else 10

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .fillMaxHeight(0.82f)
                .clip(RoundedCornerShape(24.dp))
                .background(SpaceTheme.surfacePanel)
                .border(1.dp, SpaceTheme.borderStrong, RoundedCornerShape(24.dp))
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Constellation shape",
                        style = SpaceTheme.body15.copy(fontSize = 18.sp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "$artistName · $albumCount album${if (albumCount == 1) "" else "s"}",
                        style = SpaceTheme.meta12,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(SpaceTheme.surfaceRaised)
                        .border(1.dp, SpaceTheme.border, CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close shape picker",
                        tint = SpaceTheme.textBody,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShapeModeOptionCard(
                    title = "Auto",
                    subtitle = autoMotif?.let { "Name match · ${it.displayName}" } ?: "Name match · Classic",
                    selected = isAutoSelected,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(null) }
                )
                ShapeModeOptionCard(
                    title = "Classic",
                    subtitle = "Procedural star trail",
                    selected = isProceduralSelected,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(ConstellationMotifs.OVERRIDE_PROCEDURAL) }
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    albumCount < 2 -> "Artists with 1 album appear as a single star; your chosen shape forms once more albums are added."
                    albumCount < 5 -> "Simplified to $albumCount album stars in the sky and artist view."
                    else -> "Previewed with ${albumCount.coerceAtMost(SpaceConstants.MAX_SKY_STARS)} album stars."
                },
                style = SpaceTheme.meta12.copy(fontSize = 11.sp, color = SpaceTheme.textFaint)
            )

            Spacer(Modifier.height(10.dp))

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 132.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(ConstellationMotif.entries, key = { it.name }) { motif ->
                    val isExplicit = currentOverride.equals(motif.name, ignoreCase = true)
                    val isAutoActive = isAutoSelected && autoMotif == motif
                    val highlighted = isExplicit || isAutoActive
                    val layout = remember(motif, previewStarCount) { motif.layoutForCount(previewStarCount) }

                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (highlighted) SpaceTheme.surfaceSelected else SpaceTheme.surfaceCard)
                            .border(
                                width = if (highlighted) 1.5.dp else 1.dp,
                                color = when {
                                    isExplicit -> SpaceTheme.accent
                                    isAutoActive -> SpaceTheme.accent.copy(alpha = 0.65f)
                                    else -> SpaceTheme.border
                                },
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable(role = Role.Button) { onSelect(motif.name) }
                            .padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        MotifStarPreview(
                            layout = layout,
                            highlighted = highlighted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = motif.displayName,
                            style = SpaceTheme.body14.copy(
                                color = if (highlighted) SpaceTheme.accentSoft else SpaceTheme.textPrimary,
                                fontWeight = FontWeight.SemiBold
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (autoMotif == motif) "${motif.category} · Auto" else motif.category,
                            style = SpaceTheme.meta12.copy(
                                fontSize = 10.sp,
                                color = if (autoMotif == motif) SpaceTheme.accent.copy(alpha = 0.85f) else SpaceTheme.textFaint
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeModeOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) SpaceTheme.accentTint else SpaceTheme.surfaceCard)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) SpaceTheme.accent else SpaceTheme.border,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(
            text = title,
            style = SpaceTheme.body14.copy(
                color = if (selected) SpaceTheme.accentSoft else SpaceTheme.textPrimary,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = SpaceTheme.meta12.copy(fontSize = 11.sp, color = SpaceTheme.textMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MotifStarPreview(
    layout: MotifLayout,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val pad = 10.dp.toPx()
        val availW = (size.width - pad * 2f).coerceAtLeast(1f)
        val availH = (size.height - pad * 2f).coerceAtLeast(1f)
        val pts = layout.points
        if (pts.isEmpty()) return@Canvas

        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        pts.forEach { (x, y) ->
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
        }
        val spanW = (maxX - minX).coerceAtLeast(0.1f)
        val spanH = (maxY - minY).coerceAtLeast(0.1f)
        val scale = min(availW / spanW, availH / spanH)
        val midX = (minX + maxX) / 2f
        val midY = (minY + maxY) / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f

        val mapped = pts.map { (x, y) ->
            Offset(cx + (x - midX) * scale, cy + (y - midY) * scale)
        }
        val lineColor = if (highlighted) SpaceTheme.lineSelected.copy(alpha = 0.72f) else SpaceTheme.lineFaint.copy(alpha = 0.62f)
        val strokeW = (if (highlighted) 1.35.dp else 1.1.dp).toPx()
        layout.edges.forEach { (a, b) ->
            if (a in mapped.indices && b in mapped.indices) {
                drawLine(color = lineColor, start = mapped[a], end = mapped[b], strokeWidth = strokeW)
            }
        }
        val starCore = if (highlighted) SpaceTheme.accentSoft else SpaceTheme.textPrimary
        val starGlow = if (highlighted) SpaceTheme.accent.copy(alpha = 0.34f) else SpaceTheme.textBody.copy(alpha = 0.22f)
        val glowR = 4.6.dp.toPx()
        val coreR = 2.0.dp.toPx()
        mapped.forEach { p ->
            drawCircle(color = starGlow, radius = glowR, center = p)
            drawCircle(color = starCore, radius = coreR, center = p)
        }
    }
}

/** Round cover with ring, accent glow, the playing halo and the white "star glow" used by the sky zoom. */
@Composable
internal fun AlbumCoverDisc(
    album: AlbumGroup,
    artworkCache: ArtworkCache,
    color: Color,
    playing: Boolean,
    starGlow: () -> Float,
    isNew: Boolean,
    modifier: Modifier
) {
    val bitmap = rememberArtworkBitmap(artworkCache, album.artworkKey)
    Box(
        modifier.drawBehind {
            val r = size.minDimension / 2f
            drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.45f), Color.Transparent), radius = r * 1.5f), radius = r * 1.5f)
            drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.18f), Color.Transparent), radius = r * 2.1f), radius = r * 2.1f)
            if (playing) {
                drawCircle(SpaceTheme.accent, radius = r + 5.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            }
        }
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(color.copy(alpha = 0.6f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
        ) {
            if (bitmap != null) {
                Image(bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Canvas(Modifier.fillMaxSize()) {
                val glow = starGlow()
                if (glow <= 0f) return@Canvas
                val r = size.minDimension * 0.8f
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White.copy(alpha = glow),
                        0.12f to Color.White.copy(alpha = glow),
                        0.26f to Color(255, 244, 225).copy(alpha = 0.75f * glow),
                        0.48f to Color(255, 244, 225).copy(alpha = 0.25f * glow),
                        0.68f to Color.Transparent,
                        1f to Color.Transparent,
                        center = center, radius = r
                    ),
                    radius = r
                )
        }
    }
}

@Composable
internal fun RoundIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    keyPress: Boolean = false
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    // Keyboard-key press: the button sinks as soon as it is touched and springs back up on release. It
    // always reaches the bottom first, so even the quickest tap shows a full press.
    val keyScale = remember { androidx.compose.animation.core.Animatable(1f) }
    if (keyPress) {
        LaunchedEffect(interaction) {
            var down: kotlinx.coroutines.Job? = null
            interaction.interactions.collect { i ->
                when (i) {
                    is androidx.compose.foundation.interaction.PressInteraction.Press -> {
                        down = launch { keyScale.animateTo(0.82f, androidx.compose.animation.core.tween(70)) }
                    }
                    is androidx.compose.foundation.interaction.PressInteraction.Release,
                    is androidx.compose.foundation.interaction.PressInteraction.Cancel -> {
                        launch {
                            down?.join()
                            keyScale.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 900f))
                        }
                    }
                }
            }
        }
    }
    Box(
        Modifier
            .graphicsLayer { scaleX = keyScale.value; scaleY = keyScale.value }
            .size(44.dp)
            .clip(CircleShape)
            .background(SpaceTheme.surfaceRaised.copy(alpha = 0.8f))
            .border(1.dp, SpaceTheme.border, CircleShape)
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple(), enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = SpaceTheme.textBody, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun PillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    primary: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (primary) SpaceTheme.accent else SpaceTheme.glass)
            .border(1.dp, if (primary) SpaceTheme.accent else SpaceTheme.borderStrong, RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (primary) SpaceTheme.onAccent else SpaceTheme.textBody, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (primary) SpaceTheme.onAccent else SpaceTheme.textBody)
    }
}

/** "Sky › M › Mira Vale": every part with an action is tappable and underlined; the last is the current item. */
@Composable
internal fun Breadcrumb(parts: List<Pair<String, (() -> Unit)?>>, enabled: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { i, (label, action) ->
            val last = i == parts.lastIndex
            Text(
                label,
                fontSize = 13.sp,
                color = if (last) SpaceTheme.textBody else SpaceTheme.textMuted,
                textDecoration = if (action != null && !last) TextDecoration.Underline else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .then(if (last) Modifier.weight(1f, fill = false) else Modifier)
                    .then(if (action != null && !last) Modifier.clickable(enabled = enabled, onClick = action).padding(vertical = 12.dp) else Modifier)
            )
            if (!last) Text("  ›  ", fontSize = 13.sp, color = SpaceTheme.textFaint)
        }
    }
}
