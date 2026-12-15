package com.sunmusic.app.ui.shelf

import com.sunmusic.app.ui.components.LocalWideLayout
import com.sunmusic.app.ui.components.SunRootHeader
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.model.AlbumGroup
import com.sunmusic.app.core.model.ArtistCredits
import com.sunmusic.app.core.model.ArtistSummary
import com.sunmusic.app.core.model.CollectionGroup
import com.sunmusic.app.core.model.ShelfBrowseMode
import com.sunmusic.app.core.model.ShelfMaterial
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.core.model.ShelfSortOrder
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.CdJewelCaseCard
import com.sunmusic.app.ui.components.StylizedCollectionDisc
import com.sunmusic.app.ui.components.SunArtworkSurface
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal data class RackItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val spineCenterLabel: String,
    val catalogCode: String,
    val yearLabel: String,
    val indexLetter: String,
    val artworkSeed: String,
    val artworkKey: String?,
    val supportsInlinePopOut: Boolean = false
)

@Composable
fun ShelfScreen(
    snapshot: LibrarySnapshot,
    isLibraryLoaded: Boolean = true,
    browseMode: ShelfBrowseMode,
    sortOrder: ShelfSortOrder,
    activeTrackId: String? = null,
    playlistCountByTrackId: Map<String, Int> = emptyMap(),
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    onOpenNowPlaying: () -> Unit = {},
    onSelectBrowseMode: (ShelfBrowseMode) -> Unit,
    onSelectSortOrder: (ShelfSortOrder) -> Unit,
    onShuffleAll: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAlbum: (AlbumGroup) -> Unit,
    onOpenArtist: (ArtistSummary) -> Unit,
    onOpenCollection: (CollectionGroup) -> Unit,
    onPlayTrackInList: (List<Track>, Int, String) -> Unit,
    onToggleFavorite: (Track) -> Unit = {},
    onAddToPlaylist: (Track) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onEditTags: (Track) -> Unit = {},
    onImportMusic: () -> Unit,
    onLoadDemoLibrary: () -> Unit,
    onSetShelfStyle: (ShelfStyle) -> Unit = {}
) {
    val colors = LocalSunColors.current
    var showMenu by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Short windows (landscape phone / cover screen) get a slimmer header so the rack keeps its height
        val compactHeader = maxHeight < 420.dp
        Column(modifier = Modifier.fillMaxSize()) {
            // Header row: "Shelf" + Sort/Browse, Shuffle All, Search circular buttons
            SunRootHeader(title = "Shelf", compact = compactHeader) {
                Box {
                    ShelfHeaderCircleButton(
                        icon = Icons.Rounded.SwapVert,
                        contentDescription = "Browse and sort",
                        background = colors.card,
                        tint = colors.ink,
                        onClick = { showMenu = true }
                    )
                    ShelfBrowseSortMenu(
                        expanded = showMenu,
                        browseMode = browseMode,
                        sortOrder = sortOrder,
                        onDismiss = { showMenu = false },
                        onSelectBrowseMode = {
                            onSelectBrowseMode(it)
                            showMenu = false
                        },
                        onSelectSortOrder = {
                            onSelectSortOrder(it)
                            showMenu = false
                        }
                    )
                }

                ShelfHeaderCircleButton(
                    icon = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle all",
                    background = colors.pillDark,
                    tint = colors.pillDarkContent,
                    onClick = onShuffleAll
                )

                ShelfHeaderCircleButton(
                    icon = Icons.Rounded.Search,
                    contentDescription = "Search library",
                    background = colors.card,
                    tint = colors.ink,
                    onClick = onOpenSearch
                )
            }

            if (LocalAppSettings.current.shelfStyleSwitcher) {
                ShelfStyleSwitcher(
                    style = LocalAppSettings.current.shelfStyle,
                    onSelect = onSetShelfStyle,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = if (compactHeader) 2.dp else 6.dp)
                )
            }

            if (snapshot.visibleTracks.isEmpty()) {
                if (!isLibraryLoaded) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = bottomPaddingDp.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        com.sunmusic.app.ui.components.DiscLoader(
                            isLoading = true,
                            size = 56.dp,
                            color = colors.accent,
                            entrance = com.sunmusic.app.ui.components.LoaderEntrance.Drop
                        )
                    }
                    return@BoxWithConstraints
                }
                EmptyShelfState(
                    onImportMusic = onImportMusic,
                    onLoadDemoLibrary = onLoadDemoLibrary,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomPaddingDp.dp)
                )
                return@BoxWithConstraints
            }

            when (browseMode) {
                ShelfBrowseMode.ALBUMS -> {
                    val sortedAlbums = remember(snapshot.albums, sortOrder) {
                        sortAlbums(snapshot.albums, sortOrder)
                    }
                    val rackItems = remember(sortedAlbums) {
                        sortedAlbums.map { album ->
                            RackItem(
                                id = album.key,
                                title = album.title,
                                subtitle = album.artist,
                                spineCenterLabel = "${album.artist.uppercase()} · ${album.title.uppercase()}",
                                catalogCode = album.catalogCode,
                                yearLabel = album.year?.toString() ?: "----",
                                indexLetter = album.indexLetter,
                                artworkSeed = "${album.artist} ${album.title}",
                                artworkKey = album.artworkKey,
                                supportsInlinePopOut = true
                            )
                        }
                    }
                    val isAlphaSorted = sortOrder == ShelfSortOrder.NAME_AZ || sortOrder == ShelfSortOrder.NAME_ZA
                    val isReverseAlpha = sortOrder == ShelfSortOrder.NAME_ZA
                    FullHeightCdRackScene(
                        items = rackItems,
                        artworkCache = artworkCache,
                        showAlphabetScrubber = isAlphaSorted,
                        reverseAlphabet = isReverseAlpha,
                        bottomPaddingDp = bottomPaddingDp,
                        onOpenItem = { idx -> sortedAlbums.getOrNull(idx)?.let(onOpenAlbum) }
                    )
                }

                ShelfBrowseMode.ARTISTS -> {
                    val sortedArtists = remember(snapshot.artists, sortOrder) {
                        sortArtists(snapshot.artists, sortOrder)
                    }
                    val rackItems = remember(sortedArtists) {
                        sortedArtists.map { artist ->
                            val albumCountLabel = if (artist.albums.size == 1) "1 ALBUM" else "${artist.albums.size} ALBUMS"
                            RackItem(
                                id = artist.name,
                                title = artist.name,
                                subtitle = albumCountLabel,
                                spineCenterLabel = "${artist.name.uppercase()} · $albumCountLabel",
                                catalogCode = artist.catalogCode,
                                yearLabel = artist.latestYear?.toString() ?: "----",
                                indexLetter = artist.indexLetter,
                                artworkSeed = artist.name,
                                artworkKey = artist.representativeArtworkKey,
                                supportsInlinePopOut = false
                            )
                        }
                    }
                    val isAlphaSorted = sortOrder == ShelfSortOrder.NAME_AZ || sortOrder == ShelfSortOrder.NAME_ZA
                    val isReverseAlpha = sortOrder == ShelfSortOrder.NAME_ZA
                    FullHeightCdRackScene(
                        items = rackItems,
                        artworkCache = artworkCache,
                        showAlphabetScrubber = isAlphaSorted,
                        reverseAlphabet = isReverseAlpha,
                        bottomPaddingDp = bottomPaddingDp,
                        onOpenItem = { idx -> sortedArtists.getOrNull(idx)?.let(onOpenArtist) },
                        // The artist page has no disc to land on, so it just opens
                        walletTap = WalletTap.NONE
                    )
                }

                ShelfBrowseMode.SONGS -> {
                    val sortedSongs = remember(snapshot.visibleTracks, sortOrder) {
                        when (sortOrder) {
                            ShelfSortOrder.NAME_AZ -> snapshot.visibleTracks.sortedBy { ArtistCredits.sortKey(it.title) }
                            ShelfSortOrder.NAME_ZA -> snapshot.visibleTracks.sortedByDescending { ArtistCredits.sortKey(it.title) }
                            ShelfSortOrder.NEWEST_RELEASES -> snapshot.visibleTracks.sortedByDescending { it.year ?: 0 }
                            ShelfSortOrder.RECENTLY_ADDED -> snapshot.visibleTracks.sortedByDescending { it.addedAt }
                        }
                    }
                    val isAlphaSorted = sortOrder == ShelfSortOrder.NAME_AZ || sortOrder == ShelfSortOrder.NAME_ZA
                    val isReverseAlpha = sortOrder == ShelfSortOrder.NAME_ZA
                    val songList: @Composable (Boolean) -> Unit = { tapeStyle ->
                        SongsShelfList(
                            tapeStyle = tapeStyle,
                            tracks = sortedSongs,
                            activeTrackId = activeTrackId,
                            playlistCountByTrackId = playlistCountByTrackId,
                            artworkCache = artworkCache,
                            showAlphabetScrubber = isAlphaSorted,
                            reverseAlphabet = isReverseAlpha,
                            bottomPaddingDp = bottomPaddingDp,
                            onSelectTrack = { idx -> onPlayTrackInList(sortedSongs, idx, "SONGS") },
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onEditTags = onEditTags
                        )
                    }
                    if (LocalAppSettings.current.shelfStyle == ShelfStyle.CD_WALLET) {
                        // A disc per song on the inner screen; the cover screen keeps the full song list on tape
                        val songItems = remember(sortedSongs) {
                            sortedSongs.map { t ->
                                RackItem(
                                    id = t.id,
                                    title = t.title,
                                    subtitle = t.artist,
                                    spineCenterLabel = t.title.uppercase(),
                                    catalogCode = "",
                                    yearLabel = t.year?.toString() ?: "----",
                                    indexLetter = ArtistCredits.indexLetter(t.title),
                                    artworkSeed = "${t.artist} ${t.album}",
                                    artworkKey = t.artworkKey
                                )
                            }
                        }
                        CdWalletBinder(
                            items = songItems,
                            showLetterTabs = isAlphaSorted,
                            reverseAlphabet = isReverseAlpha,
                            bottomPaddingDp = bottomPaddingDp,
                            artworkCache = artworkCache,
                            // Straight to Now Playing, no pull-out
                            onOpenItem = { idx ->
                                onPlayTrackInList(sortedSongs, idx, "SONGS")
                                onOpenNowPlaying()
                            },
                            narrowContent = { songList(true) },
                            tapAnimation = WalletTap.NONE,
                            songActions = WalletSongActions(
                                activeItemId = activeTrackId,
                                onQueue = { idx -> sortedSongs.getOrNull(idx)?.let(onAddToQueue) },
                                onPlayNext = { idx -> sortedSongs.getOrNull(idx)?.let(onPlayNext) }
                            )
                        )
                    } else {
                        songList(false)
                    }
                }

                ShelfBrowseMode.GENRES -> {
                    val sortedGenres = remember(snapshot.genres, sortOrder) { sortCollections(snapshot.genres, sortOrder) }
                    CollectionShelf(
                        titleLabel = "GENRES · ${sortedGenres.size}",
                        collections = sortedGenres,
                        sortOrder = sortOrder,
                        artworkCache = artworkCache,
                        bottomPaddingDp = bottomPaddingDp,
                        onOpenCollection = onOpenCollection
                    )
                }

                ShelfBrowseMode.LANGUAGES -> {
                    val sortedLanguages = remember(snapshot.languages, sortOrder) { sortCollections(snapshot.languages, sortOrder) }
                    CollectionShelf(
                        titleLabel = "LANGUAGES · ${sortedLanguages.size}",
                        collections = sortedLanguages,
                        sortOrder = sortOrder,
                        artworkCache = artworkCache,
                        bottomPaddingDp = bottomPaddingDp,
                        onOpenCollection = onOpenCollection
                    )
                }
            }
        }
    }
}

