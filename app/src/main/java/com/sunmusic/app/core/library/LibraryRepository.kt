package com.sunmusic.app.core.library

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.room.withTransaction
import androidx.work.WorkManager
import com.sunmusic.app.SunApplication
import com.sunmusic.app.core.database.ArtistGroupLinkEntity
import com.sunmusic.app.core.database.ArtistImageEntity
import com.sunmusic.app.core.database.HiddenArtistEntity
import com.sunmusic.app.core.database.LibraryMetaDao
import com.sunmusic.app.core.database.ListenSessionDao
import com.sunmusic.app.core.database.PendingRestoreDao
import com.sunmusic.app.core.database.PlaylistDao
import com.sunmusic.app.core.database.PlaylistEntity
import com.sunmusic.app.core.database.SunDatabase
import com.sunmusic.app.core.database.SyncDao
import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.database.YearlyRecapDao
import com.sunmusic.app.core.database.toDomain
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.files.SunLocalImportWorker
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.CollectionKind
import com.sunmusic.app.core.model.DuplicateGroup
import com.sunmusic.app.core.model.LinkedFolder
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.PlaybackIssue
import com.sunmusic.app.core.model.Playlist
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.preferences.SettingsRepository
import com.sunmusic.app.core.sync.SunDownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import com.sunmusic.app.core.model.isOnDevice
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class LibrarySnapshot(
    val allTracks: List<Track> = emptyList(),
    val visibleTracks: List<Track> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val allAlbums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val allArtists: List<ArtistSummary> = emptyList(),
    val genres: List<CollectionGroup> = emptyList(),
    val languages: List<CollectionGroup> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val hiddenArtistDisplayNames: List<String> = emptyList(),
    val duplicates: List<DuplicateGroup> = emptyList()
)

data class SearchResults(
    val query: String,
    val artists: List<ArtistSummary>,
    val albums: List<AlbumGroup>,
    val tracks: List<Track>,
    val genres: List<CollectionGroup>,
    val languages: List<CollectionGroup>
) {
    val isEmpty: Boolean
        get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty() && genres.isEmpty() && languages.isEmpty()
}

class LibraryRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val listenSessionDao: ListenSessionDao,
    private val metaDao: LibraryMetaDao,
    private val syncDao: SyncDao,
    private val pendingRestoreDao: PendingRestoreDao,
    private val yearlyRecapDao: YearlyRecapDao? = null,
    private val artworkCache: ArtworkCache,
    private val database: SunDatabase? = null,
    private val settingsRepository: SettingsRepository? = null
) {
    val tracksFlow: Flow<List<Track>> = trackDao.observeAllTracks().map { list ->
        list.map { it.toDomain() }
    }

    val playlistsFlow: Flow<List<Playlist>> = combine(
        playlistDao.observePlaylists(),
        playlistDao.observeAllPlaylistTracks()
    ) { playlists, crossRefs ->
        val grouped = crossRefs.groupBy { it.playlistId }
        playlists.map { pl ->
            val ids = grouped[pl.id].orEmpty().sortedBy { it.position }.map { it.trackId }
            pl.toDomain(ids)
        }
    }

    val listenSessionsFlow: Flow<List<ListenSession>> = listenSessionDao.observeAllSessions().map { list ->
        list.map { it.toDomain() }
    }.flowOn(Dispatchers.Default)

    val linkedFoldersFlow: Flow<List<LinkedFolder>> = metaDao.observeLinkedFolders().map { list ->
        list.map { it.toDomain() }
    }

    val playbackIssuesFlow: Flow<List<PlaybackIssue>> = metaDao.observePlaybackIssues().map { list ->
        list.map { it.toDomain() }
    }

    // Decouple track/album/artist/genre/duplicate graph computation from playlist mutations so
    // playlist edits never rebuild the full library graph.
    // Settings ▸ Library: whether the library also lists stream-only server songs.
    private val includesStreamableFlow: Flow<Boolean> =
        settingsRepository?.settingsFlow?.map { it.libraryIncludesStreamable }?.distinctUntilChanged() ?: flowOf(true)

    private val baseSnapshotFlow: Flow<LibrarySnapshot> = combine(
        tracksFlow,
        metaDao.observeHiddenArtists(),
        metaDao.observeArtistGroupLinks(),
        metaDao.observeArtistImages(),
        includesStreamableFlow
    ) { allTracks, hiddenEntities, groupLinks, artistImages, includesStreamable ->
        buildSnapshot(allTracks, hiddenEntities, groupLinks, artistImages, includesStreamable)
    }
        .conflate()
        .flowOn(Dispatchers.Default)

    val librarySnapshotFlow: Flow<LibrarySnapshot> = combine(
        baseSnapshotFlow,
        playlistsFlow
    ) { base, playlists ->
        base.copy(playlists = playlists)
    }
        .conflate()
        .flowOn(Dispatchers.Default)

    private fun pickBestDisplayLabel(labels: List<String>): String {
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

    private fun buildSnapshot(
        allTracks: List<Track>,
        hiddenEntities: List<HiddenArtistEntity>,
        groupLinks: List<ArtistGroupLinkEntity> = emptyList(),
        artistImages: List<ArtistImageEntity> = emptyList(),
        includesStreamable: Boolean = true
    ): LibrarySnapshot {
        val hiddenNormalized = hiddenEntities.map { it.normalizedName }.toSet()
        // What the library lists (Shelf, the Constellation sky, genres, languages, Shuffle All): everything,
        // or only songs on this device. allTracks / allAlbums / allArtists stay complete so playback, queues,
        // stats and album/artist pages for streamed songs keep working.
        val libraryTracks = if (includesStreamable) allTracks else allTracks.filter { it.isOnDevice }
        val visibleTracks = libraryTracks.filterNot { it.ownerArtist.trim().lowercase() in hiddenNormalized }

        val allAlbums = buildAlbums(allTracks)
        val libraryAlbums = if (includesStreamable) allAlbums else buildAlbums(libraryTracks)
        val visibleAlbums = libraryAlbums.filterNot { it.artist.trim().lowercase() in hiddenNormalized }

        val allArtists = buildArtists(allTracks, allAlbums, hiddenNormalized, groupLinks, artistImages)
        val visibleArtists = if (includesStreamable) {
            allArtists.filterNot { it.isHidden }
        } else {
            buildArtists(libraryTracks, libraryAlbums, hiddenNormalized, groupLinks, artistImages).filterNot { it.isHidden }
        }

        val genres = visibleTracks
            .groupBy { it.effectiveGenre.trim().lowercase() }
            .entries
            .map { (normKey, list) ->
                val displayGenre = pickBestDisplayLabel(list.map { it.effectiveGenre.trim() })
                CollectionGroup(
                    id = "genre::$normKey",
                    kind = CollectionKind.GENRE,
                    title = displayGenre,
                    subtitle = "GENRE · ${list.size} SONGS · ${ArtistCredits.formatTotalMinutes(list.sumOf { it.durationMs })}",
                    artworkKey = list.firstNotNullOfOrNull { it.artworkKey },
                    tracks = list.sortedWith(compareBy<Track> { ArtistCredits.sortKey(it.artist) }.thenBy { it.title })
                )
            }
            .sortedBy { ArtistCredits.sortKey(it.title) }

        val languages = visibleTracks
            .groupBy { it.effectiveLanguage.trim().lowercase() }
            .entries
            .map { (normKey, list) ->
                val displayLang = pickBestDisplayLabel(list.map { it.effectiveLanguage.trim() })
                CollectionGroup(
                    id = "lang::$normKey",
                    kind = CollectionKind.LANGUAGE,
                    title = displayLang,
                    subtitle = "LANGUAGE · ${list.size} SONGS · ${ArtistCredits.formatTotalMinutes(list.sumOf { it.durationMs })}",
                    artworkKey = list.firstNotNullOfOrNull { it.artworkKey },
                    tracks = list.sortedWith(compareBy<Track> { ArtistCredits.sortKey(it.artist) }.thenBy { it.title })
                )
            }
            .sortedBy { ArtistCredits.sortKey(it.title) }

        val favorites = libraryTracks.filter { it.favorite }.sortedByDescending { it.favoritedAt ?: it.addedAt }

        val duplicates = allTracks
            .groupBy { "${it.title.trim().lowercase()}::${it.ownerArtist.trim().lowercase()}" }
            .entries
            .filter { it.value.size > 1 }
            .map { (fingerprint, group) ->
                val sample = group.first()
                DuplicateGroup(
                    fingerprint = fingerprint,
                    title = sample.title.trim(),
                    artist = sample.ownerArtist.trim(),
                    tracks = group
                )
            }

        return LibrarySnapshot(
            allTracks = allTracks,
            visibleTracks = visibleTracks,
            albums = visibleAlbums,
            allAlbums = allAlbums,
            artists = visibleArtists,
            allArtists = allArtists,
            genres = genres,
            languages = languages,
            favorites = favorites,
            hiddenArtistDisplayNames = hiddenEntities.map { it.displayName },
            duplicates = duplicates
        )
    }

    private fun buildAlbums(tracks: List<Track>): List<AlbumGroup> =
        tracks.groupBy { it.albumKey }.map { (key, list) ->
            val sorted = list.sortedWith(compareBy<Track> { it.trackNumber ?: Int.MAX_VALUE }.thenBy { it.title })
            val first = sorted.first()
            AlbumGroup(
                key = key,
                title = first.album,
                artist = first.ownerArtist,
                year = sorted.mapNotNull { it.year }.maxOrNull(),
                artworkKey = sorted.firstNotNullOfOrNull { it.artworkKey },
                tracks = sorted,
                latestAddedAt = sorted.maxOf { it.addedAt }
            )
        }

    private fun buildArtists(
        tracks: List<Track>,
        albums: List<AlbumGroup>,
        hiddenNormalized: Set<String>,
        groupLinks: List<ArtistGroupLinkEntity>,
        artistImages: List<ArtistImageEntity>
    ): List<ArtistSummary> {
        val albumsByArtist = albums.groupBy { it.artist.trim().lowercase() }
        val tracksByOwner = tracks.groupBy { it.ownerArtist.trim().lowercase() }
        val imagesByNorm = artistImages.associateBy { it.artistName.trim().lowercase() }
        val membersByGroup = groupLinks.groupBy { it.groupName.trim().lowercase() }
        val groupsByMember = groupLinks.groupBy { it.memberName.trim().lowercase() }

        // Single-pass O(N) pre-index for featured & compilation appearances across all credits
        val featuredByNorm = HashMap<String, MutableList<Track>>()
        for (track in tracks) {
            val ownerNorm = track.ownerArtist.trim().lowercase()
            for (credit in ArtistCredits.parseCredits(track.artist)) {
                val creditNorm = credit.trim().lowercase()
                if (creditNorm.isNotEmpty() && creditNorm != ownerNorm) {
                    featuredByNorm.getOrPut(creditNorm) { mutableListOf() }.add(track)
                }
            }
        }

        val allNames = (albums.map { it.artist } + tracks.map { it.ownerArtist })
            .distinctBy { it.trim().lowercase() }

        return allNames.map { displayName ->
            val norm = displayName.trim().lowercase()
            val ownedAlbums = albumsByArtist[norm].orEmpty()
                .sortedWith(compareByDescending<AlbumGroup> { it.year ?: 0 }.thenBy { ArtistCredits.sortKey(it.title) })
            val ownedTracks = tracksByOwner[norm].orEmpty()
            val featured = featuredByNorm[norm].orEmpty()
            ArtistSummary(
                name = displayName,
                albums = ownedAlbums,
                tracks = ownedTracks,
                featuredTracks = featured,
                isHidden = norm in hiddenNormalized,
                customArtworkKey = imagesByNorm[norm]?.artworkKey,
                linkedMembers = membersByGroup[norm].orEmpty().map { it.memberName },
                linkedGroups = groupsByMember[norm].orEmpty().map { it.groupName }
            )
        }.sortedBy { ArtistCredits.sortKey(it.name) }
    }

    fun search(snapshot: LibrarySnapshot, rawQuery: String): SearchResults {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) {
            return SearchResults("", emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }
        val artists = snapshot.artists.filter { it.name.lowercase().contains(q) }
        val albums = snapshot.albums.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }
        val tracks = snapshot.visibleTracks.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                (it.albumArtist?.lowercase()?.contains(q) == true) ||
                it.album.lowercase().contains(q) ||
                it.effectiveGenre.lowercase().contains(q) ||
                it.effectiveLanguage.lowercase().contains(q)
        }
        val genres = snapshot.genres.filter { it.title.lowercase().contains(q) }
        val languages = snapshot.languages.filter { it.title.lowercase().contains(q) }
        return SearchResults(rawQuery, artists, albums, tracks, genres, languages)
    }

    suspend fun toggleFavorite(track: Track) {
        val now = System.currentTimeMillis()
        trackDao.toggleFavoriteAtomic(track.id, now)
    }

    suspend fun createPlaylist(name: String): Playlist {
        val now = System.currentTimeMillis()
        val trimmed = name.trim().ifEmpty { "Untitled Mix" }
        val entity = PlaylistEntity(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            coverStyle = "cdr_classic",
            createdAt = now,
            updatedAt = now
        )
        playlistDao.upsertPlaylist(entity)
        return entity.toDomain(emptyList())
    }

    suspend fun deletePlaylist(playlistId: String) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        playlistDao.addTracksToPlaylist(playlistId, trackIds, System.currentTimeMillis())
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        playlistDao.removeTrackAndTouch(playlistId, trackId, System.currentTimeMillis())
    }

    suspend fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim().ifEmpty { return }
        playlistDao.renamePlaylist(playlistId, clean, System.currentTimeMillis())
    }

    suspend fun updatePlaylistCoverStyle(playlistId: String, coverStyle: String) {
        playlistDao.updatePlaylistCoverStyle(playlistId, coverStyle, System.currentTimeMillis())
    }

    suspend fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        playlistDao.moveTrackInPlaylistAtomic(
            playlistId = playlistId,
            fromIndex = fromIndex,
            toIndex = toIndex,
            nowMs = System.currentTimeMillis()
        )
    }

    suspend fun unlinkArtistGroupMember(groupName: String, memberName: String) {
        metaDao.deleteArtistGroupLink(groupName.trim(), memberName.trim())
    }

    suspend fun setArtistCustomPhoto(artistName: String, imageBytes: ByteArray): Boolean {
        val key = artworkCache.saveArtworkBytes(imageBytes) ?: return false
        metaDao.upsertArtistImage(
            ArtistImageEntity(artistName = artistName.trim(), artworkKey = key, backdropStyle = "portrait")
        )
        return true
    }

    suspend fun clearArtistCustomPhoto(artistName: String) {
        metaDao.deleteArtistImage(artistName.trim())
    }

    suspend fun updateTrackMetadata(
        trackId: String,
        title: String,
        artist: String,
        album: String,
        genreOverride: String?,
        languageOverride: String?
    ) {
        val existing = trackDao.getTrackById(trackId)
        val cleanTitle = title.trim().ifEmpty { "Untitled" }
        val cleanArtist = artist.trim().ifEmpty { "Unknown Artist" }
        val cleanAlbum = album.trim().ifEmpty { "Unknown Album" }
        val cleanGenre = genreOverride?.trim()?.takeIf { it.isNotEmpty() }
        val cleanLang = languageOverride?.trim()?.takeIf { it.isNotEmpty() }

        val updatedAlbumArtist = when {
            existing == null -> null
            existing.albumArtist.isNullOrBlank() -> existing.albumArtist
            existing.albumArtist.trim().equals(existing.artist.trim(), ignoreCase = true) -> cleanArtist
            else -> existing.albumArtist
        }

        trackDao.updateMetadataOverridesWithAlbumArtist(
            trackId = trackId,
            title = cleanTitle,
            artist = cleanArtist,
            albumArtist = updatedAlbumArtist,
            album = cleanAlbum,
            genreOverride = cleanGenre,
            languageOverride = cleanLang
        )
    }

    suspend fun hideArtist(displayName: String) {
        metaDao.hideArtist(
            HiddenArtistEntity(
                normalizedName = displayName.trim().lowercase(),
                displayName = displayName.trim(),
                hiddenAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun unhideArtist(displayName: String) {
        metaDao.unhideArtist(displayName.trim().lowercase())
    }

    suspend fun deleteTrack(trackId: String) = withContext(Dispatchers.IO) {
        val track = trackDao.getTrackById(trackId)
        trackDao.deleteById(trackId)
        metaDao.deleteCachedLyrics(trackId)
        track?.songId?.takeIf { it.isNotBlank() && it != trackId }?.let { metaDao.deleteCachedLyrics(it) }
        val rel = track?.relativePath?.takeIf { it.isNotBlank() }
        val isManagedCopy = track != null && track.source != TrackSource.LINKED_FOLDER.wireValue
        if (rel != null && isManagedCopy && trackDao.countTracksByRelativePath(rel) == 0) {
            val musicRoot = File(context.applicationContext.filesDir, "Music")
            val targetFile = File(musicRoot, rel)
            val rootCanonical = runCatching { musicRoot.canonicalPath }.getOrNull()
            val targetCanonical = runCatching { targetFile.canonicalPath }.getOrNull()
            if (rootCanonical != null && targetCanonical != null &&
                targetCanonical.startsWith(rootCanonical + File.separator) &&
                targetFile.exists()
            ) {
                targetFile.delete()
            }
            syncDao.clearDownloadedPathByRelativePath(rel)
        }
    }

    suspend fun clearPlaybackIssues() {
        metaDao.clearPlaybackIssues()
    }

    suspend fun resetEntireLibrary() = withContext(Dispatchers.IO) {
        // Cancel background jobs before wiping so in-flight imports/downloads/enrichment don't repopulate state
        val appContainer = (context.applicationContext as? SunApplication)?.container
        runCatching { appContainer?.metadataEnrichmentEngine?.cancelActiveEnrichment() }
        runCatching {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(SunLocalImportWorker.WORK_NAME)
            workManager.cancelUniqueWork(SunLocalImportWorker.RESCAN_WORK_NAME)
            workManager.cancelUniqueWork(SunDownloadWorker.WORK_NAME)
        }

        val linkedFolders = runCatching { metaDao.getLinkedFolders() }.getOrDefault(emptyList())
        for (folder in linkedFolders) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    folder.treeUri.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }

        val db = database ?: appContainer?.database
        val settings = settingsRepository ?: appContainer?.settingsRepository

        val clearAllTables: suspend () -> Unit = {
            trackDao.deleteAll()
            playlistDao.deleteAllPlaylists()
            listenSessionDao.deleteAll()
            metaDao.clearHiddenArtists()
            metaDao.clearLinkedFolders()
            metaDao.clearArtistGroupLinks()
            metaDao.clearArtistImages()
            metaDao.clearLyricsCache()
            metaDao.clearPlaybackIssues()
            pendingRestoreDao.clearAll()
            yearlyRecapDao?.deleteAll()
            syncDao.clearAllSyncMirrors()
            syncDao.clearServerCatalogItems()
        }

        if (db != null) {
            db.withTransaction { clearAllTables() }
        } else {
            clearAllTables()
        }

        settings?.clearPlaybackSnapshot()
        artworkCache.clearAll()
        File(context.applicationContext.filesDir, "Music").deleteRecursively()
    }
}
