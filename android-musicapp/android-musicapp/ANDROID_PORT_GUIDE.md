# Sun Music App — Android Conversion Guide

This document describes how the current iOS app behaves, how its major systems fit together, and a practical Android architecture that preserves the product’s behavior and visual identity. The accompanying `Media/` folder contains simulator captures made exclusively with Sun’s generated demo library; no personal music, artwork, or account data is included.

## 1. Product summary

Sun is a local-first music player with a physical CD-rack visual language. It supports imported files, linked folders, downloaded or streamed server music, Plex, and Apple Music library items. The app keeps original media read-only, stores its own metadata corrections separately, maintains a persistent queue and listening history, and presents the same collection through Shelf, Playlists, Statistics, Search, Settings, and Now Playing.

The defining interaction is the CD shelf and spinning-disc player rather than a conventional list-first music interface. The Android version should preserve that identity while using Android-native playback, storage, lifecycle, notification, and accessibility APIs.

## 2. User-facing navigation

### Root structure

The root has four persistent tabs:

1. **Shelf** — albums, artists, genres, and languages.
2. **Playlists** — user playlists and Favorites.
3. **Stats** — listening totals, rankings, streaks, and history.
4. **Settings** — appearance, playback, sources, synchronization, metadata, logs, and reset tools.

**Now Playing** is not a fifth persistent tab. In portrait/phone layouts it opens above the current tab. On sufficiently wide windows it becomes a side pane. When a track exists, a mini player remains available outside Now Playing.

Portrait uses a bottom tab bar and horizontal mini player. Landscape uses a fixed top navigation strip shared by every tab. An optional setting moves the landscape mini player vertically to the right edge. Large/foldable layouts can show library content and Now Playing side by side.

### Navigation rules

- Each tab retains its navigation stack and scroll position after switching tabs.
- Artist, album, genre/language collection, playlist, search, and settings-detail screens are pushed routes.
- Opening an already-visible route does not push a duplicate.
- Selecting the active tab again returns that tab to its root.
- Import, playlist selection, and tag editing are modal flows.
- Playback errors, database recovery, and cellular hi-res streaming decisions are alerts.

## 3. Screen behavior

### 3.1 Shelf

The Shelf is the main library browser. Its header contains:

- Show menu: Albums, Artists, Genres, and Languages.
- Sort menu appropriate to the selected representation.
- Shuffle All.
- Search.

Albums and artists are shown as a physical rack stack with perspective-projected cases, spines, dividers, artwork, and a draggable/snap-to-item position. The selected case pulls forward. Artist mode uses one representative case per artist. Genre and language modes use collection cards and open a shared collection-detail screen.

Hidden artists are excluded from the main Shelf and global shuffle, while their own page remains reachable. Unknown metadata remains browsable instead of disappearing.

### 3.2 Search

Search operates over the visible library and returns artists, albums, tracks, genres, and other supported collections. Results route into the same detail screens used by the Shelf. Search must match effective metadata, not only raw file tags.

### 3.3 Artist and album details

Artist pages combine credited songs, owned albums, featured appearances, and manually or tag-derived group membership. Album grouping uses Album Artist where possible so collaborations and similarly named albums stay distinct.

Album pages present the case/artwork, metadata, Play and Shuffle actions, and the ordered track list. Selecting a song starts playback from that position in the album queue.

### 3.4 Playlists

- Favorites acts like a built-in playlist.
- User playlists have names, ordered unique track IDs, creation dates, and configurable cover styles.
- Users can add one or several tracks, delete playlists, remove tracks, and reorder playback/content where supported.
- Playlist changes participate in server synchronization when sharing is configured.

### 3.5 Now Playing

Now Playing centers on three discs: previous, active, and next. The active disc spins only while playback is moving. The time ring and visualizer surround it.

Disc gestures:

- Tap active disc: play/pause.
- Swipe left/right: next/previous.
- Rotate/drag around the disc: scrub through the current track.
- Standard playback buttons remain available for accessibility and discoverability.

Portrait can replace the disc region in place with Queue, EQ, or Lyrics while keeping the surrounding player visible. Landscape uses its own balanced layout with previous/next labels near the screen edges and the active disc centered in the disc column.

Playback controls include previous, play/pause, next, shuffle, repeat, favorite, seek, and access to the queue. Track actions include Play Next, Add to Queue, Favorite, Add to Playlist, tag editing, and removal where applicable.

### 3.6 Queue

