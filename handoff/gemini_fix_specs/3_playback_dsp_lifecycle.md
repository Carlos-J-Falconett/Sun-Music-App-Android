# Playback, DSP & Lifecycle Fixer

Implement all playback, audio DSP, Media3 service, queue manager, source resolver, MainActivity, SunApplication, Manifest, and resource fixes & optimizations in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit/create these files:
1. app/src/main/java/com/sunmusic/app/core/media/SunEqualizerAudioProcessor.kt
2. app/src/main/java/com/sunmusic/app/core/media/AudioSpectrumAnalyzer.kt
3. app/src/main/java/com/sunmusic/app/core/media/SunSpectrumAudioProcessor.kt
4. app/src/main/java/com/sunmusic/app/core/media/QueueManager.kt
5. app/src/main/java/com/sunmusic/app/core/media/AudioSourceResolver.kt
6. app/src/main/java/com/sunmusic/app/core/media/SunPlaybackService.kt
7. app/src/main/java/com/sunmusic/app/core/media/PlaybackController.kt
8. app/src/main/java/com/sunmusic/app/MainActivity.kt
9. app/src/main/java/com/sunmusic/app/SunApplication.kt
10. app/src/main/AndroidManifest.xml
11. app/src/main/res/xml/network_security_config.xml (create)
12. app/src/main/res/xml/data_extraction_rules.xml (create)
13. app/src/main/res/xml/backup_rules.xml (create)
14. app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml & ic_launcher_round.xml (add monochrome tag or move cleanly to mipmap-anydpi)

Do NOT run ./gradlew (the parent agent will run builds and tests after parallel waves finish).

Shared API contracts being added in parallel by sibling agents (safe to call):
- `TrackDao.getTrackCount(): Int`
- `LibraryMetaDao.insertPlaybackIssueAndPrune(issue: PlaybackIssueEntity)`
- `SettingsRepository.savePlaybackPositionOnly(positionMs: Long)`

Shared API contracts YOU must provide cleanly (keeping all existing callers and tests compiling):
- `SunPlaybackService.updateBearerToken(token: String?, allowedOriginUrl: String? = null)`
- `PlaybackProgress` keeps its 4 existing fields with defaults AND adds `val entryId: String? = null` as a 5th parameter with default `null`.
- `PlaybackController` keeps all existing public methods AND adds:
  - `fun pause()` and `fun resume()` (explicit non-toggling pause/resume for disc spin scrubbing!)
  - `fun moveUpcomingEntryById(fromEntryId: String, toEntryId: String)`
  - `fun previewEqBand(bandIndex: Int, gainDb: Float)` (updates live DSP + `_state.activeEqGainsDb` immediately without writing DataStore/Room, while `commitEqBands()` / `updateEqBand()` persists cleanly!)
  - `fun commitEqBands()` (persists current `_state.value.activeEqGainsDb` to DataStore or per-track Room DB)
- `QueueManager` keeps all existing public methods AND adds `fun moveUpcomingByEntryId(fromEntryId: String, toEntryId: String): QueueState`.

Read every file in full before editing and implement ALL of the following fixes:

### 1. `SunEqualizerAudioProcessor.kt`:
- **CRITICAL AudioGlitch C1 — Fix soft limiter 21.6% step discontinuity:**
  Replace `if (abs(x) > 0.96) tanh(x) else x` with $C^1$-continuous knee:
  ```kotlin
  val absX = abs(x)
  val out = if (absX > 0.96) {
      val sign = if (x >= 0.0) 1.0 else -1.0
      sign * (0.96 + 0.04 * tanh((absX - 0.96) / 0.04))
  } else x
  ```
- **Support 24-bit and 32-bit Hi-Res PCM:**
  In `onConfigure()` and `queueInput()`, support `C.ENCODING_PCM_16BIT`, `C.ENCODING_PCM_16BIT_BIG_ENDIAN`, `C.ENCODING_PCM_24BIT`, `C.ENCODING_PCM_24BIT_BIG_ENDIAN`, `C.ENCODING_PCM_32BIT`, `C.ENCODING_PCM_32BIT_BIG_ENDIAN`, and `C.ENCODING_PCM_FLOAT`! (Proper sign extension on 24-bit integers and accurate rounding/clamping on write-back.)