/**
 * Full-height scrollable physical CD Rack:
 * - Spines fill the rack vertically inside Wood/Glass/Metal/Matte rails
 * - Tapping an album spine pops its jewel case open INLINE inside the rack; tapping the popped-out cover opens Album Detail
 * - Tapping an artist spine opens Artist Detail directly
 */
@Composable
private fun FullHeightCdRackScene(
    items: List<RackItem>,
    artworkCache: ArtworkCache,
    showAlphabetScrubber: Boolean,
    reverseAlphabet: Boolean,
    bottomPaddingDp: Int,
    onOpenItem: (Int) -> Unit,
    walletTap: WalletTap = WalletTap.PULL_AND_FLY
) {
    when (LocalAppSettings.current.shelfStyle) {
        ShelfStyle.CD_WALLET -> CdWalletBinder(
            items = items,
            showLetterTabs = showAlphabetScrubber,
            bottomPaddingDp = bottomPaddingDp,
            artworkCache = artworkCache,
            onOpenItem = onOpenItem,
            reverseAlphabet = reverseAlphabet,
            tapAnimation = walletTap
        )
        ShelfStyle.STANDARD -> StandardRacks(items, artworkCache, showAlphabetScrubber, reverseAlphabet, bottomPaddingDp, onOpenItem)
    }
}

