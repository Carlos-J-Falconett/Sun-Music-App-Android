# Shelf & CD Wallet UI Fixer

Implement all Shelf, CD Wallet, Page Bend, DiscFlight, Fold, and RackGeometry crash, visual-glitch, gesture, and performance fixes in /home/carlosfalconett/AndroidStudioProjects/Sun_Music_App.

STRICT FILE OWNERSHIP — ONLY edit these 9 files:
1. app/src/main/java/com/sunmusic/app/ui/shelf/CdWalletShelf.kt
2. app/src/main/java/com/sunmusic/app/ui/shelf/DiscFlight.kt
3. app/src/main/java/com/sunmusic/app/ui/shelf/RackGeometry.kt
4. app/src/main/java/com/sunmusic/app/ui/shelf/ShelfFold.kt
5. app/src/main/java/com/sunmusic/app/ui/shelf/ShelfScreen.kt
6. app/src/main/java/com/sunmusic/app/ui/shelf/ShelfStyles.kt
7. app/src/main/java/com/sunmusic/app/ui/shelf/WalletMaterials.kt
8. app/src/main/java/com/sunmusic/app/ui/shelf/WalletPageBend.kt
9. app/src/main/java/com/sunmusic/app/ui/shelf/WalletTapeList.kt

Do NOT run ./gradlew (the parent agent will run builds and tests once all waves finish).

Shared API contracts with sibling agents:
- `SunColors` now provides `val accentInk: Color` (use `colors.accentInk` for high-contrast text/icons on light cards).
- Keep `PictureDisc` signature in `WalletMaterials.kt` backward-compatible for `AlbumDiscHero.kt` and `DiscFlight.kt`! Also ensure `PictureDisc` punches a real transparent center spindle hole (using `CompositingStrategy.Offscreen` + `BlendMode.Clear` or even-odd clip) so it never stamps a dark charcoal `PageNylon` dot in the middle of light-theme `AlbumDiscHero`!
- Keep `DiscFlightState` / `LocalDiscFlight` / `discLandingSite` / `DiscFlightOverlay` backward compatible for `SunAppRoot` and `AlbumDiscHero`.
- Keep `ShelfScreen` signature backward compatible for `SunAppRoot`.

Read all 9 files in full before editing and implement ALL of the following fixes:

### 1. `WalletTapeList.kt`:
- **CRITICAL Crash Fix — Duplicate `LazyColumn` key `"divider-#"`:**
  Make `TapeEntry.Divider` include an occurrence index (`data class Divider(val letter: String, val occurrence: Int) { override val key = "divider-$letter-$occurrence" }`) so libraries containing both numeric (`"1989"`) and accented/non-ASCII (`"Été"`, Japanese, etc.) titles NEVER crash with `IllegalArgumentException: Key "divider-#" was already used`!
- **Fix `QueueSwipeBox`:**
  - Fix stale `pointerInput(Unit)` closure: key `pointerInput(width)` on `width` and wrap `onSwipeRight`/`onSwipeLeft` in `rememberUpdatedState`.
  - Fix dropped 120Hz/240Hz drag deltas: track a local `var dragX` accumulator during the drag loop and snap/update cleanly (using `dragX` for threshold/release checks instead of reading stale `offset.value`!).
  - Stop per-frame full-row recomposition: DO NOT read `val x = offset.value` in `QueueSwipeBox`'s main composition scope — derive discrete state (`derivedStateOf { ... }`) for the swipe underlay (`NONE`, `QUEUE`, `PLAY_NEXT`, `armed`) and read `offset.value` only inside `.offset { IntOffset(offset.value.roundToInt(), 0) }`!
  - Inset/shape the colored swipe underlay slightly (`padding(vertical = 3.dp, horizontal = 2.dp)`) so straight rectangular corners don't peek awkwardly out behind the crooked zigzag `TapeShape` strip!
- Isolate `activeLetter` read inside a tiny wrapper composable around `TapeAlphabetScrubber` so scrolling across letter boundaries doesn't recompose the entire `WalletTapeList`.

