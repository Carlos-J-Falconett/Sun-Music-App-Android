package com.sunmusic.app

import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.StatsTimeframe
import com.sunmusic.app.core.stats.StatsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsCalculatorTest {

    @Test
    fun computesTotalsStreakAndTopArtistShare() {
        val now = 1_760_000_000_000L
        val day = 86_400_000L

        val sessions = listOf(
            ListenSession("s1", "t1", "Undertow", "Aurora Vale", "Glass Rooms", "Electronic", now - 60_000, now, 120_000, 120_000, true),
            ListenSession("s2", "t2", "Paper Planes", "Aurora Vale", "Glass Rooms", "Electronic", now - day, now - day + 120_000, 120_000, 120_000, true),
            ListenSession("s3", "t3", "Low Tide", "The Tidewaters", "Salt & Cedar", "Folk", now - 2 * day, now - 2 * day + 60_000, 60_000, 60_000, true),
            // Unqualified short skip should count listening duration but not qualified play count
            ListenSession("s4", "t4", "Skip", "Prism", "Refraction", "Synthwave", now - 10_000, now - 5_000, 5_000, 180_000, false)
        )

        val summary = StatsCalculator.compute(
            sessions = sessions,
            timeframe = StatsTimeframe.WEEK,
            nowMillis = now,
            zoneId = ZoneOffset.UTC
        )

        assertEquals(3, summary.songsPlayed)
        assertEquals(5, summary.totalMinutes)
        assertEquals(3, summary.currentDayStreak)
        assertEquals("Aurora Vale", summary.topArtist?.name)
        assertEquals(2, summary.topArtist?.playCount)
        assertEquals(66, summary.topArtist?.sharePercent)
        assertEquals("Electronic", summary.topGenres.first().name)
    }

    @Test
    fun heatmapIncludesAllTwelveMonthsIncludingNovAndDecAndMultipleDays() {
        val today = LocalDate.of(2026, 11, 24)
        val nowMillis = today.atTime(15, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val decDayMs = LocalDate.of(2025, 12, 15).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val julDayMs = LocalDate.of(2026, 7, 4).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val novDay1Ms = LocalDate.of(2026, 11, 10).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val novDay2Ms = LocalDate.of(2026, 11, 24).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

        val sessions = listOf(
            ListenSession("d1", "t1", "A", "Art", "Alb", "Pop", decDayMs, decDayMs + 180_000, 180_000, 180_000, true),
            ListenSession("d2", "t2", "B", "Art", "Alb", "Pop", julDayMs, julDayMs + 180_000, 180_000, 180_000, true),
            ListenSession("d3", "t3", "C", "Art", "Alb", "Pop", novDay1Ms, novDay1Ms + 180_000, 180_000, 180_000, true),
            ListenSession("d4", "t4", "D", "Art", "Alb", "Pop", novDay2Ms, novDay2Ms + 180_000, 180_000, 180_000, true)
        )

        val summary = StatsCalculator.compute(
            sessions = sessions,
            timeframe = StatsTimeframe.YEAR,
            nowMillis = nowMillis,
            zoneId = ZoneOffset.UTC
        )

        val monthLabels = summary.heatmapMonthLabels.map { it.label }
        val expectedAll12 = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
        for (m in expectedAll12) {
            assertTrue("Expected month $m in heatmap labels $monthLabels", m in monthLabels)
        }
        assertEquals(4, summary.activeDaysInYear)
        assertEquals(1, summary.listeningDaysGrid.first { it.date == LocalDate.of(2025, 12, 15) }.playCount)
        assertEquals(1, summary.listeningDaysGrid.first { it.date == LocalDate.of(2026, 11, 10) }.playCount)
        assertEquals(1, summary.listeningDaysGrid.first { it.date == LocalDate.of(2026, 11, 24) }.playCount)
    }

    @Test
    fun excludesUnknownAndPlaceholderGenresFromTopGenres() {
        val now = 1_760_000_000_000L
        val sessions = listOf(
            ListenSession("u1", "t1", "A", "Art", "Alb", "Unknown", now - 40_000, now, 120_000, 120_000, true),
            ListenSession("u2", "t2", "B", "Art", "Alb", "Unknown Genre", now - 30_000, now, 120_000, 120_000, true),
            ListenSession("u3", "t3", "C", "Art", "Alb", "", now - 20_000, now, 120_000, 120_000, true),
            ListenSession("k1", "t4", "D", "Art", "Alb", "Rock", now - 10_000, now, 120_000, 120_000, true)
        )
        val summary = StatsCalculator.compute(
            sessions = sessions,
            timeframe = StatsTimeframe.WEEK,
            nowMillis = now,
            zoneId = ZoneOffset.UTC
        )
        assertEquals(4, summary.songsPlayed)
        assertEquals(listOf("Rock"), summary.topGenres.map { it.name })
        assertEquals(100, summary.topGenres.first().sharePercent)
    }

    @Test
    fun onlySongsListenedForMoreThanHalfDurationCountTowardStats() {
        val now = 1_760_000_000_000L
        val sessions = listOf(
            // 45s of a 4-minute song (18.75%): must NOT count even if legacy qualifiedPlay was true
            ListenSession("short", "t1", "Skipped Early", "Artist A", "Alb", "Rock", now - 40_000, now, 45_000, 240_000, true),
            // Exact half (90s of 180s = 50.0%): must NOT count (requires strictly more than half)
            ListenSession("half", "t2", "Exact Half", "Artist B", "Alb", "Jazz", now - 30_000, now, 90_000, 180_000, true),
            // More than half (91s of 180s = 50.6%): MUST count
            ListenSession("over", "t3", "Past Half", "Artist C", "Alb", "Pop", now - 20_000, now, 91_000, 180_000, true)
        )
        val summary = StatsCalculator.compute(
            sessions = sessions,
            timeframe = StatsTimeframe.WEEK,
            nowMillis = now,
            zoneId = ZoneOffset.UTC
        )
        assertEquals(1, summary.songsPlayed)
        assertEquals(2, summary.totalMinutes) // 91s rounds to 2m; skipped 45s and 90s excluded
        assertEquals("Artist C", summary.topArtist?.name)
        assertEquals(listOf("Pop"), summary.topGenres.map { it.name })
        assertEquals(listOf("Past Half"), summary.recentSessions.map { it.trackTitle })
    }
}