@Composable
private fun StandardRacks(
    items: List<RackItem>,
    artworkCache: ArtworkCache,
    showAlphabetScrubber: Boolean,
    reverseAlphabet: Boolean,
    bottomPaddingDp: Int,
    onOpenItem: (Int) -> Unit
) {
    val rackColumn: @Composable (Modifier, Int) -> Unit = { modifier, initialIndex ->
        CdRackColumn(
            items, artworkCache, showAlphabetScrubber, reverseAlphabet, bottomPaddingDp, onOpenItem,
            modifier = modifier,
            initialIndex = initialIndex
        )
    }
    if (!LocalWideLayout.current || items.size < 8) {
        rackColumn(Modifier, 0)
        return
    }
    // Wide screens: two racks of the same library side by side, each scrolling on its own (the
    // second starts halfway through) so two parts of the collection can be browsed at once
    Row(modifier = Modifier.fillMaxSize()) {
        rackColumn(Modifier.weight(1f), 0)
        rackColumn(Modifier.weight(1f), items.size / 2)
    }
}

@Composable
private fun CdRackColumn(
    items: List<RackItem>,
    artworkCache: ArtworkCache,
    showAlphabetScrubber: Boolean,
    reverseAlphabet: Boolean,
    bottomPaddingDp: Int,
    onOpenItem: (Int) -> Unit,
    modifier: Modifier = Modifier,
    initialIndex: Int = 0
) {
    if (items.isEmpty()) return
    val colors = LocalSunColors.current
    val settings = LocalAppSettings.current
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val scope = rememberCoroutineScope()
    val rackGeometry = remember { RackGeometry() }

    var poppedOutItemId by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = poppedOutItemId != null) {
        poppedOutItemId = null
    }
    val presentLetters = remember(items) { items.map { it.indexLetter }.toSet() }
    val centerSelectionFloat by remember(items) {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) 0f
            else {
                val mid = (visible.first().index + visible.last().index) * 0.5f
                rackGeometry.clampSelection(mid, items.size)
            }
        }
    }
    val activeLetter by remember(items) {
        derivedStateOf {
            val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, items.lastIndex)
            items[firstIdx].indexLetter
        }
    }

    Row(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 16.dp, end = if (showAlphabetScrubber) 4.dp else 16.dp, top = 4.dp, bottom = bottomPaddingDp.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Physical CD Rack Frame housing the scrollable LazyColumn of spines
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .shadow(8.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black.copy(alpha = 0.22f))
                .clip(RoundedCornerShape(10.dp))
        ) {
            PhysicalRackBackdrop(
                material = settings.shelfMaterial,
                lightColor = colors.shelfFrameLight,
                darkColor = colors.shelfFrameDark,
                slotColor = colors.shelfSlotBg,
                modifier = Modifier.fillMaxSize()
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 9.dp, vertical = 8.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
                    val isPoppedOut = item.supportsInlinePopOut && poppedOutItemId == item.id

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                    ) {
                        if (!isPoppedOut) {
                            val reducedMotion = settings.reducedMotion
                            val rowModifier = Modifier
                                    .fillMaxWidth()
                                    .height(35.dp)
                                    .graphicsLayer {
                                        // Read scroll-derived perspective here (draw phase only) so
                                        // scrolling the rack never recomposes the spines.
                                        if (!reducedMotion) {
                                            val center = centerSelectionFloat
                                            val spineScale = rackGeometry.spineScale(idx, center)
                                            scaleX = spineScale
                                            scaleY = spineScale
                                            rotationX = (idx - center).coerceIn(-6f, 6f) * -1.4f
                                        }
                                        cameraDistance = 16f * density
                                    }
                            CdSpineRow(
                                item = item,
                                modifier = rowModifier.clickable {
                                    if (item.supportsInlinePopOut) {
                                        poppedOutItemId = item.id
                                    } else {
                                        onOpenItem(idx)
                                    }
                                }
                            )
                        }

                        // Inline Pop-Out CD Jewel Case when an album spine is tapped (with collapse button)
                        AnimatedVisibility(
                            visible = isPoppedOut,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            // Keep the whole case visible in short (landscape / cover screen) and wide racks
                            val viewportHeightDp = with(LocalDensity.current) {
                                listState.layoutInfo.viewportSize.height.toDp()
                            }
                            val caseMaxWidth = if (viewportHeightDp > 0.dp) {
                                (viewportHeightDp * 0.86f).coerceIn(160.dp, 380.dp)
                            } else {
                                380.dp
                            }
                            // The case tips forward out of its rack slot (hinged at the top) as it slides out
                            val tilt by transition.animateFloat(
                                transitionSpec = { spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow) },
                                label = "casePullTilt"
                            ) { state -> if (state == EnterExitState.Visible) 0f else 72f }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .graphicsLayer {
                                        if (!settings.reducedMotion) {
                                            transformOrigin = TransformOrigin(0.5f, 0f)
                                            rotationX = tilt
                                            cameraDistance = 12f * density
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                CdJewelCaseCard(
                                    seed = item.artworkSeed,
                                    artworkKey = item.artworkKey,
                                    artworkCache = artworkCache,
                                    bannerTitle = item.title,
                                    showLeftSpine = true,
                                    modifier = Modifier
                                        .widthIn(max = caseMaxWidth)
                                        .fillMaxWidth(0.95f)
                                        .aspectRatio(1.02f)
                                        .clickable { onOpenItem(idx) }
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 16.dp)
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xCC181917))
                                        .clickable { poppedOutItemId = null },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Slide case back into rack",
                                        tint = Color(0xFFF6F7F2),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showAlphabetScrubber) {
            Spacer(modifier = Modifier.width(4.dp))

            // Vertical A–Z (or Z–A) Alphabet Scrubber on right edge
            AlphabetScrubber(
                activeLetter = activeLetter,
                presentLetters = presentLetters,
                reversed = reverseAlphabet,
                onSelectLetter = { letter ->
                    val targetIdx = items.indexOfFirst { it.indexLetter == letter }
                    if (targetIdx >= 0) {
                        scope.launch { listState.scrollToItem(targetIdx) }
                    }
                },
                modifier = Modifier
                    .width(24.dp)
                    .fillMaxHeight()
                    .padding(vertical = 10.dp)
            )
        }
    }
}