### 2. `WalletMaterials.kt`:
- **CRITICAL Zero/Tiny-Size Crash Fixes:**
  - Early-return in `drawPaddedNylon`, `drawZip`, `drawStitching`, and `drawSleevePlastic` when `size.minDimension <= 1f` or `size.width <= inset * 2f || size.height <= inset * 2f`.
  - In `drawZip`: guard `if (length > 2f)` before `(length * f).coerceIn(1f, length - 1f)`.
  - In `drawPaddedNylon`: guard `radius = (maxOf(size.width, size.height) * 0.75f).coerceAtLeast(1f)`.
- **Performance (`drawWithCache`):**
  - Convert heavy drawing helpers (`WalletCoverShell`, `BindingStrip`, `PictureDisc`, sleeve plastic overlay) to use `Modifier.drawWithCache` so `Path`, `PathMeasure`, `stampedPathEffect`, `Stroke`, and `Brush` instances are cached per `size` instead of reallocated via JNI on every animation frame!
  - Share a single remembered weave `ImageBitmap` / `ShaderBrush` (e.g., cached at top-level or passed down) instead of creating duplicate weave bitmaps per `WalletHalf`/`WalletPage`.
- **Visual Glitches:**
  - Clip `drawSleevePlastic` glare inside `drawRoundRect(..., cornerRadius = CornerRadius(corner))` so sharp translucent corners never leak outside rounded pockets.
  - Fix `PictureDisc` center spindle hole: punch a true transparent hole (using `CompositingStrategy.Offscreen` + `BlendMode.Clear`) instead of painting opaque `PageNylon` so it looks authentic both on the dark nylon wallet AND on light paper in `AlbumDiscHero`!
  - Fix `TapeShape` zigzag depth to scale with density/height (`(size.height * 0.09f).coerceAtMost(size.height * 0.14f)`) instead of raw `6f` pixels.
  - Fix `abs(Int.MIN_VALUE)` in tape tilt (`(seed.hashCode().toLong().let { abs(it) } % 9).toInt()`).
  - Fix `drawStitching` corner radius and ensure `WalletCoverShell` pull-tab doesn't overlap `WalletCoverBackdrop` content.

### 3. `WalletPageBend.kt`:
- **CRITICAL Zero-Size & Performance Fixes:**
  - Accept `progress: () -> Float` lambda instead of raw `Float` (and read `progress()` ONLY inside `Canvas` DrawScope!) so page turns NEVER recompose `OpenWallet` or any `WalletPage` per frame!
  - Guard `if (w <= 1f || h <= 1f) return@Canvas` and skip `layer.record` when `size.width < 1f || size.height < 1f`.
- **HIGH Visual Glitches:**
  - **Fix cast shadow flipping/vanishing mid-turn:** Extend the feather outward in the direction of `reach` (`val pad = 28f * density; val edge = (spinePx + s * (if (reach >= 0f) reach + pad else reach - pad)).coerceIn(0f, size.width)`) so the shadow smoothly follows the turning leaf across both halves without flipping to the vacated side or disappearing at `reach == -28dp`!
  - **Fix translucent grey/white ghost bands over 13dp binding gutter & rounded corners:** Accept `gutterPx: Float` (or `gutter: Dp`) and `cornerRadius: Dp = 6.dp`, and restrict/clip the `shade` and `gleam` rects strictly to the actual page area (excluding the transparent spine gutter and clipping rounded corners) so no grey/white band swings across the stitched binding!
  - **Fix 90° jitter, seam cracks, & missing back-side gleam:** Compute `tx` consistently with `k = abs(c).coerceAtLeast(0.002f)`, scale strip overlap inversely (`val pad = (0.6f / k).coerceAtMost(strip * 0.5f)`), apply `pad` to `shade`/`gleam` rects as well, and use `abs(sin(2f * th))` for specular gleam across both sides of the curl!

### 4. `CdWalletShelf.kt`:
- **CRITICAL 1 — Fix EVERY disc rotated +28° crooked at rest!!**
  Replace `(slide - 1f).coerceAtLeast(-1f) * -28f` with `slide * (1f - slide) * -28f` (evaluates to **`0f` at rest** `slide == 0f`, wobbles smoothly during pull-out and spring overshoot!) and guard `disc.toPx().coerceAtLeast(1f)`.
