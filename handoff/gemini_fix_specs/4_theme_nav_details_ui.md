# Theme, Navigation & Details UI Fixer

Implement all theme, core UI component, detail screen, and root navigation visual-glitch, layout, accessibility, state, and recomposition fixes in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these 12 files:
1. app/src/main/java/com/sunmusic/app/ui/theme/SunTheme.kt
2. app/src/main/java/com/sunmusic/app/ui/components/ArtworkViews.kt
3. app/src/main/java/com/sunmusic/app/ui/components/CallHoldNotice.kt
4. app/src/main/java/com/sunmusic/app/ui/components/MiniPlayerBar.kt
5. app/src/main/java/com/sunmusic/app/ui/components/PlaybackPosition.kt
6. app/src/main/java/com/sunmusic/app/ui/components/SunBottomBar.kt
7. app/src/main/java/com/sunmusic/app/ui/components/WideLayout.kt
8. app/src/main/java/com/sunmusic/app/ui/details/AlbumDiscHero.kt
9. app/src/main/java/com/sunmusic/app/ui/details/ArtistDetailScreen.kt
10. app/src/main/java/com/sunmusic/app/ui/details/CollectionDetailScreen.kt
11. app/src/main/java/com/sunmusic/app/ui/details/OpeningJewelCase.kt
12. app/src/main/java/com/sunmusic/app/ui/navigation/SunAppRoot.kt

Do NOT run ./gradlew (the parent agent will run builds and tests once all waves finish).

Shared API contracts with sibling agents:
- `PlaybackController` provides `pause()`, `resume()`, `moveUpcomingEntryById(fromEntryId: String, toEntryId: String)`, `previewEqBand(bandIndex: Int, gainDb: Float)`, `commitEqBands()`.
- `PlaybackProgress` has `val entryId: String? = null` as a 5th field.
- `NowPlayingOverlay` accepts optional named parameters at the end: `onPause: (() -> Unit)? = null`, `onResume: (() -> Unit)? = null`, `onMoveUpcomingById: ((String, String) -> Unit)? = null`, `onPreviewEqBand: ((Int, Float) -> Unit)? = null`, `onCommitEqBands: (() -> Unit)? = null`.
- `SunTheme.kt`: ADD `val accentInk: Color` to `SunColors` (keep all existing properties!).
- `PlaybackPosition.kt`: Keep existing `rememberLivePositionMs(progress: PlaybackProgress, everyFrame: Boolean = false, active: Boolean = true): State<Long>` AND ADD `rememberLivePositionMs(progressFlow: StateFlow<PlaybackProgress>, expectedEntryId: String? = null, everyFrame: Boolean = false, active: Boolean = true): State<Long>`.
- `WideLayout.kt`: Keep `AdaptiveSectionScope.item(column: SectionColumn = SectionColumn.LEFT, key: Any? = null, content: @Composable () -> Unit)` (default `key = null`).
- `ArtworkViews.kt`: Make `modifier: Modifier = Modifier` the first optional parameter of `SunBackgroundLayer` (all callers use named args) to clear Lint `ModifierParameter`.

Read each file carefully before editing and implement ALL of the following fixes:

### 1. `SunTheme.kt`:
- Change `LocalAppSettings` from `staticCompositionLocalOf` to `compositionLocalOf { AppSettings() }` (stops EQ/setting changes from invalidating the entire app!).
- Remember `buildSunColors(settings, isDark)` keyed on `(settings.paperPreset, settings.accentPreset, settings.shelfMaterial, isDark)` and remember `m3Scheme` keyed on `(colors, isDark)`.
- Add `SideEffect` updating system status & navigation bar icon contrast (`WindowInsetsControllerCompat(window, view).apply { isAppearanceLightStatusBars = !isDark; isAppearanceLightNavigationBars = !isDark }` using `LocalView.current` and unwrapping `ContextWrapper` to `Activity` safely when `!view.isInEditMode`).
- Add `val accentInk: Color` to `SunColors`: in light mode, darken `accent` (e.g., `lerp(accent, Color(0xFF1A1710), 0.45f)`) so text/icons on light `card`/`paper`/`accentSoft`/`pillDark` pass WCAG AA `>= 4.5:1`; in dark mode use `accent` (or brightened if needed). Also darken light-mode `mutedInk` (`Color(0xFF66685C)`), lighten dark-mode `mutedInk` (`Color(0xFF9C9E92)`), and lighten dark-mode `danger` (`Color(0xFFF26B5E)`).

