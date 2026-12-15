package com.sunmusic.app.ui.constellation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.ui.components.HeaderTabPillSlot
import com.sunmusic.app.ui.components.SunRootHeaderGap
import com.sunmusic.app.ui.components.SunRootHeaderHeight
import com.sunmusic.app.ui.components.SunRootHeaderHorizontalPadding
import com.sunmusic.app.ui.components.SunRootHeaderTopPadding
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max

private const val NO_ARTIST_FOUND = "No artist found"

internal enum class SkyFilter(val label: String) { ALL("All"), MOST_PLAYED("Most played"), NEW("New") }

private const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000

/** Everything the Constellation screens read about the library, computed once per library change. */
@Stable
internal class SkyData(
    val layout: SkyLayout,
    val albumsByKey: Map<String, AlbumGroup>,
    val artistsById: Map<String, ArtistSummary>,
    val albumPlays: Map<String, Int>,
    val artistPlays: Map<String, Int>,
    val now: Long
) {
    val constellationById: Map<String, SkyConstellation> = layout.constellations.associateBy { it.artistId }

    /** Opacity by play rank for the "Most played" filter: 0.35 for the least played → 1 for the most. */
    val playRankOpacity: Map<String, Float> by lazy {
        val ranked = albumsByKey.keys.sortedByDescending { albumPlays[it] ?: 0 }
        val n = (ranked.size - 1).coerceAtLeast(1)
        ranked.withIndex().associate { (i, k) -> k to (1f - 0.65f * i / n) }
    }

    fun isNew(albumKey: String): Boolean =
        (albumsByKey[albumKey]?.latestAddedAt ?: 0L) > now - THIRTY_DAYS_MS

    /** The constellation with the most plays (or most songs) is "home". */
    fun album(c: SkyConstellation, index: Int): AlbumGroup? = albumsByKey[c.albums[index].key]

    fun newestAlbumKey(c: SkyConstellation): String = c.albums.first().key

    companion object {
        fun artistId(name: String) = name.trim().lowercase()
    }
}

/** Search, rail and filter state for the sky; kept above the sky so it survives a trip into an artist. */
@Stable
internal class SkyUiState {
    var query by mutableStateOf("")
    var searchOpen by mutableStateOf(false)
    var railLetter by mutableStateOf<Char?>(null)
    var filter by mutableStateOf(SkyFilter.ALL)
    var outlineLetter by mutableStateOf<Char?>(null)
    var outlineArtistId by mutableStateOf<String?>(null)
    /** A search has moved the camera; emptying the search flies back to the default view. */
    var searchMovedCamera = false
    var status by mutableStateOf("")
    var matches by mutableStateOf<List<SkyConstellation>>(emptyList())
    /** Album whose cover is currently flying out of the sky into its sun (not drawn in place meanwhile). */
    var hiddenAlbumKey by mutableStateOf<String?>(null)
}

/** How far stars have turned into album covers at sky scale [s]: from 0.85 (stars) to 1.2 (covers). */
internal fun skyCoverAlpha(s: Float): Float = ((s - 0.85f) / 0.35f).coerceIn(0f, 1f)

/** Cover diameter in world units when zoomed in; always well under the 76-unit star spacing. */
internal fun skyCoverDiameter(trackCount: Int): Float = (30f + 1.4f * trackCount).coerceIn(34f, 54f)

/**
 * The sky's default view: the centre of the whole library at the opening zoom. Used when the app opens
 * and when a search is cleared, so both always land on exactly the same view.
 */
@Suppress("UNUSED_PARAMETER")
internal fun homeTarget(data: SkyData, isWide: Boolean): Triple<Float, Float, Float> =
    Triple(data.layout.worldWidth / 2f, data.layout.worldHeight / 2f, SpaceConstants.DEFAULT_SCALE)

