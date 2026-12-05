package com.sunmusic.app

import com.sunmusic.app.core.media.QueueManager
import com.sunmusic.app.core.metadata.GenreInferenceEngine
import com.sunmusic.app.core.model.ListenSession
import com.sunmusic.app.core.model.StatsTimeframe
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.network.AppleMusicBridge
import com.sunmusic.app.core.network.MediaServerClient
import com.sunmusic.app.core.network.MediaServerConfig
import com.sunmusic.app.core.network.MediaServerProtocol
import com.sunmusic.app.core.stats.StatsCalculator
import com.sunmusic.app.ui.shelf.RackGeometry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteMetadataAndScaleTest {

    @Test
    fun parsesItunesAndMusicBrainzOnlineGenreResponses() {
        val itunesJson = """
            {
              "resultCount": 2,
              "results": [
                {"artistName": "Other", "trackName": "Other", "primaryGenreName": "Pop"},
                {"artistName": "Dance with the Dead", "trackName": "Andromeda", "primaryGenreName": "Electronic"}
              ]
            }
        """.trimIndent()
        val itunesRes = GenreInferenceEngine.parseItunesGenreJson(itunesJson, "Dance with the Dead", "Andromeda")
        assertNotNull(itunesRes)
        assertEquals("Electronic", itunesRes!!.genre)
        assertEquals("iTunes Search", itunesRes.source)

        val mbJson = """
            {
              "recordings": [
                {
                  "title": "Andromeda",
                  "tags": [
                    {"name": "synthwave", "count": 14},
                    {"name": "electronic", "count": 5}
                  ]
                }
              ]
            }
        """.trimIndent()
        val mbRes = GenreInferenceEngine.parseMusicBrainzGenreJson(mbJson)
        assertNotNull(mbRes)
        assertEquals("Synthwave", mbRes!!.genre)
        assertEquals("MusicBrainz", mbRes.source)
    }

    @Test
    fun parsesPlexCatalogAndBuildsAuthenticatedStreamUrl() {
        val plexJson = JSONObject(
            """
            {
              "MediaContainer": {
                "Metadata": [
                  {
                    "ratingKey": "9941",
                    "title": "Midnight Drive",
                    "grandparentTitle": "Kavinsky",
                    "parentTitle": "OutRun",
                    "parentYear": 2013,
                    "index": 3,
                    "duration": 258000,
                    "thumb": "/library/metadata/9940/thumb/1700",
                    "Genre": [{"tag": "Synthwave"}],
                    "Media": [
                      {
                        "audioCodec": "flac",
                        "bitrate": 1024,
                        "Part": [
                          {"key": "/library/parts/5512/1700/file.flac", "file": "/music/OutRun/03.flac", "size": 32000000}
                        ]
                      }
                    ]
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val client = MediaServerClient()
        val tracks = client.parsePlexCatalogJson(plexJson)
        assertEquals(1, tracks.size)
        val t = tracks.first()
        assertEquals("plex_9941", t.songId)
        assertEquals("Midnight Drive", t.title)
        assertEquals("Kavinsky", t.artist)
        assertEquals("OutRun", t.album)
        assertEquals("FLAC", t.codec)
        assertEquals("/library/parts/5512/1700/file.flac", t.itemId)

        val cfg = MediaServerConfig(
            serverUrl = "https://plex.example.ts.net:32400",
            protocol = MediaServerProtocol.PLEX
        )
        val streamUrl = client.buildStreamUrl(cfg, "secret-token", t.itemId)
        assertEquals(
            "https://plex.example.ts.net:32400/library/parts/5512/1700/file.flac?X-Plex-Token=secret-token",
            streamUrl
        )
    }

    @Test
    fun parsesAppleMusicCatalogSearchJson() {
        val json = """
            {
              "results": [
                {
                  "trackId": 1440857781,
                  "trackName": "Instant Crush",
                  "artistName": "Daft Punk",
                  "collectionName": "Random Access Memories",
                  "primaryGenreName": "Electronic",
                  "releaseDate": "2013-05-17T07:00:00Z",
                  "trackNumber": 5,
                  "trackTimeMillis": 337560,
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg",
                  "previewUrl": "https://audio-ssl.itunes.apple.com/preview.m4a"
                }
              ]
            }
        """.trimIndent()
        val items = AppleMusicBridge.parseCatalogSearchJson(json)
        assertEquals(1, items.size)
        assertEquals("Instant Crush", items[0].title)
        assertEquals(2013, items[0].year)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", items[0].artworkUrl)
        assertEquals("https://audio-ssl.itunes.apple.com/preview.m4a", items[0].previewUrl)
    }

    @Test
    fun handlesFiveThousandTrackLibraryScaleWithinBudget() {
        val now = System.currentTimeMillis()
        val tracks = (0 until 5_000).map { i ->
            Track(
                id = "t_$i",
                title = "Track $i",
                artist = "Artist ${i % 250}",
                album = "Album ${i % 500}",
                genre = if (i % 2 == 0) "Electronic" else "Indie",
                durationMs = 210_000L
            )
        }
        val sessions = (0 until 5_000).map { i ->
            ListenSession(
                id = "s_$i",
                trackId = "t_$i",
                trackTitle = "Track $i",
                artist = "Artist ${i % 250}",
                album = "Album ${i % 500}",
                effectiveGenre = if (i % 2 == 0) "Electronic" else "Indie",
                startedAt = now - (i % 360) * 86_400_000L,
                endedAt = now - (i % 360) * 86_400_000L + 180_000L,
                durationHeardMs = 180_000L,
                trackDurationMs = 210_000L,
                qualifiedPlay = true
            )
        }

        val startMs = System.currentTimeMillis()
        val qm = QueueManager()
        val shuffledState = qm.setQueue(tracks.map { it.id }, startIndex = null, sourceLabel = "SCALE", shuffle = true)
        assertEquals(5_000, shuffledState.entries.size)
        val unshuffledState = qm.toggleShuffle()
        assertEquals("t_0", unshuffledState.entries.first().trackId)

        val stats = StatsCalculator.compute(sessions, StatsTimeframe.YEAR, nowMillis = now)
        assertEquals(5_000, stats.songsPlayed)
        assertTrue(stats.topTracks.isNotEmpty())
        assertTrue(stats.heatmapMonthLabels.size >= 11)

        val geom = RackGeometry()
        assertEquals(1f, geom.spineScale(50, 50f), 1e-4f)
        assertTrue(geom.spineScale(60, 50f) < 1f)

        val elapsed = System.currentTimeMillis() - startMs
        assertTrue("5,000-track queue + stats benchmark took ${elapsed}ms (expected < 3000ms)", elapsed < 3_000L)
    }
}
