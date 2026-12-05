package com.sunmusic.app.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.CollectionKind
import com.sunmusic.app.core.model.PlaylistCoverStyle
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.PrintableCdrDisc
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

@Composable
fun CollectionDetailScreen(
    collection: CollectionGroup,
    backLabel: String,
    activeTrackId: String?,
    isPlaying: Boolean = false,
    // Albums show their disc on top instead of the jewel case; this keeps its print matching the shelf's
    albumDiscSeed: String? = null,
    playlistCountByTrackId: Map<String, Int> = emptyMap(),
    playlistCoverStyle: String? = null,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onPlayFromIndex: (Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onEditTags: (Track) -> Unit,
    onOpenArtist: ((String) -> Unit)? = null,
    onDownloadTrack: ((Track) -> Unit)? = null,
    onDownloadCollection: ((List<Track>) -> Unit)? = null,
    onRemoveFromPlaylist: ((Track) -> Unit)? = null,
    onMoveTrack: ((Int, Int) -> Unit)? = null,
    onRenamePlaylist: ((String) -> Unit)? = null,
    onChangeCoverStyle: ((String) -> Unit)? = null,
    onDeletePlaylist: (() -> Unit)? = null
) {
    val colors = LocalSunColors.current
    var showDeleteConfirm by rememberSaveable(collection.id) { mutableStateOf(false) }
    var showRenameDialog by rememberSaveable(collection.id) { mutableStateOf(false) }
    var showCoverStyleDialog by rememberSaveable(collection.id) { mutableStateOf(false) }
    var reorderMode by rememberSaveable(collection.id) { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = reorderMode) {
        reorderMode = false
    }

    val primaryArtistName = remember(collection) {
        if (collection.kind == CollectionKind.ALBUM) {
            collection.tracks.firstOrNull()?.ownerArtist?.takeIf { it.isNotBlank() }
        } else null
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 10.dp,
            bottom = bottomPaddingDp.dp + 24.dp
        )
    ) {
        // Back Row + Playlist Management Controls (Rename, Cover Style, Delete)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onBack)
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = colors.ink,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = backLabel.uppercase(),
                        style = SunMonoMicroStyle,
                        color = colors.ink
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onRenamePlaylist != null) {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename playlist",
                                tint = colors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (onChangeCoverStyle != null) {
                        IconButton(onClick = { showCoverStyleDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Playlist disc style",
                                tint = colors.ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (onDeletePlaylist != null) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete playlist",
                                tint = colors.danger
                            )
                        }
                    }
                }
            }
        }

        if (albumDiscSeed != null) {
            item {
                val spinning = isPlaying && collection.tracks.any { it.id == activeTrackId }
                AlbumDiscHero(collection = collection, artworkCache = artworkCache, seed = albumDiscSeed, spinning = spinning)
            }
        }

        // Title + Clickable Artist Link (for Albums) + Metadata + Play & Shuffle circular buttons
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = collection.title,
                        style = MaterialTheme.typography.headlineLarge,
                        color = colors.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (primaryArtistName != null && onOpenArtist != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accentSoft.copy(alpha = 0.7f))
                                .clickable { onOpenArtist(primaryArtistName) }
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = primaryArtistName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open artist",
                                tint = colors.ink,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = collection.subtitle,
                        style = SunMonoTinyStyle,
                        color = colors.secondaryInk
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Download Album / Collection button whenever remote server tracks (Subsonic/Jellyfin/Plex/Custom) are present
                val serverTracks = collection.tracks.filter {
                    it.source == com.sunmusic.app.core.model.TrackSource.MEDIA_SERVER ||
                        it.source == com.sunmusic.app.core.model.TrackSource.PLEX
                }
                if (serverTracks.isNotEmpty() && onDownloadCollection != null) {
                    val pendingServerTracks = serverTracks.filter { it.relativePath.isBlank() }
                    val allDownloaded = pendingServerTracks.isEmpty()
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f))
                            .clip(CircleShape)
                            .background(if (allDownloaded) colors.accentSoft else colors.card)
                            .clickable(enabled = !allDownloaded) { onDownloadCollection(pendingServerTracks) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (allDownloaded) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                            contentDescription = if (allDownloaded) "Downloaded on phone" else "Download all songs to phone",
                            tint = if (allDownloaded) colors.accent else colors.ink,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                }

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .shadow(5.dp, CircleShape)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .clickable(enabled = collection.tracks.isNotEmpty(), onClick = onPlayAll),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play all",
                        tint = colors.accentTextDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f))
                        .clip(CircleShape)
                        .background(colors.card)
                        .clickable(enabled = collection.tracks.isNotEmpty(), onClick = onShuffleAll),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle",
                        tint = colors.ink,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }

        // Unified Open CD Jewel Case Card wrapping artwork lid + tracklist tray
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, RoundedCornerShape(18.dp), ambientColor = Color.Black.copy(alpha = 0.14f))
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.card.copy(alpha = 0.92f))
                    .border(2.dp, Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.82f), RoundedCornerShape(18.dp))
                    .padding(6.dp)
            ) {
                if (albumDiscSeed == null) {
                    // Jewel case that physically swings open: liner notes inside the cover, disc in the tray
                    OpeningJewelCase(
                        collection = collection,
                        artworkCache = artworkCache,
                        playlistCoverStyle = playlistCoverStyle,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp)
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "TRACKS",
                        style = SunMonoTinyStyle,
                        color = colors.secondaryInk
                    )

                    if (onMoveTrack != null && collection.tracks.size > 1) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (reorderMode) colors.accent else colors.segmentTrack)
                                .clickable { reorderMode = !reorderMode }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapVert,
                                contentDescription = "Reorder tracks",
                                tint = if (reorderMode) colors.accentTextDark else colors.ink,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (reorderMode) "DONE" else "REORDER",
                                style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                                color = if (reorderMode) colors.accentTextDark else colors.ink
                            )
                        }
                    }
                }

                // Tracklist inside the unified translucent jewel case tray
                if (collection.tracks.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No songs in this collection yet.",
                            color = colors.secondaryInk
                        )
                    }
                } else {
                    collection.tracks.forEachIndexed { index, track ->
                        val isActive = track.id == activeTrackId
                        TrackRow(
                            trackNumber = if (collection.kind == CollectionKind.PLAYLIST) (index + 1) else (track.trackNumber ?: (index + 1)),
                            track = track,
                            isActive = isActive,
                            playlistCount = playlistCountByTrackId[track.id] ?: 0,
                            showReorderControls = reorderMode && onMoveTrack != null,
                            canMoveUp = onMoveTrack != null && index > 0,
                            canMoveDown = onMoveTrack != null && index < collection.tracks.lastIndex,
                            onMoveUp = onMoveTrack?.let { fn -> { fn(index, index - 1) } },
                            onMoveDown = onMoveTrack?.let { fn -> { fn(index, index + 1) } },
                            onClick = { onPlayFromIndex(index) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onEditTags = { onEditTags(track) },
                            onDownloadTrack = onDownloadTrack?.let { fn -> { fn(track) } },
                            onRemoveFromPlaylist = onRemoveFromPlaylist?.let { fn -> { fn(track) } }
                        )
                        if (index < collection.tracks.lastIndex) {
                            HorizontalDivider(
                                color = colors.cardBorder,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Delete Playlist Confirmation Dialog
    if (showDeleteConfirm && onDeletePlaylist != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.card,
            title = { Text("Delete Playlist?", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Delete \"${collection.title}\"? The songs themselves will remain in your library.",
                    color = colors.secondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeletePlaylist()
                    }
                ) {
                    Text("Delete", color = colors.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }

    // Rename Playlist Dialog
    if (showRenameDialog && onRenamePlaylist != null) {
        var nameInput by remember(collection.title) { mutableStateOf(collection.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = colors.card,
            title = { Text("Rename Playlist", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.isNotBlank(),
                    onClick = {
                        onRenamePlaylist(nameInput.trim())
                        showRenameDialog = false
                    }
                ) {
                    Text("Save", color = colors.accent, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }

    // Playlist CD-R Cover Style Picker Dialog
    if (showCoverStyleDialog && onChangeCoverStyle != null) {
        val currentStyle = PlaylistCoverStyle.fromWire(playlistCoverStyle)
        AlertDialog(
            onDismissRequest = { showCoverStyleDialog = false },
            containerColor = colors.card,
            title = { Text("CD-R Disc Finish", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaylistCoverStyle.entries.forEach { style ->
                        val selected = style == currentStyle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) colors.accentSoft else colors.segmentTrack.copy(alpha = 0.55f))
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) colors.accent else colors.cardBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable {
                                    onChangeCoverStyle(style.wireValue)
                                    showCoverStyleDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PrintableCdrDisc(
                                title = collection.title,
                                isFavorites = false,
                                coverStyle = style.wireValue,
                                size = 44.dp
                            )
                            Text(
                                text = style.label,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = colors.ink,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Text(
                                    text = "ACTIVE",
                                    style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                                    color = colors.accent
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCoverStyleDialog = false }) {
                    Text("Close", color = colors.secondaryInk)
                }
            }
        )
    }
}

@Composable
private fun TrackRow(
    trackNumber: Int,
    track: Track,
    isActive: Boolean,
    playlistCount: Int,
    showReorderControls: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onEditTags: () -> Unit,
    onDownloadTrack: (() -> Unit)?,
    onRemoveFromPlaylist: (() -> Unit)?
) {
    val colors = LocalSunColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isActive) colors.accentSoft.copy(alpha = 0.55f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 2.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = trackNumber.toString().padStart(2, '0'),
            style = SunMonoTinyStyle,
            color = if (isActive) colors.accent else colors.mutedInk,
            modifier = Modifier.width(28.dp)
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = buildString {
                append(track.artist)
                track.technicalBadge?.let { append(" · $it") }
                if (track.effectiveGenre != "Unknown") append(" · ${track.effectiveGenre}")
            }
            Text(
                text = meta,
                fontSize = 12.sp,
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showReorderControls) {
            IconButton(
                onClick = { onMoveUp?.invoke() },
                enabled = canMoveUp,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowUpward,
                    contentDescription = "Move up",
                    tint = if (canMoveUp) colors.ink else colors.mutedInk.copy(alpha = 0.35f),
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = { onMoveDown?.invoke() },
                enabled = canMoveDown,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = "Move down",
                    tint = if (canMoveDown) colors.ink else colors.mutedInk.copy(alpha = 0.35f),
                    modifier = Modifier.size(19.dp)
                )
            }
            return
        }

        Text(
            text = ArtistCredits.formatDuration(track.durationMs),
            style = SunMonoTinyStyle,
            color = colors.secondaryInk,
            modifier = Modifier.padding(horizontal = 6.dp)
        )

        if ((track.source == com.sunmusic.app.core.model.TrackSource.MEDIA_SERVER ||
                track.source == com.sunmusic.app.core.model.TrackSource.PLEX) && onDownloadTrack != null
        ) {
            val isDownloaded = track.relativePath.isNotBlank()
            IconButton(
                onClick = onDownloadTrack,
                enabled = !isDownloaded,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isDownloaded) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                    contentDescription = if (isDownloaded) "Downloaded offline" else "Download song",
                    tint = if (isDownloaded) colors.accent else colors.mutedInk,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = if (track.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = if (track.favorite) "Remove favorite" else "Favorite",
                tint = if (track.favorite) colors.accent else colors.mutedInk,
                modifier = Modifier.size(18.dp)
            )
        }

        // Inline Add / In-Playlist button with active highlight + playlist count badge
        val inPlaylist = playlistCount > 0
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .clickable(onClick = onAddToPlaylist),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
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
                        "In $playlistCount ${if (playlistCount == 1) "playlist" else "playlists"}"
                    } else {
                        "Add to playlist"
                    },
                    tint = if (inPlaylist) colors.accent else colors.mutedInk,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (inPlaylist) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 1.dp, y = (-1).dp)
                        .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                        .clip(CircleShape)
                        .background(colors.pillDark)
                        .border(1.dp, colors.card, CircleShape)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = playlistCount.toString(),
                        style = SunMonoTinyStyle.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.sp
                        ),
                        color = colors.pillDarkContent
                    )
                }
            }
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track actions",
                    tint = colors.secondaryInk,
                    modifier = Modifier.size(19.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = colors.card
            ) {
                DropdownMenuItem(
                    text = { Text("Play Next", color = colors.ink) },
                    leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null, tint = colors.ink) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Add to Queue", color = colors.ink) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = colors.ink) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (inPlaylist) {
                                "In $playlistCount ${if (playlistCount == 1) "Playlist" else "Playlists"}"
                            } else {
                                "Add to Playlist"
                            },
                            color = if (inPlaylist) colors.accent else colors.ink,
                            fontWeight = if (inPlaylist) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (inPlaylist) {
                                Icons.AutoMirrored.Rounded.PlaylistAddCheck
                            } else {
                                Icons.AutoMirrored.Rounded.PlaylistAdd
                            },
                            contentDescription = null,
                            tint = if (inPlaylist) colors.accent else colors.ink
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    }
                )
                if (canMoveUp && onMoveUp != null) {
                    DropdownMenuItem(
                        text = { Text("Move Up", color = colors.ink) },
                        leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null, tint = colors.ink) },
                        onClick = {
                            menuExpanded = false
                            onMoveUp()
                        }
                    )
                }
                if (canMoveDown && onMoveDown != null) {
                    DropdownMenuItem(
                        text = { Text("Move Down", color = colors.ink) },
                        leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null, tint = colors.ink) },
                        onClick = {
                            menuExpanded = false
                            onMoveDown()
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Edit Tags / Genre", color = colors.ink) },
                    leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = colors.ink) },
                    onClick = {
                        menuExpanded = false
                        onEditTags()
                    }
                )
                if (track.source == com.sunmusic.app.core.model.TrackSource.MEDIA_SERVER && onDownloadTrack != null) {
                    val isDownloaded = track.relativePath.isNotBlank()
                    DropdownMenuItem(
                        text = { Text(if (isDownloaded) "Re-download Offline Copy" else "Download for Offline", color = colors.ink) },
                        leadingIcon = {
                            Icon(
                                if (isDownloaded) Icons.Rounded.CloudDone else Icons.Rounded.CloudDownload,
                                null,
                                tint = colors.accent
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDownloadTrack()
                        }
                    )
                }
                if (onRemoveFromPlaylist != null) {
                    DropdownMenuItem(
                        text = { Text("Remove from Playlist", color = colors.danger) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = colors.danger) },
                        onClick = {
                            menuExpanded = false
                            onRemoveFromPlaylist()
                        }
                    )
                }
            }
        }
    }
}