@Composable
internal fun ConstellationSky(
    onShuffleAll: () -> Unit,
    data: SkyData,
    albumColors: Map<String, Color>,
    camera: SkyCamera,
    ui: SkyUiState,
    bottomPaddingDp: Int,
    isWide: Boolean,
    reducedMotion: Boolean,
    interactive: Boolean,
    geometryModifier: Modifier,
    geometryAlpha: () -> Float,
    chromeAlpha: () -> Float,
    artworkCache: com.sunmusic.app.core.files.ArtworkCache,
    onOpenArtist: (SkyConstellation) -> Unit,
    onOpenAlbumFromSky: (SkyConstellation, Int) -> Unit,
    onPlayAlbum: (AlbumGroup, Boolean) -> Unit,
    onPlayAlbumNext: (AlbumGroup) -> Unit,
    onQueueAlbum: (AlbumGroup) -> Unit,
    onOpenAlbumPage: (AlbumGroup) -> Unit,
    favoritesOnly: Boolean = false,
    onSetFavoritesOnly: (Boolean) -> Unit = {},
    showLetterIndex: Boolean = true
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val glideMs = if (reducedMotion) 150 else SpaceConstants.GLIDE_MS
    val background = rememberSkyBackground(data.layout.worldWidth, data.layout.worldHeight)
    var quickMenu by remember { mutableStateOf<Pair<AlbumGroup, Offset>?>(null) }
    // Screen bounds of the name tags on show. Tags don't take touches themselves, so a drag or pinch that
    // starts on a name still moves the sky; a plain tap is matched against these bounds instead.
    val tagBounds = remember { HashMap<String, Rect>() }
    val openArtist by rememberUpdatedState(onOpenArtist)
    val openAlbum by rememberUpdatedState(onOpenAlbumFromSky)
    // Covers for the constellations in view once you zoom in close enough to see them.
    val covers = remember { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>() }
    val coverKeysInView by remember(data) {
        derivedStateOf {
            if (camera.s < 0.8f || camera.viewport == Rect.Zero) return@derivedStateOf emptyList<String>()
            val v = camera.visibleWorld(200f)
            data.layout.constellations.filter { c ->
                val hb = c.hitBox
                !(hb.right < v.left || hb.left > v.right || hb.bottom < v.top || hb.top > v.bottom)
            }.flatMap { c -> c.stars.map { c.albums[it.albumIndex].key } }
        }
    }
    LaunchedEffect(coverKeysInView) {
        coverKeysInView.forEach { key ->
            if (covers.containsKey(key)) return@forEach
            val art = data.albumsByKey[key]?.artworkKey ?: return@forEach
            val img = artworkCache.peekArtwork(art) ?: runCatching { artworkCache.loadArtwork(art) }.getOrNull()
            if (img != null) covers[key] = img
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val headerDp = if (isWide) 140f else 150f
        val imeBottom = WindowInsets.ime.getBottom(density).toFloat()
        val bottomPx = max(bottomPaddingDp * density.density, imeBottom)
        SideEffect {
            camera.density = density.density
            camera.worldW = data.layout.worldWidth
            camera.worldH = data.layout.worldHeight
            camera.viewport = Rect(0f, headerDp * density.density, widthPx, (heightPx - bottomPx).coerceAtLeast(headerDp * density.density + 100f))
            camera.enforceBounds()
        }

        fun openAt(screen: Offset): Boolean {
            tagBounds.entries.firstOrNull { it.value.contains(screen) }?.let { (id, _) ->
                data.constellationById[id]?.let { openArtist(it); return true }
            }
            val w = camera.toWorld(screen)
            // Zoomed in: covers are albums you can open directly.
            if (skyCoverAlpha(camera.s) >= 0.5f) {
                var hit: Pair<SkyConstellation, SkyStar>? = null
                var hitD = Float.MAX_VALUE
                data.layout.constellations.forEach { c ->
                    c.stars.forEach { st ->
                        val d = kotlin.math.hypot(st.x - w.x, st.y - w.y)
                        val reach = maxOf(skyCoverDiameter(c.albums[st.albumIndex].trackCount) / 2f, 22f / camera.s)
                        if (d < reach && d < hitD) { hit = c to st; hitD = d }
                    }
                }
                hit?.let { (c, st) -> openAlbum(c, st.albumIndex); return true }
            }
            val r = 22f / camera.s
            var best: SkyConstellation? = null
            var bestD = Float.MAX_VALUE
            data.layout.constellations.forEach { c ->
                c.stars.forEach { st ->
                    val d = kotlin.math.hypot(st.x - w.x, st.y - w.y)
                    if (d < r && d < bestD) { best = c; bestD = d }
                }
            }
            if (best == null) best = data.layout.constellations.firstOrNull { it.hitBox.contains(w.x, w.y) }
            best?.let { openArtist(it); return true }
            return false
        }

        fun starAt(screen: Offset): Pair<SkyConstellation, SkyStar>? {
            val w = camera.toWorld(screen)
            val r = 22f / camera.s
            return data.layout.constellations.flatMap { c -> c.stars.map { c to it } }
                .filter { (_, st) -> kotlin.math.hypot(st.x - w.x, st.y - w.y) < r }
                .minByOrNull { (_, st) -> kotlin.math.hypot(st.x - w.x, st.y - w.y) }
        }

        // The gesture detectors outlive data refreshes (a song ending updates play counts); they call the
        // latest hit-tests through these so a drag in progress is never cut off.
        val openAtLatest by rememberUpdatedState<(Offset) -> Boolean> { openAt(it) }
        val starAtLatest by rememberUpdatedState<(Offset) -> Pair<SkyConstellation, SkyStar>?> { starAt(it) }
        val dataLatest by rememberUpdatedState(data)

        // ---- Geometry: one canvas for the whole sky ----
        Box(
            Modifier
                .fillMaxSize()
                .then(geometryModifier)
                .graphicsLayer { alpha = geometryAlpha() }
                .pointerInput(interactive) {
                    if (!interactive) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        camera.stop()
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var pastSlop = false
                        var accPan = Offset.Zero
                        var accZoom = 1f
                        var multi = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            if (event.changes.count { it.pressed } > 1) multi = true
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (!pastSlop) {
                                accPan += pan
                                accZoom *= zoom
                                if (accPan.getDistance() > viewConfiguration.touchSlop || abs(1f - accZoom) > 0.04f) pastSlop = true
                            }
                            if (pastSlop) {
                                camera.panZoom(pan, zoom, centroid)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            event.changes.firstOrNull { it.pressed }?.let { tracker.addPosition(it.uptimeMillis, centroid) }
                        }
                        if (pastSlop) {
                            val v = if (multi) androidx.compose.ui.unit.Velocity.Zero else tracker.calculateVelocity()
                            camera.launchFling(scope, Offset(v.x, v.y))
                        }
                    }
                }
                .pointerInput(interactive, reducedMotion) {
                    if (!interactive) return@pointerInput
                    detectTapGestures(
                        onTap = { openAtLatest(it) },
                        onDoubleTap = { p ->
                            val w = camera.toWorld(p)
                            val ns = (camera.s * 1.6f).coerceAtMost(SpaceConstants.SCALE_MAX)
                            // Keep the tapped point under the finger: solve for the centre at the new scale.
                            val vc = camera.viewport.center
                            val ncx = w.x - (p.x - vc.x) / (ns * camera.density)
                            val ncy = w.y - (p.y - vc.y) / (ns * camera.density)
                            camera.launchGlide(scope, ncx, ncy, ns, if (reducedMotion) 150 else 400)
                        },
                        onLongPress = { p ->
                            starAtLatest(p)?.let { (c, st) ->
                                dataLatest.album(c, st.albumIndex)?.let { album ->
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    quickMenu = album to p
                                }
                            }
                        }
                    )
                }
        ) {
            SkyCanvas(data, albumColors, camera, ui, background, covers)
        }

        // ---- Chrome: name tags, header, rail, minimap ----
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = chromeAlpha() }) {
            NameTags(data, albumColors, camera, ui, interactive, tagBounds, onOpenArtist)

            SkyHeader(
                data = data,
                ui = ui,
                isWide = isWide,
                favoritesOnly = favoritesOnly,
                onSetFavoritesOnly = onSetFavoritesOnly,
                onShuffleAll = onShuffleAll,
                onSearchChange = { q -> ui.query = q; ui.railLetter = null },
                onCloseSearch = {
                    ui.searchOpen = false
                    ui.query = ""
                },
                onPickSuggestion = { c ->
                    val fromEmpty = ui.query.length <= 1
                    ui.query = c.name
                    ui.outlineArtistId = c.artistId
                    val artistTarget = camera.fit(c.hitBox, 1.0f)
                    val region = data.layout.regionBox(c.letter)
                    if (fromEmpty && region != null && !reducedMotion) {
                        camera.launchTwoStage(scope, camera.fit(region, 0.85f), artistTarget, glideMs)
                    } else {
                        camera.launchGlide(scope, artistTarget.first, artistTarget.second, artistTarget.third, glideMs)
                    }
                },
                onOpenArtist = onOpenArtist
            )

            // A–Z index on the left edge (Settings ▸ Letter index can hide it)
            if (showLetterIndex) AzRail(
                letters = data.layout.lettersPresent,
                active = ui.railLetter,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    // Sliding along the letters must not trigger Android's edge swipe-back
                    .systemGestureExclusion()
                    .padding(
                        start = if (isWide) 8.dp else 4.dp,
                        top = if (isWide) 160.dp else 178.dp,
                        bottom = (bottomPaddingDp + if (isWide) 40 else 70).dp
                    ),
                onLetter = { letter, fromDrag ->
                    if (!fromDrag && ui.railLetter == letter) {
                        ui.railLetter = null
                        ui.outlineLetter = null
                    } else {
                        ui.railLetter = letter
                        ui.outlineLetter = letter
                        ui.query = ""
                        ui.outlineArtistId = null
                        data.layout.regionBox(letter)?.let { box ->
                            val t = camera.fit(box, 0.85f)
                            camera.launchGlide(scope, t.first, t.second, t.third, glideMs)
                        }
                    }
                    if (fromDrag) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (isWide) 16.dp else 12.dp, bottom = (bottomPaddingDp + 8).dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Minimap(data, camera)
            }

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
        }
    }

    // ---- Search: letter first, then artist (guide §5) ----
    LaunchedEffect(ui.query, data) {
        val q = ui.query.trim()
        if (q.isEmpty()) {
            ui.status = ""
            ui.matches = emptyList()
            if (ui.searchMovedCamera || ui.outlineArtistId != null || (ui.outlineLetter != null && ui.railLetter == null)) {
                ui.searchMovedCamera = false
                ui.outlineArtistId = null
                ui.outlineLetter = null
                val h = homeTarget(data, isWide)
                camera.launchGlide(scope, h.first, h.second, h.third, glideMs)
            }
            return@LaunchedEffect
        }
        ui.searchMovedCamera = true
        delay(140)
        val key = skySortKey(q)
        val letter = skyLetter(q)
        val prefix = data.layout.constellations.filter { skySortKey(it.name).startsWith(key) }
        val matches = prefix.ifEmpty {
            data.layout.constellations.filter { c -> skySortKey(c.name).split(' ').any { it.startsWith(key) } }
        }.sortedBy { skySortKey(it.name) }
        ui.matches = matches
        // A suggestion pick already started its own flight.
        if (matches.size == 1 && matches[0].name == ui.query && ui.outlineArtistId == matches[0].artistId) {
            ui.status = "Found ${matches[0].name}"
            return@LaunchedEffect
        }
        ui.railLetter = null
        when {
            matches.isEmpty() -> {
                ui.status = NO_ARTIST_FOUND
                ui.outlineArtistId = null
                // Nothing matches: no letter cluster stays lit from the earlier letters (e.g. "j" → "js")
                ui.outlineLetter = null
            }
            matches.size == 1 && q.length >= 2 -> {
                ui.status = "Found ${matches[0].name}"
                ui.outlineArtistId = matches[0].artistId
                ui.outlineLetter = null
                val t = camera.fit(matches[0].hitBox, 1.0f)
                camera.launchGlide(scope, t.first, t.second, t.third, glideMs)
            }
            // Two or more letters: home in on exactly the matching artists (e.g. "sh"), never the whole letter.
            q.length >= 2 -> {
                ui.status = "${matches.size} artists match"
                ui.outlineArtistId = null
                ui.outlineLetter = null
                val box = matches.map { it.hitBox }.reduce { a, b -> a.union(b) }
                val t = camera.fit(box, 0.85f)
                camera.launchGlide(scope, t.first, t.second, t.third, glideMs)
            }
            else -> {
                ui.status = if (q.length == 1) "Flying to $letter…" else "${matches.size} artists match"
                ui.outlineArtistId = null
                if (ui.outlineLetter != letter) {
                    ui.outlineLetter = letter
                    data.layout.regionBox(letter)?.let { box ->
                        val t = camera.fit(box, 0.85f)
                        camera.launchGlide(scope, t.first, t.second, t.third, glideMs)
                    }
                }
            }
        }
    }
}