- **Fix threading race, stale `z1`/`z2` pops, zipper clicks, NaN poisoning, and multi-band headroom:**
  - Replace the 3 `@Volatile` fields in `SunEqualizerBus` with a single `AtomicReference<EqParams>` (immutable `EqParams(val enabled: Boolean, val gainsDb: FloatArray, val revision: Long)`).
  - Track `wasEnabled` on the audio thread: call `dsp.resetState()` when transitioning `false -> true`. Zero `z1`/`z2` for any band that transitions active/inactive.
  - Sanitize non-finite input samples (`if (!sample.isFinite()) 0.0`) and guard filter outputs against `NaN`/`Infinity` (resetting band state if non-finite).
  - Compute accurate peak cascade magnitude across frequency samples when coefficients update so adjacent +12 dB boosts get adequate headroom attenuation (while keeping `SunEqualizerDspTest` passing — note `bassBoostRaisesLowFrequenciesRelativeToHighs` tests relative ratio `lowRms > highRms * 2.5`, which is unaffected by uniform preGain!).
  - Smooth `preGain` / wet-dry transition over ~64 samples on enable/parameter changes to prevent audible zipper clicks.

### 2. `AudioSpectrumAnalyzer.kt` & `SunSpectrumAudioProcessor.kt`:
- Handle `C.ENCODING_PCM_16BIT_BIG_ENDIAN` (clears Android Lint `SwitchIntDef` warning!).
- **Eliminate audio-thread heap allocations & `synchronized` lock contention:**
  - In `SunSpectrumAudioProcessor.queueInput()`, save `val origPos = inputBuffer.position()`, read PCM directly without calling `inputBuffer.asReadOnlyBuffer()`, and restore `inputBuffer.position(origPos)` before copying to output.
  - Replace `synchronized(lock)` + `snapshot().copy(...)` allocations in `SunAudioSpectrumBus` with pre-allocated mutable ring buffer slots using a lock-free single-producer sequence counter (`@Volatile writeSeq`, writing into `slots[(seq) % RING_SIZE]` via `analyzer.copyRadialLevels(slot.levels)` with zero heap allocations on the audio thread!).
- **Fix multi-hop FFT overwork, sample-rate-dependent smoothing, hi-res bass resolution, burst timestamps, NaN, and stale state:**
  - Decimate high sample rates (`>= 88_200 Hz` by 2x, `>= 176_400 Hz` by 4x via averaging before the ring buffer, adjusting `effectiveSampleRate`) so 96/192 kHz Hi-Res bass bands resolve accurately and CPU stays low.
  - Scale `hopSize` proportionally to `effectiveSampleRate` (~16 ms / 60 Hz, `(effectiveSampleRate / 60).coerceAtLeast(256)` — note at 44.1 kHz `44100/60 = 735`, wait: check `AudioSpectrumAnalyzerTest.kt`! In `AudioSpectrumAnalyzerTest.kt`, `loudWave` is `2048` samples at 44.1kHz and expects `pushMonoSamples(loudWave)` to produce `mid > 0.25f` and `bassWave` is `4096` samples! With `fftSize = 1024`, if `hopSize = 512`, `2048` samples runs 3 hops and `4096` runs 7 hops, both fast and well-warmed! Make sure `AudioSpectrumAnalyzerTest` passes with comfortable margin!).
  - Publish each hop via callback with monotonically extrapolated timestamps (`baseNowMs + hopIdx * hopMs`) so burst refills spread cleanly across the latency ring.
  - Sanitize non-finite float samples (`if (s.isFinite()) s.coerceIn(-1f, 1f) else 0f`).
  - Reset analyzer when `hasActiveConsumer()` transitions `false -> true`, and call `SunAudioSpectrumBus.clear()` in `onConfigure()`.

### 3. `QueueManager.kt`:
- Fix `toggleShuffle()` on empty queue: actually assign `state = state.copy(shuffleEnabled = !state.shuffleEnabled)` before returning!
- Fix `moveUpcoming(fromUpcomingIndex, toUpcomingIndex)`: reject `fromUpcomingIndex < 0 || toUpcomingIndex < 0` so negative indices can't corrupt `currentIndex`.
- Add `moveUpcomingByEntryId(fromEntryId: String, toEntryId: String): QueueState`.
- Fix `shuffleAvoidingSameOrder()` for 2-track queues: prioritize `avoidFirstTrackId` over `isSameOrder` so 2-track queues under `RepeatMode.ALL + shuffle` never repeat back-to-back.

### 4. `AudioSourceResolver.kt`:
- Require `track.relativePath.isNotBlank()`, check `file.isFile && file.canRead() && file.length() > 0L`, and verify `file.canonicalPath.startsWith(musicRoot.canonicalPath + File.separator)`.
- If a server track has a valid locally downloaded file (`file.isFile && file.length() > 0L`), use it when `matchesQuality` OR when the device is offline / blocked by `WIFI_ONLY` cellular policy (instead of refusing offline playback!).
- Avoid duplicate `serverConfigFlow.first()` reads and use `androidx.core.net.toUri()` (`str.toUri()`) to clear Lint `UseKtx`.

