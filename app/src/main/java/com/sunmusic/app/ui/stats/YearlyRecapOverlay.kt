package com.sunmusic.app.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.stats.RecapRankedEntry
import com.sunmusic.app.core.stats.YearlyRecap
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.nowplaying.CdDiscGraphic
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CardGradients = listOf(
    listOf(Color(0xFF2B1C0E), Color(0xFF7D4512), Color(0xFF1A120B)), // 0: Amber-Espresso
    listOf(Color(0xFF2C0E1D), Color(0xFF7C1F4A), Color(0xFF1A0B12)), // 1: Crimson-Plum
    listOf(Color(0xFF0B2233), Color(0xFF1A5A7A), Color(0xFF0A141E)), // 2: Ocean Indigo
    listOf(Color(0xFF0E291D), Color(0xFF1D6B48), Color(0xFF0B1812)), // 3: Emerald-Pine
    listOf(Color(0xFF21143B), Color(0xFF5A379E), Color(0xFF130B22)), // 4: Electric Violet
    listOf(Color(0xFF1E1A14), Color(0xFF473A24), Color(0xFF12100D))  // 5: Editorial Gold-Charcoal
)

@Composable
fun YearlyRecapOverlay(
    recap: YearlyRecap,
    artworkCache: ArtworkCache,
    onExportRecap: (YearlyRecap) -> Unit,
    onSaveTopSongsPlaylist: (YearlyRecap, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val pageCount = 6
    val pagerState = rememberPagerState(pageCount = { pageCount })
    val scope = rememberCoroutineScope()
    var playlistFeedback by remember(recap.year) { mutableStateOf<String?>(null) }
    var savingPlaylist by remember(recap.year) { mutableStateOf(false) }

    val gradientColors = CardGradients[pagerState.currentPage.coerceIn(0, CardGradients.lastIndex)]

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(gradientColors))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Story progress segments (tappable to jump to any card)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(pageCount) { idx ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                            .padding(vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (idx <= pagerState.currentPage) Color.White else Color.White.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
            }

            // Header bar with year badge & close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = if (recap.isFinalized) "${recap.year} RECAP" else "${recap.year} RECAP · LIVE",
                            style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    Text(
                        text = "${pagerState.currentPage + 1} / $pageCount",
                        style = SunMonoTinyStyle,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close recap",
                        tint = Color.White
                    )
                }
            }

            // Swipeable story cards
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> IntroTimeCard(recap)
                    1 -> TopArtistsCard(recap, artworkCache)
                    2 -> TopSongsCard(recap, artworkCache)
                    3 -> AlbumsGenresPeakCard(recap, artworkCache)
                    4 -> PersonalityVibeCard(recap)
                    else -> SummaryPosterCard(
                        recap = recap,
                        savingPlaylist = savingPlaylist,
                        playlistFeedback = playlistFeedback,
                        onSavePlaylist = {
                            if (!savingPlaylist) {
                                savingPlaylist = true
                                onSaveTopSongsPlaylist(recap) { msg ->
                                    playlistFeedback = msg
                                    savingPlaylist = false
                                }
                            }
                        },
                        onExportRecap = { onExportRecap(recap) },
                        onDone = onDismiss
                    )
                }
            }

            // Bottom navigation controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (pagerState.currentPage > 0) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("Back", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.width(72.dp))
                }

                if (pagerState.currentPage < pageCount - 1) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                            .padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Next", color = Color(0xFF15120E), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Icon(Icons.Rounded.ChevronRight, null, tint = Color(0xFF15120E), modifier = Modifier.size(18.dp))
                    }
                } else {
                    Spacer(modifier = Modifier.width(72.dp))
                }
            }
        }
    }
}

@Composable
private fun IntroTimeCard(recap: YearlyRecap) {
    val hours = recap.totalMinutes / 60
    val remMins = recap.totalMinutes % 60
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "YOUR ${recap.year} IN SOUND",
            style = SunMonoMicroStyle,
            color = Color(0xFFFFD48A)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "You listened for",
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White.copy(alpha = 0.85f)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatNumber(recap.totalMinutes),
            fontSize = 68.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-2).sp,
            color = Color.White
        )
        Text(
            text = if (hours > 0) {
                "minutes · that's ${hours}h ${remMins}m of music"
            } else {
                "minutes of music"
            },
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(0xFFFFD48A)
        )
        Spacer(modifier = Modifier.height(28.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RecapMetricTile(
                value = formatNumber(recap.songsPlayed),
                label = "SONGS PLAYED",
                modifier = Modifier.weight(1f)
            )
            RecapMetricTile(
                value = recap.activeDays.toString(),
                label = "ACTIVE DAYS",
                modifier = Modifier.weight(1f)
            )
            RecapMetricTile(
                value = "${recap.longestStreakDays}d",
                label = "BEST STREAK",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "Across ${recap.uniqueArtists} artist(s) and ${recap.uniqueTracks} unique song(s).",
            fontSize = 14.sp,
            color = Color.White.copy(alpha = 0.78f)
        )
    }
}