The queue has stable entry IDs separate from track IDs, so the same track can appear more than once in playback order. It tracks current, previous, and upcoming entries, plus shuffle and repeat state.

Queue operations:

- Set a queue and start index.
- Advance automatically or manually.
- Go to previous.
- Insert Play Next.
- Append Add to Queue.
- Remove upcoming entries.
- Reorder upcoming entries.
- Clear upcoming without interrupting the current song.
- Toggle shuffle while preserving the current item.
- Repeat Off, One, or All.

Queue mutations must update the player immediately without restarting the current item unless that item itself changes.

### 3.7 Equalizer

The player supports ten EQ bands. A track can inherit global gains or store its own gains. The Android implementation should keep that distinction in the data model even if the first milestone exposes only global EQ.

### 3.8 Lyrics

Lyrics are loaded through an ordered provider abstraction and cached locally. Sources can include the configured media server, embedded/local data, online providers, and generated demo lyrics. Lyrics can be synchronized or plain. Server-provided lyric hashes invalidate stale cached lyrics.

### 3.9 Statistics

Listening is recorded as sessions, not inferred solely from play-count button presses. Each session snapshots track title, artist, album, genre, timing, duration heard, and whether it qualifies as a play. This allows statistics to survive later library changes.

The app derives totals for tracks, albums, artists, genres, time periods, recent activity, and streaks. New sessions use effective metadata so approved or automatically inferred genres contribute consistently.

### 3.10 Settings

Important settings groups include:

- Appearance mode: Automatic, Light, Dark.
- Accent and paper colors.
- Background: solid, gradient, blurred current artwork, subtle texture.
- Shelf material: wood, glass, metal, matte.
- Disc spinning and visualizer toggles.
- Optional right-edge landscape mini player.
- Import music and linked-folder management.
- Music sources: local, Apple Music, Plex, and media server capabilities.
- Hidden artists.
- Genre metadata review and corrections.
- Lyrics and duplicates tools.
- Playback issues and application log.
- Library reset/recovery.

Preferences persist across launches and should be observable so all visible surfaces update together.

## 4. Current iOS architecture

### App composition

`MyApp` creates the SwiftData model container and long-lived observable services, then injects them into `RootView`. These include:

- `MusicPlayer`
- `AppState`
- `LibraryIndexStore`
- `ListeningTotalsStore`
- `LyricsStore`
- `ServerSyncStore`
- `SyncEngine`
- `LinkedFolderStore`
- `MusicSourcesStore`
- `MediaServerStreaming`
- `AutoTagger`

Startup performs database recovery, metadata/audio-format backfills, interrupted-download reconciliation, linked-folder rescans, source registration, playlist cleanup, quality migration, streaming catalog refresh, and sharing startup.

### Data model

The central `Track` record stores:

- Stable UUID and media location/reference.
- Title, artist, Album Artist, album, year, and track number.
- Original genre plus separate user override, automatic genre, pending suggestion, confidence, source, and lookup cache.
- Detected, server, and user-overridden language.
- Duration, codec, sample rate, bit depth, bitrate, and lossless status.
- Artwork cache key.
- Favorite and added date.
- Optional per-track EQ gains.
- Server item/song identifiers and source-specific reference.
- Lyrics fingerprint.

Other records include Playlist, ListenSession, artist images/backdrop styles, hidden artists, artist-group links, server catalog items, sync mirror/outbox state, and saved themes.

### Effective metadata precedence

Genre is resolved as:

1. User override.
2. Valid original file genre.
3. Automatically inferred genre.
4. `Unknown`.

Language is resolved as:

1. User override.
2. Server language.
3. On-device detection.
4. Unknown.

Never overwrite the original file tag when accepting a suggestion. This rule is important for parity and data safety.

### Library import

The importer accepts files or folders, copies supported audio into the app’s Music directory, preserves relative folder structure, and never modifies originals. It reads tags, embedded artwork, folder artwork, duration, and audio format away from the UI thread. Folder-cover selection prefers `cover`, `folder`, `front`, `album`, or `albumart`, then the first image.

Supported extensions currently include MP3, M4A/AAC/ALAC, FLAC, WAV, AIFF, CAF, and MP4 audio. Imported items become Track records in one main-context insertion phase.

### Playback

`MusicPlayer` coordinates the queue, audio engine, source fetching, playback issue log, statistics recorder, system Now Playing bridge, and UI-observable playback state. `PlayerEngine` owns low-level audio rendering, seeking, timing, EQ, spectrum analysis, completion callbacks, and audio-session behavior.