@Composable
internal fun PhysicalRackBackdrop(
    material: ShelfMaterial,
    lightColor: Color,
    darkColor: Color,
    slotColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val railW = 9.dp.toPx()
        val capH = 8.dp.toPx()

        // Inner rack slot cavity
        drawRect(color = slotColor)

        // Top & bottom rack caps
        drawRect(
            brush = Brush.verticalGradient(listOf(lightColor, darkColor), startY = 0f, endY = capH),
            topLeft = Offset.Zero,
            size = androidx.compose.ui.geometry.Size(size.width, capH)
        )
        drawRect(
            brush = Brush.verticalGradient(listOf(darkColor, lightColor), startY = size.height - capH, endY = size.height),
            topLeft = Offset(0f, size.height - capH),
            size = androidx.compose.ui.geometry.Size(size.width, capH)
        )

        // Left & right rack side rails
        drawRect(
            brush = Brush.horizontalGradient(listOf(lightColor, darkColor), startX = 0f, endX = railW),
            topLeft = Offset(0f, 0f),
            size = androidx.compose.ui.geometry.Size(railW, size.height)
        )
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(darkColor, lightColor),
                startX = size.width - railW,
                endX = size.width
            ),
            topLeft = Offset(size.width - railW, 0f),
            size = androidx.compose.ui.geometry.Size(railW, size.height)
        )

        val lineAlpha = when (material) {
            ShelfMaterial.WOOD -> 0.16f
            ShelfMaterial.METAL -> 0.12f
            ShelfMaterial.GLASS -> 0.22f
            ShelfMaterial.MATTE -> 0.06f
        }
        val lineColor = if (material == ShelfMaterial.GLASS) Color.White.copy(alpha = lineAlpha)
        else Color.Black.copy(alpha = lineAlpha)

        var y = capH
        while (y < size.height - capH) {
            drawLine(lineColor, Offset(0f, y), Offset(railW, y), 1.dp.toPx())
            drawLine(lineColor, Offset(size.width - railW, y), Offset(size.width, y), 1.dp.toPx())
            y += 4.dp.toPx()
        }
    }
}