// =============================================================================================
// Canvas
// =============================================================================================

@Composable
private fun SkyCanvas(
    data: SkyData,
    albumColors: Map<String, Color>,
    camera: SkyCamera,
    ui: SkyUiState,
    background: androidx.compose.ui.graphics.ImageBitmap?,
    covers: Map<String, androidx.compose.ui.graphics.ImageBitmap>
) {
    val titlePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(SpaceTheme.space)
        val ppu = camera.pxPerUnit
        if (ppu <= 0f || camera.viewport == Rect.Zero) return@Canvas
        val ox = camera.viewport.center.x - camera.cx * ppu
        val oy = camera.viewport.center.y - camera.cy * ppu
        val s = camera.s
        withTransform({
            translate(ox, oy)
            scale(ppu, ppu, pivot = Offset.Zero)
        }) {
            background?.let {
                drawImage(
                    it,
                    srcSize = SkyBackground.srcSizeFor(it, data.layout.worldWidth, data.layout.worldHeight),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(data.layout.worldWidth.toInt(), data.layout.worldHeight.toInt()),
                    filterQuality = FilterQuality.Low
                )
            }

            // Search / rail outline of the letter being flown to (the letters themselves are not drawn).
            data.layout.regions.forEach { region ->
                val highlighted = ui.outlineLetter == region.letter
                if (highlighted) {
                    drawRoundRect(SpaceTheme.accent.copy(alpha = 0.03f), Offset(region.rect.left + 8f, region.rect.top + 8f), Size(region.rect.width - 16f, region.rect.height - 16f), CornerRadius(40f))
                    drawRoundRect(SpaceTheme.accent.copy(alpha = 0.25f), Offset(region.rect.left + 8f, region.rect.top + 8f), Size(region.rect.width - 16f, region.rect.height - 16f), CornerRadius(40f), style = Stroke(1.5f / s))
                }
            }
            val visible = camera.visibleWorld(120f)
            val lod = s < 0.40f
            data.layout.constellations.forEach { c ->
                val hb = c.hitBox
                if (hb.right < visible.left || hb.left > visible.right || hb.bottom < visible.top || hb.top > visible.bottom) return@forEach
                drawConstellation(data, c, albumColors, ui, lod, s, covers, titlePaint)
            }
        }
    }
}