Remote or linked tracks resolve through a source abstraction before playback. Hi-res server streaming over cellular requires explicit approval. Missing/unplayable entries are logged and skipped rather than permanently wedging the queue.

### Synchronization

The media server has two related responsibilities:

1. Library acquisition/streaming and quality replacement.
2. Sharing user state such as favorites, playlists, and listen sessions.

The sync engine uses mirror records and an outbox so local changes can be queued, retried, resolved, and reconciled. Keep this offline-first behavior on Android instead of directly binding UI actions to network calls.

## 5. Recommended Android architecture

Use Kotlin, Jetpack Compose, coroutines/Flow, Room, Media3, DataStore, WorkManager, and Hilt (or another explicit DI framework). Use a single-activity app with adaptive Compose navigation.

### Suggested Gradle modules

```text
:app                     application, root navigation, DI
:core:model              pure Kotlin domain models
:core:database           Room entities, DAOs, migrations
:core:designsystem       colors, typography, shelf/disc primitives
:core:media              Media3 service, player controller, queue mapping
:core:files              SAF, MediaStore, metadata/artwork extraction
:core:network            server, Plex, lyrics, metadata clients
:core:sync               outbox, mirrors, conflict resolution, workers
:feature:shelf
:feature:search
:feature:details
:feature:playlists
:feature:nowplaying
:feature:stats
:feature:settings
```

For a smaller team, begin with `:app`, `:core`, and feature packages, then split modules when build times or ownership justify it.

### Layering

```text
Compose screen
  -> screen ViewModel / immutable UiState
  -> use case or repository interface
  -> Room / Media3 controller / network / SAF implementation
```

Use unidirectional data flow: immutable state flows down and events flow up. Keep animation-only state in composables, screen state in ViewModels, playback in the service/controller, and durable state in repositories.

## 6. iOS-to-Android component map

| iOS implementation | Android equivalent | Notes |
|---|---|---|
| SwiftUI View | Compose `@Composable` | Hoist business state into ViewModels. |
| `@Observable` service | Repository/controller exposing `StateFlow` | Avoid passing ViewModels deep into reusable components. |
| SwiftData `@Model` | Room `@Entity` | Add explicit schema versions and migrations from day one. |
| `@Query` | DAO `Flow<List<T>>` | Transform/group off the main thread. |
| `@AppStorage` | Proto or Preferences DataStore | Use one settings repository. |
| `NavigationStack` | Navigation Compose | Preserve per-tab back stacks. |
| `fileImporter` | Storage Access Framework | Use `ACTION_OPEN_DOCUMENT`/`ACTION_OPEN_DOCUMENT_TREE` and persist URI permission. |
| AVAudioEngine player | Media3 ExoPlayer | Prefer Media3 unless custom DSP requirements force a custom audio sink. |
| MPNowPlayingInfo / remote commands | Media3 `MediaSession` | Runs with playback service and system controls. |
| Background audio session | `MediaSessionService` foreground service | Required for reliable lock-screen/background playback. |
| Swift concurrency | Kotlin coroutines | Use structured concurrency and cancellation. |
| URLSession | Retrofit/OkHttp or Ktor | Share serializers and retry policy in network layer. |
| Keychain | Android Keystore-backed encrypted storage | Do not put tokens in Room/DataStore as plain text. |
| BG/app lifecycle sync | WorkManager | For reliable sync that survives process death/reboot. |
| Core Image/art cache | Coil + disk cache/custom artwork store | Keep stable artwork keys. |
| Accessibility modifiers | Compose semantics/content descriptions | Maintain 48dp touch targets and gesture alternatives. |

## 7. Proposed Room schema

Use UUID strings for cross-platform parity and server synchronization.

### `tracks`

```text
id TEXT PRIMARY KEY
relativePath TEXT
contentUri TEXT NULL
source TEXT
sourceRef TEXT NULL
title TEXT
artist TEXT
albumArtist TEXT NULL
album TEXT
genre TEXT
genreOverride TEXT NULL
autoGenre TEXT NULL
suggestedGenre TEXT NULL
genreSuggestionConfidence REAL NULL
genreSuggestionSource TEXT NULL
genreLookupKey TEXT NULL
genreLookupAt INTEGER NULL
language TEXT NULL
languageOverride TEXT NULL
serverLanguage TEXT NULL
year INTEGER NULL
trackNumber INTEGER NULL
durationMs INTEGER
artworkKey TEXT NULL
favorite INTEGER
addedAt INTEGER
codec TEXT NULL
sampleRate REAL NULL
bitDepth INTEGER NULL
bitRateKbps INTEGER NULL
eqGainsJson TEXT NULL
serverId TEXT NULL
serverKey TEXT NULL
songId TEXT NULL
lyricsHash TEXT NULL
```

