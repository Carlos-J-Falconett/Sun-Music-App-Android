# Core Data & Library Fixer

Implement all core data, database, file, importer, library, preferences, and stats bug fixes & optimizations in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these files:
1. app/src/main/java/com/sunmusic/app/core/database/Entities.kt
2. app/src/main/java/com/sunmusic/app/core/database/Daos.kt
3. app/src/main/java/com/sunmusic/app/core/database/SunDatabase.kt
4. app/src/main/java/com/sunmusic/app/core/model/Models.kt
5. app/src/main/java/com/sunmusic/app/core/model/ArtistCredits.kt
6. app/src/main/java/com/sunmusic/app/core/files/ArtworkCache.kt
7. app/src/main/java/com/sunmusic/app/core/files/DemoLibraryGenerator.kt
8. app/src/main/java/com/sunmusic/app/core/files/LibraryImporter.kt
9. app/src/main/java/com/sunmusic/app/core/files/SunLocalImportWorker.kt
10. app/src/main/java/com/sunmusic/app/core/library/LibraryRepository.kt
11. app/src/main/java/com/sunmusic/app/core/preferences/SettingsRepository.kt
12. app/src/main/java/com/sunmusic/app/core/stats/StatsCalculator.kt

Do NOT run ./gradlew (the parent agent will run builds and tests after parallel waves finish).

Read each file carefully before editing and implement ALL of the following fixes cleanly:

### A. Database (`Entities.kt`, `Daos.kt`, `SunDatabase.kt`):
1. **CRITICAL — Eliminate `ON DELETE CASCADE` playlist-wiping bug:**
   - Replace `@Insert(onConflict = OnConflictStrategy.REPLACE)` with `@Upsert` (`androidx.room.Upsert`) on `TrackDao.upsert`, `TrackDao.upsertAll`, and `PlaylistDao.upsertPlaylist`.
2. **Add missing DB indices + Room v4 migration (`SunDatabase.kt` & `Entities.kt`):**
   - Add indices on `TrackEntity`: `contentUri`, `sourceRef`, `songId`, `source`, `addedAt` (keep existing indices on `relativePath`, `artist`, `album`, `favorite`).
   - Add index on `SyncOutboxEntity`: `(retryCount, createdAt)`.
   - Add index on `PlaybackIssueEntity`: `timestamp`.
   - Bump `SunDatabase` version to `4`, add `MIGRATION_3_4` creating those exact Room-named indices (`CREATE INDEX IF NOT EXISTS ...`), and include `MIGRATION_3_4` in `.addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)`. Keep `MIGRATION_1_2` and `MIGRATION_2_3` unchanged!
   - Double-check index names follow Room's exact naming convention: `index_<tableName>_<col1>[_<col2>]`.
