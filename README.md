# Sun Music App (Android)

**Sun** is a local-first Android music player ported from iOS, built around a tactile **physical CD-rack shelf** and **spinning-disc player** rather than a conventional list-first music interface.

This initial implementation targets a **standard portrait phone layout** with full local library, playback, visual identity, playlists, statistics, lyrics, equalizer, and metadata tools. It also adapts to foldables such as the **Samsung Galaxy Z Fold**: a wide two-column layout on the inner screen and compact layouts for the cover screen (see [Foldable Layouts](#foldable-layouts-samsung-galaxy-z-fold)).

---

## Key Features

### 1. Physical CD Shelf (`Shelf` Tab)
- **Tactile CD Rack Stack**: Browse Albums or Artists in a perspective-projected rack frame (`Wood`, `Glass`, `Metal`, or `Matte`) where the active jewel case pulls forward above stacked metallic printed CD spines.
- **Printed CD Spines**: Each spine displays a deterministic catalog code (e.g., `AV-260`, `KS-170`), artist/album title pill, and release year badge colored from the album palette.
- **Interactive Physics & A–Z Scrubber**: Drag vertically through the rack with spring snap-to-item settling, tap any spine to pull it forward, tap the hero jewel case to open details, or scrub along the right-edge `#`–`Z` index.
- **Browse & Sort Modes**: Switch between **Albums**, **Artists**, **Songs**, **Genres**, and **Languages**; sort by Artist A–Z / Z–A, Album A–Z / Z–A, Newest releases, or Recently added.
- **Shuffle All & Hidden Artists**: Global Shuffle All automatically respects hidden artists, while hidden artists remain reachable from Settings and direct detail pages.

### 2. Spinning-Disc Now Playing Overlay
- **Three-Disc Stage**: Displays the **Previous**, **Active**, and **Next** discs with metallic optical grooves, inner frosted clamping ring, and center spindle hole.
- **Position-Driven Disc Rotation**: Active disc rotation is derived deterministically from playback position (`positionMs`) so pause, resume, and seeking stay synchronized, while respecting reduced-motion and disc-spin settings.
- **Circular Time Ring & Radial Visualizer**: Accent-colored circular progress ring with draggable progress dot surrounded by 48 pulsing radial visualizer bars.
- **Arbitrated Disc Gestures + Accessible Controls**:
  - **Tap active disc**: Play / Pause.
  - **Swipe left / right**: Skip Next / Previous.
  - **Drag around the disc ring**: Scrub playback position.
  - **Standard transport buttons & TalkBack custom actions** remain available alongside disc gestures.
- **In-Place Frosted Panels (`DISCS | QUEUE | EQ | LYRICS`)**:
  - **Queue**: View upcoming entries, tap to jump, reorder up/down, remove individual entries, or Clear Upcoming without interrupting the active track. Supports duplicate tracks in the same queue via unique entry UUIDs.
  - **10-Band Equalizer**: 31Hz–16kHz vertical band sliders, 7 presets (`Flat`, `Warm`, `Bass`, `Acoustic`, `Electronic`, `Vocal`, `Rock`), global EQ persistence, per-song `"Save for this song"` override, and best-effort Android system `Equalizer` audio effect attachment.
  - **Synchronized Lyrics**: Ordered provider pipeline (Room cache with hash invalidation → local sidecar `.lrc` files → generated demo synced lyrics), auto-scrolling active-line highlighting, and tap-to-seek on timestamped lines.
- **Persistent Floating Mini Player**: Dark charcoal pill with top accent progress line, elapsed/total time, and Play/Pause/Prev/Next controls visible across all tabs.

### 3. Media Server Connection, Streaming & Offline Sync
- **Multi-Protocol Support**: Connect to a **Sun Media Server**, **Subsonic / OpenSubsonic / Navidrome**, or **Jellyfin** instance from **Settings → Media Server & Sync**.
- **Security First**: Credentials and API tokens are encrypted at rest with **Android Keystore (`AES-256-GCM`)**; HTTPS is enforced for remote servers with an explicit opt-in toggle for LAN/localhost HTTP endpoints.
- **Catalog, Streaming & Offline Downloads**: Pull remote albums, tracks, artwork, and `lyricsHash` metadata into Room (`server_catalog_items` + `tracks`) while preserving local favorites, tag overrides, and per-track EQ. Stream on demand or download any remote track locally for offline playback.
- **Cellular Hi-Res Approval**: Detects cellular networks via `ConnectivityManager` and prompts before streaming lossless/hi-res audio over cellular (`Ask for Hi-Res`, `Always Allow`, or `Wi-Fi Only`).
- **Offline-First Outbox & WorkManager Sync**: Local favorites and playlist edits enqueue to `sync_outbox` and sync via manual **Sync Now** or background `SunSyncWorker`.

### 4. Library Import, Linked Folders & Playable Demo Library
- **Import Files / Folder (Copy)**: Uses Android Storage Access Framework (`OpenMultipleDocuments` / `OpenDocumentTree`) to copy supported audio (`MP3`, `M4A/AAC/ALAC`, `FLAC`, `WAV`, `AIFF`, `CAF`, `MP4`, `OGG`, `OPUS`) into app-managed storage while leaving originals untouched. Extracts embedded artwork, folder cover art (`cover` > `folder` > `front` > `album` > `albumart` > first image), codec, sample rate, bit depth, and bitrate off the UI thread.
- **Link Folder (No Copy)**: Persists SAF read URI grants to index folders in place, with manual Rescan and Unlink controls in Settings.
- **Built-in Playable Demo Library**: On first launch (or on demand from Settings), generates real playable 16-bit PCM WAV demo tracks (Aurora Vale, The Tidewaters, Kenji Sato, Mira Santos, Hollow Pines, Bassline Theory, Prism, Of Mice & Men), starter playlist, and sample listening history so every feature can be tested immediately.

### 4. Playlists, Favorites & Collections (`Playlists` Tab)
- **Printable CD-R Discs**: Built-in **Favorite Songs** disc (with heart emblem) and user-created playlists rendered as sharpie-labeled silver CD-R discs.
- **Create / Edit / Delete**: Create new playlists, add tracks from any detail screen or Now Playing, remove tracks, and delete playlists.
- **Genres & Languages Shelves**: Horizontal stylized vinyl/CD shelves opening the shared open-jewel-case Collection Detail screen. Unknown genres/languages remain browsable rather than disappearing.

### 5. Search & Detail Views
- **Effective-Metadata Search**: Searches across Artists, Albums, Songs, Genres, and Languages using resolved effective metadata (including user overrides and approved suggestions), with a dedicated clear `×` button.
- **Artist Detail**: Header with album count, year span, Shuffle button, hide/unhide artist toggle, 2-column angled CD jewel cases, and featured appearances parsed from artist credits.
- **Open Jewel Case Collection Detail**: Shared detail view for Albums, Playlists, Favorites, Genres, and Languages with Play/Shuffle buttons, ordered tracklist, favorite toggles, Play Next, Add to Queue, Add to Playlist, and non-destructive Metadata Override editing.

### 6. Listening Statistics (`Stats` Tab)
- **Session-Based Tracking**: Records immutable `ListenSession` snapshots (title, artist, album, effective genre, heard duration, qualified-play flag) on track switch, pause, and completion so history survives future library edits.
- **Timeframes & Metrics**: `WEEK`, `MONTH`, and `YEAR` totals for Minutes, Songs Played, and Day Streak.
- **Breakdowns & Heatmap**: Top Artist spotlight disc with listening percentage, Top Artists & Top Genres progress bar cards, 359-day Listening Days activity heatmap, and Recent History list.

### 7. Appearance System & Metadata Tools (`Settings` Tab)
- **Full Theme Customization** (persisted via DataStore and live-reactive across all surfaces):
  - **Appearance**: `Automatic`, `Light`, `Dark`.
  - **Background**: `Solid`, `Gradient`, `Artwork`, `Texture`.
  - **Shelf Material**: `Wood`, `Glass`, `Metal`, `Matte`.
  - **Accent Color**: 8 presets (`Amber`, `Mint`, `Coral`, `Sky`, `Rose`, `Lilac`, `Lime`, `Teal`).
  - **Paper Tone**: 5 presets (`Sage`, `Cream`, `Stone`, `Linen`, `Ivory`).
- **Non-Destructive Metadata & Utility Tools**:
  - **Effective Precedence**: Genre resolves as `User Override → Valid File Tag → Auto Genre → Unknown`; Language resolves as `User Override → Server Language → Detected Language → Unknown`. Original audio files are never modified.
  - **Genre Metadata Review**: Scans tracks missing valid genres, generates heuristic suggestions, and lets users Approve, Dismiss, or Override.
  - **Hidden Artists Manager**, **Duplicates Finder**, **Playback Issues & App Log**, and **Library Reset**.

---

## Architecture & Tech Stack

| Layer | Technology |
|---|---|
| Language & UI | Kotlin 2.4.21, Jetpack Compose (BOM `2026.09.00`), Material 3 |
| Playback | AndroidX Media3 (`ExoPlayer`, `MediaSessionService`, `MediaController`) |
| Persistence | Room 2.8.5 (12 tables with exported JSON schema v1) + DataStore Preferences 1.3.0 |
| Storage | Storage Access Framework (`DocumentFile`, persisted tree URI permissions) |
| Background & Async | Kotlin Coroutines & `StateFlow`, WorkManager 2.12.0 (ready for sync/rescan jobs) |
| Build | Gradle 9.6.0, AGP 9.4.1, KSP 2.3.14, `compileSdk = 37`, `minSdk = 26`, `targetSdk = 36` |

### Project Structure

```text
app/src/main/java/com/sunmusic/app/
├── SunApplication.kt                 # DI AppContainer + first-launch demo library seeding
├── MainActivity.kt                   # Edge-to-edge Compose host + SAF activity launchers
├── core/
│   ├── model/                        # Domain models, effective metadata rules, artist credits
│   ├── database/                     # Room v1 database, 12 entities, DAOs
│   ├── preferences/                  # DataStore settings + queue restoration snapshot
│   ├── files/                        # ArtworkCache, LibraryImporter (SAF), DemoLibraryGenerator
│   ├── media/                        # SunPlaybackService, PlaybackController, QueueManager, AudioSourceResolver
│   ├── library/                      # Reactive LibraryRepository, grouping, search, duplicates
│   ├── lyrics/                       # LrcParser & LyricsRepository
│   ├── metadata/                     # Non-destructive GenreInferenceEngine
│   └── stats/                        # StatsCalculator (metrics, streaks, 359-day heatmap)
└── ui/
    ├── theme/                        # SunTheme tokens (8 accents, 5 papers, 4 shelf materials)
    ├── components/                   # Jewel cases, CD-R discs, vinyl discs, MiniPlayerBar, SunBottomBar
    ├── navigation/                   # Per-tab back stacks, Now Playing overlay, modal dialogs
    ├── shelf/                        # Physical CD rack stack, RackGeometry, A–Z scrubber
    ├── search/                       # Effective-metadata search screen
    ├── details/                      # ArtistDetailScreen & shared CollectionDetailScreen
    ├── nowplaying/                   # DiscStageView, QueuePanel, EqualizerPanel, LyricsPanel
    ├── playlists/                    # Playlists & Genres/Languages shelves
    ├── stats/                        # Listening statistics & 359-day heatmap
    └── settings/                     # Theme, playback, SAF import/linking, metadata tools
```

---

## Building & Testing

```bash
# Build debug APK
./gradlew assembleDebug

# Run JVM parity unit tests
./gradlew testDebugUnitTest

# Install on a connected phone / emulator
./gradlew installDebug
```

The compiled debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

---

## Foldable Layouts (Samsung Galaxy Z Fold)

`SunAppRoot` picks a layout from the window size in dp: a **wide** layout on the unfolded inner screen (`>= 680dp × 480dp`) with two-column pages, a tab pill in each page header and a landscape-style full-screen Now Playing, a **compact landscape** layout with a side navigation rail for the cover screen held sideways, and the **portrait** phone layout otherwise. Scroll positions and open panels carry across fold/unfold. See [CURRENT_STATE.md](CURRENT_STATE.md) for the milestone tracker and remaining backlog (tabletop posture).