### 2. `PlaybackPosition.kt`:
- Gate BOTH `rememberLivePositionMs` overloads with `LocalLifecycleOwner.current.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED)` so background/screen-off stops all `delay(250L)` / `withFrameMillis` wakeups!
- Compute initial state synchronously from `progress.positionAt(SystemClock.elapsedRealtime())` (and immediately update when `progress` changes, resetting to `0L` if `expectedEntryId != null && progress.entryId != null && progress.entryId != expectedEntryId`) to eliminate the 1-frame stale jump!
- Implement `rememberLivePositionMs(progressFlow: StateFlow<PlaybackProgress>, expectedEntryId: String? = null, everyFrame: Boolean = false, active: Boolean = true): State<Long>` using `collectLatest` inside `repeatOnLifecycle(Lifecycle.State.STARTED)` so callers don't recompose on every 500ms/60Hz progress emission!

### 3. `MiniPlayerBar.kt` & `CallHoldNotice.kt`:
- `MiniPlayerBar` & `VerticalMiniPlayerRail`:
  - Accept `active: Boolean = true` (default `true`) and pass it to `rememberLivePositionMs(progressFlow, expectedEntryId = playbackState.currentEntryId, everyFrame = false, active = active)` — also stop collecting `progressFlow.collectAsState()` directly in composition! Wait: check `MiniPlayerBar` signature in `SunAppRoot` and update both cleanly (pass `progressFlow: StateFlow<PlaybackProgress>` + `active: Boolean = !isNowPlayingOpen`).
  - Inset progress bar horizontally (`padding(horizontal = 18.dp)` in `MiniPlayerBar`, `padding(vertical = 18.dp)` in `VerticalMiniPlayerRail`) with rounded caps so 22dp corners NEVER clip the first/last 10% of playback!
  - Extract elapsed-time `Text` into its own tiny `@Composable` reading `livePosition` so the rest of `MiniPlayerBar` doesn't recompose every second!
  - Use consistent `durationMs` (prefer `playbackState.durationMs`).
  - Fix inverted dark-mode `"HELD BY CALL · RESUMES AFTER"` contrast (use `colors.accentInk` on light `pillDark` or high-contrast ink).
  - Add a compact `"HELD"` / `"CALL HOLD"` indicator in `VerticalMiniPlayerRail` when `playbackState.heldByCall` is true, and adapt art/button sizing on short `< 250.dp` heights so `SkipNext` never clips!
  - Pass `spotColor` alongside `ambientColor` on shadows, and add `Role.Button` semantics on custom clickable buttons.
- `CallHoldNotice.kt`: Use `Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }` and high-contrast `colors.accentInk` in light mode!

### 4. `SunBottomBar.kt`:
- Add `overflow = TextOverflow.Ellipsis, softWrap = false` on tab labels in `SunBottomBar` and `SunNavRail` (preventing mid-glyph clipping on narrow cover screens and scaled fonts).
- In `SunNavRail`, detect tight vertical height (`BoxWithConstraints`): omit text labels (icon-only with `contentDescription`) or tighten vertical padding when `maxHeight < 300.dp` so items never vertically clip in short landscape / split-screen!
- Fix TalkBack double-announcement (`Icon(contentDescription = null)` when paired with visible `Text`), add `Role.Tab` and `selected` semantics on tab items, remove redundant `onClickLabel` + `contentDescription` on `HeaderTabItem`, expand `HeaderTabItem` hit area cleanly, and pass `spotColor` alongside `ambientColor`.

### 5. `WideLayout.kt`:
- Add optional `key: Any? = null` to `AdaptiveSectionScope.item(...)`.
- Preserve scroll position & stay lazy across fold/unfold: use a **single** `LazyColumn(state = listState, ...)` in BOTH narrow and wide modes (emitting `SPAN` items as `item(key = ...)` and each grouped `LEFT`/`RIGHT` block as `item(key = "block_$blockIdx")` containing a 2-column `Row` — or if a side is empty, render only the non-empty column full width instead of wasting 50% empty space!).

### 6. `ArtworkViews.kt`:
- Fix `SunBackgroundLayer`:
  - Move `modifier: Modifier = Modifier` to first optional param (clears Lint `ModifierParameter`).
  - Add `.clipToBounds()` on the outer `Box` (eliminating the 9% scaled artwork smear protruding outside sliding `NowPlayingOverlay`!).
  - On API < 31 (`Build.VERSION.SDK_INT < Build.VERSION_CODES.S`), in `BackgroundStyle.ARTWORK` fall back to the rich palette radial gradient instead of showing raw unblurred cover art behind UI text!
  - Compute radial gradient radius inside `drawBehind` / `Canvas` from `size.maxDimension * 0.85f` (never hardcoded `1200f` raw px!).
  - In `BackgroundStyle.TEXTURE`, replace the 2,100–3,350 `drawCircle` loop with `Modifier.drawWithCache` building a cached `List<Offset>` and rendering with a single `drawPoints(points, PointMode.Points, ...)` call!