@Composable
internal fun CdSpineRow(
    item: RackItem,
    modifier: Modifier = Modifier
) {
    val palette = remember(item.artworkSeed) { ArtworkCache.paletteForSeed(item.artworkSeed) }

    Box(
        modifier = modifier
            .shadow(3.dp, RoundedCornerShape(4.dp))
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFFE5E6DF))
            .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(3.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(palette.spineStart, palette.spineMid, palette.spineEnd)
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.36f), Color.Transparent)
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SpinePillBadge(text = item.catalogCode)

                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = 6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC181917))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    // Shrinks slightly on narrow screens (cover display) before resorting to an ellipsis
                    BasicText(
                        text = item.spineCenterLabel,
                        style = SunMonoTinyStyle.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF6F7F2)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(minFontSize = 7.5.sp, maxFontSize = 9.5.sp, stepSize = 0.5.sp)
                    )
                }

                SpinePillBadge(text = item.yearLabel)
            }
        }
    }
}

@Composable
private fun SpinePillBadge(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xCC181917))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = SunMonoTinyStyle.copy(fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
            color = Color(0xFFF3F4EE),
            maxLines = 1
        )
    }
}

@Composable
internal fun AlphabetScrubber(
    activeLetter: String,
    presentLetters: Set<String>,
    reversed: Boolean = false,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    val letters = remember(reversed) {
        if (reversed) RackGeometry.ALPHABET_INDEX.reversed() else RackGeometry.ALPHABET_INDEX
    }

    // Letters shrink to fit short windows (e.g. landscape cover screen) instead of overflowing
    BoxWithConstraints(modifier = modifier) {
        val cell = (maxHeight / letters.size).coerceIn(8.dp, 14.dp)
        val fontScale = (cell / 14.dp).coerceIn(0.7f, 1f)
        Column(
            modifier = Modifier.fillMaxSize().pointerInput(presentLetters, letters) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val idx = (frac * (letters.size - 1)).roundToInt().coerceIn(0, letters.lastIndex)
                    val letter = letters[idx]
                    if (letter in presentLetters) onSelectLetter(letter)
                }
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            letters.forEach { letter ->
                val isActive = letter == activeLetter
                val isPresent = letter in presentLetters
                Box(
                    modifier = Modifier
                        .size(if (isActive) cell + 6.dp else cell)
                        .clip(CircleShape)
                        .background(if (isActive) colors.pillDark else Color.Transparent)
                        .clickable(enabled = isPresent) { onSelectLetter(letter) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = letter,
                        fontSize = (if (isActive) 9.sp else 8.sp) * fontScale,
                        fontWeight = if (isActive || isPresent) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isActive -> colors.pillDarkContent
                            isPresent -> colors.ink.copy(alpha = 0.78f)
                            else -> colors.mutedInk.copy(alpha = 0.35f)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ShelfHeaderCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    background: Color,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.12f))
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(21.dp)
        )
    }
}

