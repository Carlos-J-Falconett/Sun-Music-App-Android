package com.sunmusic.app.ui.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.CdJewelCaseCard
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtistDetailScreen(
    artist: ArtistSummary,
    backLabel: String,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    activeTrackId: String? = null,
    playlistCountByTrackId: Map<String, Int> = emptyMap(),
    onBack: () -> Unit,
    onShuffleArtist: () -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onToggleHidden: (Boolean) -> Unit,
    onToggleFavorite: ((Track) -> Unit)? = null,
    onAddToPlaylist: ((Track) -> Unit)? = null,
    onPickPhoto: (() -> Unit)? = null,
    onClearPhoto: (() -> Unit)? = null,
    onOpenRelatedArtist: ((String) -> Unit)? = null,
    onUnlinkMember: ((String, Boolean) -> Unit)? = null
) {
    val colors = LocalSunColors.current
    val albumRows = artist.albums.chunked(2)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = 10.dp,
            bottom = bottomPaddingDp.dp + 24.dp
        )
    ) {
        // Top bar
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
                    if (artist.customArtworkKey != null && onClearPhoto != null) {
                        IconButton(onClick = onClearPhoto) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Reset custom artist photo",
                                tint = colors.secondaryInk,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    IconButton(onClick = { onToggleHidden(!artist.isHidden) }) {
                        Icon(
                            imageVector = if (artist.isHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = if (artist.isHidden) "Show artist on shelf" else "Hide artist from shelf",
                            tint = colors.secondaryInk
                        )
                    }
                }
            }
        }

        // Artist Avatar + Title + Metadata + Shuffle pill
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(92.dp),
                    contentAlignment = Alignment.Center
                ) {
                    SunArtworkSurface(
                        seed = artist.name,
                        artworkKey = artist.representativeArtworkKey,
                        artworkCache = artworkCache,
                        modifier = Modifier
                            .size(88.dp)
                            .shadow(6.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.16f))
                            .clip(CircleShape)
                            .border(2.dp, colors.card, CircleShape)
                            .let { mod ->
                                if (onPickPhoto != null) mod.clickable(onClick = onPickPhoto) else mod
                            }
                    )
                    if (onPickPhoto != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.pillDark)
                                .border(1.5.dp, colors.card, CircleShape)
                                .clickable(onClick = onPickPhoto),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = "Set artist photo",
                                tint = colors.pillDarkContent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (artist.isHidden) "ARTIST · HIDDEN" else "ARTIST",
                    style = SunMonoMicroStyle,
                    color = colors.secondaryInk
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.ink,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                val albumWord = if (artist.albums.size == 1) "ALBUM" else "ALBUMS"
                val metaText = buildString {
                    append("${artist.albums.size} $albumWord")
                    if (artist.yearRangeLabel.isNotEmpty()) {
                        append("  ·  ${artist.yearRangeLabel}")
                    }
                }
                Text(
                    text = metaText,
                    style = SunMonoTinyStyle,
                    color = colors.secondaryInk
                )
                Spacer(modifier = Modifier.height(16.dp))

                // Dark pill Shuffle button
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .background(colors.pillDark)
                        .clickable(onClick = onShuffleArtist)
                        .padding(horizontal = 24.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        tint = colors.pillDarkContent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Shuffle",
                        color = colors.pillDarkContent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }

                // Linked Groups & Members chips
                if (artist.linkedMembers.isNotEmpty() || artist.linkedGroups.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        artist.linkedGroups.forEach { groupName ->
                            RelatedArtistChip(
                                label = "GROUP · $groupName",
                                onClick = { onOpenRelatedArtist?.invoke(groupName) },
                                onRemove = onUnlinkMember?.let { fn -> { fn(groupName, true) } }
                            )
                        }
                        artist.linkedMembers.forEach { memberName ->
                            RelatedArtistChip(
                                label = "MEMBER · $memberName",
                                onClick = { onOpenRelatedArtist?.invoke(memberName) },
                                onRemove = onUnlinkMember?.let { fn -> { fn(memberName, false) } }
                            )
                        }
                    }
                }
            }
        }

        // 2-column angled CD Jewel Case Grid
        items(albumRows) { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                pair.forEachIndexed { colIndex, album ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenAlbum(album) }
                    ) {
                        CdJewelCaseCard(
                            seed = "${album.artist} ${album.title}",
                            artworkKey = album.artworkKey,
                            artworkCache = artworkCache,
                            showLeftSpine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.04f)
                                .rotate(if (colIndex == 0) -0.8f else 0.9f)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = album.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val trackWord = if (album.tracks.size == 1) "TRACK" else "TRACKS"
                        Text(
                            text = "${album.year ?: "----"} · ${album.tracks.size} $trackWord",
                            style = SunMonoTinyStyle,
                            color = colors.secondaryInk
                        )
                    }
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Featured Appearances section (with active highlight, favorite toggle, and playlist count badge)
        if (artist.featuredTracks.isNotEmpty()) {
            item {
                Text(
                    text = "FEATURED APPEARANCES",
                    style = SunMonoMicroStyle,
                    color = colors.secondaryInk,
                    modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)
                )
            }
            items(artist.featuredTracks, key = { it.id }) { track ->
                val isActive = track.id == activeTrackId
                val plCount = playlistCountByTrackId[track.id] ?: 0
                val inPlaylist = plCount > 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isActive) colors.accentSoft.copy(alpha = 0.65f) else colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(14.dp))
                        .clickable { onPlayTrack(track, artist.featuredTracks) }
                        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${track.artist} · ${track.album}",
                            fontSize = 12.sp,
                            color = colors.secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = ArtistCredits.formatDuration(track.durationMs),
                        style = SunMonoTinyStyle,
                        color = colors.secondaryInk,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    if (onToggleFavorite != null) {
                        IconButton(
                            onClick = { onToggleFavorite(track) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (track.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = if (track.favorite) "Remove favorite" else "Favorite",
                                tint = if (track.favorite) colors.accent else colors.mutedInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (onAddToPlaylist != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onAddToPlaylist(track) },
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
                                        "In $plCount ${if (plCount == 1) "playlist" else "playlists"}"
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
                                        text = plCount.toString(),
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
                    }
                }
            }
        }
    }

}

@Composable
private fun RelatedArtistChip(
    label: String,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.accentSoft)
            .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = if (onRemove != null) 6.dp else 10.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onRemove != null) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove link",
                tint = colors.secondaryInk,
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onRemove)
            )
        }
    }
}
