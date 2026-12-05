package com.sunmusic.app.ui.constellation

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.rememberArtworkBitmap
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// =============================================================================================
// Geometry (pure)
// =============================================================================================

/** Where the sun sits and how big the orbit box is, in dp. */
internal data class AlbumGeometry(
    val sunX: Float,
    val sunY: Float,
    val sunDiameter: Float,
    val halfW: Float,
    val halfH: Float,
    val horizontalOrbits: Boolean,
    val bottomY: Float,
    val topY: Float = 150f,
    /** Song list column (dp); width 0 when the song names sit on the planets instead. */
    val listLeft: Float = 0f,
    val listWidth: Float = 0f
)

internal fun albumGeometry(widthDp: Float, heightDp: Float, bottomPadDp: Float, expanded: Boolean, sideList: Boolean = false): AlbumGeometry {
    val top = 150f
    val bottom = (heightDp - bottomPadDp - 108f).coerceAtLeast(top + 160f)
    val sunD = if (expanded) (if (widthDp / heightDp > 1.15f) 70f else 66f) else 56f
    val halfH = ((bottom - top) / 2f - 10f).coerceAtLeast(60f).let { if (expanded) min(it, 282f) else it }
    if (sideList) {
        return if (expanded) {
            // Unfolded: the list is a panel on the right, the system keeps the rest.
            val listW = 300f
            val listLeft = widthDp - listW - 16f
            val cx = listLeft / 2f
            AlbumGeometry(cx, (top + bottom) / 2f, sunD, min(cx - 30f, 370f), halfH, true, bottom, top, listLeft, listW)
        } else {
            // Phone: the list runs down the left; the vertical ovals fit the narrower right side.
            val listW = min(170f, widthDp * 0.42f)
            val left = 12f + listW
            val cx = left + (widthDp - left) / 2f
            AlbumGeometry(cx, (top + bottom) / 2f, sunD, (widthDp - left) / 2f - 8f, halfH, false, bottom, top, 12f, listW)
        }
    }
    val halfW = if (expanded) min(widthDp / 2f - 40f, 370f) else min(widthDp / 2f - 17f, 200f)
    return AlbumGeometry(widthDp / 2f, (top + bottom) / 2f, sunD, halfW, halfH, expanded, bottom)
}

/** One song's orbit, in dp after fitting (guide §7 "Orbits"). */
internal data class Orbit(
    val a: Float,
    val e: Float,
    val tilt: Float,
    val offset: Float,
    val phi0: Float,
    val periodS: Float
)

private val SHAPE_RATIOS = floatArrayOf(1f, 1f, 0.68f, 0.74f, 1f, 0.60f, 0.66f, 0.56f, 0.64f, 0.52f, 0.60f, 0.54f, 0.58f, 0.50f)

internal fun computeOrbits(n: Int, seedKey: String, horizontal: Boolean, halfW: Float, halfH: Float, planetMargin: Float): List<Orbit> {
    if (n <= 0) return emptyList()
    val rng = Random(stableSeed(seedKey))
    data class Raw(val a: Float, val e: Float, val tilt: Float, val off: Float, val phi0: Float, val period: Float)
    val raw = (0 until n).map { k ->
        val a = 1.35f + 1.55f * (if (n > 1) k.toFloat() / (n - 1) else 0f)
        val e = SHAPE_RATIOS[k % SHAPE_RATIOS.size]
        val base = if (horizontal) 0f else 90f
        val tiltDeg = if (e >= 1f) 0f else base + (rng.nextFloat() * 2f - 1f) * 16f
        val sign = if (rng.nextBoolean()) 1f else -1f
        val off = if (e >= 1f) 0f else 0.45f * a * sqrt(1f - e * e) * sign
        val phi0 = (((k * 137.5f + 20f) % 360f) / 180f * PI).toFloat()
        Raw(a, e, (tiltDeg / 180f * PI).toFloat(), off, phi0, 34f * a.pow(1.5f))
    }
    // Fit every outline in the box.
    var maxX = 0.01f
    var maxY = 0.01f
    raw.forEach { o ->
        for (i in 0 until 72) {
            val phi = i / 72f * 2f * PI.toFloat()
            val x = o.off + o.a * cos(phi)
            val y = o.a * o.e * sin(phi)
            val rx = x * cos(o.tilt) - y * sin(o.tilt)
            val ry = x * sin(o.tilt) + y * cos(o.tilt)
            maxX = max(maxX, abs(rx)); maxY = max(maxY, abs(ry))
        }
    }
    val scale = min((halfW - planetMargin) / maxX, (halfH - planetMargin) / maxY).coerceAtLeast(1f)
    return raw.map { Orbit(it.a * scale, it.e, it.tilt, it.off * scale, it.phi0, it.period) }
}

internal fun planetPos(cx: Float, cy: Float, o: Orbit, phi: Float): Offset {
    val x = o.offset + o.a * cos(phi)
    val y = o.a * o.e * sin(phi)
    return Offset(cx + x * cos(o.tilt) - y * sin(o.tilt), cy + x * sin(o.tilt) + y * cos(o.tilt))
}