@Composable
private fun TopArtistsCard(recap: YearlyRecap, artworkCache: ArtworkCache) {
    val top = recap.topArtists.firstOrNull()
    val maxPlays = (top?.playCount ?: 1).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "YOUR #1 ARTIST",
            style = SunMonoMicroStyle,
            color = Color(0xFFFFB2D0)
        )
        Spacer(modifier = Modifier.height(14.dp))
        if (top != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CdDiscGraphic(
                    seed = top.name,
                    artworkKey = top.artworkKey,
                    artworkCache = artworkCache,
                    size = 96.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = top.name,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val mins = ((top.totalDurationMs + 30_000L) / 60_000L).toInt()
                    Text(
                        text = "${top.playCount} plays · $mins min",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFFB2D0)
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "TOP 5 ARTISTS",
                style = SunMonoMicroStyle,
                color = Color.White.copy(alpha = 0.65f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recap.topArtists.take(5).forEachIndexed { idx, entry ->
                    RecapRankedBarRow(
                        rank = idx + 1,
                        entry = entry,
                        fraction = (entry.playCount.toFloat() / maxPlays.toFloat()).coerceIn(0.08f, 1f),
                        accent = Color(0xFFFF9CC2)
                    )
                }
            }
        } else {
            Text("Not enough plays yet to rank artists.", color = Color.White.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun TopSongsCard(recap: YearlyRecap, artworkCache: ArtworkCache) {
    val top = recap.topTracks.firstOrNull()
    val maxPlays = (top?.playCount ?: 1).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "YOUR #1 SONG ON REPEAT",
            style = SunMonoMicroStyle,
            color = Color(0xFF9EE4FF)
        )
        Spacer(modifier = Modifier.height(14.dp))
        if (top != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SunArtworkSurface(
                    seed = "${top.subtitle} ${top.name}",
                    artworkKey = top.artworkKey,
                    artworkCache = artworkCache,
                    modifier = Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = top.name,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (top.subtitle.isNotBlank()) {
                        Text(
                            text = top.subtitle,
                            fontSize = 15.sp,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${top.playCount} plays",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF9EE4FF)
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "TOP 5 SONGS",
                style = SunMonoMicroStyle,
                color = Color.White.copy(alpha = 0.65f)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                recap.topTracks.take(5).forEachIndexed { idx, entry ->
                    RecapRankedBarRow(
                        rank = idx + 1,
                        entry = entry,
                        fraction = (entry.playCount.toFloat() / maxPlays.toFloat()).coerceIn(0.08f, 1f),
                        accent = Color(0xFF7AD8FF)
                    )
                }
            }
        } else {
            Text("Not enough plays yet to rank songs.", color = Color.White.copy(alpha = 0.8f))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlbumsGenresPeakCard(recap: YearlyRecap, artworkCache: ArtworkCache) {
    val peakDayLabel = remember(recap.peakDayIso) {
        runCatching {
            LocalDate.parse(recap.peakDayIso).format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        }.getOrDefault(recap.peakDayIso)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "RECORDS, GENRES & PEAK MOMENTS",
            style = SunMonoMicroStyle,
            color = Color(0xFF9DF2C3)
        )
        Spacer(modifier = Modifier.height(14.dp))

        if (recap.topAlbums.isNotEmpty()) {
            Text(
                text = "TOP ALBUMS",
                style = SunMonoMicroStyle,
                color = Color.White.copy(alpha = 0.68f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                recap.topAlbums.take(5).forEachIndexed { idx, album ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.10f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFF9DF2C3),
                            modifier = Modifier.width(16.dp)
                        )
                        SunArtworkSurface(
                            seed = "${album.subtitle} ${album.name}",
                            artworkKey = album.artworkKey,
                            artworkCache = artworkCache,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = album.name,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (album.subtitle.isNotBlank()) {
                                Text(
                                    text = album.subtitle,
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = "${album.playCount}",
                            style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (recap.topGenres.isNotEmpty()) {
            Text(
                text = "TOP GENRES",
                style = SunMonoMicroStyle,
                color = Color.White.copy(alpha = 0.68f)
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                recap.topGenres.take(5).forEachIndexed { idx, genre ->
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (idx == 0) Color(0xFF9DF2C3) else Color.White.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "${genre.name} · ${genre.playCount}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (idx == 0) Color(0xFF0B2217) else Color.White
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (recap.topAlbums.isEmpty() && recap.topGenres.isEmpty() && recap.peakMonthName.isBlank()) {
            Text(
                text = "Keep listening and tagging genres to populate your top albums, genres, and peak moments.",
                fontSize = 14.sp,
                color = Color.White.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (recap.peakMonthName.isNotBlank()) {
                RecapMetricTile(
                    value = recap.peakMonthName,
                    label = "PEAK MONTH · ${recap.peakMonthPlays} PLAYS",
                    modifier = Modifier.weight(1f)
                )
            }
            if (peakDayLabel.isNotBlank() && recap.peakDayPlays > 0) {
                RecapMetricTile(
                    value = peakDayLabel,
                    label = "PEAK DAY · ${recap.peakDayPlays} PLAYS",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PersonalityVibeCard(recap: YearlyRecap) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = Color(0xFFD5B8FF),
            modifier = Modifier.size(38.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "YOUR ${recap.year} LISTENING VIBE",
            style = SunMonoMicroStyle,
            color = Color(0xFFD5B8FF)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = recap.personalityTitle.ifBlank { "The Golden-Hour Listener" },
            fontSize = 38.sp,
            fontWeight = FontWeight.Black,
            lineHeight = 42.sp,
            color = Color.White
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = recap.personalitySubtitle.ifBlank {
                "Your library stayed in rotation all year long."
            },
            fontSize = 16.sp,
            lineHeight = 23.sp,
            color = Color.White.copy(alpha = 0.86f)
        )
        if (recap.peakTimeOfDayLabel.isNotBlank()) {
            Spacer(modifier = Modifier.height(24.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Column {
                    Text(
                        text = "PEAK LISTENING HOURS",
                        style = SunMonoTinyStyle,
                        color = Color(0xFFD5B8FF)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = recap.peakTimeOfDayLabel,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryPosterCard(
    recap: YearlyRecap,
    savingPlaylist: Boolean,
    playlistFeedback: String?,
    onSavePlaylist: () -> Unit,
    onExportRecap: () -> Unit,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Framed editorial summary poster
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF191612))
                .border(1.5.dp, Color(0xFFFFD48A).copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SUN RECAP · ${recap.year}",
                    style = SunMonoMicroStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color(0xFFFFD48A)
                )
                Text(
                    text = "${formatNumber(recap.totalMinutes)} MIN",
                    style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

            PosterStatLine("TOP ARTIST", recap.topArtists.firstOrNull()?.name ?: "—")
            PosterStatLine(
                "TOP SONG",
                recap.topTracks.firstOrNull()?.let {
                    if (it.subtitle.isNotBlank()) "${it.name} — ${it.subtitle}" else it.name
                } ?: "—"
            )
            PosterStatLine("TOP ALBUM", recap.topAlbums.firstOrNull()?.name ?: "—")
            PosterStatLine("TOP GENRE", recap.topGenres.firstOrNull()?.name ?: "—")
            PosterStatLine("VIBE", recap.personalityTitle.ifBlank { "—" })

            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${recap.songsPlayed} plays", style = SunMonoTinyStyle, color = Color.White.copy(alpha = 0.72f))
                Text("${recap.activeDays} active days", style = SunMonoTinyStyle, color = Color.White.copy(alpha = 0.72f))
                Text("${recap.longestStreakDays}d streak", style = SunMonoTinyStyle, color = Color.White.copy(alpha = 0.72f))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Primary action: Save "Top Songs of YYYY" playlist
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(if (savingPlaylist) Color(0xFFFFD48A).copy(alpha = 0.65f) else Color(0xFFFFD48A))
                .clickable(enabled = !savingPlaylist, onClick = onSavePlaylist)
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = Color(0xFF1A120B), modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (savingPlaylist) "Saving playlist..." else "Save \"Top Songs of ${recap.year}\" Playlist",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = Color(0xFF1A120B)
            )
        }

        if (!playlistFeedback.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = playlistFeedback,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFFFD48A),
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Secondary action: Export standalone portable .sunrecap.json
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.14f))
                .clickable(onClick = onExportRecap)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Rounded.Upload, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Export ${recap.year} Recap (.sunrecap.json)",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = Color.White
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Done",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = Color.White.copy(alpha = 0.8f),
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onDone)
                .padding(horizontal = 24.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun RecapMetricTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Text(
            text = value,
            fontSize = 22.sp,
            fontWeight = FontWeight.Black,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(fontSize = 9.sp),
            color = Color.White.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecapRankedBarRow(
    rank: Int,
    entry: RecapRankedEntry,
    fraction: Float,
    accent: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "#$rank",
                style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                color = accent,
                modifier = Modifier.width(26.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.subtitle.isNotBlank()) {
                    Text(
                        text = entry.subtitle,
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${entry.playCount}",
                style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                color = Color.White.copy(alpha = 0.85f)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
    }
}

@Composable
private fun PosterStatLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(fontSize = 9.sp),
            color = Color.White.copy(alpha = 0.58f)
        )
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatNumber(value: Int): String =
    String.format(Locale.US, "%,d", value)
