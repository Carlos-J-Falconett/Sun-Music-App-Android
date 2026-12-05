# NowPlaying UI & Animations Fixer

Implement all Now Playing visual-glitch, gesture, animation, layout, and rendering-performance fixes in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these 6 files:
1. app/src/main/java/com/sunmusic/app/ui/nowplaying/DiscStageView.kt
2. app/src/main/java/com/sunmusic/app/ui/nowplaying/EqualizerPanel.kt
3. app/src/main/java/com/sunmusic/app/ui/nowplaying/LyricsPanel.kt
4. app/src/main/java/com/sunmusic/app/ui/nowplaying/NowPlayingCoverColors.kt
5. app/src/main/java/com/sunmusic/app/ui/nowplaying/NowPlayingOverlay.kt
6. app/src/main/java/com/sunmusic/app/ui/nowplaying/QueuePanel.kt

Do NOT run ./gradlew (the parent agent will run builds and tests once all waves finish).

Shared API contracts with sibling agents:
- `ArtworkCache.peekArtworkAccent(key: String?): Color?` is available!
- `SunColors` has `val accentInk: Color` (update `accentInk` alongside `accent` in `NowPlayingCoverColors.withCoverButtons`!).
- `PlaybackProgress` has `val entryId: String? = null`.
- `rememberLivePositionMs(progressFlow: StateFlow<PlaybackProgress>, expectedEntryId: String? = null, everyFrame: Boolean = false, active: Boolean = true): State<Long>` is available in `com.sunmusic.app.ui.components`!
- Keep `NowPlayingOverlay`'s existing parameters 100% compatible AND add these optional defaulted parameters at the end:
  - `onPause: (() -> Unit)? = null`
  - `onResume: (() -> Unit)? = null`
  - `onMoveUpcomingById: ((String, String) -> Unit)? = null`
  - `onPreviewEqBand: ((Int, Float) -> Unit)? = null`
  - `onCommitEqBands: (() -> Unit)? = null`

Read all 6 files in full before editing and implement ALL of the following fixes:

### 1. `DiscStageView.kt`:
- **CRITICAL Gesture 1 — Stop neighbour discs intercepting taps/holds on the upper half of the active front CD:**
  - Remove `.clickable` from the neighbour disc `Box` items!
  - Handle taps on visible `prevSlot` / `nextSlot` discs directly inside the stage's single `pointerInput` block: ONLY when `downRadius > activeDiscPx / 2f + 4.dp.toPx()` (outside the hero disc!) and hit-testing circular distance to `prevSlotCenter` / `nextSlotCenter` (`<= neighbourDiscRadiusPx`).
- **CRITICAL Gesture 2 — Fix `startedOnRing` capturing outer 18dp of the CD:**
  - Set ring inner radius strictly OUTSIDE the CD rim (`val ringInner = activeDiscPx / 2f + 2.dp.toPx()`, `val ringOuter = ringRadiusPx + 24.dp.toPx()`), so touching anywhere inside the CD works cleanly for tap-to-play/pause, swipe-to-skip, and hold-to-spin!
  - Allow clean tap directly on the progress ring band to seek immediately to that angle, and start ring `SCRUB` drag smoothly without dead code.
- **CRITICAL Gesture 3 — Fix `SPIN` / `SWIPE` / `flingJob` cancellation & state leaks:**
  - Wrap `awaitEachGesture` cleanup in `try { ... } finally { ... }` so if `pointerInput` restarts or cancels mid-gesture, `isDragging` resets to `false`, `spinPreviewMs = null`, `spinDirection = 0`, `queueScroll` snaps cleanly, and playback resumes if `resumeAfter` was set.
  - Cancel `flingJob` immediately at the top of `awaitEachGesture` on any new touch, AND inside a `LaunchedEffect(track?.id, isObscured)` / `DisposableEffect` when track changes or stage is obscured!
  - Accept optional `onPause: (() -> Unit)? = null` and `onResume: (() -> Unit)? = null` and use them for spin pause/resume (falling back to checking `playbackState.isPlaying` + `onTogglePlayPause()` only if null) so coasting/cancelling NEVER accidentally toggles a newly playing track to paused!
  - Handle 1-frame fast flicks cleanly (when movement exceeds slop inside `withTimeoutOrNull`, immediately set `mode = SWIPE` and consume instead of breaking with `UNDECIDED`).
  - Use density-aware `viewConfiguration.touchSlop` (never raw `16f`/`22f` pixels!), track the initial pointer ID `it.id == down.id` (ignoring multi-touch secondary fingers!), reset `spinVelocity = 0f` when entering the spindle deadzone, clamp `spinDegrees` to the exact `0L..durationMs` range (eliminating dead zones past track start/end!), clamp ring `SCRUB` across the 12 o'clock seam (`abs(next - prev) > 0.5f` clamps to `0f` or `1f` instead of wrapping!), and throttle ring `SCRUB` `onSeekFraction` calls to ~32ms with local scrub preview (committing exact fraction on finger release!).
  - Avoid `scope.launch { queueScroll.snapTo(...) }` races on every move event — snap synchronously inside `pointerInput`'s coroutine!
