package com.sunmusic.app.core.stats

import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.StatsTimeframe
import com.sunmusic.app.core.model.Track
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

data class RankedStat(
    val name: String,
    val subtitle: String = "",
    val playCount: Int,
    val totalDurationMs: Long,
    val sharePercent: Int
)

data class ListeningDayCell(
    val date: LocalDate,
    val playCount: Int,
    val isFuture: Boolean = false
)

data class HeatmapMonthLabel(
    val label: String,
    val columnIndex: Int
)

data class StatsSummary(
    val timeframe: StatsTimeframe,
    val totalMinutes: Int,
    val songsPlayed: Int,
    val currentDayStreak: Int,
    val topArtist: RankedStat?,
    val topArtists: List<RankedStat>,
    val topGenres: List<RankedStat>,
    val topTracks: List<RankedStat>,
    val activeDaysInYear: Int,
    val totalDaysInHeatmap: Int,
    val heatmapColumns: Int,
    val heatmapMonthLabels: List<HeatmapMonthLabel>,
    val listeningDaysGrid: List<ListeningDayCell>,
    val recentSessions: List<ListenSession>
)

object StatsCalculator {

    private fun isActiveListeningSession(session: ListenSession): Boolean =
        session.countsForStats

    private fun pickDisplayLabel(labels: List<String>): String {
        val counts = labels.groupingBy { it }.eachCount()
        return counts.entries.maxWith(
            compareBy<Map.Entry<String, Int>> { (label, _) ->
                val hasUpper = label.any { it.isUpperCase() }
                val hasLower = label.any { it.isLowerCase() }
                when {
                    hasUpper && hasLower -> 2
                    hasUpper -> 1
                    else -> 0
                }
            }.thenBy { it.value }
                .thenByDescending { it.key }
        ).key
    }

