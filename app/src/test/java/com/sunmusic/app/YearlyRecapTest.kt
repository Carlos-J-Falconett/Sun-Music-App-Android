package com.sunmusic.app

import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.stats.YearlyRecapCalculator
import com.sunmusic.app.core.stats.YearlyRecapJsonCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class YearlyRecapTest {

    private fun sessionAt(
        id: String,
        trackId: String,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        durationMs: Long = 180_000L
    ): ListenSession {
        val startMs = LocalDate.of(year, month, day)
            .atTime(hour, 15)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        return ListenSession(
            id = id,
            trackId = trackId,
            trackTitle = title,
            artist = artist,
            album = album,
            effectiveGenre = genre,
            startedAt = startMs,
            endedAt = startMs + durationMs,
            durationHeardMs = durationMs,
            trackDurationMs = durationMs,
            qualifiedPlay = true
        )
    }

    @Test
    fun computesCalendarYearStatsStreakPeakDayAndNightOwlVibe() {
        val tracks = listOf(
            Track(
                id = "t1",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up",
                artworkKey = "0123456789abcdef01234567"
            )
        )
        val sessions = listOf(
            // Different year — must be ignored when computing 2026
            sessionAt("old", "t9", "Old Song", "Old Band", "Old Album", "Rock", 2025, 6, 10, 14),
            // 2026 late-night sessions across a 3-day streak in August + extra plays on Aug 12 (peak day)
            sessionAt("s1", "t1", "Midnight City", "M83", "Hurry Up", "Electronic", 2026, 8, 10, 23, 240_000L),
            sessionAt("s2", "t1", "Midnight City", "M83", "Hurry Up", "Electronic", 2026, 8, 11, 23, 240_000L),
            sessionAt("s3", "t1", "Midnight City", "M83", "Hurry Up", "Electronic", 2026, 8, 12, 22, 240_000L),
            sessionAt("s4", "t2", "Wait", "M83", "Hurry Up", "Electronic", 2026, 8, 12, 23, 180_000L),
            sessionAt("s5", "t3", "Caraluna", "Bacilos", "Exitos", "Latin Pop", 2026, 3, 4, 15, 240_000L)
        )

        val nowMs = LocalDate.of(2026, 12, 5).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val recap = YearlyRecapCalculator.computeForYear(
            year = 2026,
            sessions = sessions,
            tracks = tracks,
            nowMillis = nowMs,
            zoneId = ZoneOffset.UTC
        )
        assertNotNull(recap)
        recap!!

        assertEquals(2026, recap.year)
        assertFalse(recap.isFinalized)
        assertEquals(5, recap.songsPlayed)
        assertEquals(19, recap.totalMinutes) // (4+4+4+3+4) = 19 min
        assertEquals(2, recap.uniqueArtists)
        assertEquals(3, recap.uniqueTracks)
        assertEquals(4, recap.activeDays)
        assertEquals(3, recap.longestStreakDays)
        assertEquals("August", recap.peakMonthName)
        assertEquals(4, recap.peakMonthPlays)
        assertEquals("2026-08-12", recap.peakDayIso)
        assertEquals(2, recap.peakDayPlays)
        assertEquals("M83", recap.topArtists.first().name)
        assertEquals("0123456789abcdef01234567", recap.topArtists.first().artworkKey)
        assertEquals("Midnight City", recap.topTracks.first().name)
        assertEquals("t1", recap.topTracks.first().trackId)
        assertEquals("Hurry Up", recap.topAlbums.first().name)
        assertEquals("Electronic", recap.topGenres.first().name)
        assertEquals("The Night Owl", recap.personalityTitle)
        assertEquals("Late Night (10 PM – 5 AM)", recap.peakTimeOfDayLabel)
    }

    @Test
    fun unlockRulesFollowDecemberAndEarlyPreviewToggle() {
        val midYear = LocalDate.of(2026, 7, 15)
        val december = LocalDate.of(2026, 12, 2)

        assertTrue(YearlyRecapCalculator.isYearUnlocked(2025, today = midYear, previewCurrentYearEarly = false))
        assertFalse(YearlyRecapCalculator.isYearUnlocked(2026, today = midYear, previewCurrentYearEarly = false))
        assertTrue(YearlyRecapCalculator.isYearUnlocked(2026, today = midYear, previewCurrentYearEarly = true))
        assertTrue(YearlyRecapCalculator.isYearUnlocked(2026, today = december, previewCurrentYearEarly = false))
        assertFalse(YearlyRecapCalculator.isYearUnlocked(2027, today = december, previewCurrentYearEarly = true))
    }

    @Test
    fun standaloneJsonCodecRoundTripsAndRejectsNewerSchema() {
        val sessions = listOf(
            sessionAt("s1", "t1", "Undertow", "Tidewater", "Low Tide", "Indie", 2025, 11, 20, 8, 210_000L),
            sessionAt("s2", "t1", "Undertow", "Tidewater", "Low Tide", "Indie", 2025, 11, 21, 9, 210_000L)
        )
        val nowMs = LocalDate.of(2026, 12, 2).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val recap = YearlyRecapCalculator.computeForYear(2025, sessions, nowMillis = nowMs, zoneId = ZoneOffset.UTC)!!
        assertTrue(recap.isFinalized)
        assertEquals("The Early Bird", recap.personalityTitle)

        val raw = YearlyRecapJsonCodec.encode(recap, pretty = true)
        val decoded = YearlyRecapJsonCodec.decode(raw)
        assertEquals(recap, decoded)

        val futureJson = """{"schemaVersion": 99, "year": 2030}"""
        assertTrue(runCatching { YearlyRecapJsonCodec.decode(futureJson) }.isFailure)
    }

    @Test
    fun topAlbumsMergesFeaturedArtistCreditsUnderAlbumArtist() {
        val tracks = listOf(
            Track(
                id = "t1",
                title = "Starboy",
                artist = "The Weeknd feat. Daft Punk",
                albumArtist = "The Weeknd",
                album = "Starboy"
            ),
            Track(
                id = "t2",
                title = "Reminder",
                artist = "The Weeknd",
                albumArtist = "The Weeknd",
                album = "Starboy"
            )
        )
        val sessions = listOf(
            sessionAt("s1", "t1", "Starboy", "The Weeknd feat. Daft Punk", "Starboy", "R&B", 2026, 4, 1, 20, 230_000L),
            sessionAt("s2", "t2", "Reminder", "The Weeknd", "Starboy", "R&B", 2026, 4, 2, 20, 218_000L)
        )
        val nowMs = LocalDate.of(2026, 12, 5).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val recap = YearlyRecapCalculator.computeForYear(
            year = 2026,
            sessions = sessions,
            tracks = tracks,
            nowMillis = nowMs,
            zoneId = ZoneOffset.UTC
        )!!
        assertEquals(1, recap.topAlbums.size)
        assertEquals("Starboy", recap.topAlbums.first().name)
        assertEquals("The Weeknd", recap.topAlbums.first().subtitle)
        assertEquals(2, recap.topAlbums.first().playCount)
    }

    @Test
    fun zeroTimeBucketsFallbackToQuietListenerPersonality() {
        val (peakLabel, title, _) = YearlyRecapCalculator.computePersonality(
            morningPlays = 0,
            afternoonPlays = 0,
            eveningPlays = 0,
            lateNightPlays = 0,
            totalQualified = 0,
            topArtists = emptyList(),
            topAlbums = emptyList(),
            topGenres = emptyList(),
            longestStreak = 0
        )
        assertEquals("", peakLabel)
        assertEquals("The Quiet Listener", title)
    }
}
