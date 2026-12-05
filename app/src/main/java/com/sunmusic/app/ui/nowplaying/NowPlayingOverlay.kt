package com.sunmusic.app.ui.nowplaying

import com.sunmusic.app.ui.constellation.softTextBacking
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.lyrics.LyricsRepository
import com.sunmusic.app.core.media.PlaybackProgress
import com.sunmusic.app.core.media.PlaybackUiState
import com.sunmusic.app.core.model.ArtworkColorMode
import com.sunmusic.app.core.model.EqPreset
import com.sunmusic.app.core.model.LyricsDocument
import com.sunmusic.app.core.model.Playlist
import com.sunmusic.app.core.model.RepeatMode
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.components.SunBackgroundLayer
import com.sunmusic.app.ui.constellation.SpaceGlyph
import com.sunmusic.app.ui.constellation.SpaceIcon
import com.sunmusic.app.ui.constellation.StarryNightBackground
import com.sunmusic.app.ui.constellation.spaceDiscColors
import com.sunmusic.app.ui.constellation.spaceSunColors
import com.sunmusic.app.ui.theme.SunColors
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import com.sunmusic.app.ui.components.CallHoldNotice
import com.sunmusic.app.ui.components.rememberLivePositionMs
import com.sunmusic.app.ui.theme.LocalAppSettings
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle
import kotlinx.coroutines.flow.StateFlow

enum class NowPlayingPanelMode(val label: String, val icon: ImageVector, val spaceIcon: SpaceIcon) {
    DISCS("DISCS", Icons.Rounded.Album, SpaceIcon.DISCS),
    QUEUE("QUEUE", Icons.AutoMirrored.Rounded.QueueMusic, SpaceIcon.QUEUE),
    EQ("EQ", Icons.Rounded.Tune, SpaceIcon.EQ),
    LYRICS("LYRICS", Icons.Rounded.FormatQuote, SpaceIcon.LYRICS)
}

/** The disc stage's own palette in the constellation look (keeps the user's accent); null otherwise. */
private val LocalDiscStageColors = staticCompositionLocalOf<SunColors?> { null }

/** True while the Constellation library is on: Now Playing takes the night-sky look. */
@Composable
private fun spaceLook(): Boolean = LocalAppSettings.current.constellationLibrary

/** A Material icon normally; its star-and-orbit counterpart in the constellation look. */
@Composable
private fun NpIcon(
    vector: ImageVector,
    spaceIcon: SpaceIcon,
    contentDescription: String?,
    tint: Color,
    size: Dp,
    glow: Boolean = false
) {
    if (spaceLook()) {
        SpaceGlyph(spaceIcon, tint, Modifier.size(size), glow = glow, contentDescription = contentDescription)
    } else {
        Icon(imageVector = vector, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size))
    }
}

@Composable
private fun NowPlayingBackdrop(
    space: Boolean,
    track: Track?,
    artworkCache: ArtworkCache,
    reducedMotion: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    if (space) {
        StarryNightBackground(modifier = Modifier.fillMaxSize(), reducedMotion = reducedMotion, content = content)
    } else {
        SunBackgroundLayer(
            currentTrackSeed = track?.let { "${it.artist} ${it.album}" },
            artworkKey = track?.artworkKey,
            artworkCache = artworkCache,
            modifier = Modifier.fillMaxSize(),
            content = content
        )
    }
}

