package com.sunmusic.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import com.sunmusic.app.ui.components.rememberArtworkBitmap
import com.sunmusic.app.ui.constellation.SpaceStatsBackgroundContainer
import com.sunmusic.app.ui.constellation.SpaceTheme
import com.sunmusic.app.ui.constellation.spaceSunColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.SpaceStatsBackground
import com.sunmusic.app.core.model.StatsTimeframe
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.stats.ListeningDayCell
import com.sunmusic.app.core.stats.RankedStat
import com.sunmusic.app.core.stats.StatsCalculator
import com.sunmusic.app.core.stats.YearlyRecap
import com.sunmusic.app.core.stats.YearlyRecapCalculator
import com.sunmusic.app.ui.components.AdaptiveSections
import com.sunmusic.app.ui.components.SectionColumn
import com.sunmusic.app.ui.components.SunRootHeader
import com.sunmusic.app.ui.nowplaying.CdDiscGraphic
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StatsScreen(
    sessions: List<ListenSession>,
    artworkCache: ArtworkCache,
    artistArtworkByName: Map<String, String?> = emptyMap(),
    trackGenreById: Map<String, String> = emptyMap(),
    savedRecaps: List<YearlyRecap> = emptyList(),
    previewYearlyRecapEarly: Boolean = false,
    onOpenYearlyRecap: (YearlyRecap) -> Unit = {},
    onImportStandaloneRecap: () -> Unit = {},
    onPlaySession: (ListenSession) -> Unit = {},
    bottomPaddingDp: Int,
    /** The constellation look: starry background, glass cards, star trails and a star chart of days. */
    spaceStyle: Boolean = false,
    spaceStatsBackground: SpaceStatsBackground = SpaceStatsBackground.GALAXY,
    reducedMotion: Boolean = false
) {
    val resolvedSessions = remember(sessions, trackGenreById) {
        if (trackGenreById.isEmpty()) sessions
        else sessions.map { s ->
            if (Track.isValidGenreTag(s.effectiveGenre)) s
            else {
                val liveGenre = trackGenreById[s.trackId]
                if (Track.isValidGenreTag(liveGenre)) s.copy(effectiveGenre = liveGenre!!) else s
            }
        }
    }
    if (spaceStyle) {
        val base = LocalSunColors.current
        CompositionLocalProvider(
            LocalSunColors provides spaceSunColors(base).copy(card = SpaceGlassCard),
            LocalStatsSpace provides true
        ) {
            SpaceStatsBackgroundContainer(
                style = spaceStatsBackground,
                modifier = Modifier.fillMaxSize(),
                reducedMotion = reducedMotion,
                underStatusBar = true
            ) {
                StatsContent(resolvedSessions, artworkCache, artistArtworkByName, savedRecaps, previewYearlyRecapEarly, onOpenYearlyRecap, onImportStandaloneRecap, onPlaySession, bottomPaddingDp)
            }
        }
    } else {
        StatsContent(resolvedSessions, artworkCache, artistArtworkByName, savedRecaps, previewYearlyRecapEarly, onOpenYearlyRecap, onImportStandaloneRecap, onPlaySession, bottomPaddingDp)
    }
}

/** Dark glass for cards on the starry background: a little of the sky shows through, text stays readable. */
private val SpaceGlassCard = Color(0xE60A0A10)

/** True inside the space-styled stats screen. */
private val LocalStatsSpace = staticCompositionLocalOf { false }

