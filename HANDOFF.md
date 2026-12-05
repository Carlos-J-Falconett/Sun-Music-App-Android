# Handoff — Stress-test / Bug-fix / Optimize pass

**Date:** 2026-12-01
**Task (from the user):** "Stress test the app, check for bugs and visual glitches, optimize it, fix anything not working as intended, then give a report of everything that was done."

## History

1. **Gemini (antigravity-cli, conversation `05bce1d5…`)** audited all 59 source files plus Android Lint with 6 read-only auditors. It turned the findings into 7 detailed fix specs and launched 7 parallel fixer subagents. **All 7 hit a quota error (HTTP 429) partway through**, which left the code half-edited and **not compiling**.
   The full fix specs are saved in [`handoff/gemini_fix_specs/`](handoff/gemini_fix_specs/). They are Gemini's audit output, so **check each claim against the code before acting on it**. One claim already turned out to be questionable (see "Needs a decision" below).
2. **Claude (this session)** got the build compiling again, fixed regressions the half-finished edits had introduced, and fixed the confirmed critical bugs listed below. The result was smoke-tested on the user's Galaxy Z Fold (SM-F976W, over wireless adb).

There is **no git history** (every file is untracked), so there is no diff to fall back on. Consider making an initial commit before the next round of work.

## Current status

- `./gradlew assembleDebug`: **passes**
- `./gradlew testDebugUnitTest`: **42 tests, 0 failures** (12 suites)
- **On the device:** the APK was installed over existing data, so the real Room v3→v4 migration ran with a library of about 4,964 songs and did not crash. The shelf (CD wallet, inner screen), Now Playing, play, media-key next/pause, visualizer and cover colours all work, and logcat showed no `FATAL` errors.
- adb is at `~/Android/Sdk/platform-tools/adb` (it is not on PATH). For screenshots, use `adb shell screencap -p /sdcard/x.png && adb pull` (`exec-out` breaks because the Fold has multiple displays).

## Done in this session (Claude)

