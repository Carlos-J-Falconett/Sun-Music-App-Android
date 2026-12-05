package com.sunmusic.app.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sunmusic.app.core.model.LinkedFolder
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.PlaybackIssue
import com.sunmusic.app.core.model.Playlist
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["relativePath"]),
        Index(value = ["artist"]),
        Index(value = ["album"]),
        Index(value = ["favorite"]),
        Index(value = ["contentUri"]),
        Index(value = ["sourceRef"]),
        Index(value = ["songId"]),
        Index(value = ["source"]),
        Index(value = ["addedAt"])
    ]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val relativePath: String,
    val contentUri: String?,
    val source: String,
    val sourceRef: String?,
    val title: String,
    val artist: String,
    val albumArtist: String?,
    val album: String,
    val genre: String,
    val genreOverride: String?,
    val autoGenre: String?,
    val suggestedGenre: String?,
    val genreSuggestionConfidence: Float?,
    val genreSuggestionSource: String?,
    val genreLookupKey: String?,
    val genreLookupAt: Long?,
    val language: String?,
    val languageOverride: String?,
    val serverLanguage: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val artworkKey: String?,
    val favorite: Boolean,
    val favoritedAt: Long? = null,
    val addedAt: Long,
    val codec: String?,
    val sampleRate: Double?,
    val bitDepth: Int?,
    val bitRateKbps: Int?,
    val eqGainsJson: String?,
    val serverId: String?,
    val serverKey: String?,
    val songId: String?,
    val lyricsHash: String?
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val coverStyle: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["playlistId", "position"]), Index(value = ["trackId"])]
)
data class PlaylistTrackEntity(
    val playlistId: String,
    val trackId: String,
    val position: Int
)

@Entity(
    tableName = "listen_sessions",
    indices = [Index(value = ["startedAt"]), Index(value = ["trackId"])]
)
data class ListenSessionEntity(
    @PrimaryKey val id: String,
    val trackId: String,
    val trackTitle: String,
    val artist: String,
    val album: String,
    val effectiveGenre: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationHeardMs: Long,
    val trackDurationMs: Long,
    val qualifiedPlay: Boolean
)

@Entity(tableName = "hidden_artists")
data class HiddenArtistEntity(
    @PrimaryKey val normalizedName: String,
    val displayName: String,
    val hiddenAt: Long
)

@Entity(
    tableName = "artist_group_links",
    primaryKeys = ["groupName", "memberName"]
)
data class ArtistGroupLinkEntity(
    val groupName: String,
    val memberName: String,
    val source: String
)

@Entity(tableName = "artist_images")
data class ArtistImageEntity(
    @PrimaryKey val artistName: String,
    val artworkKey: String?,
    val backdropStyle: String?
)

@Entity(tableName = "linked_folders")
data class LinkedFolderEntity(
    @PrimaryKey val id: String,
    val treeUri: String,
    val displayName: String,
    val addedAt: Long,
    val lastScannedAt: Long?,
    val trackCount: Int
)

@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val trackId: String,
    val sourceName: String,
    val isSynchronized: Boolean,
    val rawContent: String,
    val contentHash: String?,
    val updatedAt: Long
)

@Entity(
    tableName = "pending_track_restores",
    indices = [
        Index(value = ["fingerprint"]),
        Index(value = ["songId"])
    ]
)
data class PendingTrackRestoreEntity(
    @PrimaryKey val id: String,
    val originalTrackId: String,
    val songId: String?,
    val relativePath: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val fingerprint: String,
    val favorite: Boolean,
    val favoritedAt: Long?,
    val titleOverride: String?,
    val artistOverride: String?,
    val albumArtistOverride: String?,
    val albumOverride: String?,
    val genreOverride: String?,
    val autoGenre: String?,
    val language: String?,
    val languageOverride: String?,
    val artworkKey: String?,
    val eqGainsJson: String?,
    val playlistMembershipsJson: String?,
    val createdAt: Long
)

@Entity(tableName = "yearly_recaps")
data class YearlyRecapEntity(
    @PrimaryKey val year: Int,
    val isFinalized: Boolean,
    val generatedAtMs: Long,
    val payloadJson: String
)

@Entity(tableName = "sync_mirrors")
data class SyncMirrorEntity(
    @PrimaryKey val key: String,
    val cursor: String?,
    val updatedAt: Long
)

@Entity(
    tableName = "playback_issues",
    indices = [Index(value = ["timestamp"])]
)
data class PlaybackIssueEntity(
    @PrimaryKey val id: String,
    val timestamp: Long,
    val trackId: String?,
    val trackTitle: String?,
    val category: String,
    val message: String
)