### Additional tables

- `playlists` and `playlist_tracks(playlistId, trackId, position)`.
- `listen_sessions` with immutable metadata snapshots.
- `hidden_artists`.
- `artist_group_links`.
- `artist_images` and backdrop/framing settings.
- `sync_outbox` and `sync_mirrors`.
- `server_catalog_items`.
- `lyrics_cache`.
- `linked_folders` containing persisted tree URIs.

Do not store ordered track IDs as a comma-separated field on Android; a junction table with a position column is safer to query and migrate.

## 8. Android playback design

### Service ownership

Create a `SunPlaybackService : MediaSessionService` that owns:

- One ExoPlayer instance.
- One MediaSession.
- Queue/playlist state mirrored into Media3 `MediaItem`s.
- Audio focus and noisy-headset behavior.
- Playback notification and resumption.
- Error mapping and skip-on-failure policy.

The Activity connects using a `MediaController`. A `PlaybackRepository` translates controller callbacks into a `StateFlow<PlaybackState>` consumed by Compose.

### Media item identity

Use the queue-entry UUID as `MediaItem.mediaId`, and store the track UUID in `MediaMetadata.extras`. This preserves duplicate tracks in one queue and lets reordering address the exact entry.

### Source resolution

Define:

```kotlin
interface AudioSourceResolver {
    suspend fun resolve(track: Track): ResolvedMedia
}
```

Resolvers cover app-copied local files, persisted SAF URIs, Plex downloads/cache, Apple-equivalent Android source integrations, and media-server streaming URLs. Resolve immediately before enqueue/play if authorization URLs expire.

Apple provides a native MusicKit SDK for Android with subscriber authentication, library/catalog access, and playback. Treat it as a separate playback backend behind the same controller interface rather than assuming Apple Music items can always be handed to ExoPlayer. Music User Token handling on Android is manual, so keep developer-token creation on a trusted server and store user credentials with Keystore protection.

### Gapless and formats

Media3 supports playlists and many common formats, but verify every required codec/device combination. FLAC and common PCM containers are generally straightforward; ALAC and unusual CAF variants need explicit device/API testing. Preserve the iOS diagnostic sweep concept on Android: generated fixtures, mixed formats/sample rates, seek/end tests, memory monitoring, and automatic failure logs.

### Equalizer and visualizer

Start by evaluating Media3 audio processors or Android audio effects attached to the active audio session. Device/vendor implementations vary. Treat EQ and spectrum data as capabilities with a clear fallback rather than assuming identical AVAudioEngine behavior everywhere.

## 9. File access and metadata on Android

### Import versus linked folders

Provide two explicit choices:

- **Import a copy:** choose documents/tree, copy supported files into app-specific storage, then index them. This most closely matches iOS importing.
- **Link a folder:** persist read permission for a selected document tree and index by content URI without copying.

Never convert a SAF URI into a guessed filesystem path. Persist the URI grant and use `ContentResolver`/`DocumentFile`.

### Metadata extraction

Use Media3 metadata APIs, `MediaMetadataRetriever`, or a vetted tag library. Normalize all providers into a shared `ImportedMetadata` model before inserting Room records. Decode artwork with bounded target sizes and process large libraries in batches to avoid bitmap memory spikes.

### Scanning

- Foreground coroutine for a user-started small import.
- Foreground WorkManager job for large/long imports with progress notification.
- Unique WorkManager jobs for periodic linked-folder or server rescans.
- Store scan cursors/fingerprints so interrupted work can resume.

## 10. Shelf and disc UI in Compose

### Shelf

Implement the shelf as a custom `Layout` or Canvas-backed scene. Keep these values in a reusable geometry model:

- Case stack offset/pitch.
- Selected progress as a continuous float.
- Perspective/rotation/pull-out transform.
- Hit testing from tap position to item.
- Portrait/landscape rack bounds.

Use `Animatable` for settling and a decay animation for drag momentum. Key items by stable album/artist IDs, never list indices. Cache artwork loading and avoid decoding inside Canvas draw calls.

