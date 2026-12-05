# Network, Sync & Lyrics Fixer

Implement all lyrics, metadata, network, credential store, sync, and download worker bug fixes & optimizations in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these files:
1. app/src/main/java/com/sunmusic/app/core/lyrics/EmbeddedLyricsExtractor.kt
2. app/src/main/java/com/sunmusic/app/core/lyrics/LyricsRepository.kt
3. app/src/main/java/com/sunmusic/app/core/metadata/GenreInferenceEngine.kt
4. app/src/main/java/com/sunmusic/app/core/network/AppleMusicBridge.kt
5. app/src/main/java/com/sunmusic/app/core/network/MediaServerClient.kt
6. app/src/main/java/com/sunmusic/app/core/network/SecureCredentialStore.kt
7. app/src/main/java/com/sunmusic/app/core/sync/MediaServerRepository.kt
8. app/src/main/java/com/sunmusic/app/core/sync/SunDownloadWorker.kt

Do NOT run ./gradlew (the parent agent will run builds and tests after parallel waves finish).

Shared API contracts being added in parallel by sibling agents (safe to call):
- `SunPlaybackService.updateBearerToken(token: String?, allowedOriginUrl: String? = null)`
- `TrackDao.updateTrackRelativePath(trackId: String, relativePath: String)`
- `TrackDao.upsert` / `upsertAll` and `PlaylistDao.upsertPlaylist` are now `@Upsert` (no cascade wipe!)
- `LibraryMetaDao.deleteCachedLyricsBySource(trackId: String, sourceName: String)`
- `SyncDao.deleteCatalogItem(serverId: String, songId: String)` and `SyncDao.clearAllSyncMirrors()`

Read every file in full before editing and implement ALL of the following fixes cleanly while keeping all existing unit tests (`EmbeddedLyricsExtractorTest`, `LyricsParserTest`, `GenreInferenceTest`, `MediaServerUrlTest`, `SyncParserTest`, `RemoteMetadataAndScaleTest`) passing:

### 1. `EmbeddedLyricsExtractor.kt`:
- Fix ALL signed 32-bit integer overflows in ID3v2 (`extSize`, `frameSize`), FLAC (`vendorLen`, comment `len`), and MP4 (`size`, unsigned 32-bit box sizes via `Long`) using subtraction bounds checks (`size > end - pos`). Wrap `extractFromBytes` / `extractFromInputStream` defensively so malformed files never throw unhandled index/OOM exceptions.
- In `extractFromFile(File)`, use `RandomAccessFile` to seek past large `mdat` atoms in MP4/M4A (so non-fast-start files with `moov` after `mdat` are found!) and past large FLAC `PICTURE` blocks before `VORBIS_COMMENT` without eagerly allocating 4–12 MB for every track.
- Handle ID3v2 tag-level & frame-level unsynchronisation (`0xFF 0x00` -> `0xFF`), skip compressed/encrypted ID3v2 frames, and advance past ID3v2.4 Grouping (1 byte) and Data Length Indicator (4 bytes) frame headers.
- Fix UTF-16LE `SYLT`/`USLT` frames where BOM (`0xFF 0xFE` / `0xFE 0xFF`) appears once at the start of the frame/descriptor rather than repeated per sync entry (track detected charset across entries).
- In `decodeSyltFrame`, check `contentType == 1 || contentType == 2` (lyrics/transcription), and split multi-line `\n` entries into separate timestamped LRC lines.
- Skip zero-length ID3v2 frames and FLAC comments (`continue` instead of `break`).
- Add `UNSYNCHRONISEDLYRICS` and `SYNCHRONISEDLYRICS` to recognized FLAC Vorbis comment keys.
- In `findMp4LyricsRecursive`, handle empty 8-byte `free`/`skip` boxes (`if (atomEnd == pos + headerLen) { pos = atomEnd; continue }`), probe `meta` for ISO FullBox vs QuickTime direct-child `meta`, and in `extractMp4DataAtomText` decode `data` type `2` as `StandardCharsets.UTF_16BE` (type `1` as UTF-8).