@Entity(
    tableName = "server_catalog_items",
    indices = [Index(value = ["serverId", "songId"], unique = true)]
)
data class ServerCatalogItemEntity(
    @PrimaryKey val id: String,
    val serverId: String,
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long,
    val codec: String?,
    val bitRateKbps: Int?,
    val sampleRate: Double?,
    val bitDepth: Int?,
    val coverArtId: String?,
    val lyricsHash: String?,
    val downloadedRelativePath: String?,
    val updatedAt: Long
)

// Mapping helpers

fun TrackEntity.toDomain(): Track = Track(
    id = id,
    relativePath = relativePath,
    contentUri = contentUri,
    source = TrackSource.fromWire(source),
    sourceRef = sourceRef,
    title = title,
    artist = artist,
    albumArtist = albumArtist,
    album = album,
    genre = genre,
    genreOverride = genreOverride,
    autoGenre = autoGenre,
    suggestedGenre = suggestedGenre,
    genreSuggestionConfidence = genreSuggestionConfidence,
    genreSuggestionSource = genreSuggestionSource,
    genreLookupKey = genreLookupKey,
    genreLookupAt = genreLookupAt,
    language = language,
    languageOverride = languageOverride,
    serverLanguage = serverLanguage,
    year = year,
    trackNumber = trackNumber,
    durationMs = durationMs,
    artworkKey = artworkKey,
    favorite = favorite,
    favoritedAt = favoritedAt,
    addedAt = addedAt,
    codec = codec,
    sampleRate = sampleRate,
    bitDepth = bitDepth,
    bitRateKbps = bitRateKbps,
    eqGainsDb = eqGainsJson?.split(",")?.mapNotNull { it.trim().toFloatOrNull() }?.takeIf { it.size == 10 },
    serverId = serverId,
    serverKey = serverKey,
    songId = songId,
    lyricsHash = lyricsHash
)

fun Track.toEntity(): TrackEntity = TrackEntity(
    id = id,
    relativePath = relativePath,
    contentUri = contentUri,
    source = source.wireValue,
    sourceRef = sourceRef,
    title = title,
    artist = artist,
    albumArtist = albumArtist,
    album = album,
    genre = genre,
    genreOverride = genreOverride,
    autoGenre = autoGenre,
    suggestedGenre = suggestedGenre,
    genreSuggestionConfidence = genreSuggestionConfidence,
    genreSuggestionSource = genreSuggestionSource,
    genreLookupKey = genreLookupKey,
    genreLookupAt = genreLookupAt,
    language = language,
    languageOverride = languageOverride,
    serverLanguage = serverLanguage,
    year = year,
    trackNumber = trackNumber,
    durationMs = durationMs,
    artworkKey = artworkKey,
    favorite = favorite,
    favoritedAt = favoritedAt,
    addedAt = addedAt,
    codec = codec,
    sampleRate = sampleRate,
    bitDepth = bitDepth,
    bitRateKbps = bitRateKbps,
    eqGainsJson = eqGainsDb?.joinToString(","),
    serverId = serverId,
    serverKey = serverKey,
    songId = songId,
    lyricsHash = lyricsHash
)

fun ListenSessionEntity.toDomain(): ListenSession = ListenSession(
    id = id,
    trackId = trackId,
    trackTitle = trackTitle,
    artist = artist,
    album = album,
    effectiveGenre = effectiveGenre,
    startedAt = startedAt,
    endedAt = endedAt,
    durationHeardMs = durationHeardMs,
    trackDurationMs = trackDurationMs,
    qualifiedPlay = qualifiedPlay
)

fun ListenSession.toEntity(): ListenSessionEntity = ListenSessionEntity(
    id = id,
    trackId = trackId,
    trackTitle = trackTitle,
    artist = artist,
    album = album,
    effectiveGenre = effectiveGenre,
    startedAt = startedAt,
    endedAt = endedAt,
    durationHeardMs = durationHeardMs,
    trackDurationMs = trackDurationMs,
    qualifiedPlay = qualifiedPlay
)

fun LinkedFolderEntity.toDomain(): LinkedFolder = LinkedFolder(
    id = id,
    treeUri = treeUri,
    displayName = displayName,
    addedAt = addedAt,
    lastScannedAt = lastScannedAt,
    trackCount = trackCount
)

fun PlaybackIssueEntity.toDomain(): PlaybackIssue = PlaybackIssue(
    id = id,
    timestamp = timestamp,
    trackId = trackId,
    trackTitle = trackTitle,
    category = category,
    message = message
)

fun PlaylistEntity.toDomain(trackIds: List<String>): Playlist = Playlist(
    id = id,
    name = name,
    coverStyle = coverStyle,
    createdAt = createdAt,
    updatedAt = updatedAt,
    trackIds = trackIds
)
