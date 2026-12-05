package com.sunmusic.app

import com.sunmusic.app.ui.constellation.SkyAlbumInput
import com.sunmusic.app.ui.constellation.SkyArtistInput
import com.sunmusic.app.ui.constellation.SkyLayoutEngine
import com.sunmusic.app.ui.constellation.SpaceConstants
import com.sunmusic.app.ui.constellation.computeOrbits
import com.sunmusic.app.ui.constellation.planetPos
import com.sunmusic.app.ui.constellation.skyLetter
import com.sunmusic.app.ui.constellation.skySortKey
import com.sunmusic.app.ui.constellation.starDiameter
import com.sunmusic.app.ui.constellation.versionBaseTitle
import com.sunmusic.app.ui.constellation.versionLabel
import com.sunmusic.app.ui.constellation.groupVersions
import com.sunmusic.app.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

class ConstellationLayoutTest {

    private fun library(count: Int, albumsEach: (Int) -> Int = { 2 + it % 6 }): List<SkyArtistInput> {
        val words = listOf("Mira", "Johnny", "The Low", "Élan", "Nova", "Aurora", "Basil", "Cass", "Delta", "Echo", "Zed", "42")
        return (0 until count).map { i ->
            val name = "${words[i % words.size]} ${i}"
            SkyArtistInput(
                id = name.lowercase(),
                name = name,
                albums = (0 until albumsEach(i)).map { a -> SkyAlbumInput("$name::$a", "Album $a", 2000 + a, 8 + (a * 3) % 12) }
            )
        }
    }

    @Test
    fun sortKeyDropsLeadingTheAndFoldsAccents() {
        assertEquals("low orbit", skySortKey("The Low Orbit"))
        assertEquals("elan", skySortKey("Élan"))
        assertEquals('L', skyLetter("The Low Orbit"))
        assertEquals('E', skyLetter("Élan"))
        assertEquals('#', skyLetter("42 Dugg"))
        assertEquals('T', skyLetter("The"))
    }

    @Test
    fun starSizesFollowSongCount() {
        assertEquals(9f, starDiameter(10))
        assertEquals(12f, starDiameter(18))
    }

    @Test
    fun layoutIsStableAcrossRuns() {
        val lib = library(48)
        val a = SkyLayoutEngine.compute(lib)
        val b = SkyLayoutEngine.compute(lib.shuffled())
        assertEquals(a.constellations.size, b.constellations.size)
        a.constellations.forEach { c ->
            val other = b.constellations.first { it.artistId == c.artistId }
            assertEquals(c.stars, other.stars)
            assertEquals(c.anchorX, other.anchorX, 0f)
        }
    }

    @Test
    fun everyArtistIsPlacedWithStarsApartAndInsideItsLetter() {
        for (size in listOf(1, 48, 400)) {
            val layout = SkyLayoutEngine.compute(library(size))
            assertEquals(size, layout.constellations.size)
            val all = layout.constellations.flatMap { c -> c.stars.map { c to it } }
            for (i in all.indices) for (j in i + 1 until all.size) {
                val d = hypot(all[i].second.x - all[j].second.x, all[i].second.y - all[j].second.y)
                assertTrue("stars ${all[i].first.name}/${all[j].first.name} only $d apart", d >= SpaceConstants.MIN_SPACING - 0.01f)
            }
            layout.constellations.forEach { c ->
                assertTrue(c.stars.size <= SpaceConstants.MAX_SKY_STARS)
                assertTrue(c.stars.size >= minOf(3, c.albums.size))
                assertEquals(c.albums.size, c.artistViewPositions.size)
                val regions = layout.regions.filter { it.letter == c.letter }.map { it.rect }
                c.stars.forEach { st -> assertTrue("${c.name} star outside its region", regions.any { it.contains(st.x, st.y) }) }
            }
        }
    }