@Composable
private fun ShelfBrowseSortMenu(
    expanded: Boolean,
    browseMode: ShelfBrowseMode,
    sortOrder: ShelfSortOrder,
    onDismiss: () -> Unit,
    onSelectBrowseMode: (ShelfBrowseMode) -> Unit,
    onSelectSortOrder: (ShelfSortOrder) -> Unit
) {
    val colors = LocalSunColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(22.dp)
    ) {
        Text(
            text = "BROWSE",
            style = SunMonoTinyStyle,
            color = colors.secondaryInk,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        listOf(
            ShelfBrowseMode.ALBUMS to Icons.Rounded.Album,
            ShelfBrowseMode.ARTISTS to Icons.Rounded.Person,
            ShelfBrowseMode.SONGS to Icons.Rounded.MusicNote,
            ShelfBrowseMode.GENRES to Icons.Rounded.Tag,
            ShelfBrowseMode.LANGUAGES to Icons.Rounded.Language
        ).forEach { (mode, icon) ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = mode.label,
                        fontWeight = if (browseMode == mode) FontWeight.Bold else FontWeight.Medium,
                        color = colors.ink
                    )
                },
                leadingIcon = { Icon(icon, contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (browseMode == mode) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                },
                onClick = { onSelectBrowseMode(mode) }
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = colors.cardBorder)

        Text(
            text = "SORT",
            style = SunMonoTinyStyle,
            color = colors.secondaryInk,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        val sortOptions: List<Pair<ShelfSortOrder, String>> = when (browseMode) {
            ShelfBrowseMode.ALBUMS, ShelfBrowseMode.ARTISTS, ShelfBrowseMode.SONGS -> ShelfSortOrder.entries.map { it to it.label }
            ShelfBrowseMode.GENRES, ShelfBrowseMode.LANGUAGES -> listOf(
                ShelfSortOrder.NAME_AZ to "A–Z",
                ShelfSortOrder.NAME_ZA to "Z–A",
                ShelfSortOrder.RECENTLY_ADDED to "Most songs"
            )
        }
        sortOptions.forEach { (order, label) ->
            DropdownMenuItem(
                text = {
                    Text(
                        text = label,
                        fontWeight = if (sortOrder == order) FontWeight.Bold else FontWeight.Medium,
                        color = colors.ink
                    )
                },
                trailingIcon = {
                    if (sortOrder == order) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                },
                onClick = { onSelectSortOrder(order) }
            )
        }
    }
}