private fun DrawScope.drawConstellation(
    data: SkyData,
    c: SkyConstellation,
    albumColors: Map<String, Color>,
    ui: SkyUiState,
    lod: Boolean,
    s: Float,
    covers: Map<String, androidx.compose.ui.graphics.ImageBitmap>,
    titlePaint: android.graphics.Paint
) {
    val coverAlpha = skyCoverAlpha(s)
    val selected = ui.outlineArtistId == c.artistId
    // Lines newest → oldest, stopping d/2 + 7 short of each star.
    val lineColor = if (selected) SpaceTheme.lineSelected.copy(alpha = 0.75f) else SpaceTheme.lineFaint
    for ((ia, ib) in c.edges) {
        val a = c.stars[ia]; val b = c.stars[ib]
        val dx = b.x - a.x; val dy = b.y - a.y
        val len = kotlin.math.hypot(dx, dy)
        val ga = maxOf(a.diameter / 2f, coverAlpha * skyCoverDiameter(c.albums[a.albumIndex].trackCount) / 2f) + 7f
        val gb = maxOf(b.diameter / 2f, coverAlpha * skyCoverDiameter(c.albums[b.albumIndex].trackCount) / 2f) + 7f
        if (len <= ga + gb) continue
        val ux = dx / len; val uy = dy / len
        drawLine(lineColor, Offset(a.x + ux * ga, a.y + uy * ga), Offset(b.x - ux * gb, b.y - uy * gb), strokeWidth = 1f)
    }
    if (selected) {
        val hb = c.hitBox
        drawRoundRect(SpaceTheme.accent.copy(alpha = 0.04f), Offset(hb.left, hb.top), Size(hb.width, hb.height), CornerRadius(28f))
        drawRoundRect(
            SpaceTheme.accent.copy(alpha = 0.75f), Offset(hb.left, hb.top), Size(hb.width, hb.height), CornerRadius(28f),
            style = Stroke(width = 2f / s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f / s, 5f / s)))
        )
    }

    c.stars.forEach { st ->
        val album = c.albums[st.albumIndex]
        if (album.key == ui.hiddenAlbumKey) return@forEach
        val opacity = when (ui.filter) {
            SkyFilter.ALL -> 1f
            SkyFilter.MOST_PLAYED -> data.playRankOpacity[album.key] ?: 0.35f
            SkyFilter.NEW -> if (data.isNew(album.key)) 1f else 0f
        }
        if (opacity <= 0f) return@forEach
        val primary = albumColors[album.key] ?: SpaceTheme.textLabel
        val star = AlbumColors(primary).star
        val d = st.diameter
        val center = Offset(st.x, st.y)
        if (!lod) {
            // Halo
            drawCircle(
                Brush.radialGradient(
                    0f to star.copy(alpha = 0.40f * opacity),
                    0.45f to star.copy(alpha = 0.10f * opacity),
                    0.70f to Color.Transparent,
                    1f to Color.Transparent,
                    center = center, radius = 1.8f * d
                ),
                radius = 1.8f * d, center = center
            )
            // Flare spikes for long albums
            if (album.trackCount >= 14) {
                val half = 1.7f * d
                val spike = Brush.linearGradient(
                    listOf(Color.Transparent, star.copy(alpha = 0.73f * 0.8f * opacity), Color.Transparent),
                    start = Offset(st.x - half, st.y), end = Offset(st.x + half, st.y)
                )
                drawLine(spike, Offset(st.x - half, st.y), Offset(st.x + half, st.y), strokeWidth = 1f)
                val spikeV = Brush.linearGradient(
                    listOf(Color.Transparent, star.copy(alpha = 0.73f * 0.8f * opacity), Color.Transparent),
                    start = Offset(st.x, st.y - half), end = Offset(st.x, st.y + half)
                )
                drawLine(spikeV, Offset(st.x, st.y - half), Offset(st.x, st.y + half), strokeWidth = 1f)
            }
            // New ring
            if (data.isNew(album.key)) {
                drawCircle(star.copy(alpha = 0.75f * opacity), radius = (d + 14f) / 2f, center = center, style = Stroke(1.5f))
            }
            // Outer glow
            drawCircle(
                Brush.radialGradient(
                    0f to star.copy(alpha = 0.55f * opacity), 1f to Color.Transparent,
                    center = center, radius = d
                ),
                radius = d, center = center
            )
        }
        // Core (fades out as the cover takes its place)
        val coreAlpha = opacity * (1f - coverAlpha)
        if (coreAlpha > 0f) drawCircle(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = coreAlpha),
                0.35f to Color.White.copy(alpha = coreAlpha),
                0.80f to star.copy(alpha = coreAlpha),
                1f to star.copy(alpha = 0.5f * coreAlpha),
                center = center, radius = d / 2f
            ),
            radius = d / 2f, center = center
        )
        // Zoomed in: the star grows into its round album cover, then its title appears.
        if (coverAlpha > 0f) {
            val a = coverAlpha * opacity
            val cd = skyCoverDiameter(album.trackCount) * (0.6f + 0.4f * coverAlpha)
            val r = cd / 2f
            drawCircle(star.copy(alpha = 0.35f * a), r + 4f, center)
            val img = covers[album.key]
            val clip = androidx.compose.ui.graphics.Path().apply { addOval(Rect(center, r)) }
            clipPath(clip) {
                drawCircle(primary.copy(alpha = 0.7f * a), r, center)
                if (img != null) {
                    withTransform({
                        translate(center.x - r, center.y - r)
                        scale(cd / img.width, cd / img.height, pivot = Offset.Zero)
                    }) {
                        drawImage(img, Offset.Zero, alpha = a)
                    }
                }
            }
            drawCircle(Color.White.copy(alpha = 0.25f * a), r, center, style = Stroke(1.2f / s))
            val titleAlpha = ((s - 1.3f) / 0.3f).coerceIn(0f, 1f) * opacity
            if (titleAlpha > 0f) {
                val title = data.albumsByKey[album.key]?.title ?: album.title
                titlePaint.textSize = 11f / s // 11 dp on screen
                titlePaint.color = android.graphics.Color.argb((titleAlpha * 235).toInt(), 236, 236, 239)
                drawContext.canvas.nativeCanvas.drawText(
                    if (title.length > 20) title.take(19) + "…" else title,
                    center.x, center.y + r + 13f / s, titlePaint
                )
            }
        }
    }
}

