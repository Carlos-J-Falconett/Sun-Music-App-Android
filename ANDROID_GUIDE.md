# Connecting an Android App to the Media Server

This guide covers connecting an Android app (Kotlin) to Carlos's personal media server: networking over Tailscale, secure token storage, syncing music and lyrics, streaming with Media3/ExoPlayer, and syncing favorites, playlists, and listening history.

---

## 1. Prerequisites & Android Setup

### Tailscale on Android
The server is published over HTTPS via `tailscale serve` at:

```
https://desktop-rft81k7.tail52dd24.ts.net
```

- Install the **Tailscale** app on the Android device and sign into the same tailnet.
- Keep the Tailscale VPN connected when syncing or streaming (you can enable **Always-on VPN** in Android's VPN settings if desired).
- Because `tailscale serve` terminates real HTTPS with a trusted certificate, **no `network_security_config.xml` cleartext exceptions** are needed.

### Permissions (`AndroidManifest.xml`)
```xml
<uses-permission android:name="android.permission.INTERNET" />
```
If you sync large libraries in the background, `WorkManager` handles scheduling and retries cleanly without needing a custom foreground service for short syncs (use a `ForegroundInfo` data-sync notification for long first-time downloads).

---

## 2. Authentication & Storing the Token

Every endpoint except `GET /api/health` requires the device token in the `Authorization` header:

```
Authorization: Bearer <token>
```

### Where to store the token
- **Never** hardcode the token in Kotlin source, `BuildConfig`, `local.properties` compiled into the APK, `strings.xml`, or Git.
- Provide a **Settings → Server** screen where the user pastes the token once (and can edit the Server URL, defaulting to `https://desktop-rft81k7.tail52dd24.ts.net`).
- Store the token in **Android Keystore-backed encrypted storage** (e.g., `EncryptedSharedPreferences` or DataStore encrypted with an Android Keystore `AES/GCM/NoPadding` key). Normal DataStore / `SharedPreferences` is fine for the server URL, quality preference, and sync cursors.
- Trim whitespace and disable autocorrect/autocapitalization on the token input field:

```kotlin
OutlinedTextField(
    value = tokenInput,
    onValueChange = { tokenInput = it },
    label = { Text("Server token") },
    singleLine = true,
    keyboardOptions = KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Ascii,
    ),
    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
)
// On save:
val cleanToken = tokenInput.trim()
```

---

## 3. Libraries & Music Quality

The server exposes two music libraries with identical folder layouts (`Artist/Album/NN Title.ext`) and shared `song_id`s:

| Library | Format | Notes |
|---|---|---|
| `lowres` | 320 kbps CBR MP3 (44.1 / 48 kHz) | Best default for phones; includes all tags and cover art |
| `hires` | Original FLAC (up to 24-bit / 192 kHz) | Larger files; same `song_id` as `lowres` |

- Add a **Download quality** setting (`lowres` default, or `hires`).
- Save downloaded audio files to `<appMusicRoot>/<rel_path>` (for example inside `context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)` or internal `filesDir/music`).
- Save lyrics alongside each track or in your app database keyed by `song_id`, tracking `meta.lyrics_hash` so you only re-fetch `/api/items/{id}/lyrics` when the hash changes.

---

## 4. Drop-in Kotlin Client (OkHttp + kotlinx.serialization)

### Dependencies (`build.gradle.kts`)
```kotlin
implementation("com.squareup.okhttp3:okhttp:4.12.0")
implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
```

### Data Models & Client (`MediaServerClient.kt`)
```kotlin
package com.example.music.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

@Serializable
data class ServerItem(
    val id: String,
    val key: String,
    val library: String,
    @SerialName("rel_path") val relPath: String,
    val kind: String,
    val size: Long,
    val mtime: Double,
    val deleted: Boolean,
    val seq: Long,
    @SerialName("song_id") val songId: String? = null,
    val meta: ItemMeta = ItemMeta(),
)

@Serializable
data class ItemMeta(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("album_artist") val albumArtist: String? = null,
    @SerialName("track_no") val trackNo: Int? = null,
    @SerialName("disc_no") val discNo: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val language: String? = null,
    val duration: Double? = null,
    val codec: String? = null,
    @SerialName("sample_rate") val sampleRate: Double? = null,
    @SerialName("bit_depth") val bitDepth: Int? = null,
    val bitrate: Int? = null,
    @SerialName("has_lyrics") val hasLyrics: Boolean? = null,
    @SerialName("lyrics_hash") val lyricsHash: String? = null,
)

@Serializable
data class ItemsPage(
    val items: List<ServerItem>,
    @SerialName("next_since") val nextSince: Long,
    val more: Boolean,
)

class MediaServerClient(
    baseUrl: String,
    private val token: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    private val base = baseUrl.trimEnd("/")
    private val json = Json { ignoreUnknownKeys = true }

    private fun request(path: String, query: Map<String, String> = emptyMap()): Request.Builder {
        val urlBuilder = "$base/$path".toHttpUrl().newBuilder()
        query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        return Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", "Bearer $token")
    }

    suspend fun health(): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/api/health").build()
        http.newCall(req).execute().use { it.isSuccessful }
    }

    suspend fun items(library: String, since: Long, limit: Int = 500): ItemsPage =
        withContext(Dispatchers.IO) {
            val req = request(
                "api/items",
                mapOf("library" to library, "since" to since.toString(), "limit" to limit.toString()),
            ).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} fetching items")
                json.decodeFromString(resp.body!!.string())
            }
        }

    /** Returns enhanced LRC text, or null if the song has no lyrics (404). */
    suspend fun lyrics(itemId: String): String? = withContext(Dispatchers.IO) {
        val req = request("api/items/$itemId/lyrics").build()
        http.newCall(req).execute().use { resp ->
            when (resp.code) {
                200 -> resp.body?.string()
                404 -> null
                else -> throw IOException("HTTP ${resp.code} fetching lyrics")
            }
        }
    }

    /** Resumable download into `destination` using a `.part` temp file and HTTP Range. */
    suspend fun download(item: ServerItem, destination: File) = withContext(Dispatchers.IO) {
        destination.parentFile?.mkdirs()
        val part = File(destination.parentFile, "${destination.name}.part")
        var have = if (part.exists()) part.length() else 0L
        if (have > item.size) {
            part.delete()
            have = 0L
        }

        if (have < item.size) {
            val builder = request("api/items/${item.id}/file")
            if (have > 0L) builder.header("Range", "bytes=$have-")
            http.newCall(builder.build()).execute().use { resp ->
                if (resp.code != 200 && resp.code != 206) {
                    throw IOException("HTTP ${resp.code} downloading ${item.relPath}")
                }
                val append = resp.code == 206
                FileOutputStream(part, append).use { out ->
                    resp.body!!.byteStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
            }
        }

        if (part.length() != item.size) {
            throw IOException("Incomplete download for ${item.relPath}: ${part.length()} / ${item.size}")
        }
        if (destination.exists()) destination.delete()
        if (!part.renameTo(destination)) {
            part.copyTo(destination, overwrite = true)
            part.delete()
        }
    }

    /** Syncs one library from `since` cursor and returns the new cursor. */
    suspend fun syncLibrary(
        library: String,
        musicRoot: File,
        initialCursor: Long,
        onCursorAdvance: suspend (Long) -> Unit,
        onItemDownloaded: suspend (ServerItem, File) -> Unit,
        onLyricsUpdated: suspend (ServerItem, String?) -> Unit = { _, _ -> },
        savedLyricsHash: suspend (ServerItem) -> String? = { null },
    ): Long {
        var cursor = initialCursor
        while (true) {
            val page = items(library, since = cursor)
            for (item in page.items) {
                val local = File(musicRoot, item.relPath)
                if (item.deleted) continue
                if (!local.exists() || local.length() != item.size) {
                    download(item, local)
                    onItemDownloaded(item, local)
                }
                if (item.kind == "audio") {
                    val serverHash = item.meta.lyricsHash
                    if (serverHash != savedLyricsHash(item)) {
                        val text = if (item.meta.hasLyrics == true) lyrics(item.id) else null
                        onLyricsUpdated(item, text)
                    }
                }
            }
            cursor = page.nextSince
            onCursorAdvance(cursor)
            if (!page.more) break
        }
        return cursor
    }
}
```

---

## 5. Streaming Directly with Media3 / ExoPlayer

If you want to stream tracks without downloading them first, pass the `Authorization` header through `DefaultHttpDataSource.Factory`:

```kotlin
val dataSourceFactory = DefaultHttpDataSource.Factory()
    .setDefaultRequestProperties(mapOf("Authorization" to "Bearer $token"))

val player = ExoPlayer.Builder(context)
    .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
    .build()

val mediaItem = MediaItem.fromUri("$baseUrl/api/items/${item.id}/file")
player.setMediaItem(mediaItem)
player.prepare()
player.play()
```

Because `/api/items/{id}/file` supports HTTP `Range` requests, seeking works out of the box in ExoPlayer.

For cover art with **Coil**, attach an OkHttp interceptor that injects `Authorization: Bearer <token>` on requests to your server host, then load `"$baseUrl/api/items/${item.id}/cover"`.

---

## 6. Syncing Favorites, Playlists & Plays

Use the shared sync protocol documented in `docs/SYNC_SPEC.md`:

- **Push local changes:** `POST /api/sync/push` (or `/api/sync/{collection}/push` for `favorites`, `playlists`, `plays`)
- **Pull remote changes:** `GET /api/sync/pull?since=<cursor>&limit=1000`
- **Song identity:** Match tracks across devices and quality tiers using `song_id` (16 lowercase hex chars, provided on every audio item from `/api/items`).
- **Offline queue:** Store pending mutations locally (e.g., in Room) and flush them with `WorkManager` (`NetworkType.CONNECTED`) whenever the device can reach the server.

---

## 7. Quick Verification & Troubleshooting

Test connectivity from your phone's browser or Termux while Tailscale is connected:

```bash
curl https://desktop-rft81k7.tail52dd24.ts.net/api/health
curl -H "Authorization: Bearer <token>" https://desktop-rft81k7.tail52dd24.ts.net/api/libraries
```

| Symptom | Cause / Fix |
|---|---|
| Host unreachable / timeout | Tailscale VPN is off on Android or on the Windows PC. |
| `502 Bad Gateway` | Tailscale is connected, but the Media Server isn't running on the PC (open the **Media Server** shortcut). |
| `401 Unauthorized` | Missing `Bearer ` prefix, extra whitespace/newline, or wrong token. Check **Tray → View logs** on the PC for the exact reason. |
| New songs don't appear | The server rescans every 30 min; call `POST /api/admin/rescan` or click **Rescan libraries** in the PC tray. |