private enum class PlanetLook(val color: Color) {
    MERCURY(Color(0xFF9A9AA0)), VENUS(Color(0xFFE2C48A)), EARTH(Color(0xFF3D6FB0)), MARS(Color(0xFFB85A35)),
    JUPITER(Color(0xFFC9A27A)), SATURN(Color(0xFFD8C290)), URANUS(Color(0xFF9FD3DC)), NEPTUNE(Color(0xFF4766D0)), MOON(Color(0xFF8E8475))
}

private val LOOK_BY_RANK = listOf(
    PlanetLook.JUPITER, PlanetLook.SATURN, PlanetLook.NEPTUNE, PlanetLook.URANUS, PlanetLook.EARTH, PlanetLook.VENUS, PlanetLook.EARTH,
    PlanetLook.MARS, PlanetLook.VENUS, PlanetLook.MARS, PlanetLook.MERCURY, PlanetLook.MOON, PlanetLook.MERCURY, PlanetLook.MOON
)

private data class Planet(
    /** The song the planet stands for (the original when the album also has other versions). */
    val track: Track,
    /** Album index of [track]. */
    val index: Int,
    val orbit: Orbit,
    val size: Float,
    val color: Color,
    val liked: Boolean,
    /** A ring: the song features another artist. */
    val featuring: Boolean,
    /** Other versions of the song (live, acoustic, remix…), on this album first, then elsewhere: the moons. */
    val versions: List<Track>
) {
    val moons: Int get() = versions.size.coerceAtMost(3)
    val allTracks: List<Track> get() = listOf(track) + versions
}

private fun planetSize(durationMs: Long, expanded: Boolean): Float {
    val t = ((durationMs / 1000f - 150f) / (280f - 150f)).coerceIn(0f, 1f)
    return if (expanded) 8f + 12f * t else 7f + 9f * t
}

private val VERSION_MARKER = Regex(
    "\\b(live|acoustic|remix|mix|edit|demo|version|remaster(ed)?|instrumental|reprise|unplugged|session|radio|extended|alt(ernate)?)\\b",
    RegexOption.IGNORE_CASE
)

/** "Song (Live at X)" → "Live at X", "Song - Acoustic" → "Acoustic", plain titles → "Original". */
internal fun versionLabel(title: String): String {
    Regex("[(\\[](.*?)[)\\]]").findAll(title).lastOrNull()?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    Regex("\\s+-\\s+(.*)$").find(title)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    return "Original"
}

internal data class SongGroup(val primaryIndex: Int, val versions: List<Track>)

/**
 * Folds an album's songs so each song is one planet: other versions on the same album (same base title)
 * become its moons, and so do clearly-marked versions elsewhere in the artist's library ("Live", "Acoustic",
 * "Remix"…). The original — the title without a version marker — leads the group.
 */
internal fun groupVersions(tracks: List<Track>, artistTracks: List<Track>): List<SongGroup> {
    val byBase = LinkedHashMap<String, MutableList<Int>>()
    tracks.forEachIndexed { i, t -> byBase.getOrPut(versionBaseTitle(t.title)) { mutableListOf() } += i }
    val albumIds = tracks.map { it.id }.toSet()
    return byBase.map { (base, idx) ->
        val primary = idx.firstOrNull { versionBaseTitle(tracks[it].title) == tracks[it].title.lowercase().trim() } ?: idx.first()
        val inAlbum = idx.filter { it != primary }.map { tracks[it] }
        val primaryMarked = VERSION_MARKER.containsMatchIn(tracks[primary].title)
        val elsewhere = artistTracks.filter { t ->
            t.id !in albumIds && versionBaseTitle(t.title) == base &&
                (VERSION_MARKER.containsMatchIn(t.title) || primaryMarked)
        }.distinctBy { it.id }
        SongGroup(primary, inAlbum + elsewhere)
    }.sortedBy { it.primaryIndex }
}

/** Base title for spotting other versions: "Song (Live at X)" / "Song - Acoustic" → "song". */
internal fun versionBaseTitle(title: String): String =
    title.lowercase()
        .replace(Regex("\\s*[(\\[].*?[)\\]]"), "")
        .replace(Regex("\\s+-\\s+.*$"), "")
        .trim()

