package com.sunmusic.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT COUNT(*) FROM tracks WHERE relativePath = :relativePath")
    suspend fun countTracksByRelativePath(relativePath: String): Int

    @Query("SELECT relativePath FROM tracks WHERE relativePath != ''")
    suspend fun getAllRelativePaths(): List<String>

    @Query("SELECT * FROM tracks WHERE sourceRef = :sourceRef")
    suspend fun getTracksBySourceRef(sourceRef: String): List<TrackEntity>

    @Query("SELECT contentUri FROM tracks WHERE sourceRef = :folderId AND contentUri IS NOT NULL")
    suspend fun getContentUrisForSourceRef(folderId: String): List<String>

    @Upsert
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Query("UPDATE tracks SET favorite = :favorite, favoritedAt = :favoritedAt WHERE id = :trackId")
    suspend fun setFavorite(trackId: String, favorite: Boolean, favoritedAt: Long? = null)

    @Transaction
    suspend fun toggleFavoriteAtomic(trackId: String, nowMs: Long): Boolean? {
        val current = getTrackById(trackId) ?: return null
        val newFavorite = !current.favorite
        setFavorite(trackId, newFavorite, if (newFavorite) nowMs else null)
        return newFavorite
    }

    @Query(
        """
        UPDATE tracks
        SET genreOverride = :genreOverride,
            languageOverride = :languageOverride,
            title = :title,
            artist = :artist,
            albumArtist = :albumArtist,
            album = :album
        WHERE id = :trackId
        """
    )
    suspend fun updateMetadataOverridesWithAlbumArtist(
        trackId: String,
        title: String,
        artist: String,
        albumArtist: String?,
        album: String,
        genreOverride: String?,
        languageOverride: String?
    )

    @Query(
        """
        UPDATE tracks
        SET suggestedGenre = :suggestedGenre,
            genreSuggestionConfidence = :confidence,
            genreSuggestionSource = :source,
            genreLookupKey = :lookupKey,
            genreLookupAt = :lookupAt
        WHERE id = :trackId
        """
    )
    suspend fun saveGenreSuggestion(
        trackId: String,
        suggestedGenre: String?,
        confidence: Float?,
        source: String?,
        lookupKey: String?,
        lookupAt: Long?
    )

    @Query(
        """
        UPDATE tracks
        SET autoGenre = :autoGenre,
            suggestedGenre = NULL
        WHERE id = :trackId
        """
    )
    suspend fun approveGenreSuggestion(trackId: String, autoGenre: String)

    @Query("UPDATE tracks SET suggestedGenre = NULL, genreSuggestionSource = 'dismissed' WHERE id = :trackId")
    suspend fun dismissGenreSuggestion(trackId: String)

    @Query(
        """
        UPDATE tracks
        SET autoGenre = COALESCE(:autoGenre, autoGenre),
            suggestedGenre = CASE WHEN :autoGenre IS NOT NULL THEN NULL ELSE suggestedGenre END,
            language = COALESCE(:language, language),
            artworkKey = COALESCE(:artworkKey, artworkKey)
        WHERE id = :trackId
        """
    )
    suspend fun applyEnrichedMetadata(
        trackId: String,
        autoGenre: String?,
        language: String?,
        artworkKey: String?
    )

    @Query(
        """
        UPDATE tracks
        SET autoGenre = CASE WHEN :updateGenre = 1 THEN :autoGenre ELSE autoGenre END,
            suggestedGenre = CASE WHEN :updateGenre = 1 AND :autoGenre IS NOT NULL THEN NULL ELSE suggestedGenre END,
            language = CASE WHEN :updateLanguage = 1 THEN :language ELSE language END,
            artworkKey = COALESCE(:artworkKey, artworkKey)
        WHERE id = :trackId
        """
    )
    suspend fun replaceAutoEnrichedMetadata(
        trackId: String,
        updateGenre: Boolean,
        autoGenre: String?,
        updateLanguage: Boolean,
        language: String?,
        artworkKey: String?
    )

    @Query("UPDATE tracks SET eqGainsJson = :eqGainsJson WHERE id = :trackId")
    suspend fun updateTrackEq(trackId: String, eqGainsJson: String?)

    @Query(
        """
        UPDATE tracks
        SET favorite = CASE WHEN :forceOverwrite = 1 THEN :favorite WHEN :favorite = 1 THEN 1 ELSE favorite END,
            favoritedAt = CASE WHEN :forceOverwrite = 1 THEN :favoritedAt WHEN :favorite = 1 THEN COALESCE(:favoritedAt, favoritedAt) ELSE favoritedAt END,
            title = COALESCE(:titleOverride, title),
            artist = COALESCE(:artistOverride, artist),
            albumArtist = COALESCE(:albumArtistOverride, albumArtist),
            album = COALESCE(:albumOverride, album),
            genreOverride = CASE WHEN :forceOverwrite = 1 THEN :genreOverride ELSE COALESCE(genreOverride, :genreOverride) END,
            autoGenre = CASE WHEN :forceOverwrite = 1 THEN :autoGenre ELSE COALESCE(autoGenre, :autoGenre) END,
            language = CASE WHEN :forceOverwrite = 1 THEN :language ELSE COALESCE(language, :language) END,
            languageOverride = CASE WHEN :forceOverwrite = 1 THEN :languageOverride ELSE COALESCE(languageOverride, :languageOverride) END,
            artworkKey = CASE WHEN :forceOverwrite = 1 THEN COALESCE(:artworkKey, artworkKey) ELSE COALESCE(artworkKey, :artworkKey) END,
            eqGainsJson = CASE WHEN :forceOverwrite = 1 THEN :eqGainsJson ELSE COALESCE(eqGainsJson, :eqGainsJson) END
        WHERE id = :trackId
        """
    )
    suspend fun applyRestoredTrackState(
        trackId: String,
        favorite: Boolean,
        favoritedAt: Long?,
        titleOverride: String?,
        artistOverride: String?,
        albumArtistOverride: String?,
        albumOverride: String?,
        genreOverride: String?,
        autoGenre: String?,
        language: String?,
        languageOverride: String?,
        artworkKey: String?,
        eqGainsJson: String?,
        forceOverwrite: Boolean
    )

    @Query(
        """
        UPDATE tracks
        SET favorite = 0,
            favoritedAt = NULL,
            genreOverride = NULL,
            autoGenre = NULL,
            suggestedGenre = NULL,
            genreSuggestionConfidence = NULL,
            genreSuggestionSource = NULL,
            genreLookupKey = NULL,
            genreLookupAt = NULL,
            language = NULL,
            languageOverride = NULL,
            eqGainsJson = NULL
        """
    )
    suspend fun resetAllUserTrackState()

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteById(trackId: String)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM tracks WHERE source = :source")
    suspend fun deleteBySource(source: String)

    @Query("DELETE FROM tracks WHERE sourceRef = :sourceRef")
    suspend fun deleteBySourceRef(sourceRef: String)

    @Query("DELETE FROM tracks")
    suspend fun deleteAll()
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun getAllPlaylists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position ASC")
    fun observeAllPlaylistTracks(): Flow<List<PlaylistTrackEntity>>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position ASC")
    suspend fun getAllPlaylistTracks(): List<PlaylistTrackEntity>

    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistById(playlistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistTracks(playlistId: String): List<PlaylistTrackEntity>

    @Upsert
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Transaction
    suspend fun removeTrackAndTouch(playlistId: String, trackId: String, updatedAt: Long) {
        removeTrackFromPlaylist(playlistId, trackId)
        touchPlaylist(playlistId, updatedAt)
    }

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: String)

    @Query("UPDATE playlists SET name = :name, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: String, name: String, updatedAt: Long)

    @Query("UPDATE playlists SET coverStyle = :coverStyle, updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun updatePlaylistCoverStyle(playlistId: String, coverStyle: String, updatedAt: Long)

    @Query("UPDATE playlists SET updatedAt = :updatedAt WHERE id = :playlistId")
    suspend fun touchPlaylist(playlistId: String, updatedAt: Long)

    @Query("DELETE FROM playlists WHERE id LIKE 'demo-playlist-%'")
    suspend fun deleteDemoPlaylists()

    @Query("DELETE FROM playlists")
    suspend fun deleteAllPlaylists()

    @Transaction
    suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>, now: Long) {
        val existing = getPlaylistTracks(playlistId)
        val existingSet = existing.map { it.trackId }.toMutableSet()
        var nextPos = (existing.maxOfOrNull { it.position } ?: -1) + 1
        val toInsert = buildList {
            for (trackId in trackIds) {
                if (existingSet.add(trackId)) {
                    add(PlaylistTrackEntity(playlistId, trackId, nextPos++))
                }
            }
        }
        if (toInsert.isNotEmpty()) {
            insertPlaylistTracks(toInsert)
        }
        touchPlaylist(playlistId, now)
    }

    @Transaction
    suspend fun reorderPlaylistTracks(playlistId: String, orderedTrackIds: List<String>, now: Long) {
        clearPlaylistTracks(playlistId)
        val entries = orderedTrackIds.distinct().mapIndexed { index, trackId ->
            PlaylistTrackEntity(playlistId, trackId, index)
        }
        if (entries.isNotEmpty()) {
            insertPlaylistTracks(entries)
        }
        touchPlaylist(playlistId, now)
    }

    @Transaction
    suspend fun moveTrackInPlaylistAtomic(
        playlistId: String,
        fromIndex: Int,
        toIndex: Int,
        nowMs: Long
    ): Boolean {
        val entries = getPlaylistTracks(playlistId)
        if (fromIndex !in entries.indices || toIndex !in entries.indices || fromIndex == toIndex) {
            return false
        }
        val mutable = entries.map { it.trackId }.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        clearPlaylistTracks(playlistId)
        val updated = mutable.mapIndexed { index, trackId ->
            PlaylistTrackEntity(playlistId, trackId, index)
        }
        if (updated.isNotEmpty()) {
            insertPlaylistTracks(updated)
        }
        touchPlaylist(playlistId, nowMs)
        return true
    }
}