    fun compute(
        sessions: List<ListenSession>,
        timeframe: StatsTimeframe,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): StatsSummary {
        val cutoffMillis = nowMillis - timeframe.days * 86_400_000L
        val nonFutureSessions = sessions.filter { it.startedAt <= nowMillis }
        val filtered = nonFutureSessions.filter { it.startedAt in cutoffMillis..nowMillis }
        val qualified = filtered.filter { it.countsForStats }

        val totalMs = qualified.sumOf { it.durationHeardMs.coerceAtLeast(0L) }
        val totalMinutes = ((totalMs + 30_000L) / 60_000L).toInt()
        val songsPlayed = qualified.size

        // Compute LocalDate once per active session and unify active-day predicate for both streak & heatmap
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val countsByDay = HashMap<LocalDate, Int>()
        for (session in nonFutureSessions) {
            if (isActiveListeningSession(session)) {
                val date = Instant.ofEpochMilli(session.startedAt).atZone(zoneId).toLocalDate()
                countsByDay[date] = (countsByDay[date] ?: 0) + 1
            }
        }

        val streak = computeStreak(countsByDay.keys, today)

        // Top artists (case-insensitive grouping)
        val totalPlaysFloat = songsPlayed.coerceAtLeast(1).toFloat()
        val topArtists = qualified
            .groupBy { it.artist.trim().ifEmpty { "Unknown Artist" }.lowercase() }
            .values
            .map { list ->
                val displayName = pickDisplayLabel(list.map { it.artist.trim().ifEmpty { "Unknown Artist" } })
                RankedStat(
                    name = displayName,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    sharePercent = ((list.size / totalPlaysFloat) * 100f).toInt().coerceIn(0, 100)
                )
            }
            .sortedWith(
                compareByDescending<RankedStat> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        // Top genres (using valid snapshotted effectiveGenre, case-insensitive grouping; unknown genres omitted)
        val knownGenreSessions = qualified.filter { Track.isValidGenreTag(it.effectiveGenre) }
        val knownGenreTotalFloat = knownGenreSessions.size.coerceAtLeast(1).toFloat()
        val topGenres = knownGenreSessions
            .groupBy { it.effectiveGenre.trim().lowercase() }
            .values
            .map { list ->
                val displayName = pickDisplayLabel(list.map { it.effectiveGenre.trim() })
                RankedStat(
                    name = displayName,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    sharePercent = ((list.size / knownGenreTotalFloat) * 100f).toInt().coerceIn(0, 100)
                )
            }
            .sortedWith(
                compareByDescending<RankedStat> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        // Top tracks (case-insensitive grouping)
        val topTracks = qualified
            .groupBy { "${it.trackTitle.trim().lowercase()}::${it.artist.trim().lowercase()}" }
            .values
            .map { list ->
                val titleLabel = pickDisplayLabel(list.map { it.trackTitle.trim().ifEmpty { "Untitled" } })
                val artistLabel = pickDisplayLabel(list.map { it.artist.trim().ifEmpty { "Unknown Artist" } })
                RankedStat(
                    name = titleLabel,
                    subtitle = artistLabel,
                    playCount = list.size,
                    totalDurationMs = list.sumOf { it.durationHeardMs.coerceAtLeast(0L) },
                    sharePercent = ((list.size / totalPlaysFloat) * 100f).toInt().coerceIn(0, 100)
                )
            }
            .sortedWith(
                compareByDescending<RankedStat> { it.playCount }
                    .thenByDescending { it.totalDurationMs }
                    .thenBy { it.name }
            )

        // Calendar-week-aligned 365-day listening heatmap ending on today (covers all 12 months including Nov & Dec)
        val windowDays = 365
        val windowStart = today.minusDays((windowDays - 1).toLong())
        val gridStart = windowStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val gridEnd = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        val totalGridCells = (java.time.temporal.ChronoUnit.DAYS.between(gridStart, gridEnd).toInt() + 1)
        val totalCols = (totalGridCells / 7).coerceAtLeast(1)

        val grid = (0 until totalGridCells).map { offset ->
            val date = gridStart.plusDays(offset.toLong())
            val isFuture = date.isAfter(today)
            val isBeforeWindow = date.isBefore(windowStart)
            ListeningDayCell(
                date = date,
                playCount = if (isFuture || isBeforeWindow) 0 else (countsByDay[date] ?: 0),
                isFuture = isFuture || isBeforeWindow
            )
        }
        val activeDays = grid.count { !it.isFuture && it.playCount > 0 }

        // Place every month label at the exact column where day 1 of that month falls (guaranteed all 12 months!)
        val monthLabels = mutableListOf<HeatmapMonthLabel>()
        for (col in 0 until totalCols) {
            val weekStartIdx = col * 7
            val weekDays = (0 until 7).mapNotNull { row ->
                grid.getOrNull(weekStartIdx + row)?.takeIf { !it.isFuture }
            }
            if (weekDays.isEmpty()) continue
            val firstOfMonth = weekDays.firstOrNull { it.date.dayOfMonth == 1 }
            if (firstOfMonth != null) {
                val label = firstOfMonth.date.month.getDisplayName(TextStyle.SHORT, Locale.US).uppercase()
                monthLabels += HeatmapMonthLabel(label = label, columnIndex = col)
            }
        }
        // Only prepend column 0's partial starting month if there is room (>= 3 columns before the next month)
        val firstColDay = (0 until 7).mapNotNull { row -> grid.getOrNull(row)?.takeIf { !it.isFuture } }.firstOrNull()
        if (firstColDay != null && (monthLabels.isEmpty() || monthLabels.first().columnIndex >= 3)) {
            val label = firstColDay.date.month.getDisplayName(TextStyle.SHORT, Locale.US).uppercase()
            monthLabels.add(0, HeatmapMonthLabel(label = label, columnIndex = 0))
        }

        return StatsSummary(
            timeframe = timeframe,
            totalMinutes = totalMinutes,
            songsPlayed = songsPlayed,
            currentDayStreak = streak,
            topArtist = topArtists.firstOrNull(),
            topArtists = topArtists.take(8),
            topGenres = topGenres.take(8),
            topTracks = topTracks.take(8),
            activeDaysInYear = activeDays,
            totalDaysInHeatmap = windowDays,
            heatmapColumns = totalCols,
            heatmapMonthLabels = monthLabels,
            listeningDaysGrid = grid,
            recentSessions = nonFutureSessions.filter { it.countsForStats }.sortedByDescending { it.startedAt }.take(25)
        )
    }

    private fun computeStreak(activeDays: Set<LocalDate>, today: LocalDate): Int {
        if (activeDays.isEmpty()) return 0
        var cursor = when {
            today in activeDays -> today
            today.minusDays(1) in activeDays -> today.minusDays(1)
            else -> return 0
        }
        var streak = 0
        while (cursor in activeDays) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }
}