- **CRITICAL 2 — Fix broken page-turn swipe when `perPage` changes:**
  Use `val turn = remember { Animatable(0f) }` (NOT keyed on `perPage`!), keep a `LaunchedEffect(perPage) { turn.snapTo(0f) }` if needed, and wire `pointerInput(Unit)` using `rememberUpdatedState` for `spreadCount`, `pageWidthPx`, `finishTurn`, and `settings.reducedMotion`!
- **CRITICAL 3 — Fix zero/negative `pageW`/`pageH` crash:**
  Require minimum dimensions for `OpenWallet` (`val twoPage = ((fold?.vertical == true && maxWidth >= 420.dp) || maxWidth >= 600.dp) && maxHeight >= 220.dp`), and `.coerceAtLeast(1.dp)` on `pageW`, `pageH`, `cellW`, `cellH`, `disc` (and ensure `perPage >= 1`).
- **HIGH — Fix 3 stacked z-index & clipping bugs:**
  1. Raise held disc above PVC pocket: `.zIndex(if (pulled || held) 3f else 1f)`.
  2. Hoist `heldIdx` to `WalletPage` so both the active `Row` and the single `.zIndex(...)` on `WalletSleeve` elevate above neighboring sleeves and lower rows (never chain two `.zIndex` modifiers where outer `0f` overrides inner `2f`!).
  3. Apply `.clip(RoundedCornerShape(6.dp))` ONLY to `WalletPage`'s background nylon layer — NOT the outer container holding the sleeves — so top-row pulled discs and side-slid song discs NEVER get sliced in half at page borders!
- **HIGH — Disable live hit-testing on `BendingLeaf`'s offscreen recording boxes:**
  Pass `onTap = {}` and `songActions = null` into `leafPage` (and skip `.clickable`/`.pointerInput` when disabled) so invisible turning leaves at `zIndex(2f)` NEVER intercept clicks/long-presses!
- **HIGH — Kill per-frame recomposition storms:**
  - Derive discrete `val turnDir by remember { derivedStateOf { when { turn.value > 0f -> 1; turn.value < 0f -> -1; else -> 0 } } }` in `OpenWallet` and pass `progress = { turn.value }` to `BendingLeaf` so `OpenWallet`, `WalletHalf`, and `WalletPage` NEVER recompose per frame during page turns!
  - Pass `slide: () -> Float` into `WalletSleeve`'s `graphicsLayer` instead of reading `slide.value` in `rememberDiscPull` composition!
  - Replace `heldX.value` read in `WalletSleeve` composition with `derivedStateOf` discrete label state (`IDLE`, `QUEUE`, `PLAY_NEXT`).
  - Key `heldX`, `held`, `done` on `item?.id` and use `rememberUpdatedState(onSlideAway)` + `pointerInput(item.id, disc)` so page flips never leak `"QUEUED"` banners onto unrelated songs!
