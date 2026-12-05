package com.sunmusic.app.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlaylistEntity::class,
        PlaylistTrackEntity::class,
        ListenSessionEntity::class,
        HiddenArtistEntity::class,
        ArtistGroupLinkEntity::class,
        ArtistImageEntity::class,
        LinkedFolderEntity::class,
        LyricsCacheEntity::class,
        PendingTrackRestoreEntity::class,
        YearlyRecapEntity::class,
        SyncMirrorEntity::class,
        PlaybackIssueEntity::class,
        ServerCatalogItemEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class SunDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun listenSessionDao(): ListenSessionDao
    abstract fun libraryMetaDao(): LibraryMetaDao
    abstract fun syncDao(): SyncDao
    abstract fun pendingRestoreDao(): PendingRestoreDao
    abstract fun yearlyRecapDao(): YearlyRecapDao

    companion object {
        private const val DB_NAME = "sun_music.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `server_catalog_items` (
                        `id` TEXT NOT NULL,
                        `serverId` TEXT NOT NULL,
                        `songId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `genre` TEXT,
                        `year` INTEGER,
                        `trackNumber` INTEGER,
                        `durationMs` INTEGER NOT NULL,
                        `codec` TEXT,
                        `bitRateKbps` INTEGER,
                        `sampleRate` REAL,
                        `bitDepth` INTEGER,
                        `coverArtId` TEXT,
                        `lyricsHash` TEXT,
                        `downloadedRelativePath` TEXT,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_server_catalog_items_serverId_songId` ON `server_catalog_items` (`serverId`, `songId`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tracks` ADD COLUMN `favoritedAt` INTEGER")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_contentUri` ON `tracks` (`contentUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_sourceRef` ON `tracks` (`sourceRef`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_songId` ON `tracks` (`songId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_source` ON `tracks` (`source`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_addedAt` ON `tracks` (`addedAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_outbox_retryCount_createdAt` ON `sync_outbox` (`retryCount`, `createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_issues_timestamp` ON `playback_issues` (`timestamp`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `sync_outbox`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_track_restores` (
                        `id` TEXT NOT NULL,
                        `originalTrackId` TEXT NOT NULL,
                        `songId` TEXT,
                        `relativePath` TEXT,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `favorite` INTEGER NOT NULL,
                        `favoritedAt` INTEGER,
                        `titleOverride` TEXT,
                        `artistOverride` TEXT,
                        `albumArtistOverride` TEXT,
                        `albumOverride` TEXT,
                        `genreOverride` TEXT,
                        `autoGenre` TEXT,
                        `language` TEXT,
                        `languageOverride` TEXT,
                        `artworkKey` TEXT,
                        `eqGainsJson` TEXT,
                        `playlistMembershipsJson` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_track_restores_fingerprint` ON `pending_track_restores` (`fingerprint`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_track_restores_songId` ON `pending_track_restores` (`songId`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yearly_recaps` (
                        `year` INTEGER NOT NULL,
                        `isFinalized` INTEGER NOT NULL,
                        `generatedAtMs` INTEGER NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        PRIMARY KEY(`year`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): SunDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                SunDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
    }
}
