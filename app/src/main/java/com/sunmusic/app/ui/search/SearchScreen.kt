package com.sunmusic.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.library.LibraryRepository
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.StylizedCollectionDisc
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val FavoriteHeartRed = Color(0xFFD93B30)

@Composable
fun SearchScreen(
    snapshot: LibrarySnapshot,
    libraryRepository: LibraryRepository,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    activeTrackId: String? = null,
    playlistCountByTrackId: Map<String, Int> = emptyMap(),
    onBack: () -> Unit,
    onOpenArtist: (ArtistSummary) -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenCollection: (CollectionGroup) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleFavorite: ((Track) -> Unit)? = null,
    onAddToPlaylist: ((Track) -> Unit)? = null
) {
    val colors = LocalSunColors.current
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val isImeVisible by remember(density, imeInsets) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    val emptyBottomPadding = if (isImeVisible) 12.dp else bottomPaddingDp.dp
    val listBottomPadding = if (isImeVisible) 20.dp else bottomPaddingDp.dp + 20.dp

    var query by rememberSaveable { mutableStateOf("") }
    // Debounce only when the query text itself changes so snapshot updates (e.g. toggling Favorite)
    // reflect instantaneously without a 120ms lag.
    var lastDebouncedQuery by remember { mutableStateOf(query) }
    val initialResults = remember { libraryRepository.search(snapshot, "") }
    val results by produceState(initialResults, snapshot, query) {
        if (query != lastDebouncedQuery) {
            if (query.isNotBlank()) delay(120L)
            lastDebouncedQuery = query
        }
        value = withContext(Dispatchers.Default) { libraryRepository.search(snapshot, query) }
    }
    val resultsAreCurrent = results.query == query

    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) focusManager.clearFocus()
            }
    }

    // Open straight into typing; skipped when coming back to existing results so the keyboard stays down
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (query.isEmpty()) focusRequester.requestFocus()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(top = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            SearchBackButton(
                onClick = {
                    focusManager.clearFocus()
                    onBack()
                },
                modifier = Modifier.align(Alignment.CenterStart)
            )

            Text(
                text = "Search",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 56.dp)
            )
        }

        // Rounded Search Input Bar with full-height BasicTextField tap area and clear button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.card)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(16.dp))
                .padding(end = if (query.isNotEmpty()) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = colors.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                cursorBrush = SolidColor(colors.accentInk),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                decorationBox = { innerTextField ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 14.dp,
                                end = if (query.isNotEmpty()) 4.dp else 14.dp,
                                top = 13.dp,
                                bottom = 13.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = colors.secondaryInk,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Artists, albums, songs, genres...",
                                    color = colors.mutedInk,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            innerTextField()
                        }
                    }
                }
            )
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { query = "" },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = "Clear search",
                        tint = colors.secondaryInk,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        if (query.isBlank()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = emptyBottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Search your shelf",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = colors.ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Find artists, albums, songs, genres, and languages.",
                        color = colors.secondaryInk,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (results.isEmpty && !resultsAreCurrent) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = emptyBottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Searching…",
                    color = colors.mutedInk,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else if (results.isEmpty && resultsAreCurrent) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = emptyBottomPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No matches for \"$query\"",
                    color = colors.secondaryInk,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = 18.dp,
                    end = 18.dp,
                    top = 6.dp,
                    bottom = listBottomPadding
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (results.artists.isNotEmpty()) {
                    item(key = "header_artists") { SectionHeader("ARTISTS") }
                    items(results.artists, key = { "artist_${it.name}" }) { artist ->
                        SearchResultCard(
                            title = artist.name,
                            subtitle = "${artist.albums.size} albums · ${artist.tracks.size} songs",
                            onClick = {
                                focusManager.clearFocus()
                                onOpenArtist(artist)
                            },
                            leading = {
                                SunArtworkSurface(
                                    seed = artist.name,
                                    artworkKey = artist.representativeArtworkKey,
                                    artworkCache = artworkCache,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                )
                            }
                        )
                    }
                }

                if (results.albums.isNotEmpty()) {
                    item(key = "header_albums") { SectionHeader("ALBUMS") }
                    items(results.albums, key = { "album_${it.key}" }) { album ->
                        SearchResultCard(
                            title = album.title,
                            subtitle = "${album.artist}${album.year?.let { " · $it" } ?: ""} · ${album.tracks.size} tracks",
                            onClick = {
                                focusManager.clearFocus()
                                onOpenAlbum(album)
                            },
                            leading = {
                                SunArtworkSurface(
                                    seed = "${album.artist} ${album.title}",
                                    artworkKey = album.artworkKey,
                                    artworkCache = artworkCache,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                        )
                    }
                }

                if (results.tracks.isNotEmpty()) {
                    item(key = "header_songs") { SectionHeader("SONGS") }
                    items(results.tracks, key = { "track_${it.id}" }) { track ->
                        val isActive = track.id == activeTrackId
                        val plCount = playlistCountByTrackId[track.id] ?: 0
                        val inPlaylist = plCount > 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (isActive) colors.accentSoft.copy(alpha = 0.7f) else colors.card)
                                .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
                                .clickable {
                                    focusManager.clearFocus()
                                    onPlayTrack(track, results.tracks)
                                }
                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SunArtworkSurface(
                                seed = "${track.artist} ${track.album}",
                                artworkKey = track.artworkKey,
                                artworkCache = artworkCache,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${track.artist} · ${track.album} · ${ArtistCredits.formatDuration(track.durationMs)}",
                                    fontSize = 12.sp,
                                    color = colors.secondaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (onToggleFavorite != null) {
                                IconButton(
                                    onClick = { onToggleFavorite(track) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        imageVector = if (track.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = if (track.favorite) "Remove favorite" else "Favorite",
                                        tint = if (track.favorite) FavoriteHeartRed else colors.mutedInk,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            if (onToggleFavorite != null && onAddToPlaylist != null) {
                                Spacer(modifier = Modifier.width(4.dp))
                            }
                            if (onAddToPlaylist != null) {
                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) { onAddToPlaylist(track) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(if (inPlaylist) colors.accentSoft else Color.Transparent),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (inPlaylist) {
                                                    Icons.AutoMirrored.Rounded.PlaylistAddCheck
                                                } else {
                                                    Icons.AutoMirrored.Rounded.PlaylistAdd
                                                },
                                                contentDescription = if (inPlaylist) {
                                                    "In $plCount ${if (plCount == 1) "playlist" else "playlists"}"
                                                } else {
                                                    "Add to playlist"
                                                },
                                                tint = if (inPlaylist) colors.accentInk else colors.mutedInk,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                    if (inPlaylist) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = (-1).dp, y = 1.dp)
                                                .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                                .clip(CircleShape)
                                                .background(colors.accentInk)
                                                .border(1.dp, colors.card, CircleShape)
                                                .padding(horizontal = 3.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = plCount.toString(),
                                                style = SunMonoTinyStyle.copy(
                                                    fontSize = 8.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    letterSpacing = 0.sp
                                                ),
                                                color = colors.card
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (results.genres.isNotEmpty()) {
                    item(key = "header_genres") { SectionHeader("GENRES") }
                    items(results.genres, key = { it.id }) { genre ->
                        SearchResultCard(
                            title = genre.title,
                            subtitle = "${genre.tracks.size} songs",
                            onClick = {
                                focusManager.clearFocus()
                                onOpenCollection(genre)
                            },
                            leading = { StylizedCollectionDisc(seed = genre.title, size = 44.dp) }
                        )
                    }
                }

                if (results.languages.isNotEmpty()) {
                    item(key = "header_languages") { SectionHeader("LANGUAGES") }
                    items(results.languages, key = { it.id }) { lang ->
                        SearchResultCard(
                            title = lang.title,
                            subtitle = "${lang.tracks.size} songs",
                            onClick = {
                                focusManager.clearFocus()
                                onOpenCollection(lang)
                            },
                            leading = { StylizedCollectionDisc(seed = lang.title, size = 44.dp) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    Box(
        modifier = modifier
            .size(44.dp)
            .shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.1f))
            .clip(CircleShape)
            .background(colors.card)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            contentDescription = "Back",
            tint = colors.ink,
            modifier = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    val colors = LocalSunColors.current
    Text(
        text = title,
        style = SunMonoMicroStyle,
        color = colors.secondaryInk,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp, start = 2.dp)
    )
}

@Composable
private fun SearchResultCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leading()
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 13.sp,
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.mutedInk
        )
    }
}