- **MEDIUM — Fix `finishTurn`, `WalletLetterTabs`, `rememberDiscPull`, fold hinge width:**
  - Track/cancel a single `var turnJob: Job?` in `OpenWallet`, bounds-check `direction` before animating, scale tween duration proportionally to remaining distance `((1f - abs(turn.value)) * 320).roundToInt().coerceIn(80, 320)`, and eliminate composition-time `spread` mutation (use `safeSpread` + `LaunchedEffect`).
  - In `WalletLetterTabs`: add vertical drag scrubbing (consuming drag events so `OpenWallet` doesn't hijack it!), prefer `pageOf(spread, false)` for `activeLetter`, and avoid overlapping the page/fanned edges with negative `-4.dp` offset.
  - In `rememberDiscPull`: clear detached/stale `discs` entries on spread/item changes, use `items.getOrNull(idx)` with `rememberUpdatedState`, and launch `DiscFlight` from unrotated center/size (`localToWindow(Offset(size.width / 2f, size.height / 2f))` ± `size / 2f`) instead of rotated AABB `boundsInWindow()`!
  - Respect `fold.hingeWidthDp` (`val gutter = maxOf(WalletGutter, (fold?.hingeWidthDp ?: 0.dp) + 8.dp)`).

### 5. `DiscFlight.kt` & `ShelfFold.kt`:
- **`DiscFlight.kt`:**
  - Cache `lastValidTo: Rect?` per `trip`: if `landing` detaches mid-flight (Back pressed or scrolled off), keep flying smoothly to `lastValidTo` (or fade out) instead of teleporting backward to `trip.from`!
  - Keep the outer full-size coordinate tracker mounted outside `val trip = flight.trip ?: return` so `origin` is ALREADY known on Frame 1 in split-screen/multi-window (no Frame-1 jump!).
  - Replace per-frame `.layout { measurable.measure(Constraints.fixed(side, side)) }` with single-size measurement + pure `.graphicsLayer { translationX = ...; translationY = ...; scaleX = ...; scaleY = ... }`!
  - Add `fun cancel()` on `DiscFlightState` so `SunAppRoot` can cancel any active flight if Now Playing opens.
- **`ShelfFold.kt`:**
  - Add `val hingeWidthDp: Dp = 0.dp` (default `0.dp`) to `ShelfFold` populated from `feature.bounds.width().toDp()` (when vertical) or `height().toDp()` (when horizontal).
  - Switch `collectAsState(initial = null)` to `collectAsStateWithLifecycle(initialValue = null)` so background window tracking pauses cleanly.

### 6. `ShelfScreen.kt`, `ShelfStyles.kt`, & `RackGeometry.kt`:
- **Fix Lint `FrequentlyChangingValue` & per-scroll-pixel recomposition (`ShelfScreen.kt:623`):**
  Wrap `listState.layoutInfo.viewportSize.height` inside `val viewportHeightPx by remember(listState) { derivedStateOf { listState.layoutInfo.viewportSize.height } }`!
- **Fix Lint `ModifierParameter` (`ShelfScreen.kt:864`):**
  Make `modifier: Modifier = Modifier` the first optional parameter of `AlphabetScrubber` (update any positional calls if needed).
- **Fix Standard CD Rack perspective snapping:**
  Compute continuous signed distance per spine inside `.graphicsLayer` using `listState.layoutInfo` (`itemInfo.offset + itemInfo.size * 0.5f - viewportCenterY`) divided by pitch instead of integer-index `(first + last) * 0.5f`!
- **Fix inline pop-out jewel case glitches:**
  - Remove competing `.animateContentSize()` on the outer `Column` and coordinate spine collapse cleanly with `AnimatedVisibility` / single transition so spine + shrinking case NEVER double-render stacked together on collapse!
  - Wrap `CdJewelCaseCard` and its Close (`X`) button inside the SAME `Box(Modifier.widthIn(max = caseMaxWidth).fillMaxWidth(0.95f))` so the `X` button stays pinned to the jewel case's corner even on wide/landscape racks!
- **Fix `AlphabetScrubber`:**
  - Capture `val latestOnSelect by rememberUpdatedState(onSelectLetter)` inside `pointerInput`.
  - Jump immediately on tap-down (`onDragStart` / initial pointer down), deduplicate consecutive identical letters (`lastLetter`), keep uniform cell heights (draw active highlight circle without resizing cell height -> zero vertical jitter!), and size font/cells cleanly to never overflow short landscape heights or scaled fonts.
- **Performance & Polish:**
  - Cache `PhysicalRackBackdrop`'s 4 gradients & dashed rail notches in `Modifier.drawWithCache` (using 2 vertical dashed lines replacing 200–400 `drawLine` calls!).
  - Isolate `activeLetter` reads in `CdRackColumn` and `SongsShelfListContent` so crossing letter boundaries doesn't recompose the whole rack/list.
  - Thread `CdWalletBinder`'s `anchor`/`onAnchor` into `SongsShelfList` when used as `narrowContent` so Songs mode preserves position across fold/unfold!
  - Fix `ShelfBrowseSortMenu` checkmark when `browseMode` is `GENRES`/`LANGUAGES` and `sortOrder == NEWEST_RELEASES` (map to `"Most songs"` check).
  - Fix `abs(Int.MIN_VALUE)` in tape tilt (`ShelfScreen.kt:1119`).
  - In `ShelfStyles.kt`: enlarge `SwitcherArrow` touch target to `44–48.dp` and add `overflow = TextOverflow.Ellipsis` on style label.
  - In `RackGeometry.kt`: coerce `selectedIndex` in `visibleIndicesBelow` and keep returned indices in ascending order (and preserve existing test assertions in `RemoteMetadataAndScaleTest`: `spineScale(50, 50f) == 1f`, `spineScale(60, 50f) < 1f`!).

Reply with a concise summary of all edits made.