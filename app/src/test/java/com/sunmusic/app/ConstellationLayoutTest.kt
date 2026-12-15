package com.sunmusic.app

import com.sunmusic.app.ui.constellation.ConstellationMotif
import com.sunmusic.app.ui.constellation.ConstellationMotifs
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
import org.junit.Assert.assertNull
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
                val lb = c.labelBox
                assertEquals(lb.centerX, c.anchorX, 0.01f)
                assertEquals(lb.centerY, c.anchorY, 0.01f)
                assertEquals(c.anchorX, c.altAnchorX, 0.01f)
                assertEquals(c.anchorY, c.altAnchorY, 0.01f)
                floatArrayOf(lb.left, lb.top, lb.right, lb.bottom)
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
    fun longAndWideArtistNamesStayNonOverlappingAndStaticInsideWorld() {
        val longArtists = listOf(
            "King Gizzard & The Lizard Wizard",
            "The World Is a Beautiful Place & I Am No Longer Afraid to Die",
            "Sufjan Stevens & The Illinoisemakers Ensemble Orchestra",
            "방탄소년단 (BTS) — Special Anthology Edition",
            "米津玄師 · Kenshi Yonezu",
            "WWWWWWWWWWWWWWWWWWWWWWWWWW",
            "A Very Long Artist Name Number One",
            "A Very Long Artist Name Number Two",
            "A Very Long Artist Name Number Three",
            "A Very Long Artist Name Number Four"
        ).mapIndexed { i, name ->
            SkyArtistInput(
                id = "long-$i",
                name = name,
                albums = (0 until 4).map { a -> SkyAlbumInput("long-$i::$a", "Album $a", 2020 + a, 10) }
            )
        }
        val layout = SkyLayoutEngine.compute(longArtists)
        assertEquals(longArtists.size, layout.constellations.size)
        val boxes = layout.constellations.map { it.labelBox }
        for (i in boxes.indices) {
            val a = boxes[i]
            assertTrue("label box wider than a region cell", a.width < SpaceConstants.REGION_W)
            assertTrue("label top outside world margin", a.top >= SpaceConstants.WORLD_MARGIN_Y)
            assertTrue("label bottom outside world margin", a.bottom <= layout.worldHeight - SpaceConstants.WORLD_MARGIN_Y)
            for (j in i + 1 until boxes.size) {
                val b = boxes[j]
                val overlaps = a.left < b.right - 0.5f && b.left < a.right - 0.5f && a.top < b.bottom - 0.5f && b.top < a.bottom - 0.5f
                assertTrue("long artist labels $i and $j overlapped", !overlaps)
            }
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
    fun bigDiscographiesShowUpToTwelveStarsInTheSky() {
        val layout = SkyLayoutEngine.compute(library(3) { 16 })
        layout.constellations.forEach {
            assertEquals(SpaceConstants.MAX_SKY_STARS, it.stars.size)
            assertEquals(16, it.artistViewPositions.size)
            // The sky shows the newest MAX_SKY_STARS (12), newest first
            assertEquals((0 until SpaceConstants.MAX_SKY_STARS).toList(), it.stars.map { s -> s.albumIndex })
            val years = it.albums.map { a -> a.year!! }
            assertEquals(years.sortedDescending(), years)
        }
    }

    @Test
    fun allThirtyMotifsAreConnectedAndFitInsideSkyRegionAtEveryCount() {
        assertEquals(30, ConstellationMotif.entries.size)
        val availW = SpaceConstants.REGION_W - 102f // usable width (420) minus 2f float guard
        val availH = SpaceConstants.REGION_H - 122f // usable height (340) minus 2f float guard
        val failures = mutableListOf<String>()

        for (motif in ConstellationMotif.entries) {
            assertEquals("${motif.name} should author 12 progressive nodes", 12, motif.nodes.size)
            for (n in 2..12) {
                val layout = motif.layoutForCount(n)
                assertEquals(n, layout.points.size)
                assertTrue("${motif.name} ($n) has no edges", layout.edges.isNotEmpty())

                // Verify connected graph via BFS from node 0
                val adj = Array(n) { mutableListOf<Int>() }
                layout.edges.forEach { (a, b) ->
                    assertTrue("${motif.name} ($n) invalid edge $a->$b", a in 0 until n && b in 0 until n && a != b)
                    adj[a] += b
                    adj[b] += a
                }
                val visited = BooleanArray(n)
                val queue = ArrayDeque<Int>()
                visited[0] = true
                queue += 0
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    for (nxt in adj[cur]) {
                        if (!visited[nxt]) {
                            visited[nxt] = true
                            queue += nxt
                        }
                    }
                }
                assertTrue("${motif.name} at count $n is disconnected", visited.all { it })

                // Verify MIN_SPACING fits cleanly inside the usable sky cell without clipping
                val minScale = (SpaceConstants.MIN_SPACING + 2f) / layout.minPairwiseDist
                val neededW = minScale * layout.width
                val neededH = minScale * layout.height
                if (neededW > availW) {
                    failures += "${motif.name} ($n) too wide: neededW=$neededW > $availW (minDist=${layout.minPairwiseDist}, w=${layout.width})"
                }
                if (neededH > availH) {
                    failures += "${motif.name} ($n) too tall: neededH=$neededH > $availH (minDist=${layout.minPairwiseDist}, h=${layout.height})"
                }
            }
        }
        assertTrue("Motif spacing failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun themedArtistsMatchExpectedMotifsAndHonorOverrides() {
        assertEquals(ConstellationMotif.DRAGON, ConstellationMotifs.match("Drake"))
        assertEquals(ConstellationMotif.DRAGON, ConstellationMotifs.match("DragonForce"))
        assertEquals(ConstellationMotif.BUNNY, ConstellationMotifs.match("Bad Bunny"))
        assertEquals(ConstellationMotif.MONKEY, ConstellationMotifs.match("Arctic Monkeys"))
        assertEquals(ConstellationMotif.CROWN, ConstellationMotifs.match("Queen"))
        assertEquals(ConstellationMotif.CROWN, ConstellationMotifs.match("Kendrick Lamar"))
        assertEquals(ConstellationMotif.WOLF, ConstellationMotifs.match("Los Lobos"))
        assertEquals(ConstellationMotif.WOLF, ConstellationMotifs.match("Wolfmother"))
        assertEquals(ConstellationMotif.WAVE, ConstellationMotifs.match("Frank Ocean"))
        assertEquals(ConstellationMotif.ROSE, ConstellationMotifs.match("Rosalía"))
        assertNull("Maroon 5 must not false-match 'mar'", ConstellationMotifs.match("Maroon 5"))
        assertNull("Plain name with no keyword stays procedural", ConstellationMotifs.match("John Mayer"))

        assertEquals(ConstellationMotif.OWL, ConstellationMotifs.resolve("Drake", "OWL"))
        assertNull(ConstellationMotifs.resolve("Drake", ConstellationMotifs.OVERRIDE_PROCEDURAL))
        assertEquals(ConstellationMotif.DRAGON, ConstellationMotifs.resolve("Drake", null))
    }

    @Test
    fun themedConstellationsPlaceCleanlyAtAllAlbumCountsAndMotifs() {
        fun makeArtist(id: String, name: String, count: Int, override: String? = null) = SkyArtistInput(
            id = id,
            name = name,
            albums = (0 until count).map { a -> SkyAlbumInput("$id::$a", "Album $a", 2010 + a, 9) },
            customShape = override
        )

        val inputs = mutableListOf(
            makeArtist("drake-1", "Drake", 1),
            makeArtist("drake-3", "Drake", 3),
            makeArtist("drake-7", "Drake", 7),
            makeArtist("drake-12", "Drake", 12),
            makeArtist("drake-16", "Drake", 16),
            makeArtist("bad-bunny", "Bad Bunny", 6),
            makeArtist("arctic-monkeys", "Arctic Monkeys", 8),
            makeArtist("queen", "Queen", 12),
            makeArtist("frank-ocean", "Frank Ocean", 2),
            makeArtist("drake-owl", "Drake", 9, override = "OWL"),
            makeArtist("drake-classic", "Drake", 9, override = ConstellationMotifs.OVERRIDE_PROCEDURAL)
        )
        // Add every single one of the 30 motifs at full 12-star density
        ConstellationMotif.entries.forEach { motif ->
            inputs += makeArtist("motif-${motif.name}", "Artist ${motif.displayName}", 12, override = motif.name)
        }

        val layout = SkyLayoutEngine.compute(inputs)
        assertEquals(inputs.size, layout.constellations.size)

        val byId = layout.constellations.associateBy { it.artistId }
        assertEquals(ConstellationMotif.DRAGON, byId.getValue("drake-1").motif)
        assertEquals(ConstellationMotif.DRAGON, byId.getValue("drake-3").motif)
        assertEquals(ConstellationMotif.DRAGON, byId.getValue("drake-12").motif)
        assertEquals(ConstellationMotif.DRAGON, byId.getValue("drake-16").motif)
        assertEquals(12, byId.getValue("drake-16").stars.size)
        assertEquals(16, byId.getValue("drake-16").artistViewPositions.size)
        assertEquals(ConstellationMotif.BUNNY, byId.getValue("bad-bunny").motif)
        assertEquals(ConstellationMotif.MONKEY, byId.getValue("arctic-monkeys").motif)
        assertEquals(ConstellationMotif.CROWN, byId.getValue("queen").motif)
        assertEquals(ConstellationMotif.WAVE, byId.getValue("frank-ocean").motif)
        assertEquals(ConstellationMotif.OWL, byId.getValue("drake-owl").motif)
        assertNull(byId.getValue("drake-classic").motif)

        ConstellationMotif.entries.forEach { motif ->
            val c = byId.getValue("motif-${motif.name}")
            assertEquals("Motif ${motif.name} fell back to procedural", motif, c.motif)
            assertEquals(12, c.stars.size)
        }

        // Verify zero star spacing violations and zero static label overlaps across the entire themed sky
        val allStars = layout.constellations.flatMap { c -> c.stars.map { c.artistId to it } }
        for (i in allStars.indices) for (j in i + 1 until allStars.size) {
            val d = hypot(allStars[i].second.x - allStars[j].second.x, allStars[i].second.y - allStars[j].second.y)
            assertTrue("stars ${allStars[i].first}/${allStars[j].first} only $d apart", d >= SpaceConstants.MIN_SPACING - 0.01f)
        }
        val boxes = layout.constellations.map { it.labelBox }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
            val a = boxes[i]; val b = boxes[j]
            val overlaps = a.left < b.right - 0.5f && b.left < a.right - 0.5f && a.top < b.bottom - 0.5f && b.top < a.bottom - 0.5f
            assertTrue("labels $i and $j overlapped", !overlaps)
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
