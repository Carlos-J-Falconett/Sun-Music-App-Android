# Feature Screens UI Fixer

Implement all visual-glitch, layout-clipping, accessibility, and performance fixes across PlaylistsScreen, SearchScreen, SettingsScreen, and StatsScreen in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these 4 files:
1. app/src/main/java/com/sunmusic/app/ui/playlists/PlaylistsScreen.kt
2. app/src/main/java/com/sunmusic/app/ui/search/SearchScreen.kt
3. app/src/main/java/com/sunmusic/app/ui/settings/SettingsScreen.kt
4. app/src/main/java/com/sunmusic/app/ui/stats/StatsScreen.kt

Do NOT run ./gradlew (the parent agent will run builds and tests once all waves finish).

Shared API contracts with sibling agents:
- `SunColors` now provides `val accentInk: Color` (high-contrast accent for text/icons on light cards/surfaces; use `colors.accentInk` instead of raw `colors.accent` when drawing text/icons on light `card`/`paper`/`accentSoft`).
- `AdaptiveSectionScope.item(column: SectionColumn = SectionColumn.LEFT, key: Any? = null, content: @Composable () -> Unit)` accepts an optional `key: Any? = null` parameter — pass stable keys on all sections in `SettingsScreen` and `StatsScreen`!

Read all 4 files in full before editing and implement ALL of the following fixes:

### 1. `PlaylistsScreen.kt`:
- **Fix header overflow on 340–360dp phones & wide-mode `HeaderTabPillSlot` collision:**
  - Give the `"Playlists"` title `Modifier.weight(1f, fill = false)` with `maxLines = 1, overflow = TextOverflow.Ellipsis`.
  - Use concise button label `"New"` (instead of `"New playlist"`) when `isServerConfigured` or narrow width, with `maxLines = 1, softWrap = false`, so `"Playlists"` + `"Sync"` + `"New"` fit cleanly on 360dp phones with zero wrapping/clipping!
  - In wide mode (`LocalWideLayout.current`), lay out the header as a 3-slot `Row` (`Box(weight(1f), ContentStart)` for title, `HeaderTabPillSlot()` in center, `Row(weight(1f), Arrangement.End)` for actions) so the centered tab pill NEVER collides with title or action buttons even at 680dp or 1.3x–1.5x font scale!
- **Fix stretched `126×148dp` `PrintableCdrDisc`:**
  - Wrap each disc in `BoxWithConstraints(Modifier.fillMaxWidth())` and pass `size = minOf(maxWidth, 148.dp)` to `PrintableCdrDisc` so discs are ALWAYS 100% square circles on 310dp cover screens, 360dp phones, and 680dp 4-column wide screens!
- **Virtualize playlist rows in `LazyColumn`:**
  - Replace single `item { Column { rows.forEach ... } }` with `itemsIndexed(rows, key = { idx, row -> row.joinToString("_") { it.id } + "_$idx" })`.
- **Fix card subtitles & Create Playlist dialog:**
  - Add `maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center` on playlist card subtitle and `CollectionDiscColumn` subtitle.
  - Clear `newPlaylistName = ""` on dialog cancel/dismiss, disable `"Create"` button when `newPlaylistName.isBlank()`, add `fillMaxWidth()` + `KeyboardOptions(imeAction = ImeAction.Done)` + `KeyboardActions(onDone = ...)` to the text field.
  - Use `colors.accentInk` on light surfaces where appropriate.

### 2. `SearchScreen.kt`:
- **CRITICAL — Fix keyboard covering results & empty states:**
  - Apply `Modifier.imePadding()` to the screen's root `Column` (and ensure empty-state `Box` and `LazyColumn` sit above the IME cleanly).
  - Add `KeyboardOptions(imeAction = ImeAction.Search)` and `KeyboardActions(onSearch = { focusManager.clearFocus() })` to `BasicTextField`, and clear focus when tapping a search result or starting a list scroll.
- **Fix 120ms debounce lag on Favorite toggle & blank flash:**
  - Track `var lastDebouncedQuery by remember { mutableStateOf("") }`: only run `delay(120L)` inside `produceState` when `query != lastDebouncedQuery` (so `snapshot` updates like toggling Favorite update instantaneously!).
  - While debouncing from empty query (when `results.isEmpty && !resultsAreCurrent`), avoid flashing a blank empty list (show subtle searching text or keep previous prompt until ready).
- **Fix placeholder wrap, tap target, empty padding, touch targets & heart color:**
  - Add `maxLines = 1, overflow = TextOverflow.Ellipsis` on the search placeholder `Text`.
  - Keep full vertical padding inside `BasicTextField`'s `decorationBox` so the entire search bar is tappable.
  - Add `Modifier.padding(horizontal = 24.dp)` and `textAlign = TextAlign.Center` on empty states.
  - Increase row Favorite / Add-to-Playlist button touch targets (`40.dp` with spacing), use consistent red `Color(0xFFD93B30)` for active favorite heart (matching Now Playing) and `colors.accentInk` for playlist-in-use badge/tint!
  - Also ensure in wide mode the header coordinates cleanly with `HeaderTabPillSlot` if present.

