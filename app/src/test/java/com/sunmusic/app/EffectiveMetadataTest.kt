package com.sunmusic.app

import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveMetadataTest {

    @Test
    fun effectiveGenreFollowsStrictPrecedence() {
        // 1. User override always wins
        assertEquals(
            "Dream Pop",
            Track.resolveEffectiveGenre(
                genreOverride = "Dream Pop",
                originalGenre = "Electronic",
                autoGenre = "Indie"
            )
        )

        // 2. Valid original file genre beats automatic genre
        assertEquals(
            "Electronic",
            Track.resolveEffectiveGenre(
                genreOverride = null,
                originalGenre = "Electronic",
                autoGenre = "Indie"
            )
        )

        // 3. Placeholder original genre falls back to autoGenre
        assertEquals(
            "Ambient",
            Track.resolveEffectiveGenre(
                genreOverride = null,
                originalGenre = "Unknown",
                autoGenre = "Ambient"
            )
        )

        // 4. Everything missing resolves to "Unknown" (never disappears)
        assertEquals(
            "Unknown",
            Track.resolveEffectiveGenre(
                genreOverride = null,
                originalGenre = "   ",
                autoGenre = null
            )
        )
    }

    @Test
    fun effectiveLanguageFollowsStrictPrecedence() {
        assertEquals(
            "Spanish",
            Track.resolveEffectiveLanguage("Spanish", "English", "Japanese")
        )
        assertEquals(
            "English",
            Track.resolveEffectiveLanguage(null, "English", "Japanese")
        )
        assertEquals(
            "Japanese",
            Track.resolveEffectiveLanguage(null, "", "Japanese")
        )
        assertEquals(
            "Unknown",
            Track.resolveEffectiveLanguage(null, null, null)
        )
    }

    @Test
    fun artistCreditsParseCollaborationsAndCatalogCodes() {
        val credits = ArtistCredits.parseCredits("Aurora Vale feat. Kenji Sato & Mira Santos")
        assertEquals("Aurora Vale", credits.first())
        assertEquals(true, credits.any { it.contains("Kenji Sato") })

        assertEquals("AV-260", ArtistCredits.catalogCode("Aurora Vale", 2026, "Satellite"))
        assertEquals("KS-170", ArtistCredits.catalogCode("Kenji Sato", 2017, "Night Train"))
        assertEquals("T", ArtistCredits.indexLetter("The Tidewaters"))
        assertEquals("#", ArtistCredits.indexLetter("808 State"))
    }

    @Test
    fun artistCreditsDoNotOverSplitBandNamesContainingWithOrX() {
        val withBand = ArtistCredits.parseCredits("Dance with the Dead")
        assertEquals(listOf("Dance with the Dead"), withBand)
        assertEquals("Dance with the Dead", ArtistCredits.primaryArtist("Dance with the Dead"))

        val xBand = ArtistCredits.parseCredits("Brand X")
        assertEquals(listOf("Brand X"), xBand)
    }

    @Test
    fun dismissedGenreReviewTrackStaysDismissedAndTechnicalBadgeFormatsHiRes() {
        val pending = Track(
            title = "Mystery Song",
            artist = "Unknown Artist",
            album = "Test",
            genre = "",
            codec = "FLAC",
            bitDepth = 24,
            sampleRate = 96_000.0
        )
        assertEquals(true, pending.needsGenreReview)
        assertEquals("FLAC · 24-bit · 96 kHz", pending.technicalBadge)

        val dismissed = pending.copy(genreSuggestionSource = "dismissed", suggestedGenre = null)
        assertEquals(false, dismissed.needsGenreReview)

        val lossy = Track(
            title = "Radio Edit",
            artist = "Artist",
            album = "Album",
            codec = "MP3",
            bitRateKbps = 320
        )
        assertEquals("MP3 · 320 kbps", lossy.technicalBadge)
    }
}
