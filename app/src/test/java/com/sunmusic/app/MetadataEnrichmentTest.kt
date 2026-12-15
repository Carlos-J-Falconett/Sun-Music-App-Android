package com.sunmusic.app

import com.sunmusic.app.core.metadata.MetadataEnrichmentEngine
import com.sunmusic.app.core.metadata.MetadataTextAnalyzer
import com.sunmusic.app.core.metadata.TextLanguageIdentifier
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun detectsObviousShortSpanishTitlesWithoutEnglishFalsePositives() {
        val spanishTitles = listOf(
            "La Bicicleta",
            "El Perdón",
            "Corazón",
            "Mañana",
            "Te Boté",
            "Me Porto Bonito",
            "¿Quién Eres Tú?",
            "Canción Animal",
            "De Música Ligera",
            "Bésame Mucho",
            "Sin Pijama"
        )
        spanishTitles.forEach { title ->
            assertEquals(
                "Expected Spanish for '$title'",
                "Spanish",
                MetadataEnrichmentEngine.detectLanguageFromText(title, strictShortText = true)
            )
        }
        val englishNonTriggers = listOf("La La Land", "El Dorado", "Los Angeles", "Las Vegas", "Intro", "Sun Music")
        englishNonTriggers.forEach { title ->
            assertNull(
                "Did not expect false positive for '$title'",
                MetadataEnrichmentEngine.detectLanguageFromText(title, strictShortText = true)
            )
        }
    }

    @Test
    fun lastFmParserPicksSpecificSubgenreAndLanguageHint() {
        val json = """
            {
              "toptags": {
                "tag": [
                  { "name": "seen live", "count": 100 },
                  { "name": "rock", "count": 90 },
                  { "name": "rock en espanol", "count": 75 },
                  { "name": "spanish", "count": 65 },
                  { "name": "90s", "count": 50 }
                ]
              }
            }
        """.trimIndent()
        val res = MetadataEnrichmentEngine.parseLastFmTagsJson(json, artistName = "Soda Stereo")
        assertNotNull(res)
        assertEquals("Rock en Español", res?.genre)
        assertEquals("Spanish", res?.languageHint)

        val metalJson = """
            {
              "toptags": {
                "tag": [
                  { "name": "metal", "count": 100 },
                  { "name": "thrash metal", "count": 82 },
                  { "name": "favorites", "count": 95 }
                ]
              }
            }
        """.trimIndent()
        val metalRes = MetadataEnrichmentEngine.parseLastFmTagsJson(metalJson, artistName = "Metallica")
        assertEquals("Thrash Metal", metalRes?.genre)
    }

    @Test
    fun deezerAndLrclibAndMusicBrainzWorkParsersWorkEndToEnd() {
        val deezerSearch = """
            {
              "data": [
                {
                  "title": "De Música Ligera",
                  "duration": 212,
                  "artist": { "name": "Soda Stereo" },
                  "album": { "id": 12345, "title": "Canción Animal", "cover_big": "https://cdn.deezer.com/big.jpg" }
                }
              ]
            }
        """.trimIndent()
        val hit = MetadataEnrichmentEngine.parseDeezerSearchJson(
            rawJson = deezerSearch,
            targetArtist = "Soda Stereo",
            targetTitle = "De Musica Ligera (Remasterizado)",
            targetAlbum = "Cancion Animal",
            targetDurationMs = 213_000L
        )
        assertEquals(12345L, hit?.albumId)
        assertEquals("https://cdn.deezer.com/big.jpg", hit?.coverUrl)

        val deezerAlbum = """{ "genres": { "data": [ { "name": "Rock en Español" } ] } }"""
        assertEquals("Rock en Español", MetadataEnrichmentEngine.parseDeezerAlbumGenreJson(deezerAlbum))

        val lrclibInstrumental = """{ "instrumental": true, "plainLyrics": "", "syncedLyrics": null }"""
        assertEquals(true, MetadataEnrichmentEngine.parseLrclibSingleJson(lrclibInstrumental)?.isInstrumental)

        // MusicBrainz release text-representation = "eng" must NOT misclassify a Spanish song as English
        val mbUsReleaseOfSpanishSong = """
            {
              "recordings": [
                {
                  "id": "11111111-1111-1111-1111-111111111111",
                  "score": 99,
                  "title": "La Bicicleta",
                  "releases": [
                    {
                      "id": "22222222-2222-2222-2222-222222222222",
                      "text-representation": { "language": "eng" }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val mbRec = MetadataEnrichmentEngine.parseMusicBrainzMetadataJson(mbUsReleaseOfSpanishSong)
        assertNull(mbRec?.language)

        // True sung language comes from MusicBrainz Work relation
        val mbWorkJson = """
            {
              "relations": [
                { "type": "performance", "work": { "id": "33333333-3333-3333-3333-333333333333", "languages": ["spa"] } }
              ]
            }
        """.trimIndent()
        assertEquals("Spanish", MetadataEnrichmentEngine.parseMusicBrainzWorkLanguageJson(mbWorkJson))

        // Localized Apple Music Spanish genre mapping
        assertEquals("Spanish", MetadataEnrichmentEngine.inferLanguageFromGenre("Urbano latino"))
        assertEquals("Spanish", MetadataEnrichmentEngine.inferLanguageFromGenre("Música Mexicana"))
        assertEquals("Spanish", MetadataEnrichmentEngine.inferLanguageFromGenre("Rock y Alternativo"))
    }

    @Test
    fun detectsGlobalScriptsRomanizedAsianTitlesAndAllBcp47Codes() {
        // Native non-Latin scripts worldwide
        assertEquals("Korean", MetadataTextAnalyzer.detectLanguageFromScript("봄날"))
        assertEquals("Japanese", MetadataTextAnalyzer.detectLanguageFromScript("夜に駆ける"))
        assertEquals("Chinese", MetadataTextAnalyzer.detectLanguageFromScript("晴天", allowAmbiguousCjk = true))
        // Kanji-only title must defer when allowAmbiguousCjk = false so Japanese Kanji titles (e.g. "紅蓮華") check lyrics first
        assertNull(MetadataTextAnalyzer.detectLanguageFromScript("紅蓮華", allowAmbiguousCjk = false))
        assertEquals("Hindi", MetadataTextAnalyzer.detectLanguageFromScript("तुम ही हो"))
        assertEquals("Punjabi", MetadataTextAnalyzer.detectLanguageFromScript("ਪੰਜਾਬੀ ਗੀਤ"))
        assertEquals("Tamil", MetadataTextAnalyzer.detectLanguageFromScript("தமிழ் பாடல்"))
        assertEquals("Telugu", MetadataTextAnalyzer.detectLanguageFromScript("తెలుగు పాట"))
        assertEquals("Bengali", MetadataTextAnalyzer.detectLanguageFromScript("বাংলা গান"))
        assertEquals("Arabic", MetadataTextAnalyzer.detectLanguageFromScript("حبيبي يا نور العين"))
        assertEquals("Persian", MetadataTextAnalyzer.detectLanguageFromScript("پاییز طلایی"))
        assertEquals("Ukrainian", MetadataTextAnalyzer.detectLanguageFromScript("Ой у лузі червона калина є"))
        assertEquals("Thai", MetadataTextAnalyzer.detectLanguageFromScript("เพลงรัก"))

        // Romanized Asian & global titles/lyrics
        assertEquals("Japanese", MetadataTextAnalyzer.detectLanguageFromText("Yoru ni Kakeru", strictShortText = true))
        assertEquals("Japanese", MetadataTextAnalyzer.detectLanguageFromText("Gurenge", strictShortText = true))
        assertEquals("Korean", MetadataTextAnalyzer.detectLanguageFromText("Saranghae", strictShortText = true))
        assertEquals("Korean", MetadataTextAnalyzer.detectLanguageFromText("Neomu Bogosipeo Uri", strictShortText = true))
        assertEquals("Hindi", MetadataTextAnalyzer.detectLanguageFromText("Tum Hi Ho", strictShortText = true))
        assertEquals("Hindi", MetadataTextAnalyzer.detectLanguageFromText("Tera Ban Jaunga", strictShortText = true))
        assertEquals("Vietnamese", MetadataTextAnalyzer.detectLanguageFromText("Chúng Ta Của Hiện Tại", strictShortText = true))
        assertEquals("Turkish", MetadataTextAnalyzer.detectLanguageFromText("Seni Çok Özledim", strictShortText = true))
        assertEquals("Tagalog", MetadataTextAnalyzer.detectLanguageFromText("Mahal Kita Palagi", strictShortText = true))
        assertEquals("Indonesian", MetadataTextAnalyzer.detectLanguageFromText("Aku Cinta Kamu Selalu", strictShortText = true))

        // ML Kit BCP-47 + romanized tags & Locale dynamic fallback
        assertEquals("Japanese", MetadataTextAnalyzer.codeToLanguage("ja-Latn"))
        assertEquals("Hindi", MetadataTextAnalyzer.codeToLanguage("hi-Latn"))
        assertEquals("Chinese", MetadataTextAnalyzer.codeToLanguage("zh-Latn"))
        assertEquals("Korean", MetadataTextAnalyzer.codeToLanguage("ko"))
        assertEquals("Punjabi", MetadataTextAnalyzer.codeToLanguage("pa"))
        assertEquals("Tamil", MetadataTextAnalyzer.codeToLanguage("ta"))
        assertEquals("Persian", MetadataTextAnalyzer.codeToLanguage("fa"))
        assertEquals("Swahili", MetadataTextAnalyzer.codeToLanguage("sw"))
        assertEquals("Ukrainian", MetadataTextAnalyzer.codeToLanguage("uk"))
        assertNull(MetadataTextAnalyzer.codeToLanguage("und"))
        assertNull(MetadataTextAnalyzer.codeToLanguage("mul"))

        // Worldwide regional genres
        assertEquals("Hindi", MetadataTextAnalyzer.inferLanguageFromGenre("Bollywood"))
        assertEquals("Punjabi", MetadataTextAnalyzer.inferLanguageFromGenre("Punjabi Bhangra"))
        assertEquals("Tamil", MetadataTextAnalyzer.inferLanguageFromGenre("Kollywood"))
        assertEquals("Chinese", MetadataTextAnalyzer.inferLanguageFromGenre("Cantopop"))
        assertEquals("Korean", MetadataTextAnalyzer.inferLanguageFromGenre("K-Indie"))
        assertEquals("Japanese", MetadataTextAnalyzer.inferLanguageFromGenre("Vocaloid"))
        assertEquals("Tagalog", MetadataTextAnalyzer.inferLanguageFromGenre("OPM"))
        assertEquals("Turkish", MetadataTextAnalyzer.inferLanguageFromGenre("Anatolian Rock"))
    }

    @Test
    fun normalizesIsoLanguageCodesAndRejectsUndeterminedTags() {
        assertEquals("Spanish", Track.resolveEffectiveLanguage(null, "es", null))
        assertEquals("Spanish", Track.resolveEffectiveLanguage(null, "spa", null))
        assertEquals("Spanish", Track.resolveEffectiveLanguage(null, "es-MX", null))
        assertEquals("Spanish", Track.resolveEffectiveLanguage(null, "Español", null))
        assertEquals("English", Track.resolveEffectiveLanguage(null, "eng", null))
        assertEquals("English", Track.resolveEffectiveLanguage(null, "en-US", null))
        assertEquals("Japanese", Track.resolveEffectiveLanguage(null, "jpn", null))
        assertEquals("Japanese", Track.resolveEffectiveLanguage(null, "日本語", null))
        assertEquals("Korean", Track.resolveEffectiveLanguage(null, "ko", null))
        assertEquals("Chinese", Track.resolveEffectiveLanguage(null, "cmn", null))
        assertEquals("Hindi", Track.resolveEffectiveLanguage(null, "hin", null))
        assertEquals("Instrumental", Track.resolveEffectiveLanguage(null, "zxx", null))

        // Undetermined server codes must fall through to detectedLanguage or "Unknown"
        assertEquals("Korean", Track.resolveEffectiveLanguage(null, "und", "ko"))
        assertEquals("Unknown", Track.resolveEffectiveLanguage(null, "xxx", null))
        assertFalse(Track.isValidLanguageTag("und"))
        assertFalse(Track.isValidLanguageTag("xxx"))
        assertFalse(Track.isValidLanguageTag("mul"))
        assertTrue(Track.isValidLanguageTag("spa"))
    }

    @Test
    fun englishTitledForeignSongsAreNotMislabeledAsEnglish() = runBlocking {
        // Fake ML Kit that aggressively labels English titles as 0.99 English
        val aggressiveEnglishMlKit = object : TextLanguageIdentifier {
            override suspend fun identifyCandidates(text: String, minConfidence: Float): List<Pair<String, Float>> =
                listOf("English" to 0.99f)
        }

        // K-Pop track with English title -> must resolve to Korean via K-Pop genre, NOT English
        val kpopLang = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "Blood Sweat & Tears",
            album = "Wings",
            hasShareableAlbum = true,
            genreHints = listOf("K-Pop", "Pop"),
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("Korean", kpopLang)

        // Reggaeton track with English title -> must resolve to Spanish via Urbano latino genre
        val latinLang = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "Moscow Mule",
            album = "Un Verano Sin Ti",
            hasShareableAlbum = true,
            genreHints = listOf("Urbano latino"),
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("Spanish", latinLang)

        // Kanji-only Japanese song -> must resolve to Japanese via J-Pop/Anime, NOT Chinese
        val kanjiJapanese = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "紅蓮華",
            album = "LEO-NiNE",
            hasShareableAlbum = true,
            genreHints = listOf("J-Pop", "Anime"),
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("Japanese", kanjiJapanese)

        // Kanji-only Chinese song with no Japanese signals -> falls through cleanly to Chinese
        val kanjiChinese = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "晴天",
            album = "葉惠美",
            hasShareableAlbum = true,
            genreHints = listOf("Pop"),
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("Chinese", kanjiChinese)

        // Romanized Japanese title rescued by online native-script text from iTunes/Deezer
        val romanizedRescued = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "Yoru ni Kakeru",
            album = "THE BOOK",
            hasShareableAlbum = true,
            onlineNativeText = "夜に駆ける",
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("Japanese", romanizedRescued)

        // Short 1-word English Pop track by a US artist resolves via artist country fallback
        val usEnglish = MetadataEnrichmentEngine.resolveLanguageFromSignals(
            title = "Circles",
            album = "Hollywood's Bleeding",
            hasShareableAlbum = true,
            genreHints = listOf("Pop"),
            artistCountryLanguage = "English",
            languageIdentifier = aggressiveEnglishMlKit
        )
        assertEquals("English", usEnglish)
    }

    @Test
    fun lyricsClassifierHandlesBilingualHooksHeadersAndMlKitConfusion() = runBlocking {
        // 1. Bilingual K-Pop lyrics (English chorus + Hangul verses)
        val kpopLyrics = """
            [00:05.00][Intro]
            [00:10.00]Yeah yeah oh oh (Ooh)
            [00:14.00]I wanna dance with you tonight
            [00:18.00]I wanna dance with you tonight
            [00:22.00]보고 싶다 이렇게 말하니까 더 보고 싶다
            [00:26.00]너희 사진을 보고 있어도 보고 싶다
            [00:30.00]너무 야속한 시간 나는 우리가 밉다
        """.trimIndent()
        val noopId = object : TextLanguageIdentifier {
            override suspend fun identifyCandidates(text: String, minConfidence: Float) = emptyList<Pair<String, Float>>()
        }
        assertEquals("Korean", MetadataTextAnalyzer.identifyLyricsLanguage(kpopLyrics, noopId))

        // 2. Spanish reggaeton lyrics where ML Kit confuses slang with Catalan (0.58) vs Spanish (0.34)
        val spanishLyrics = """
            [Verse 1]
            Cuando estoy contigo todo cambia en la noche
            Siempre quiero tener tu amor y tu corazón
            Dime por qué te fuiste sin decir adiós mañana
            Bailando en la playa bajo las estrellas contigo
            No puedo olvidar tus ojos lindos y tu sonrisa
            Solo quiero volver a sentir tus besos en mi piel
        """.trimIndent()
        val confusedMlKit = object : TextLanguageIdentifier {
            override suspend fun identifyCandidates(text: String, minConfidence: Float) =
                listOf("Catalan" to 0.58f, "Spanish" to 0.34f)
        }
        assertEquals("Spanish", MetadataTextAnalyzer.identifyLyricsLanguage(spanishLyrics, confusedMlKit))

        // 3. English lyrics with a single stray Japanese credit line must NOT falsely trigger Japanese
        val englishWithStrayCredit = """
            (日本語)
            When you know that the night is never over and the stars are shining bright
            I'm just holding your heart from the start until the morning light
            Every time that we fall we get back up and remember who we are
            Never gonna let you go because you're always in my heart tonight
            Everything around us feels like magic when you're standing here with me
        """.trimIndent()
        assertEquals("English", MetadataTextAnalyzer.identifyLyricsLanguage(englishWithStrayCredit, noopId))

        // 4. Expanded everyday Spanish song titles detected cleanly even offline
        listOf(
            "Me Fui de Vacaciones",
            "Ojitos Lindos",
            "Si Veo a Tu Mamá",
            "Ella Baila Sola"
        ).forEach { title ->
            assertEquals(
                "Expected Spanish for '$title'",
                "Spanish",
                MetadataTextAnalyzer.detectNonEnglishShortTitle(title)
            )
        }
    }

    @Test
    fun cjkSimilarityLrclibStrictMatchingAndCompilationArtistWorkCorrectly() {
        // Non-space-delimited CJK & Korean spacing similarity
        assertTrue(MetadataTextAnalyzer.tokenSimilarity("봄날", "봄 날") >= 0.90f)
        assertTrue(MetadataTextAnalyzer.tokenSimilarity("夜に駆ける", "夜に駆ける (From THE FIRST TAKE)") >= 0.80f)

        // Single-word partial overlaps must NOT falsely inflate similarity (prevents wrong-song matches)
        assertTrue(MetadataTextAnalyzer.tokenSimilarity("Home", "Hold On We're Going Home") < 0.30f)
        assertTrue(MetadataTextAnalyzer.tokenSimilarity("Drake", "Drake Bell") <= 0.50f)

        // LRCLIB search skips empty-lyrics rows, rejects wrong artists, and accepts matching artist+title
        val lrclibJson = """
            [
              {
                "trackName": "Spring Day",
                "artistName": "BTS",
                "duration": 274,
                "instrumental": false,
                "plainLyrics": null,
                "syncedLyrics": null
              },
              {
                "trackName": "Spring Day",
                "artistName": "Completely Different Artist",
                "duration": 274,
                "instrumental": false,
                "plainLyrics": "Wrong song lyrics"
              },
              {
                "trackName": "Spring Day",
                "artistName": "BTS",
                "duration": 274,
                "instrumental": false,
                "plainLyrics": "보고 싶다 이렇게 말하니까 더 보고 싶다"
              }
            ]
        """.trimIndent()
        val matched = MetadataEnrichmentEngine.parseLrclibSearchJson(
            rawJson = lrclibJson,
            targetArtist = "BTS",
            targetTitle = "Spring Day",
            targetDurationMs = 274_000L
        )
        assertNotNull(matched)
        assertTrue(matched?.lyricsText?.contains("보고 싶다") == true)

        // Different artist with same short title & duration must be rejected cleanly
        val wrongArtistJson = """
            [
              {
                "trackName": "Home",
                "artistName": "세븐틴",
                "duration": 200,
                "instrumental": false,
                "plainLyrics": "다른 가수의 가사"
              }
            ]
        """.trimIndent()
        assertNull(
            MetadataEnrichmentEngine.parseLrclibSearchJson(
                rawJson = wrongArtistJson,
                targetArtist = "Michael Bublé",
                targetTitle = "Home",
                targetDurationMs = 200_000L
            )
        )

        // Compilation track uses performing artist instead of "Various Artists" and disables album sharing
        val compilationTrack = Track(
            id = "t-comp",
            relativePath = "Music/comp.mp3",
            contentUri = null,
            source = TrackSource.LOCAL_IMPORT,
            sourceRef = null,
            title = "Hips Don't Lie",
            artist = "Shakira feat. Wyclef Jean",
            albumArtist = "Various Artists",
            album = "Now That's What I Call Music",
            genre = "Pop",
            year = 2006,
            trackNumber = 1,
            durationMs = 218_000L,
            artworkKey = null,
            favorite = false,
            addedAt = 0L
        )
        assertEquals("Shakira", MetadataEnrichmentEngine.searchArtistForTrack(compilationTrack))
        assertFalse(MetadataEnrichmentEngine.hasShareableAlbum(compilationTrack))

        // MusicBrainz artist-only search parser extracts genre & country tie-breaker
        val mbArtistSearch = """
            {
              "artists": [
                {
                  "score": 100,
                  "name": "Bad Bunny",
                  "sort-name": "Bad Bunny",
                  "country": "PR",
                  "tags": [
                    { "count": 12, "name": "reggaeton" },
                    { "count": 4, "name": "latin" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val (mbArtGenre, mbArtLang) = MetadataEnrichmentEngine.parseMusicBrainzArtistSearchJson(mbArtistSearch, "Bad Bunny")
        assertEquals("Reggaeton", mbArtGenre)
        assertEquals("Spanish", mbArtLang)
    }
}
