# Android Music App Media Capture Manifest

Capture attempted: 2026-11-23  
Safety mode: `SUN_DEMO_LIBRARY=1` only; no user or private media was opened or captured.

## Capture status

Media capture is currently blocked by the local iOS Simulator service. Xcode's device-interaction service timed out while initializing both the iPhone 18 Pro Max and iPhone 17 iOS 27.0 simulators. A direct simulator health check then reported that `CoreSimulatorService` was unavailable (`connection invalid` / `connection refused`).

No screenshots or recordings were produced during this attempt. The device session was closed after the repeated failure.

## Planned capture set

| Filename prefix | Screen | Orientation | Interaction to demonstrate | Status / limitation |
|---|---|---|---|---|
| `01-shelf-albums` | Shelf — Albums | Portrait + landscape | Browse and select an album | Blocked by simulator service |
| `02-shelf-artists` | Shelf — Artists | Portrait + landscape | Switch grouping and select an artist | Blocked by simulator service |
| `03-shelf-genres` | Shelf — Genres | Portrait + landscape | Switch grouping and open a genre | Blocked by simulator service |
| `04-search` | Search | Portrait + landscape | Enter a query, inspect results, clear search | Blocked by simulator service |
| `05-album-detail` | Album detail | Portrait + landscape | Inspect tracks and play an album | Blocked by simulator service |
| `06-artist-detail` | Artist detail | Portrait + landscape | Inspect artist albums/tracks | Blocked by simulator service |
| `07-now-playing` | Now Playing | Portrait + landscape | Play/pause and observe disc state | Blocked by simulator service |
| `08-disc-gestures` | Now Playing disc | Portrait + landscape | Tap to pause/resume; swipe previous/next | Blocked by simulator service |
| `09-queue` | Now Playing — Queue | Portrait + landscape | Open queue, scroll, reorder/remove if demo state allows | Blocked by simulator service |
| `10-equalizer` | Now Playing — EQ | Portrait + landscape | Open EQ and adjust a control | Blocked by simulator service |
| `11-lyrics` | Now Playing — Lyrics | Portrait + landscape | Open lyrics and scroll | Blocked by simulator service |
| `12-playlists` | Playlists | Portrait + landscape | Browse and open a playlist | Blocked by simulator service |
| `13-stats` | Statistics | Portrait + landscape | Browse listening metrics and genre stats | Blocked by simulator service |
| `14-settings-appearance` | Settings — Appearance | Portrait + landscape | Preview appearance/background/shelf options | Blocked by simulator service |
| `15-settings-genres` | Settings — Genre metadata | Portrait + landscape | Review genre suggestions/manual correction | Blocked by simulator service |
| `16-landscape-navigation` | Main landscape shell | Landscape | Switch tabs; show static navigation and mini player | Blocked by simulator service |

## Video capture limitation

Xcode's device-interaction API provides screenshots and accessibility hierarchy captures but does not expose screen recording. Short videos therefore require the simulator to be healthy and the separate `simctl io <device> recordVideo` command to run while scripted interactions are performed. That path was also unavailable because `CoreSimulatorService` could not initialize.

## Recommended retry

1. Restart Xcode and the Simulator app (or reboot the Mac if CoreSimulatorService still refuses connections).
2. Select an iOS 27 simulator destination.
3. Run the app with `SUN_DEMO_LIBRARY=1`.
4. Confirm that only generated demo albums/tracks are visible before capture.
5. Capture the planned set above, placing the resulting PNG and MP4 files beside this manifest.