// =============================================================================================
// Name tags
// =============================================================================================

@Composable
private fun NameTags(
    data: SkyData,
    albumColors: Map<String, Color>,
    camera: SkyCamera,
    ui: SkyUiState,
    interactive: Boolean,
    tagBounds: MutableMap<String, Rect>,
    onOpenArtist: (SkyConstellation) -> Unit
) {
    val density = LocalDensity.current
    // Precompute the non-overlapping set of artist labels in world space ONCE per library.
    // Because this never depends on pan, zoom, or viewport edges, every artist's name stays
    // statically pinned to its single world anchor and never jumps or pops into different locations.
    val staticConstellations = remember(data) {
        val priority = data.layout.constellations.sortedWith(
            compareByDescending<SkyConstellation> { data.artistPlays[it.artistId] ?: 0 }
                .thenByDescending { it.albums.size }
                .thenBy { skySortKey(it.name) }
        )
        val occ = Occupancy()
        val kept = ArrayList<SkyConstellation>(priority.size)
        priority.forEach { c ->
            if (occ.labelFree(c.labelBox)) {
                occ.addLabel(c.labelBox)
                kept += c
            }
        }
        kept
    }

    // Pure viewport culling for rendering performance — never affects any tag's position or neighbor visibility.
    val visibleTagIds by remember(data, staticConstellations) {
        derivedStateOf {
            if (camera.viewport == Rect.Zero) return@derivedStateOf emptyList<String>()
            val searching = ui.query.isNotBlank()
            val source = if (searching) {
                val matched = ui.matches.mapTo(HashSet()) { it.artistId }
                data.layout.constellations.filter { it.artistId in matched }
            } else {
                staticConstellations
            }
            val visible = camera.visibleWorld(marginDp = 80f)
            source.mapNotNull { c ->
                val lb = c.labelBox
                if (lb.right < visible.left || lb.left > visible.right || lb.bottom < visible.top || lb.top > visible.bottom) {
                    null
                } else {
                    c.artistId
                }
            }
        }
    }

    visibleTagIds.forEach { id ->
        val c = data.constellationById[id] ?: return@forEach
        androidx.compose.runtime.key(id) {
            DisposableEffect(id) { onDispose { tagBounds.remove(id) } }
            val highlighted = ui.outlineArtistId == id || (ui.query.isNotBlank() && ui.matches.any { it.artistId == id })
            val dotColor = AlbumColors(albumColors[data.newestAlbumKey(c)] ?: SpaceTheme.textLabel).star
            val artist = data.artistsById[id]
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        layout(p.width, p.height) {
                            val pos = camera.toScreen(c.anchorX, c.anchorY)
                            val ppu = camera.pxPerUnit
                            // Keep each pill strictly inside its permanently reserved world labelBox:
                            // full 1x size at default and zoomed-in views, scaling smoothly with the sky
                            // when zoomed out so no artist name can ever cover another artist's name.
                            val pillW = p.width.toFloat().coerceAtLeast(1f)
                            val pillH = (26f * density.density).coerceAtLeast(1f)
                            val availW = ((c.labelBox.width - 4f) * ppu).coerceAtLeast(1f)
                            val availH = ((c.labelBox.height - 4f) * ppu).coerceAtLeast(1f)
                            val tagScale = minOf(1f, availW / pillW, availH / pillH).coerceAtLeast(0.15f)

                            val x = (pos.x - p.width / 2f).toInt()
                            val y = (pos.y - p.height / 2f).toInt()
                            val halfW = (pillW * tagScale) / 2f
                            val halfH = (p.height * tagScale) / 2f
                            if (pos.y >= camera.viewport.top - halfH && pos.y <= camera.viewport.bottom + halfH) {
                                tagBounds[id] = Rect(pos.x - halfW, pos.y - halfH, pos.x + halfW, pos.y + halfH)
                            } else {
                                tagBounds.remove(id)
                            }
                            p.placeWithLayer(x, y) {
                                scaleX = tagScale
                                scaleY = tagScale
                            }
                        }
                    }
                    // No pointer handler here on purpose: touches fall through to the sky (see tagBounds).
                    .semantics {
                        contentDescription = "${c.name}, constellation, ${c.albums.size} albums, ${data.artistPlays[id] ?: 0} plays"
                        role = Role.Button
                        if (interactive) onClick(label = "Open") { onOpenArtist(c); true }
                    }
                    .padding(vertical = 9.dp)
            ) {
                Row(
                    Modifier
                        .height(26.dp)
                        .widthIn(max = SpaceConstants.MAX_TAG_WIDTH_DP.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(SpaceTheme.tagFill)
                        .border(1.dp, if (highlighted) SpaceTheme.accent.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(13.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .drawBehind {
                                drawCircle(Brush.radialGradient(listOf(dotColor.copy(alpha = 0.6f), Color.Transparent), radius = size.minDimension * 1.3f), radius = size.minDimension * 1.3f)
                                drawCircle(dotColor)
                            }
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = artist?.name ?: c.name,
                        style = SpaceTheme.nameTag,
                        color = if (highlighted) SpaceTheme.accentSoft else SpaceTheme.textBody,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

// =============================================================================================
// Header, chips and search
// =============================================================================================

@Composable
private fun SkyHeader(
    data: SkyData,
    ui: SkyUiState,
    isWide: Boolean,
    favoritesOnly: Boolean,
    onSetFavoritesOnly: (Boolean) -> Unit,
    onShuffleAll: () -> Unit,
    onSearchChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onPickSuggestion: (SkyConstellation) -> Unit,
    onOpenArtist: (SkyConstellation) -> Unit
) {
    val focus = remember { FocusRequester() }
    val hPad = if (isWide) SunRootHeaderHorizontalPadding else 16.dp
    val topPad = if (isWide) SunRootHeaderTopPadding else 20.dp
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.94f),
                        0.65f to Color.Black.copy(alpha = 0.80f),
                        1f to Color.Transparent
                    )
                )
                // The header owns its area: taps here never reach stars hidden under it.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = hPad, end = hPad, top = topPad, bottom = 28.dp)
        ) {
            Row(
                modifier = if (isWide) Modifier.fillMaxWidth().height(SunRootHeaderHeight) else Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isWide) Arrangement.spacedBy(SunRootHeaderGap) else Arrangement.Start
            ) {
                if (ui.searchOpen && !isWide) {
                    SearchField(ui.query, onSearchChange, onCloseSearch, focus, Modifier.weight(1f))
                } else if (isWide) {
                    // Equal room either side, so the tab bar sits in the exact centre of the screen
                    // The sort button sits beside the title, leaving the right side to Shuffle and a roomy search
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            Text("Library", style = SpaceTheme.screenTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${data.layout.constellations.size} artists · ${if (favoritesOnly) "favorites" else "A to Z across the sky"}",
                                style = SpaceTheme.meta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        SkyFilterButton(favoritesOnly, onSetFavoritesOnly)
                    }
                    HeaderTabPillSlot()
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                    ) {
                        ShuffleAllButton(onShuffleAll)
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .widthIn(max = 290.dp)
                        ) {
                            SearchField(ui.query, onSearchChange, { onSearchChange("") }, focus, Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            Text("Library", style = SpaceTheme.screenTitle)
                            Text(
                                "${data.layout.constellations.size} artists · ${if (favoritesOnly) "favorites" else "A to Z across the sky"}",
                                style = SpaceTheme.meta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        SkyFilterButton(favoritesOnly, onSetFavoritesOnly)
                    }
                    Spacer(Modifier.width(10.dp))
                    ShuffleAllButton(onShuffleAll)
                    Spacer(Modifier.width(10.dp))
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(SpaceTheme.surfaceRaised)
                            .border(1.dp, SpaceTheme.border, CircleShape)
                            .clickable(onClickLabel = "Search artists") { ui.searchOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = SpaceTheme.textBody, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
        // No suggestion list under the search: the matching constellations light up in the sky and the
        // camera flies to them, so a list would only cover the view. Only "nothing matches" gets a note.
        if (ui.query.isNotBlank() && ui.status == NO_ARTIST_FOUND) {
            Text(
                NO_ARTIST_FOUND,
                style = SpaceTheme.body14,
                color = SpaceTheme.accentSoft,
                modifier = Modifier
                    .padding(horizontal = hPad)
                    .then(if (isWide) Modifier.align(Alignment.End) else Modifier)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SpaceTheme.glass)
                    .border(1.dp, SpaceTheme.glassBorder, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }
            )
        }
    }
    LaunchedEffect(ui.searchOpen) {
        if (ui.searchOpen && !isWide) runCatching { focus.requestFocus() }
    }
}

/** Which songs the sky shows: all of them, or only favorites (and the albums and artists that have them). */
@Composable
private fun SkyFilterButton(favoritesOnly: Boolean, onSet: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (favoritesOnly) SpaceTheme.accent.copy(alpha = 0.16f) else SpaceTheme.surfaceRaised)
                .border(1.dp, if (favoritesOnly) SpaceTheme.accent.copy(alpha = 0.7f) else SpaceTheme.border, CircleShape)
                .clickable(onClickLabel = "Choose which songs the sky shows") { open = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (favoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FilterList,
                contentDescription = if (favoritesOnly) "Showing favorites" else "Showing all songs",
                tint = if (favoritesOnly) SpaceTheme.accent else SpaceTheme.textBody,
                modifier = Modifier.size(21.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = SpaceTheme.surfaceCard) {
            Text("Show", style = SpaceTheme.caption, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            listOf(false to "All songs", true to "Favorites").forEach { (fav, label) ->
                DropdownMenuItem(
                    text = { Text(label, style = SpaceTheme.body14, color = if (fav == favoritesOnly) SpaceTheme.accentSoft else SpaceTheme.textBody) },
                    leadingIcon = {
                        Icon(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FilterList,
                            contentDescription = null,
                            tint = if (fav == favoritesOnly) SpaceTheme.accent else SpaceTheme.textLabel,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = {
                        if (fav == favoritesOnly) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = SpaceTheme.accent, modifier = Modifier.size(18.dp))
                    },
                    onClick = { open = false; if (fav != favoritesOnly) onSet(fav) }
                )
            }
        }
    }
}

/** Shuffles every song in the library (the same as the Shelf's Shuffle All). */
@Composable
private fun ShuffleAllButton(onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(SpaceTheme.surfaceRaised)
            .border(1.dp, SpaceTheme.border, CircleShape)
            .clickable(onClickLabel = "Shuffle all songs", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SpaceGlyph(SpaceIcon.SHUFFLE, SpaceTheme.textBody, Modifier.size(22.dp), contentDescription = "Shuffle all songs")
    }
}

@Composable
private fun SearchField(
    query: String,
    onChange: (String) -> Unit,
    onClose: () -> Unit,
    focus: FocusRequester,
    modifier: Modifier
) {
    // The whole pill is the text field (icon and placeholder are its decoration), so a tap anywhere on it
    // focuses it and brings up the keyboard; only the close button keeps its own tap.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // "Fly to an artist" only prompts a fresh search: shown while the field is active and nothing has been
    // typed yet. Once something was typed and deleted, the field stays empty until you start a new search.
    var focused by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(false) }
    if (query.isNotEmpty()) typed = true
    BasicTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        textStyle = SpaceTheme.body14,
        cursorBrush = SolidColor(SpaceTheme.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = modifier
            .height(44.dp)
            .focusRequester(focus)
            .onFocusChanged { f ->
                if (f.isFocused && !focused) typed = query.isNotEmpty()
                focused = f.isFocused
            },
        decorationBox = { innerTextField ->
            Row(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(22.dp))
                    .background(SpaceTheme.glass)
                    .border(1.dp, SpaceTheme.glassBorder, RoundedCornerShape(22.dp))
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = SpaceTheme.textMuted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty() && focused && !typed) Text("Fly to an artist", style = SpaceTheme.body14, color = SpaceTheme.textFaint, maxLines = 1)
                    innerTextField()
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Close search") {
                        // Leave the field: no cursor, keyboard down, then clear / close
                        focusManager.clearFocus(force = true)
                        keyboard?.hide()
                        onClose()
                    },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = SpaceTheme.textMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    )
}

// =============================================================================================
// A–Z rail and minimap
// =============================================================================================

@Composable
private fun AzRail(
    letters: List<Char>,
    active: Char?,
    modifier: Modifier,
    onLetter: (Char, Boolean) -> Unit
) {
    if (letters.isEmpty()) return
    var lastDrag by remember { mutableStateOf<Char?>(null) }
    var railHeight by remember { mutableStateOf(1) }
    fun letterAt(y: Float): Char = letters[((y / railHeight) * letters.size).toInt().coerceIn(0, letters.lastIndex)]
    Column(
        modifier
            .width(22.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Color(10, 10, 14).copy(alpha = 0.45f))
            .padding(vertical = 6.dp)
            .layout { m, c ->
                val p = m.measure(c)
                railHeight = p.height.coerceAtLeast(1)
                layout(p.width, p.height) { p.place(0, 0) }
            }
            .pointerInput(letters) {
                detectTapGestures { onLetter(letterAt(it.y), false) }
            }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { lastDrag = null },
                    onDragEnd = { lastDrag = null }
                ) { change, _ ->
                    val l = letterAt(change.position.y)
                    if (l != lastDrag) {
                        lastDrag = l
                        onLetter(l, true)
                    }
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        letters.forEach { l ->
            val sel = l == active
            Box(
                Modifier
                    .size(width = 22.dp, height = 18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (sel) SpaceTheme.accent else Color.Transparent)
                    .semantics { contentDescription = "Fly to $l" },
                contentAlignment = Alignment.Center
            ) {
                Text(l.toString(), style = SpaceTheme.railLetter, color = if (sel) SpaceTheme.onAccent else SpaceTheme.textLabel)
            }
        }
    }
}

@Composable
private fun Minimap(data: SkyData, camera: SkyCamera) {
    Canvas(
        Modifier
            .size(72.dp, 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(SpaceTheme.glass)
            .border(1.dp, SpaceTheme.glassBorder, RoundedCornerShape(10.dp))
    ) {
        val sx = size.width / data.layout.worldWidth
        val sy = size.height / data.layout.worldHeight
        data.layout.constellations.forEach { c ->
            drawCircle(Color.White.copy(alpha = 0.35f), radius = 0.8f, center = Offset(c.anchorX * sx, c.anchorY * sy))
        }
        if (camera.viewport != Rect.Zero) {
            val tl = camera.toWorld(Offset(camera.viewport.left, camera.viewport.top))
            val br = camera.toWorld(Offset(camera.viewport.right, camera.viewport.bottom))
            drawRect(
                SpaceTheme.accent,
                topLeft = Offset(tl.x * sx, tl.y * sy),
                size = Size((br.x - tl.x) * sx, (br.y - tl.y) * sy),
                style = Stroke(1.5.dp.toPx())
            )
        }
    }
}

@Composable
internal fun AlbumQuickMenu(
    album: AlbumGroup,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onPlayNext: () -> Unit,
    onQueue: () -> Unit,
    onOpenPage: () -> Unit
) {
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        containerColor = SpaceTheme.surfaceCard
    ) {
        Text(album.title, style = SpaceTheme.body14, color = SpaceTheme.accentSoft, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        listOf(
            "Play" to onPlay,
            "Shuffle" to onShuffle,
            "Play next" to onPlayNext,
            "Add to queue" to onQueue,
            "Go to album page" to onOpenPage
        ).forEach { (label, action) ->
            DropdownMenuItem(
                text = { Text(label, style = SpaceTheme.body14) },
                onClick = { onDismiss(); action() }
            )
        }
    }
}