// =============================================================================================
// View
// =============================================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConstellationAlbumView(
    album: AlbumGroup,
    artistName: String,
    artworkCache: ArtworkCache,
    primary: Color,
    geometry: AlbumGeometry,
    expanded: Boolean,
    artistTracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    reducedMotion: Boolean,
    songNamesOnPlanets: Boolean,
    sunAlpha: () -> Float,
    orbitsP: () -> Float,
    orbitsAlpha: () -> Float,
    chromeAlpha: () -> Float,
    interactive: Boolean,
    onBack: () -> Unit,
    onSky: () -> Unit,
    onArtist: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onPlayOtherTrack: (Track) -> Unit,
    onPlayAlbum: (Boolean) -> Unit,
    onOpenAlbumPage: () -> Unit
) {
    val density = LocalDensity.current.density
    val colors = remember(primary) { AlbumColors(primary) }
    val cover = rememberArtworkBitmap(artworkCache, album.artworkKey)
    val tracks = album.tracks
    val ownerArtist = artistName
    val maxPlanet = if (expanded) 20f else 16f
    val groups = remember(album, artistTracks) { groupVersions(tracks, artistTracks) }
    val planets = remember(groups, geometry) {
        val orbits = computeOrbits(groups.size, album.key, geometry.horizontalOrbits, geometry.halfW, geometry.halfH, maxPlanet * 0.9f)
        val rank = groups.indices.sortedByDescending { tracks[groups[it].primaryIndex].durationMs }
        groups.mapIndexed { g, group ->
            val t = tracks[group.primaryIndex]
            val featuring = ArtistCredits.parseCredits(t.artist).size > 1 || !ArtistCredits.primaryArtist(t.artist).equals(ownerArtist, ignoreCase = true)
            val base = planetSize(t.durationMs, expanded)
            Planet(
                track = t,
                index = group.primaryIndex,
                orbit = orbits[g],
                size = if (featuring) max(base, 0.7f * maxPlanet) else base,
                color = LOOK_BY_RANK[rank.indexOf(g) % LOOK_BY_RANK.size].color,
                liked = t.favorite || group.versions.any { it.favorite },
                featuring = featuring,
                versions = group.versions
            )
        }
    }
    // For the full song list: how many other versions each song has.
    val versionCounts = remember(planets) {
        planets.flatMap { p -> p.allTracks.map { it.id to p.versions.size } }.toMap()
    }
    fun playVersion(t: Track) {
        val i = tracks.indexOfFirst { it.id == t.id }
        if (i >= 0) onPlayTrack(i) else onPlayOtherTrack(t)
    }

    // ---- Planet zoom: a song with other versions opens up so you can pick one ----
    var focused by remember { mutableStateOf<Planet?>(null) }
    var focusFrom by remember { mutableStateOf(Offset.Zero) }
    val focusT = remember { Animatable(0f) }
    val focusScope = androidx.compose.runtime.rememberCoroutineScope()
    fun openPlanet(p: Planet, at: Offset) {
        focused = p
        focusFrom = at
        focusScope.launch { focusT.animateTo(1f, tween(if (reducedMotion) 150 else 650, easing = SpaceTheme.sheetEasing)) }
    }
    fun closePlanet() {
        focusScope.launch {
            focusT.animateTo(0f, tween(if (reducedMotion) 150 else 450, easing = SpaceTheme.sheetEasing))
            focused = null
        }
    }
    androidx.activity.compose.BackHandler(enabled = focused != null) { closePlanet() }
    val playingThisAlbum = isPlaying && tracks.any { it.id == currentTrackId }
    val animate = !reducedMotion

    // Shared clocks, read only in the draw phase so motion never recomposes.
    var sunTime by remember { mutableFloatStateOf(0f) }
    var orbitTime by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val heldNow by rememberUpdatedState(held)
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var last = withFrameNanos { it }
        var frame = 0
        while (isActive) {
            withFrameNanos { now ->
                val dt = (now - last) / 1e9f
                last = now
                frame++
                // Corona effects at 30 fps; orbits at full rate.
                if (frame % 2 == 0) sunTime += dt * 2f
                if (!heldNow) orbitTime += dt
            }
        }
    }
    val discAngle = remember { Animatable(200f) }
    var wasSpinning by remember { mutableStateOf(false) }
    LaunchedEffect(playingThisAlbum, animate) {
        if (playingThisAlbum && animate) {
            wasSpinning = true
            while (isActive) discAngle.animateTo(discAngle.value + 360f, tween(SpaceConstants.DISC_SPIN_MS, easing = LinearEasing))
        } else if (animate && wasSpinning) {
            // Ease to a stop instead of snapping; resumes from this angle.
            wasSpinning = false
            discAngle.animateTo(discAngle.value + 40f, tween(600, easing = LinearOutSlowInEasing))
        }
    }

    var showList by remember { mutableStateOf(false) }
    val namePaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            color = android.graphics.Color.argb(210, 236, 236, 239)
        }
    }
    val labelPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            color = android.graphics.Color.rgb(255, 230, 194)
        }
    }

    fun positions(): List<Offset> = planets.map { p ->
        val phi = p.orbit.phi0 + 2f * PI.toFloat() * orbitTime / p.orbit.periodS
        planetPos(geometry.sunX, geometry.sunY, p.orbit, phi)
    }

    /** A planet was chosen (tap or list): versions → zoom into it; otherwise just play it. */
    fun selectPlanet(i: Int) {
        val p = planets[i]
        if (p.versions.isEmpty()) onPlayTrack(p.index) else openPlanet(p, positions()[i])
    }

    Box(Modifier.fillMaxSize()) {
        // ---- Sun ----
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = sunAlpha() * (1f - 0.85f * focusT.value) }) {
            val c = Offset(geometry.sunX * density, geometry.sunY * density)
            drawSun(c, geometry.sunDiameter * density, colors, cover, sunTime, discAngle.value, active = playingThisAlbum && animate)
        }

        // ---- Orbits and planets ----
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = orbitsAlpha()
                    val sc = 0.05f + 0.95f * orbitsP()
                    scaleX = sc; scaleY = sc
                    transformOrigin = TransformOrigin(geometry.sunX * density / size.width, geometry.sunY * density / size.height)
                }
                // Zooming into a planet: the system swells around it and fades behind the planet view.
                .graphicsLayer {
                    val f = focusT.value
                    if (f > 0f) {
                        transformOrigin = TransformOrigin(focusFrom.x * density / size.width, focusFrom.y * density / size.height)
                        val sc = 1f + 2.5f * f
                        scaleX = sc; scaleY = sc
                        alpha = 1f - f
                    }
                }
                .pointerInput(interactive) {
                    if (!interactive) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        held = true
                        waitForUpOrCancellation()
                        held = false
                    }
                }
                .pointerInput(interactive, planets, focused) {
                    if (!interactive || focused != null) return@pointerInput
                    detectTapGestures { tap ->
                        val pos = positions()
                        val hit = pos.withIndex().minByOrNull { (_, p) -> hypot(p.x * density - tap.x, p.y * density - tap.y) }
                        if (hit != null && hypot(hit.value.x * density - tap.x, hit.value.y * density - tap.y) < 22f * density) {
                            selectPlanet(hit.index)
                        }
                    }
                }
                .semantics { contentDescription = "Solar system of ${album.title}: ${tracks.size} songs. Use the list button to see them as a list" }
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = geometry.sunX * density
                val cy = geometry.sunY * density
                // Orbit paths
                planets.forEach { p ->
                    val path = Path()
                    for (i in 0..96) {
                        val phi = i / 96f * 2f * PI.toFloat()
                        val pt = planetPos(cx, cy, p.orbit.copy(a = p.orbit.a * density, offset = p.orbit.offset * density), phi)
                        if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    path.close()
                    drawPath(path, SpaceTheme.orbitLine, style = Stroke(1.5f * density))
                }
                val pos = positions()
                planets.forEachIndexed { i, p ->
                    val at = Offset(pos[i].x * density, pos[i].y * density)
                    val playingHere = p.allTracks.any { it.id == currentTrackId }
                    drawPlanet(at, p, density, orbitTime, playingHere)
                    if (playingHere || songNamesOnPlanets) {
                        val playingTitle = p.allTracks.firstOrNull { it.id == currentTrackId }?.title ?: p.track.title
                        val title = playingTitle.let { if (!playingHere && it.length > 22) it.take(21) + "…" else it }
                        drawIntoCanvas {
                            it.nativeCanvas.drawText(title, at.x, at.y + (p.size / 2f + if (playingHere) 23f else 12f) * density, if (playingHere) labelPaint else namePaint)
                        }
                    }
                }
            }
        }

        // ---- Chrome ----
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = chromeAlpha() * (1f - focusT.value) }) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to $artistName", interactive, keyPress = true, onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Breadcrumb(listOf("Sky" to onSky, artistName to onArtist, album.title to null), interactive, Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    album.title,
                    style = SpaceTheme.screenTitle.copy(fontSize = if (expanded) 32.sp else 28.sp),
                    textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    listOfNotNull(album.year?.toString(), "${tracks.size} songs", ArtistCredits.formatTotalMinutes(album.totalDurationMs)).joinToString(" · "),
                    style = SpaceTheme.meta,
                    textAlign = if (expanded) TextAlign.Start else TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!songNamesOnPlanets && geometry.listWidth > 0f) {
                SongSideList(
                    planets = planets,
                    currentTrackId = currentTrackId,
                    interactive = interactive && focused == null,
                    onSelect = ::selectPlanet,
                    modifier = Modifier
                        .padding(start = geometry.listLeft.dp, top = geometry.topY.dp)
                        .width(geometry.listWidth.dp)
                        .height((geometry.bottomY - geometry.topY).dp)
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = (geometry.bottomY + 6f).dp, start = 16.dp, end = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Legend()
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PillButton("Play album", Icons.Rounded.PlayArrow, primary = true, enabled = interactive) { onPlayAlbum(false) }
                    PillButton("Shuffle", Icons.Rounded.Shuffle, primary = false, enabled = interactive) { onPlayAlbum(true) }
                    RoundIconButton(Icons.AutoMirrored.Rounded.QueueMusic, "Show all ${tracks.size} songs as a list", interactive, onClick = { showList = true })
                    RoundIconButton(Icons.Rounded.Album, "Album page", interactive, onOpenAlbumPage)
                }
            }
        }

        focused?.let { p ->
            PlanetVersionsView(
                planet = p,
                albumTitle = album.title,
                albumByTrackId = remember(album) { tracks.associate { it.id to album.title } },
                from = focusFrom,
                progress = { focusT.value },
                time = { orbitTime },
                currentTrackId = currentTrackId,
                geometry = geometry,
                onBack = ::closePlanet,
                onPlay = ::playVersion
            )
        }
    }

    if (showList) {
        ModalBottomSheet(
            onDismissRequest = { showList = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false),
            containerColor = SpaceTheme.surfaceCard,
            contentColor = SpaceTheme.textBody
        ) {
            Text(album.title, style = SpaceTheme.body15, modifier = Modifier.padding(horizontal = 20.dp))
            Text("${tracks.size} songs", style = SpaceTheme.meta12, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
                itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                    val playing = t.id == currentTrackId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (playing) SpaceTheme.surfaceSelected else Color.Transparent)
                            .clickable { onPlayTrack(i); showList = false }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${i + 1}", style = SpaceTheme.meta12, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = SpaceTheme.body14, color = if (playing) SpaceTheme.accentSoft else SpaceTheme.textBody, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val extras = listOfNotNull(
                                if (t.favorite) "Liked" else null,
                                t.artist.takeIf { !it.equals(artistName, ignoreCase = true) }?.let { "feat. ${ArtistCredits.parseCredits(it).filterNot { n -> n.equals(artistName, true) }.joinToString(", ")}" },
                                versionCounts[t.id]?.takeIf { it > 0 }?.let { "$it other version${if (it == 1) "" else "s"}" }
                            )
                            if (extras.isNotEmpty()) Text(extras.joinToString(" · "), style = SpaceTheme.meta12, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (t.favorite) Icon(Icons.Rounded.Favorite, contentDescription = null, tint = SpaceTheme.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(ArtistCredits.formatDuration(t.durationMs), style = SpaceTheme.meta12)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** The album's songs beside the solar system; each row's dot matches its planet. */
@Composable
private fun SongSideList(
    planets: List<Planet>,
    currentTrackId: String?,
    interactive: Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val playingIndex = planets.indexOfFirst { p -> p.allTracks.any { it.id == currentTrackId } }
    LaunchedEffect(playingIndex) {
        if (playingIndex >= 0) listState.animateScrollToItem((playingIndex - 2).coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SpaceTheme.glass)
            .padding(vertical = 6.dp)
    ) {
        itemsIndexed(planets, key = { _, p -> p.track.id }) { i, p ->
            val playing = p.allTracks.any { it.id == currentTrackId }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (playing) SpaceTheme.surfaceSelected else Color.Transparent)
                    .clickable(enabled = interactive) { onSelect(i) }
                    .padding(horizontal = 8.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(Modifier.size(10.dp)) {
                    drawCircle(p.color)
                    if (playing) drawCircle(SpaceTheme.accent, radius = size.minDimension / 2f + 2.dp.toPx(), style = Stroke(1.dp.toPx()))
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${p.index + 1}. ${p.track.title}",
                        style = SpaceTheme.body14.copy(fontSize = 13.sp),
                        color = if (playing) SpaceTheme.accentSoft else SpaceTheme.textBody,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        listOfNotNull(
                            ArtistCredits.formatDuration(p.track.durationMs),
                            if (p.liked) "Liked" else null,
                            if (p.featuring) "feat." else null,
                            if (p.versions.isNotEmpty()) "+${p.versions.size} version${if (p.versions.size == 1) "" else "s"}" else null
                        ).joinToString(" · "),
                        style = SpaceTheme.meta12.copy(fontSize = 11.sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem("Glow = liked") { c, r ->
            drawCircle(Brush.radialGradient(listOf(PlanetLook.EARTH.color.copy(alpha = 0.8f), Color.Transparent), center = c, radius = r * 2f), radius = r * 2f, center = c)
            drawCircle(PlanetLook.EARTH.color, r, c)
        }
        LegendItem("Ring = featuring") { c, r ->
            drawCircle(PlanetLook.SATURN.color, r, c)
            drawOval(Color(0xFFEFE3C2).copy(alpha = 0.8f), topLeft = Offset(c.x - r * 2.2f, c.y - r * 0.6f), size = Size(r * 4.4f, r * 1.2f), style = Stroke(1.2f))
        }
        LegendItem("Moons = versions") { c, r ->
            drawCircle(PlanetLook.MARS.color, r, c)
            drawCircle(Color(0xFFB0B0B6), r * 0.45f, Offset(c.x + r * 1.9f, c.y - r * 0.9f))
        }
    }
}

@Composable
private fun LegendItem(label: String, icon: DrawScope.(Offset, Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp)) { icon(center, size.minDimension * 0.22f) }
        Spacer(Modifier.width(4.dp))
        Text(label, style = SpaceTheme.meta12)
    }
}

// =============================================================================================
// Drawing
// =============================================================================================

private fun DrawScope.drawPlanet(at: Offset, p: Planet, density: Float, time: Float, nowPlaying: Boolean) {
    val r = p.size / 2f * density
    if (p.liked) {
        drawCircle(Brush.radialGradient(listOf(p.color.copy(alpha = 0.55f), Color.Transparent), center = at, radius = r + 0.9f * p.size * density), radius = r + 0.9f * p.size * density, center = at)
    }
    val ringW = 2.7f * p.size * density
    val ringH = 0.8f * p.size * density
    val ringBrush = Brush.radialGradient(
        0f to Color.Transparent, 0.62f to Color.Transparent,
        0.66f to Color(0xFFEFE3C2).copy(alpha = 0.55f), 0.76f to Color(0xFFEFE3C2).copy(alpha = 0.9f),
        0.82f to Color(0xFFEFE3C2).copy(alpha = 0.35f), 0.9f to Color(0xFFEFE3C2).copy(alpha = 0.8f),
        0.97f to Color(0xFFEFE3C2).copy(alpha = 0.45f), 1f to Color.Transparent,
        center = at, radius = ringW / 2f
    )
    fun ring() {
        withTransform({
            rotate(-20f, at)
            scale(1f, ringH / ringW, at)
        }) {
            drawCircle(ringBrush, radius = ringW / 2f, center = at)
        }
    }
    // Back half of the ring
    if (p.featuring) {
        clipPath(Path().apply { addRect(androidx.compose.ui.geometry.Rect(at.x - ringW, at.y - ringW, at.x + ringW, at.y)) }) { ring() }
    }
    drawCircle(p.color, r, at)
    drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.28f), 0.45f to Color.Transparent, center = Offset(at.x - 0.3f * r, at.y - 0.36f * r), radius = r * 2f), r, at)
    drawCircle(Brush.radialGradient(0f to Color.Transparent, 0.4f to Color.Transparent, 0.8f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.55f), center = Offset(at.x + 0.3f * r, at.y + 0.3f * r), radius = r * 1.6f), r, at)
    // Front half of the ring
    if (p.featuring) {
        clipPath(Path().apply { addRect(androidx.compose.ui.geometry.Rect(at.x - ringW, at.y, at.x + ringW, at.y + ringW)) }) { ring() }
    }
    // Moons for other versions
    for (m in 0 until p.moons) {
        val orbitR = (p.size + 14f + 9f * m) / 2f * density
        val period = floatArrayOf(9f, 14f, 19f)[m]
        val ang = 2f * PI.toFloat() * time / period + m * 2.1f
        drawCircle(Color(0xFFB0B0B6), (1.75f + 0.25f * m) * density, Offset(at.x + cos(ang) * orbitR, at.y + sin(ang) * orbitR))
    }
    if (nowPlaying) {
        drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.6f), Color.Transparent), center = at, radius = r + 17f * density), radius = r + 17f * density, center = at)
        drawCircle(SpaceTheme.accent, r + 5f * density, at, style = Stroke(1.5f * density))
    }
}

