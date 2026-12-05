package com.sunmusic.app.ui.constellation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.Playlist
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.LocalWideLayout
import com.sunmusic.app.ui.components.SunRootHeader
import com.sunmusic.app.ui.components.rememberArtworkBitmap
import com.sunmusic.app.ui.theme.LocalSunColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/*
 * Playlists in the space look: every playlist, genre and language is a planet. Tapping one opens it big
 * and slowly turning, with its songs listed underneath (no moons: the songs are a plain list).
 */

/** Dark panel behind the planet view's text and song list (a little of the sky still shows through). */
private val ListBacking = Color(0xE6050609)

internal enum class PlanetKind { FAVORITES, PLAYLIST, GENRE, LANGUAGE }

internal class PlanetItem(
    val id: String,
    val kind: PlanetKind,
    val title: String,
    val tracks: List<Track>,
    val playlist: Playlist? = null,
    val collection: CollectionGroup? = null
) {
    val seed: Int = id.hashCode()

    /** Favorites are red like the liked star; everything else gets its own steady hue. */
    val color: Color = when (kind) {
        PlanetKind.FAVORITES -> Color(0xFFD93B30)
        PlanetKind.LANGUAGE -> Color.hsv(((seed ushr 3) % 360).toFloat(), 0.38f, 0.78f)
        else -> Color.hsv(((seed ushr 3) % 360).toFloat(), 0.55f, 0.9f)
    }

    /** Genres always wear rings; a few playlists do too. */
    val ringed: Boolean = kind == PlanetKind.GENRE || (kind == PlanetKind.PLAYLIST && (seed ushr 5) % 3 == 0)

    val kindLabel: String get() = when (kind) {
        PlanetKind.FAVORITES, PlanetKind.PLAYLIST -> "Playlist"
        PlanetKind.GENRE -> "Genre"
        PlanetKind.LANGUAGE -> "Language"
    }

    val queueLabel: String get() = when (kind) {
        PlanetKind.FAVORITES -> "FAVORITES"
        PlanetKind.PLAYLIST -> "PLAYLIST · $title"
        PlanetKind.GENRE -> "GENRE · $title"
        PlanetKind.LANGUAGE -> "LANGUAGE · $title"
    }
}

@Composable
fun SpacePlaylistsScreen(
    snapshot: LibrarySnapshot,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    reducedMotion: Boolean,
    backEnabled: Boolean,
    currentTrackId: String?,
    onCreatePlaylist: (String) -> Unit,
    onPlayTracks: (tracks: List<Track>, startIndex: Int?, label: String, shuffle: Boolean) -> Unit,
    onOpenFavoritesPage: () -> Unit,
    onOpenPlaylistPage: (Playlist) -> Unit,
    onOpenCollectionPage: (CollectionGroup) -> Unit
) {
    val trackMap = remember(snapshot.allTracks) { snapshot.allTracks.associateBy { it.id } }
    val playlists = remember(snapshot.favorites, snapshot.playlists, trackMap) {
        listOf(PlanetItem("favorites", PlanetKind.FAVORITES, "Favorite Songs", snapshot.favorites)) +
            snapshot.playlists.map { pl -> PlanetItem("pl:${pl.id}", PlanetKind.PLAYLIST, pl.name, pl.trackIds.mapNotNull { trackMap[it] }, playlist = pl) }
    }
    val genres = remember(snapshot.genres) { snapshot.genres.map { PlanetItem("g:${it.id}", PlanetKind.GENRE, it.title, it.tracks, collection = it) } }
    val languages = remember(snapshot.languages) { snapshot.languages.map { PlanetItem("l:${it.id}", PlanetKind.LANGUAGE, it.title, it.tracks, collection = it) } }
    val all = remember(playlists, genres, languages) { (playlists + genres + languages).associateBy { it.id } }

    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val open = openId?.let { all[it] }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = backEnabled && open != null) { openId = null }

    val base = LocalSunColors.current
    CompositionLocalProvider(LocalSunColors provides spaceSunColors(base)) {
        StarryNightBackground(Modifier.fillMaxSize(), reducedMotion = reducedMotion, scene = SkyScene.NEBULA, underStatusBar = true, scrollParallax = 0.5f) {
            AnimatedContent(
                targetState = open,
                transitionSpec = {
                    if (reducedMotion) fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    else (fadeIn(tween(320)) + scaleIn(tween(420), initialScale = 0.9f)) togetherWith
                        (fadeOut(tween(220)) + scaleOut(tween(320), targetScale = 1.04f))
                },
                label = "planet"
            ) { item ->
                if (item == null) {
                    PlanetSystems(
                        sections = listOf("PLAYLISTS" to playlists, "GENRES" to genres, "LANGUAGES" to languages),
                        bottomPaddingDp = bottomPaddingDp,
                        onNew = { showCreate = true },
                        onOpen = { openId = it.id }
                    )
                } else {
                    PlanetView(
                        item = item,
                        artworkCache = artworkCache,
                        bottomPaddingDp = bottomPaddingDp,
                        reducedMotion = reducedMotion,
                        currentTrackId = currentTrackId,
                        onBack = { openId = null },
                        onPlay = { index, shuffle -> onPlayTracks(item.tracks, index, item.queueLabel, shuffle) },
                        onDetails = {
                            when {
                                item.kind == PlanetKind.FAVORITES -> onOpenFavoritesPage()
                                item.playlist != null -> onOpenPlaylistPage(item.playlist)
                                item.collection != null -> onOpenCollectionPage(item.collection)
                            }
                        }
                    )
                }
            }
        }
        if (showCreate) NewPlaylistDialog(onDismiss = { showCreate = false }, onCreate = { onCreatePlaylist(it); showCreate = false })
    }
}