@Composable
private fun StatsContent(
    sessions: List<ListenSession>,
    artworkCache: ArtworkCache,
    artistArtworkByName: Map<String, String?>,
    savedRecaps: List<YearlyRecap>,
    previewYearlyRecapEarly: Boolean,
    onOpenYearlyRecap: (YearlyRecap) -> Unit,
    onImportStandaloneRecap: () -> Unit,
    onPlaySession: (ListenSession) -> Unit,
    bottomPaddingDp: Int
) {
    val colors = LocalSunColors.current
    val space = LocalStatsSpace.current
    var timeframe by rememberSaveable { mutableStateOf(StatsTimeframe.MONTH) }
    var selectedDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    var showAllRecent by rememberSaveable { mutableStateOf(false) }

    val today = java.time.LocalDate.now()
    val currentYearUnlocked = remember(today, previewYearlyRecapEarly) {
        YearlyRecapCalculator.isYearUnlocked(today.year, today, previewYearlyRecapEarly)
    }
    val unlockedRecaps = remember(savedRecaps, today, previewYearlyRecapEarly) {
        savedRecaps
            .filter { it.hasActivity && YearlyRecapCalculator.isYearUnlocked(it.year, today, previewYearlyRecapEarly) }
            .sortedByDescending { it.year }
    }

    // Synchronous fast-path for small histories avoids an empty first frame; larger histories
    // compute off the Main thread so switching timeframes never drops frames.
    val initialSummary = remember {
        if (sessions.size <= 500) {
            StatsCalculator.compute(sessions, timeframe)
        } else {
            StatsCalculator.compute(emptyList(), timeframe)
        }
    }
    val summary by produceState(
        initialValue = initialSummary,
        sessions,
        timeframe
    ) {
        value = withContext(Dispatchers.Default) {
            StatsCalculator.compute(sessions, timeframe)
        }
    }
    val selectedHeatmapCell = remember(selectedDateIso, summary.listeningDaysGrid) {
        selectedDateIso?.let { iso ->
            summary.listeningDaysGrid.firstOrNull { !it.isFuture && it.date.toString() == iso }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compactHeader = maxHeight < 420.dp
        Column(modifier = Modifier.fillMaxSize()) {
            SunRootHeader(title = "Stats", compact = compactHeader)

            AdaptiveSections(
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = bottomPaddingDp.dp + 24.dp
                ),
                spacing = 16.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {

        // YEAR IN REVIEW (WRAPPED) BANNER
        item(column = SectionColumn.SPAN, key = "yearly_recap_banner") {
            YearlyRecapBannerCard(
                currentYear = today.year,
                currentYearUnlocked = currentYearUnlocked,
                unlockedRecaps = unlockedRecaps,
                onOpenRecap = onOpenYearlyRecap,
                onImportRecap = onImportStandaloneRecap
            )
        }

        // WEEK | MONTH | YEAR segmented pill (matching 14-stats-portrait.png)
        item(column = SectionColumn.SPAN, key = "timeframe") {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.segmentTrack)
                    .selectableGroup()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                StatsTimeframe.entries.forEach { tf ->
                    val selected = tf == timeframe
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (selected) colors.pillDark else Color.Transparent)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { timeframe = tf }
                            )
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tf.label,
                            style = SunMonoMicroStyle.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) colors.pillDarkContent else colors.ink,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 3 Metric Summary Cards: MINUTES, SONGS PLAYED, DAY STREAK
        item(column = SectionColumn.LEFT, key = "metrics") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    value = formatMetricCount(summary.totalMinutes),
                    label = "MINUTES",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    value = formatMetricCount(summary.songsPlayed),
                    label = "SONGS PLAYED",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    value = formatMetricCount(summary.currentDayStreak),
                    label = "DAY STREAK",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // TOP ARTIST Spotlight Card
        summary.topArtist?.let { top ->
            item(column = SectionColumn.LEFT, key = "top_artist") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (space) {
                        StarPortrait(artistArtworkByName[top.name.trim().lowercase()], artworkCache, top.name, 76.dp)
                    } else {
                        CdDiscGraphic(
                            seed = top.name,
                            artworkKey = artistArtworkByName[top.name.trim().lowercase()],
                            artworkCache = artworkCache,
                            size = 76.dp,
                            rotationDegrees = 0f
                        )
                    }
                    Spacer(modifier = Modifier.width(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "TOP ARTIST",
                            style = SunMonoTinyStyle,
                            color = colors.secondaryInk
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = top.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "${top.playCount} PLAYS  ·  ${top.sharePercent}% OF LISTENING",
                            style = SunMonoTinyStyle,
                            color = colors.secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // TOP ARTISTS bar breakdown card
        if (summary.topArtists.isNotEmpty()) {
            item(column = SectionColumn.LEFT, key = "top_artists") {
                RankedBarCard(
                    header = "TOP ARTISTS",
                    items = summary.topArtists
                )
            }
        }

        // TOP GENRES bar breakdown card
        if (summary.topGenres.isNotEmpty()) {
            item(column = SectionColumn.RIGHT, key = "top_genres") {
                RankedBarCard(
                    header = "TOP GENRES",
                    items = summary.topGenres
                )
            }
        }

        // TOP TRACKS bar breakdown card
        if (summary.topTracks.isNotEmpty()) {
            item(column = SectionColumn.RIGHT, key = "top_tracks") {
                RankedBarCard(
                    header = "TOP TRACKS",
                    items = summary.topTracks
                )
            }
        }

        // LISTENING DAYS 365-day calendar-aligned heatmap card
        item(column = SectionColumn.RIGHT, priority = -1, key = "listening_days") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.card)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
                    .padding(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LISTENING DAYS",
                        style = SunMonoMicroStyle,
                        color = colors.secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${summary.activeDaysInYear} OF ${summary.totalDaysInHeatmap} DAYS",
                        style = SunMonoTinyStyle,
                        color = colors.secondaryInk,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Column-aligned month header strip with minimum horizontal spacing so labels never collide
                val totalCols = summary.heatmapColumns.coerceAtLeast(1)
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 16.dp)
                ) {
                    val labelWidthReserve = (24f * fontScale).dp
                    val minGapDp = (28f * fontScale).dp
                    val usableWidth = (maxWidth - labelWidthReserve).coerceAtLeast(1.dp)
                    var lastPlacedX = (-1000).dp
                    summary.heatmapMonthLabels.forEach { month ->
                        val frac = (month.columnIndex.toFloat() / totalCols.toFloat()).coerceIn(0f, 1f)
                        val xOffset = (maxWidth * frac).coerceAtMost(usableWidth)
                        if (xOffset >= lastPlacedX + minGapDp) {
                            lastPlacedX = xOffset
                            Text(
                                text = month.label,
                                style = SunMonoTinyStyle.copy(fontSize = 8.sp, letterSpacing = 0.2.sp),
                                color = colors.mutedInk,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.offset(x = xOffset)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Calendar-aligned columns x 7 rows (Sun..Sat) interactive heatmap canvas
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .pointerInput(summary.listeningDaysGrid, totalCols) {
                            detectTapGestures { offset ->
                                val rows = 7
                                val cols = totalCols
                                val gap = 1.8.dp.toPx()
                                val cellW = (size.width - gap * (cols - 1)) / cols
                                val cellH = (size.height - gap * (rows - 1)) / rows
                                val col = (offset.x / (cellW + gap)).toInt().coerceIn(0, cols - 1)
                                val row = (offset.y / (cellH + gap)).toInt().coerceIn(0, rows - 1)
                                val idx = col * rows + row
                                val tapped = summary.listeningDaysGrid.getOrNull(idx)
                                if (tapped != null && !tapped.isFuture) {
                                    selectedDateIso = if (selectedHeatmapCell?.date == tapped.date) null else tapped.date.toString()
                                }
                            }
                        }
                ) {
                    val rows = 7
                    val cols = totalCols
                    val gap = 1.8.dp.toPx()
                    val cellW = (size.width - gap * (cols - 1)) / cols
                    val cellH = (size.height - gap * (rows - 1)) / rows
                    val radius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())

                    if (space) {
                        drawDayStars(summary.listeningDaysGrid, rows, cols, cellW, cellH, gap, selectedHeatmapCell?.date)
                        return@Canvas
                    }
                    summary.listeningDaysGrid.forEachIndexed { idx, cell ->
                        if (cell.isFuture) return@forEachIndexed
                        val col = idx / rows
                        val row = idx % rows
                        if (col < cols) {
                            val isSelected = selectedHeatmapCell?.date == cell.date
                            val cellColor = when {
                                isSelected -> colors.ink
                                cell.playCount <= 0 -> colors.segmentTrack
                                cell.playCount <= 2 -> colors.accent.copy(alpha = 0.45f)
                                cell.playCount <= 5 -> colors.accent.copy(alpha = 0.75f)
                                else -> colors.accent
                            }
                            drawRoundRect(
                                color = cellColor,
                                topLeft = Offset(col * (cellW + gap), row * (cellH + gap)),
                                size = Size(cellW, cellH),
                                cornerRadius = radius
                            )
                        }
                    }
                }

                selectedHeatmapCell?.let { sel ->
                    Spacer(modifier = Modifier.height(8.dp))
                    val fmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US) }
                    val playWord = if (sel.playCount == 1) "PLAY" else "PLAYS"
                    Text(
                        text = "${sel.date.format(fmt).uppercase()}  ·  ${sel.playCount} $playWord",
                        style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                        color = colors.accentInk
                    )
                }
            }
        }

        // RECENT ACTIVITY card (expandable + tap-to-play)
        if (summary.recentSessions.isNotEmpty()) {
            val visibleRecent = if (showAllRecent) summary.recentSessions else summary.recentSessions.take(8)
            item(column = SectionColumn.LEFT, key = "recent_history") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RECENT HISTORY",
                            style = SunMonoMicroStyle,
                            color = colors.secondaryInk
                        )
                        if (summary.recentSessions.size > 8) {
                            Text(
                                text = if (showAllRecent) "SHOW LESS" else "SHOW ALL (${summary.recentSessions.size})",
                                style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                                color = colors.accentInk,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showAllRecent = !showAllRecent }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    visibleRecent.forEachIndexed { idx, session ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPlaySession(session) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = session.trackTitle,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = colors.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = if (Track.isValidGenreTag(session.effectiveGenre)) {
                                    "${session.artist} · ${session.effectiveGenre}"
                                } else {
                                    session.artist
                                }
                                Text(
                                    text = subtitle,
                                    fontSize = 12.sp,
                                    color = colors.secondaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = ArtistCredits.formatDuration(session.durationHeardMs),
                                style = SunMonoTinyStyle,
                                color = colors.mutedInk,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (idx < visibleRecent.lastIndex) {
                            HorizontalDivider(color = colors.cardBorder)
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
private fun YearlyRecapBannerCard(
    currentYear: Int,
    currentYearUnlocked: Boolean,
    unlockedRecaps: List<YearlyRecap>,
    onOpenRecap: (YearlyRecap) -> Unit,
    onImportRecap: () -> Unit
) {
    val colors = LocalSunColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.accentInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = "Year in Review",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.ink
                    )
                    Text(
                        text = when {
                            unlockedRecaps.isNotEmpty() -> "Tap a year to replay your Recap story"
                            currentYearUnlocked -> "Play a few songs to build your $currentYear Recap"
                            else -> "$currentYear Recap unlocks in December (or enable early preview in Settings)"
                        },
                        fontSize = 12.sp,
                        color = colors.secondaryInk
                    )
                }
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.segmentTrack)
                    .clickable(onClick = onImportRecap)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Import recap",
                    tint = colors.ink,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Import",
                    style = SunMonoTinyStyle.copy(fontWeight = FontWeight.Bold),
                    color = colors.ink
                )
            }
        }

        if (unlockedRecaps.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                unlockedRecaps.forEachIndexed { idx, recap ->
                    val isPrimary = idx == 0
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isPrimary) colors.pillDark else colors.accentSoft)
                            .clickable { onOpenRecap(recap) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${recap.year}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = if (isPrimary) colors.pillDarkContent else colors.ink
                        )
                        Text(
                            text = "${recap.totalMinutes}m",
                            style = SunMonoTinyStyle,
                            color = if (isPrimary) colors.pillDarkContent.copy(alpha = 0.78f) else colors.secondaryInk
                        )
                    }
                }
            }
        }
    }
}