### Spinning discs

Use Canvas or layered Compose primitives. Drive rotation from playback position/time rather than an endlessly mutating timer so pause/resume and process restoration remain synchronized. Respect system reduced-motion settings.

Gesture arbitration should classify after a movement threshold:

- Very small displacement -> tap.
- Dominant horizontal displacement -> skip.
- Angular movement around center -> scrub.

Do not seek or pause playback at the first pointer-down event; wait until the gesture is classified. Expose separate semantic accessibility actions for play/pause, previous, next, and seek.

### Adaptive layouts

Use `WindowSizeClass` plus actual available bounds:

- Compact portrait: bottom tabs and horizontal mini player.
- Compact landscape: fixed top tabs; optional right mini player.
- Expanded width/foldable: list/detail or library/Now Playing panes.

Do not equate orientation with available width. Foldables, split screen, desktop mode, and tablets require constraint-driven behavior.

## 11. Metadata inference

Maintain one effective-genre function in the domain layer. Both UI and statistics must call it.

Automatic flow:

1. Select only tracks with missing/placeholder original genre and no user override.
2. Build a normalized artist/album/title fingerprint.
3. Check cached result/miss.
4. Query configured metadata providers sequentially with provider rate limits.
5. Save suggestion, confidence, source, and lookup timestamp separately.
6. Let the user approve, reject, or type a correction.
7. Never modify the original audio file automatically.

The current iOS code also contains automatic genre/language tagging services. Port them behind interfaces so on-device heuristics, MusicBrainz/iTunes metadata, and future audio classification can coexist.

## 12. Sync and offline behavior

Use Room as the source of truth. UI mutations update Room first and enqueue an outbox operation in the same transaction. A unique WorkManager sync job sends pending operations, receives remote changes, resolves conflicts, and advances mirror cursors.

Suggested conflict rules:

- Favorites: newest explicit user action wins.
- Playlist metadata: newest updated timestamp wins.
- Playlist membership/order: server-defined revision or operation sequence; avoid whole-list blind overwrite.
- Listen sessions: append-only by stable session UUID.
- Original file metadata: never overwritten by inferred metadata.
- User override: explicit override wins over automatic/provider data.

## 13. Security and privacy

- Keep server credentials/tokens in Keystore-backed encrypted storage.
- Enforce HTTPS except explicitly configured local-network development endpoints.
- Validate and canonicalize server URLs.
- Treat artwork, lyrics, file names, and metadata as untrusted input.
- Bound image sizes and network response sizes.
- Use parameterized Room queries.
- Do not log tokens, full authorization URLs, or private file paths.
- Give the user clear controls for linked-folder access and allow revocation.
- Do not upload audio for classification without an explicit, informed opt-in.

## 14. Recommended implementation order

### Milestone 1 — Local playback foundation

- Room Track/Playlist/ListenSession schema.
- SAF file/folder selection and copied import.
- Metadata/artwork extraction.
- Media3 playback service, MediaSession, notification, queue, repeat/shuffle.
- Basic Shelf list/grid and Now Playing.

Exit criteria: imported songs survive restart, play in background, respond to headset/notification controls, and restore queue/current position.

### Milestone 2 — Visual identity

- Physical rack scene and case animations.
- Disc scene, time ring, gestures, reduced motion.
- Portrait/landscape/foldable navigation.
- Mini player and appearance system.

### Milestone 3 — Library depth

- Artist-credit parsing, album ownership, groups/members.
- Search, genres, languages, hidden artists, duplicates.
- Playlist editing and Favorites.
- Statistics and listening rules.
- Lyrics and EQ.

### Milestone 4 — Sources and sync

- Linked-folder rescans.
- Plex and media-server catalogs/streaming/downloads.
- Quality replacement.
- Offline outbox and cross-device sharing.
- Metadata inference/review.

### Milestone 5 — hardening

- Database migrations/recovery.
- Large-library performance testing.
- Codec/device matrix.
- Accessibility and Dynamic Type/font-scale equivalents.
- Process death, offline, cellular, background restrictions, and low-storage tests.

## 15. Parity test checklist

### Library

- Import one file and nested folders; originals unchanged.
- Duplicate paths do not duplicate records.
- Embedded and folder artwork fallback order matches.
- Unknown genre/language remains visible.
- User overrides survive restart and do not change the file.
- Hidden artists are excluded only from intended global surfaces.

### Playback