### 2. `LyricsRepository.kt`:
- **`EnhancedLrcParser`:**
  - Preserve leading text before the first `<...>` tag on A2 ELRC lines (`[00:12.00]Sunlight <00:12.40>across` -> emit `"Sunlight"` from `lineStartMs` to `12_400L`).
  - Parse multi-timestamp lines (`[00:12.00][01:05.50]Chorus`) into separate timed entries.
  - Honor `[offset:±ms]` header tag (apply offset to line & word timestamps, clamped `>= 0`).
  - Keep bracketed non-header plain lines (e.g., `[Verse 1]`) when parsing plain lyrics.
  - Handle trailing punctuation after closing `)` in backing vocals (`wordText.trimEnd(',', '.', '!', '?', ';', ':').endsWith(")")`).
  - Preserve original spacing between `<...>` word tags when building `plainText` so syllable/CJK ELRC doesn't get spurious spaces inserted, while keeping existing `LyricsParserTest` passing!
  - Handle duplicate timestamps (next strictly greater line start for `endMs`).
  - Derive `timing` accurately from actual parsed content (`"word"` if any line has word timing, `"line"` if synchronized lines exist, else `"plain"`). Accept 1..4+ fractional digits in timestamps.
- **`LyricsRepository`:**
  - Eliminate Room cache poisoning: ONLY store `contentHash = track.lyricsHash` when lyrics came from the Media Server; for local/embedded/LRCLIB fallbacks use a source-prefixed hash (`"local:..."`, `"embedded:..."`, `"lrclib:..."`), and when a `MEDIA_SERVER` track has a non-null `track.lyricsHash` while cache holds a non-server fallback, retry the server.
  - Add an in-memory negative-lookup TTL cache (e.g., `ConcurrentHashMap<String, Long>`, 10 min TTL) so instrumental tracks without lyrics don't hammer disk + `lrclib.net` on every replay.
  - In `fetchLrclibLyrics`: cap response read at 2 MB (prevent OOM), round `durationMs` (`(durationMs + 500L) / 1000L`), disconnect `HttpURLConnection` cleanly on coroutine cancellation (and rethrow `CancellationException`).
  - Validate canonical path containment for sidecar `.lrc` files and use `androidx.core.net.toUri()` to clear Lint `UseKtx`.