private fun formatMetricCount(value: Int): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000f)
    value >= 10_000 -> String.format(Locale.US, "%.1fk", value / 1_000f)
    else -> value.toString()
}

@Composable
private fun MetricTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 10.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = value,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = colors.ink,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(fontSize = 9.sp, letterSpacing = 0.3.sp),
            color = colors.secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RankedBarCard(
    header: String,
    items: List<RankedStat>
) {
    val colors = LocalSunColors.current
    val space = LocalStatsSpace.current
    val maxPlays = items.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = header,
            style = SunMonoMicroStyle,
            color = colors.secondaryInk
        )

        items.forEach { stat ->
            val frac = (stat.playCount.toFloat() / maxPlays.toFloat()).coerceIn(0.08f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(0.45f)) {
                    Text(
                        text = stat.name,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (stat.subtitle.isNotBlank()) {
                        Text(
                            text = stat.subtitle,
                            fontSize = 12.sp,
                            color = colors.secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                if (space) {
                    StarTrail(frac, Modifier.weight(0.55f).height(14.dp))
                } else Box(
                    modifier = Modifier
                        .weight(0.55f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.segmentTrack)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(frac)
                            .height(10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.accent)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stat.playCount.toString(),
                    style = SunMonoTinyStyle.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.2.sp
                    ),
                    color = colors.secondaryInk,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 32.dp)
                )
            }
        }
    }
}



