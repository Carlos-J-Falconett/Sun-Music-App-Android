package com.sunmusic.app

import androidx.compose.ui.geometry.Offset
import com.sunmusic.app.ui.constellation.SkyAlbumInput
import com.sunmusic.app.ui.constellation.SkyArtistInput
import com.sunmusic.app.ui.constellation.SkyLayoutEngine
import com.sunmusic.app.ui.constellation.artistGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ArtistGeometryTest {
    private val lib = (0 until 60).map { i ->
        val name = "Artist $i"
        SkyArtistInput(name.lowercase(), name, (0 until 1 + i % 18).map { a -> SkyAlbumInput("$name::$a", "Album $a", 2000 + a, 6 + (a * 5) % 16) })
    }
    private val sky = SkyLayoutEngine.compute(lib)

    /** Cover plus title, as the view lays them out (the title box is at least 112 dp wide on a phone). */
    private fun rects(widthDp: Float, heightDp: Float, expanded: Boolean) = sky.constellations.map { c ->
        val g = artistGeometry(c, widthDp, heightDp, 80f, expanded)
        val half = if (expanded) 64f else 56f
        val lh = if (expanded) 20f else 17f
        c to g.centers.mapIndexed { i, p ->
            val d = g.diameters[i]
            floatArrayOf(p.x - maxOf(d / 2f, half), p.y - d / 2f, p.x + maxOf(d / 2f, half), p.y + d / 2f + 8f + lh)
        }
    }

    @Test
    fun noTwoAlbumsTouchOnPhoneOrTablet() {
        for ((w, h, ex) in listOf(Triple(390f, 860f, false), Triple(900f, 1100f, true))) {
            rects(w, h, ex).forEach { (c, rs) ->
                for (i in rs.indices) for (j in i + 1 until rs.size) {
                    val a = rs[i]; val b = rs[j]
                    val overlapX = minOf(a[2], b[2]) - maxOf(a[0], b[0])
                    val overlapY = minOf(a[3], b[3]) - maxOf(a[1], b[1])
                    assertTrue("${c.name}: albums $i and $j overlap (${overlapX}×${overlapY})", overlapX <= 0.5f || overlapY <= 0.5f)
                }
            }
        }
    }

    @Test
    fun theShapeIsKeptAndTheSizeStaysSensible() {
        sky.constellations.filter { it.albums.size >= 3 }.forEach { c ->
            val g = artistGeometry(c, 390f, 860f, 80f, false)
            val w = c.artistViewPositions
            // Nudges stay small next to the pattern's own scale, so the shape is still recognisable
            var nearest = Float.MAX_VALUE
            for (i in w.indices) for (j in i + 1 until w.size) nearest = minOf(nearest, kotlin.math.hypot(w[i].first - w[j].first, w[i].second - w[j].second))
            val cx = g.centers.map { it.x }.average(); val cy = g.centers.map { it.y }.average()
            val wx = w.map { it.first }.average(); val wy = w.map { it.second }.average()
            w.forEachIndexed { i, (x, y) ->
                val ideal = Offset((cx + (x - wx) * g.k).toFloat(), (cy + (y - wy) * g.k).toFloat())
                assertTrue("${c.name} album $i moved ${(g.centers[i] - ideal).getDistance()} dp", (g.centers[i] - ideal).getDistance() < 160f)
            }
            assertTrue("${c.name}: zoom ${g.k} too large", g.k <= 4.01f || g.k <= 2.41f)
        }
    }

    @Test
    fun draggingIsLimitedAndOnlyWhereNeeded() {
        val all = sky.constellations.map { artistGeometry(it, 390f, 860f, 80f, false) }
        assertTrue("small artists should fit without dragging", all.any { !it.pannable })
        assertTrue("artists with many albums should be draggable", all.any { it.pannable })
        all.filter { it.pannable }.forEach { g ->
            val far = g.panned(Offset(1e5f, -1e5f))
            assertEquals(g.panMax.x, far.pan.x, 0.001f)
            assertEquals(g.panMin.y, far.pan.y, 0.001f)
            assertEquals(g.centers[0].x + g.panMax.x, far.centers[0].x, 0.01f)
            assertTrue(abs(far.anchorX - g.anchorX - g.panMax.x) < 0.01f)
            // It opens inside the allowed range
            assertEquals(g.startPan, g.clampPan(g.startPan))
        }
    }

    @Test
    fun pinchKeepsThePointUnderTheFingersAndStaysInRange() {
        val big = sky.constellations.maxBy { it.albums.size }
        val g = artistGeometry(big, 390f, 860f, 80f, false).view(Offset.Zero, 1f)
        val focus = g.centers[0]
        val zoomed = g.zoomedAt(focus, 1.6f, Offset.Zero)
        assertEquals(1.6f, zoomed.zoom, 0.001f)
        // The album under the fingers stays there (unless the drag limit had to pull it back)
        if (zoomed.pan == g.clampPan(zoomed.pan, 1.6f)) {
            assertEquals(focus.x, zoomed.centers[0].x, 1f)
            assertEquals(focus.y, zoomed.centers[0].y, 1f)
        }
        assertEquals(g.diameters[0] * 1.6f, zoomed.diameters[0], 0.01f)
        assertEquals(2.5f, g.zoomedAt(focus, 100f, Offset.Zero).zoom, 0.001f)
        val out = g.zoomedAt(focus, 0.01f, Offset.Zero)
        assertEquals(g.minZoom, out.zoom, 0.001f)
        // Zoomed all the way out, every album is on screen (unless even 0.25× is not enough)
        if (g.minZoom > 0.25f) out.centers.forEach { c -> assertTrue("off screen at min zoom: $c", c.x in 0f..390f && c.y in 300f..800f) }
    }
}
