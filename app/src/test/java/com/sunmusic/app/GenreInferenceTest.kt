package com.sunmusic.app

import com.sunmusic.app.core.database.TrackDao
import com.sunmusic.app.core.metadata.GenreInferenceEngine
import com.sunmusic.app.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class GenreInferenceTest {

    // inferGenre never touches the DAO; a no-op proxy keeps the test free of Room
    private val engine = GenreInferenceEngine(
        Proxy.newProxyInstance(TrackDao::class.java.classLoader, arrayOf(TrackDao::class.java)) { _, _, _ -> null } as TrackDao
    )

    @Test
    fun albumPeerWinsOverArtistPeer() {
        val target = Track(id = "t", title = "Untagged", artist = "Band", album = "Record", genre = "")
        val catalog = listOf(
            Track(id = "a1", title = "Other Album Song", artist = "Band", album = "Other", genre = "Rock"),
            target,
            Track(id = "a2", title = "Same Album Song", artist = "Band", album = "Record", genre = "Shoegaze")
        )
        val result = engine.inferGenre(target, catalog)
        assertEquals("Shoegaze", result?.genre)
        assertEquals("Album Peer Heuristic", result?.source)
    }

    @Test
    fun artistPeerMatchesCaseInsensitively() {
        val target = Track(id = "t", title = "Untagged", artist = "BAND", album = "Solo", genre = "")
        val catalog = listOf(target, Track(id = "p", title = "Peer", artist = "band", album = "Other", genre = "Jazz"))
        val result = engine.inferGenre(target, catalog)
        assertEquals("Jazz", result?.genre)
        assertEquals("Artist Peer Heuristic", result?.source)
    }

    @Test
    fun trackIsNeverItsOwnPeer() {
        val tagged = Track(id = "self", title = "Lonely", artist = "Nobody", album = "Alone", genre = "Folk")
        val peer = Track(id = "peer", title = "Companion", artist = "Nobody", album = "Alone", genre = "Blues")
        assertEquals("Blues", engine.inferGenre(tagged, listOf(tagged, peer))?.genre)
        assertNull(engine.inferGenre(tagged, listOf(tagged)))
    }
}