private fun pingPong(t: Float, period: Float, phase: Float = 0f): Float {
    val x = ((t + phase) / period) % 2f
    val v = if (x < 1f) x else 2f - x
    return (1f - cos(v * PI.toFloat())) / 2f // ease-in-out
}

private fun DrawScope.drawSun(c: Offset, sun: Float, colors: AlbumColors, cover: ImageBitmap?, t: Float, discAngle: Float, active: Boolean) {
    val r = sun / 2f
    val dim = if (active) 1f else 0.78f
    // Outer glow
    drawCircle(
        Brush.radialGradient(
            0f to colors.c2.copy(alpha = 0.5f * dim), 0.16f to colors.c2.copy(alpha = 0.5f * dim),
            0.26f to colors.c1.copy(alpha = 0.22f * dim), 0.45f to colors.c1.copy(alpha = 0.08f * dim),
            0.70f to Color.Transparent, 1f to Color.Transparent,
            center = c, radius = 1.6f * sun
        ),
        radius = 1.6f * sun, center = c
    )
    if (active) {
        // Streamers: six soft rays; the group turns once per 90 s.
        val group = t / 90f * 360f
        val angles = floatArrayOf(15f, 75f, 140f, 205f, 260f, 320f)
        val baseLen = floatArrayOf(1.6f, 2.2f, 1.9f, 2.6f, 1.8f, 2.3f)
        angles.forEachIndexed { i, a ->
            val period = 9f + (i % 5)
            val k = pingPong(t, period, i * 1.7f)
            val len = sun * baseLen[i] * (0.8f + 0.35f * k)
            val w = 0.42f * sun
            rotate(a + group, c) {
                drawOval(
                    Brush.verticalGradient(
                        0f to Color.Transparent, 0.5f to colors.c1.copy(alpha = 0.12f * (0.6f + 0.4f * k)), 1f to colors.c1.copy(alpha = 0.42f * (0.6f + 0.4f * k)),
                        startY = c.y - len, endY = c.y
                    ),
                    topLeft = Offset(c.x - w / 2f, c.y - len), size = Size(w, len * 1.1f)
                )
            }
        }
    }
    // Flickering rim: thin radial teeth spinning once per 30 s.
    val rimAlpha = if (active) 0.65f + 0.35f * pingPong(t, 0.85f) else 0.5f
    val inner = 0.47f * sun
    val outer = 0.64f * sun
    rotate(t / 30f * 360f, c) {
        var deg = 0f
        while (deg < 360f) {
            val a1 = Math.toRadians(deg.toDouble()).toFloat()
            drawLine(colors.c2.copy(alpha = 0.85f * rimAlpha * dim), Offset(c.x + cos(a1) * inner, c.y + sin(a1) * inner), Offset(c.x + cos(a1) * outer, c.y + sin(a1) * outer), strokeWidth = (1.2f / 360f * 2f * PI.toFloat() * outer).coerceAtLeast(1f))
            val a2 = Math.toRadians((deg + 3.1f).toDouble()).toFloat()
            drawLine(colors.c1.copy(alpha = 0.6f * rimAlpha * dim), Offset(c.x + cos(a2) * inner, c.y + sin(a2) * inner), Offset(c.x + cos(a2) * outer * 0.95f, c.y + sin(a2) * outer * 0.95f), strokeWidth = (0.9f / 360f * 2f * PI.toFloat() * outer).coerceAtLeast(1f))
            deg += 6.5f
        }
    }
    if (active) {
        // Prominences: four glowing arcs anchored in the rim.
        val prom = floatArrayOf(35f, 150f, 235f, 300f)
        val widths = floatArrayOf(0.56f, 0.44f, 0.70f, 0.5f)
        prom.forEachIndexed { i, a ->
            val k = pingPong(t, 6f + i, i * 2.3f)
            val w = widths[i] * sun * (0.82f + 0.26f * k)
            val h = 0.55f * w * (0.70f + 0.55f * k)
            val alpha = 0.55f + 0.45f * k
            rotate(a, c) {
                val base = c.y - r + 0.18f * h
                drawArc(
                    Brush.horizontalGradient(
                        0f to colors.c1.copy(alpha = 0.55f * alpha), 0.35f to colors.c3.copy(alpha = 0.95f * alpha),
                        0.6f to colors.c2.copy(alpha = 0.75f * alpha), 0.85f to colors.c1.copy(alpha = 0.35f * alpha), 1f to Color.Transparent,
                        startX = c.x - w / 2f, endX = c.x + w / 2f
                    ),
                    startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = Offset(c.x - w / 2f, base - h), size = Size(w, 2f * h),
                    style = Stroke(width = max(2f, w * 0.14f), cap = StrokeCap.Round)
                )
            }
        }
        // Flash every 7 s at 118°.
        val phase = (t % 7f) / 7f
        if (phase > 0.78f) {
            val local = ((phase - 0.78f) / 0.06f).coerceAtMost(1f)
            val fade = if (phase < 0.84f) local else 1f - (phase - 0.84f) / 0.16f
            val grow = if (phase < 0.84f) 1f else 1f + 0.6f * (phase - 0.84f) / 0.16f
            val ang = Math.toRadians(118.0 - 90.0).toFloat()
            val fc = Offset(c.x + cos(ang) * r, c.y + sin(ang) * r)
            val fr = 0.22f * sun * grow
            drawCircle(Brush.radialGradient(0f to colors.c3.copy(alpha = fade), 0.5f to colors.c2.copy(alpha = 0.7f * fade), 1f to Color.Transparent, center = fc, radius = fr), fr, fc)
        }
    }
    // Disc glow
    drawCircle(Brush.radialGradient(listOf(colors.c2.copy(alpha = 0.85f * dim), Color.Transparent), center = c, radius = r + 0.45f * sun), radius = r + 0.45f * sun, center = c)
    // Disc: the cover, spinning
    val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    clipPath(clip) {
        drawCircle(colors.c1, r, c)
        if (cover != null) {
            rotate(discAngle, c) {
                drawImage(cover, dstOffset = IntOffset((c.x - r).roundToInt(), (c.y - r).roundToInt()), dstSize = IntSize(sun.roundToInt(), sun.roundToInt()))
            }
        }
        if (!active) drawCircle(Color.Black.copy(alpha = 0.22f), r, c)
        // Sheen: static conic highlights so the disc appears to turn under the light.
        drawCircle(
            Brush.sweepGradient(
                0f to Color.Transparent, 0.12f to Color.White.copy(alpha = 0.22f), 0.24f to Color.Transparent,
                0.5f to Color.Transparent, 0.62f to Color.White.copy(alpha = 0.16f), 0.74f to Color.Transparent, 1f to Color.Transparent,
                center = c
            ),
            r, c
        )
    }
    drawCircle(Color(200, 245, 238).copy(alpha = 0.55f), r, c, style = Stroke(1.5f * density))
    // Centre hole with a silver ring
    drawCircle(Color.Black, 0.1f * sun, c)
    drawCircle(Color(225, 230, 235).copy(alpha = 0.45f), 0.1f * sun + 0.03f * sun, c, style = Stroke(0.03f * sun))
}