    @Test
    fun skyIsPackedToItsContent() {
        // Only letters with artists get an area, so a small library makes a small sky with nothing outside it.
        val small = SkyLayoutEngine.compute(library(3))
        assertEquals(3, small.regions.size)
        assertEquals(3 * SpaceConstants.REGION_W + 2 * SpaceConstants.WORLD_MARGIN_X, small.worldWidth, 0f)
        assertEquals(SpaceConstants.REGION_H + 2 * SpaceConstants.WORLD_MARGIN_Y, small.worldHeight, 0f)
        for (size in listOf(1, 48, 400)) {
            val layout = SkyLayoutEngine.compute(library(size))
            layout.constellations.forEach { c ->
                // Nothing on the edge: every star and name keeps the full margin from the world's border.
                c.stars.forEach {
                    assertTrue(it.x >= SpaceConstants.WORLD_MARGIN_X && it.x <= layout.worldWidth - SpaceConstants.WORLD_MARGIN_X)
                    assertTrue(it.y >= SpaceConstants.WORLD_MARGIN_Y && it.y <= layout.worldHeight - SpaceConstants.WORLD_MARGIN_Y)
                }
                assertTrue(c.anchorY > SpaceConstants.WORLD_MARGIN_Y && c.anchorY < layout.worldHeight - SpaceConstants.WORLD_MARGIN_Y)
                // Lines only join this constellation's own stars.
                c.edges.forEach { (a, b) -> assertTrue(a in c.stars.indices && b in c.stars.indices && a != b) }
                c.albumEdges.forEach { (a, b) -> assertTrue(a in c.albums.indices && b in c.albums.indices) }
            }
            // Each letter's areas are consecutive cells, so its artists stay grouped.
            val order = layout.regions.map { it.letter }
            order.distinct().forEach { l ->
                val idx = order.withIndex().filter { it.value == l }.map { it.index }
                assertEquals(idx.last() - idx.first() + 1, idx.size)
            }
        }
    }