### 5. `SunPlaybackService.kt`:
- **CRITICAL Security C4:**
  - Replace global `Authorization: Bearer` default header with a custom `DataSource.Factory` wrapper around `DefaultHttpDataSource.Factory`: inspect `dataSpec.uri` and attach `Authorization: Bearer <token>` ONLY when `allowedOrigin` is non-null AND `uri.scheme`, `uri.host`, and effective port match `allowedOrigin`! Set `setAllowCrossProtocolRedirects(false)`.
  - Update `SunPlaybackService.updateBearerToken(token: String?, allowedOriginUrl: String? = null)` (storing an immutable `AuthOrigin(token, scheme, host, port)` in `@Volatile` or `AtomicReference`).
  - Add a `MediaSession.Callback` overriding `onConnect`: grant full `DEFAULT_PLAYER_COMMANDS` when `controllerInfo.packageName == packageName`, and restrict external controllers (Bluetooth/Auto/SystemUI) by removing `COMMAND_SET_MEDIA_ITEM` and `COMMAND_CHANGE_MEDIA_ITEMS`.
- Set `.setWakeMode(C.WAKE_MODE_NETWORK)` on `ExoPlayer.Builder` so Wi-Fi stays awake during screen-off streaming.
- Fix `onTaskRemoved()` to stop when `currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0 || currentPlayer.playbackState == Player.STATE_IDLE || currentPlayer.playbackState == Player.STATE_ENDED`.
- Enhance `SunPlaybackBridge` with `hasNext: () -> Boolean`, `hasPrevious: () -> Boolean`, `onForceSkipPrevious: (() -> Unit)?` and wire `ForwardingPlayer.hasNextMediaItem()` / `hasPreviousMediaItem()` / `seekToPreviousMediaItem()`.

### 6. `PlaybackController.kt`:
- **CRITICAL C2 — Reconnect on service disconnect:**
  - Attach `MediaController.Builder.setListener(object : MediaController.Listener { override fun onDisconnected(controller: MediaController) { ... } })`. Clear `mediaController = null`, set `isPlaying = false`, and reconnect on demand via coalesced `ensureConnected()` (guarding with `isConnecting` flag; retry if `future.get()` fails!).
  - Check `controller?.isConnected == true` everywhere before dispatching commands; if disconnected, store `pendingLoad` (or queue action) and call `ensureConnected()`.
- **CRITICAL C3 — Stop infinite error-skip storm:**
  - Remove `consecutiveErrorCount = 0` from `ResolvedMedia.PlayableUri`. Reset `consecutiveErrorCount = 0` ONLY in `STATE_READY` / `onIsPlayingChanged(true)` and on explicit user-initiated playback (`playTracks`, manual `skipNext(false)`, `skipPrevious`, `jumpToQueueEntry`).
- **HIGH H2 — Kill O(N²) map copy:** Replace `tracks.forEach { trackLookup = trackLookup + (it.id to it) }` (and single-entry `+` in `playNext`/`addToQueue`) with a single `HashMap` merge!
- **HIGH H7 — Fix Call Hold:**
  - Clear `wantsPlayback = false` on `PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY`, `PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS`, `PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM`, and `onPlayerError`.
  - Cancel `callResumeJob` and clear `callHoldTarget = null` in `stopAndClear()`, on manual user play/pause, and in `finally` of `resumeAfterCall()`.
  - Check `isCallAudioMode` BEFORE calling `controller.play()` in `loadTrackIntoPlayer`, `togglePlayPause`, `resume()`, and `connectToService` (if in call, set `wantsPlayback = true`, `heldByCall = true`, `isPlaying = false`, and `controller.pause()` instead of fighting audio focus!).
- **HIGH H8 — Fix async track-load desync:**
  - Include `entryId` in `PlaybackProgress` and reset `_progress` to `0L` with the new `entryId` immediately in `publishQueueState()` when `currentEntryId` changes.
  - Verify `controller.currentMediaItem?.mediaId == _state.value.currentEntryId` in `playerListener` (`STATE_READY`, `STATE_ENDED`, `onIsPlayingChanged`, `onPlayerError`) and in `startPositionTicker()` / `currentPositionMs()`.
  - Pause `mediaController` on `RequiresCellularApproval` and `Unavailable`; clear `pendingCellularApproval = null` whenever switching tracks.