- Play album from any track.
- Queue duplicates retain separate entries.
- Reorder/remove upcoming without interrupting current audio.
- Shuffle preserves current track.
- Repeat One applies to automatic completion; manual Next behaves intentionally.
- Background, lock screen, headset, Bluetooth, audio focus, and unplug events work.
- Rotation, split-screen, and fold/unfold do not restart playback.

### UI

- All controls remain fully visible within safe areas/insets.
- Portrait and landscape tab positions stay stable.
- Search clear button is fully tappable.
- Disc tap/swipe/scrub do not conflict.
- Queue/EQ/Lyrics fit without covering transport controls.
- Font scale 1.0–2.0 and TalkBack semantics remain usable.

### Data and sync

- Listening sessions save on track change, stop, background, and completion.
- Interrupted imports/downloads/sync resume safely.
- Outbox retries are idempotent.
- Server deletion/conflicts do not erase unrelated local data.
- Database migrations are tested from every released schema version.

## 16. Android-specific risks

1. **Background restrictions:** playback belongs in a MediaSessionService; sync belongs in WorkManager. Do not rely on Activity lifetime.
2. **Storage diversity:** SAF providers may be slow, remote, revoked, or inconsistent. Cache metadata and handle missing grants.
3. **Codec fragmentation:** test physical devices from multiple vendors and API levels.
4. **Audio effects:** EQ/visualizer support can vary. Design graceful fallbacks.
5. **Large artwork:** Compose recomposition plus oversized bitmaps can quickly exhaust memory; request bounded Coil sizes.
6. **Process death:** every important queue, preference, and navigation decision must be reconstructible.
7. **Foldables and desktop windows:** base adaptation on constraints/window classes, not a binary orientation flag.

## 17. Authoritative Android references

- [Compose state and unidirectional data flow](https://developer.android.com/develop/ui/compose/state)
- [State hoisting and ViewModels](https://developer.android.com/develop/ui/compose/state-hoisting)
- [Media3 playback app guide](https://developer.android.com/media/implement/playback-app)
- [Background playback with MediaSessionService](https://developer.android.com/media/media3/session/background-playback)
- [MediaSession playback control](https://developer.android.com/media/media3/session/control-playback)
- [Room persistence](https://developer.android.com/training/data-storage/room)
- [Storage Access Framework](https://developer.android.com/training/data-storage/shared/documents-files)
- [DataStore](https://developer.android.com/topic/libraries/architecture/datastore)
- [Persistent work with WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent)
- [MusicKit for Android overview](https://developer.apple.com/musickit/)
- [MusicKit user authentication](https://developer.apple.com/documentation/applemusicapi/user-authentication-for-musickit)

## 18. Source map for Android developers

Start with these iOS files when checking exact behavior:

- App composition/startup: `Music App/MyApp.swift`
- Root navigation/adaptation: `Music App/UI/RootView.swift`, `AdaptiveLayout.swift`
- Central model: `Music App/Models/Track.swift`, `LibraryModels.swift`
- Import/tagging/artwork: `Music App/Library/LibraryImporter.swift`, `TagReader.swift`, `ArtCache.swift`
- Library grouping: `LibraryCollections.swift`, `ArtistCredits.swift`, `HiddenArtists.swift`
- Playback: `Playback/MusicPlayer.swift`, `PlayerEngine.swift`, `QueueManager.swift`, `NowPlayingBridge.swift`
- Now Playing UI: `UI/Player/CDRackNowPlayingView.swift`, `Components/DiscView.swift`
- Shelf UI: `UI/ShelfView.swift`, `RackStackShelfScene.swift`, `RackStackProjection.swift`
- Lyrics: `Lyrics/LyricsStore.swift`, `LyricsProviders.swift`, `ServerLyrics.swift`
- Stats: `Stats/StatsRecorder.swift`, `ListeningTotals.swift`, `StatsSummary.swift`
- Sources: `Sources/TrackSources.swift`, `LinkedFolders.swift`, `MusicSourcesStore.swift`, `MediaServerStreaming.swift`
- Sync: `Sync/SyncEngine.swift`, `SyncWire.swift`, `ServerCatalog.swift`, `PlaylistMirror.swift`
- Theme: `Theme/CDRackTokens.swift`, `ThemeStore.swift`

Screenshots and recordings are indexed in the [capture manifest](Media/CAPTURE_MANIFEST.md). The manifest also records any capture-environment limitation so missing media is never mistaken for missing app functionality.