@Composable
private fun SongsShelfList(
    tracks: List<Track>,
    activeTrackId: String?,
    playlistCountByTrackId: Map<String, Int>,
    artworkCache: ArtworkCache,
    showAlphabetScrubber: Boolean,
    reverseAlphabet: Boolean,
    bottomPaddingDp: Int,
    onSelectTrack: (Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEditTags: (Track) -> Unit,
    tapeStyle: Boolean = false
) {
    if (tapeStyle) {
        // The CD wallet on the cover screen: the same list, written on label tape stuck to the wallet's cover
        val base = LocalSunColors.current
        WalletCoverBackdrop {
            CompositionLocalProvider(LocalSunColors provides base.onTape()) {
                SongsShelfListContent(
                    tracks, activeTrackId, playlistCountByTrackId, artworkCache, showAlphabetScrubber, reverseAlphabet,
                    bottomPaddingDp = 0, onSelectTrack, onToggleFavorite, onAddToPlaylist, onPlayNext, onAddToQueue, onEditTags,
                    tapeStyle = true
                )
            }
        }
    } else {
        SongsShelfListContent(
            tracks, activeTrackId, playlistCountByTrackId, artworkCache, showAlphabetScrubber, reverseAlphabet,
            bottomPaddingDp, onSelectTrack, onToggleFavorite, onAddToPlaylist, onPlayNext, onAddToQueue, onEditTags,
            tapeStyle = false
        )
    }
}

@Composable
private fun SongsShelfListContent(
    tracks: List<Track>,
    activeTrackId: String?,
    playlistCountByTrackId: Map<String, Int>,
    artworkCache: ArtworkCache,
    showAlphabetScrubber: Boolean,
    reverseAlphabet: Boolean,
    bottomPaddingDp: Int,
    onSelectTrack: (Int) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onEditTags: (Track) -> Unit,
    tapeStyle: Boolean
) {
    val colors = LocalSunColors.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val letters = remember(tracks) {
        tracks.map { t -> ArtistCredits.indexLetter(t.title) }
    }
    val presentLetters = remember(letters) { letters.toSet() }
    val activeLetter by remember(letters) {
        derivedStateOf {
            if (letters.isEmpty()) "#"
            else letters[listState.firstVisibleItemIndex.coerceIn(0, letters.lastIndex)]
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                // On tape the strips run right up to the wallet's stitching
                start = if (tapeStyle) 0.dp else 18.dp,
                end = if (showAlphabetScrubber) 4.dp else if (tapeStyle) 0.dp else 18.dp,
                top = 8.dp,
                bottom = bottomPaddingDp.dp + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                val isActive = track.id == activeTrackId
                val playlistCount = playlistCountByTrackId[track.id] ?: 0
                val inPlaylist = playlistCount > 0
                var menuExpanded by remember(track.id) { mutableStateOf(false) }

                val row: @Composable () -> Unit = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (tapeStyle) {
                                    // A strip of label tape, stuck on a little crooked; the playing one highlighted
                                    val angle = remember(track.id) { ((kotlin.math.abs(track.id.hashCode()) % 9) - 4) * 0.16f }
                                    Modifier
                                        .graphicsLayer { rotationZ = angle }
                                        .shadow(2.dp, TapeShape)
                                        .clip(TapeShape)
                                        .background(if (isActive) TapeHighlighter else TapePaper)
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (isActive) colors.accentSoft.copy(alpha = 0.72f) else colors.card)
                                        .border(
                                            width = if (isActive) 1.5.dp else 1.dp,
                                            color = if (isActive) colors.accent.copy(alpha = 0.6f) else colors.cardBorder,
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                }
                            )
                            .clickable { onSelectTrack(index) }
                            .padding(start = if (tapeStyle) 8.dp else 10.dp, end = if (tapeStyle) 0.dp else 4.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // On tape the whole strip goes to the words: no artwork, and long titles wrap instead of cutting off
                        if (!tapeStyle) {
                            SunArtworkSurface(
                                seed = "${track.artist} ${track.album}",
                                artworkKey = track.artworkKey,
                                artworkCache = artworkCache,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        }
                        if (!tapeStyle) Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                                fontStyle = if (tapeStyle) FontStyle.Italic else FontStyle.Normal,
                                color = colors.ink,
                                maxLines = if (tapeStyle) Int.MAX_VALUE else 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} · ${track.album}",
                                fontSize = 12.sp,
                                color = colors.secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!tapeStyle) {
                            Text(
                                text = ArtistCredits.formatDuration(track.durationMs),
                                style = SunMonoTinyStyle,
                                color = colors.secondaryInk,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = { onToggleFavorite(track) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (track.favorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = if (track.favorite) "Remove favorite" else "Favorite",
                                tint = if (track.favorite) colors.accent else colors.mutedInk,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        // On tape it lives in the ⋮ menu, leaving the strip to the song's name
                        if (!tapeStyle) Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onAddToPlaylist(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(if (inPlaylist) colors.accentSoft else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (inPlaylist) {
                                        Icons.AutoMirrored.Rounded.PlaylistAddCheck
                                    } else {
                                        Icons.AutoMirrored.Rounded.PlaylistAdd
                                    },
                                    contentDescription = if (inPlaylist) "In $playlistCount playlists" else "Add to playlist",
                                    tint = if (inPlaylist) colors.accent else colors.mutedInk,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            if (inPlaylist) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 1.dp, y = (-1).dp)
                                        .defaultMinSize(minWidth = 14.dp, minHeight = 14.dp)
                                        .clip(CircleShape)
                                        .background(colors.pillDark)
                                        .border(1.dp, colors.card, CircleShape)
                                        .padding(horizontal = 3.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = playlistCount.toString(),
                                        style = SunMonoTinyStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.sp),
                                        color = colors.pillDarkContent
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Track actions",
                                    tint = colors.secondaryInk,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                containerColor = colors.card
                            ) {
                                if (tapeStyle) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (inPlaylist) "Add to Playlist · in $playlistCount" else "Add to Playlist",
                                                color = colors.ink
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                if (inPlaylist) Icons.AutoMirrored.Rounded.PlaylistAddCheck else Icons.AutoMirrored.Rounded.PlaylistAdd,
                                                null,
                                                tint = if (inPlaylist) colors.accent else colors.ink
                                            )
                                        },
                                        onClick = { menuExpanded = false; onAddToPlaylist(track) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Play Next", color = colors.ink) },
                                    leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, null, tint = colors.ink) },
                                    onClick = { menuExpanded = false; onPlayNext(track) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Add to Queue", color = colors.ink) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = colors.ink) },
                                    onClick = { menuExpanded = false; onAddToQueue(track) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Edit Tags / Genre", color = colors.ink) },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = colors.ink) },
                                    onClick = { menuExpanded = false; onEditTags(track) }
                                )
                            }
                        }
                    }
                }
                // On the cover screen a strip slides like Spotify's: right adds it to the queue, left plays it next
                if (tapeStyle) {
                    QueueSwipeBox(onSwipeRight = { onAddToQueue(track) }, onSwipeLeft = { onPlayNext(track) }) { row() }
                } else {
                    row()
                }
            }
        }

        if (showAlphabetScrubber && tracks.isNotEmpty() && tapeStyle) {
            TapeAlphabetScrubber(
                activeLetter = activeLetter,
                presentLetters = presentLetters,
                reversed = reverseAlphabet,
                onSelectLetter = { letter ->
                    val targetIdx = letters.indexOfFirst { it == letter }
                    if (targetIdx >= 0) scope.launch { listState.scrollToItem(targetIdx) }
                },
                modifier = Modifier.width(22.dp).fillMaxHeight().padding(vertical = 6.dp)
            )
        } else if (showAlphabetScrubber && tracks.isNotEmpty()) {
            AlphabetScrubber(
                activeLetter = activeLetter,
                presentLetters = presentLetters,
                reversed = reverseAlphabet,
                onSelectLetter = { letter ->
                    val targetIdx = letters.indexOfFirst { it == letter }
                    if (targetIdx >= 0) {
                        scope.launch { listState.scrollToItem(targetIdx) }
                    }
                },
                modifier = Modifier
                    .width(24.dp)
                    .fillMaxHeight()
                    .padding(top = 8.dp, bottom = bottomPaddingDp.dp + 12.dp, end = 2.dp)
            )
        }
    }
}