3. **Add targeted / batched / atomic DAO methods (keeping all existing method signatures intact):**
   - `TrackDao`:
     - `@Query("UPDATE tracks SET relativePath = :relativePath WHERE id = :trackId") suspend fun updateTrackRelativePath(trackId: String, relativePath: String)`
     - `@Query("SELECT COUNT(*) FROM tracks") suspend fun getTrackCount(): Int`
     - `@Query("DELETE FROM tracks WHERE id IN (:ids)") suspend fun deleteByIds(ids: List<String>)`
     - `@Query("SELECT COUNT(*) FROM tracks WHERE relativePath = :relativePath") suspend fun countTracksByRelativePath(relativePath: String): Int`
     - `@Query("SELECT relativePath FROM tracks WHERE relativePath != ''") suspend fun getAllRelativePaths(): List<String>`
     - `@Query("SELECT contentUri FROM tracks WHERE sourceRef = :folderId AND contentUri IS NOT NULL") suspend fun getContentUrisForSourceRef(folderId: String): List<String>`
     - Atomic `@Transaction suspend fun toggleFavoriteAtomic(trackId: String, nowMs: Long): Boolean?` (reads current track, toggles `favorite` & `favoritedAt`, returns new boolean or null if missing).
     - Add `albumArtist: String?` update support in `updateMetadataOverrides` (add overload or update `updateMetadataOverridesWithAlbumArtist` while preserving existing `updateMetadataOverrides`).
   - `PlaylistDao`:
     - `@Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertPlaylistTracks(entries: List<PlaylistTrackEntity>)`
     - Use batched `insertPlaylistTracks` in `addTracksToPlaylist` and `reorderPlaylistTracks`.
     - `@Query("SELECT COALESCE(NULLIF(t.songId, ''), pt.trackId) FROM playlist_tracks pt LEFT JOIN tracks t ON t.id = pt.trackId WHERE pt.playlistId = :playlistId ORDER BY pt.position ASC") suspend fun getPlaylistSongIds(playlistId: String): List<String>`
     - `@Transaction suspend fun moveTrackInPlaylistAtomic(playlistId: String, fromIndex: Int, toIndex: Int, nowMs: Long): Boolean` (reads playlist tracks, moves inside transaction, re-inserts with sequential positions, touches playlist).
     - `@Transaction suspend fun removeTrackAndTouch(playlistId: String, trackId: String, updatedAt: Long)`
   - `LibraryMetaDao`:
     - Make `deleteArtistImage` and `deleteArtistGroupLink` case-insensitive (`WHERE LOWER(TRIM(artistName)) = LOWER(TRIM(:artistName))` and `WHERE LOWER(TRIM(groupName)) = LOWER(TRIM(:groupName)) AND LOWER(TRIM(memberName)) = LOWER(TRIM(:memberName))`). Also delete any prior case-variant row in `upsertArtistImage` via `@Transaction` or keep clean.
     - Add `clearArtistGroupLinks()`, `clearArtistImages()`, `@Query("DELETE FROM lyrics_cache WHERE trackId = :trackId AND sourceName = :sourceName") suspend fun deleteCachedLyricsBySource(trackId: String, sourceName: String)`.
     - Add `@Transaction suspend fun insertPlaybackIssueAndPrune(issue: PlaybackIssueEntity)` (inserts and prunes rows beyond latest 200 by timestamp).
   - `SyncDao`:
     - Add `clearServerCatalogItems()`, `clearAllSyncMirrors()`, `@Query("DELETE FROM server_catalog_items WHERE serverId = :serverId AND songId = :songId") suspend fun deleteCatalogItem(serverId: String, songId: String)`, `@Query("UPDATE server_catalog_items SET downloadedRelativePath = NULL WHERE downloadedRelativePath = :relativePath") suspend fun clearDownloadedPathByRelativePath(relativePath: String)`.

### B. Models (`Models.kt`, `ArtistCredits.kt`):
1. `Models.kt`:
   - Hoist `LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "AIFF", "AIF", "PCM", "DSD", "DSF", "DFF", "APE", "WV")` to `Track.Companion`.
   - Fix `technicalBadge`: show bitrate when `(bitDepth == null || bitDepth <= 0) && bitRateKbps != null && bitRateKbps > 0`.
   - Cache `ownerArtist` fast-path (if `!albumArtist.isNullOrBlank()` return `albumArtist.trim()`; otherwise compute).