| Fix | File(s) |
|---|---|
| Build break: `vararg Color` not allowed (Color is a value class), changed to `List<Color>` | `ui/nowplaying/NowPlayingCoverColors.kt` |
| Build break: `BendingLeaf(progress)` now takes a lambda; caller passes `{ abs(turn.value) }` | `ui/shelf/CdWalletShelf.kt` |
| **Regression:** the service now scopes the Bearer token to an origin, but no caller passed one, so **Sun Server streams had no auth at all**. Added `applyStreamingAuth(config, secret)`: it sends the token only for `SUN_SERVER`, scoped to the canonical server URL. Subsonic, Jellyfin and Plex keep the token in the URL, so their header is cleared | `core/sync/MediaServerRepository.kt` |
| **Crash:** duplicate `LazyColumn` key `divider-X` in the cover-screen tape list under non-alphabetical sorts (Newest / Recently added), where letters repeat. The divider key now includes an occurrence index | `ui/shelf/WalletTapeList.kt` |
| **Bug:** `SunDownloadWorker` deleted the IDs file and posted "downloads complete" *before* returning `Result.retry()`, so the retry downloaded nothing. The worker now keeps the file and shows a "retrying" summary | `core/sync/SunDownloadWorker.kt` |
| **Bug:** taps on empty areas of the full-screen Now Playing fell through to the shelf beneath. Added a full-size hit-target wrapper | `ui/navigation/SunAppRoot.kt` |
| **LAN HTTP servers were blocked** (targetSdk 36, no cleartext config). Added `network_security_config.xml`; `MediaServerUrlValidator` still enforces HTTPS for public hosts | `res/xml/`, `AndroidManifest.xml` |
| Backup rules exclude `secure_creds/` (Keystore-encrypted, so it can't be decrypted on another device) and `Music/` | `res/xml/backup_rules.xml`, `data_extraction_rules.xml` |
| Monochrome adaptive launcher icon (themed icons) | `res/mipmap-anydpi-v26/*.xml` |
| New test: `migration3To4CreatesEveryIndexInExportedSchema` | `RoomSchemaMigrationTest.kt` |

## Done by Gemini before it stopped (present in the code, partly verified)

- **Core data** (all 12 files touched; this agent was furthest along): `@Upsert` instead of `REPLACE`, which fixes the cascade that wiped playlist entries on track re-upsert. Also Room **v4** with new indices plus `MIGRATION_3_4` (`4.json` exported), and protection against wiping tracks during a linked-folder rescan (persisted-permission and listing-error checks before pruning), plus an import mutex.
- **Playback:** `PlaybackController` has the error-skip-storm fix (the counter resets only on READY or playing), `onDisconnected` reconnect, and `skipAfterError()`. `SunPlaybackService` has the origin-scoped auth `ResolvingDataSource`. DSP/EQ/spectrum/queue files were edited too.
- **Lyrics/genre:** edits to `EmbeddedLyricsExtractor`, `LyricsRepository` and `GenreInferenceEngine` (integer-overflow bounds checks and similar).
- **UI:** `SunTheme` (`accentInk` added), `PlaybackPosition`, `MiniPlayerBar`, `CallHoldNotice`, `SunBottomBar`, `WideLayout`, `ArtworkViews`; one pass each on `PlaylistsScreen`, `SearchScreen`, `SettingsScreen`, `StatsScreen`; and `EqualizerPanel`, `LyricsPanel`, `QueuePanel`, `RackGeometry`, `ShelfFold`, `ShelfStyles`, `DiscFlight`, `WalletMaterials`, `WalletPageBend`.

Each of these agents stopped mid-list, so **any item in a spec may or may not be done**. Grep for the change before redoing it.

## Remaining work (by priority)

These files were **never touched** by any fixer, so everything in their spec sections is still open:

1. **`ui/nowplaying/DiscStageView.kt`**: spec 6 §1. Gesture conflicts: neighbour discs catching taps on the front CD, `startedOnRing` grabbing the outer 18dp, and SPIN/SWIPE fling-job leaks. Also the visualizer creating about 145 shaders per frame, and `dropIn` getting stuck invisible. *Verify on the device first.*
2. **`ui/nowplaying/NowPlayingOverlay.kt`**: spec 6 §2. `progressFlow.collectAsState()` high in the tree causes a recomposition storm. Use `rememberLivePositionMs(progressFlow, expectedEntryId=…)`, which already exists in `ui/components/PlaybackPosition.kt`. Wire the new optional callbacks (`onPause`, `onResume`, `onMoveUpcomingById`, `onPreviewEqBand`, `onCommitEqBands`). The matching `PlaybackController` methods may already exist, so grep first.
3. **`core/network/MediaServerClient.kt`**: spec 2 §5. The JSON `"null"` string handling (`optCleanString`), catalog pagination, URL encoding, Plex `?`/`&` and redirects.
4. **`core/sync/MediaServerRepository.kt`**: spec 2 §7. `catalogMutex`/`syncMutex` around `refreshCatalog`/`syncAllUserState`, plus fixes to `disconnectServer` and `startBulkDownload`. (The auth part is done.)
5. **`ui/navigation/SunAppRoot.kt`**: spec 4 §8. The `editTagsTrack` race, TalkBack still reading content behind Now Playing (add `semantics { invisibleToUser() }` on the background content while it is open), and the recomposition items.
6. **`MainActivity.kt` / `SunApplication.kt`**: spec 3 §7. A 15 MB cap on the artist photo read, `runCatching` around SAF `.launch`, a `by lazy` container, and an application scope for imports.
7. **Details screens** (`CollectionDetailScreen`: virtualize the tracklist; `OpeningJewelCase`: the RTL alignment fix; `AlbumDiscHero`; `ArtistDetailScreen`): spec 4 §7.
8. **`ui/shelf/ShelfScreen.kt` and the rest of `CdWalletShelf.kt`**: spec 7 §4 and §6 (perPage swipe, zero-size guards, z-index/clipping, recomposition).
9. **`SecureCredentialStore.kt`, `AppleMusicBridge.kt`**: spec 2 §4 and §6.
10. After these, update `CURRENT_STATE.md` (DB is now v4 and the test count is 42) and give the user the final report they asked for.

## Resolved decisions

- **Wallet discs now sit straight** (user's choice, 2026-12-01). `CdWalletShelf.kt` uses `rotationZ = slide * (1f - slide) * -28f + …`. It is 0° at rest, tilts only while the disc is being pulled, and is straight again once the disc is out. Verified on the device.
