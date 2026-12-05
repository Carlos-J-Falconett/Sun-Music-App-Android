package com.sunmusic.app

import com.sunmusic.app.core.backup.BackupArtistGroupLink
import com.sunmusic.app.core.backup.BackupArtistImage
import com.sunmusic.app.core.backup.BackupHiddenArtist
import com.sunmusic.app.core.backup.BackupJsonCodec
import com.sunmusic.app.core.backup.BackupListenSession
import com.sunmusic.app.core.backup.BackupLyricsEntry
import com.sunmusic.app.core.backup.BackupManifest
import com.sunmusic.app.core.backup.BackupPayload
import com.sunmusic.app.core.backup.BackupPlaylist
import com.sunmusic.app.core.backup.BackupPlaylistEntry
import com.sunmusic.app.core.backup.BackupTrackState
import com.sunmusic.app.core.backup.BackupZipCodec
import com.sunmusic.app.core.backup.LibraryBackupManager
import com.sunmusic.app.core.backup.PendingPlaylistMembership
import com.sunmusic.app.core.backup.TrackMatcher
import com.sunmusic.app.core.model.AccentPreset
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.AppearanceMode
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.stats.RecapRankedEntry
import com.sunmusic.app.core.stats.YearlyRecap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupCodecAndMatcherTest {

    @Test
    fun jsonCodecRoundTripsFullPayloadAndSettings() {
        val eq = listOf(2f, 1.5f, 0f, -1f, 0f, 1f, 2f, 3f, 2f, 1f)
        val settings = AppSettings(
            appearanceMode = AppearanceMode.DARK,
            shelfStyle = ShelfStyle.CD_WALLET,
            accentPreset = AccentPreset.SKY,
            hideBottomNowPlayingBar = true,
            previewYearlyRecapEarly = true,
            eqEnabled = true,
            globalEqGainsDb = eq
        )
        val manifest = BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            appVersion = "0.1.0-alpha",
            exportedAtMs = 1_765_000_000_000L,
            trackStateCount = 1,
            playlistCount = 1,
            favoriteCount = 1,
            listenSessionCount = 1,
            hiddenArtistCount = 1,
            artistImageCount = 1,
            lyricsCount = 1,
            artworkCount = 1,
            yearlyRecapCount = 1,
            includesSettings = true
        )
        val payload = BackupPayload(
            manifest = manifest,
            tracks = listOf(
                BackupTrackState(
                    originalTrackId = "track-1",
                    songId = "song-abc",
                    relativePath = "Imported/01_Midnight.flac",
                    title = "Midnight City",
                    artist = "M83",
                    albumArtist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    durationMs = 243_000L,
                    favorite = true,
                    favoritedAt = 1_764_000_000_000L,
                    genreOverride = "Synthpop",
                    autoGenre = "Electronic",
                    language = "English",
                    languageOverride = null,
                    artworkKey = "0123456789abcdef01234567",
                    eqGainsDb = eq
                )
            ),
            playlists = listOf(
                BackupPlaylist(
                    id = "pl-1",
                    name = "Night Drive",
                    coverStyle = "cdr_amber",
                    createdAt = 1_760_000_000_000L,
                    updatedAt = 1_764_500_000_000L,
                    entries = listOf(
                        BackupPlaylistEntry(
                            position = 0,
                            originalTrackId = "track-1",
                            songId = "song-abc",
                            relativePath = "Imported/01_Midnight.flac",
                            title = "Midnight City",
                            artist = "M83",
                            album = "Hurry Up, We're Dreaming",
                            durationMs = 243_000L
                        )
                    )
                )
            ),
            listenSessions = listOf(
                BackupListenSession(
                    id = "sess-1",
                    trackId = "track-1",
                    trackTitle = "Midnight City",
                    artist = "M83",
                    album = "Hurry Up, We're Dreaming",
                    effectiveGenre = "Synthpop",
                    startedAt = 1_764_900_000_000L,
                    endedAt = 1_764_900_240_000L,
                    durationHeardMs = 240_000L,
                    trackDurationMs = 243_000L,
                    qualifiedPlay = true
                )
            ),
            hiddenArtists = listOf(BackupHiddenArtist("hidden artist", "Hidden Artist", 1_764_000_000_000L)),
            artistGroupLinks = listOf(BackupArtistGroupLink("Daft Punk", "Thomas Bangalter", "user")),
            artistImages = listOf(BackupArtistImage("M83", "fedcba9876543210fedcba98", "portrait")),
            lyrics = listOf(
                BackupLyricsEntry(
                    trackId = "song-abc",
                    sourceName = "LRCLIB",
                    isSynchronized = true,
                    rawContent = "[00:10.00]Waiting in a car",
                    contentHash = "lrclib:1234",
                    updatedAt = 1_764_100_000_000L
                )
            ),
            yearlyRecaps = listOf(
                YearlyRecap(
                    year = 2025,
                    generatedAtMs = 1_767_200_000_000L,
                    isFinalized = true,
                    totalMinutes = 1240,
                    songsPlayed = 310,
                    uniqueArtists = 42,
                    uniqueTracks = 180,
                    activeDays = 95,
                    longestStreakDays = 14,
                    peakMonthName = "October",
                    peakMonthPlays = 64,
                    peakDayIso = "2025-10-18",
                    peakDayPlays = 19,
                    peakTimeOfDayLabel = "Late Night (10 PM – 5 AM)",
                    personalityTitle = "The Night Owl",
                    personalitySubtitle = "52% of your listening happened after 10 PM.",
                    topArtists = listOf(RecapRankedEntry("M83", playCount = 60, totalDurationMs = 14_000_000L)),
                    topTracks = listOf(RecapRankedEntry("Midnight City", "M83", 30, 7_200_000L, trackId = "track-1")),
                    topAlbums = listOf(RecapRankedEntry("Hurry Up, We're Dreaming", "M83", 48, 11_000_000L)),
                    topGenres = listOf(RecapRankedEntry("Electronic", playCount = 120, totalDurationMs = 28_000_000L))
                )
            ),
            settings = settings
        )

        val encoded = BackupJsonCodec.encodePayload(payload)
        val decoded = BackupJsonCodec.decodePayload(encoded)

        assertEquals(manifest.exportedAtMs, decoded.manifest.exportedAtMs)
        assertEquals(1, decoded.manifest.yearlyRecapCount)
        assertEquals(1, decoded.yearlyRecaps.size)
        assertEquals(2025, decoded.yearlyRecaps[0].year)
        assertEquals("The Night Owl", decoded.yearlyRecaps[0].personalityTitle)
        assertEquals(true, decoded.settings?.previewYearlyRecapEarly)
        assertEquals(1, decoded.tracks.size)
        assertEquals("Synthpop", decoded.tracks[0].genreOverride)
        assertEquals(eq, decoded.tracks[0].eqGainsDb)
        assertTrue(decoded.tracks[0].favorite)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Night Drive", decoded.playlists[0].name)
        assertEquals("track-1", decoded.playlists[0].entries[0].originalTrackId)
        assertEquals(1, decoded.listenSessions.size)
        assertEquals("Hidden Artist", decoded.hiddenArtists[0].displayName)
        assertEquals("Thomas Bangalter", decoded.artistGroupLinks[0].memberName)
        assertEquals("fedcba9876543210fedcba98", decoded.artistImages[0].artworkKey)
        assertEquals("[00:10.00]Waiting in a car", decoded.lyrics[0].rawContent)
        assertEquals(AppearanceMode.DARK, decoded.settings?.appearanceMode)
        assertEquals(ShelfStyle.CD_WALLET, decoded.settings?.shelfStyle)
        assertEquals(true, decoded.settings?.hideBottomNowPlayingBar)
        assertEquals(eq, decoded.settings?.globalEqGainsDb)
    }

    @Test
    fun zipCodecRoundTripsArchiveAndRejectsZipSlip() {
        val artKey = "0123456789abcdef01234567"
        val artBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val manifest = BackupManifest(playlistCount = 2, favoriteCount = 5, artworkCount = 1)
        val payload = BackupPayload(
            manifest = manifest,
            tracks = emptyList(),
            playlists = emptyList(),
            listenSessions = emptyList(),
            hiddenArtists = emptyList(),
            artistGroupLinks = emptyList(),
            artistImages = emptyList(),
            lyrics = emptyList(),
            settings = null
        )

        val out = ByteArrayOutputStream()
        BackupZipCodec.writeArchive(out, payload, mapOf(artKey to artBytes))
        val zipBytes = out.toByteArray()

        val inspected = BackupZipCodec.inspectManifest(ByteArrayInputStream(zipBytes))
        assertEquals(2, inspected.playlistCount)
        assertEquals(5, inspected.favoriteCount)
        assertEquals(1, inspected.artworkCount)

        val read = BackupZipCodec.readArchive(ByteArrayInputStream(zipBytes))
        assertEquals(1, read.artworkByKey.size)
        assertArrayEquals(artBytes, read.artworkByKey[artKey])

        // Craft malicious zip-slip archive and verify rejection
        val badOut = ByteArrayOutputStream()
        ZipOutputStream(badOut).use { zos ->
            zos.putNextEntry(ZipEntry("../outside.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        val badResult = runCatching { BackupZipCodec.readArchive(ByteArrayInputStream(badOut.toByteArray())) }
        assertTrue(badResult.isFailure)
    }

    @Test
    fun trackMatcherResolvesAcrossDeviceIdsSongIdFilenameAndFingerprints() {
        val catalog = listOf(
            Track(
                id = "new-uuid-1",
                songId = "srv-song-77",
                relativePath = "Music/Albums/01_Undertow.flac",
                title = "Undertow",
                artist = "Tidewater",
                album = "Low Tide",
                durationMs = 215_000L
            ),
            Track(
                id = "new-uuid-2",
                relativePath = "Downloads/Caraluna.mp3",
                title = "Caraluna",
                artist = "Bacilos",
                album = "Grandes Exitos",
                durationMs = 266_000L
            )
        )
        val index = TrackMatcher.Index(catalog)

        // 1. Match by songId even when UUID changed
        val bySongId = index.match("old-uuid-x", "SRV-SONG-77", null, "Different", "Other", "", 0L)
        assertEquals("new-uuid-1", bySongId?.id)

        // 2. Match by filename across different folder paths
        val byFile = index.match("old-uuid-y", null, "SDCard/Copy/01_Undertow.flac", "", "", "", 215_500L)
        assertEquals("new-uuid-1", byFile?.id)

        // 3. Match by normalized title + artist + album when path and ID both changed
        val byTag = index.match("old-uuid-z", null, null, "  caraluna ", "BACILOS", "grandes exitos", 265_000L)
        assertEquals("new-uuid-2", byTag?.id)

        // 4. Reject duration mismatch when falling back to title + artist without album
        val wrongDuration = index.match("old-uuid-w", null, null, "Caraluna", "Bacilos", "Unknown Album", 90_000L)
        assertNull(wrongDuration)
    }

    @Test
    fun sessionDeduplicationMatchesWithinWindowAndEncodesMemberships() {
        assertTrue(
            LibraryBackupManager.isDuplicateSession(
                existingTrackId = "t-1",
                existingTitle = "Undertow",
                existingArtist = "Tidewater",
                existingStartedAt = 1_765_000_000_000L,
                candidateTrackId = "t-2",
                candidateTitle = "  undertow ",
                candidateArtist = "TIDEWATER",
                candidateStartedAt = 1_765_000_003_500L
            )
        )
        assertFalse(
            LibraryBackupManager.isDuplicateSession(
                existingTrackId = "t-1",
                existingTitle = "Undertow",
                existingArtist = "Tidewater",
                existingStartedAt = 1_765_000_000_000L,
                candidateTrackId = "t-1",
                candidateTitle = "Undertow",
                candidateArtist = "Tidewater",
                candidateStartedAt = 1_765_000_020_000L
            )
        )

        val encoded = BackupJsonCodec.encodePlaylistMemberships(
            listOf(PendingPlaylistMembership("pl-a", 0), PendingPlaylistMembership("pl-b", 4))
        )
        assertNotNull(encoded)
        val decoded = BackupJsonCodec.decodePlaylistMemberships(encoded)
        assertEquals(2, decoded.size)
        assertEquals("pl-b", decoded[1].playlistId)
        assertEquals(4, decoded[1].position)
    }

    @Test
    fun zipCodecStreamingRoundTripsMultipleArtworkEntries() {
        val artA = "0123456789abcdef01234567" to byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)
        val artB = "fedcba9876543210fedcba98" to byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 5, 6, 7, 8, 9)
        val sourceMap = mapOf(artA, artB)
        val manifest = BackupManifest(playlistCount = 1, favoriteCount = 2, artworkCount = 2)
        val payload = BackupPayload(
            manifest = manifest,
            tracks = emptyList(),
            playlists = emptyList(),
            listenSessions = emptyList(),
            hiddenArtists = emptyList(),
            artistGroupLinks = emptyList(),
            artistImages = emptyList(),
            lyrics = emptyList(),
            settings = null
        )

        val out = ByteArrayOutputStream()
        val written = BackupZipCodec.writeArchiveStreaming(
            outputStream = out,
            payload = payload,
            artworkKeys = sourceMap.keys,
            loadArtwork = { key -> sourceMap[key] }
        )
        assertEquals(2, written)
        val zipBytes = out.toByteArray()

        val streamedArtwork = LinkedHashMap<String, ByteArray>()
        val (readManifest, readPayload) = BackupZipCodec.readArchiveStreaming(
            inputStream = ByteArrayInputStream(zipBytes),
            onArtworkEntry = { key, bytes -> streamedArtwork[key] = bytes }
        )

        assertEquals(1, readManifest.playlistCount)
        assertEquals(2, readManifest.artworkCount)
        assertEquals(1, readPayload.manifest.playlistCount)
        assertEquals(2, streamedArtwork.size)
        assertArrayEquals(artA.second, streamedArtwork[artA.first])
        assertArrayEquals(artB.second, streamedArtwork[artB.first])
    }
}