- **HIGH H9 — Fix `restorePersistedQueueIfIdle()`:**
  - Re-check `queueManager.state.entries.isEmpty()` AFTER `loadPlaybackSnapshot()` suspends, run restoration load via `launchLoad` (inside controller `scope`, not caller's cancellable Compose scope!).
  - Compute `restoredIdx` accurately by counting surviving tracks before `snapshot.currentIndex` (resetting `positionMs = 0L` if the exact saved current track was deleted).
  - Guard `seekPositionMs`: `if (currentTrack.durationMs > 0L) snapshot.positionMs.coerceIn(0L, currentTrack.durationMs) else snapshot.positionMs.coerceAtLeast(0L)`.
- **HIGH H10 — Fix `observeSettings()` & EQ drag persistence:**
  - Collect `settingsRepository.settingsFlow.map { it.eqEnabled to it.globalEqGainsDb }.distinctUntilChanged()`.
  - Optimistically update `trackLookup` & `_state.currentTrack` on EQ changes so stale DB reads don't revert per-track EQ.
  - Add `previewEqBand(bandIndex, gainDb)` (updates live DSP + `_state.activeEqGainsDb` immediately with zero disk write) and `commitEqBands()` (persists once to DataStore/Room), plus debounce persistence inside `updateEqBand` (250ms).
- **HIGH H11/H12 — Fix buffering pause & error auto-skip:**
  - `togglePlayPause()`: check `controller.playWhenReady && controller.playbackState != Player.STATE_ENDED`.
  - Add explicit `pause()` and `resume()` methods.
  - Separate `skipAfterError()` from natural `STATE_ENDED`: `skipAfterError()` calls `flushListenSession(forceQualify = false)` and advances past broken tracks even under `RepeatMode.ONE` (or stops if `RepeatMode.ONE` / end of queue).
- **MEDIUM M1/M4/M5/M14:**
  - Deduplicate listen sessions per `activeSessionEntryId` (don't record multiple plays from pause/resume of the same track playthrough!); start session only on `onIsPlayingChanged(true)`; use `SystemClock.elapsedRealtime()` for elapsed delta.
  - Use `metaDao.insertPlaybackIssueAndPrune(...)` when logging issues.
  - Suspend `startPositionTicker()` when not playing (reacting to `_state.map { it.isPlaying || it.heldByCall }.distinctUntilChanged()`), and call `settingsRepository.savePlaybackPositionOnly(pos)` on 10s periodic checkpoints instead of serializing the whole queue!
  - Handle deleted active/queued tracks cleanly (skip missing entries in `skipNext`/`skipPrevious`; stop cleanly if active track vanishes); preserve ExoPlayer `durationMs` when `currentTrack.durationMs <= 0L`.
  - Update `pendingLoad?.seekPositionMs` in `seekTo()`; fast-path same-entry replays (`seekTo(0L); play()`).
  - Add `moveUpcomingEntryById(fromEntryId, toEntryId)`.
  - Wire `SunPlaybackBridge.hasNext` / `hasPrevious` / `onForceSkipPrevious`.

### 7. `MainActivity.kt`, `SunApplication.kt`, `AndroidManifest.xml`, & XML Resources:
- `AndroidManifest.xml` + `res/xml/`:
  - Create `res/xml/network_security_config.xml` (`<network-security-config><base-config cleartextTrafficPermitted="true" /></network-security-config>`, keeping app-level `MediaServerUrlValidator` enforcing HTTPS for public hosts so LAN HTTP works on Android 9+ / targetSdk 36!).
  - Create `res/xml/data_extraction_rules.xml` and `res/xml/backup_rules.xml` excluding `files/Music`, `files/secure_creds`, and `cache` from Auto Backup & device transfer.
  - Reference `android:networkSecurityConfig`, `android:dataExtractionRules`, and `android:fullBackupContent` in `AndroidManifest.xml`.
  - Add `<monochrome android:drawable="@drawable/ic_launcher_foreground" />` to `ic_launcher.xml` and `ic_launcher_round.xml` (clearing Lint `MonochromeLauncherIcon`!).
- `MainActivity.kt`:
  - Save/restore `pendingArtistPhotoName` via `onSaveInstanceState` / `savedInstanceState`.
  - Read selected artist photo stream with a strict 15 MB cap (never unbounded `readBytes()`!) and surface errors if unreadable/empty.
  - Run `importAudioDocuments(uris)` in `app.container.applicationScope` (add `val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)` on `SunAppContainer`) so Activity destruction doesn't cancel multi-file imports.
  - Wrap SAF `.launch(...)` calls in `runCatching { ... }.onFailure { ... }` against `ActivityNotFoundException`.
- `SunApplication.kt`:
  - Make heavy services in `SunAppContainer` (`artworkCache`, `playbackController`, `libraryImporter`, `demoLibraryGenerator`, `lyricsRepository`, `genreInferenceEngine`, `appleMusicBridge`) `by lazy` so background WorkManager runs don't bind `ExoPlayer`/`MediaSession`!
  - Launch startup tasks (`initializeStreamingAuth`, `schedulePeriodicLinkedFolderRescan`, demo library check) as independent `runCatching` child coroutines in `startupScope` with a `CoroutineExceptionHandler`.
  - Check `settingsRepository.isDemoInitialized()` FIRST, and only check `database.trackDao().getTrackCount() == 0` (instead of loading all tracks into RAM on every boot!).

Reply with a concise summary of all edits made.