@Composable
private fun PlanetSystems(
    sections: List<Pair<String, List<PlanetItem>>>,
    bottomPaddingDp: Int,
    onNew: () -> Unit,
    onOpen: (PlanetItem) -> Unit
) {
    val columns = if (LocalWideLayout.current) 5 else 3
    // Planet sizes follow song counts (log scale) within each section
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compactHeader = maxHeight < 420.dp
        Column(Modifier.fillMaxSize()) {
            SunRootHeader(title = "Playlists", compact = compactHeader) {
                PillButton("New", Icons.Rounded.Add, primary = false, enabled = true, onClick = onNew)
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = bottomPaddingDp.dp + 24.dp)
            ) {
                sections.forEach { (name, items) ->
                    if (items.isEmpty()) return@forEach
                    val maxSongs = items.maxOf { it.tracks.size }.coerceAtLeast(1)
                    item(key = "cap:$name") {
                        Text(
                            "$name · ${items.size}",
                            style = SpaceTheme.caption.copy(color = SpaceTheme.textLabel),
                            modifier = Modifier
                                .padding(start = 20.dp, top = 22.dp, bottom = 4.dp)
                                .softTextBacking()
                        )
                    }
                    val rows = items.chunked(columns)
                    itemsIndexed(rows, key = { i, row -> "$name:$i:" + row.first().id }) { _, row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            row.forEach { item ->
                                val share = ln(1f + item.tracks.size) / ln(1f + maxSongs)
                                PlanetCell(item, sizeScale = 0.62f + 0.38f * share, modifier = Modifier.weight(1f), onClick = { onOpen(item) })
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanetCell(item: PlanetItem, sizeScale: Float, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "${item.title}, ${item.kindLabel}, ${item.tracks.size} songs" }
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
            SpacePlanet(item, size = 108.dp * sizeScale, spin = { 0f })
        }
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .padding(horizontal = 8.dp)
                .softTextBacking(reachScale = 0.6f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                item.title,
                style = SpaceTheme.body14.copy(fontWeight = FontWeight.SemiBold, color = SpaceTheme.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            Text(
                "${item.tracks.size} song${if (item.tracks.size == 1) "" else "s"}",
                style = SpaceTheme.meta12,
                maxLines = 1,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PlanetView(
    item: PlanetItem,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    reducedMotion: Boolean,
    currentTrackId: String?,
    onBack: () -> Unit,
    onPlay: (index: Int?, shuffle: Boolean) -> Unit,
    onDetails: () -> Unit
) {
    // Read only while drawing, so the slow turn never recomposes the screen (and its song list) per frame.
    val spinState = if (reducedMotion) null else rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "spin"
    )
    val spin: () -> Float = { spinState?.value ?: 0f }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val planetSize = minOf(maxWidth * 0.7f, 300.dp)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomPaddingDp.dp + 24.dp)) {
            item(key = "bar") {
                Row(
                    Modifier.padding(start = 16.dp, top = 20.dp, end = 16.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to playlists", true, keyPress = true, onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        Breadcrumb(listOf("Playlists" to onBack, item.title to null), true, Modifier.softTextBacking())
                    }
                    RoundIconButton(Icons.Rounded.Info, "${item.kindLabel} page", true, onDetails)
                }
            }
            item(key = "planet") {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    SpacePlanet(item, size = planetSize, spin = spin)
                }
            }
            item(key = "info") {
                // The starry background darkens gently behind the text so it stays easy to read
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.22f to ListBacking.copy(alpha = 0.72f),
                                0.55f to ListBacking
                            )
                        )
                        .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        item.title,
                        style = SpaceTheme.artistTitle,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.softTextBacking()
                    )
                    Text(
                        "${item.kindLabel} · ${item.tracks.size} song${if (item.tracks.size == 1) "" else "s"} · ${ArtistCredits.formatTotalMinutes(item.tracks.sumOf { it.durationMs })}",
                        style = SpaceTheme.meta.copy(fontSize = 14.sp), textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Play", Icons.Rounded.PlayArrow, primary = true, enabled = item.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) { onPlay(0, false) }
                        PillButton("Shuffle", Icons.Rounded.Shuffle, primary = false, enabled = item.tracks.isNotEmpty(), modifier = Modifier.weight(1f)) { onPlay(null, true) }
                    }
                }
            }
            item(key = "songs") {
                Text(
                    if (item.tracks.isEmpty()) "NO SONGS YET" else "SONGS · ${item.tracks.size}",
                    style = SpaceTheme.caption,
                    modifier = Modifier.fillMaxWidth().background(ListBacking).padding(start = 20.dp, top = 26.dp, bottom = 6.dp)
                )
            }
            itemsIndexed(item.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                SongRow(t, artworkCache, playing = t.id == currentTrackId) { onPlay(i, false) }
            }
        }
    }
}