- **CRITICAL Performance — Optimize `CircularVisualizerCanvas` (145 native Shaders/frame -> 3 batched draws!):**
  - Remember `PathEffect` and `Stroke` instances outside `Canvas` (or via `drawWithCache`).
  - Pre-allocate 3 reusable `Path` objects (`outerPath`, `midPath`, `corePath`) and combine all 48 flames' outer silhouettes into `outerPath`, all 48 mid tongues into `midPath`, and all 48 cores into `corePath`.
  - Draw each batched `Path` ONCE using a cached radial gradient centered at `center` spanning `ringRadius..maxOuterReach` (rebuilt only when `center`, `ringRadius`, or `effectColor` changes) — slashing 144 native `LinearGradient` allocations + 144 `drawPath` calls per frame down to **3 draws and 0 per-frame shader allocations**!
  - Cap candle flame heights and Layer D sparks strictly inside `maxFlameReach` (`flameHeight + sparkDist <= maxFlameReach`) so flames NEVER overlap header/metadata or clip off screen! Reduce `heroCenterOffsetYPx` when `maxHeight` is compact so the bottom never clips, and clamp `wideLabelY` within bounds.
- **CRITICAL Animation — Fix `dropIn` stuck invisible, 20dp swipe-release vertical teleport jump, old-song angle snap, & hub fade-out:**
  - Key the queue transition `LaunchedEffect` on `playbackState.currentEntryId` and structural entry IDs `queue.map { it.first.entryId }` (NOT full `Track` objects, so tapping Favorite never aborts transitions!). In the `newEntryId == settledEntryId` branch, always ensure `if (dropIn.value < 1f) dropIn.animateTo(1f, ...)`!
  - Eliminate the 20dp vertical teleport jump on swipe release: only apply orbital `arc` during programmatic skips (or smoothly blend `arcWeight` from `0f` when transitioning from drag), and lock `motionDirection` to the transition's initial sign so spring overshoot never inverts the arc!
  - Update `lastRestingSpin[0]` whenever `isCurrent` (not only `isConveyorResting`) so dragging doesn't snap the outgoing disc back to an old angle.
  - Keep `lastHubFeedbackIcon` separate from `showHubFeedback: Boolean` so the center-hub feedback badge fades out smoothly instead of popping blank on frame 0!
  - Punch a real transparent spindle hole in `CdDiscGraphic` (using `Path` with `PathFillType.EvenOdd` or `CompositingStrategy.Offscreen` + `BlendMode.Clear`) so `ModulateAlpha` on neighbour/fading discs never bleeds artwork through the spindle hole, and cache `CdDiscGraphic`'s sheen gradient & groove strokes in `drawWithCache`!
  - Support `RepeatMode.ALL` wrap visual continuity (render wrapped virtual neighbour disc when `repeatMode == RepeatMode.ALL && queue.size > 1`), and pause heavy visualizer frames when `isObscured == true` (even in wide mode when covered by 88% opaque panel).
- **Recomposition fixes:**
  - Pass `flameExpansionProvider = { flameExpansionState.value }` instead of raw `Float` into `CircularVisualizerCanvas`.
  - Isolate the `spinPreviewMs` pill and wide elapsed-time readout into tiny child `@Composable`s so reading them does NOT recompose the discs or visualizer!
  - Apply `ringSwapScale` in `.graphicsLayer` rather than `.scale(...)` in composition.

### 2. `NowPlayingOverlay.kt`:
- **CRITICAL Recomposition Fix:** Remove `progressFlow.collectAsState()` from `NowPlayingStageBox`! Pass `progressFlow` directly to `rememberLivePositionMs(progressFlow, expectedEntryId = playbackState.currentEntryId, everyFrame = ..., active = ...)` inside `DiscStageView` and `LyricsPanel` (and inside a tiny isolated progress-reader composable if needed), stopping the 500ms/60Hz recomposition storm across Queue, EQ, and Lyrics!
- Fix `LyricsPanel` frame rate: set `everyFrame = lyricsDoc?.timing == "word"` (NOT `isSynchronized == true`!).
- Remove `swipeModifier` from wrapping `NowPlayingStageBox` (which broke `DiscStageView` fast flicks and caused accidental skips while scrolling Queue/Lyrics!) — attach horizontal swipe only to `TrackMetadataBlock` (with `rememberUpdatedState` for callbacks) or disable when `panelMode != DISCS`.
- Track `var isLoadingLyrics by remember(track?.id, track?.lyricsHash) { mutableStateOf(track != null) }` and pass `isLoading = isLoadingLyrics` to `LyricsPanel` so `"No lyrics found"` never flashes while loading!
- Hoist `val coverAccent = rememberCoverAccent(track, artworkCache)` once in `NowPlayingOverlay` and pass `resolvedCoverAccent` down to `DiscStageView` so it's never computed twice!
- Make the compact-landscape right column scrollable (`verticalScroll(rememberScrollState())`) so `CallHoldNotice` + long titles + playlist pill never clip on short heights, and allow `ModeSwitcherBar(vertical = true)` to compress/scroll gracefully on short wide heights.
- Wire new optional callbacks (`onPause`, `onResume`, `onMoveUpcomingById`, `onPreviewEqBand`, `onCommitEqBands`) cleanly to `DiscStageView`, `QueuePanel`, and `EqualizerPanel`.