### 3. `GenreInferenceEngine.kt`:
- Replace naive `it in haystack` substring matching with precompiled `\b...\b` word-boundary regexes (so `"Vampire"` doesn't match `"amp"` -> Rock and `"Train"` doesn't match `"rain"` -> Ambient!).
- Guard `scanMissingGenres` with a `Mutex`, and skip tracks that already have `!it.suggestedGenre.isNullOrBlank()` or were already looked up recently for the same `lookupKey` (persisting `lookupKey`/`lookupAt` on misses too!).
- Escape Lucene special characters (`\`, `"`, `+`, `-`, `&&`, `||`, `!`, `(`, `)`, `{`, `}`, `[`, `]`, `^`, `~`, `*`, `?`, `:`, `/`) in the MusicBrainz query string.
- Rethrow `CancellationException` explicitly (never catch it inside `runCatching`), and replace `SystemClock.elapsedRealtime()` with `System.nanoTime() / 1_000_000L` (initialized to `Long.MIN_VALUE`) so JVM unit tests work cleanly.
- Fix `parseItunesGenreJson`: guard `isNull(...)`, guard `itemArtist.isNotEmpty()` / `itemTitle.isNotEmpty()`, require `bestScore >= 3`.
- Fix `parseMusicBrainzGenreJson`: guard `isNull(...)`, initialize `bestCount = 0` (reject `count <= 0`), check recording score if present, filter common non-genre tags (`"seen live"`, `"favorite"`, `"usa"`, `"uk"`), use `Locale.US` for capitalization.
- Cap `httpGetString` response size (2 MB) and trim `ownerArtist` in `PeerGenreIndex`.

### 4. `AppleMusicBridge.kt`:
- Add null-safe JSON string helper checking `!obj.isNull(key)` so JSON `null` never turns into literal `"null"`.
- Store actual 30s preview duration (`minOf(rawDurationMs, 30_000L)` when > 0, else `30_000L`) so seekbar and play qualification work properly.
- Validate `https://` scheme on `previewUrl` and `artworkUrl`.
- Bound HTTP stream reads (2 MB JSON, 15 MB artwork) and always wrap `conn.inputStream` in `.use { ... }`.
- Clamp search `limit` to `1..200`, rethrow `CancellationException`.
- In `addPreviewToLibrary`: preserve existing user fields (`favorite`, `favoritedAt`, `addedAt`, `genreOverride`, `languageOverride`, `eqGainsDb`) if `trackDao.getTrackById(id)` already exists!

### 5. `MediaServerClient.kt`:
- **Fix `downloadAudioFile`:**
  - Verify expected total size (`expectedSize > 0` or `conn.contentLengthLong` / `Content-Range` total) against final `.part` size before renaming to `destFile` so truncated TCP downloads are NEVER accepted as complete!
  - On HTTP 416 (`Range Not Satisfiable`), delete stale `.part` and retry once from byte 0.
  - Copy in chunks checking `currentCoroutineContext().ensureActive()` and rethrow `CancellationException` (never swallow in `runCatching`).
  - Pass `Accept: */*` (not `application/json`) and appropriate protocol auth headers (Sun Bearer / Jellyfin `X-Emby-Token` / Plex `X-Plex-Token`).
  - Use a per-destination lock (or `ConcurrentHashMap<String, Mutex>`) so concurrent downloads of the same track cannot corrupt `.part`.
- **Fix JSON `"null"` strings:** Add a safe `optCleanString(key)` checking `has(key) && !isNull(key)` and use it across `fetchSunCatalog`, `fetchSubsonicCatalog`, `fetchJellyfinCatalog`, `parsePlexCatalogJson`, etc.
- **Fix Subsonic favorites & Jellyfin testConnection:**
  - Match `entityType in setOf("favorites", "favorite", "track_favorite")` and parse JSON `favorite`/`is_favorite` boolean (instead of `payloadJson.contains("true")`).
  - Change Jellyfin `testConnection` to `/System/Info` (authenticated!).
- **Fix catalog pagination:**
  - Subsonic: loop `offset` in steps of 200 until `< 200` albums returned (capped safely).
  - Jellyfin: loop `StartIndex` in steps of 500 until `TotalRecordCount` reached or `< 500` items returned.
  - Plex: increment `start` by raw `metadataArr.length()` instead of `parsed.size`.
  - Sun Server: break loop if `!more || nextSince <= cursor`.
- **Fix URL encoding, Plex `?`/`&`, redirects & validator:**
  - Encode path segments with `%20` (not `+` from `URLEncoder`) — e.g., `URLEncoder.encode(id, "UTF-8").replace("+", "%20")`. (Keep `MediaServerUrlTest` passing!)
  - In Plex stream/cover URLs, append `?` or `&` depending on whether path already contains `?`.
  - Disable automatic cross-host redirects (`instanceFollowRedirects = false`) or handle same-origin redirects manually so auth headers never leak cross-host.
  - In `MediaServerUrlValidator`, validate `uri.port <= 65535` and recognize IPv6 loopback/ULA/link-local (`::1`, `fc/fd`, `fe80`) in `isLocalNetworkHost`.
- **Fix `pullSync` & `parseSyncPullJson`:**
  - Propagate HTTP 401/403/5xx errors instead of silently returning partial empty results.
  - Dispatch strictly on explicit `col` before structural heuristics; replace `col.contains("star")` with exact `"star" | "starred" | "stars"` match (so `"play_started"` isn't misclassified!).
  - Remove `"version"` from `observeSeq` so optimistic-lock timestamps don't poison sync cursors.
  - Check `deleted` / `deleted_at` BEFORE `favorite` in favorite parsing.
  - Support `+00` / `UTC` timestamp formats and deterministic fallback IDs; drain response streams in `postJson` and rethrow `CancellationException` in `pushOutboxItem`.

### 6. `SecureCredentialStore.kt`:
- Guard `saveSecret`, `readSecret`, and `clearSecret` with a `Mutex`.
- Defer `storeDir.mkdirs()` to `Dispatchers.IO` (not constructor on Main thread).
- Write atomically via `.tmp` file + `renameTo`.
- Recover from invalidated/corrupted Keystore keys in `saveSecret`: catch `KeyStoreException`/`UnrecoverableKeyException`/`InvalidKeyException`/`GeneralSecurityException`, delete `KEY_ALIAS`, regenerate key, and retry once.
- Hash slot filenames cleanly (SHA-256 hex) + bind slot via `cipher.updateAAD(slot.toByteArray(Charsets.UTF_8))`, while keeping a seamless fallback read for legacy unhashed/no-AAD `.enc` files so existing saved credentials continue working!
- Zero plaintext byte arrays in `finally`.

### 7. `MediaServerRepository.kt`:
- **CRITICAL Security:** Only call `SunPlaybackService.updateBearerToken(secret, config.serverUrl)` when `config.protocol == MediaServerProtocol.SUN_SERVER`; for Subsonic/Jellyfin/Plex or disconnect, call `SunPlaybackService.updateBearerToken(null, null)` so passwords/tokens NEVER leak globally!
- **CRITICAL Concurrency:** Guard `refreshCatalog` with `catalogMutex` and `syncAllUserState` with `syncMutex` (releasing `catalogMutex` before calling `syncAllUserState` so there is never a deadlock!).
- **Fix `refreshCatalog`:**
  - Preserve `existingTrack?.favoritedAt`.
  - Deduplicate `fetchResult.tracks` by `songId` (last event wins); on tombstone `deleted == true`, delete from `tracks`, `server_catalog_items` (`syncDao.deleteCatalogItem`), and remove any downloaded local audio file on disk. On full-snapshot protocols (Subsonic/Jellyfin/Plex), prune local server tracks absent from the full catalog snapshot.
  - Only delete cached lyrics where `sourceName == "Lyrics from your media server"` (`metaDao.deleteCachedLyricsBySource`), NOT LRCLIB/embedded lyrics!
  - Preload existing `tracks` and `server_catalog_items` into maps (eliminating 15,000 N+1 Room queries); cache failed artwork fetches using a sentinel `""` so missing covers aren't re-requested per track; key album artwork cache by `coverArtId` (not `"Unknown Album"`).
- **Fix `downloadTrackForOffline`:**
  - Use `trackDao.updateTrackRelativePath(track.id, relativePath)` instead of `trackDao.upsert(staleTrack)` (eliminating both overwrite of concurrent user edits AND cascade deletion!).
  - Restrict sanitized file extension strictly to `[a-z0-9]{2,5}` (default `"flac"`).
- **Fix `disconnectServer`:**
  - Cancel `SYNC_WORK_NAME` & `SunDownloadWorker.WORK_NAME`, delete `Music/Server/${current.serverId}` when clearing catalog, clear `sync_mirrors` and `sync_outbox`.
- **Fix `startBulkDownload`:**
  - Offload file existence checks and IDs file writing to `Dispatchers.IO` (don't block Main thread!), include `TrackSource.PLEX`, and write to a unique per-request filename `pending_download_ids_${UUID.randomUUID()}.txt`.
- **Fix `syncAllUserState` & `SunSyncWorker`:**
  - Respect `config.syncEnabled` for automatic/background syncs (still allowing explicit user `Sync Now` when requested or checking appropriately).
  - Do NOT increment outbox `retryCount` or prune outbox items on transient network/offline/401 errors — stop pushing on network error and retry later so offline users NEVER lose plays/favorites/playlists!
  - On `fullReset`: abort destructive local clearing if outbox push had failures, protect tracks with pending outbox entries, and clear local favorites even when `remote.favorites` is empty (including `TrackSource.PLEX`).
  - Apply incremental playlist adds/removes in exact chronological order (a single ordered list of ops instead of all adds then all removes).
  - Replace `O(N × M)` play dedup scan with a `HashMap<String, MutableList<ListenSessionEntity>>` grouped by `trackId`.
  - Use `ExistingWorkPolicy.APPEND_OR_REPLACE` in `scheduleBackgroundSync` and return `Result.retry()` in `SunSyncWorker` when pull fails transiently.
  - Remove dead `downloadScope` / `activeBulkDownloadJob` fields.

### 8. `SunDownloadWorker.kt`:
- **CRITICAL Retry Bug:** Do NOT delete `idsFile` and do NOT post the `"downloads complete"` notification when returning `Result.retry()`! Only delete the file and notify completion on final completion (`Result.success()`).
- Rethrow `CancellationException` on `setForeground(...)` instead of catching inside `runCatching`.
- Update foreground progress notifications via `NotificationManager.notify(NOTIFICATION_ID, ...)` after the initial `setForeground(...)` to avoid FGS binder churn.
- Guard `repo.updateDownloadProgress(...)` with an active download work-ID check (add `activeDownloadWorkId` / `updateDownloadProgressIfOwner` on `MediaServerRepository`) so a cancelled worker replaced via `ExistingWorkPolicy.REPLACE` never overwrites the newly started download's progress!

Reply with a concise summary of all edits made.