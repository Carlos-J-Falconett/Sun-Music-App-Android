package com.sunmusic.app.core.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.LyricsCacheEntity
import com.sunmusic.app.core.database.ServerCatalogItemEntity
import com.sunmusic.app.core.database.SyncDao
import com.sunmusic.app.core.database.SyncMirrorEntity
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.database.toEntity
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.lyrics.EnhancedLrcParser
import com.sunmusic.app.core.lyrics.LyricsRepository
import com.sunmusic.app.core.media.SunPlaybackService
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.network.MediaServerClient
import com.sunmusic.app.core.network.MediaServerConfig
import com.sunmusic.app.core.network.MediaServerProtocol
import com.sunmusic.app.core.network.MediaServerUrlValidator
import com.sunmusic.app.core.network.SecureCredentialStore
import com.sunmusic.app.core.network.ServerConnectionCheck
import com.sunmusic.app.core.network.SunLibraryQuality
import com.sunmusic.app.core.preferences.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

data class DownloadProgressState(
    val isDownloading: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val failed: Int = 0,
    val currentTitle: String = "",
    val lastSummary: String? = null
)

data class MetadataSyncProgressState(
    val isRunning: Boolean = false,
    val phase: String = "",
    val completed: Int = 0,
    val total: Int = 0
)

data class MetadataRefreshSummary(
    val tracksProcessed: Int,
    val coversUpdated: Int,
    val genresUpdated: Int,
    val languagesUpdated: Int,
    val deletedCount: Int = 0
) {
    fun formatMessage(): String = buildString {
        append("Updated $tracksProcessed song(s): ")
        append("$coversUpdated cover(s), $genresUpdated genre(s), $languagesUpdated language(s)")
        if (deletedCount > 0) append(" · removed $deletedCount")
    }
}

class MediaServerRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val syncDao: SyncDao,
    private val metaDao: LibraryMetaDao,
    private val artworkCache: ArtworkCache,
    private val settingsRepository: SettingsRepository,
    private val credentialStore: SecureCredentialStore,
    private val client: MediaServerClient
) {
    companion object {
        private const val SECRET_SLOT = "primary_media_server"
        private const val LEGACY_SYNC_WORK_NAME = "sun_media_server_sync"
    }

    val serverConfigFlow: Flow<MediaServerConfig> = settingsRepository.mediaServerConfigFlow

    private val _connectionStatus = MutableStateFlow<ServerConnectionCheck?>(null)
    val connectionStatusFlow: StateFlow<ServerConnectionCheck?> = _connectionStatus.asStateFlow()

    private val _downloadProgress = MutableStateFlow(DownloadProgressState())
    val downloadProgressFlow: StateFlow<DownloadProgressState> = _downloadProgress.asStateFlow()

    private val _metadataSyncProgress = MutableStateFlow(MetadataSyncProgressState())
    val metadataSyncProgressFlow: StateFlow<MetadataSyncProgressState> = _metadataSyncProgress.asStateFlow()

    private val catalogMutex = Mutex()
    private val activeDownloadWorkId = AtomicReference<UUID?>(null)
    @Volatile
    private var onTracksSynced: (suspend (List<Track>) -> Unit)? = null

    fun setOnTracksSyncedListener(listener: suspend (List<Track>) -> Unit) {
        onTracksSynced = listener
    }

    suspend fun getSavedSecret(): String = credentialStore.readSecret(SECRET_SLOT)?.trim().orEmpty()

    suspend fun hasSavedSecret(): Boolean = getSavedSecret().isNotBlank()

    /**
     * Only Sun / Custom streams take the token as a Bearer header; the other protocols carry it in the
     * stream URL, so the header is scoped to the configured server origin and never sent anywhere else.
     */
    private fun applyStreamingAuth(config: MediaServerConfig, secret: String) {
        if (config.protocol == MediaServerProtocol.SUN_SERVER && config.isConfigured) {
            val origin = MediaServerUrlValidator.canonicalize(config.serverUrl, config.allowLocalNetworkHttp).getOrNull()
            SunPlaybackService.updateBearerToken(secret, origin)
        } else {
            SunPlaybackService.updateBearerToken(null)
        }
    }

    suspend fun initializeStreamingAuth() {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(LEGACY_SYNC_WORK_NAME) }
        val secret = getSavedSecret()
        val config = serverConfigFlow.first()
        applyStreamingAuth(config, secret)
        if (config.isConfigured && secret.isNotBlank()) {
            val check = client.testConnection(config, secret)
            _connectionStatus.value = check
        }
    }

    suspend fun saveServerConfiguration(config: MediaServerConfig, rawSecret: String): Result<MediaServerConfig> {
        val canonical = MediaServerUrlValidator
            .canonicalize(config.serverUrl, config.allowLocalNetworkHttp)
            .getOrElse { return Result.failure(it) }

        val cleanSecret = rawSecret.trim()
        val normalized = config.copy(serverUrl = canonical, username = config.username.trim())
        settingsRepository.saveMediaServerConfig(normalized)
        if (cleanSecret.isNotBlank()) {
            credentialStore.saveSecret(SECRET_SLOT, cleanSecret)
            applyStreamingAuth(normalized, cleanSecret)
        } else {
            applyStreamingAuth(normalized, getSavedSecret())
        }
        return Result.success(normalized)
    }

    suspend fun disconnectServer(clearImportedCatalog: Boolean) = withContext(Dispatchers.IO) {
        cancelBulkDownload()
        val current = serverConfigFlow.first()
        if (clearImportedCatalog && current.serverId.isNotBlank()) {
            syncDao.clearServerCatalog(current.serverId)
            syncDao.clearAllSyncMirrors()
            trackDao.deleteBySource(TrackSource.MEDIA_SERVER.wireValue)
            trackDao.deleteBySource(TrackSource.PLEX.wireValue)
            File(File(context.applicationContext.filesDir, "Music"), "Server/${current.serverId}").deleteRecursively()
        }
        credentialStore.clearSecret(SECRET_SLOT)
        SunPlaybackService.updateBearerToken(null)
        _connectionStatus.value = null
        settingsRepository.saveMediaServerConfig(MediaServerConfig())
    }

    suspend fun testConnection(config: MediaServerConfig, secretOverride: String? = null): ServerConnectionCheck {
        val secret = secretOverride?.trim()?.takeIf { it.isNotBlank() } ?: getSavedSecret()
        val check = client.testConnection(config, secret)
        _connectionStatus.value = check
        return check
    }

    suspend fun refreshCatalog(fullReset: Boolean = false): Result<Int> =
        syncCatalogInternal(fullReset = fullReset, applyServerMetadataFixes = false).map { it.tracksProcessed }

    /**
     * Pulls the full catalog from cursor 0, re-fetches updated album covers into persistent storage,
     * applies server-side genre fixes and added languages, clears stale local overrides/suggestions
     * where the server now supplies valid metadata, and persists everything to Room.
     */
    suspend fun refreshMetadataAndArtwork(): Result<MetadataRefreshSummary> =
        syncCatalogInternal(fullReset = true, applyServerMetadataFixes = true)

    private suspend fun syncCatalogInternal(
        fullReset: Boolean,
        applyServerMetadataFixes: Boolean
    ): Result<MetadataRefreshSummary> = withContext(Dispatchers.IO) {
        catalogMutex.withLock {
            val config = serverConfigFlow.first()
            if (!config.isConfigured) {
                return@withLock Result.failure(IllegalStateException("No media server configured."))
            }
            val secret = getSavedSecret()
            if (secret.isBlank()) {
                return@withLock Result.failure(IllegalStateException("No server token saved. Paste your token in Media Server settings."))
            }
            applyStreamingAuth(config, secret)

            _metadataSyncProgress.value = MetadataSyncProgressState(
                isRunning = true,
                phase = if (applyServerMetadataFixes) "Fetching metadata from ${config.protocol.label}..." else "Fetching catalog from ${config.protocol.label}..."
            )

            try {
                val cursorKey = "catalog_${config.serverId}_${config.protocol.name}_${config.libraryQuality.wireValue}"
                val initialCursor = if (fullReset) 0L else (syncDao.getMirror(cursorKey)?.cursor?.toLongOrNull() ?: 0L)

                val fetchResult = client.fetchCatalog(config, secret, sinceCursor = initialCursor)
                    .getOrElse { return@withLock Result.failure(it) }

                val now = System.currentTimeMillis()
                val serverId = config.serverId
                val existingTracksById = trackDao.getAllTracks().associateBy { it.id }

                val activeRemotes = fetchResult.tracks.filterNot { it.deleted }
                val fetchPerTrack = activeRemotes.size <= 150

                fun coverGroupKey(remote: com.sunmusic.app.core.network.RemoteCatalogTrack): String? {
                    val coverId = remote.coverArtId?.takeIf { it.isNotBlank() } ?: return null
                    if (!remote.coverHash.isNullOrBlank()) return "hash::${remote.coverHash}"
                    val albumClean = remote.album.trim()
                    if (fetchPerTrack || albumClean.isEmpty() || albumClean.equals("Unknown Album", ignoreCase = true)) {
                        return "item::$coverId"
                    }
                    val owner = (remote.albumArtist ?: remote.artist).trim().lowercase()
                    return "album::$owner::${albumClean.lowercase()}"
                }

                // Collect candidate coverArtIds per group so a single track's missing cover falls back cleanly
                val coverCandidatesByGroup = LinkedHashMap<String, MutableList<String>>()
                for (remote in activeRemotes) {
                    val groupKey = coverGroupKey(remote) ?: continue
                    val coverId = remote.coverArtId ?: continue
                    val list = coverCandidatesByGroup.getOrPut(groupKey) { mutableListOf() }
                    if (list.size < 3 && coverId !in list) list.add(coverId)
                }

                val artworkKeyByGroup = ConcurrentHashMap<String, String>()
                if (coverCandidatesByGroup.isNotEmpty()) {
                    val totalGroups = coverCandidatesByGroup.size
                    val doneGroups = AtomicInteger(0)
                    _metadataSyncProgress.value = MetadataSyncProgressState(
                        isRunning = true,
                        phase = "Refreshing album covers...",
                        completed = 0,
                        total = totalGroups
                    )
                    val semaphore = Semaphore(8)
                    coroutineScope {
                        coverCandidatesByGroup.entries.map { (groupKey, candidateIds) ->
                            async {
                                semaphore.withPermit {
                                    var savedKey: String? = null
                                    for (coverId in candidateIds) {
                                        val bytes = client.fetchArtworkBytes(config, secret, coverId)
                                        if (bytes != null) {
                                            savedKey = artworkCache.saveArtworkBytes(bytes)
                                            if (savedKey != null) break
                                        }
                                    }
                                    if (savedKey != null) {
                                        artworkKeyByGroup[groupKey] = savedKey
                                    }
                                    val done = doneGroups.incrementAndGet()
                                    if (done == totalGroups || done % 5 == 0) {
                                        _metadataSyncProgress.value = MetadataSyncProgressState(
                                            isRunning = true,
                                            phase = "Refreshing album covers...",
                                            completed = done,
                                            total = totalGroups
                                        )
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                _metadataSyncProgress.value = MetadataSyncProgressState(
                    isRunning = true,
                    phase = "Saving updated tracks...",
                    completed = 0,
                    total = fetchResult.tracks.size
                )

                val catalogEntities = mutableListOf<ServerCatalogItemEntity>()
                val trackEntities = mutableListOf<com.sunmusic.app.core.database.TrackEntity>()
                var deletedCount = 0
                var coversUpdated = 0
                var genresUpdated = 0
                var languagesUpdated = 0

                for (remote in fetchResult.tracks) {
                    val existingCatalog = syncDao.getServerCatalogItem(serverId, remote.songId)
                    val stableTrackId = existingCatalog?.id
                        ?: UUID.nameUUIDFromBytes("$serverId::${remote.songId}".toByteArray()).toString()

                    if (remote.deleted) {
                        val existingDeleted = existingTracksById[stableTrackId]
                        trackDao.deleteById(stableTrackId)
                        val rel = existingDeleted?.relativePath?.takeIf { it.startsWith("Server/") }
                        if (rel != null) {
                            runCatching { File(File(context.applicationContext.filesDir, "Music"), rel).delete() }
                        }
                        val delLyricsKey = remote.songId.ifBlank { stableTrackId }
                        if (metaDao.getCachedLyrics(delLyricsKey)?.sourceName == LyricsRepository.SOURCE_MEDIA_SERVER) {
                            metaDao.deleteCachedLyrics(delLyricsKey)
                        }
                        deletedCount++
                        continue
                    }

                    val existingTrack = existingTracksById[stableTrackId]
                    val fetchedCoverKey = coverGroupKey(remote)?.let { artworkKeyByGroup[it] }
                    val resolvedArtworkKey = if (applyServerMetadataFixes) {
                        fetchedCoverKey ?: existingTrack?.artworkKey
                    } else {
                        existingTrack?.artworkKey?.takeIf { it.isNotBlank() } ?: fetchedCoverKey
                    }
                    if (fetchedCoverKey != null && resolvedArtworkKey == fetchedCoverKey && fetchedCoverKey != existingTrack?.artworkKey) {
                        coversUpdated++
                        artworkCache.evictFromMemory(existingTrack?.artworkKey)
                    }

                    val existingDownloaded = existingCatalog?.downloadedRelativePath
                        ?.takeIf { !it.startsWith("Server/") || it.contains("/${config.libraryQuality.wireValue}/") }

                    val serverHasValidGenre = Track.isValidGenreTag(remote.genre)
                    val cleanServerLanguage = com.sunmusic.app.core.metadata.MetadataTextAnalyzer
                        .normalizeLanguageLabel(remote.language)

                    val prevEffectiveGenre = existingTrack?.let {
                        Track.resolveEffectiveGenre(it.genreOverride, it.genre, it.autoGenre)
                    }
                    val prevEffectiveLanguage = existingTrack?.let {
                        Track.resolveEffectiveLanguage(it.languageOverride, it.serverLanguage, it.language)
                    }

                    // User overrides and locally enriched metadata stay strictly app-owned.
                    val resolvedGenreOverride = existingTrack?.genreOverride?.takeIf { Track.isValidGenreTag(it) }
                    val resolvedLanguageOverride = existingTrack?.languageOverride?.takeIf { Track.isValidGenreTag(it) }
                    val resolvedServerLanguage = cleanServerLanguage
                        ?: if (applyServerMetadataFixes) null else existingTrack?.serverLanguage

                    catalogEntities.add(
                        ServerCatalogItemEntity(
                            id = stableTrackId,
                            serverId = serverId,
                            songId = remote.songId,
                            title = remote.title,
                            artist = remote.artist,
                            album = remote.album,
                            genre = remote.genre,
                            year = remote.year,
                            trackNumber = remote.trackNumber,
                            durationMs = remote.durationMs,
                            codec = remote.codec,
                            bitRateKbps = remote.bitRateKbps,
                            sampleRate = remote.sampleRate,
                            bitDepth = remote.bitDepth,
                            coverArtId = remote.coverArtId,
                            lyricsHash = remote.lyricsHash,
                            downloadedRelativePath = existingDownloaded,
                            updatedAt = now
                        )
                    )

                    val track = Track(
                        id = stableTrackId,
                        relativePath = existingDownloaded.orEmpty(),
                        contentUri = null,
                        source = if (config.protocol == com.sunmusic.app.core.network.MediaServerProtocol.PLEX) {
                            TrackSource.PLEX
                        } else {
                            TrackSource.MEDIA_SERVER
                        },
                        sourceRef = serverId,
                        title = remote.title,
                        artist = remote.artist,
                        albumArtist = remote.albumArtist,
                        album = remote.album,
                        genre = remote.genre,
                        genreOverride = resolvedGenreOverride,
                        autoGenre = if (serverHasValidGenre) null else existingTrack?.autoGenre,
                        suggestedGenre = if (serverHasValidGenre) null else existingTrack?.suggestedGenre,
                        genreSuggestionConfidence = if (serverHasValidGenre) null else existingTrack?.genreSuggestionConfidence,
                        genreSuggestionSource = if (serverHasValidGenre) null else existingTrack?.genreSuggestionSource,
                        genreLookupKey = if (serverHasValidGenre) null else existingTrack?.genreLookupKey,
                        genreLookupAt = if (serverHasValidGenre) null else existingTrack?.genreLookupAt,
                        language = existingTrack?.language,
                        languageOverride = resolvedLanguageOverride,
                        serverLanguage = resolvedServerLanguage,
                        year = remote.year,
                        trackNumber = remote.trackNumber,
                        durationMs = remote.durationMs,
                        artworkKey = resolvedArtworkKey,
                        favorite = existingTrack?.favorite ?: false,
                        favoritedAt = existingTrack?.favoritedAt,
                        addedAt = existingTrack?.addedAt ?: now,
                        codec = remote.codec,
                        sampleRate = remote.sampleRate,
                        bitDepth = remote.bitDepth,
                        bitRateKbps = remote.bitRateKbps,
                        eqGainsDb = existingTrack?.eqGainsJson?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.size == 10 },
                        serverId = serverId,
                        serverKey = remote.itemId,
                        songId = remote.songId,
                        lyricsHash = remote.lyricsHash
                    )
                    if (Track.isValidGenreTag(track.effectiveGenre) &&
                        !track.effectiveGenre.equals(prevEffectiveGenre, ignoreCase = true)
                    ) {
                        genresUpdated++
                    }
                    if (Track.isValidGenreTag(track.effectiveLanguage) &&
                        !track.effectiveLanguage.equals(prevEffectiveLanguage, ignoreCase = true)
                    ) {
                        languagesUpdated++
                    }
                    trackEntities.add(track.toEntity())

                    val lyricsKey = remote.songId.ifBlank { stableTrackId }
                    if (remote.hasLyrics) {
                        val cachedLyrics = metaDao.getCachedLyrics(lyricsKey)
                        if (cachedLyrics == null ||
                            cachedLyrics.sourceName != LyricsRepository.SOURCE_MEDIA_SERVER ||
                            (remote.lyricsHash != null && cachedLyrics.contentHash != remote.lyricsHash)
                        ) {
                            val lrcText = client.fetchLyrics(config, secret, remote.itemId)
                            if (!lrcText.isNullOrBlank()) {
                                val parsed = EnhancedLrcParser.parse(lrcText)
                                metaDao.upsertLyrics(
                                    LyricsCacheEntity(
                                        trackId = lyricsKey,
                                        sourceName = LyricsRepository.SOURCE_MEDIA_SERVER,
                                        isSynchronized = parsed.isSynchronized,
                                        rawContent = lrcText,
                                        contentHash = remote.lyricsHash,
                                        updatedAt = now
                                    )
                                )
                            }
                        }
                    } else if (config.protocol == MediaServerProtocol.SUN_SERVER) {
                        // Only delete lyrics previously fetched from the media server — never wipe LRCLIB,
                        // embedded, or backup-restored lyrics!
                        if (metaDao.getCachedLyrics(lyricsKey)?.sourceName == LyricsRepository.SOURCE_MEDIA_SERVER) {
                            metaDao.deleteCachedLyrics(lyricsKey)
                        }
                    }
                }

                if (catalogEntities.isNotEmpty()) {
                    syncDao.upsertServerCatalogItems(catalogEntities)
                    trackDao.upsertAll(trackEntities)
                    val listener = onTracksSynced
                    if (listener != null && trackEntities.isNotEmpty()) {
                        runCatching { listener(trackEntities.map { it.toDomain() }) }
                    }
                }
                // Prune server tracks removed from the server during full catalog scans
                val isFullSnapshot = fullReset || config.protocol != MediaServerProtocol.SUN_SERVER
                if (isFullSnapshot && fetchResult.tracks.isNotEmpty()) {
                    val activeIds = trackEntities.map { it.id }.toSet()
                    val staleIds = existingTracksById.values
                        .filter { it.serverId == serverId && it.id !in activeIds }
                        .map { it.id }
                    if (staleIds.isNotEmpty()) {
                        staleIds.chunked(500).forEach { chunk -> trackDao.deleteByIds(chunk) }
                        deletedCount += staleIds.size
                    }
                }
                syncDao.upsertMirror(SyncMirrorEntity(key = cursorKey, cursor = fetchResult.nextCursor.toString(), updatedAt = now))
                settingsRepository.updateMediaServerLastSync(now)

                val summary = MetadataRefreshSummary(
                    tracksProcessed = trackEntities.size,
                    coversUpdated = coversUpdated,
                    genresUpdated = genresUpdated,
                    languagesUpdated = languagesUpdated,
                    deletedCount = deletedCount
                )
                _connectionStatus.value = ServerConnectionCheck(
                    ok = true,
                    serverName = config.protocol.label,
                    version = config.libraryQuality.wireValue,
                    latencyMs = 0L,
                    message = if (applyServerMetadataFixes) {
                        "Connected · ${summary.formatMessage()}"
                    } else {
                        "Connected · Synced ${trackEntities.size} track(s)" +
                            (if (deletedCount > 0) ", removed $deletedCount" else "")
                    }
                )
                Result.success(summary)
            } finally {
                _metadataSyncProgress.value = MetadataSyncProgressState()
            }
        }
    }

    fun isTrackDownloadedLocally(track: Track, requiredQuality: SunLibraryQuality? = null): Boolean {
        if (track.source != TrackSource.MEDIA_SERVER && track.source != TrackSource.PLEX) return true
        if (track.relativePath.isBlank()) return false
        if (requiredQuality != null && track.relativePath.startsWith("Server/") &&
            !track.relativePath.contains("/${requiredQuality.wireValue}/")
        ) {
            return false
        }
        val file = File(File(context.applicationContext.filesDir, "Music"), track.relativePath)
        return file.exists() && file.length() > 0L
    }

    /**
     * Downloads a single Media Server track onto the phone for offline playback using resumable `.part` + Range.
     */
    suspend fun downloadTrackForOffline(track: Track): Result<String> = withContext(Dispatchers.IO) {
        val itemId = track.serverKey ?: track.songId
            ?: return@withContext Result.failure(IllegalArgumentException("Track has no server item ID."))
        val songId = track.songId ?: itemId
        val config = serverConfigFlow.first()
        if (!config.isConfigured) return@withContext Result.failure(IllegalStateException("Media server not configured."))
        if (!track.serverId.isNullOrBlank() && track.serverId != config.serverId) {
            return@withContext Result.failure(IllegalStateException("Track belongs to a different media server."))
        }
        val secret = getSavedSecret()

        val ext = track.codec?.lowercase()?.takeIf { it.length in 2..5 } ?: "mp3"
        val safeServer = config.serverId.ifBlank { "server" }
        val relativePath = "Server/$safeServer/${config.libraryQuality.wireValue}/${track.id}.$ext"
        val destFile = File(File(context.applicationContext.filesDir, "Music"), relativePath)

        val ok = client.downloadAudioFile(config, secret, itemId, destFile)
        if (!ok) {
            return@withContext Result.failure(IllegalStateException("Failed to download ${track.title}."))
        }

        syncDao.markServerItemDownloaded(config.serverId, songId, relativePath)
        // Re-read the latest persisted row so background downloads never overwrite freshly synced covers, genres, or languages.
        val latest = trackDao.getTrackById(track.id)?.toDomain() ?: track
        trackDao.upsert(latest.copy(relativePath = relativePath).toEntity())
        Result.success(relativePath)
    }

    internal fun claimActiveDownloadWorkIfUnset(workId: UUID) {
        activeDownloadWorkId.compareAndSet(null, workId)
    }

    internal fun updateDownloadProgress(state: DownloadProgressState, workId: UUID? = null) {
        if (workId != null) {
            val active = activeDownloadWorkId.get()
            if (active != null && active != workId) return
        }
        _downloadProgress.value = state
    }

    /**
     * Enqueues a foreground WorkManager download job (`SunDownloadWorker`) so music keeps
     * downloading reliably in the background even when switching apps or locking the screen.
     */
    fun startBulkDownload(tracks: List<Track>, label: String = "music") {
        val pending = tracks.filter {
            (it.source == TrackSource.MEDIA_SERVER || it.source == TrackSource.PLEX) && !isTrackDownloadedLocally(it)
        }
        if (pending.isEmpty()) {
            _downloadProgress.value = DownloadProgressState(
                isDownloading = false,
                lastSummary = "All $label tracks are already downloaded on your phone."
            )
            return
        }

        // Write target IDs to a unique cache file so concurrent replacements never clobber the list
        val idsFile = File(context.applicationContext.cacheDir, "pending_download_ids_${UUID.randomUUID()}.txt")
        idsFile.writeText(pending.joinToString("\n") { it.id })

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SunDownloadWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SunDownloadWorker.KEY_MODE to SunDownloadWorker.MODE_TRACK_IDS_FILE,
                    SunDownloadWorker.KEY_IDS_FILE_PATH to idsFile.absolutePath,
                    SunDownloadWorker.KEY_LABEL to label
                )
            )
            .build()

        activeDownloadWorkId.set(request.id)
        _downloadProgress.value = DownloadProgressState(
            isDownloading = true,
            completed = 0,
            total = pending.size,
            failed = 0,
            currentTitle = pending.first().title
        )

        WorkManager.getInstance(context).enqueueUniqueWork(
            SunDownloadWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun startDownloadAllServerMusic() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SunDownloadWorker>()
            .setConstraints(constraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SunDownloadWorker.KEY_MODE to SunDownloadWorker.MODE_ALL_SERVER,
                    SunDownloadWorker.KEY_LABEL to "server library"
                )
            )
            .build()

        activeDownloadWorkId.set(request.id)
        _downloadProgress.value = DownloadProgressState(
            isDownloading = true,
            completed = 0,
            total = 0,
            failed = 0,
            currentTitle = "Starting background download..."
        )

        WorkManager.getInstance(context).enqueueUniqueWork(
            SunDownloadWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelBulkDownload() {
        activeDownloadWorkId.set(null)
        WorkManager.getInstance(context).cancelUniqueWork(SunDownloadWorker.WORK_NAME)
        val current = _downloadProgress.value
        _downloadProgress.value = current.copy(
            isDownloading = false,
            lastSummary = if (current.total > 0) {
                "Download cancelled after ${current.completed} of ${current.total} song(s)."
            } else {
                "Download cancelled."
            }
        )
    }

    suspend fun buildStreamUrlForTrack(track: Track): String? {
        val itemId = track.serverKey ?: track.songId ?: return null
        val config = serverConfigFlow.first()
        if (!config.isConfigured) return null
        if (!track.serverId.isNullOrBlank() && track.serverId != config.serverId) return null
        val secret = getSavedSecret()
        applyStreamingAuth(config, secret)
        return client.buildStreamUrl(config, secret, itemId)
    }

    suspend fun fetchServerLyrics(track: Track): String? {
        val itemId = track.serverKey ?: track.songId ?: return null
        val config = serverConfigFlow.first()
        if (!config.isConfigured) return null
        if (!track.serverId.isNullOrBlank() && track.serverId != config.serverId) return null
        return client.fetchLyrics(config, getSavedSecret(), itemId)
    }

    fun isOnCellularNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
}
