package com.sunmusic.app.ui.navigation

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.SunAppContainer
import com.sunmusic.app.core.backup.BackupImportMode
import com.sunmusic.app.core.backup.BackupManifest
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.CollectionKind
import com.sunmusic.app.core.model.ShelfBrowseMode
import com.sunmusic.app.core.model.ShelfSortOrder
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.network.MediaServerConfig
import com.sunmusic.app.core.network.MediaServerProtocol
import com.sunmusic.app.core.stats.YearlyRecap
import com.sunmusic.app.ui.components.DiscLoader
import com.sunmusic.app.ui.components.LoaderEntrance
import com.sunmusic.app.ui.components.LocalHeaderTabPill
import com.sunmusic.app.ui.constellation.ConstellationLibraryScreen
import com.sunmusic.app.ui.components.LocalWideLayout
import com.sunmusic.app.ui.components.MiniPlayerBar
import com.sunmusic.app.ui.components.RootTab
import com.sunmusic.app.ui.components.SunBackgroundLayer
import com.sunmusic.app.ui.components.SunBottomBar
import com.sunmusic.app.ui.components.SunHeaderTabPill
import com.sunmusic.app.ui.components.SunNavRail
import com.sunmusic.app.ui.components.VerticalMiniPlayerRail
import com.sunmusic.app.ui.details.ArtistDetailScreen
import com.sunmusic.app.ui.details.CollectionDetailScreen
import com.sunmusic.app.ui.shelf.DiscFlight
import com.sunmusic.app.ui.shelf.DiscFlightOverlay
import com.sunmusic.app.ui.shelf.LocalDiscFlight
import com.sunmusic.app.ui.nowplaying.NowPlayingOverlay
import com.sunmusic.app.ui.playlists.PlaylistsScreen
import com.sunmusic.app.ui.search.SearchScreen
import com.sunmusic.app.ui.settings.SettingsScreen
import com.sunmusic.app.ui.shelf.ShelfScreen
import com.sunmusic.app.ui.stats.StatsScreen
import com.sunmusic.app.ui.stats.YearlyRecapOverlay
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class SunLayoutMode { PORTRAIT, COMPACT_LANDSCAPE, WIDE }

sealed interface TabRoute {
    data object Root : TabRoute
    data object Search : TabRoute
    data class ArtistDetail(val artistName: String, val backLabel: String) : TabRoute
    data class AlbumDetail(val albumKey: String, val backLabel: String) : TabRoute
    data class PlaylistDetail(val playlistId: String, val backLabel: String) : TabRoute
    data object FavoritesDetail : TabRoute
    data class GenreDetail(val genreName: String, val backLabel: String) : TabRoute
    data class LanguageDetail(val languageName: String, val backLabel: String) : TabRoute
}

private fun defaultTabStacks(): SnapshotStateMap<RootTab, List<TabRoute>> =
    mutableStateMapOf(
        RootTab.SHELF to listOf(TabRoute.Root),
        RootTab.PLAYLISTS to listOf(TabRoute.Root),
        RootTab.STATS to listOf(TabRoute.Root),
        RootTab.SETTINGS to listOf(TabRoute.Root)
    )

private val TabStacksSaver: Saver<SnapshotStateMap<RootTab, List<TabRoute>>, String> = Saver(
    save = { map ->
        val root = JSONObject()
        RootTab.entries.forEach { tab ->
            val arr = JSONArray()
            map[tab].orEmpty().forEach { route ->
                val obj = JSONObject()
                when (route) {
                    TabRoute.Root -> obj.put("t", "root")
                    TabRoute.Search -> obj.put("t", "search")
                    TabRoute.FavoritesDetail -> obj.put("t", "favorites")
                    is TabRoute.ArtistDetail -> {
                        obj.put("t", "artist")
                        obj.put("a", route.artistName)
                        obj.put("b", route.backLabel)
                    }
                    is TabRoute.AlbumDetail -> {
                        obj.put("t", "album")
                        obj.put("a", route.albumKey)
                        obj.put("b", route.backLabel)
                    }
                    is TabRoute.PlaylistDetail -> {
                        obj.put("t", "playlist")
                        obj.put("a", route.playlistId)
                        obj.put("b", route.backLabel)
                    }
                    is TabRoute.GenreDetail -> {
                        obj.put("t", "genre")
                        obj.put("a", route.genreName)
                        obj.put("b", route.backLabel)
                    }
                    is TabRoute.LanguageDetail -> {
                        obj.put("t", "language")
                        obj.put("a", route.languageName)
                        obj.put("b", route.backLabel)
                    }
                }
                arr.put(obj)
            }
            root.put(tab.name, arr)
        }
        root.toString()
    },
    restore = { raw ->
        val restored = defaultTabStacks()
        runCatching {
            val root = JSONObject(raw)
            RootTab.entries.forEach { tab ->
                val arr = root.optJSONArray(tab.name) ?: return@forEach
                val list = mutableListOf<TabRoute>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val route = when (obj.optString("t")) {
                        "root" -> TabRoute.Root
                        "search" -> TabRoute.Search
                        "favorites" -> TabRoute.FavoritesDetail
                        "artist" -> TabRoute.ArtistDetail(obj.optString("a"), obj.optString("b", "Shelf"))
                        "album" -> TabRoute.AlbumDetail(obj.optString("a"), obj.optString("b", "Shelf"))
                        "playlist" -> TabRoute.PlaylistDetail(obj.optString("a"), obj.optString("b", "Playlists"))
                        "genre" -> TabRoute.GenreDetail(obj.optString("a"), obj.optString("b", "Shelf"))
                        "language" -> TabRoute.LanguageDetail(obj.optString("a"), obj.optString("b", "Shelf"))
                        else -> null
                    }
                    if (route != null) list += route
                }
                if (list.isNotEmpty()) {
                    restored[tab] = list
                }
            }
        }
        restored
    }
)

