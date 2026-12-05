package com.sunmusic.app

import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.model.isOnDevice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackOnDeviceTest {
    private fun t(source: TrackSource, path: String = "") = Track(title = "Song", artist = "A", album = "B", source = source, relativePath = path)

    @Test
    fun localSongsAreAlwaysOnDevice() {
        assertTrue(t(TrackSource.LOCAL_IMPORT).isOnDevice)
        assertTrue(t(TrackSource.LINKED_FOLDER).isOnDevice)
        assertTrue(t(TrackSource.DEMO).isOnDevice)
    }

    @Test
    fun serverSongsCountOnlyOnceDownloaded() {
        assertFalse(t(TrackSource.MEDIA_SERVER).isOnDevice)
        assertTrue(t(TrackSource.MEDIA_SERVER, "Server/lossless/a.flac").isOnDevice)
        assertFalse(t(TrackSource.PLEX).isOnDevice)
        assertTrue(t(TrackSource.PLEX, "Server/a.mp3").isOnDevice)
        assertFalse(t(TrackSource.APPLE_MUSIC).isOnDevice)
    }
}