@Dao
interface ListenSessionDao {
    @Query("SELECT * FROM listen_sessions ORDER BY startedAt DESC")
    fun observeAllSessions(): Flow<List<ListenSessionEntity>>

    @Query("SELECT * FROM listen_sessions ORDER BY startedAt DESC")
    suspend fun getAllSessions(): List<ListenSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(session: ListenSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<ListenSessionEntity>)

    @Query("DELETE FROM listen_sessions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM listen_sessions WHERE id LIKE 'demo-session-%'")
    suspend fun deleteDemoSessions()

    @Query("UPDATE listen_sessions SET trackId = :newTrackId WHERE trackId = :oldTrackId")
    suspend fun remapTrackId(oldTrackId: String, newTrackId: String)

    @Query("DELETE FROM listen_sessions")
    suspend fun deleteAll()
}

@Dao
interface LibraryMetaDao {
    @Query("SELECT * FROM hidden_artists ORDER BY displayName ASC")
    fun observeHiddenArtists(): Flow<List<HiddenArtistEntity>>

    @Query("SELECT * FROM hidden_artists ORDER BY displayName ASC")
    suspend fun getAllHiddenArtists(): List<HiddenArtistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun hideArtist(entity: HiddenArtistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHiddenArtists(entities: List<HiddenArtistEntity>)

    @Query("DELETE FROM hidden_artists WHERE normalizedName = :normalizedName")
    suspend fun unhideArtist(normalizedName: String)

    @Query("SELECT * FROM linked_folders ORDER BY addedAt DESC")
    fun observeLinkedFolders(): Flow<List<LinkedFolderEntity>>

    @Query("SELECT * FROM linked_folders")
    suspend fun getLinkedFolders(): List<LinkedFolderEntity>

    @Query("SELECT * FROM linked_folders WHERE id = :id LIMIT 1")
    suspend fun getLinkedFolderById(id: String): LinkedFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLinkedFolder(folder: LinkedFolderEntity)

    @Query("DELETE FROM linked_folders WHERE id = :id")
    suspend fun deleteLinkedFolder(id: String)

    @Query("SELECT * FROM lyrics_cache WHERE trackId = :trackId LIMIT 1")
    suspend fun getCachedLyrics(trackId: String): LyricsCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyrics(entity: LyricsCacheEntity)

    @Query("DELETE FROM lyrics_cache WHERE trackId = :trackId")
    suspend fun deleteCachedLyrics(trackId: String)

    @Query("DELETE FROM lyrics_cache WHERE sourceName = :sourceName")
    suspend fun deleteCachedLyricsBySource(sourceName: String)

    @Query("SELECT * FROM playback_issues ORDER BY timestamp DESC LIMIT 100")
    fun observePlaybackIssues(): Flow<List<PlaybackIssueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaybackIssue(issue: PlaybackIssueEntity)

    @Query(
        """
        DELETE FROM playback_issues
        WHERE id NOT IN (
            SELECT id FROM playback_issues ORDER BY timestamp DESC LIMIT 200
        )
        """
    )
    suspend fun pruneOldPlaybackIssues()

    @Transaction
    suspend fun insertPlaybackIssueAndPrune(issue: PlaybackIssueEntity) {
        insertPlaybackIssue(issue)
        pruneOldPlaybackIssues()
    }

    @Query("DELETE FROM playback_issues")
    suspend fun clearPlaybackIssues()

    @Query("DELETE FROM hidden_artists")
    suspend fun clearHiddenArtists()

    @Query("DELETE FROM linked_folders")
    suspend fun clearLinkedFolders()

    @Query("SELECT * FROM artist_group_links ORDER BY groupName ASC, memberName ASC")
    fun observeArtistGroupLinks(): Flow<List<ArtistGroupLinkEntity>>

    @Query("SELECT * FROM artist_group_links ORDER BY groupName ASC, memberName ASC")
    suspend fun getAllArtistGroupLinks(): List<ArtistGroupLinkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArtistGroupLinks(links: List<ArtistGroupLinkEntity>)

    @Query("DELETE FROM artist_group_links WHERE LOWER(TRIM(groupName)) = LOWER(TRIM(:groupName)) AND LOWER(TRIM(memberName)) = LOWER(TRIM(:memberName))")
    suspend fun deleteArtistGroupLink(groupName: String, memberName: String)

    @Query("DELETE FROM artist_group_links")
    suspend fun clearArtistGroupLinks()

    @Query("SELECT * FROM artist_images")
    fun observeArtistImages(): Flow<List<ArtistImageEntity>>

    @Query("SELECT * FROM artist_images")
    suspend fun getAllArtistImages(): List<ArtistImageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArtistImageRaw(image: ArtistImageEntity)

    @Transaction
    suspend fun upsertArtistImage(image: ArtistImageEntity) {
        deleteArtistImage(image.artistName)
        insertArtistImageRaw(image.copy(artistName = image.artistName.trim()))
    }

    @Query("DELETE FROM artist_images WHERE LOWER(TRIM(artistName)) = LOWER(TRIM(:artistName))")
    suspend fun deleteArtistImage(artistName: String)

    @Query("DELETE FROM artist_images")
    suspend fun clearArtistImages()

    @Query("SELECT * FROM lyrics_cache")
    suspend fun getAllCachedLyrics(): List<LyricsCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLyricsAll(entries: List<LyricsCacheEntity>)

    @Query("DELETE FROM lyrics_cache")
    suspend fun clearLyricsCache()
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_mirrors WHERE `key` = :key LIMIT 1")
    suspend fun getMirror(key: String): SyncMirrorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMirror(mirror: SyncMirrorEntity)

    @Query("DELETE FROM sync_mirrors")
    suspend fun clearAllSyncMirrors()

    @Query("SELECT * FROM server_catalog_items WHERE serverId = :serverId AND songId = :songId LIMIT 1")
    suspend fun getServerCatalogItem(serverId: String, songId: String): ServerCatalogItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServerCatalogItems(items: List<ServerCatalogItemEntity>)

    @Query("UPDATE server_catalog_items SET downloadedRelativePath = :relativePath WHERE serverId = :serverId AND songId = :songId")
    suspend fun markServerItemDownloaded(serverId: String, songId: String, relativePath: String?)

    @Query("UPDATE server_catalog_items SET downloadedRelativePath = NULL WHERE downloadedRelativePath = :relativePath")
    suspend fun clearDownloadedPathByRelativePath(relativePath: String)

    @Query("DELETE FROM server_catalog_items WHERE serverId = :serverId")
    suspend fun clearServerCatalog(serverId: String)

    @Query("DELETE FROM server_catalog_items")
    suspend fun clearServerCatalogItems()
}

@Dao
interface PendingRestoreDao {
    @Query("SELECT COUNT(*) FROM pending_track_restores")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM pending_track_restores ORDER BY createdAt ASC")
    suspend fun getAll(): List<PendingTrackRestoreEntity>

    @Upsert
    suspend fun upsertAll(entries: List<PendingTrackRestoreEntity>)

    @Query("DELETE FROM pending_track_restores WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM pending_track_restores")
    suspend fun clearAll()
}

@Dao
interface YearlyRecapDao {
    @Query("SELECT * FROM yearly_recaps ORDER BY year DESC")
    fun observeAll(): Flow<List<YearlyRecapEntity>>

    @Query("SELECT * FROM yearly_recaps ORDER BY year DESC")
    suspend fun getAll(): List<YearlyRecapEntity>

    @Query("SELECT * FROM yearly_recaps WHERE year = :year LIMIT 1")
    suspend fun getByYear(year: Int): YearlyRecapEntity?

    @Upsert
    suspend fun upsert(entity: YearlyRecapEntity)

    @Upsert
    suspend fun upsertAll(entities: List<YearlyRecapEntity>)

    @Query("DELETE FROM yearly_recaps")
    suspend fun deleteAll()
}