### 3. `EqualizerPanel.kt`:
- **CRITICAL Performance & Layout Fix:**
  - Replace the rotated Material 3 `Slider` (which caused 44dp thumbs to collide horizontally across 24–28dp columns AND hardcoded 130dp height clipping in compact landscape!) with a sleek, native vertical `EqBandFader` built with `Canvas` + `pointerInput` (`detectVerticalDragGestures` + `detectTapGestures`) that fills `Modifier.weight(1f).fillMaxWidth()` cleanly in BOTH compact landscape AND wide layouts, with a crisp tactile thumb (`14.dp` visual, full column touch hitbox) and zero cross-band collision!
  - Maintain local `draftGains` while dragging so dragging updates DSP immediately via `onPreviewBand(idx, gain)` (or `onChangeBand` fallback) and commits to DataStore/Room ONLY on finger release (`onCommitBands()`) — eliminating both the 120Hz DataStore full-app recomposition storm AND slider thumb snap-back jitter!
  - Fix dB value & frequency label wrapping: `letterSpacing = 0.sp, maxLines = 1, softWrap = false`.
  - Dim & disable preset chips when `!enabled` (or enable EQ smoothly when tapped — dimming when `!enabled` matches slider disabled state clearly), and add `toggleable(role = Role.Switch)` semantics on `"Save for this song"`.

### 4. `LyricsPanel.kt`:
- Accept `isLoading: Boolean = false` and show a clean subtle `"Loading lyrics..."` state while loading.
- Keep `fontWeight` constant within the active line (`FontWeight.Bold`) so words NEVER jump across line wraps mid-singing!
- Isolate per-word progress animation into a tiny per-word composable using `.graphicsLayer { val s = 1f + 0.03f * sin(PI * p); scaleX = s; scaleY = s }` (smoothly animating without changing the modifier chain or recomposing the whole `FlowRow` at 120fps!).
- Reset scroll to top on track change (`LaunchedEffect(lyrics?.trackId, lyrics?.contentHash) { listState.scrollToItem(0) }`).
- Track user drag via `listState.interactionSource` and pause auto-scroll for 4 seconds after manual scrolling so it stops fighting the user!
- Center the active lyric using viewport height (`listState.animateScrollToItem(activeIdx, scrollOffset = -(viewportHeight / 3))`) instead of hardcoded `(activeIdx - 2)` which pushed active lines off the bottom in compact landscape!
- Add stable `LazyColumn` keys (`key = { idx, line -> "${lyrics.trackId}_${idx}_${line.startMs}" }`), guard blank `sourceName`, and clean up dead `isPast` branch.

### 5. `NowPlayingCoverColors.kt`:
- Use `artworkCache.peekArtworkAccent(track.artworkKey) ?: fallback` as the initial value of `produceState` (eliminating the 1–2 frame wrong-color flash on every track switch!).
- Fix `onCover` contrast calculation using WCAG contrast ratio against `#1A1A1A` vs `Color.White` (proper ~0.179 luminance threshold instead of `0.5f`).
- In `withCoverButtons`, nudge `accent` away from `card` luminance when contrast against `card` is `< 3.0f` (preventing invisible black-on-dark or white-on-light active buttons!), and also update `accentInk` with guaranteed `>= 4.5f` contrast against `card`/`paper`!

### 6. `QueuePanel.kt`:
- Accept optional `onMoveUpcomingById: ((String, String) -> Unit)? = null` and use it when provided (passing `entry.entryId` and neighbor `entryId` so reordering NEVER moves the wrong queue item when deleted tracks exist!).
- Enlarge Move Up / Move Down / Remove icon buttons (`36.dp` with spacing and extra `6.dp` separation before destructive `Close`).
- Give the header row a fixed minimum height (`36.dp`) so tapping `"Clear"` doesn't jump the layout vertically.
- Add `Modifier.animateItem()` on queue items so reordering animates smoothly!

Reply with a concise summary of all edits made.