/** Genres and languages: a disc per collection in the CD wallet, otherwise the usual grid. */
@Composable
private fun CollectionShelf(
    titleLabel: String,
    collections: List<CollectionGroup>,
    sortOrder: ShelfSortOrder,
    artworkCache: ArtworkCache,
    bottomPaddingDp: Int,
    onOpenCollection: (CollectionGroup) -> Unit
) {
    if (LocalAppSettings.current.shelfStyle != ShelfStyle.CD_WALLET) {
        CollectionsShelfGrid(titleLabel, collections, bottomPaddingDp, onOpenCollection)
        return
    }
    val items = remember(collections) {
        collections.map { c ->
            val songWord = if (c.tracks.size == 1) "1 SONG" else "${c.tracks.size} SONGS"
            RackItem(
                id = c.id,
                title = c.title,
                subtitle = songWord,
                spineCenterLabel = "${c.title.uppercase()} · $songWord",
                catalogCode = "",
                yearLabel = "",
                indexLetter = ArtistCredits.indexLetter(c.title),
                artworkSeed = c.tracks.firstOrNull()?.let { "${it.artist} ${it.album}" } ?: c.title,
                artworkKey = c.artworkKey ?: c.tracks.firstNotNullOfOrNull { it.artworkKey }
            )
        }
    }
    val alpha = sortOrder == ShelfSortOrder.NAME_AZ || sortOrder == ShelfSortOrder.NAME_ZA
    CdWalletBinder(
        items = items,
        showLetterTabs = alpha,
        reverseAlphabet = sortOrder == ShelfSortOrder.NAME_ZA,
        bottomPaddingDp = bottomPaddingDp,
        artworkCache = artworkCache,
        onOpenItem = { idx -> collections.getOrNull(idx)?.let(onOpenCollection) },
        tapAnimation = WalletTap.PULL
    )
}

@Composable
private fun CollectionsShelfGrid(
    titleLabel: String,
    collections: List<CollectionGroup>,
    bottomPaddingDp: Int,
    onOpenCollection: (CollectionGroup) -> Unit
) {
    val colors = LocalSunColors.current
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = titleLabel,
            style = SunMonoMicroStyle,
            color = colors.secondaryInk,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = bottomPaddingDp.dp + 16.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            items(collections, key = { it.id }) { collection ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onOpenCollection(collection) }
                        .padding(8.dp)
                ) {
                    StylizedCollectionDisc(seed = collection.title, size = 126.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = collection.title,
                        fontWeight = FontWeight.Bold,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${collection.tracks.size} SONGS · ${ArtistCredits.formatTotalMinutes(collection.totalDurationMs)}",
                        style = SunMonoTinyStyle,
                        color = colors.secondaryInk
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyShelfState(
    onImportMusic: () -> Unit,
    onLoadDemoLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    Column(
        modifier = modifier.padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.LibraryMusic,
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(52.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "Your CD shelf is empty",
            style = MaterialTheme.typography.headlineMedium,
            color = colors.ink
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Import audio files or folders from your device, connect your Media Server in Settings, or load Sun's demo library.",
            color = colors.secondaryInk,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onImportMusic,
            colors = ButtonDefaults.buttonColors(containerColor = colors.pillDark, contentColor = colors.pillDarkContent),
            shape = RoundedCornerShape(24.dp)
        ) {
            Text("Import Music")
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onLoadDemoLibrary,
            shape = RoundedCornerShape(24.dp)
        ) {
            Text("Load Demo Library", color = colors.ink)
        }
    }
}

private fun sortAlbums(albums: List<AlbumGroup>, order: ShelfSortOrder): List<AlbumGroup> = when (order) {
    ShelfSortOrder.NAME_AZ -> albums.sortedWith(compareBy<AlbumGroup> { ArtistCredits.sortKey(it.title) }.thenBy { ArtistCredits.sortKey(it.artist) })
    ShelfSortOrder.NAME_ZA -> albums.sortedWith(compareByDescending<AlbumGroup> { ArtistCredits.sortKey(it.title) }.thenBy { ArtistCredits.sortKey(it.artist) })
    ShelfSortOrder.NEWEST_RELEASES -> albums.sortedWith(compareByDescending<AlbumGroup> { it.year ?: 0 }.thenBy { ArtistCredits.sortKey(it.title) })
    ShelfSortOrder.RECENTLY_ADDED -> albums.sortedByDescending { it.latestAddedAt }
}

private fun sortArtists(artists: List<ArtistSummary>, order: ShelfSortOrder): List<ArtistSummary> = when (order) {
    ShelfSortOrder.NAME_AZ -> artists.sortedBy { ArtistCredits.sortKey(it.name) }
    ShelfSortOrder.NAME_ZA -> artists.sortedByDescending { ArtistCredits.sortKey(it.name) }
    ShelfSortOrder.NEWEST_RELEASES -> artists.sortedByDescending { it.latestYear ?: 0 }
    ShelfSortOrder.RECENTLY_ADDED -> artists.sortedByDescending { it.latestAddedAt }
}

private fun sortCollections(collections: List<CollectionGroup>, order: ShelfSortOrder): List<CollectionGroup> = when (order) {
    ShelfSortOrder.NAME_AZ -> collections.sortedBy { ArtistCredits.sortKey(it.title) }
    ShelfSortOrder.NAME_ZA -> collections.sortedByDescending { ArtistCredits.sortKey(it.title) }
    ShelfSortOrder.NEWEST_RELEASES, ShelfSortOrder.RECENTLY_ADDED -> collections.sortedByDescending { it.tracks.size }
}