/** A ranking bar as a star's trail: a faint path, a glowing streak, and a bright star at its head. */
@Composable
private fun StarTrail(frac: Float, modifier: Modifier) {
    Canvas(modifier) {
        val y = size.height / 2f
        val end = size.width * frac
        drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        drawLine(
            Brush.horizontalGradient(listOf(Color.Transparent, SpaceTheme.accent.copy(alpha = 0.55f), SpaceTheme.accentSoft), startX = 0f, endX = end),
            Offset(0f, y), Offset(end, y), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round
        )
        val r = 6.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.6f), Color.Transparent), center = Offset(end, y), radius = r * 1.6f), r * 1.6f, Offset(end, y))
        drawCircle(Color.White, 2.dp.toPx(), Offset(end, y))
    }
}

/**
 * Listening days as a star chart: each day is a star, brighter and bigger the more you played;
 * quiet days are faint pinpoints, and the selected day gets a ring.
 */
private fun DrawScope.drawDayStars(
    grid: List<ListeningDayCell>, rows: Int, cols: Int, cellW: Float, cellH: Float, gap: Float, selected: java.time.LocalDate?
) {
    // Sized in dp, not by cell (a year's columns leave each day only a few dp), so bright days can
    // glow past their own cell like real stars
    val dp = 1.dp.toPx()
    grid.forEachIndexed { idx, cell ->
        if (cell.isFuture) return@forEachIndexed
        val col = idx / rows
        val row = idx % rows
        if (col >= cols) return@forEachIndexed
        val c = Offset(col * (cellW + gap) + cellW / 2f, row * (cellH + gap) + cellH / 2f)
        val plays = cell.playCount
        if (plays <= 0) {
            drawCircle(Color.White.copy(alpha = 0.13f), 0.55f * dp, c)
        } else {
            val (core, glow) = when {
                plays <= 2 -> 1.3f to 3.5f
                plays <= 5 -> 1.8f to 5.5f
                else -> 2.4f to 8f
            }
            drawCircle(
                Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = if (plays > 5) 0.7f else 0.5f), Color.Transparent), center = c, radius = glow * dp),
                glow * dp, c
            )
            if (plays > 5) {
                // Diffraction spikes on the brightest days
                val sp = 6f * dp
                drawLine(Color.White.copy(alpha = 0.55f), Offset(c.x - sp, c.y), Offset(c.x + sp, c.y), strokeWidth = 0.6f * dp)
                drawLine(Color.White.copy(alpha = 0.55f), Offset(c.x, c.y - sp), Offset(c.x, c.y + sp), strokeWidth = 0.6f * dp)
            }
            drawCircle(if (plays > 5) Color.White else SpaceTheme.accentSoft, core * dp, c)
        }
        if (cell.date == selected) drawCircle(SpaceTheme.accent, 4.5f * dp, c, style = Stroke(1.dp.toPx()))
    }
}

/** The top artist's picture as a glowing star. */
@Composable
private fun StarPortrait(artworkKey: String?, artworkCache: ArtworkCache, name: String, size: androidx.compose.ui.unit.Dp) {
    val art = rememberArtworkBitmap(artworkCache, artworkKey)
    Box(
        Modifier
            .size(size)
            .drawBehind {
                val glow = this.size.minDimension * 0.5f + 16.dp.toPx()
                drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.45f), Color.Transparent), radius = glow), glow)
            }
            .clip(CircleShape)
            .border(2.dp, SpaceTheme.accentSoft.copy(alpha = 0.7f), CircleShape)
            .background(SpaceTheme.surfaceRaised),
        contentAlignment = Alignment.Center
    ) {
        if (art != null) {
            Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.take(1).uppercase(), style = SpaceTheme.artistTitle, color = SpaceTheme.accent)
        }
    }
}
