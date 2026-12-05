package com.sunmusic.app

import com.sunmusic.app.core.network.MediaServerUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaServerUrlTest {

    @Test
    fun canonicalizesHttpsAndEnforcesTlsForRemoteHosts() {
        val ok = MediaServerUrlValidator.canonicalize("music.example.com/", allowLocalNetworkHttp = true)
        assertTrue(ok.isSuccess)
        assertEquals("https://music.example.com", ok.getOrNull())

        val remoteHttp = MediaServerUrlValidator.canonicalize("http://music.example.com", allowLocalNetworkHttp = true)
        assertTrue(remoteHttp.isFailure)
    }

    @Test
    fun allowsLocalNetworkHttpOnlyWhenOptedIn() {
        val lanAllowed = MediaServerUrlValidator.canonicalize("http://192.168.1.42:4533/", allowLocalNetworkHttp = true)
        assertTrue(lanAllowed.isSuccess)
        assertEquals("http://192.168.1.42:4533", lanAllowed.getOrNull())

        val lanBlocked = MediaServerUrlValidator.canonicalize("http://192.168.1.42:4533", allowLocalNetworkHttp = false)
        assertTrue(lanBlocked.isFailure)

        val localhostAllowed = MediaServerUrlValidator.canonicalize("http://localhost:8080", allowLocalNetworkHttp = true)
        assertTrue(localhostAllowed.isSuccess)
    }

    @Test
    fun buildsSunServerItemStreamUrlWithoutQueryTokenLeak() {
        val client = com.sunmusic.app.core.network.MediaServerClient()
        val cfg = com.sunmusic.app.core.network.MediaServerConfig(
            serverUrl = "https://music.example.com/",
            protocol = com.sunmusic.app.core.network.MediaServerProtocol.SUN_SERVER
        )
        val url = client.buildStreamUrl(cfg, "secret-token-123", "item-42")
        assertEquals("https://music.example.com/api/items/item-42/file", url)
    }
}