- Fix `PrintableCdrDisc`: scale horizontal padding (`size * 0.14f`), font size (`(size.value * 0.075f).coerceIn(6f, 13f).sp`, hiding text when `size < 64.dp`), and favorite heart icon (`size * 0.175f`) proportionally to `size` so `44.dp` discs in the Cover Style Picker render cleanly!
- Punch real transparent center spindle holes in `PrintableCdrDisc` & `StylizedCollectionDisc` using `.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }` + `drawCircle(Color.Black, radius = holeR, blendMode = BlendMode.Clear)` so underlying `CaseTray` hub teeth or page paper genuinely show through!
- Fix `abs(Int.MIN_VALUE)` in `StylizedCollectionDisc` (`(seed.hashCode().toLong().let { abs(it) } % 3).toInt()`), key `remember(artworkCache, artworkKey)` in `rememberArtworkBitmap`, and pass `spotColor` alongside `ambientColor`.

### 7. `OpeningJewelCase.kt`, `AlbumDiscHero.kt`, `CollectionDetailScreen.kt`, `ArtistDetailScreen.kt`:
- **`OpeningJewelCase.kt`:**
  - **CRITICAL RTL fix:** Set `contentAlignment = AbsoluteAlignment.TopLeft` on `BoxWithConstraints` so the jewel case never translates 100% off-screen in RTL locales!
  - Constrain width (`Modifier.widthIn(max = 460.dp)`) centered in a full-width wrapper, and reserve vertical padding proportional to lift (`half * 0.08f`) so `scale(1.12f)` and 3D rotation never clip against parent rounded corners!
  - Set `hasOpened = true` immediately when `open.animateTo(1f)` finishes (don't wait for the 2s `discSettle` spring!).
  - Use `.clearAndSetSemantics { contentDescription = ... }` on the jewel case visual, fix `"1 TRACK"` singular grammar, and compute max visible liner-note tracks cleanly using dp-capped text size so scaled fonts don't clip the booklet footer.
- **`AlbumDiscHero.kt`:**
  - Gate spinning on `spinning && settings.discSpinningEnabled && !settings.reducedMotion && !isNowPlayingOpen && !flight.isCarrying(collection.id)` (accept optional `isNowPlayingOpen: Boolean = false` param and pass it from `CollectionDetailScreen`/`SunAppRoot`).
  - Include `collection.id` in `LaunchedEffect` keys so changing albums never freezes rotation!
  - Clamp `dt = (now - last).coerceIn(0L, 100_000_000L)`.
  - Cap `side` cleanly in compact landscape (check `maxHeight` or `LocalConfiguration` / `min(maxWidth * 0.78f, 320.dp)` reduced on short screens so title/buttons/tracklist aren't pushed off-screen).
- **`CollectionDetailScreen.kt`:**
  - **CRITICAL Performance:** Virtualize the tracklist directly in `LazyColumn` using `item(key = "tray_header")`, `itemsIndexed(collection.tracks, key = { index, track -> "${track.id}#$index" })`, and `item(key = "tray_footer")` (styling rounded top/bottom card borders per item) instead of composing all N tracks inside one `item`!
  - Fix top bar `backLabel`: add `Modifier.weight(1f, fill = false)` to back `Row` and `maxLines = 1, overflow = TextOverflow.Ellipsis` on `Text`.
  - Fix playlist count badge clipping: remove `.clip(CircleShape)` from the outer `36.dp` badge-hosting `Box` (keep clipping on the inner icon circle only)!
  - Add `.verticalScroll(rememberScrollState())` to `showCoverStyleDialog`.
  - Fix `TrackRow`: `widthIn(min = 28.dp)` + `maxLines = 1, softWrap = false` for track numbers (no `"10\n0"` wrap); disable row `.clickable(enabled = !showReorderControls)` during reorder mode; move inline download to overflow menu (or show compact non-clickable badge if downloaded) to reclaim horizontal space on 320–360dp phones; filter `serverTracks.filter { it.relativePath.isBlank() }` for collection download; add `weight(1f, fill = false)` on artist chip `Text`; dim disabled Play/Shuffle buttons (`alpha = 0.4f`) when empty; use `colors.accentInk` on light surfaces/accentSoft for WCAG contrast; use `rememberSaveable` for `showDeleteConfirm`, `showRenameDialog`, `showCoverStyleDialog`, `reorderMode`, `nameInput`.
- **`ArtistDetailScreen.kt`:**
  - Fix top bar `backLabel` with `Modifier.weight(1f, fill = false)` + `maxLines = 1, overflow = TextOverflow.Ellipsis`.
  - Remove `.clip(CircleShape)` from the outer badge-hosting `Box` on featured-track playlist badges!
  - Fix `RelatedArtistChip`: give remove `Close` icon a proper padded touch hitbox (at least `28.dp`), add `Modifier.weight(1f, fill = false)` to `Text`, and visually distinguish/disable non-library links.
  - Remember album chunked rows keyed on `(artist.albums, isWide)` using 4 columns when `LocalWideLayout.current` else 2, and add stable keys to `items(...)`.
  - Combine avatar + camera badge into a single properly labeled clickable target with `colors.accentInk` contrast fixes.

### 8. `SunAppRoot.kt`:
- **CRITICAL Touch & TalkBack Leak:** When `isNowPlayingOpen` is `true`, add a pointer-consuming modifier on the `NowPlayingOverlay` host container AND apply `Modifier.semantics { if (isNowPlayingOpen) invisibleToUser() }` (or `hideFromAccessibility()`) on the underlying library `Box`!
- **CRITICAL `editTagsTrack` Race:** Inside `scope.launch`, await `container.libraryRepository.updateTrackMetadata(...)` FIRST, then check/await updated snapshot (or give `AlbumDetail`'s missing-album fallback a brief guard while `isUpdatingMetadata` is true) BEFORE calling `replaceTopRoute(...)` so editing album/artist tags NEVER kicks the user out of `AlbumDetail`!
- **Performance & Recomposition:**
  - Remember `headerTabPill` keyed on `(activeTab)`.
  - Remember `tracksById = remember(snapshot.allTracks) { snapshot.allTracks.associateBy { it.id } }` once at root instead of rebuilding `associateBy` on every recomposition in `PlaylistDetail`!
  - Remember derived `CollectionGroup`s (`AlbumDetail`, `FavoritesDetail`, `PlaylistDetail`) and `reviewTracks = remember(snapshot.allTracks) { snapshot.allTracks.filter { it.needsGenreReview } }`.
  - Pass `active = !isNowPlayingOpen` and `progressFlow = container.playbackController.progress` to `MiniPlayerBar` and `VerticalMiniPlayerRail`, and pass `isNowPlayingOpen` to `CollectionDetailScreen` -> `AlbumDiscHero`.
  - Pass the new optional callbacks (`onPause`, `onResume`, `onMoveUpcomingById`, `onPreviewEqBand`, `onCommitEqBands`) to `NowPlayingOverlay`.
- **Visual/Layout/Bug Fixes in `SunAppRoot.kt`:**
  - Remove the hardcoded personal Tailscale URL `"https://desktop-rft81k7.tail52dd24.ts.net"` (leave blank with a generic placeholder `"https://music.example.com"`).
  - Fix `showHiddenArtistsModal` (`Modifier.weight(1f)` + `maxLines = 1, overflow = Ellipsis` on artist name).
  - Fix protocol selector pills (`maxLines = 1, overflow = Ellipsis`).
  - Fix `showDuplicatesModal` row layout (put `Play` + `Remove` in a dedicated bottom action row so file paths aren't crushed to 90dp).
  - Replace non-lazy `Column(verticalScroll)` in `showGenreReviewModal` & `showPlaybackIssuesModal` with `LazyColumn(Modifier.heightIn(max = 360.dp))`!
  - Add `fillMaxWidth()` on `OutlinedTextField`s in `addToPlaylistTrack` and `editTagsTrack`.
  - Use `rememberSaveable` for dialog open flags & form strings where practical, and scope in-flight Save & Connect job in `showMediaServerModal` to the dialog's own `rememberCoroutineScope()` so dismissing cancels it; don't overwrite user edits if `serverConfig` re-emits while dialog is open.
  - Cancel/hide `DiscFlightOverlay` when `isNowPlayingOpen` becomes `true`.
  - Honor `settings.reducedMotion` in `NowPlayingOverlay`'s `AnimatedVisibility` (use `fadeIn()`/`fadeOut()` instead of `slideInVertically`/`slideOutVertically`).
  - Require `maxWidth >= 520.dp` for `COMPACT_LANDSCAPE` so portrait 50/50 split-screen stays cleanly in `PORTRAIT`.
  - Measure bottom chrome padding or scale cleanly for large fonts, add auto-dismiss/close action for `localStatusMessage`, fix `"1 SONG"` singular grammar, fix `onDeletePlaylist` race (capture target tab/playlist or let reactive check pop), and use `colors.accentInk` on light surfaces and `onCheckedChange = null` on Checkboxes inside toggleable rows.

Reply with a concise summary of all edits made.