### 3. `SettingsScreen.kt`:
- **CRITICAL — Fix `SegmentedPillRow` hard-clipping:**
  - Reduce `letterSpacing` to `0.2.sp` (or `0.sp`), add `Modifier.padding(horizontal = 4.dp)`, `overflow = TextOverflow.Ellipsis`, `textAlign = TextAlign.Center`, `maxLines = 1` on segment labels.
  - Use concise, clear segment labels that never clip on 310dp cover screens or 680dp 2-column cards (e.g., for Cellular hi-res: `"Ask Hi-Res"` / `"Always"` / `"Wi-Fi Only"`, for Library quality: `"320k MP3"` / `"Hi-Res FLAC"` — still crystal clear and fits comfortably everywhere!).
- **Fix 5 `PaperPreset` swatches overflowing cover screen:**
  - Give each `SwatchCircleItem` `Modifier.weight(1f)` (scaling circle cleanly `sizeIn(maxWidth = 42.dp, maxHeight = 42.dp).aspectRatio(1f)` with `maxLines = 1, overflow = TextOverflow.Ellipsis` on label) so all 5 swatches (`SAGE`, `CREAM`, `SAND`, `SLATE`, `IVORY`) fit cleanly even on 310dp cover screens!
- **Performance & Wide Header:**
  - Hoist `val (serverTrackCount, downloadedCount) = remember(snapshot.allTracks) { ... }` (fixing O(N) main-thread re-filtering on every progress tick!).
  - Pass explicit stable `key = "..."` to every `AdaptiveSections` `item(...)` call!
  - In wide mode, lay out the Settings header cleanly alongside `HeaderTabPillSlot` without overlap.
- **UX, Protocol Accuracy & Accessibility:**
  - Show protocol-appropriate descriptions (only show `/api/items` and `${serverConfig.libraryQuality.wireValue}` when `serverConfig.protocol == MediaServerProtocol.SUN_SERVER`; show clean protocol-specific text for Subsonic/Jellyfin/Plex).
  - Wrap `ShelfStyle` radio list in `Modifier.selectableGroup()`.
  - Make the entire `SettingsToggleRow` toggleable (`.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)` with `Switch(checked = checked, onCheckedChange = null)` so TalkBack sees one clean control and tapping the whole row toggles it!).
  - Dim and disable visualizer sub-options (style radios & color mode) when `!settings.visualizerEnabled`.
  - Enlarge and space Linked Folder `Rescan` and `Unlink` buttons (`40.dp` with `6.dp` gap) and show a quick confirmation dialog before unlinking a folder!
  - Use `colors.accentInk` on light cards for high contrast.

### 4. `StatsScreen.kt`:
- **Fix heatmap month label collisions (`NOV`/`DEC`) & vertical clipping:**
  - Measure/space month labels with a minimum horizontal gap (e.g. `minGapDp = 28.dp`), skipping any trailing/crowded label whose `xOffset < lastPlacedX + minGapDp` so labels NEVER overlap into an unreadable smear on 310–360dp phones or 680dp 2-column layouts!
  - Replace fixed `.height(14.dp)` on the month-label `Box` with `heightIn(min = 16.dp)` so scaled fonts never clip vertically.
- **Fix `MetricTile` clipping `"SONGS PLAYED"` & wrapping 5-digit values:**
  - Use `padding(horizontal = 10.dp, vertical = 14.dp)`, reduce label `letterSpacing` to `0.3.sp` with `maxLines = 1, overflow = TextOverflow.Ellipsis`, and format large counts cleanly (`>= 10_000` -> `12.3k`) with `maxLines = 1, softWrap = false` so tiles stay single-line and even-height!
- **Fix `RankedBarCard` count wrapping & missing `stat.subtitle` on `TOP TRACKS`:**
  - Replace fixed `.width(28.dp)` on play count with `widthIn(min = 32.dp)` + `maxLines = 1, softWrap = false, textAlign = TextAlign.End`.
  - Use flexible proportional width (`Modifier.weight(0.45f)` for title/subtitle column, `Modifier.weight(0.55f)` for bar track) instead of hardcoded `126.dp` so bars still have room on 310dp cover screens!
  - Render `stat.subtitle` (artist name) underneath `stat.name` in subtle secondary text whenever `!stat.subtitle.isNullOrBlank()` (so `TOP TRACKS` shows track title + artist!).
- **Performance & Wide Header:**
  - Compute `StatsCalculator.compute(...)` asynchronously off the Main thread via `produceState` on `Dispatchers.Default` (with synchronous fast fallback / remembering initial value when sessions list is small, or smooth update without main-thread hitch on 5,000+ sessions!).
  - Pass stable `key = "..."` to every `AdaptiveSections` `item(...)` call!
  - Lay out the Stats header cleanly with `HeaderTabPillSlot` in wide mode (3-slot `Row` so title + timeframe selector never collide with the pill).
  - Use `colors.accentInk` for text links/badges on light cards (`SHOW ALL`, selected heatmap readout).

Reply with a concise summary of all edits made.