/**
 * Zoomed into one planet: the song in the middle and each of its other versions as a moon around it,
 * plus the same choices as a plain list. Tap the planet, a moon or a row to play that version.
 */
@Composable
private fun PlanetVersionsView(
    planet: Planet,
    albumTitle: String,
    albumByTrackId: Map<String, String>,
    from: Offset,
    progress: () -> Float,
    time: () -> Float,
    currentTrackId: String?,
    geometry: AlbumGeometry,
    onBack: () -> Unit,
    onPlay: (Track) -> Unit
) {
    val density = LocalDensity.current.density
    val choices = planet.allTracks
    val moonPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }
    fun albumOf(t: Track): String = albumByTrackId[t.id] ?: t.album
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = progress() }) {
        val wDp = maxWidth.value
        // Where the planet settles and how big it gets.
        val center = Offset(wDp / 2f, geometry.topY + 120f)
        val bigSize = 84f
        val moonOrbit = 112f
        val moonSize = 24f
        fun planetAt(p: Float) = Offset(from.x + (center.x - from.x) * p, from.y + (center.y - from.y) * p)
        fun moonAt(i: Int, p: Float): Offset {
            val n = planet.versions.size
            val a = -PI.toFloat() / 2f + 2f * PI.toFloat() * i / n + 2f * PI.toFloat() * time() / 60f
            val c = planetAt(p)
            return Offset(c.x + cos(a) * moonOrbit * p, c.y + sin(a) * moonOrbit * 0.62f * p)
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(planet) {
                    detectTapGestures { tap ->
                        val p = progress()
                        val c = planetAt(p)
                        if (hypot(c.x * density - tap.x, c.y * density - tap.y) < (bigSize / 2f + 8f) * density) {
                            onPlay(planet.track); return@detectTapGestures
                        }
                        planet.versions.indices.forEach { i ->
                            val m = moonAt(i, p)
                            if (hypot(m.x * density - tap.x, m.y * density - tap.y) < 26f * density) {
                                onPlay(planet.versions[i]); return@detectTapGestures
                            }
                        }
                    }
                }
                .semantics { contentDescription = "${planet.track.title}: ${choices.size} versions. Choose one from the list" }
        ) {
            val p = progress()
            val c = planetAt(p) * density
            // Moon orbit
            drawOval(
                SpaceTheme.orbitLine,
                topLeft = Offset(c.x - moonOrbit * p * density, c.y - moonOrbit * 0.62f * p * density),
                size = Size(2f * moonOrbit * p * density, 2f * moonOrbit * 0.62f * p * density),
                style = Stroke(1.5f * density)
            )
            val size = planet.size + (bigSize - planet.size) * p
            val playingPrimary = planet.track.id == currentTrackId
            drawPlanet(c, planet.copy(size = size, versions = emptyList()), density, time(), playingPrimary)
            moonPaint.color = if (playingPrimary) android.graphics.Color.rgb(255, 230, 194) else android.graphics.Color.argb(230, 236, 236, 239)
            drawIntoCanvas { it.nativeCanvas.drawText(versionLabel(planet.track.title), c.x, c.y + (size / 2f + 18f) * density, moonPaint) }
            planet.versions.forEachIndexed { i, v ->
                val m = moonAt(i, p) * density
                val playing = v.id == currentTrackId
                val r = moonSize / 2f * density
                if (playing) {
                    drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.55f), Color.Transparent), center = m, radius = r * 2.4f), r * 2.4f, m)
                }
                drawCircle(Color(0xFFB0B0B6), r, m)
                drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = 0.3f), 0.5f to Color.Transparent, center = Offset(m.x - r * 0.3f, m.y - r * 0.35f), radius = r * 2f), r, m)
                drawCircle(Brush.radialGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.5f), center = Offset(m.x + r * 0.3f, m.y + r * 0.3f), radius = r * 1.6f), r, m)
                if (playing) drawCircle(SpaceTheme.accent, r + 4f * density, m, style = Stroke(1.5f * density))
                moonPaint.color = if (playing) android.graphics.Color.rgb(255, 230, 194) else android.graphics.Color.argb(210, 236, 236, 239)
                val label = versionLabel(v.title).let { if (it.length > 18) it.take(17) + "…" else it }
                drawIntoCanvas { it.nativeCanvas.drawText(label, m.x, m.y + r + 14f * density, moonPaint) }
            }
        }

        // Header
        Row(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to $albumTitle", true, keyPress = true, onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(planet.track.title.substringBefore(" (").substringBefore(" ["), style = SpaceTheme.screenTitle.copy(fontSize = 24.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${choices.size} versions · choose one to play", style = SpaceTheme.meta)
            }
        }

        // The same choices as a list
        LazyColumn(
            Modifier
                .padding(start = 16.dp, end = 16.dp, top = (geometry.topY + 260f).dp)
                .fillMaxWidth()
                .height((geometry.bottomY + 90f - geometry.topY - 260f).coerceAtLeast(120f).dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SpaceTheme.glass)
                .padding(vertical = 6.dp)
        ) {
            itemsIndexed(choices, key = { _, t -> t.id }) { i, t ->
                val playing = t.id == currentTrackId
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (playing) SpaceTheme.surfaceSelected else Color.Transparent)
                        .clickable { onPlay(t) }
                        .padding(horizontal = 10.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(Modifier.size(12.dp)) {
                        drawCircle(if (i == 0) planet.color else Color(0xFFB0B0B6))
                        if (playing) drawCircle(SpaceTheme.accent, size.minDimension / 2f + 2.dp.toPx(), style = Stroke(1.dp.toPx()))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(versionLabel(t.title), style = SpaceTheme.body14, color = if (playing) SpaceTheme.accentSoft else SpaceTheme.textBody, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                albumOf(t),
                                ArtistCredits.formatDuration(t.durationMs),
                                if (t.favorite) "Liked" else null
                            ).joinToString(" · "),
                            style = SpaceTheme.meta12, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play ${t.title}", tint = SpaceTheme.textLabel, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
