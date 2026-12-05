package com.sunmusic.app

import com.sunmusic.app.core.database.SunDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoomSchemaMigrationTest {

    private fun loadSchema(version: Int): JSONObject {
        val candidates = listOf(
            File("schemas/com.sunmusic.app.core.database.SunDatabase/$version.json"),
            File("app/schemas/com.sunmusic.app.core.database.SunDatabase/$version.json")
        )
        val file = candidates.firstOrNull { it.exists() }
        assertNotNull("Expected exported Room schema $version.json", file)
        return JSONObject(file!!.readText())
    }

    private fun entityByTableName(schema: JSONObject, tableName: String): JSONObject? {
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            if (e.getString("tableName") == tableName) return e
        }
        return null
    }

    private fun fieldNames(entity: JSONObject): Set<String> {
        val fields = entity.getJSONArray("fields")
        return (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
    }

    @Test
    fun exportedSchemasMatchMigration1To2And2To3() {
        val v1 = loadSchema(1)
        val v2 = loadSchema(2)
        val v3 = loadSchema(3)

        assertEquals(1, v1.getJSONObject("database").getInt("version"))
        assertEquals(2, v2.getJSONObject("database").getInt("version"))
        assertEquals(3, v3.getJSONObject("database").getInt("version"))

        // Verify MIGRATION_1_2 metadata & table introduction
        assertEquals(1, SunDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, SunDatabase.MIGRATION_1_2.endVersion)
        assertEquals(null, entityByTableName(v1, "server_catalog_items"))
        val catalogV2 = entityByTableName(v2, "server_catalog_items")
        assertNotNull(catalogV2)
        assertTrue(fieldNames(catalogV2!!).containsAll(setOf("id", "serverId", "songId", "downloadedRelativePath")))

        // Verify MIGRATION_2_3 metadata & tracks.favoritedAt introduction
        assertEquals(2, SunDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, SunDatabase.MIGRATION_2_3.endVersion)
        val tracksV2 = entityByTableName(v2, "tracks")!!
        val tracksV3 = entityByTableName(v3, "tracks")!!
        assertFalse(fieldNames(tracksV2).contains("favoritedAt"))
        assertTrue(fieldNames(tracksV3).contains("favoritedAt"))

        // Verify artist_group_links and artist_images tables are present in v3
        assertNotNull(entityByTableName(v3, "artist_group_links"))
        assertNotNull(entityByTableName(v3, "artist_images"))
    }

    private fun indexNames(entity: JSONObject): Set<String> {
        val indices = entity.optJSONArray("indices") ?: return emptySet()
        return (0 until indices.length()).map { indices.getJSONObject(it).getString("name") }.toSet()
    }

    @Test
    fun migration3To4CreatesEveryIndexInExportedSchema() {
        val v3 = loadSchema(3)
        val v4 = loadSchema(4)
        assertEquals(4, v4.getJSONObject("database").getInt("version"))
        assertEquals(3, SunDatabase.MIGRATION_3_4.startVersion)
        assertEquals(4, SunDatabase.MIGRATION_3_4.endVersion)

        // Every index new in v4 must be created by MIGRATION_3_4, or Room's validation fails on upgrade
        val expected = mapOf(
            "tracks" to setOf("index_tracks_contentUri", "index_tracks_sourceRef", "index_tracks_songId", "index_tracks_source", "index_tracks_addedAt"),
            "sync_outbox" to setOf("index_sync_outbox_retryCount_createdAt"),
            "playback_issues" to setOf("index_playback_issues_timestamp")
        )
        val entities = v4.getJSONObject("database").getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val table = entities.getJSONObject(i).getString("tableName")
            val before = entityByTableName(v3, table)?.let(::indexNames) ?: emptySet()
            val added = indexNames(entities.getJSONObject(i)) - before
            assertEquals("New indices on $table", expected[table] ?: emptySet<String>(), added)
            // No column changes in v4
            assertEquals(entityByTableName(v3, table)?.let(::fieldNames), fieldNames(entities.getJSONObject(i)))
        }
    }

    @Test
    fun migration4To5DropsSyncOutboxAndCreatesPendingTrackRestores() {
        val v4 = loadSchema(4)
        val v5 = loadSchema(5)
        assertEquals(5, v5.getJSONObject("database").getInt("version"))
        assertEquals(4, SunDatabase.MIGRATION_4_5.startVersion)
        assertEquals(5, SunDatabase.MIGRATION_4_5.endVersion)

        assertNotNull(entityByTableName(v4, "sync_outbox"))
        assertEquals(null, entityByTableName(v5, "sync_outbox"))

        assertEquals(null, entityByTableName(v4, "pending_track_restores"))
        val pendingV5 = entityByTableName(v5, "pending_track_restores")
        assertNotNull(pendingV5)
        assertTrue(
            fieldNames(pendingV5!!).containsAll(
                setOf(
                    "id",
                    "originalTrackId",
                    "songId",
                    "fingerprint",
                    "favorite",
                    "genreOverride",
                    "languageOverride",
                    "artworkKey",
                    "eqGainsJson",
                    "playlistMembershipsJson"
                )
            )
        )
        assertEquals(
            setOf("index_pending_track_restores_fingerprint", "index_pending_track_restores_songId"),
            indexNames(pendingV5)
        )
    }

    @Test
    fun migration5To6CreatesYearlyRecapsTable() {
        val v5 = loadSchema(5)
        val v6 = loadSchema(6)
        assertEquals(6, v6.getJSONObject("database").getInt("version"))
        assertEquals(5, SunDatabase.MIGRATION_5_6.startVersion)
        assertEquals(6, SunDatabase.MIGRATION_5_6.endVersion)

        assertEquals(null, entityByTableName(v5, "yearly_recaps"))
        val recapsV6 = entityByTableName(v6, "yearly_recaps")
        assertNotNull(recapsV6)
        assertEquals(
            setOf("year", "isFinalized", "generatedAtMs", "payloadJson"),
            fieldNames(recapsV6!!)
        )
    }
}