    @Test
    fun nameSpotsDoNotOverlapAtDefaultZoom() {
        for (size in listOf(48, 400)) {
            val layout = SkyLayoutEngine.compute(library(size))
            val boxes = layout.constellations.map { c ->
                val (w, h) = SkyLayoutEngine.labelSize(c.name)
                floatArrayOf(c.anchorX - w / 2f, c.anchorY - h / 2f, c.anchorX + w / 2f, c.anchorY + h / 2f)
            }
            var overlaps = 0
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                val a = boxes[i]; val b = boxes[j]
                if (a[0] < b[2] - 0.5f && b[0] < a[2] - 0.5f && a[1] < b[3] - 0.5f && b[1] < a[3] - 0.5f) overlaps++
            }
            assertEquals("name tags overlapping in a $size-artist sky", 0, overlaps)
        }
    }

    @Test
    fun constellationsComeInDifferentShapes() {
        val layout = SkyLayoutEngine.compute(library(60) { 6 })
        // Edge patterns tell the figures apart: a chain has n-1 lines, a loop or dipper closes a cycle (n lines),
        // a branch has a star with three lines.
        val closed = layout.constellations.count { it.edges.size >= it.stars.size }
        val hubs = layout.constellations.count { c -> c.stars.indices.any { i -> c.edges.count { it.first == i || it.second == i } >= 3 } }
        val chains = layout.constellations.count { it.edges.size == it.stars.size - 1 }
        assertTrue("closed figures: $closed", closed > 0)
        assertTrue("branched figures: $hubs", hubs > 0)
        assertTrue("chains: $chains", chains > 0)
    }

    @Test
    fun partRowIsCentred() {
        // 7 letters → a row of 6 and a row of 1; the lone cell sits in the middle of the second row.
        val names = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf")
        val layout = SkyLayoutEngine.compute(names.map { n -> SkyArtistInput(n.lowercase(), n, listOf(SkyAlbumInput("$n::0", "A", 2000, 10))) })
        val g = layout.regions.first { it.letter == 'G' }.rect
        assertEquals(layout.worldWidth / 2f, g.centerX, 0.5f)
    }

    @Test
    fun bigDiscographiesShowSevenStarsInTheSky() {
        val layout = SkyLayoutEngine.compute(library(3) { 12 })
        layout.constellations.forEach {
            assertEquals(7, it.stars.size)
            assertEquals(12, it.artistViewPositions.size)
            // The sky shows the newest seven, newest first
            assertEquals((0 until 7).toList(), it.stars.map { s -> s.albumIndex })
            val years = it.albums.map { a -> a.year!! }
            assertEquals(years.sortedDescending(), years)
        }
    }

    @Test
    fun albumsGoNewestFirstWithSameYearByDateAdded() {
        val albums = listOf(
            SkyAlbumInput("a", "Zeta", 2019, 10, addedAt = 5),
            SkyAlbumInput("b", "Alpha", 2023, 10, addedAt = 1),
            SkyAlbumInput("c", "Beta", 2023, 10, addedAt = 9),
            SkyAlbumInput("d", "Gamma", null, 10, addedAt = 99),
            SkyAlbumInput("e", "Delta", 2021, 10, addedAt = 3)
        )
        val c = SkyLayoutEngine.compute(listOf(SkyArtistInput("x", "X", albums))).constellations.single()
        assertEquals(listOf("Beta", "Alpha", "Delta", "Zeta", "Gamma"), c.albums.map { it.title })
    }

    @Test
    fun orbitsFitTheirBox() {
        for (n in listOf(1, 14, 40)) {
            for (horizontal in listOf(true, false)) {
                val orbits = computeOrbits(n, "album-$n", horizontal, halfW = 178f, halfH = 218f, planetMargin = 14f)
                assertEquals(n, orbits.size)
                orbits.forEach { o ->
                    for (i in 0 until 90) {
                        val p = planetPos(0f, 0f, o, i / 90f * 2f * PI.toFloat())
                        assertTrue(abs(p.x) <= 178f - 14f + 0.5f)
                        assertTrue(abs(p.y) <= 218f - 14f + 0.5f)
                    }
                }
                // Outer planets are slower (Kepler).
                if (n > 1) assertTrue(orbits.last().periodS > orbits.first().periodS)
            }
        }
    }

    @Test
    fun versionTitlesShareABase() {
        assertEquals("glass horizon", versionBaseTitle("Glass Horizon (Live at Paradiso)"))
        assertEquals("glass horizon", versionBaseTitle("Glass Horizon - Acoustic"))
        assertEquals("glass horizon", versionBaseTitle("Glass Horizon [Remix]"))
    }

    @Test
    fun versionsBecomeMoonsOfOnePlanet() {
        fun t(id: String, title: String, album: String = "Glass") = Track(id = id, title = title, artist = "Mira Vale", album = album)
        val album = listOf(t("1", "Glass Horizon"), t("2", "Lantern"), t("3", "Glass Horizon (Acoustic)"), t("4", "Open Water"))
        val elsewhere = listOf(t("9", "Glass Horizon (Live at Paradiso)", "Live"), t("8", "Lantern", "Other"), t("7", "Intro", "Other"))
        val groups = groupVersions(album, album + elsewhere)
        // 4 songs, 3 planets: the acoustic take rides on Glass Horizon with the live one from another album.
        assertEquals(3, groups.size)
        val glass = groups.first { it.primaryIndex == 0 }
        assertEquals(listOf("3", "9"), glass.versions.map { it.id })
        // A same-titled song on another album without a version marker is not treated as a version.
        assertTrue(groups.first { it.primaryIndex == 1 }.versions.isEmpty())
        assertEquals("Acoustic", versionLabel("Glass Horizon (Acoustic)"))
        assertEquals("Live", versionLabel("Glass Horizon - Live"))
        assertEquals("Original", versionLabel("Glass Horizon"))
    }
}