@Composable
private fun SongRow(track: Track, artworkCache: ArtworkCache, playing: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(ListBacking)
            .clickable(role = Role.Button, onClick = onClick)
            .background(if (playing) SpaceTheme.accentTint else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val art = rememberArtworkBitmap(artworkCache, track.artworkKey)
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(SpaceTheme.surfaceRaised)) {
            if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.title, style = SpaceTheme.body15.copy(color = if (playing) SpaceTheme.accent else SpaceTheme.textPrimary),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text("${track.artist} · ${track.album}", style = SpaceTheme.meta12, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Text(ArtistCredits.formatDuration(track.durationMs), style = SpaceTheme.monoLabel.copy(color = SpaceTheme.textMuted))
    }
}

@Composable
private fun NewPlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val submit = { name.trim().takeIf { it.isNotEmpty() }?.let(onCreate); Unit }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpaceTheme.surfaceCard,
        title = { Text("New playlist", color = SpaceTheme.textPrimary, fontWeight = FontWeight.SemiBold) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                placeholder = { Text("Playlist name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = submit) {
                Text("Create", color = if (name.isNotBlank()) SpaceTheme.accent else SpaceTheme.textFaint, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = SpaceTheme.textMuted) } }
    )
}

/** A planet for [item]; [spin] (0–1, one full turn) moves its surface features round. */
@Composable
internal fun SpacePlanet(item: PlanetItem, size: Dp, spin: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        drawPlanet(item, Offset(this.size.width / 2f, this.size.height / 2f), this.size.minDimension * 0.36f, spin())
    }
}

