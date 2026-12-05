package com.sunmusic.app.core.backup

import androidx.room.withTransaction
import com.sunmusic.app.BuildConfig
import com.sunmusic.app.core.database.ArtistGroupLinkEntity
import com.sunmusic.app.core.database.ArtistImageEntity
import com.sunmusic.app.core.database.HiddenArtistEntity
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.ListenSessionDao
import com.sunmusic.app.core.database.ListenSessionEntity
import com.sunmusic.app.core.database.LyricsCacheEntity
import com.sunmusic.app.core.database.PendingRestoreDao
import com.sunmusic.app.core.database.PendingTrackRestoreEntity
import com.sunmusic.app.core.database.PlaylistDao
import com.sunmusic.app.core.database.PlaylistEntity
import com.sunmusic.app.core.database.PlaylistTrackEntity
import com.sunmusic.app.core.database.SunDatabase
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.YearlyRecapDao
import com.sunmusic.app.core.database.YearlyRecapEntity
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.preferences.SettingsRepository
import com.sunmusic.app.core.stats.YearlyRecapJsonCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.abs

class LibraryBackupManager(
    private val database: SunDatabase,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val listenSessionDao: ListenSessionDao,
    private val metaDao: LibraryMetaDao,
    private val pendingRestoreDao: PendingRestoreDao,
    private val yearlyRecapDao: YearlyRecapDao,
    private val artworkCache: ArtworkCache,
    private val settingsRepository: SettingsRepository
) {
    val pendingRestoreCountFlow: Flow<Int> = pendingRestoreDao.observeCount()

    private val _progress = MutableStateFlow(BackupProgressState())
    val progressFlow: StateFlow<BackupProgressState> = _progress.asStateFlow()

    private val mutex = Mutex()

    suspend fun exportBackup(outputStream: OutputStream): Result<BackupManifest> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                _progress.value = BackupProgressState(isRunning = true, phase = "Collecting library data...")

                val allTracks = trackDao.getAllTracks().map { it.toDomain() }
                val nonDemoTracks = allTracks.filter { it.source != TrackSource.DEMO }
                val trackById = nonDemoTracks.associateBy { it.id }

                val playlistsRaw = playlistDao.getAllPlaylists().filterNot { it.id.startsWith("demo-playlist-") }
                val allPlaylistRefs = playlistDao.getAllPlaylistTracks()
                val refsByPlaylist = allPlaylistRefs.groupBy { it.playlistId }
                val trackIdsInPlaylists = mutableSetOf<String>()

                val backupPlaylists = playlistsRaw.map { pl ->
                    val entries = refsByPlaylist[pl.id].orEmpty()
                        .sortedBy { it.position }
                        .mapIndexedNotNull { idx, ref ->
                            val track = trackById[ref.trackId] ?: return@mapIndexedNotNull null
                            trackIdsInPlaylists += track.id
                            BackupPlaylistEntry(
                                position = idx,
                                originalTrackId = track.id,
                                songId = track.songId,
                                relativePath = track.relativePath.takeIf { it.isNotBlank() },
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                durationMs = track.durationMs
                            )
                        }
                    BackupPlaylist(
                        id = pl.id,
                        name = pl.name,
                        coverStyle = pl.coverStyle,
                        createdAt = pl.createdAt,
                        updatedAt = pl.updatedAt,
                        entries = entries
                    )
                }

                // Export user-owned state for every track that has favorites, overrides, enrichments,
                // per-track EQ, or belongs to a playlist.
                val backupTracks = nonDemoTracks.filter { t ->
                    t.favorite ||
                        !t.genreOverride.isNullOrBlank() ||
                        !t.autoGenre.isNullOrBlank() ||
                        !t.language.isNullOrBlank() ||
                        !t.languageOverride.isNullOrBlank() ||
                        !t.artworkKey.isNullOrBlank() ||
                        (t.eqGainsDb != null && t.eqGainsDb.size == 10) ||
                        t.id in trackIdsInPlaylists
                }.map { t ->
                    BackupTrackState(
                        originalTrackId = t.id,
                        songId = t.songId,
                        relativePath = t.relativePath.takeIf { it.isNotBlank() },
                        title = t.title,
                        artist = t.artist,
                        albumArtist = t.albumArtist,
                        album = t.album,
                        durationMs = t.durationMs,
                        favorite = t.favorite,
                        favoritedAt = t.favoritedAt,
                        genreOverride = t.genreOverride,
                        autoGenre = t.autoGenre,
                        language = t.language,
                        languageOverride = t.languageOverride,
                        artworkKey = t.artworkKey,
                        eqGainsDb = t.eqGainsDb
                    )
                }

                val sessions = listenSessionDao.getAllSessions()
                    .filterNot { it.id.startsWith("demo-session-") }
                    .map { s ->
                        BackupListenSession(
                            id = s.id,
                            trackId = s.trackId,
                            trackTitle = s.trackTitle,
                            artist = s.artist,
                            album = s.album,
                            effectiveGenre = s.effectiveGenre,
                            startedAt = s.startedAt,
                            endedAt = s.endedAt,
                            durationHeardMs = s.durationHeardMs,
                            trackDurationMs = s.trackDurationMs,
                            qualifiedPlay = s.qualifiedPlay
                        )
                    }

                val hiddenArtists = metaDao.getAllHiddenArtists().map {
                    BackupHiddenArtist(it.normalizedName, it.displayName, it.hiddenAt)
                }
                val groupLinks = metaDao.getAllArtistGroupLinks().map {
                    BackupArtistGroupLink(it.groupName, it.memberName, it.source)
                }
                val artistImages = metaDao.getAllArtistImages().map {
                    BackupArtistImage(it.artistName, it.artworkKey, it.backdropStyle)
                }
                val lyrics = metaDao.getAllCachedLyrics()
                    .filterNot { it.sourceName == "Demo matched lyrics" }
                    .map {
                        BackupLyricsEntry(
                            trackId = it.trackId,
                            sourceName = it.sourceName,
                            isSynchronized = it.isSynchronized,
                            rawContent = it.rawContent,
                            contentHash = it.contentHash,
                            updatedAt = it.updatedAt
                        )
                    }
                val yearlyRecaps = yearlyRecapDao.getAll().mapNotNull { row ->
                    runCatching { YearlyRecapJsonCodec.decode(row.payloadJson) }.getOrNull()
                }
                val settings = settingsRepository.settingsFlow.first()

                val artworkKeys = LinkedHashSet<String>()
                backupTracks.forEach { t -> t.artworkKey?.takeIf { it.isNotBlank() }?.let { artworkKeys += it } }
                artistImages.forEach { img -> img.artworkKey?.takeIf { it.isNotBlank() }?.let { artworkKeys += it } }
                yearlyRecaps.forEach { r ->
                    (r.topArtists + r.topTracks + r.topAlbums).forEach { entry ->
                        entry.artworkKey?.takeIf { it.isNotBlank() }?.let { artworkKeys += it }
                    }
                }

                val existingArtworkKeys = artworkKeys.filter { artworkCache.hasArtwork(it) }

                val manifest = BackupManifest(
                    schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
                    appVersion = BuildConfig.VERSION_NAME,
                    exportedAtMs = System.currentTimeMillis(),
                    trackStateCount = backupTracks.size,
                    playlistCount = backupPlaylists.size,
                    favoriteCount = backupTracks.count { it.favorite },
                    listenSessionCount = sessions.size,
                    hiddenArtistCount = hiddenArtists.size,
                    artistImageCount = artistImages.size,
                    lyricsCount = lyrics.size,
                    artworkCount = existingArtworkKeys.size,
                    yearlyRecapCount = yearlyRecaps.size,
                    includesSettings = true
                )

                val payload = BackupPayload(
                    manifest = manifest,
                    tracks = backupTracks,
                    playlists = backupPlaylists,
                    listenSessions = sessions,
                    hiddenArtists = hiddenArtists,
                    artistGroupLinks = groupLinks,
                    artistImages = artistImages,
                    lyrics = lyrics,
                    yearlyRecaps = yearlyRecaps,
                    settings = settings
                )

                _progress.value = BackupProgressState(
                    isRunning = true,
                    phase = "Writing backup archive...",
                    completed = 0,
                    total = existingArtworkKeys.size
                )
                BackupZipCodec.writeArchiveStreaming(
                    outputStream = outputStream,
                    payload = payload,
                    artworkKeys = existingArtworkKeys,
                    loadArtwork = { key -> artworkCache.loadArtworkBytesBlocking(key) },
                    onArtworkWritten = { completed, total ->
                        _progress.value = BackupProgressState(
                            isRunning = true,
                            phase = "Bundling artwork...",
                            completed = completed,
                            total = total
                        )
                    }
                )

                val summary = "Exported ${manifest.playlistCount} playlist(s), ${manifest.favoriteCount} favorite(s), ${manifest.listenSessionCount} play(s), and ${manifest.artworkCount} image(s)."
                _progress.value = BackupProgressState(isRunning = false, lastSummary = summary)
                manifest
            }.onFailure { err ->
                _progress.value = BackupProgressState(
                    isRunning = false,
                    lastSummary = "Export failed: ${err.message ?: "Unknown error"}"
                )
            }
        }
    }

    suspend fun inspectBackup(inputStream: InputStream): Result<BackupManifest> = withContext(Dispatchers.IO) {
        runCatching { BackupZipCodec.inspectManifest(inputStream) }
    }

    suspend fun importBackup(
        inputStream: InputStream,
        mode: BackupImportMode,
        restoreSettings: Boolean
    ): Result<BackupImportSummary> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                _progress.value = BackupProgressState(isRunning = true, phase = "Reading backup archive...")
                var artworkRestored = 0
                val (_, payload) = BackupZipCodec.readArchiveStreaming(inputStream) { key, bytes ->
                    if (artworkCache.importArtworkBytesWithKeyBlocking(key, bytes)) {
                        artworkRestored++
                        if (artworkRestored == 1 || artworkRestored % 10 == 0) {
                            _progress.value = BackupProgressState(
                                isRunning = true,
                                phase = "Restoring artwork ($artworkRestored)..."
                            )
                        }
                    }
                }

                _progress.value = BackupProgressState(isRunning = true, phase = "Restoring library state...")

                var matchedCount = 0
                var deferredCount = 0
                var playlistsRestored = 0
                var sessionsRestored = 0
                var lyricsRestored = 0
                var yearlyRecapsRestored = 0

                database.withTransaction {
                    val isReplace = mode == BackupImportMode.REPLACE
                    if (isReplace) {
                        playlistDao.deleteAllPlaylists()
                        listenSessionDao.deleteAll()
                        metaDao.clearHiddenArtists()
                        metaDao.clearArtistGroupLinks()
                        metaDao.clearArtistImages()
                        metaDao.clearLyricsCache()
                        pendingRestoreDao.clearAll()
                        yearlyRecapDao.deleteAll()
                        trackDao.resetAllUserTrackState()
                    } else {
                        // Drop synthetic demo rows once real user backup data arrives
                        if (payload.listenSessions.isNotEmpty()) listenSessionDao.deleteDemoSessions()
                        if (payload.playlists.isNotEmpty()) playlistDao.deleteDemoPlaylists()
                    }

                    // 2. Restore artist metadata (hidden artists, group links, custom photos)
                    if (payload.hiddenArtists.isNotEmpty()) {
                        metaDao.insertHiddenArtists(
                            payload.hiddenArtists.map { HiddenArtistEntity(it.normalizedName, it.displayName, it.hiddenAt) }
                        )
                    }
                    if (payload.artistGroupLinks.isNotEmpty()) {
                        metaDao.insertArtistGroupLinks(
                            payload.artistGroupLinks.map { ArtistGroupLinkEntity(it.groupName, it.memberName, it.source) }
                        )
                    }
                    for (img in payload.artistImages) {
                        metaDao.upsertArtistImage(
                            ArtistImageEntity(
                                artistName = img.artistName,
                                artworkKey = img.artworkKey,
                                backdropStyle = img.backdropStyle
                            )
                        )
                    }

                    // 3. Upsert playlist shells first so matched tracks & deferred entries have valid playlist IDs
                    val newlyCreatedPlaylists = mutableSetOf<String>()
                    for (pl in payload.playlists) {
                        val existing = playlistDao.getPlaylistById(pl.id)
                        if (existing == null) newlyCreatedPlaylists += pl.id
                        val keepExistingMeta = !isReplace && existing != null && existing.updatedAt > pl.updatedAt
                        playlistDao.upsertPlaylist(
                            PlaylistEntity(
                                id = pl.id,
                                name = if (keepExistingMeta) existing.name else pl.name,
                                coverStyle = if (keepExistingMeta) existing.coverStyle else pl.coverStyle,
                                createdAt = existing?.createdAt?.let { minOf(it, pl.createdAt) } ?: pl.createdAt,
                                updatedAt = maxOf(existing?.updatedAt ?: 0L, pl.updatedAt)
                            )
                        )
                        playlistsRestored++
                    }

                    // Build map of playlist memberships per originalTrackId, and synthesize track entries
                    // for any playlist track not already present in payload.tracks.
                    val membershipsByOrigId = LinkedHashMap<String, MutableList<PendingPlaylistMembership>>()
                    val tracksByOrigId = LinkedHashMap<String, BackupTrackState>()
                    payload.tracks.forEach { tracksByOrigId[it.originalTrackId] = it }

                    for (pl in payload.playlists) {
                        for (entry in pl.entries) {
                            membershipsByOrigId.getOrPut(entry.originalTrackId) { mutableListOf() }
                                .add(PendingPlaylistMembership(playlistId = pl.id, position = entry.position))
                            if (entry.originalTrackId !in tracksByOrigId) {
                                tracksByOrigId[entry.originalTrackId] = BackupTrackState(
                                    originalTrackId = entry.originalTrackId,
                                    songId = entry.songId,
                                    relativePath = entry.relativePath,
                                    title = entry.title,
                                    artist = entry.artist,
                                    albumArtist = null,
                                    album = entry.album,
                                    durationMs = entry.durationMs,
                                    favorite = false,
                                    favoritedAt = null,
                                    genreOverride = null,
                                    autoGenre = null,
                                    language = null,
                                    languageOverride = null,
                                    artworkKey = null,
                                    eqGainsDb = null
                                )
                            }
                        }
                    }

                    // 4. Match backup track states against current local library; defer unmatched entries
                    val localTracks = trackDao.getAllTracks()
                        .map { it.toDomain() }
                        .filter { it.source != TrackSource.DEMO }
                    val matcher = TrackMatcher.Index(localTracks)
                    val matchedByOrigId = HashMap<String, Track>()
                    val pendingEntities = mutableListOf<PendingTrackRestoreEntity>()
                    val now = System.currentTimeMillis()

                    for (state in tracksByOrigId.values) {
                        val matched = matcher.match(
                            originalTrackId = state.originalTrackId,
                            songId = state.songId,
                            relativePath = state.relativePath,
                            title = state.title,
                            artist = state.artist,
                            album = state.album,
                            durationMs = state.durationMs
                        )
                        if (matched != null) {
                            matchedByOrigId[state.originalTrackId] = matched
                            val eqJson = state.eqGainsDb?.takeIf { it.size == 10 }?.joinToString(",")
                            trackDao.applyRestoredTrackState(
                                trackId = matched.id,
                                favorite = state.favorite,
                                favoritedAt = state.favoritedAt,
                                titleOverride = state.title.takeIf { it.isNotBlank() && isReplace },
                                artistOverride = state.artist.takeIf { it.isNotBlank() && isReplace },
                                albumArtistOverride = state.albumArtist.takeIf { !it.isNullOrBlank() && isReplace },
                                albumOverride = state.album.takeIf { it.isNotBlank() && isReplace },
                                genreOverride = state.genreOverride,
                                autoGenre = state.autoGenre,
                                language = state.language,
                                languageOverride = state.languageOverride,
                                artworkKey = state.artworkKey,
                                eqGainsJson = eqJson,
                                forceOverwrite = isReplace
                            )
                            matchedCount++
                        } else {
                            val memberships = membershipsByOrigId[state.originalTrackId].orEmpty()
                            val hasMeaningfulState = state.favorite ||
                                !state.genreOverride.isNullOrBlank() ||
                                !state.autoGenre.isNullOrBlank() ||
                                !state.language.isNullOrBlank() ||
                                !state.languageOverride.isNullOrBlank() ||
                                !state.artworkKey.isNullOrBlank() ||
                                (state.eqGainsDb != null && state.eqGainsDb.size == 10) ||
                                memberships.isNotEmpty()
                            if (hasMeaningfulState) {
                                pendingEntities += PendingTrackRestoreEntity(
                                    id = state.originalTrackId,
                                    originalTrackId = state.originalTrackId,
                                    songId = state.songId,
                                    relativePath = state.relativePath,
                                    title = state.title,
                                    artist = state.artist,
                                    album = state.album,
                                    durationMs = state.durationMs,
                                    fingerprint = TrackMatcher.fingerprint(state.title, state.artist),
                                    favorite = state.favorite,
                                    favoritedAt = state.favoritedAt,
                                    titleOverride = state.title.takeIf { it.isNotBlank() && isReplace },
                                    artistOverride = state.artist.takeIf { it.isNotBlank() && isReplace },
                                    albumArtistOverride = state.albumArtist.takeIf { !it.isNullOrBlank() && isReplace },
                                    albumOverride = state.album.takeIf { it.isNotBlank() && isReplace },
                                    genreOverride = state.genreOverride,
                                    autoGenre = state.autoGenre,
                                    language = state.language,
                                    languageOverride = state.languageOverride,
                                    artworkKey = state.artworkKey,
                                    eqGainsJson = state.eqGainsDb?.takeIf { it.size == 10 }?.joinToString(","),
                                    playlistMembershipsJson = BackupJsonCodec.encodePlaylistMemberships(memberships),
                                    createdAt = now
                                )
                                deferredCount++
                            }
                        }
                    }

                    if (pendingEntities.isNotEmpty()) {
                        pendingRestoreDao.upsertAll(pendingEntities)
                    }

                    // 5. Populate matched tracks into playlists in original saved order
                    for (pl in payload.playlists) {
                        val orderedMatchedIds = pl.entries
                            .sortedBy { it.position }
                            .mapNotNull { entry -> matchedByOrigId[entry.originalTrackId]?.id }
                            .distinct()
                        if (isReplace || pl.id in newlyCreatedPlaylists) {
                            playlistDao.reorderPlaylistTracks(pl.id, orderedMatchedIds, pl.updatedAt)
                        } else if (orderedMatchedIds.isNotEmpty()) {
                            playlistDao.addTracksToPlaylist(pl.id, orderedMatchedIds, pl.updatedAt)
                        }
                    }

                    // 6. Restore listening sessions (remapping matched trackIds and deduplicating in MERGE mode)
                    if (payload.listenSessions.isNotEmpty()) {
                        val existingSessions = if (isReplace) emptyList() else listenSessionDao.getAllSessions()
                        val existingById = existingSessions.associateBy { it.id }
                        val toInsert = mutableListOf<ListenSessionEntity>()

                        for (s in payload.listenSessions) {
                            val matchedTrack = matchedByOrigId[s.trackId]
                                ?: matcher.match(s.trackId, null, null, s.trackTitle, s.artist, s.album, s.trackDurationMs)
                            val resolvedTrackId = matchedTrack?.id ?: s.trackId
                            if (!isReplace) {
                                if (s.id in existingById) continue
                                val duplicate = existingSessions.any { ex ->
                                    isDuplicateSession(
                                        existingTrackId = ex.trackId,
                                        existingTitle = ex.trackTitle,
                                        existingArtist = ex.artist,
                                        existingStartedAt = ex.startedAt,
                                        candidateTrackId = resolvedTrackId,
                                        candidateTitle = s.trackTitle,
                                        candidateArtist = s.artist,
                                        candidateStartedAt = s.startedAt
                                    )
                                }
                                if (duplicate) continue
                            }
                            toInsert += ListenSessionEntity(
                                id = s.id,
                                trackId = resolvedTrackId,
                                trackTitle = s.trackTitle,
                                artist = s.artist,
                                album = s.album,
                                effectiveGenre = s.effectiveGenre,
                                startedAt = s.startedAt,
                                endedAt = s.endedAt,
                                durationHeardMs = s.durationHeardMs,
                                trackDurationMs = s.trackDurationMs,
                                qualifiedPlay = s.qualifiedPlay
                            )
                        }
                        if (toInsert.isNotEmpty()) {
                            listenSessionDao.insertAll(toInsert)
                            sessionsRestored = toInsert.size
                        }
                    }

                    // 7. Restore cached lyrics (also re-keying to matched local track IDs by both trackId and songId)
                    if (payload.lyrics.isNotEmpty()) {
                        val matchedBySongId = HashMap<String, Track>()
                        for (state in tracksByOrigId.values) {
                            val matched = matchedByOrigId[state.originalTrackId] ?: continue
                            state.songId?.takeIf { it.isNotBlank() }?.let { matchedBySongId[it] = matched }
                        }
                        val lyricsEntities = mutableListOf<LyricsCacheEntity>()
                        for (l in payload.lyrics) {
                            lyricsEntities += LyricsCacheEntity(
                                trackId = l.trackId,
                                sourceName = l.sourceName,
                                isSynchronized = l.isSynchronized,
                                rawContent = l.rawContent,
                                contentHash = l.contentHash,
                                updatedAt = l.updatedAt
                            )
                            val matched = matchedByOrigId[l.trackId] ?: matchedBySongId[l.trackId]
                            val localKey = matched?.let { it.songId?.takeIf { s -> s.isNotBlank() } ?: it.id }
                            if (localKey != null && localKey != l.trackId) {
                                lyricsEntities += LyricsCacheEntity(
                                    trackId = localKey,
                                    sourceName = l.sourceName,
                                    isSynchronized = l.isSynchronized,
                                    rawContent = l.rawContent,
                                    contentHash = l.contentHash,
                                    updatedAt = l.updatedAt
                                )
                            }
                        }
                        metaDao.insertLyricsAll(lyricsEntities)
                        lyricsRestored = payload.lyrics.size
                    }

                    // 7.5. Restore saved yearly recap snapshots (never let unfinalized overwrite finalized in MERGE)
                    if (payload.yearlyRecaps.isNotEmpty()) {
                        val existingByYear = if (isReplace) emptyMap() else yearlyRecapDao.getAll().associateBy { it.year }
                        val recapsToUpsert = mutableListOf<YearlyRecapEntity>()
                        for (recap in payload.yearlyRecaps) {
                            val existing = existingByYear[recap.year]
                            val shouldWrite = isReplace ||
                                existing == null ||
                                (recap.isFinalized && !existing.isFinalized) ||
                                (recap.isFinalized == existing.isFinalized && recap.generatedAtMs >= existing.generatedAtMs)
                            if (shouldWrite) {
                                recapsToUpsert += YearlyRecapEntity(
                                    year = recap.year,
                                    isFinalized = recap.isFinalized,
                                    generatedAtMs = recap.generatedAtMs,
                                    payloadJson = YearlyRecapJsonCodec.encode(recap)
                                )
                            }
                        }
                        if (recapsToUpsert.isNotEmpty()) {
                            yearlyRecapDao.upsertAll(recapsToUpsert)
                            yearlyRecapsRestored = recapsToUpsert.size
                        }
                    }
                }

                // 8. Optionally restore appearance, shelf, visualizer, motion, experimental, and global EQ settings
                val settingsToRestore = if (restoreSettings) payload.settings else null
                val appliedSettings = settingsToRestore != null
                if (settingsToRestore != null) {
                    settingsRepository.applyRestoredSettings(settingsToRestore)
                }

                val summary = BackupImportSummary(
                    matchedTracks = matchedCount,
                    deferredTracks = deferredCount,
                    playlistsRestored = playlistsRestored,
                    sessionsRestored = sessionsRestored,
                    artworkRestored = artworkRestored,
                    lyricsRestored = lyricsRestored,
                    yearlyRecapsRestored = yearlyRecapsRestored,
                    settingsRestored = appliedSettings
                )
                _progress.value = BackupProgressState(isRunning = false, lastSummary = summary.formatMessage())
                summary
            }.onFailure { err ->
                _progress.value = BackupProgressState(
                    isRunning = false,
                    lastSummary = "Import failed: ${err.message ?: "Unknown error"}"
                )
            }
        }
    }

    /**
     * Automatically re-links deferred backup entries against newly imported or server-synced tracks.
     * Returns the number of pending entries fulfilled.
     */
    suspend fun reconcilePendingRestores(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            var fulfilledCount = 0
            database.withTransaction {
                val pending = pendingRestoreDao.getAll()
                if (pending.isEmpty()) return@withTransaction

                val localTracks = trackDao.getAllTracks()
                    .map { it.toDomain() }
                    .filter { it.source != TrackSource.DEMO }
                if (localTracks.isEmpty()) return@withTransaction

                val matcher = TrackMatcher.Index(localTracks)
                val matchedPairs = mutableListOf<Pair<PendingTrackRestoreEntity, Track>>()
                for (entry in pending) {
                    val matched = matcher.match(
                        originalTrackId = entry.originalTrackId,
                        songId = entry.songId,
                        relativePath = entry.relativePath,
                        title = entry.title,
                        artist = entry.artist,
                        album = entry.album,
                        durationMs = entry.durationMs
                    )
                    if (matched != null) {
                        matchedPairs += entry to matched
                    }
                }
                if (matchedPairs.isEmpty()) return@withTransaction

                val playlistAdditions = LinkedHashMap<String, MutableList<Pair<Int, String>>>()
                val fulfilledIds = mutableListOf<String>()

                for ((entry, matched) in matchedPairs) {
                    trackDao.applyRestoredTrackState(
                        trackId = matched.id,
                        favorite = entry.favorite,
                        favoritedAt = entry.favoritedAt,
                        titleOverride = entry.titleOverride,
                        artistOverride = entry.artistOverride,
                        albumArtistOverride = entry.albumArtistOverride,
                        albumOverride = entry.albumOverride,
                        genreOverride = entry.genreOverride,
                        autoGenre = entry.autoGenre,
                        language = entry.language,
                        languageOverride = entry.languageOverride,
                        artworkKey = entry.artworkKey,
                        eqGainsJson = entry.eqGainsJson,
                        forceOverwrite = false
                    )

                    listenSessionDao.remapTrackId(entry.originalTrackId, matched.id)

                    val cachedLyrics = metaDao.getCachedLyrics(entry.originalTrackId)
                        ?: entry.songId?.takeIf { it.isNotBlank() }?.let { metaDao.getCachedLyrics(it) }
                    val targetLyricsKey = matched.songId?.takeIf { it.isNotBlank() } ?: matched.id
                    if (cachedLyrics != null && targetLyricsKey != cachedLyrics.trackId) {
                        metaDao.upsertLyrics(cachedLyrics.copy(trackId = targetLyricsKey))
                    }

                    for (membership in BackupJsonCodec.decodePlaylistMemberships(entry.playlistMembershipsJson)) {
                        playlistAdditions.getOrPut(membership.playlistId) { mutableListOf() }
                            .add(membership.position to matched.id)
                    }
                    fulfilledIds += entry.id
                }

                val now = System.currentTimeMillis()
                for ((playlistId, additions) in playlistAdditions) {
                    if (playlistDao.getPlaylistById(playlistId) == null) continue
                    val existingRefs = playlistDao.getPlaylistTracks(playlistId)
                    val existingSet = existingRefs.map { it.trackId }.toMutableSet()
                    val merged = mutableListOf<Pair<Int, String>>()
                    existingRefs.forEach { merged += it.position to it.trackId }
                    additions.sortedBy { it.first }.forEach { (pos, trackId) ->
                        if (existingSet.add(trackId)) {
                            merged += pos to trackId
                        }
                    }
                    val reordered = merged.sortedBy { it.first }.mapIndexed { index, (_, trackId) ->
                        PlaylistTrackEntity(playlistId = playlistId, trackId = trackId, position = index)
                    }
                    playlistDao.clearPlaylistTracks(playlistId)
                    if (reordered.isNotEmpty()) {
                        playlistDao.insertPlaylistTracks(reordered)
                    }
                    playlistDao.touchPlaylist(playlistId, now)
                }

                fulfilledIds.chunked(500).forEach { chunk ->
                    pendingRestoreDao.deleteByIds(chunk)
                }
                fulfilledCount = matchedPairs.size
            }
            fulfilledCount
        }
    }

    suspend fun clearPendingRestores() = withContext(Dispatchers.IO) {
        mutex.withLock {
            pendingRestoreDao.clearAll()
        }
    }

    companion object {
        internal const val SESSION_DEDUP_WINDOW_MS = 4_000L

        internal fun isDuplicateSession(
            existingTrackId: String,
            existingTitle: String,
            existingArtist: String,
            existingStartedAt: Long,
            candidateTrackId: String,
            candidateTitle: String,
            candidateArtist: String,
            candidateStartedAt: Long
        ): Boolean {
            if (abs(existingStartedAt - candidateStartedAt) > SESSION_DEDUP_WINDOW_MS) return false
            if (existingTrackId.isNotBlank() && existingTrackId == candidateTrackId) return true
            return TrackMatcher.normalize(existingTitle) == TrackMatcher.normalize(candidateTitle) &&
                TrackMatcher.normalize(existingArtist) == TrackMatcher.normalize(candidateArtist)
        }
    }
}