@Composable
fun SunAppRoot(
    container: SunAppContainer,
    onLaunchImportFiles: () -> Unit,
    onLaunchImportFolder: () -> Unit,
    onLaunchLinkFolder: () -> Unit,
    onLaunchExportBackup: () -> Unit = {},
    onLaunchImportBackup: () -> Unit = {},
    pendingBackupManifest: BackupManifest? = null,
    onConfirmBackupImport: (BackupImportMode, Boolean) -> Unit = { _, _ -> },
    onDismissBackupImport: () -> Unit = {},
    onLaunchExportRecap: (YearlyRecap) -> Unit = {},
    onLaunchImportRecap: () -> Unit = {},
    onLaunchPickArtistPhoto: (String) -> Unit = {},
    importStatusEvent: Pair<Long, String>? = null,
    onStartupContentComposed: () -> Unit = {}
) {
    val loadedSettings by container.settingsState.collectAsState()
    val settings = loadedSettings ?: return
    val scope = rememberCoroutineScope()
    val browseMode by container.settingsRepository.shelfBrowseModeFlow.collectAsState(initial = ShelfBrowseMode.ALBUMS)
    val sortOrder by container.settingsRepository.shelfSortOrderFlow.collectAsState(initial = ShelfSortOrder.NAME_AZ)
    // null until Room delivers the first snapshot, so a cold start doesn't flash the empty state
    val loadedSnapshot by container.librarySnapshotState.collectAsState()
    val isLibraryLoaded = loadedSnapshot != null
    val snapshot = loadedSnapshot ?: remember { com.sunmusic.app.core.library.LibrarySnapshot() }
    val preloadedSky by com.sunmusic.app.ui.constellation.SkyPreload.ready.collectAsState()
    val loadedArtistShapes by container.constellationArtistShapesState.collectAsState()
    val artistShapeOverrides = loadedArtistShapes.orEmpty()
    val skyArtists = com.sunmusic.app.ui.constellation.SkyPreload.skyArtists(snapshot.artists, settings.constellationFavoritesOnly)
    val skyReadyForFirstFrame = !settings.constellationLibrary ||
        com.sunmusic.app.ui.constellation.SkyPreload.visibleArtists(skyArtists).isEmpty() ||
        (loadedArtistShapes != null && com.sunmusic.app.ui.constellation.SkyPreload.peek(skyArtists, artistShapeOverrides) != null) ||
        preloadedSky?.layout?.constellations?.isNotEmpty() == true
    if (isLibraryLoaded && skyReadyForFirstFrame) {
        onStartupContentComposed()
    }
    val sessions by container.listenSessionsState.collectAsState()
    val linkedFolders by container.libraryRepository.linkedFoldersFlow.collectAsState(initial = emptyList())
    val playbackIssues by container.libraryRepository.playbackIssuesFlow.collectAsState(initial = emptyList())
    val serverConfig by container.mediaServerRepository.serverConfigFlow.collectAsState(initial = MediaServerConfig())
    val serverConnectionStatus by container.mediaServerRepository.connectionStatusFlow.collectAsState()
    val downloadProgress by container.mediaServerRepository.downloadProgressFlow.collectAsState()
    val metadataSyncProgress by container.mediaServerRepository.metadataSyncProgressFlow.collectAsState()
    val enrichmentProgress by container.metadataEnrichmentEngine.progressFlow.collectAsState()
    val backupProgress by container.libraryBackupManager.progressFlow.collectAsState()
    val pendingRestoreCount by container.libraryBackupManager.pendingRestoreCountFlow.collectAsState(initial = 0)
    val savedRecaps by container.yearlyRecapRepository.savedRecapsFlow.collectAsState(initial = emptyList())
    val localImportProgress by container.libraryImporter.importProgressFlow.collectAsState()
    val playbackState by container.playbackController.state.collectAsState()
    val discFlight = remember { DiscFlight() }

    // Keep playback controller catalog synced and restore persisted queue on first load
    LaunchedEffect(snapshot.allTracks) {
        container.playbackController.updateTrackCatalog(snapshot.allTracks)
        if (snapshot.allTracks.isNotEmpty()) {
            container.playbackController.restorePersistedQueueIfIdle(snapshot.allTracks)
        }
    }

    // Per-tab independent back stacks saved across configuration changes & process death
    var activeTab by rememberSaveable { mutableStateOf(RootTab.SHELF) }
    val tabStacks = rememberSaveable(saver = TabStacksSaver) { defaultTabStacks() }
    var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    var toastNonce by remember { mutableLongStateOf(0L) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    fun showStatus(message: String) {
        toastNonce += 1L
        toastMessage = message
    }
    // Import / artist-photo / backup results arrive from the Activity with a unique nonce so
    // even repeated identical messages re-trigger the floating status toast.
    LaunchedEffect(importStatusEvent) {
        val (_, msg) = importStatusEvent ?: return@LaunchedEffect
        showStatus(msg)
    }
    LaunchedEffect(toastNonce) {
        if (toastMessage != null) {
            delay(3_800L)
            toastMessage = null
        }
    }

    // Modal dialog state
    var addToPlaylistTrack by remember { mutableStateOf<Track?>(null) }
    var editTagsTrack by remember { mutableStateOf<Track?>(null) }
    var showGenreReviewModal by remember { mutableStateOf(false) }
    var showHiddenArtistsModal by remember { mutableStateOf(false) }
    var showDuplicatesModal by remember { mutableStateOf(false) }
    var showPlaybackIssuesModal by remember { mutableStateOf(false) }
    var showMediaServerModal by remember { mutableStateOf(false) }
    var activeRecapYear by rememberSaveable { mutableStateOf<Int?>(null) }
    val activeYearlyRecap = remember(activeRecapYear, savedRecaps) {
        activeRecapYear?.let { year -> savedRecaps.firstOrNull { it.year == year } }
    }
    var lastDisplayedRecap by remember { mutableStateOf<YearlyRecap?>(null) }
    if (activeYearlyRecap != null) {
        lastDisplayedRecap = activeYearlyRecap
    }

    // Keeps each screen's rememberSaveable state (scroll positions, popped-out case, Now Playing panel)
    // when its tab is switched away and back, and when folding/unfolding moves the content between
    // single-pane and two-pane call sites.
    val screenStateHolder = rememberSaveableStateHolder()
    fun screenStateKey(tab: RootTab, depth: Int, route: TabRoute) = "${tab.name}#$depth#$route"
    fun forgetScreenStates(tab: RootTab, routes: List<TabRoute>, fromDepth: Int) {
        routes.forEachIndexed { depth, route ->
            if (depth >= fromDepth) screenStateHolder.removeState(screenStateKey(tab, depth, route))
        }
    }

    fun pushRoute(route: TabRoute) {
        val current = tabStacks[activeTab].orEmpty().ifEmpty { listOf(TabRoute.Root) }
        if (current.lastOrNull() == route) return
        tabStacks[activeTab] = current + route
    }

    fun popRoute() {
        val current = tabStacks[activeTab].orEmpty()
        if (current.size > 1) {
            forgetScreenStates(activeTab, current, fromDepth = current.lastIndex)
            tabStacks[activeTab] = current.dropLast(1)
        }
    }

    fun replaceTopRoute(route: TabRoute) {
        val current = tabStacks[activeTab].orEmpty()
        if (current.size > 1) {
            forgetScreenStates(activeTab, current, fromDepth = current.lastIndex)
            tabStacks[activeTab] = current.dropLast(1) + route
        }
    }

    fun selectTab(tab: RootTab) {
        if (isNowPlayingOpen) {
            isNowPlayingOpen = false
        }
        if (activeTab == tab) {
            forgetScreenStates(tab, tabStacks[tab].orEmpty(), fromDepth = 1)
            tabStacks[tab] = listOf(TabRoute.Root)
        } else {
            activeTab = tab
        }
    }

    val currentStack = tabStacks[activeTab].orEmpty().ifEmpty { listOf(TabRoute.Root) }
    val currentRoute = currentStack.last()

    val hasTrack = playbackState.currentTrack != null
    val showBottomMiniPlayer = hasTrack && !settings.hideBottomNowPlayingBar
    val playlistCountByTrackId = remember(snapshot.playlists) {
        val counts = HashMap<String, Int>()
        snapshot.playlists.forEach { pl ->
            pl.trackIds.distinct().forEach { tid ->
                counts[tid] = (counts[tid] ?: 0) + 1
            }
        }
        counts
    }
    val artistArtworkByName = remember(snapshot.allArtists) {
        snapshot.allArtists.associate { it.name.trim().lowercase() to it.representativeArtworkKey }
    }
    LaunchedEffect(sessions, snapshot.allTracks, artistArtworkByName, settings.previewYearlyRecapEarly) {
        container.yearlyRecapRepository.syncSnapshots(
            sessions = sessions,
            tracks = snapshot.allTracks,
            artistArtworkByName = artistArtworkByName,
            previewCurrentYearEarly = settings.previewYearlyRecapEarly
        )
    }
    // The constellation sky (layout, background, album colours) is prepared by SunAppContainer as soon as
    // the library loads, so the Shelf tab shows it on its first frame.
    val currentTrackPlaylists = remember(playbackState.currentTrack?.id, snapshot.playlists) {
        val tid = playbackState.currentTrack?.id ?: return@remember emptyList()
        snapshot.playlists.filter { tid in it.trackIds }
    }

    SunTheme(settings = settings) {
        CompositionLocalProvider(LocalDiscFlight provides discFlight) {
        val colors = LocalSunColors.current

        SunBackgroundLayer(
            currentTrackSeed = playbackState.currentTrack?.let { "${it.artist} ${it.album}" },
            artworkKey = playbackState.currentTrack?.artworkKey,
            artworkCache = container.artworkCache,
            modifier = Modifier.fillMaxSize()
        ) {
            // Full window: the library layouts pad for the status bar / cutouts themselves, while the
            // full-screen Now Playing overlay draws edge to edge (it used to stop below the status bar,
            // leaving a strip where the shelf and its nav-rail shadow showed through).
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                val contentHeight = maxHeight - statusBarTop
                // Window classes (measured in dp, so they hold at any display density / font scale):
                // - WIDE: unfolded Galaxy Z Fold inner screen (~750-880dp wide), tablets, desktop windows
                // - COMPACT_LANDSCAPE: phone or cover screen held sideways (short height)
                // - PORTRAIT: phone / cover screen held upright
                val layoutMode = when {
                    maxWidth >= 680.dp && contentHeight >= 480.dp -> SunLayoutMode.WIDE
                    maxWidth > contentHeight && contentHeight < 480.dp -> SunLayoutMode.COMPACT_LANDSCAPE
                    else -> SunLayoutMode.PORTRAIT
                }
                val isWide = layoutMode == SunLayoutMode.WIDE
                val isCompactLandscape = layoutMode == SunLayoutMode.COMPACT_LANDSCAPE
                val useRightMiniPlayer = isCompactLandscape && settings.landscapeRightMiniPlayer && hasTrack

                // Space reserved under scrollable content for floating chrome, including the system
                // navigation bar inset (gesture pill / 3-button bar) that the chrome sits above.
                // (compact landscape already pads its whole row for the navigation bar).
                val navBarBottomDp = if (isCompactLandscape) 0 else {
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value.toInt()
                }
                val bottomChromePaddingDp = navBarBottomDp + when {
                    isWide && showBottomMiniPlayer -> 96
                    isWide -> 12
                    isCompactLandscape && showBottomMiniPlayer && !useRightMiniPlayer -> 64
                    isCompactLandscape -> 12
                    showBottomMiniPlayer -> 160
                    else -> 86
                }

                BackHandler(enabled = isNowPlayingOpen || currentStack.size > 1) {
                    if (isNowPlayingOpen) {
                        isNowPlayingOpen = false
                    } else {
                        popRoute()
                    }
                }

                val renderNowPlaying: @Composable () -> Unit = {
                    NowPlayingOverlay(
                        playbackState = playbackState,
                        progressFlow = container.playbackController.progress,
                        containingPlaylists = currentTrackPlaylists,
                        artworkCache = container.artworkCache,
                        lyricsRepository = container.lyricsRepository,
                        onDismiss = { isNowPlayingOpen = false },
                        onTogglePlayPause = { container.playbackController.togglePlayPause() },
                        onSkipPrevious = { container.playbackController.skipPrevious(forcePrevious = true) },
                        onSkipNext = { container.playbackController.skipNext(automatic = false) },
                        onSeekToMs = { container.playbackController.seekTo(it) },
                        onSeekFraction = { container.playbackController.seekToFraction(it) },
                        onToggleShuffle = { container.playbackController.toggleShuffle() },
                        onCycleRepeat = { container.playbackController.cycleRepeatMode() },
                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                        onJumpToQueueEntry = { container.playbackController.jumpToQueueEntry(it) },
                        onMoveUpcoming = { from, to -> container.playbackController.moveUpcomingEntry(from, to) },
                        onMoveUpcomingById = { fromId, toId -> container.playbackController.moveUpcomingEntryById(fromId, toId) },
                        onRemoveQueueEntry = { container.playbackController.removeFromQueue(it) },
                        onClearUpcoming = { container.playbackController.clearUpcoming() },
                        onToggleEqEnabled = { container.playbackController.setEqEnabled(it) },
                        onChangeEqBand = { idx, db -> container.playbackController.updateEqBand(idx, db) },
                        onPreviewEqBand = { idx, db -> container.playbackController.previewEqBand(idx, db) },
                        onCommitEqBands = { container.playbackController.commitEqBands() },
                        onSelectEqPreset = { container.playbackController.applyEqPreset(it) },
                        onToggleSaveEqPerSong = { container.playbackController.toggleSaveEqForCurrentSong(it) }
                    )
                }

                val renderMiniPlayer: @Composable () -> Unit = {
                    MiniPlayerBar(
                        compact = isCompactLandscape,
                        inverted = isWide,
                        active = !isNowPlayingOpen,
                        spaceStyle = settings.constellationLibrary,
                        artworkCache = container.artworkCache,
                        playbackState = playbackState,
                        progressFlow = container.playbackController.progress,
                        onOpenNowPlaying = { isNowPlayingOpen = true },
                        onTogglePlayPause = { container.playbackController.togglePlayPause() },
                        onSkipPrevious = { container.playbackController.skipPrevious() },
                        onSkipNext = { container.playbackController.skipNext(automatic = false) }
                    )
                }

                val renderActiveContent: @Composable () -> Unit = {
                    screenStateHolder.SaveableStateProvider(screenStateKey(activeTab, currentStack.lastIndex, currentRoute)) {
                        when (currentRoute) {
                            TabRoute.Root -> when (activeTab) {
                                RootTab.SHELF -> if (settings.constellationLibrary) ConstellationLibraryScreen(
                                    snapshot = snapshot,
                                    isLibraryLoaded = isLibraryLoaded,
                                    sessions = sessions,
                                    artworkCache = container.artworkCache,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    isWide = isWide,
                                    reducedMotionSetting = settings.reducedMotion,
                                    songNamesOnPlanets = settings.constellationSongNamesOnPlanets,
                                    backEnabled = !isNowPlayingOpen,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    onPlayTracks = { tracks, idx, label, shuffle ->
                                        container.playbackController.playTracks(tracks, idx, label, shuffle = shuffle)
                                    },
                                    onPlayNext = { t -> container.playbackController.playNext(t) },
                                    onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                    onOpenAlbumPage = { album -> pushRoute(TabRoute.AlbumDetail(album.key, "Sky")) },
                                    onShuffleAll = {
                                        // Favorites view: shuffle just the favorites
                                        val pool = if (settings.constellationFavoritesOnly) snapshot.favorites else snapshot.visibleTracks
                                        if (pool.isNotEmpty()) {
                                            container.playbackController.playTracks(
                                                tracks = pool,
                                                startIndex = null,
                                                sourceLabel = if (settings.constellationFavoritesOnly) "SKY · SHUFFLE FAVORITES" else "SKY · SHUFFLE ALL",
                                                shuffle = true
                                            )
                                        }
                                    },
                                    onHideArtist = { name -> scope.launch { container.libraryRepository.hideArtist(name) } },
                                    favoritesOnly = settings.constellationFavoritesOnly,
                                    showLetterIndex = settings.constellationLetterIndex,
                                    onSetFavoritesOnly = { v -> scope.launch { container.settingsRepository.setConstellationFavoritesOnly(v) } },
                                    artistShapeOverrides = artistShapeOverrides,
                                    onSetArtistShape = { artistId, shapeWire ->
                                        scope.launch { container.settingsRepository.setConstellationArtistShape(artistId, shapeWire) }
                                    },
                                    onOpenArtistPage = { name -> pushRoute(TabRoute.ArtistDetail(name, "Sky")) }
                                ) else ShelfScreen(
                                    snapshot = snapshot,
                                    isLibraryLoaded = isLibraryLoaded,
                                    browseMode = browseMode,
                                    sortOrder = sortOrder,
                                    artworkCache = container.artworkCache,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    activeTrackId = playbackState.currentTrack?.id,
                                    onOpenNowPlaying = { isNowPlayingOpen = true },
                                    playlistCountByTrackId = playlistCountByTrackId,
                                    onSetShelfStyle = { s -> scope.launch { container.settingsRepository.setShelfStyle(s) } },
                                    onSelectBrowseMode = { mode -> scope.launch { container.settingsRepository.setShelfBrowseMode(mode) } },
                                    onSelectSortOrder = { order -> scope.launch { container.settingsRepository.setShelfSortOrder(order) } },
                                    onShuffleAll = {
                                        if (snapshot.visibleTracks.isNotEmpty()) {
                                            container.playbackController.playTracks(
                                                tracks = snapshot.visibleTracks,
                                                startIndex = null,
                                                sourceLabel = "SHELF · SHUFFLE ALL",
                                                shuffle = true
                                            )
                                        }
                                    },
                                    onOpenSearch = { pushRoute(TabRoute.Search) },
                                    onOpenAlbum = { album -> pushRoute(TabRoute.AlbumDetail(album.key, "Shelf")) },
                                    onOpenArtist = { artist -> pushRoute(TabRoute.ArtistDetail(artist.name, "Shelf")) },
                                    onOpenCollection = { col ->
                                        when (col.kind) {
                                            CollectionKind.GENRE -> pushRoute(TabRoute.GenreDetail(col.title, "Shelf"))
                                            CollectionKind.LANGUAGE -> pushRoute(TabRoute.LanguageDetail(col.title, "Shelf"))
                                            else -> Unit
                                        }
                                    },
                                    onPlayTrackInList = { list, idx, label ->
                                        container.playbackController.playTracks(list, idx, label, shuffle = null)
                                    },
                                    onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                    onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                    onPlayNext = { t -> container.playbackController.playNext(t) },
                                    onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                    onEditTags = { t -> editTagsTrack = t },
                                    onImportMusic = onLaunchImportFiles,
                                    onLoadDemoLibrary = {
                                        scope.launch {
                                            val count = container.demoLibraryGenerator.populateDemoLibrary()
                                            showStatus("Loaded $count playable demo songs.")
                                        }
                                    }
                                )

                                RootTab.PLAYLISTS -> if (settings.constellationLibrary) com.sunmusic.app.ui.constellation.SpacePlaylistsScreen(
                                    snapshot = snapshot,
                                    artworkCache = container.artworkCache,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    reducedMotion = settings.reducedMotion,
                                    backEnabled = !isNowPlayingOpen,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    isPlaying = playbackState.isPlaying,
                                    playbackSourceLabel = playbackState.sourceLabel,
                                    collectionStyle = settings.constellationCollectionStyle,
                                    scienceBookMode = settings.constellationScienceBookPlaylists,
                                    onCreatePlaylist = { name ->
                                        scope.launch { container.libraryRepository.createPlaylist(name) }
                                    },
                                    onPlayTracks = { tracks, idx, label, shuffle ->
                                        container.playbackController.playTracks(tracks, idx, label, shuffle = shuffle)
                                    },
                                    onOpenFavoritesPage = { pushRoute(TabRoute.FavoritesDetail) },
                                    onOpenPlaylistPage = { pl -> pushRoute(TabRoute.PlaylistDetail(pl.id, "Playlists")) },
                                    onOpenCollectionPage = { col ->
                                        when (col.kind) {
                                            CollectionKind.GENRE -> pushRoute(TabRoute.GenreDetail(col.title, "Playlists"))
                                            CollectionKind.LANGUAGE -> pushRoute(TabRoute.LanguageDetail(col.title, "Playlists"))
                                            else -> Unit
                                        }
                                    }
                                ) else PlaylistsScreen(
                                    snapshot = snapshot,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    onCreatePlaylist = { name ->
                                        scope.launch { container.libraryRepository.createPlaylist(name) }
                                    },
                                    onOpenFavorites = { pushRoute(TabRoute.FavoritesDetail) },
                                    onOpenPlaylist = { pl -> pushRoute(TabRoute.PlaylistDetail(pl.id, "Playlists")) },
                                    onOpenCollection = { col ->
                                        when (col.kind) {
                                            CollectionKind.GENRE -> pushRoute(TabRoute.GenreDetail(col.title, "Playlists"))
                                            CollectionKind.LANGUAGE -> pushRoute(TabRoute.LanguageDetail(col.title, "Playlists"))
                                            else -> Unit
                                        }
                                    }
                                )

                                RootTab.STATS -> {
                                    val trackGenreById = remember(snapshot.allTracks) {
                                        buildMap {
                                            snapshot.allTracks.forEach { t ->
                                                val g = t.effectiveGenre
                                                if (Track.isValidGenreTag(g)) put(t.id, g)
                                            }
                                        }
                                    }
                                    StatsScreen(
                                    spaceStyle = settings.constellationLibrary,
                                    spaceStatsBackground = settings.constellationStatsBackground,
                                    reducedMotion = settings.reducedMotion,
                                    sessions = sessions,
                                    artworkCache = container.artworkCache,
                                    artistArtworkByName = artistArtworkByName,
                                    trackGenreById = trackGenreById,
                                    savedRecaps = savedRecaps,
                                    previewYearlyRecapEarly = settings.previewYearlyRecapEarly,
                                    onOpenYearlyRecap = { recap -> activeRecapYear = recap.year },
                                    onImportStandaloneRecap = onLaunchImportRecap,
                                    onPlaySession = { session ->
                                        val visibleMatch = snapshot.visibleTracks.firstOrNull { it.id == session.trackId }
                                            ?: snapshot.visibleTracks.firstOrNull {
                                                it.title.equals(session.trackTitle, ignoreCase = true) &&
                                                    it.artist.equals(session.artist, ignoreCase = true)
                                            }
                                        if (visibleMatch != null) {
                                            val idx = snapshot.visibleTracks.indexOfFirst { it.id == visibleMatch.id }.coerceAtLeast(0)
                                            container.playbackController.playTracks(snapshot.visibleTracks, idx, "STATS · HISTORY", shuffle = null)
                                        } else {
                                            val fallbackMatch = snapshot.allTracks.firstOrNull { it.id == session.trackId }
                                                ?: snapshot.allTracks.firstOrNull {
                                                    it.title.equals(session.trackTitle, ignoreCase = true) &&
                                                        it.artist.equals(session.artist, ignoreCase = true)
                                                }
                                            if (fallbackMatch != null) {
                                                val idx = snapshot.allTracks.indexOfFirst { it.id == fallbackMatch.id }.coerceAtLeast(0)
                                                container.playbackController.playTracks(snapshot.allTracks, idx, "STATS · HISTORY", shuffle = null)
                                            } else {
                                                showStatus("This song is no longer in your library.")
                                            }
                                        }
                                    },
                                    bottomPaddingDp = bottomChromePaddingDp
                                )
                                }

                                RootTab.SETTINGS -> SettingsScreen(
                                    spaceStyle = settings.constellationLibrary,
                                    reducedMotion = settings.reducedMotion,
                                    settings = settings,
                                    serverConfig = serverConfig,
                                    connectionStatus = serverConnectionStatus,
                                    downloadProgress = downloadProgress,
                                    metadataSyncProgress = metadataSyncProgress,
                                    enrichmentProgress = enrichmentProgress,
                                    backupProgress = backupProgress,
                                    pendingRestoreCount = pendingRestoreCount,
                                    localImportProgress = localImportProgress,
                                    snapshot = snapshot,
                                    linkedFolders = linkedFolders,
                                    playbackIssues = playbackIssues,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    onSetAppearance = { m -> scope.launch { container.settingsRepository.setAppearanceMode(m) } },
                                    onSetBackground = { b -> scope.launch { container.settingsRepository.setBackgroundStyle(b) } },
                                    onSetShelfMaterial = { s -> scope.launch { container.settingsRepository.setShelfMaterial(s) } },
                                    onSetShelfStyle = { s -> scope.launch { container.settingsRepository.setShelfStyle(s) } },
                                    onSetShelfStyleSwitcher = { v -> scope.launch { container.settingsRepository.setShelfStyleSwitcher(v) } },
                                    onSetAccent = { a -> scope.launch { container.settingsRepository.setAccentPreset(a) } },
                                    onSetPaper = { p -> scope.launch { container.settingsRepository.setPaperPreset(p) } },
                                    onSetDiscSpin = { v -> scope.launch { container.settingsRepository.setDiscSpinningEnabled(v) } },
                                    onSetNowPlayingTimeBarColorMode = { mode -> scope.launch { container.settingsRepository.setNowPlayingTimeBarColorMode(mode) } },
                                    onSetNowPlayingButtonColorMode = { mode -> scope.launch { container.settingsRepository.setNowPlayingButtonColorMode(mode) } },
                                    onSetVisualizerColorMode = { mode -> scope.launch { container.settingsRepository.setVisualizerColorMode(mode) } },
                                    onSetVisualizerStyle = { style -> scope.launch { container.settingsRepository.setVisualizerStyle(style) } },
                                    onSetVisualizer = { v -> scope.launch { container.settingsRepository.setVisualizerEnabled(v) } },
                                    onSetReducedMotion = { v -> scope.launch { container.settingsRepository.setReducedMotion(v) } },
                                    onSetLandscapeRightMini = { v -> scope.launch { container.settingsRepository.setLandscapeRightMiniPlayer(v) } },
                                    onSetHideBottomNowPlayingBar = { v -> scope.launch { container.settingsRepository.setHideBottomNowPlayingBar(v) } },
                                    onSetPreviewYearlyRecapEarly = { v -> scope.launch { container.settingsRepository.setPreviewYearlyRecapEarly(v) } },
                                    onSetConstellationLibrary = { v -> scope.launch { container.settingsRepository.setConstellationLibrary(v) } },
                                    onSetConstellationSongNamesOnPlanets = { v -> scope.launch { container.settingsRepository.setConstellationSongNamesOnPlanets(v) } },
                                    onSetConstellationLetterIndex = { v -> scope.launch { container.settingsRepository.setConstellationLetterIndex(v) } },
                                    onSetConstellationCollectionStyle = { style -> scope.launch { container.settingsRepository.setConstellationCollectionStyle(style) } },
                                    onSetConstellationScienceBookPlaylists = { v -> scope.launch { container.settingsRepository.setConstellationScienceBookPlaylists(v) } },
                                    onSetConstellationStatsBackground = { bg -> scope.launch { container.settingsRepository.setConstellationStatsBackground(bg) } },
                                    onSetLibraryIncludesStreamable = { v -> scope.launch { container.settingsRepository.setLibraryIncludesStreamable(v) } },
                                    onOpenMediaServerSetup = { showMediaServerModal = true },
                                    onSetLibraryQuality = { quality ->
                                        scope.launch {
                                            container.settingsRepository.setSunLibraryQuality(quality)
                                            showStatus("Switched quality to ${quality.label}. Run full rescan to sync this tier.")
                                        }
                                    },
                                    onRefreshServerCatalog = { fullReset ->
                                        scope.launch {
                                            if (fullReset) {
                                                showStatus("Rescanning catalog & refreshing metadata from ${serverConfig.protocol.label}...")
                                                val res = container.mediaServerRepository.refreshMetadataAndArtwork()
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { summary -> summary.formatMessage() },
                                                        onFailure = { err -> "Metadata refresh failed: ${err.message}" }
                                                    )
                                                )
                                            } else {
                                                showStatus("Syncing catalog from ${serverConfig.protocol.label}...")
                                                val res = container.mediaServerRepository.refreshCatalog(fullReset = false)
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { count -> "Synced $count song(s) from ${serverConfig.protocol.label}." },
                                                        onFailure = { err -> "Catalog sync failed: ${err.message}" }
                                                    )
                                                )
                                            }
                                        }
                                    },
                                    onDownloadAllServerMusic = {
                                        container.mediaServerRepository.startDownloadAllServerMusic()
                                    },
                                    onCancelBulkDownload = {
                                        container.mediaServerRepository.cancelBulkDownload()
                                    },
                                    onSetCellularPolicy = { policy ->
                                        scope.launch { container.settingsRepository.setCellularStreamingPolicy(policy) }
                                    },
                                    onExportBackup = onLaunchExportBackup,
                                    onImportBackup = onLaunchImportBackup,
                                    onReconcilePendingRestores = {
                                        scope.launch {
                                            val matched = container.libraryBackupManager.reconcilePendingRestores()
                                            showStatus(
                                                if (matched > 0) {
                                                    "Re-linked $matched restored song(s) to your library."
                                                } else {
                                                    "No newly matching songs found yet."
                                                }
                                            )
                                        }
                                    },
                                    onClearPendingRestores = {
                                        scope.launch {
                                            container.libraryBackupManager.clearPendingRestores()
                                            showStatus("Cleared waiting song restores.")
                                        }
                                    },
                                    onImportFiles = onLaunchImportFiles,
                                    onImportFolder = onLaunchImportFolder,
                                    onLinkFolder = onLaunchLinkFolder,
                                    onCancelLocalImport = { container.libraryImporter.cancelActiveImport() },
                                    onRescanLinkedFolder = { folder ->
                                        scope.launch {
                                            val res = container.libraryImporter.rescanLinkedFolder(folder.id, folder.treeUri, folder.displayName)
                                            showStatus(res.message)
                                        }
                                    },
                                    onUnlinkFolder = { folder ->
                                        scope.launch {
                                            container.libraryImporter.unlinkFolder(folder.id)
                                            showStatus("Unlinked ${folder.displayName}.")
                                        }
                                    },
                                    onFetchMissingMetadata = {
                                        showStatus("Fetching missing genre, language & cover art...")
                                        container.metadataEnrichmentEngine.startBatchEnrichment(snapshot.allTracks) { summary ->
                                            showStatus(summary)
                                        }
                                    },
                                    onRefetchAutoMetadata = {
                                        showStatus("Re-fetching auto-detected genres & languages...")
                                        container.metadataEnrichmentEngine.startBatchEnrichment(
                                            allTracks = snapshot.allTracks,
                                            recheckAutoDetected = true
                                        ) { summary ->
                                            showStatus(summary)
                                        }
                                    },
                                    onCancelFetchMissingMetadata = {
                                        container.metadataEnrichmentEngine.cancelActiveEnrichment()
                                    },
                                    onSetLastFmApiKey = { key ->
                                        scope.launch {
                                            container.settingsRepository.setLastFmApiKey(key)
                                            showStatus(if (key.isBlank()) "Cleared Last.fm API key (using built-in sources)." else "Saved Last.fm API key.")
                                        }
                                    },
                                    onRunGenreReview = {
                                        scope.launch {
                                            container.genreInferenceEngine.scanMissingGenres(snapshot.allTracks)
                                            showGenreReviewModal = true
                                        }
                                    },
                                    onOpenHiddenArtists = { showHiddenArtistsModal = true },
                                    onOpenDuplicates = { showDuplicatesModal = true },
                                    onOpenPlaybackIssues = { showPlaybackIssuesModal = true },
                                    onResetLibrary = {
                                        scope.launch {
                                            container.playbackController.stopAndClear()
                                            container.libraryRepository.resetEntireLibrary()
                                            showStatus("Library reset complete.")
                                        }
                                    }
                                )
                            }

                            TabRoute.Search -> SearchScreen(
                                snapshot = snapshot,
                                libraryRepository = container.libraryRepository,
                                artworkCache = container.artworkCache,
                                bottomPaddingDp = bottomChromePaddingDp,
                                activeTrackId = playbackState.currentTrack?.id,
                                playlistCountByTrackId = playlistCountByTrackId,
                                onBack = { popRoute() },
                                onOpenArtist = { artist -> pushRoute(TabRoute.ArtistDetail(artist.name, "Search")) },
                                onOpenAlbum = { album -> pushRoute(TabRoute.AlbumDetail(album.key, "Search")) },
                                onOpenCollection = { col ->
                                    when (col.kind) {
                                        CollectionKind.GENRE -> pushRoute(TabRoute.GenreDetail(col.title, "Search"))
                                        CollectionKind.LANGUAGE -> pushRoute(TabRoute.LanguageDetail(col.title, "Search"))
                                        else -> Unit
                                    }
                                },
                                onPlayTrack = { track, list ->
                                    val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    container.playbackController.playTracks(list, idx, "SEARCH", shuffle = null)
                                },
                                onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                onAddToPlaylist = { t -> addToPlaylistTrack = t }
                            )

                            is TabRoute.ArtistDetail -> {
                                val artist = snapshot.allArtists.firstOrNull {
                                    it.name.equals(currentRoute.artistName, ignoreCase = true)
                                }
                                if (artist != null) {
                                    ArtistDetailScreen(
                                        artist = artist,
                                        backLabel = currentRoute.backLabel,
                                        artworkCache = container.artworkCache,
                                        bottomPaddingDp = bottomChromePaddingDp,
                                        activeTrackId = playbackState.currentTrack?.id,
                                        playlistCountByTrackId = playlistCountByTrackId,
                                        onBack = { popRoute() },
                                        onShuffleArtist = {
                                            val all = artist.tracks + artist.featuredTracks
                                            container.playbackController.playTracks(all, null, "ARTIST · ${artist.name}", shuffle = true)
                                        },
                                        onOpenAlbum = { album -> pushRoute(TabRoute.AlbumDetail(album.key, artist.name)) },
                                        onPlayTrack = { track, list ->
                                            val idx = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                            container.playbackController.playTracks(list, idx, "ARTIST · ${artist.name}", shuffle = null)
                                        },
                                        onToggleHidden = { hide ->
                                            scope.launch {
                                                if (hide) container.libraryRepository.hideArtist(artist.name)
                                                else container.libraryRepository.unhideArtist(artist.name)
                                            }
                                        },
                                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                        onPickPhoto = { onLaunchPickArtistPhoto(artist.name) },
                                        onClearPhoto = { scope.launch { container.libraryRepository.clearArtistCustomPhoto(artist.name) } },
                                        onOpenRelatedArtist = { related ->
                                            if (snapshot.allArtists.any { it.name.equals(related, ignoreCase = true) }) {
                                                pushRoute(TabRoute.ArtistDetail(related, artist.name))
                                            }
                                        },
                                        onUnlinkMember = { otherName, isGroup ->
                                            scope.launch {
                                                if (isGroup) {
                                                    container.libraryRepository.unlinkArtistGroupMember(otherName, artist.name)
                                                } else {
                                                    container.libraryRepository.unlinkArtistGroupMember(artist.name, otherName)
                                                }
                                            }
                                        }
                                    )
                                } else {
                                    // Only drop the route once the library has loaded (restored stacks see an empty snapshot first)
                                    if (isLibraryLoaded) LaunchedEffect(Unit) { popRoute() }
                                }
                            }

                            is TabRoute.AlbumDetail -> {
                                val album = snapshot.allAlbums.firstOrNull { it.key == currentRoute.albumKey }
                                if (album != null) {
                                    val trackWord = if (album.tracks.size == 1) "TRACK" else "TRACKS"
                                    val subtitle = buildString {
                                        append(album.artist.uppercase())
                                        album.year?.let { append(" · $it") }
                                        append(" · ${album.tracks.size} $trackWord · ${ArtistCredits.formatTotalMinutes(album.totalDurationMs)}")
                                    }
                                    val collection = CollectionGroup(
                                        id = album.key,
                                        kind = CollectionKind.ALBUM,
                                        title = album.title,
                                        subtitle = subtitle,
                                        artworkKey = album.artworkKey,
                                        tracks = album.tracks
                                    )
                                    CollectionDetailScreen(
                                        collection = collection,
                                        backLabel = currentRoute.backLabel,
                                        activeTrackId = playbackState.currentTrack?.id,
                                        isPlaying = playbackState.isPlaying,
                                        albumDiscSeed = "${album.artist} ${album.title}",
                                        playlistCountByTrackId = playlistCountByTrackId,
                                        artworkCache = container.artworkCache,
                                        bottomPaddingDp = bottomChromePaddingDp,
                                        onBack = { popRoute() },
                                        onPlayAll = { container.playbackController.playTracks(album.tracks, 0, "ALBUM · ${album.title}", shuffle = false) },
                                        onShuffleAll = { container.playbackController.playTracks(album.tracks, null, "ALBUM · ${album.title}", shuffle = true) },
                                        onPlayFromIndex = { idx -> container.playbackController.playTracks(album.tracks, idx, "ALBUM · ${album.title}", shuffle = null) },
                                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                        onPlayNext = { t -> container.playbackController.playNext(t) },
                                        onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                        onEditTags = { t -> editTagsTrack = t },
                                        onOpenArtist = { artistName -> pushRoute(TabRoute.ArtistDetail(artistName, album.title)) },
                                        onDownloadTrack = { t ->
                                            scope.launch {
                                                showStatus("Downloading ${t.title}...")
                                                val res = container.mediaServerRepository.downloadTrackForOffline(t)
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { "Downloaded ${t.title} for offline playback." },
                                                        onFailure = { "Download failed: ${it.message}" }
                                                    )
                                                )
                                            }
                                        },
                                        onDownloadCollection = { tracksToDownload ->
                                            if (tracksToDownload.isNotEmpty()) {
                                                container.mediaServerRepository.startBulkDownload(tracksToDownload, label = "collection")
                                                showStatus("Downloading ${tracksToDownload.size} song(s) to your phone...")
                                            }
                                        }
                                    )
                                } else {
                                    // Brief grace delay so an in-flight tag edit (albumKey rename) settles before popping
                                    if (isLibraryLoaded) {
                                        LaunchedEffect(currentRoute.albumKey) {
                                            delay(150L)
                                            popRoute()
                                        }
                                    }
                                }
                            }

                            TabRoute.FavoritesDetail -> {
                                val favs = snapshot.favorites
                                val collection = CollectionGroup(
                                    id = "favorites",
                                    kind = CollectionKind.FAVORITES,
                                    title = "Favorite Songs",
                                    subtitle = "FAVORITES · ${favs.size} SONGS · ${ArtistCredits.formatTotalMinutes(favs.sumOf { it.durationMs })}",
                                    artworkKey = favs.firstNotNullOfOrNull { it.artworkKey },
                                    tracks = favs
                                )
                                CollectionDetailScreen(
                                    collection = collection,
                                    backLabel = "Playlists",
                                    activeTrackId = playbackState.currentTrack?.id,
                                    playlistCountByTrackId = playlistCountByTrackId,
                                    artworkCache = container.artworkCache,
                                    bottomPaddingDp = bottomChromePaddingDp,
                                    onBack = { popRoute() },
                                    onPlayAll = { container.playbackController.playTracks(favs, 0, "FAVORITES", shuffle = false) },
                                    onShuffleAll = { container.playbackController.playTracks(favs, null, "FAVORITES", shuffle = true) },
                                    onPlayFromIndex = { idx -> container.playbackController.playTracks(favs, idx, "FAVORITES", shuffle = null) },
                                    onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                    onPlayNext = { t -> container.playbackController.playNext(t) },
                                    onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                    onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                    onEditTags = { t -> editTagsTrack = t },
                                    onDownloadTrack = { t ->
                                        scope.launch {
                                            showStatus("Downloading ${t.title}...")
                                            val res = container.mediaServerRepository.downloadTrackForOffline(t)
                                            showStatus(
                                                res.fold(
                                                    onSuccess = { "Downloaded ${t.title} for offline playback." },
                                                    onFailure = { "Download failed: ${it.message}" }
                                                )
                                            )
                                        }
                                    },
                                    onDownloadCollection = { tracksToDownload ->
                                        if (tracksToDownload.isNotEmpty()) {
                                            container.mediaServerRepository.startBulkDownload(tracksToDownload, label = "favorites")
                                            showStatus("Downloading ${tracksToDownload.size} song(s) to your phone...")
                                        }
                                    }
                                )
                            }

                            is TabRoute.PlaylistDetail -> {
                                val playlist = snapshot.playlists.firstOrNull { it.id == currentRoute.playlistId }
                                if (playlist != null) {
                                    val trackMap = snapshot.allTracks.associateBy { it.id }
                                    val tracks = playlist.trackIds.mapNotNull { trackMap[it] }
                                    // Stored positions of the rows actually shown (entries whose track is missing
                                    // from the library are skipped above, so UI row != stored position)
                                    val storedPositions = playlist.trackIds.indices.filter { trackMap.containsKey(playlist.trackIds[it]) }
                                    val collection = CollectionGroup(
                                        id = playlist.id,
                                        kind = CollectionKind.PLAYLIST,
                                        title = playlist.name,
                                        subtitle = "PLAYLIST · ${tracks.size} SONGS · ${ArtistCredits.formatTotalMinutes(tracks.sumOf { it.durationMs })}",
                                        artworkKey = tracks.firstNotNullOfOrNull { it.artworkKey },
                                        tracks = tracks
                                    )
                                    CollectionDetailScreen(
                                        collection = collection,
                                        backLabel = currentRoute.backLabel,
                                        activeTrackId = playbackState.currentTrack?.id,
                                        playlistCountByTrackId = playlistCountByTrackId,
                                        playlistCoverStyle = playlist.coverStyle,
                                        artworkCache = container.artworkCache,
                                        bottomPaddingDp = bottomChromePaddingDp,
                                        onBack = { popRoute() },
                                        onPlayAll = { container.playbackController.playTracks(tracks, 0, "PLAYLIST · ${playlist.name}", shuffle = false) },
                                        onShuffleAll = { container.playbackController.playTracks(tracks, null, "PLAYLIST · ${playlist.name}", shuffle = true) },
                                        onPlayFromIndex = { idx -> container.playbackController.playTracks(tracks, idx, "PLAYLIST · ${playlist.name}", shuffle = null) },
                                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                        onPlayNext = { t -> container.playbackController.playNext(t) },
                                        onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                        onEditTags = { t -> editTagsTrack = t },
                                        onDownloadTrack = { t ->
                                            scope.launch {
                                                showStatus("Downloading ${t.title}...")
                                                val res = container.mediaServerRepository.downloadTrackForOffline(t)
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { "Downloaded ${t.title} for offline playback." },
                                                        onFailure = { "Download failed: ${it.message}" }
                                                    )
                                                )
                                            }
                                        },
                                        onDownloadCollection = { tracksToDownload ->
                                            if (tracksToDownload.isNotEmpty()) {
                                                container.mediaServerRepository.startBulkDownload(tracksToDownload, label = playlist.name)
                                                showStatus("Downloading ${tracksToDownload.size} song(s) to your phone...")
                                            }
                                        },
                                        onRemoveFromPlaylist = { t ->
                                            scope.launch { container.libraryRepository.removeTrackFromPlaylist(playlist.id, t.id) }
                                        },
                                        onMoveTrack = { fromIdx, toIdx ->
                                            val from = storedPositions.getOrNull(fromIdx)
                                            val to = storedPositions.getOrNull(toIdx)
                                            if (from != null && to != null) {
                                                scope.launch { container.libraryRepository.moveTrackInPlaylist(playlist.id, from, to) }
                                            }
                                        },
                                        onRenamePlaylist = { newName ->
                                            scope.launch { container.libraryRepository.renamePlaylist(playlist.id, newName) }
                                        },
                                        onChangeCoverStyle = { style ->
                                            scope.launch { container.libraryRepository.updatePlaylistCoverStyle(playlist.id, style) }
                                        },
                                        onDeletePlaylist = {
                                            scope.launch {
                                                container.libraryRepository.deletePlaylist(playlist.id)
                                                popRoute()
                                            }
                                        }
                                    )
                                } else {
                                    // Only drop the route once the library has loaded (restored stacks see an empty snapshot first)
                                    if (isLibraryLoaded) LaunchedEffect(Unit) { popRoute() }
                                }
                            }

                            is TabRoute.GenreDetail -> {
                                val col = snapshot.genres.firstOrNull { it.title == currentRoute.genreName }
                                if (col != null) {
                                    CollectionDetailScreen(
                                        collection = col,
                                        backLabel = currentRoute.backLabel,
                                        activeTrackId = playbackState.currentTrack?.id,
                                        playlistCountByTrackId = playlistCountByTrackId,
                                        artworkCache = container.artworkCache,
                                        bottomPaddingDp = bottomChromePaddingDp,
                                        onBack = { popRoute() },
                                        onPlayAll = { container.playbackController.playTracks(col.tracks, 0, "GENRE · ${col.title}", shuffle = false) },
                                        onShuffleAll = { container.playbackController.playTracks(col.tracks, null, "GENRE · ${col.title}", shuffle = true) },
                                        onPlayFromIndex = { idx -> container.playbackController.playTracks(col.tracks, idx, "GENRE · ${col.title}", shuffle = null) },
                                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                        onPlayNext = { t -> container.playbackController.playNext(t) },
                                        onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                        onEditTags = { t -> editTagsTrack = t },
                                        onDownloadTrack = { t ->
                                            scope.launch {
                                                showStatus("Downloading ${t.title}...")
                                                val res = container.mediaServerRepository.downloadTrackForOffline(t)
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { "Downloaded ${t.title} for offline playback." },
                                                        onFailure = { "Download failed: ${it.message}" }
                                                    )
                                                )
                                            }
                                        },
                                        onDownloadCollection = { tracksToDownload ->
                                            if (tracksToDownload.isNotEmpty()) {
                                                container.mediaServerRepository.startBulkDownload(tracksToDownload, label = "collection")
                                                showStatus("Downloading ${tracksToDownload.size} song(s) to your phone...")
                                            }
                                        }
                                    )
                                } else {
                                    // Only drop the route once the library has loaded (restored stacks see an empty snapshot first)
                                    if (isLibraryLoaded) LaunchedEffect(Unit) { popRoute() }
                                }
                            }

                            is TabRoute.LanguageDetail -> {
                                val col = snapshot.languages.firstOrNull { it.title == currentRoute.languageName }
                                if (col != null) {
                                    CollectionDetailScreen(
                                        collection = col,
                                        backLabel = currentRoute.backLabel,
                                        activeTrackId = playbackState.currentTrack?.id,
                                        playlistCountByTrackId = playlistCountByTrackId,
                                        artworkCache = container.artworkCache,
                                        bottomPaddingDp = bottomChromePaddingDp,
                                        onBack = { popRoute() },
                                        onPlayAll = { container.playbackController.playTracks(col.tracks, 0, "LANGUAGE · ${col.title}", shuffle = false) },
                                        onShuffleAll = { container.playbackController.playTracks(col.tracks, null, "LANGUAGE · ${col.title}", shuffle = true) },
                                        onPlayFromIndex = { idx -> container.playbackController.playTracks(col.tracks, idx, "LANGUAGE · ${col.title}", shuffle = null) },
                                        onToggleFavorite = { t -> scope.launch { container.libraryRepository.toggleFavorite(t) } },
                                        onPlayNext = { t -> container.playbackController.playNext(t) },
                                        onAddToQueue = { t -> container.playbackController.addToQueue(t) },
                                        onAddToPlaylist = { t -> addToPlaylistTrack = t },
                                        onEditTags = { t -> editTagsTrack = t },
                                        onDownloadTrack = { t ->
                                            scope.launch {
                                                showStatus("Downloading ${t.title}...")
                                                val res = container.mediaServerRepository.downloadTrackForOffline(t)
                                                showStatus(
                                                    res.fold(
                                                        onSuccess = { "Downloaded ${t.title} for offline playback." },
                                                        onFailure = { "Download failed: ${it.message}" }
                                                    )
                                                )
                                            }
                                        },
                                        onDownloadCollection = { tracksToDownload ->
                                            if (tracksToDownload.isNotEmpty()) {
                                                container.mediaServerRepository.startBulkDownload(tracksToDownload, label = "collection")
                                                showStatus("Downloading ${tracksToDownload.size} song(s) to your phone...")
                                            }
                                        }
                                    )
                                } else {
                                    // Only drop the route once the library has loaded (restored stacks see an empty snapshot first)
                                    if (isLibraryLoaded) LaunchedEffect(Unit) { popRoute() }
                                }
                            }
                        }
                    }
                }

                // Folding/unfolding moves the library content and Now Playing between different layouts.
                // Movable content carries their composition state (scroll positions, popped-out case,
                // active panel, animations) across that move instead of rebuilding from scratch.
                val headerTabPill: @Composable (Modifier) -> Unit = { pillModifier ->
                    SunHeaderTabPill(
                        activeTab = activeTab,
                        onSelectTab = { selectTab(it) },
                        onOpenNowPlaying = { isNowPlayingOpen = true },
                        modifier = pillModifier,
                        spaceStyle = settings.constellationLibrary
                    )
                }

                val latestActiveContent by rememberUpdatedState(renderActiveContent)
                val latestNowPlaying by rememberUpdatedState(renderNowPlaying)
                val movableActiveContent = remember { movableContentOf { latestActiveContent() } }
                val movableNowPlaying = remember { movableContentOf { latestNowPlaying() } }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                ) {
                    when (layoutMode) {
                        // 1. Wide (unfolded Fold inner screen / tablet): each page spans the screen in two
                        //    columns, tabs live in a pill in the page header and the mini player floats below.
                        SunLayoutMode.WIDE -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                CompositionLocalProvider(
                                    LocalWideLayout provides true,
                                    LocalHeaderTabPill provides if (currentRoute == TabRoute.Root) headerTabPill else null
                                ) {
                                    movableActiveContent()
                                }

                                if (showBottomMiniPlayer) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .navigationBarsPadding()
                                            .padding(horizontal = 40.dp, vertical = 14.dp)
                                    ) {
                                        renderMiniPlayer()
                                    }
                                }
                            }
                        }

                        // 2. Short landscape (phone / cover screen sideways): vertical nav rail on the left so the
                        //    content keeps the full height; optional right-edge vertical mini player.
                        SunLayoutMode.COMPACT_LANDSCAPE -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .navigationBarsPadding()
                                    .padding(start = 8.dp, top = 4.dp, bottom = 8.dp)
                            ) {
                                SunNavRail(
                                    activeTab = activeTab,
                                    isNowPlayingOpen = isNowPlayingOpen,
                                    onSelectTab = { selectTab(it) },
                                    onOpenNowPlaying = { isNowPlayingOpen = true },
                                    spaceStyle = settings.constellationLibrary
                                )

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                ) {
                                    movableActiveContent()

                                    if (showBottomMiniPlayer && !useRightMiniPlayer) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp)
                                        ) {
                                            renderMiniPlayer()
                                        }
                                    }
                                }

                                if (useRightMiniPlayer) {
                                    VerticalMiniPlayerRail(
                                        playbackState = playbackState,
                                        progressFlow = container.playbackController.progress,
                                        artworkCache = container.artworkCache,
                                        onOpenNowPlaying = { isNowPlayingOpen = true },
                                        onTogglePlayPause = { container.playbackController.togglePlayPause() },
                                        onSkipPrevious = { container.playbackController.skipPrevious() },
                                        onSkipNext = { container.playbackController.skipNext(automatic = false) },
                                        modifier = Modifier.padding(end = 8.dp),
                                        active = !isNowPlayingOpen,
                                        spaceStyle = settings.constellationLibrary
                                    )
                                } else {
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                            }
                        }

                        // 3. Portrait phone / cover screen
                        SunLayoutMode.PORTRAIT -> {
                            Box(modifier = Modifier.fillMaxSize()) {
                                movableActiveContent()

                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (showBottomMiniPlayer) {
                                        renderMiniPlayer()
                                    }

                                    SunBottomBar(
                                        activeTab = activeTab,
                                        isNowPlayingOpen = isNowPlayingOpen,
                                        onSelectTab = { selectTab(it) },
                                        onOpenNowPlaying = { isNowPlayingOpen = true },
                                        spaceStyle = settings.constellationLibrary
                                    )
                                }
                            }
                        }
                    }
                }

                // Full-screen Now Playing (every layout; wide screens get its landscape arrangement)
                AnimatedVisibility(
                    visible = isNowPlayingOpen,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it }
                ) {
                    // A hit target over the whole sheet, so taps on its empty areas don't reach the screen beneath
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                    ) {
                        movableNowPlaying()
                    }
                }

                // Full-screen Swipeable Yearly Recap Story Overlay
                BackHandler(enabled = activeYearlyRecap != null) {
                    activeRecapYear = null
                }
                AnimatedVisibility(
                    visible = activeYearlyRecap != null,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it }
                ) {
                    (activeYearlyRecap ?: lastDisplayedRecap)?.let { recap ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } }
                        ) {
                            YearlyRecapOverlay(
                                recap = recap,
                                artworkCache = container.artworkCache,
                                onExportRecap = onLaunchExportRecap,
                                onSaveTopSongsPlaylist = { targetRecap, onResult ->
                                    scope.launch {
                                        val (name, count) = container.yearlyRecapRepository.saveTopSongsPlaylist(
                                            recap = targetRecap,
                                            allTracks = snapshot.allTracks
                                        )
                                        val msg = if (count > 0) {
                                            "Saved \"$name\" ($count song${if (count == 1) "" else "s"})."
                                        } else {
                                            "None of ${targetRecap.year}'s top songs are currently in your library."
                                        }
                                        showStatus(msg)
                                        onResult(msg)
                                    }
                                },
                                onDismiss = { activeRecapYear = null }
                            )
                        }
                    }
                }

                // Global floating status toast (visible over every tab and full-screen overlay)
                AnimatedVisibility(
                    visible = toastMessage != null,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    var displayedToast by remember { mutableStateOf("") }
                    toastMessage?.let { displayedToast = it }
                    Box(
                        modifier = Modifier
                            .shadow(10.dp, CircleShape, clip = false)
                            .clip(CircleShape)
                            .background(colors.pillDark)
                            .border(1.dp, colors.cardBorder, CircleShape)
                            .clickable { toastMessage = null }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = displayedToast,
                            color = colors.pillDarkContent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Playback Error Alert Dialog
            playbackState.errorBanner?.let { err ->
                AlertDialog(
                    onDismissRequest = { container.playbackController.dismissErrorBanner() },
                    containerColor = colors.card,
                    title = { Text("Playback Issue", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = { Text(err, color = colors.secondaryInk) },
                    confirmButton = {
                        TextButton(onClick = { container.playbackController.dismissErrorBanner() }) {
                            Text("OK", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }

            // Cellular Hi-Res Streaming Decision Alert
            playbackState.pendingCellularApproval?.let { (_, reason) ->
                AlertDialog(
                    onDismissRequest = { container.playbackController.cancelCellularApproval() },
                    containerColor = colors.card,
                    title = { Text("Cellular Hi-Res Streaming", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Text(
                            "$reason\n\nStream over cellular data now, or allow hi-res cellular streaming going forward?",
                            color = colors.secondaryInk
                        )
                    },
                    confirmButton = {
                        Row {
                            TextButton(onClick = { container.playbackController.approveCellularStreaming(alwaysAllow = false) }) {
                                Text("Once", color = colors.accent, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { container.playbackController.approveCellularStreaming(alwaysAllow = true) }) {
                                Text("Always", color = colors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { container.playbackController.cancelCellularApproval() }) {
                            Text("Cancel", color = colors.secondaryInk)
                        }
                    }
                )
            }

            // Media Server Setup & Test Connection Modal
            if (showMediaServerModal) {
                var urlInput by remember(serverConfig.serverUrl) {
                    mutableStateOf(serverConfig.serverUrl)
                }
                var protocolInput by remember(serverConfig.protocol) { mutableStateOf(serverConfig.protocol) }
                var userInput by remember(serverConfig.username) { mutableStateOf(serverConfig.username) }
                var secretInput by remember { mutableStateOf("") }
                var allowHttpInput by remember(serverConfig.allowLocalNetworkHttp) { mutableStateOf(serverConfig.allowLocalNetworkHttp) }
                var testResultText by remember { mutableStateOf<String?>(null) }
                var testSucceeded by remember { mutableStateOf<Boolean?>(null) }
                var testing by remember { mutableStateOf(false) }
                var hasExistingSecret by remember { mutableStateOf(false) }

                LaunchedEffect(showMediaServerModal) {
                    hasExistingSecret = container.mediaServerRepository.hasSavedSecret()
                }

                AlertDialog(
                    onDismissRequest = { showMediaServerModal = false },
                    containerColor = colors.card,
                    title = { Text("Media Server Connection", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = when (protocolInput) {
                                    MediaServerProtocol.SUBSONIC ->
                                        "Credentials are encrypted with Android Keystore AES-256-GCM. Server is used read-only for catalog and audio streaming."
                                    MediaServerProtocol.JELLYFIN ->
                                        "API key is encrypted with Android Keystore AES-256-GCM and sent via X-Emby-Token. Stats, playlists & favorites stay on-device."
                                    MediaServerProtocol.PLEX ->
                                        "X-Plex-Token is encrypted with Android Keystore AES-256-GCM. Stats, playlists & favorites stay on-device."
                                    MediaServerProtocol.SUN_SERVER ->
                                        "Bearer token is encrypted with Android Keystore AES-256-GCM. Server is used read-only for catalog and audio streaming."
                                },
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MediaServerProtocol.entries.forEach { proto ->
                                    val selected = proto == protocolInput
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) colors.pillDark else colors.segmentTrack)
                                            .clickable { protocolInput = proto }
                                            .padding(vertical = 8.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when (proto) {
                                                MediaServerProtocol.SUBSONIC -> "Subsonic"
                                                MediaServerProtocol.JELLYFIN -> "Jellyfin"
                                                MediaServerProtocol.PLEX -> "Plex"
                                                MediaServerProtocol.SUN_SERVER -> "Custom"
                                            },
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) colors.pillDarkContent else colors.ink
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = urlInput,
                                onValueChange = { urlInput = it },
                                label = { Text("Server URL") },
                                placeholder = {
                                    Text(
                                        when (protocolInput) {
                                            MediaServerProtocol.SUBSONIC -> "https://navidrome.example.com"
                                            MediaServerProtocol.JELLYFIN -> "https://jellyfin.example.com"
                                            MediaServerProtocol.PLEX -> "http://192.168.1.10:32400"
                                            MediaServerProtocol.SUN_SERVER -> "https://music.example.com"
                                        }
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Uri
                                ),
                                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (protocolInput == MediaServerProtocol.SUBSONIC) {
                                OutlinedTextField(
                                    value = userInput,
                                    onValueChange = { userInput = it },
                                    label = { Text("Username") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.None,
                                        autoCorrectEnabled = false
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            OutlinedTextField(
                                value = secretInput,
                                onValueChange = { secretInput = it },
                                label = {
                                    Text(
                                        when {
                                            protocolInput == MediaServerProtocol.SUBSONIC && hasExistingSecret -> "Password (saved — type to replace)"
                                            protocolInput == MediaServerProtocol.SUBSONIC -> "Password"
                                            protocolInput == MediaServerProtocol.JELLYFIN && hasExistingSecret -> "API key (saved — paste to replace)"
                                            protocolInput == MediaServerProtocol.JELLYFIN -> "API key"
                                            protocolInput == MediaServerProtocol.PLEX && hasExistingSecret -> "X-Plex-Token (saved — paste to replace)"
                                            protocolInput == MediaServerProtocol.PLEX -> "X-Plex-Token"
                                            hasExistingSecret -> "Server token (saved — paste to replace)"
                                            else -> "Server token"
                                        }
                                    )
                                },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    autoCorrectEnabled = false,
                                    keyboardType = KeyboardType.Ascii
                                ),
                                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { allowHttpInput = !allowHttpInput }
                            ) {
                                Checkbox(checked = allowHttpInput, onCheckedChange = { allowHttpInput = it })
                                Text("Allow HTTP on local network (LAN / localhost)", fontSize = 12.sp, color = colors.ink)
                            }

                            if (testing || !testResultText.isNullOrBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (testing) {
                                        DiscLoader(
                                            isLoading = true,
                                            size = 24.dp,
                                            color = colors.accent,
                                            entrance = LoaderEntrance.Pop
                                        )
                                    }
                                    if (!testResultText.isNullOrBlank()) {
                                        Text(
                                            text = testResultText!!,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = when (testSucceeded) {
                                                true -> colors.accent
                                                false -> colors.danger
                                                null -> colors.secondaryInk
                                            }
                                        )
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    enabled = !testing && urlInput.isNotBlank(),
                                    onClick = {
                                        testing = true
                                        testSucceeded = null
                                        testResultText = "Testing server connection..."
                                        val candidate = serverConfig.copy(
                                            serverUrl = urlInput.trim(),
                                            protocol = protocolInput,
                                            username = userInput.trim(),
                                            allowLocalNetworkHttp = allowHttpInput
                                        )
                                        scope.launch {
                                            val res = container.mediaServerRepository.testConnection(candidate, secretInput.trim())
                                            testResultText = res.message
                                            testSucceeded = res.ok
                                            testing = false
                                        }
                                    }
                                ) {
                                    Text("Test Connection", color = colors.ink, fontWeight = FontWeight.Bold)
                                }

                                if (serverConfig.isConfigured) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                container.mediaServerRepository.disconnectServer(clearImportedCatalog = false)
                                                showStatus("Disconnected from media server.")
                                            }
                                            showMediaServerModal = false
                                        }
                                    ) {
                                        Text("Disconnect", color = colors.danger)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !testing && urlInput.isNotBlank(),
                            onClick = {
                                testing = true
                                testSucceeded = null
                                testResultText = "Verifying server connection..."
                                val candidate = serverConfig.copy(
                                    serverUrl = urlInput.trim(),
                                    protocol = protocolInput,
                                    username = userInput.trim(),
                                    allowLocalNetworkHttp = allowHttpInput
                                )
                                val trimmedSecret = secretInput.trim()
                                scope.launch {
                                    val check = container.mediaServerRepository.testConnection(candidate, trimmedSecret)
                                    testResultText = check.message
                                    testSucceeded = check.ok
                                    if (!check.ok) {
                                        testing = false
                                        return@launch
                                    }
                                    val saved = container.mediaServerRepository.saveServerConfiguration(candidate, trimmedSecret)
                                    saved.fold(
                                        onSuccess = { cfg ->
                                            testing = false
                                            showStatus("Connected to ${cfg.protocol.label} — syncing catalog...")
                                            showMediaServerModal = false
                                            val syncRes = container.mediaServerRepository.refreshCatalog(fullReset = false)
                                            showStatus(
                                                syncRes.fold(
                                                    onSuccess = { count -> "Connected · synced $count song(s) from ${cfg.protocol.label}." },
                                                    onFailure = { err -> "Catalog sync failed: ${err.message}" }
                                                )
                                            )
                                        },
                                        onFailure = { err ->
                                            testResultText = err.message ?: "Invalid configuration."
                                            testSucceeded = false
                                            testing = false
                                        }
                                    )
                                }
                            }
                        ) {
                            Text("Save & Connect", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showMediaServerModal = false }) {
                            Text("Cancel", color = colors.secondaryInk)
                        }
                    }
                )
            }

            // Import Backup Preview & Merge/Replace Confirmation Dialog
            pendingBackupManifest?.let { manifest ->
                var selectedMode by remember(manifest) { mutableStateOf(BackupImportMode.MERGE) }
                var restoreSettings by remember(manifest) { mutableStateOf(manifest.includesSettings) }
                val exportedDate = remember(manifest.exportedAtMs) {
                    android.text.format.DateFormat.format("MMM d, yyyy · h:mm a", manifest.exportedAtMs).toString()
                }
                AlertDialog(
                    onDismissRequest = onDismissBackupImport,
                    containerColor = colors.card,
                    title = { Text("Import Library Backup", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Exported $exportedDate (v${manifest.appVersion})",
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                            Text(
                                text = buildString {
                                    append("${manifest.playlistCount} playlist(s) · ${manifest.favoriteCount} favorite(s) · ${manifest.listenSessionCount} play(s)")
                                    append("\n${manifest.trackStateCount} song state(s) · ${manifest.artworkCount} image(s) · ${manifest.lyricsCount} lyrics")
                                    if (manifest.yearlyRecapCount > 0) {
                                        append(" · ${manifest.yearlyRecapCount} recap(s)")
                                    }
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink
                            )
                            HorizontalDivider(color = colors.cardBorder)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedMode = BackupImportMode.MERGE }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = selectedMode == BackupImportMode.MERGE,
                                    onClick = { selectedMode = BackupImportMode.MERGE },
                                    colors = RadioButtonDefaults.colors(selectedColor = colors.accentInk)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Merge with existing data", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.ink)
                                    Text(
                                        "Combines playlists, deduplicates listening history, and keeps existing local favorites and overrides.",
                                        fontSize = 11.sp,
                                        color = colors.secondaryInk
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedMode = BackupImportMode.REPLACE }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(
                                    selected = selectedMode == BackupImportMode.REPLACE,
                                    onClick = { selectedMode = BackupImportMode.REPLACE },
                                    colors = RadioButtonDefaults.colors(selectedColor = colors.danger)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Replace existing data", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.danger)
                                    Text(
                                        "Replaces playlists, listening stats, favorites, overrides, and EQ with this backup. Audio files stay intact.",
                                        fontSize = 11.sp,
                                        color = colors.secondaryInk
                                    )
                                }
                            }
                            if (manifest.includesSettings) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { restoreSettings = !restoreSettings }
                                ) {
                                    Checkbox(checked = restoreSettings, onCheckedChange = { restoreSettings = it })
                                    Text("Restore appearance, shelf & EQ settings", fontSize = 12.sp, color = colors.ink)
                                }
                            }
                            Text(
                                text = "Songs not yet on this device will automatically re-link their favorites, playlists, and overrides as soon as you import or sync your music.",
                                fontSize = 11.sp,
                                color = colors.secondaryInk
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { onConfirmBackupImport(selectedMode, restoreSettings) }) {
                            Text(
                                text = if (selectedMode == BackupImportMode.REPLACE) "Replace & Import" else "Merge & Import",
                                color = if (selectedMode == BackupImportMode.REPLACE) colors.danger else colors.accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = onDismissBackupImport) {
                            Text("Cancel", color = colors.secondaryInk)
                        }
                    }
                )
            }

            // Add / Manage Playlists Modal
            addToPlaylistTrack?.let { track ->
                var quickName by remember(track.id) { mutableStateOf("") }
                val memberCount = snapshot.playlists.count { track.id in it.trackIds }
                AlertDialog(
                    onDismissRequest = { addToPlaylistTrack = null },
                    containerColor = colors.card,
                    title = {
                        Column {
                            Text("Playlists", color = colors.ink, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (memberCount > 0) {
                                    "${track.title} · in $memberCount ${if (memberCount == 1) "playlist" else "playlists"}"
                                } else {
                                    track.title
                                },
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                        }
                    },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            snapshot.playlists.forEach { pl ->
                                val alreadyIn = track.id in pl.trackIds
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (alreadyIn) colors.accentSoft else colors.segmentTrack.copy(alpha = 0.6f)
                                        )
                                        .clickable {
                                            scope.launch {
                                                if (alreadyIn) {
                                                    container.libraryRepository.removeTrackFromPlaylist(pl.id, track.id)
                                                } else {
                                                    container.libraryRepository.addTracksToPlaylist(pl.id, listOf(track.id))
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Checkbox(
                                            checked = alreadyIn,
                                            onCheckedChange = { checked ->
                                                scope.launch {
                                                    if (checked) {
                                                        container.libraryRepository.addTracksToPlaylist(pl.id, listOf(track.id))
                                                    } else {
                                                        container.libraryRepository.removeTrackFromPlaylist(pl.id, track.id)
                                                    }
                                                }
                                            }
                                        )
                                        Text(
                                            text = pl.name,
                                            fontWeight = if (alreadyIn) FontWeight.Bold else FontWeight.SemiBold,
                                            color = colors.ink
                                        )
                                    }
                                    Text(
                                        text = if (alreadyIn) "IN · ${pl.trackIds.size}" else "${pl.trackIds.size}",
                                        color = if (alreadyIn) colors.ink else colors.secondaryInk,
                                        fontWeight = if (alreadyIn) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            HorizontalDivider(color = colors.cardBorder)
                            OutlinedTextField(
                                value = quickName,
                                onValueChange = { quickName = it },
                                placeholder = { Text("Or create new playlist...") },
                                singleLine = true
                            )
                        }
                    },
                    confirmButton = {
                        if (quickName.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    val name = quickName.trim()
                                    scope.launch {
                                        val pl = container.libraryRepository.createPlaylist(name)
                                        container.libraryRepository.addTracksToPlaylist(pl.id, listOf(track.id))
                                    }
                                    addToPlaylistTrack = null
                                }
                            ) {
                                Text("Create & Add", color = colors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { addToPlaylistTrack = null }) {
                            Text("Close", color = colors.secondaryInk)
                        }
                    }
                )
            }

            // Edit Metadata Overrides Modal (never writes to original audio file; keeps AlbumDetail stable!)
            editTagsTrack?.let { track ->
                var title by remember(track.id) { mutableStateOf(track.title) }
                var artist by remember(track.id) { mutableStateOf(track.artist) }
                var album by remember(track.id) { mutableStateOf(track.album) }
                var genre by remember(track.id) { mutableStateOf(track.genreOverride ?: track.effectiveGenre.takeIf { it != "Unknown" }.orEmpty()) }
                var language by remember(track.id) { mutableStateOf(track.languageOverride ?: track.effectiveLanguage.takeIf { it != "Unknown" }.orEmpty()) }
                var fetchingMetadata by remember(track.id) { mutableStateOf(false) }
                var fetchStatus by remember(track.id) { mutableStateOf<String?>(null) }

                AlertDialog(
                    onDismissRequest = { editTagsTrack = null },
                    containerColor = colors.card,
                    title = { Text("Edit Metadata Overrides", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Stored in Sun's local database; original audio files are never modified.",
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                            OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Artist") }, singleLine = true)
                            OutlinedTextField(value = album, onValueChange = { album = it }, label = { Text("Album") }, singleLine = true)
                            OutlinedTextField(value = genre, onValueChange = { genre = it }, label = { Text("Genre Override") }, singleLine = true)
                            OutlinedTextField(value = language, onValueChange = { language = it }, label = { Text("Language Override") }, singleLine = true)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    enabled = !fetchingMetadata,
                                    onClick = {
                                        fetchingMetadata = true
                                        fetchStatus = "Searching iTunes, MusicBrainz & lyrics..."
                                        val candidateTrack = track.copy(
                                            title = title.trim().ifEmpty { track.title },
                                            artist = artist.trim().ifEmpty { track.artist },
                                            album = album.trim().ifEmpty { track.album },
                                            genreOverride = genre.trim().takeIf { it.isNotEmpty() },
                                            languageOverride = language.trim().takeIf { it.isNotEmpty() }
                                        )
                                        scope.launch {
                                            val result = container.metadataEnrichmentEngine.enrichSingleTrack(candidateTrack, snapshot.allTracks)
                                            if (result.genre != null && genre.isBlank()) genre = result.genre
                                            if (result.language != null && language.isBlank()) language = result.language
                                            val parts = buildList {
                                                if (result.genre != null) add("genre (${result.genre})")
                                                if (result.language != null) add("language (${result.language})")
                                                if (result.artworkKey != null) add("cover art")
                                            }
                                            fetchStatus = if (parts.isNotEmpty()) {
                                                "Fetched ${parts.joinToString(", ")}."
                                            } else {
                                                "No additional missing metadata found."
                                            }
                                            fetchingMetadata = false
                                        }
                                    }
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (fetchingMetadata) {
                                            DiscLoader(
                                                isLoading = true,
                                                size = 22.dp,
                                                color = colors.accentInk,
                                                entrance = LoaderEntrance.Pop
                                            )
                                        }
                                        Text(
                                            text = if (fetchingMetadata) "Fetching..." else "Fetch missing online",
                                            color = colors.accentInk,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            if (!fetchStatus.isNullOrBlank()) {
                                Text(
                                    text = fetchStatus!!,
                                    fontSize = 12.sp,
                                    color = colors.secondaryInk
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val cleanArtist = artist.trim().ifEmpty { "Unknown Artist" }
                                val cleanAlbum = album.trim().ifEmpty { "Unknown Album" }
                                val routeSnapshot = currentRoute
                                val updatedAlbumArtist = when {
                                    track.albumArtist.isNullOrBlank() -> track.albumArtist
                                    track.albumArtist.trim().equals(track.artist.trim(), ignoreCase = true) -> cleanArtist
                                    else -> track.albumArtist
                                }
                                val newKey = if (routeSnapshot is TabRoute.AlbumDetail && routeSnapshot.albumKey == track.albumKey) {
                                    val newOwner = updatedAlbumArtist?.takeIf { it.isNotBlank() }
                                        ?: ArtistCredits.primaryArtist(cleanArtist)
                                    "${newOwner.trim().lowercase()}::${cleanAlbum.trim().lowercase()}"
                                } else {
                                    null
                                }
                                val capturedTitle = title
                                val capturedArtist = artist
                                val capturedAlbum = album
                                val capturedGenre = genre
                                val capturedLanguage = language
                                editTagsTrack = null
                                scope.launch {
                                    container.libraryRepository.updateTrackMetadata(
                                        trackId = track.id,
                                        title = capturedTitle,
                                        artist = capturedArtist,
                                        album = capturedAlbum,
                                        genreOverride = capturedGenre,
                                        languageOverride = capturedLanguage
                                    )
                                    if (routeSnapshot is TabRoute.AlbumDetail && newKey != null && newKey != routeSnapshot.albumKey) {
                                        replaceTopRoute(routeSnapshot.copy(albumKey = newKey))
                                    }
                                }
                            }
                        ) {
                            Text("Save", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { editTagsTrack = null }) {
                            Text("Cancel", color = colors.secondaryInk)
                        }
                    }
                )
            }

            // Genre Metadata Review Modal
            if (showGenreReviewModal) {
                val reviewTracks = snapshot.allTracks.filter { it.needsGenreReview }
                AlertDialog(
                    onDismissRequest = { showGenreReviewModal = false },
                    containerColor = colors.card,
                    title = { Text("Genre Metadata Review", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (reviewTracks.isEmpty()) {
                                Text("No tracks need genre review right now.", color = colors.secondaryInk)
                            } else {
                                reviewTracks.forEach { t ->
                                    val suggestion = t.suggestedGenre
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.segmentTrack.copy(alpha = 0.5f))
                                            .padding(10.dp)
                                    ) {
                                        Text(t.title, fontWeight = FontWeight.Bold, color = colors.ink)
                                        Text(
                                            text = if (suggestion != null) {
                                                "${t.artist} · Suggested: $suggestion"
                                            } else {
                                                "${t.artist} · No auto-suggestion (tap Edit)"
                                            },
                                            fontSize = 12.sp,
                                            color = colors.secondaryInk
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (suggestion != null) {
                                                TextButton(onClick = {
                                                    scope.launch { container.genreInferenceEngine.approveSuggestion(t.id, suggestion) }
                                                }) {
                                                    Text("Approve", color = colors.accent, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            TextButton(onClick = {
                                                scope.launch { container.genreInferenceEngine.rejectSuggestion(t.id) }
                                            }) {
                                                Text("Dismiss", color = colors.secondaryInk)
                                            }
                                            TextButton(onClick = {
                                                showGenreReviewModal = false
                                                editTagsTrack = t
                                            }) {
                                                Text("Edit", color = colors.ink)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showGenreReviewModal = false }) {
                            Text("Done", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }

            // Hidden Artists Modal
            if (showHiddenArtistsModal) {
                AlertDialog(
                    onDismissRequest = { showHiddenArtistsModal = false },
                    containerColor = colors.card,
                    title = { Text("Hidden Artists", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (snapshot.hiddenArtistDisplayNames.isEmpty()) {
                                Text("No artists are hidden. Open any artist page to hide them from the main Shelf.", color = colors.secondaryInk)
                            } else {
                                snapshot.hiddenArtistDisplayNames.forEach { name ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(name, fontWeight = FontWeight.SemiBold, color = colors.ink)
                                        TextButton(onClick = { scope.launch { container.libraryRepository.unhideArtist(name) } }) {
                                            Text("Unhide", color = colors.accent, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showHiddenArtistsModal = false }) {
                            Text("Done", color = colors.accent)
                        }
                    }
                )
            }

            // Interactive Duplicates Finder Modal (inspect quality/path, play copy, or remove duplicate copy)
            if (showDuplicatesModal) {
                AlertDialog(
                    onDismissRequest = { showDuplicatesModal = false },
                    containerColor = colors.card,
                    title = { Text("Duplicates", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (snapshot.duplicates.isEmpty()) {
                                Text("No duplicate tracks detected in your library.", color = colors.secondaryInk)
                            } else {
                                snapshot.duplicates.forEach { dup ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.segmentTrack.copy(alpha = 0.5f))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("${dup.title} — ${dup.artist}", fontWeight = FontWeight.Bold, color = colors.ink)
                                        dup.tracks.forEachIndexed { idx, copy ->
                                            val spec = copy.technicalBadge ?: copy.codec ?: "AUDIO"
                                            val origin = copy.relativePath.ifBlank { copy.source.wireValue }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Copy ${idx + 1} · $spec · ${ArtistCredits.formatDuration(copy.durationMs)}",
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colors.ink
                                                    )
                                                    Text(
                                                        text = "${copy.album} · $origin",
                                                        fontSize = 11.sp,
                                                        color = colors.secondaryInk
                                                    )
                                                }
                                                TextButton(
                                                    onClick = {
                                                        container.playbackController.playTracks(dup.tracks, idx, "DUPLICATES", shuffle = false)
                                                    }
                                                ) {
                                                    Text("Play", color = colors.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                TextButton(
                                                    onClick = {
                                                        scope.launch {
                                                            container.libraryRepository.deleteTrack(copy.id)
                                                            showStatus("Removed duplicate copy of ${copy.title}.")
                                                        }
                                                    }
                                                ) {
                                                    Text("Remove", color = colors.danger, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showDuplicatesModal = false }) {
                            Text("Close", color = colors.accent)
                        }
                    }
                )
            }

            // Playback Issues & Log Modal
            if (showPlaybackIssuesModal) {
                AlertDialog(
                    onDismissRequest = { showPlaybackIssuesModal = false },
                    containerColor = colors.card,
                    title = { Text("Playback Issues & Log", color = colors.ink, fontWeight = FontWeight.Bold) },
                    text = {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (playbackIssues.isEmpty()) {
                                Text("No playback issues recorded.", color = colors.secondaryInk)
                            } else {
                                playbackIssues.forEach { issue ->
                                    Column {
                                        Text("${issue.category} · ${issue.trackTitle ?: "System"}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.ink)
                                        Text(issue.message, fontSize = 12.sp, color = colors.secondaryInk)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showPlaybackIssuesModal = false }) {
                            Text("Close", color = colors.accent)
                        }
                    },
                    dismissButton = {
                        if (playbackIssues.isNotEmpty()) {
                            TextButton(onClick = { scope.launch { container.libraryRepository.clearPlaybackIssues() } }) {
                                Text("Clear Log", color = colors.danger)
                            }
                        }
                    }
                )
            }
        }
        DiscFlightOverlay(discFlight, container.artworkCache)
        }
    }
}