2. `ArtistCredits.kt`:
   - Hoist `Regex("\\s+")` to companion/object constant.
   - Fix `abs(Int.MIN_VALUE)` bug in `catalogCode` using `(hash and 0x7fffffff) % 890` (make sure existing `EffectiveMetadataTest` assertions `AV-260` and `KS-170` STILL PASS — note `(hash and 0x7fffffff)` equals `abs(hash)` for positive hashes, while for negative hashes `abs(-x)` differs from `(-x and 0x7fffffff)`! So preserve exact output for normal hashes: `val positive = if (hash == Int.MIN_VALUE) 0 else abs(hash)` or `(hash.toLong().let { kotlin.math.abs(it) } % 890L).toInt()`!). Verify `AV-260` and `KS-170` remain identical!
   - Fix `sortKey`: `lower.removePrefix(article).trimStart()`.
   - Preserve existing `parseCredits` behavior tested in `EffectiveMetadataTest` (`"Aurora Vale feat. Kenji Sato & Mira Santos"`, `"Dance with the Dead"`, `"Brand X"`), while avoiding double spaces when stripping `(feat. ...)` parentheses and preserving non-feat comma artists like `"Tyler, The Creator"` and `"Earth, Wind & Fire"` (only split on commas inside a featuring clause or when not matching known/single-title comma patterns, or split on `feat./ft./featuring/&/;/,` only carefully — e.g., keep `"Tyler, The Creator"` intact when `"The "` follows comma, and only strip parentheses around feat clauses!).

### C. `ArtworkCache.kt`:
1. Add `fun peekArtworkAccent(key: String?): Color? = key?.let { accentCache.get(it) }`.
2. Defer `cacheDir.mkdirs()` off constructor (ensure `cacheDir.mkdirs()` before disk write in `saveArtworkBytes`).
3. Atomic disk writes in `saveArtworkBytes`: write to `${key}.${UUID.randomUUID()}.tmp`, check `compress(...) == true`, rename to `$key.jpg`, delete temp file on any failure/exception. Validate `key` format (`^[0-9a-f]{16,64}$`).
4. Apply EXIF orientation (`android.media.ExifInterface(ByteArrayInputStream(bytes))`) in `saveArtworkBytes` before re-encoding JPEG so user-picked portrait artist photos aren't saved sideways!
5. Fix `decodeBoundedBitmap`: sample down while `outWidth / sampleSize > maxDimension || outHeight / sampleSize > maxDimension` (not `maxDimension * 2`), and scale down if still `> maxDimension`.
6. Fix `LruCache.sizeOf`: `(value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)`.
7. Decode directly from file path (`BitmapFactory.decodeFile(file.absolutePath, opts)`) in `loadArtwork()`, deduplicate concurrent in-flight loads per key (using `ConcurrentHashMap<String, Deferred<ImageBitmap?>>` or similar) and add an `AtomicLong` generation counter so `clearAll()` invalidates in-flight loads from repopulating caches!
8. Fix `abs(Int.MIN_VALUE)` in `paletteForSeed` using `(seed.hashCode().toLong().let { kotlin.math.abs(it) } % PALETTES.size).toInt()`.
9. Use `bitmap.getPixel(x, y)` cleanly (or KTX `androidx.core.graphics.get` to satisfy Lint `UseKtx`).

### D. `SettingsRepository.kt`:
1. Add `ReplaceFileCorruptionHandler { emptyPreferences() }` to `PreferenceDataStoreFactory.create`, plus `.catch { if (it is IOException) emit(emptyPreferences()) else throw it }` on all `dataStore.data` flows.
2. Add `.distinctUntilChanged()` to `mediaServerConfigFlow`, `settingsFlow`, `shelfBrowseModeFlow`, `shelfSortOrderFlow`.
3. Move playback queue snapshot persistence (`QUEUE_TRACK_IDS`, `QUEUE_UNSHUFFLED_TRACK_IDS`, `QUEUE_INDEX`, `QUEUE_POSITION_MS`, `QUEUE_SHUFFLE`, `QUEUE_REPEAT`, `QUEUE_SOURCE_LABEL`) into a separate DataStore file (`sun_playback_state.preferences_pb`) so 10-second playback checkpoints NEVER trigger `settingsFlow`!
   - Keep `savePlaybackSnapshot(...)` and `loadPlaybackSnapshot()` signatures 100% compatible.
   - In `loadPlaybackSnapshot()`, if the new playback DataStore is empty, fall back to reading legacy keys from `sun_settings.preferences_pb` once.
   - Serialize track ID lists using `org.json.JSONArray` (with fallback parsing for legacy `"|"` strings), clamp `positionMs >= 0L`.
   - Add `suspend fun savePlaybackPositionOnly(positionMs: Long)` (updates ONLY `QUEUE_POSITION_MS` without re-serializing thousands of track IDs!) and `suspend fun clearPlaybackSnapshot()`.

