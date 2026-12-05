package com.sunmusic.app.core.stats

import com.sunmusic.app.core.backup.TrackMatcher
import com.sunmusic.app.core.database.PlaylistDao
import com.sunmusic.app.core.database.PlaylistEntity
import com.sunmusic.app.core.database.YearlyRecapDao
import com.sunmusic.app.core.database.YearlyRecapEntity
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class YearlyRecapRepository(
    private val yearlyRecapDao: YearlyRecapDao,
    private val playlistDao: PlaylistDao
) {
    val savedRecapsFlow: Flow<List<YearlyRecap>> = yearlyRecapDao.observeAll().map { rows ->
        rows.mapNotNull { row ->
            runCatching { YearlyRecapJsonCodec.decode(row.payloadJson) }.getOrNull()
        }
    }

    /**
     * Ensures completed past years are frozen in Room and refreshes the current year's live recap
     * whenever December arrives or early preview is enabled. Preserves imported snapshots that have
     * richer history than local sessions and avoids redundant Room writes when nothing changed.
     */
    suspend fun syncSnapshots(
        sessions: List<ListenSession>,
        tracks: List<Track>,
        artistArtworkByName: Map<String, String?>,
        previewCurrentYearEarly: Boolean,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ) = withContext(Dispatchers.IO) {
        val realSessions = sessions.filterNot { it.id.startsWith("demo-session-") }
        val nowMillis = if (today == LocalDate.now(zoneId)) {
            System.currentTimeMillis()
        } else {
            today.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
        }
        val years = YearlyRecapCalculator.yearsWithSessions(realSessions, nowMillis = nowMillis, zoneId = zoneId)
        if (years.isEmpty()) return@withContext

        val existingByYear = yearlyRecapDao.getAll().associateBy { it.year }
        val upserts = mutableListOf<YearlyRecapEntity>()

        for (year in years) {
            if (!YearlyRecapCalculator.isYearUnlocked(year, today, previewCurrentYearEarly)) continue
            val existingRow = existingByYear[year]
            val existingDecoded = existingRow?.let { runCatching { YearlyRecapJsonCodec.decode(it.payloadJson) }.getOrNull() }

            // Preserve already-finalized past-year snapshots (including recaps imported from an older phone)
            if (year < today.year && existingRow != null && existingRow.isFinalized) continue

            val computed = YearlyRecapCalculator.computeForYear(
                year = year,
                sessions = realSessions,
                tracks = tracks,
                artistArtworkByName = artistArtworkByName,
                nowMillis = nowMillis,
                zoneId = zoneId
            ) ?: continue

            // Never clobber an imported current-year recap that has more history than local sessions
            if (existingDecoded != null &&
                (existingDecoded.songsPlayed > computed.songsPlayed || existingDecoded.totalMinutes > computed.totalMinutes)
            ) {
                continue
            }

            // Skip redundant Room write when stats & rankings haven't changed
            if (existingDecoded != null && existingDecoded.copy(generatedAtMs = 0L) == computed.copy(generatedAtMs = 0L)) {
                continue
            }

            upserts += YearlyRecapEntity(
                year = computed.year,
                isFinalized = computed.isFinalized,
                generatedAtMs = computed.generatedAtMs,
                payloadJson = YearlyRecapJsonCodec.encode(computed)
            )
        }

        if (upserts.isNotEmpty()) {
            yearlyRecapDao.upsertAll(upserts)
        }
    }

    suspend fun exportStandaloneRecap(recap: YearlyRecap, outputStream: OutputStream): Result<YearlyRecap> =
        withContext(Dispatchers.IO) {
            runCatching {
                val json = YearlyRecapJsonCodec.encode(recap, pretty = true)
                outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(json)
                }
                recap
            }
        }

    suspend fun importStandaloneRecap(
        inputStream: InputStream,
        localTracks: List<Track> = emptyList(),
        artistArtworkByName: Map<String, String?> = emptyMap()
    ): Result<YearlyRecap> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = readBoundedUtf8(inputStream, MAX_RECAP_JSON_BYTES)
            val decoded = YearlyRecapJsonCodec.decode(raw)
            val todayYear = LocalDate.now().year
            require(decoded.year <= todayYear) {
                "Recap year ${decoded.year} is in the future."
            }
            val relinked = relinkArtworkKeys(decoded, localTracks, artistArtworkByName)
            val normalized = if (relinked.year < todayYear) relinked.copy(isFinalized = true) else relinked
            yearlyRecapDao.upsert(
                YearlyRecapEntity(
                    year = normalized.year,
                    isFinalized = normalized.isFinalized,
                    generatedAtMs = normalized.generatedAtMs,
                    payloadJson = YearlyRecapJsonCodec.encode(normalized)
                )
            )
            normalized
        }
    }

    /**
     * Creates or updates `"Top Songs of YYYY"` without creating duplicate playlists on repeat taps.
     */
    suspend fun saveTopSongsPlaylist(
        recap: YearlyRecap,
        allTracks: List<Track>
    ): Pair<String, Int> = withContext(Dispatchers.IO) {
        val playlistName = "Top Songs of ${recap.year}"
        val nonDemoTracks = allTracks.filter { it.source != TrackSource.DEMO }
        val matcher = TrackMatcher.Index(nonDemoTracks)
        val matchedIds = recap.topTracks
            .mapNotNull { entry ->
                matcher.match(
                    originalTrackId = entry.trackId,
                    songId = null,
                    relativePath = null,
                    title = entry.name,
                    artist = entry.subtitle,
                    album = "",
                    durationMs = 0L
                )?.id
            }
            .distinct()

        if (matchedIds.isEmpty()) {
            return@withContext playlistName to 0
        }

        val now = System.currentTimeMillis()
        val deterministicId = "recap-top-songs-${recap.year}"
        val existing = playlistDao.getPlaylistById(deterministicId)
            ?: playlistDao.getAllPlaylists().firstOrNull { it.name.equals(playlistName, ignoreCase = true) }
        val targetId = existing?.id ?: deterministicId

        playlistDao.upsertPlaylist(
            PlaylistEntity(
                id = targetId,
                name = existing?.name ?: playlistName,
                coverStyle = existing?.coverStyle ?: "cdr_amber",
                createdAt = existing?.createdAt ?: now,
                updatedAt = now
            )
        )
        playlistDao.reorderPlaylistTracks(targetId, matchedIds, now)
        (existing?.name ?: playlistName) to matchedIds.size
    }

    private fun relinkArtworkKeys(
        recap: YearlyRecap,
        localTracks: List<Track>,
        artistArtworkByName: Map<String, String?>
    ): YearlyRecap {
        if (localTracks.isEmpty() && artistArtworkByName.isEmpty()) return recap
        val nonDemo = localTracks.filter { it.source != TrackSource.DEMO }
        val matcher = TrackMatcher.Index(nonDemo)
        val artistArt = HashMap<String, String>()
        artistArtworkByName.forEach { (k, v) ->
            if (!v.isNullOrBlank()) artistArt[k.trim().lowercase(Locale.ROOT)] = v
        }
        val albumArt = HashMap<String, String>()
        for (t in nonDemo) {
            val key = t.artworkKey?.takeIf { it.isNotBlank() } ?: continue
            artistArt.putIfAbsent(t.ownerArtist.trim().lowercase(Locale.ROOT), key)
            artistArt.putIfAbsent(t.artist.trim().lowercase(Locale.ROOT), key)
            val normAlbum = t.album.trim().lowercase(Locale.ROOT)
            if (normAlbum.isNotEmpty()) {
                albumArt.putIfAbsent("$normAlbum::${t.ownerArtist.trim().lowercase(Locale.ROOT)}", key)
            }
        }
        return recap.copy(
            topArtists = recap.topArtists.map { e ->
                val resolved = artistArt[e.name.trim().lowercase(Locale.ROOT)] ?: e.artworkKey
                e.copy(artworkKey = resolved)
            },
            topTracks = recap.topTracks.map { e ->
                val matched = matcher.match(e.trackId, null, null, e.name, e.subtitle, "", 0L)
                e.copy(
                    artworkKey = matched?.artworkKey ?: e.artworkKey,
                    trackId = matched?.id ?: e.trackId
                )
            },
            topAlbums = recap.topAlbums.map { e ->
                val resolved = albumArt["${e.name.trim().lowercase(Locale.ROOT)}::${e.subtitle.trim().lowercase(Locale.ROOT)}"]
                    ?: e.artworkKey
                e.copy(artworkKey = resolved)
            }
        )
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            require(total <= maxBytes) { "Recap file exceeds size limit (${maxBytes / (1024 * 1024)} MB)." }
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_RECAP_JSON_BYTES = 2 * 1024 * 1024
    }
}