@Composable
fun NowPlayingOverlay(
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    containingPlaylists: List<Playlist> = emptyList(),
    artworkCache: ArtworkCache,
    lyricsRepository: LyricsRepository,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onJumpToQueueEntry: (String) -> Unit,
    onMoveUpcoming: (Int, Int) -> Unit,
    onMoveUpcomingById: ((String, String) -> Unit)? = null,
    onRemoveQueueEntry: (String) -> Unit,
    onClearUpcoming: () -> Unit,
    onToggleEqEnabled: (Boolean) -> Unit,
    onChangeEqBand: (Int, Float) -> Unit,
    onPreviewEqBand: ((Int, Float) -> Unit)? = null,
    onCommitEqBands: (() -> Unit)? = null,
    onSelectEqPreset: (EqPreset) -> Unit,
    onToggleSaveEqPerSong: (Boolean) -> Unit
) {
    val settings = LocalAppSettings.current
    val space = settings.constellationLibrary
    val themeColors = LocalSunColors.current
    val colors = remember(themeColors, space) { if (space) spaceSunColors(themeColors) else themeColors }
    val discColors = remember(themeColors, space) { if (space) spaceDiscColors(themeColors) else null }
    val track = playbackState.currentTrack
    val buttonColors = if (settings.nowPlayingButtonColorMode == ArtworkColorMode.COVER_ART && track != null) {
        colors.withCoverButtons(rememberCoverAccent(track, artworkCache))
    } else {
        null
    }
    var panelMode by rememberSaveable { mutableStateOf(NowPlayingPanelMode.DISCS) }
    var lyricsDoc by remember(track?.id, track?.lyricsHash) { mutableStateOf<LyricsDocument?>(null) }
    var isLyricsLoading by remember(track?.id, track?.lyricsHash) { mutableStateOf(track != null) }

    LaunchedEffect(track?.id, track?.lyricsHash) {
        isLyricsLoading = track != null
        lyricsDoc = if (track != null) lyricsRepository.loadLyrics(track) else null
        isLyricsLoading = false
    }
    // Picking a song from the queue returns to the discs so the row visibly rolls to it
    val jumpAndShowDiscs: (String) -> Unit = { entryId ->
        panelMode = NowPlayingPanelMode.DISCS
        onJumpToQueueEntry(entryId)
    }

    CompositionLocalProvider(
        LocalSunColors provides colors,
        LocalDiscStageColors provides discColors,
        LocalNowPlayingButtonColors provides buttonColors
    ) {
        NowPlayingBackdrop(space, track, artworkCache, settings.reducedMotion) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                val isCompactLandscape = maxWidth > maxHeight && maxHeight < 560.dp
                // Unfolded inner screen / tablet: header on top, panel rail | disc row | action rail
                val isWide = maxWidth >= 640.dp && maxHeight >= 440.dp

                val swipeModifier = Modifier.pointerInput(panelMode) {
                    // Only allow horizontal track-skip swipes on the Disc view so scrolling Queue,
                    // Lyrics, or dragging EQ sliders never skips tracks accidentally.
                    if (panelMode != NowPlayingPanelMode.DISCS) return@pointerInput
                    var dragDx = 0f
                    val thresholdPx = 56.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragStart = { dragDx = 0f },
                        onDragCancel = { dragDx = 0f },
                        onDragEnd = {
                            if (dragDx < -thresholdPx) {
                                onSkipNext()
                            } else if (dragDx > thresholdPx) {
                                onSkipPrevious()
                            }
                            dragDx = 0f
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        dragDx += dragAmount
                    }
                }

                if (isWide) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        WideNowPlayingHeader(track = track, onDismiss = onDismiss)
                        if (playbackState.heldByCall) {
                            CallHoldNotice(modifier = Modifier.padding(start = 54.dp, top = 8.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ModeSwitcherBar(
                                panelMode = panelMode,
                                onSelectMode = { panelMode = it },
                                vertical = true
                            )
                            NowPlayingStageBox(
                                panelMode = panelMode,
                                playbackState = playbackState,
                                progressFlow = progressFlow,
                                artworkCache = artworkCache,
                                lyricsDoc = lyricsDoc,
                                isLyricsLoading = isLyricsLoading,
                                onTogglePlayPause = onTogglePlayPause,
                                onSkipPrevious = onSkipPrevious,
                                onSkipNext = onSkipNext,
                                onSeekToMs = onSeekToMs,
                                onSeekFraction = onSeekFraction,
                                onJumpToQueueEntry = jumpAndShowDiscs,
                                onMoveUpcoming = onMoveUpcoming,
                                onMoveUpcomingById = onMoveUpcomingById,
                                onRemoveQueueEntry = onRemoveQueueEntry,
                                onClearUpcoming = onClearUpcoming,
                                onToggleEqEnabled = onToggleEqEnabled,
                                onChangeEqBand = onChangeEqBand,
                                onPreviewEqBand = onPreviewEqBand,
                                onCommitEqBands = onCommitEqBands,
                                onSelectEqPreset = onSelectEqPreset,
                                onToggleSaveEqPerSong = onToggleSaveEqPerSong,
                                wideStage = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                            ActionPillBar(
                                playbackState = playbackState,
                                track = track,
                                playlistCount = containingPlaylists.size,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                vertical = true
                            )
                        }
                    }
                } else if (isCompactLandscape) {
                    // Two-column compact landscape layout so nothing clips vertically
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left column: Top bar + Stage/Panels
                        Column(
                            modifier = Modifier
                                .weight(1.05f)
                                .fillMaxHeight()
                                .then(swipeModifier)
                        ) {
                            NowPlayingHeaderRow(
                                sourceLabel = playbackState.sourceLabel,
                                onDismiss = onDismiss
                            )
                            NowPlayingStageBox(
                                panelMode = panelMode,
                                playbackState = playbackState,
                                progressFlow = progressFlow,
                                artworkCache = artworkCache,
                                lyricsDoc = lyricsDoc,
                                isLyricsLoading = isLyricsLoading,
                                onTogglePlayPause = onTogglePlayPause,
                                onSkipPrevious = onSkipPrevious,
                                onSkipNext = onSkipNext,
                                onSeekToMs = onSeekToMs,
                                onSeekFraction = onSeekFraction,
                                onJumpToQueueEntry = jumpAndShowDiscs,
                                onMoveUpcoming = onMoveUpcoming,
                                onMoveUpcomingById = onMoveUpcomingById,
                                onRemoveQueueEntry = onRemoveQueueEntry,
                                onClearUpcoming = onClearUpcoming,
                                onToggleEqEnabled = onToggleEqEnabled,
                                onChangeEqBand = onChangeEqBand,
                                onPreviewEqBand = onPreviewEqBand,
                                onCommitEqBands = onCommitEqBands,
                                onSelectEqPreset = onSelectEqPreset,
                                onToggleSaveEqPerSong = onToggleSaveEqPerSong,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        }

                        // Right column: Title + Playlist badge + Actions + Mode Switcher
                        Column(
                            modifier = Modifier
                                .weight(0.95f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .then(swipeModifier),
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (playbackState.heldByCall) {
                                    CallHoldNotice(modifier = Modifier.padding(bottom = 10.dp))
                                }
                                TrackMetadataBlock(
                                    track = track,
                                    containingPlaylists = containingPlaylists,
                                    compact = true,
                                    onAddToPlaylist = onAddToPlaylist
                                )
                            }

                            ActionPillBar(
                                playbackState = playbackState,
                                track = track,
                                playlistCount = containingPlaylists.size,
                                onToggleShuffle = onToggleShuffle,
                                onCycleRepeat = onCycleRepeat,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist
                            )

                            Spacer(modifier = Modifier.height(10.dp))

                            ModeSwitcherBar(
                                panelMode = panelMode,
                                onSelectMode = { panelMode = it }
                            )
                        }
                    }
                } else {
                    // Portrait Layout
                    Column(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .then(swipeModifier)
                        ) {
                            NowPlayingHeaderRow(
                                sourceLabel = playbackState.sourceLabel,
                                onDismiss = onDismiss
                            )

                            NowPlayingStageBox(
                                panelMode = panelMode,
                                playbackState = playbackState,
                                progressFlow = progressFlow,
                                artworkCache = artworkCache,
                                lyricsDoc = lyricsDoc,
                                isLyricsLoading = isLyricsLoading,
                                onTogglePlayPause = onTogglePlayPause,
                                onSkipPrevious = onSkipPrevious,
                                onSkipNext = onSkipNext,
                                onSeekToMs = onSeekToMs,
                                onSeekFraction = onSeekFraction,
                                onJumpToQueueEntry = jumpAndShowDiscs,
                                onMoveUpcoming = onMoveUpcoming,
                                onMoveUpcomingById = onMoveUpcomingById,
                                onRemoveQueueEntry = onRemoveQueueEntry,
                                onClearUpcoming = onClearUpcoming,
                                onToggleEqEnabled = onToggleEqEnabled,
                                onChangeEqBand = onChangeEqBand,
                                onPreviewEqBand = onPreviewEqBand,
                                onCommitEqBands = onCommitEqBands,
                                onSelectEqPreset = onSelectEqPreset,
                                onToggleSaveEqPerSong = onToggleSaveEqPerSong,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )

                            if (playbackState.heldByCall) {
                                CallHoldNotice(modifier = Modifier.padding(top = 6.dp))
                            }
                            TrackMetadataBlock(
                                track = track,
                                containingPlaylists = containingPlaylists,
                                compact = false,
                                onAddToPlaylist = onAddToPlaylist,
                                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                            )
                        }

                        ActionPillBar(
                            playbackState = playbackState,
                            track = track,
                            playlistCount = containingPlaylists.size,
                            onToggleShuffle = onToggleShuffle,
                            onCycleRepeat = onCycleRepeat,
                            onToggleFavorite = onToggleFavorite,
                            onAddToPlaylist = onAddToPlaylist
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        ModeSwitcherBar(
                            panelMode = panelMode,
                            onSelectMode = { panelMode = it }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WideNowPlayingHeader(
    track: Track?,
    onDismiss: () -> Unit
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(44.dp)
        ) {
            NpIcon(Icons.Rounded.KeyboardArrowDown, SpaceIcon.DISMISS, "Dismiss Now Playing", (LocalNowPlayingButtonColors.current ?: colors).ink, if (spaceLook()) 26.dp else 32.dp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            val backed = spaceLook()
            Text(
                text = track?.title ?: "Nothing Playing",
                style = MaterialTheme.typography.displaySmall.copy(fontSize = 26.sp, lineHeight = 30.sp),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.softTextBacking(backed)
            )
            Text(
                text = if (track != null) "${track.artist} · ${track.album}" else "Select a song from your Shelf",
                style = SunMonoTinyStyle.copy(fontSize = 13.sp, letterSpacing = 0.3.sp),
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.softTextBacking(backed)
            )
        }
    }
}

@Composable
private fun NowPlayingHeaderRow(
    sourceLabel: String,
    onDismiss: () -> Unit
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(40.dp)
        ) {
            NpIcon(Icons.Rounded.KeyboardArrowDown, SpaceIcon.DISMISS, "Dismiss Now Playing", (LocalNowPlayingButtonColors.current ?: colors).ink, if (spaceLook()) 24.dp else 30.dp)
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            val backed = spaceLook()
            Text(
                text = "NOW PLAYING",
                style = SunMonoMicroStyle.copy(fontWeight = FontWeight.Bold),
                color = colors.ink,
                modifier = Modifier.softTextBacking(backed)
            )
            Text(
                text = sourceLabel,
                style = SunMonoTinyStyle,
                color = colors.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.softTextBacking(backed)
            )
        }
    }
}

@Composable
private fun NowPlayingStageBox(
    panelMode: NowPlayingPanelMode,
    playbackState: PlaybackUiState,
    progressFlow: StateFlow<PlaybackProgress>,
    artworkCache: ArtworkCache,
    lyricsDoc: LyricsDocument?,
    isLyricsLoading: Boolean,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onJumpToQueueEntry: (String) -> Unit,
    onMoveUpcoming: (Int, Int) -> Unit,
    onMoveUpcomingById: ((String, String) -> Unit)?,
    onRemoveQueueEntry: (String) -> Unit,
    onClearUpcoming: () -> Unit,
    onToggleEqEnabled: (Boolean) -> Unit,
    onChangeEqBand: (Int, Float) -> Unit,
    onPreviewEqBand: ((Int, Float) -> Unit)?,
    onCommitEqBands: (() -> Unit)?,
    onSelectEqPreset: (EqPreset) -> Unit,
    onToggleSaveEqPerSong: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    wideStage: Boolean = false
) {
    val progress by progressFlow.collectAsState()
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        val discColors = LocalDiscStageColors.current ?: LocalSunColors.current
        CompositionLocalProvider(LocalSunColors provides discColors) { DiscStageView(
            playbackState = playbackState,
            progress = progress,
            artworkCache = artworkCache,
            onTogglePlayPause = onTogglePlayPause,
            onSkipPrevious = onSkipPrevious,
            onSkipNext = onSkipNext,
            onSeekFraction = onSeekFraction,
            onSeekToMs = onSeekToMs,
            modifier = Modifier.fillMaxSize(),
            isObscured = panelMode != NowPlayingPanelMode.DISCS,
            horizontalRow = wideStage
        ) }

        AnimatedVisibility(
            visible = panelMode == NowPlayingPanelMode.QUEUE,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            QueuePanel(
                upcomingEntries = playbackState.upcomingEntries,
                onJumpToEntry = onJumpToQueueEntry,
                onMoveUpcoming = onMoveUpcoming,
                onMoveUpcomingById = onMoveUpcomingById,
                onRemoveEntry = onRemoveQueueEntry,
                onClearUpcoming = onClearUpcoming,
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = panelMode == NowPlayingPanelMode.EQ,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            EqualizerPanel(
                enabled = playbackState.eqEnabled,
                gainsDb = playbackState.activeEqGainsDb,
                isPerTrackEq = playbackState.isPerTrackEq,
                onToggleEnabled = onToggleEqEnabled,
                onChangeBand = onChangeEqBand,
                onPreviewBand = onPreviewEqBand,
                onCommitBands = onCommitEqBands,
                onSelectPreset = onSelectEqPreset,
                onToggleSavePerSong = onToggleSaveEqPerSong,
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = panelMode == NowPlayingPanelMode.LYRICS,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val livePosition = rememberLivePositionMs(progress, everyFrame = lyricsDoc?.isSynchronized == true)
            LyricsPanel(
                lyrics = lyricsDoc,
                isLoading = isLyricsLoading,
                position = livePosition,
                onSeekToMs = onSeekToMs,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun TrackMetadataBlock(
    track: Track?,
    containingPlaylists: List<Playlist>,
    compact: Boolean,
    onAddToPlaylist: (Track) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = track?.title ?: "Nothing Playing",
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = if (compact) 25.sp else 31.sp,
                lineHeight = if (compact) 29.sp else 35.sp
            ),
            color = colors.ink,
            maxLines = if (compact) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.softTextBacking(spaceLook())
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = if (track != null) "${track.artist} · ${track.album}" else "Select a song from your Shelf",
            fontSize = if (compact) 14.sp else 15.sp,
            color = colors.secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.softTextBacking(spaceLook())
        )

        if (track != null && containingPlaylists.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            val count = containingPlaylists.size
            val countLabel = if (count == 1) "IN 1 PLAYLIST" else "IN $count PLAYLISTS"
            val namesPreview = containingPlaylists.joinToString(", ") { it.name }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .clickable { onAddToPlaylist(track) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NpIcon(Icons.AutoMirrored.Rounded.PlaylistAddCheck, SpaceIcon.PLAYLIST_ADDED, null, colors.ink, 16.dp)
                Text(
                    text = "$countLabel · $namesPreview",
                    style = SunMonoTinyStyle.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActionPillBar(
    playbackState: PlaybackUiState,
    track: Track?,
    playlistCount: Int,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    // Wide layouts stand the bar up as a rail beside the disc stage
    vertical: Boolean = false
) {
    val theme = LocalSunColors.current
    val colors = LocalNowPlayingButtonColors.current ?: theme
    // Constellation look: an active button glows (faint accent disc, lit glyph) instead of a solid fill.
    val space = spaceLook()
    val activeBg = if (space) colors.accent.copy(alpha = 0.16f) else colors.accent
    val activeTint = if (space) colors.accent else colors.accentTextDark
    val buttons: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (playbackState.shuffleEnabled) activeBg else Color.Transparent)
                .clickable(onClick = onToggleShuffle),
            contentAlignment = Alignment.Center
        ) {
            NpIcon(Icons.Rounded.Shuffle, SpaceIcon.SHUFFLE, "Toggle shuffle", if (playbackState.shuffleEnabled) activeTint else colors.ink, 21.dp, glow = playbackState.shuffleEnabled)
        }

        val repeatActive = playbackState.repeatMode != RepeatMode.OFF
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (repeatActive) activeBg else Color.Transparent)
                .clickable(onClick = onCycleRepeat),
            contentAlignment = Alignment.Center
        ) {
            val icon = if (playbackState.repeatMode == RepeatMode.ONE) {
                Icons.Rounded.RepeatOne
            } else {
                Icons.Rounded.Repeat
            }
            NpIcon(
                icon,
                if (playbackState.repeatMode == RepeatMode.ONE) SpaceIcon.REPEAT_ONE else SpaceIcon.REPEAT,
                "Repeat mode: ${playbackState.repeatMode.name}",
                if (repeatActive) activeTint else colors.ink,
                21.dp,
                glow = repeatActive
            )
        }

        IconButton(
            onClick = { track?.let(onToggleFavorite) },
            enabled = track != null,
            modifier = Modifier.size(40.dp)
        ) {
            val liked = track?.favorite == true
            NpIcon(
                if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                if (liked) SpaceIcon.LIKED else SpaceIcon.LIKE,
                "Favorite",
                // Liked: red, like the heart it replaces
                if (liked) Color(0xFFD93B30) else theme.ink,
                22.dp
            )
        }

        val inPlaylist = playlistCount > 0
        Box(
            modifier = Modifier.size(44.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (inPlaylist) activeBg else Color.Transparent)
                    .clickable(enabled = track != null) { track?.let(onAddToPlaylist) },
                contentAlignment = Alignment.Center
            ) {
                NpIcon(
                    if (inPlaylist) Icons.AutoMirrored.Rounded.PlaylistAddCheck else Icons.AutoMirrored.Rounded.PlaylistAdd,
                    if (inPlaylist) SpaceIcon.PLAYLIST_ADDED else SpaceIcon.PLAYLIST_ADD,
                    if (inPlaylist) "In $playlistCount ${if (playlistCount == 1) "playlist" else "playlists"}" else "Add to playlist",
                    if (inPlaylist) activeTint else colors.ink,
                    22.dp,
                    glow = inPlaylist
                )
            }
            if (inPlaylist) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 2.dp, y = (-2).dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(colors.pillDark)
                        .border(1.5.dp, colors.card, CircleShape)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = playlistCount.toString(),
                        style = SunMonoTinyStyle.copy(
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.sp
                        ),
                        color = colors.pillDarkContent
                    )
                }
            }
        }
    }
    val barModifier = Modifier
        .clip(RoundedCornerShape(20.dp))
        .background(if (vertical) colors.card else colors.cardTranslucent)
        .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
    if (vertical) {
        Column(
            modifier = Modifier.zIndex(1f).then(barModifier).padding(horizontal = 7.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) { buttons() }
    } else {
        Row(
            modifier = barModifier
                .fillMaxWidth()
                .padding(vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) { buttons() }
    }
}

@Composable
private fun ModeSwitcherBar(
    panelMode: NowPlayingPanelMode,
    onSelectMode: (NowPlayingPanelMode) -> Unit,
    vertical: Boolean = false
) {
    val colors = LocalNowPlayingButtonColors.current ?: LocalSunColors.current
    if (vertical) {
        Column(
            modifier = Modifier
                .zIndex(1f)
                .width(84.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.card)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                .padding(5.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            NowPlayingPanelMode.entries.forEach { mode ->
                ModePillButton(
                    label = mode.label,
                    icon = mode.icon,
                    spaceIcon = mode.spaceIcon,
                    selected = panelMode == mode,
                    onClick = { onSelectMode(mode) },
                    modifier = Modifier.fillMaxWidth(),
                    large = true
                )
            }
        }
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardTranslucent)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ModePillButton(
            label = "DISCS",
            icon = Icons.Rounded.Album,
            spaceIcon = SpaceIcon.DISCS,
            selected = panelMode == NowPlayingPanelMode.DISCS,
            onClick = { onSelectMode(NowPlayingPanelMode.DISCS) },
            modifier = Modifier.weight(1f)
        )
        ModePillButton(
            label = "QUEUE",
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            spaceIcon = SpaceIcon.QUEUE,
            selected = panelMode == NowPlayingPanelMode.QUEUE,
            onClick = { onSelectMode(NowPlayingPanelMode.QUEUE) },
            modifier = Modifier.weight(1f)
        )
        ModePillButton(
            label = "EQ",
            icon = Icons.Rounded.Tune,
            spaceIcon = SpaceIcon.EQ,
            selected = panelMode == NowPlayingPanelMode.EQ,
            onClick = { onSelectMode(NowPlayingPanelMode.EQ) },
            modifier = Modifier.weight(1f)
        )
        ModePillButton(
            label = "LYRICS",
            icon = Icons.Rounded.FormatQuote,
            spaceIcon = SpaceIcon.LYRICS,
            selected = panelMode == NowPlayingPanelMode.LYRICS,
            onClick = { onSelectMode(NowPlayingPanelMode.LYRICS) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ModePillButton(
    label: String,
    icon: ImageVector,
    spaceIcon: SpaceIcon,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false
) {
    val theme = LocalSunColors.current
    // Icons and the selected pill follow the cover when that's on; the labels keep the theme's text colour
    val colors = LocalNowPlayingButtonColors.current ?: theme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = if (large) 12.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NpIcon(
            icon,
            spaceIcon,
            label,
            // Constellation look: the chosen panel's icon is lit in the star accent
            if (selected) (if (spaceLook()) colors.accent else colors.ink) else colors.secondaryInk,
            if (large) 24.dp else 19.dp,
            glow = selected
        )
        Spacer(modifier = Modifier.height(if (large) 5.dp else 3.dp))
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(
                fontSize = if (large) 10.sp else 8.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) theme.ink else theme.secondaryInk
        )
    }
}
