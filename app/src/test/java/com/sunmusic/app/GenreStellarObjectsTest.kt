package com.sunmusic.app

import com.sunmusic.app.ui.constellation.GenreStellarObject
import com.sunmusic.app.ui.constellation.SubgenreVariant
import com.sunmusic.app.ui.constellation.resolveGenreVisualSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class GenreStellarObjectsTest {

    @Test
    fun generalGenresGetDistinctBaseStellarObjects() {
        val generalGenres = listOf(
            "Rock" to GenreStellarObject.ASTEROID,
            "Metal" to GenreStellarObject.METEORS,
            "Pop" to GenreStellarObject.SUPERNOVA,
            "Electronic" to GenreStellarObject.PULSAR,
            "Hip-Hop" to GenreStellarObject.BLACK_HOLE,
            "Ambient" to GenreStellarObject.NEBULA,
            "Classical" to GenreStellarObject.SPIRAL_GALAXY,
            "Indie" to GenreStellarObject.COMET,
            "R&B" to GenreStellarObject.CRESCENT_MOON,
            "Jazz" to GenreStellarObject.BINARY_STARS,
            "Latin" to GenreStellarObject.SOLAR_FLARE,
            "Folk" to GenreStellarObject.CONSTELLATION,
            "Punk" to GenreStellarObject.QUASAR,
            "Disco" to GenreStellarObject.RINGED_ICE_WORLD,
            "World" to GenreStellarObject.GLOBULAR_CLUSTER
        )
        generalGenres.forEach { (title, expectedObj) ->
            val spec = resolveGenreVisualSpec(title, title.hashCode())
            assertEquals("Expected $title to map to $expectedObj", expectedObj, spec.obj)
            assertEquals("Expected general genre $title to use BASE variant", SubgenreVariant.BASE, spec.variant)
        }
    }

    @Test
    fun rockSubgenresStayAsteroidsWithDistinctVariants() {
        val base = resolveGenreVisualSpec("Rock", "Rock".hashCode())
        val hard = resolveGenreVisualSpec("Hard Rock", "Hard Rock".hashCode())
        val psych = resolveGenreVisualSpec("Psychedelic Rock", "Psychedelic Rock".hashCode())
        val indie = resolveGenreVisualSpec("Indie Rock", "Indie Rock".hashCode())

        assertEquals(GenreStellarObject.ASTEROID, base.obj)
        assertEquals(GenreStellarObject.ASTEROID, hard.obj)
        assertEquals(GenreStellarObject.ASTEROID, psych.obj)
        assertEquals(GenreStellarObject.ASTEROID, indie.obj)

        assertEquals(SubgenreVariant.BASE, base.variant)
        assertNotEquals(SubgenreVariant.BASE, hard.variant)
        assertNotEquals(SubgenreVariant.BASE, psych.variant)
        assertNotEquals(SubgenreVariant.BASE, indie.variant)
        assertEquals(4, setOf(base.variant, hard.variant, psych.variant, indie.variant).size)
    }

    @Test
    fun metalSubgenresStayMeteorsWithDistinctVariants() {
        val base = resolveGenreVisualSpec("Metal", "Metal".hashCode())
        val black = resolveGenreVisualSpec("Black Metal", "Black Metal".hashCode())
        val thrash = resolveGenreVisualSpec("Thrash Metal", "Thrash Metal".hashCode())
        val power = resolveGenreVisualSpec("Power Metal", "Power Metal".hashCode())

        assertEquals(GenreStellarObject.METEORS, base.obj)
        assertEquals(GenreStellarObject.METEORS, black.obj)
        assertEquals(GenreStellarObject.METEORS, thrash.obj)
        assertEquals(GenreStellarObject.METEORS, power.obj)

        assertEquals(4, setOf(base.variant, black.variant, thrash.variant, power.variant).size)
    }

    @Test
    fun popAndElectronicSubgenresStayInParentFamily() {
        val pop = resolveGenreVisualSpec("Pop", "Pop".hashCode())
        val synthPop = resolveGenreVisualSpec("Synth-Pop", "Synth-Pop".hashCode())
        val indiePop = resolveGenreVisualSpec("Indie Pop", "Indie Pop".hashCode())
        val kpop = resolveGenreVisualSpec("K-Pop", "K-Pop".hashCode())

        assertEquals(GenreStellarObject.SUPERNOVA, pop.obj)
        assertEquals(GenreStellarObject.SUPERNOVA, synthPop.obj)
        assertEquals(GenreStellarObject.SUPERNOVA, indiePop.obj)
        assertEquals(GenreStellarObject.SUPERNOVA, kpop.obj)
        assertEquals(4, setOf(pop.variant, synthPop.variant, indiePop.variant, kpop.variant).size)

        val electronic = resolveGenreVisualSpec("Electronic", "Electronic".hashCode())
        val house = resolveGenreVisualSpec("Deep House", "Deep House".hashCode())
        val dnb = resolveGenreVisualSpec("Drum and Bass", "Drum and Bass".hashCode())
        val synthwave = resolveGenreVisualSpec("Synthwave", "Synthwave".hashCode())

        assertEquals(GenreStellarObject.PULSAR, electronic.obj)
        assertEquals(GenreStellarObject.PULSAR, house.obj)
        assertEquals(GenreStellarObject.PULSAR, dnb.obj)
        assertEquals(GenreStellarObject.PULSAR, synthwave.obj)
        assertEquals(4, setOf(electronic.variant, house.variant, dnb.variant, synthwave.variant).size)
    }
}
