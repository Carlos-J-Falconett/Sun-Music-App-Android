package com.sunmusic.app

import com.sunmusic.app.core.metadata.MetadataEnrichmentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MetadataEnrichmentTest {

    @Test
    fun itunesParserExtractsBestMatchGenreAndHiResArtwork() {
        val json = """
            {
              "resultCount": 2,
              "results": [
                {
                  "artistName": "Other Artist",
                  "trackName": "Midnight City",
                  "collectionName": "Cover Hits",
                  "primaryGenreName": "Pop",
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/cover/100x100bb.jpg"
                },
                {
                  "artistName": "M83",
                  "trackName": "Midnight City",
                  "collectionName": "Hurry Up, We're Dreaming",
                  "primaryGenreName": "Electronic",
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/m83/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()

        val match = MetadataEnrichmentEngine.parseItunesMetadataJson(
            rawJson = json,
            targetArtist = "M83",
            targetTitle = "Midnight City",
            targetAlbum = "Hurry Up, We're Dreaming"
        )
        assertNotNull(match)
        assertEquals("Electronic", match?.genre)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/m83/600x600bb.jpg", match?.artworkUrl)
    }

    @Test
    fun itunesParserRejectsUnrelatedResultsAndNullStrings() {
        val unrelated = """
            {
              "results": [
                {
                  "artistName": "Totally Different",
                  "trackName": "Unrelated Song",
                  "primaryGenreName": "Jazz",
                  "artworkUrl100": "https://example.com/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()
        assertNull(
            MetadataEnrichmentEngine.parseItunesMetadataJson(
                rawJson = unrelated,
                targetArtist = "Daft Punk",
                targetTitle = "Around the World"
            )
        )

        val nullStrings = """
            {
              "results": [
                {
                  "artistName": "Daft Punk",
                  "trackName": "Around the World",
                  "primaryGenreName": "null",
                  "artworkUrl100": null
                }
              ]
            }
        """.trimIndent()
        assertNull(
            MetadataEnrichmentEngine.parseItunesMetadataJson(
                rawJson = nullStrings,
                targetArtist = "Daft Punk",
                targetTitle = "Around the World"
            )
        )
    }

    @Test
    fun musicBrainzParserExtractsGenreLanguageAndReleaseMbid() {
        val mbid = "12345678-1234-1234-1234-1234567890ab"
        val json = """
            {
              "recordings": [
                {
                  "score": 98,
                  "tags": [
                    { "count": 4, "name": "city pop" },
                    { "count": 1, "name": "pop" }
                  ],
                  "releases": [
                    {
                      "id": "$mbid",
                      "text-representation": { "language": "jpn", "script": "Jpan" }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val match = MetadataEnrichmentEngine.parseMusicBrainzMetadataJson(json)
        assertNotNull(match)
        assertEquals("City Pop", match?.genre)
        assertEquals("Japanese", match?.language)
        assertEquals(mbid, match?.releaseMbid)
    }

    @Test
    fun musicBrainzParserMapsAdditionalLanguageCodesAndSkipsLowScore() {
        val lowScoreJson = """
            {
              "recordings": [
                {
                  "score": 40,
                  "releases": [
                    {
                      "id": "12345678-1234-1234-1234-1234567890ab",
                      "text-representation": { "language": "spa" }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        assertNull(MetadataEnrichmentEngine.parseMusicBrainzMetadataJson(lowScoreJson))

        val instrumentalJson = """
            {
              "recordings": [
                {
                  "score": 92,
                  "releases": [
                    {
                      "id": "abcdefab-1234-5678-90ab-abcdefabcdef",
                      "text-representation": { "language": "zxx" }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val match = MetadataEnrichmentEngine.parseMusicBrainzMetadataJson(instrumentalJson)
        assertEquals("Instrumental", match?.language)
        assertEquals("abcdefab-1234-5678-90ab-abcdefabcdef", match?.releaseMbid)
    }

    @Test
    fun scriptDetectorIdentifiesNonLatinScripts() {
        assertEquals("Japanese", MetadataEnrichmentEngine.detectLanguageFromScript("夜に駆ける"))
        assertEquals("Korean", MetadataEnrichmentEngine.detectLanguageFromScript("봄날"))
        assertEquals("Chinese", MetadataEnrichmentEngine.detectLanguageFromScript("晴天"))
        assertEquals("Russian", MetadataEnrichmentEngine.detectLanguageFromScript("Группа крови"))
        assertNull(MetadataEnrichmentEngine.detectLanguageFromScript("Midnight City"))
    }

    @Test
    fun lyricsLanguageDetectionStripsLrcTimestamps() {
        val englishLrc = """
            [00:12.40]When you know that the night is never over
            [00:16.10]I'm just holding your heart from the start
        """.trimIndent()
        val spanishLrc = """
            [00:05.00]Cuando estoy contigo todo cambia en la noche
            [00:09.20]Siempre quiero tener tu amor y tu corazón
        """.trimIndent()
        val frenchLrc = """
            [00:10.00]Dans la nuit c'est toujours toi avec moi
            [00:15.00]Nous ne sommes jamais sans amour encore
        """.trimIndent()
        val portugueseLrc = """
            [00:08.00]Quando você não está aqui eu sinto saudade
            [00:12.00]Meu coração sempre vai querer o nosso amor
        """.trimIndent()
        val germanLrc = """
            [00:11.00]Wenn ich nicht mehr hier bin und die Nacht beginnt
            [00:16.00]Bleibt mein Herz für dich immer noch wach
        """.trimIndent()

        assertEquals(
            "English",
            MetadataEnrichmentEngine.detectLanguageFromText(MetadataEnrichmentEngine.stripLrcTimestamps(englishLrc))
        )
        assertEquals(
            "Spanish",
            MetadataEnrichmentEngine.detectLanguageFromText(MetadataEnrichmentEngine.stripLrcTimestamps(spanishLrc))
        )
        assertEquals(
            "French",
            MetadataEnrichmentEngine.detectLanguageFromText(MetadataEnrichmentEngine.stripLrcTimestamps(frenchLrc))
        )
        assertEquals(
            "Portuguese",
            MetadataEnrichmentEngine.detectLanguageFromText(MetadataEnrichmentEngine.stripLrcTimestamps(portugueseLrc))
        )
        assertEquals(
            "German",
            MetadataEnrichmentEngine.detectLanguageFromText(MetadataEnrichmentEngine.stripLrcTimestamps(germanLrc))
        )
    }

    @Test
    fun shortAmbiguousTitlesDoNotFalseTriggerLanguageDetection() {
        assertNull(MetadataEnrichmentEngine.detectLanguageFromText("Intro", strictShortText = true))
        assertNull(MetadataEnrichmentEngine.detectLanguageFromText("Track 01", strictShortText = true))
        assertNull(MetadataEnrichmentEngine.detectLanguageFromText("Sun Music", strictShortText = true))
    }

    @Test
    fun genreInferenceMapsRegionalGenresToLanguage() {
        assertEquals("Korean", MetadataEnrichmentEngine.inferLanguageFromGenre("K-Pop"))
        assertEquals("Japanese", MetadataEnrichmentEngine.inferLanguageFromGenre("J-Pop"))
        assertEquals("Japanese", MetadataEnrichmentEngine.inferLanguageFromGenre("Anime Soundtrack"))
        assertEquals("Spanish", MetadataEnrichmentEngine.inferLanguageFromGenre("Reggaeton"))
        assertEquals("Portuguese", MetadataEnrichmentEngine.inferLanguageFromGenre("Bossa Nova"))
        assertEquals("French", MetadataEnrichmentEngine.inferLanguageFromGenre("French Chanson"))
        assertNull(MetadataEnrichmentEngine.inferLanguageFromGenre("Electronic"))
        assertNull(MetadataEnrichmentEngine.inferLanguageFromGenre("Rock"))
    }

    @Test
    fun itunesParserWithholdsArtworkOnWeakMatches() {
        val titleOnlyJson = """
            {
              "results": [
                {
                  "artistName": "Completely Different Band",
                  "trackName": "Midnight City",
                  "collectionName": "Random Tribute",
                  "primaryGenreName": "Pop",
                  "artworkUrl100": "https://example.com/wrong/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()
        val titleOnlyMatch = MetadataEnrichmentEngine.parseItunesMetadataJson(
            rawJson = titleOnlyJson,
            targetArtist = "M83",
            targetTitle = "Midnight City",
            targetAlbum = "Hurry Up, We're Dreaming"
        )
        assertNotNull(titleOnlyMatch)
        assertNull(titleOnlyMatch?.artworkUrl)

        val artistOnlyJson = """
            {
              "results": [
                {
                  "artistName": "M83",
                  "trackName": "Unrelated Song",
                  "collectionName": "Different Album",
                  "primaryGenreName": "Electronic",
                  "artworkUrl100": "https://example.com/other-album/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()
        val artistOnlyMatch = MetadataEnrichmentEngine.parseItunesMetadataJson(
            rawJson = artistOnlyJson,
            targetArtist = "M83",
            targetTitle = "Midnight City",
            targetAlbum = "Hurry Up, We're Dreaming"
        )
        assertNotNull(artistOnlyMatch)
        assertEquals("Electronic", artistOnlyMatch?.genre)
        assertNull(artistOnlyMatch?.artworkUrl)
    }
}