private fun DrawScope.drawPlanet(item: PlanetItem, c: Offset, r: Float, spin: Float) {
    val rnd = java.util.Random(item.seed.toLong())
    val base = item.color
    val tilt = -14f - rnd.nextFloat() * 16f

    // Atmosphere glow
    drawCircle(
        Brush.radialGradient(0.7f to base.copy(alpha = 0.35f), 1f to Color.Transparent, center = c, radius = r * 1.35f),
        radius = r * 1.35f, center = c
    )

    val ringColor = lerp(base, Color.White, 0.45f)
    fun ringBand(front: Boolean) {
        rotate(tilt, c) {
            for (k in 0 until 3) {
                val rr = r * (1.28f + 0.11f * k)
                val rect = Rect(c.x - rr, c.y - rr * 0.28f, c.x + rr, c.y + rr * 0.28f)
                drawArc(
                    ringColor.copy(alpha = 0.55f - 0.12f * k),
                    startAngle = if (front) 0f else 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = rect.topLeft, size = Size(rect.width, rect.height),
                    style = Stroke(r * (0.07f - 0.015f * k))
                )
            }
        }
    }
    if (item.ringed) ringBand(front = false)

    val disc = Path().apply { addOval(Rect(c, r)) }
    clipPath(disc) {
        drawCircle(base, r, c)
        if (item.kind == PlanetKind.LANGUAGE) {
            // Rocky world: continents and craters that turn with the planet
            repeat(9) {
                val lon = rnd.nextFloat() * 2f * PI.toFloat() + spin * 2f * PI.toFloat()
                val lat = (rnd.nextFloat() - 0.5f) * 1.6f
                val size = r * (0.18f + rnd.nextFloat() * 0.3f)
                val front = cos(lon)
                if (front <= -0.2f) return@repeat
                val x = c.x + sin(lon) * r * cos(lat * 0.9f)
                val y = c.y + sin(lat) * r * 0.95f
                val dark = rnd.nextBoolean()
                drawOval(
                    (if (dark) lerp(base, Color.Black, 0.35f) else lerp(base, Color.White, 0.25f)).copy(alpha = 0.75f * (front + 0.2f).coerceIn(0f, 1f)),
                    topLeft = Offset(x - size * front.coerceAtLeast(0.15f), y - size * 0.7f),
                    size = Size(2f * size * front.coerceAtLeast(0.15f), size * 1.4f)
                )
            }
        } else {
            // Gas giant: soft latitude bands and one storm spot drifting round
            var y = c.y - r
            while (y < c.y + r) {
                val h = r * (0.08f + rnd.nextFloat() * 0.22f)
                val shade = rnd.nextFloat()
                val band = if (shade > 0.5f) lerp(base, Color.White, (shade - 0.5f) * 0.6f) else lerp(base, Color.Black, (0.5f - shade) * 0.6f)
                drawRect(band.copy(alpha = 0.7f), Offset(c.x - r, y), Size(2f * r, h))
                y += h
            }
            val lon = rnd.nextFloat() * 2f * PI.toFloat() + spin * 2f * PI.toFloat()
            val front = cos(lon)
            if (front > 0f) {
                val sy = c.y + (rnd.nextFloat() - 0.3f) * r * 0.9f
                val sx = c.x + sin(lon) * r * 0.85f
                val w = r * 0.26f * front
                drawOval(lerp(base, Color.White, 0.45f).copy(alpha = 0.8f), Offset(sx - w, sy - r * 0.09f), Size(2f * w, r * 0.18f))
            }
        }
        // Light from the upper left, night side to the lower right
        drawCircle(
            Brush.radialGradient(
                0f to Color.White.copy(alpha = 0.28f), 0.45f to Color.Transparent,
                center = Offset(c.x - r * 0.4f, c.y - r * 0.45f), radius = r * 1.1f
            ),
            radius = r, center = c
        )
        drawCircle(
            Brush.radialGradient(
                0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f),
                center = Offset(c.x - r * 0.35f, c.y - r * 0.4f), radius = r * 1.85f
            ),
            radius = r, center = c
        )
    }
    if (item.kind == PlanetKind.FAVORITES) {
        // A small bright moonless star-mark: the liked star
        drawCircle(Color.White.copy(alpha = 0.9f), r * 0.07f, Offset(c.x + r * 0.62f, c.y - r * 0.78f))
    }
    if (item.ringed) ringBand(front = true)
}