### E. `DemoLibraryGenerator.kt`:
1. Guard `populateDemoLibrary()` with a `Mutex`.
2. Verify exact expected WAV byte size (`44L + 22050L * spec.durationSec * 2L`), write to `.tmp` then atomically rename to target file, call `currentCoroutineContext().ensureActive()` in the synthesis loop.
3. On refresh, preserve existing user edits (`favorite`, `favoritedAt`, `genreOverride`, `languageOverride`, `autoGenre`, `eqGainsDb`, `genreSuggestionSource`, `suggestedGenre`) for any existing demo track IDs.

### F. `LibraryImporter.kt` & `SunLocalImportWorker.kt`:
1. **CRITICAL — Prevent catastrophic track wipe in `scanLinkedFolder()`:**
   - Verify `treeUri` is present in `context.contentResolver.persistedUriPermissions` with `isReadPermission`.
   - Verify `root != null && root.exists() && root.canRead()`.
   - Track `var hadListingError = false` during `walk()`; if `listFiles()` fails or root isn't readable, abort without pruning ANY tracks!
2. **Eliminate `O(N²)` queries, filename overwrites, and partial file leaks:**
   - Guard `scanLinkedFolder` and `importFolderCopy` with a `Mutex`.
   - Preload existing `relativePath`s into a `MutableSet<String>` in `importAudioDocuments` and `importFolderCopy`; disambiguate filename collisions in `importAudioDocuments` (append `_2`, `_3`, ... so distinct tracks sharing a filename don't overwrite or skip each other); delete `destFile` if `copyUriToFile` fails or throws `CancellationException`; call `currentCoroutineContext().ensureActive()` in `walk()` and `copyUriToFile()`.
   - Preload existing `contentUri`s for the linked folder upfront in `scanLinkedFolder`; batch delete pruned tracks via `trackDao.deleteByIds(chunk)` (chunked by 500).
   - Preserve existing `LinkedFolderEntity.addedAt` on rescan, and count folder tracks accurately.
3. **Persist & release SAF URI permissions:**
   - In `enqueueFolderCopy`, call `takePersistableUriPermission` before enqueueing; in `SunLocalImportWorker` release it upon completion ONLY if not in `linked_folders`.
   - In `unlinkFolder`, fetch `LinkedFolderEntity` first, release persisted read permission, delete folder & tracks, and cancel periodic rescan if no linked folders remain.
4. **Fix `SunLocalImportWorker` races:**
   - Track active work `UUID` in `LibraryImporter` (or check ownership before updating `_importProgress`) so a cancelled worker replaced via `ExistingWorkPolicy.REPLACE` cannot overwrite the new worker's progress with `"Folder import cancelled."`.
   - Reset `isRunning = false` on early `Result.failure()`.
   - Rethrow `CancellationException` explicitly (never swallow it in `runCatching`).
   - Use `NotificationManager.notify(NOTIFICATION_ID, notification)` for periodic progress updates after the initial `setForeground(...)`.
5. **Fix `extractFolderArtworkKey`, `sanitizeSegment`, `walk()`, `detectLanguageHeuristic`, `.mp4` audio check, `UseKtx`:**
   - Cap image stream read to 15 MB before loading into `ByteArray` in `extractFolderArtworkKey`, and compute `folderArtKey` **lazily** (only when an audio file in that directory actually needs fallback artwork!).
   - Reject/replace `"."` and `".."` in `sanitizeSegment`, hoist regex constant, verify canonical path stays under `musicRootDir`, add recursion depth limit (max 20) + visited URI set in `walk()`.
   - Reject video-only `.mp4` (`METADATA_KEY_HAS_AUDIO != "yes"` or `durationMs <= 0L`), validate `year in 1900..2100`, `trackNumber > 0`.
   - Fix `detectLanguageHeuristic`: lowercase `sample`, check French-specific diacritics before Spanish, separate Hiragana/Katakana (Japanese) from Hanzi-only (Chinese), return `null` when unknown instead of blind `"English"`.
   - Use `androidx.core.net.toUri()` (`str.toUri()`) to clear Android Lint `UseKtx` warnings.

### G. `LibraryRepository.kt` & `StatsCalculator.kt`:
1. **`LibraryRepository.kt`:**
   - **CRITICAL Performance:** Replace `O(A × N)` regex scan in `buildArtists()` with a single-pass `O(N)` pre-index `featuredByNorm` using `ArtistCredits.parseCredits(track.artist)` (also fixing compilation-album primary artist visibility!).
   - Decouple `playlistsFlow` from the track/artist/album/genre/duplicate graph computation (`combine` track-derived state with `playlistsFlow` separately so playlist edits don't rebuild the entire artist/album graph!).
   - Use `playlistDao.getPlaylistSongIds(playlistId)` in `enqueuePlaylistSnapshot()` instead of `trackDao.getAllTracks()`.
   - Use `playlistDao.moveTrackInPlaylistAtomic(...)`, `playlistDao.removeTrackAndTouch(...)`, and `trackDao.toggleFavoriteAtomic(...)`.
   - Fix `resetEntireLibrary()`: clear `sync_mirrors`, `server_catalog_items`, `artist_group_links`, `artist_images` alongside all other tables inside `database.withTransaction` (or sequential inside `runInTransaction`), clear persisted playback snapshot via `settingsRepository.clearPlaybackSnapshot()`, cancel WorkManager jobs (`SunLocalImportWorker.WORK_NAME`, `SunLocalImportWorker.RESCAN_WORK_NAME`, `SunDownloadWorker.WORK_NAME`), then wipe `artworkCache` & `Music/`. (Note: if `LibraryRepository` doesn't have `settingsRepository` or `context` injected yet, inspect its constructor and `SunApplication.kt` — remember Agent 1C owns `SunApplication.kt`, so keep `LibraryRepository`'s existing constructor compatible by adding optional default params `private val settingsRepository: SettingsRepository? = null` or clear via `context` if `context` is already a constructor param! Read `LibraryRepository.kt` first to see its exact constructor!)
   - Fix `deleteTrack(trackId)`: fetch track before deleting, delete `lyrics_cache`, if local/downloaded copy and `trackDao.countTracksByRelativePath(rel) == 0` delete the file on `Dispatchers.IO` and call `syncDao.clearDownloadedPathByRelativePath(rel)`.
   - Fix `updateTrackMetadata()`: update `albumArtist` when it previously matched old `artist`, and write `JSONObject.NULL` for cleared `genreOverride` / `languageOverride`.
   - Group genres & languages case-insensitively (trim + lowercase key, keeping cleanest display label).
   - Match `albumArtist` in `search()`. Trim `fingerprint` in `duplicates`. Rethrow `CancellationException` in `enqueueOutbox`.
2. **`StatsCalculator.kt`:**
   - Filter `it.startedAt in cutoffMillis..nowMillis` (excluding future sessions), clamp `durationHeardMs.coerceAtLeast(0L)`.
   - Unify qualified-play / active-day predicate between streak and heatmap.
   - Group artists, genres, and tracks case-insensitively (`.trim().lowercase()`).
   - Add `.thenByDescending { it.totalDurationMs }.thenBy { it.name }` tie-breakers to `topGenres` and `topTracks`.
   - Compute `LocalDate` once per session instead of twice.
   - Verify all existing assertions in `StatsCalculatorTest.kt` still pass!

Reply with a concise summary of all edits made and any exact new method signatures added.