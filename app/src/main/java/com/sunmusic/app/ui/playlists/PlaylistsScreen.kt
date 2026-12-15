package com.sunmusic.app.ui.playlists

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.Playlist
import com.sunmusic.app.ui.components.LocalWideLayout
import com.sunmusic.app.ui.components.PrintableCdrDisc
import com.sunmusic.app.ui.components.StylizedCollectionDisc
import com.sunmusic.app.ui.components.SunRootHeader
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

private data class PlaylistCardModel(
    val id: String,
    val title: String,
    val isFavorites: Boolean,
    val songCount: Int,
    val durationMs: Long,
    val playlist: Playlist?
)

@Composable
fun PlaylistsScreen(
    snapshot: LibrarySnapshot,
    bottomPaddingDp: Int,
    onCreatePlaylist: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onOpenCollection: (CollectionGroup) -> Unit
) {
    val colors = LocalSunColors.current
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var newPlaylistName by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val genresRowState = rememberLazyListState()
    val languagesRowState = rememberLazyListState()

    val trackMap = remember(snapshot.allTracks) { snapshot.allTracks.associateBy { it.id } }

    val playlistCards = remember(snapshot.favorites, snapshot.playlists, trackMap) {
        val list = mutableListOf(
            PlaylistCardModel(
                id = "favorites",
                title = "Favorite Songs",
                isFavorites = true,
                songCount = snapshot.favorites.size,
                durationMs = snapshot.favorites.sumOf { it.durationMs },
                playlist = null
            )
        )
        snapshot.playlists.forEach { pl ->
            val resolved = pl.trackIds.mapNotNull { trackMap[it] }
            list.add(
                PlaylistCardModel(
                    id = pl.id,
                    title = pl.name,
                    isFavorites = false,
                    songCount = resolved.size,
                    durationMs = resolved.sumOf { it.durationMs },
                    playlist = pl
                )
            )
        }
        list
    }

    val isWide = LocalWideLayout.current
    val columnCount = if (isWide) 4 else 2
    val playlistRows = remember(playlistCards, columnCount) {
        playlistCards.chunked(columnCount)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compactHeader = maxHeight < 420.dp
        val useCompactNewLabel = isWide || maxWidth < 360.dp

        Column(modifier = Modifier.fillMaxSize()) {
            SunRootHeader(title = "Playlists", compact = compactHeader) {
                PlaylistHeaderActions(
                    useCompactNewLabel = useCompactNewLabel,
                    onOpenCreateDialog = { showCreateDialog = true }
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = bottomPaddingDp.dp + 24.dp
                )
            ) {

        // Virtualized CD-R Disc Grid (Favorites + User Playlists): 2 columns, 4 on wide screens
        itemsIndexed(
            items = playlistRows,
            key = { idx, row -> row.joinToString("_") { it.id } + "_$idx" }
        ) { rowIndex, row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = if (rowIndex == 0) 10.dp else 22.dp,
                        bottom = if (rowIndex == playlistRows.lastIndex) 10.dp else 0.dp
                    ),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                row.forEach { card ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                if (card.isFavorites) onOpenFavorites()
                                else card.playlist?.let(onOpenPlaylist)
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            PrintableCdrDisc(
                                title = card.title,
                                isFavorites = card.isFavorites,
                                size = minOf(maxWidth, 148.dp),
                                coverStyle = card.playlist?.coverStyle ?: "cdr_classic"
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = card.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val songWord = if (card.songCount == 1) "SONG" else "SONGS"
                        Text(
                            text = "${card.songCount} $songWord · ${ArtistCredits.formatTotalMinutes(card.durationMs)}",
                            style = SunMonoTinyStyle,
                            color = colors.secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                repeat(columnCount - row.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // GENRES · N horizontal vinyl disc shelf
        if (snapshot.genres.isNotEmpty()) {
            item(key = "genres_shelf") {
                Text(
                    text = "GENRES  ·  ${snapshot.genres.size}",
                    style = SunMonoMicroStyle,
                    color = colors.secondaryInk,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 12.dp)
                )
                LazyRow(
                    state = genresRowState,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    items(snapshot.genres, key = { it.id }) { genre ->
                        CollectionDiscColumn(
                            collection = genre,
                            onClick = { onOpenCollection(genre) }
                        )
                    }
                }
            }
        }

        // LANGUAGES · N horizontal vinyl disc shelf
        if (snapshot.languages.isNotEmpty()) {
            item(key = "languages_shelf") {
                Text(
                    text = "LANGUAGES  ·  ${snapshot.languages.size}",
                    style = SunMonoMicroStyle,
                    color = colors.secondaryInk,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 12.dp)
                )
                LazyRow(
                    state = languagesRowState,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    items(snapshot.languages, key = { it.id }) { lang ->
                        CollectionDiscColumn(
                            collection = lang,
                            onClick = { onOpenCollection(lang) }
                        )
                    }
                }
            }
        }
            }
        }
    }

    if (showCreateDialog) {
        val dismissCreateDialog = {
            newPlaylistName = ""
            showCreateDialog = false
        }
        val submitCreatePlaylist = {
            val trimmed = newPlaylistName.trim()
            if (trimmed.isNotEmpty()) {
                onCreatePlaylist(trimmed)
                newPlaylistName = ""
                showCreateDialog = false
            }
        }
        val canCreate = newPlaylistName.isNotBlank()

        AlertDialog(
            onDismissRequest = dismissCreateDialog,
            containerColor = colors.card,
            title = { Text("New Playlist", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submitCreatePlaylist() }),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = canCreate,
                    onClick = submitCreatePlaylist
                ) {
                    Text(
                        text = "Create",
                        color = if (canCreate) colors.accentInk else colors.mutedInk,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = dismissCreateDialog) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }
}

@Composable
private fun PlaylistHeaderActions(
    useCompactNewLabel: Boolean,
    onOpenCreateDialog: () -> Unit
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(colors.pillDark)
            .clickable(onClick = onOpenCreateDialog)
            .padding(
                horizontal = if (useCompactNewLabel) 14.dp else 16.dp,
                vertical = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = colors.pillDarkContent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(if (useCompactNewLabel) 4.dp else 6.dp))
        Text(
            text = if (useCompactNewLabel) "New" else "New playlist",
            color = colors.pillDarkContent,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun CollectionDiscColumn(
    collection: CollectionGroup,
    onClick: () -> Unit
) {
    val colors = LocalSunColors.current
    Column(
        modifier = Modifier
            .width(122.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StylizedCollectionDisc(seed = collection.title, size = 114.dp)
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = collection.title,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        val songWord = if (collection.tracks.size == 1) "SONG" else "SONGS"
        Text(
            text = "${collection.tracks.size} $songWord · ${ArtistCredits.formatTotalMinutes(collection.totalDurationMs)}",
            style = SunMonoTinyStyle,
            color = colors.secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}
