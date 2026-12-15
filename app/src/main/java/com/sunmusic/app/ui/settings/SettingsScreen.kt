package com.sunmusic.app.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import com.sunmusic.app.ui.constellation.SkyScene
import com.sunmusic.app.ui.constellation.SpaceTheme
import com.sunmusic.app.ui.constellation.StarryNightBackground
import com.sunmusic.app.ui.constellation.spaceSunColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.backup.BackupProgressState
import com.sunmusic.app.core.files.LocalImportProgressState
import com.sunmusic.app.core.library.LibrarySnapshot
import com.sunmusic.app.core.metadata.MetadataEnrichmentProgress
import com.sunmusic.app.core.model.AccentPreset
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.AppearanceMode
import com.sunmusic.app.core.model.ArtworkColorMode
import com.sunmusic.app.core.model.BackgroundStyle
import com.sunmusic.app.core.model.LinkedFolder
import com.sunmusic.app.core.model.PaperPreset
import com.sunmusic.app.core.model.PlaybackIssue
import com.sunmusic.app.core.model.ShelfMaterial
import com.sunmusic.app.core.model.ShelfStyle
import com.sunmusic.app.core.model.SpaceCollectionStyle
import com.sunmusic.app.core.model.SpaceStatsBackground
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.core.model.TrackSource
import com.sunmusic.app.core.model.VisualizerStyle
import com.sunmusic.app.core.network.CellularStreamingPolicy
import com.sunmusic.app.core.network.MediaServerConfig
import com.sunmusic.app.core.network.MediaServerProtocol
import com.sunmusic.app.core.network.ServerConnectionCheck
import com.sunmusic.app.core.network.SunLibraryQuality
import com.sunmusic.app.core.sync.DownloadProgressState
import com.sunmusic.app.core.sync.MetadataSyncProgressState
import com.sunmusic.app.ui.components.AdaptiveSections
import com.sunmusic.app.ui.components.DiscLoader
import com.sunmusic.app.ui.components.LoaderEntrance
import com.sunmusic.app.ui.components.SectionColumn
import com.sunmusic.app.ui.components.SunRootHeader
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoMicroStyle
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

@Composable
fun SettingsScreen(
    settings: AppSettings,
    serverConfig: MediaServerConfig,
    connectionStatus: ServerConnectionCheck?,
    downloadProgress: DownloadProgressState,
    metadataSyncProgress: MetadataSyncProgressState = MetadataSyncProgressState(),
    enrichmentProgress: MetadataEnrichmentProgress = MetadataEnrichmentProgress(),
    backupProgress: BackupProgressState = BackupProgressState(),
    pendingRestoreCount: Int = 0,
    localImportProgress: LocalImportProgressState = LocalImportProgressState(),
    snapshot: LibrarySnapshot,
    linkedFolders: List<LinkedFolder>,
    playbackIssues: List<PlaybackIssue>,
    bottomPaddingDp: Int,
    onSetAppearance: (AppearanceMode) -> Unit,
    onSetBackground: (BackgroundStyle) -> Unit,
    onSetShelfMaterial: (ShelfMaterial) -> Unit,
    onSetShelfStyle: (ShelfStyle) -> Unit,
    onSetShelfStyleSwitcher: (Boolean) -> Unit,
    onSetAccent: (AccentPreset) -> Unit,
    onSetPaper: (PaperPreset) -> Unit,
    onSetDiscSpin: (Boolean) -> Unit,
    onSetNowPlayingTimeBarColorMode: (ArtworkColorMode) -> Unit,
    onSetNowPlayingButtonColorMode: (ArtworkColorMode) -> Unit,
    onSetVisualizerColorMode: (ArtworkColorMode) -> Unit,
    onSetVisualizerStyle: (VisualizerStyle) -> Unit,
    onSetVisualizer: (Boolean) -> Unit,
    onSetReducedMotion: (Boolean) -> Unit,
    onSetLandscapeRightMini: (Boolean) -> Unit,
    onSetHideBottomNowPlayingBar: (Boolean) -> Unit,
    onSetPreviewYearlyRecapEarly: (Boolean) -> Unit = {},
    onSetConstellationLibrary: (Boolean) -> Unit = {},
    onSetConstellationSongNamesOnPlanets: (Boolean) -> Unit = {},
    onSetConstellationLetterIndex: (Boolean) -> Unit = {},
    onSetConstellationCollectionStyle: (SpaceCollectionStyle) -> Unit = {},
    onSetConstellationScienceBookPlaylists: (Boolean) -> Unit = {},
    onSetConstellationStatsBackground: (SpaceStatsBackground) -> Unit = {},
    onSetLibraryIncludesStreamable: (Boolean) -> Unit = {},
    onOpenMediaServerSetup: () -> Unit,
    onSetLibraryQuality: (SunLibraryQuality) -> Unit,
    onRefreshServerCatalog: (Boolean) -> Unit,
    onDownloadAllServerMusic: () -> Unit,
    onCancelBulkDownload: () -> Unit,
    onSetCellularPolicy: (CellularStreamingPolicy) -> Unit,
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onReconcilePendingRestores: () -> Unit = {},
    onClearPendingRestores: () -> Unit = {},
    onImportFiles: () -> Unit,
    onImportFolder: () -> Unit,
    onLinkFolder: () -> Unit,
    onCancelLocalImport: () -> Unit = {},
    onRescanLinkedFolder: (LinkedFolder) -> Unit,
    onUnlinkFolder: (LinkedFolder) -> Unit,
    onFetchMissingMetadata: () -> Unit,
    onRefetchAutoMetadata: () -> Unit = {},
    onCancelFetchMissingMetadata: () -> Unit = {},
    onSetLastFmApiKey: (String) -> Unit = {},
    onRunGenreReview: () -> Unit,
    onOpenHiddenArtists: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenPlaybackIssues: () -> Unit,
    onResetLibrary: () -> Unit,
    /** The constellation look: an eclipse in the sky behind dark glass cards. */
    spaceStyle: Boolean = false,
    reducedMotion: Boolean = false
) {
    val colors = LocalSunColors.current
    var showResetConfirm by remember { mutableStateOf(false) }
    var folderPendingUnlink by remember { mutableStateOf<LinkedFolder?>(null) }
    var showLastFmKeyDialog by remember { mutableStateOf(false) }
    var showRefetchConfirm by remember { mutableStateOf(false) }

    val pendingGenreCount = remember(snapshot.allTracks) {
        snapshot.allTracks.count { it.needsGenreReview }
    }
    val (missingGenreCount, missingLangCount, missingCoverCount) = remember(snapshot.allTracks) {
        var g = 0
        var l = 0
        var c = 0
        for (track in snapshot.allTracks) {
            if (track.source == TrackSource.DEMO) continue
            if (!Track.isValidGenreTag(track.effectiveGenre)) g++
            if (!Track.isValidGenreTag(track.effectiveLanguage)) l++
            if (track.artworkKey.isNullOrBlank()) c++
        }
        Triple(g, l, c)
    }
    val (serverTrackCount, downloadedCount) = remember(snapshot.allTracks) {
        var total = 0
        var downloaded = 0
        for (track in snapshot.allTracks) {
            if (track.source == TrackSource.MEDIA_SERVER || track.source == TrackSource.PLEX) {
                total++
                if (track.relativePath.isNotBlank()) downloaded++
            }
        }
        total to downloaded
    }
    val cellularPolicyLabels = remember { CellularStreamingPolicy.entries.map { it.label } }
    val qualityLabels = remember { SunLibraryQuality.entries.map { it.shortLabel } }
    val appearanceLabels = remember { AppearanceMode.entries.map { it.label } }
    val backgroundLabels = remember { BackgroundStyle.entries.map { it.label } }
    val artworkColorLabels = remember { ArtworkColorMode.entries.map { it.label } }
    val lastSyncLabel = remember(serverConfig.lastSyncAt) {
        serverConfig.lastSyncAt?.let { ts ->
            android.text.format.DateUtils.getRelativeTimeSpanString(
                ts,
                System.currentTimeMillis(),
                android.text.format.DateUtils.MINUTE_IN_MILLIS
            ).toString()
        }
    }

    SettingsSpaceFrame(spaceStyle, reducedMotion) {
    @Suppress("NAME_SHADOWING") val colors = LocalSunColors.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compactHeader = maxHeight < 420.dp
        Column(modifier = Modifier.fillMaxSize()) {
            SunRootHeader(title = "Settings", compact = compactHeader)

            AdaptiveSections(
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = bottomPaddingDp.dp + 28.dp
                ),
                spacing = 16.dp,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // =========================================================================
                // LEFT COLUMN (Personalization & Playback)
                // =========================================================================

                // APPEARANCE SECTION
                item(column = SectionColumn.LEFT, key = "appearance") {
                    SectionLabel("APPEARANCE")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        Text("Theme", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(10.dp))
                        SegmentedPillRow(
                            options = appearanceLabels,
                            selectedIndex = AppearanceMode.entries.indexOf(settings.appearanceMode),
                            onSelect = { onSetAppearance(AppearanceMode.entries[it]) }
                        )

                        // The space look paints its own sky, so background and paper don't apply
                        if (!spaceStyle) {
                        Spacer(modifier = Modifier.height(18.dp))

                        Text("Background", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(10.dp))
                        SegmentedPillRow(
                            options = backgroundLabels,
                            selectedIndex = BackgroundStyle.entries.indexOf(settings.backgroundStyle),
                            onSelect = { onSetBackground(BackgroundStyle.entries[it]) }
                        )
                        }

                        // The space look has its own star colours, so the accent picker doesn't apply
                        if (!spaceStyle) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp), color = colors.cardBorder)

                        Text("Accent color", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(12.dp))
                        Column(modifier = Modifier.selectableGroup()) {
                            AccentPreset.entries.chunked(4).forEachIndexed { rowIdx, row ->
                                if (rowIdx > 0) Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    row.forEach { preset ->
                                        SwatchCircleItem(
                                            label = preset.label,
                                            swatchColor = Color(preset.colorHex),
                                            selected = settings.accentPreset == preset,
                                            onClick = { onSetAccent(preset) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }
                        }

                        if (!spaceStyle) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 18.dp), color = colors.cardBorder)

                        Text("Paper", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "The color of the pages behind everything",
                            fontSize = 13.sp,
                            color = colors.secondaryInk
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PaperPreset.entries.forEach { paper ->
                                SwatchCircleItem(
                                    label = paper.label.uppercase(),
                                    swatchColor = Color(if (colors.isDark) paper.darkPaperHex else paper.lightPaperHex),
                                    selected = settings.paperPreset == paper,
                                    onClick = { onSetPaper(paper) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        }
                    }
                }

                // SHELF SECTION
                item(column = SectionColumn.LEFT, key = "shelf") {
                    SectionLabel("SHELF")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        Text("Shelf style", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(modifier = Modifier.selectableGroup()) {
                            ShelfStyle.entries.forEach { style ->
                                ShelfStyleOptionRow(
                                    label = style.label,
                                    description = style.description,
                                    selected = settings.shelfStyle == style,
                                    onClick = { onSetShelfStyle(style) }
                                )
                            }
                        }

                        if (settings.shelfStyle == ShelfStyle.STANDARD) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = colors.cardBorder)
                            Text("Shelf material", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = colors.ink)
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val materialColors = listOf(
                                    ShelfMaterial.WOOD to Color(0xFFE5D2B0),
                                    ShelfMaterial.GLASS to Color(0xFFD5E1E7),
                                    ShelfMaterial.METAL to Color(0xFFC2C6CE),
                                    ShelfMaterial.MATTE to Color(0xFF333432)
                                )
                                materialColors.forEach { (mat, swatchColor) ->
                                    SwatchCircleItem(
                                        label = mat.label,
                                        swatchColor = swatchColor,
                                        selected = settings.shelfMaterial == mat,
                                        onClick = { onSetShelfMaterial(mat) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Style switcher on the shelf",
                            subtitle = "Shows a ‹ style › bar above the shelf to cycle styles while browsing",
                            checked = settings.shelfStyleSwitcher,
                            onCheckedChange = onSetShelfStyleSwitcher
                        )
                    }
                }

                // NOW PLAYING SECTION
                item(column = SectionColumn.LEFT, key = "now_playing") {
                    SectionLabel("NOW PLAYING")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        SettingsToggleRow(
                            title = "Sound visualizer",
                            subtitle = "Animate the ring around the disc with the music",
                            checked = settings.visualizerEnabled,
                            onCheckedChange = onSetVisualizer
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = colors.cardBorder)
                        val visualizerControlsEnabled = settings.visualizerEnabled
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (visualizerControlsEnabled) 1f else 0.45f)
                        ) {
                            Column(Modifier.selectableGroup()) {
                                VisualizerStyle.entries.forEach { style ->
                                    val selected = settings.visualizerStyle == style
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .selectable(
                                                selected = selected,
                                                enabled = visualizerControlsEnabled,
                                                role = Role.RadioButton
                                            ) { onSetVisualizerStyle(style) }
                                            .heightIn(min = 48.dp)
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        RadioButton(
                                            selected = selected,
                                            onClick = null,
                                            enabled = visualizerControlsEnabled,
                                            colors = RadioButtonDefaults.colors(
                                                selectedColor = colors.accentInk,
                                                unselectedColor = colors.secondaryInk
                                            )
                                        )
                                        Text(style.label, color = colors.ink)
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = colors.cardBorder)
                            Text("Visualizer color", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                            Spacer(modifier = Modifier.height(8.dp))
                            SegmentedPillRow(
                                options = artworkColorLabels,
                                selectedIndex = settings.visualizerColorMode.ordinal,
                                enabled = visualizerControlsEnabled,
                                onSelect = { onSetVisualizerColorMode(ArtworkColorMode.entries[it]) }
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 14.dp), color = colors.cardBorder)

                        Text("Time bar color", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedPillRow(
                            options = artworkColorLabels,
                            selectedIndex = settings.nowPlayingTimeBarColorMode.ordinal,
                            onSelect = { onSetNowPlayingTimeBarColorMode(ArtworkColorMode.entries[it]) }
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Text("Button color", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Every button except the favorite heart",
                            fontSize = 12.sp,
                            color = colors.secondaryInk
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SegmentedPillRow(
                            options = artworkColorLabels,
                            selectedIndex = settings.nowPlayingButtonColorMode.ordinal,
                            onSelect = { onSetNowPlayingButtonColorMode(ArtworkColorMode.entries[it]) }
                        )
                    }
                }

                // PLAYBACK & MOTION SECTION
                item(column = SectionColumn.LEFT, key = "playback") {
                    SectionLabel("PLAYBACK & MOTION")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        SettingsToggleRow(
                            title = "Spinning disc",
                            subtitle = if (settings.reducedMotion) {
                                "Paused while Reduced motion is enabled"
                            } else {
                                "Rotate the disc on Now Playing and album pages while playing"
                            },
                            checked = settings.discSpinningEnabled && !settings.reducedMotion,
                            enabled = !settings.reducedMotion,
                            onCheckedChange = onSetDiscSpin
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Reduced motion",
                            subtitle = "Turns off disc spinning, jewel case opening, and disc travel animations",
                            checked = settings.reducedMotion,
                            onCheckedChange = onSetReducedMotion
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Right-edge landscape mini player",
                            subtitle = "Dock a vertical mini player rail on the right edge in phone landscape",
                            checked = settings.landscapeRightMiniPlayer,
                            onCheckedChange = onSetLandscapeRightMini
                        )
                    }
                }

                // EXPERIMENTAL SECTION
                item(column = SectionColumn.LEFT, key = "experimental") {
                    SectionLabel("EXPERIMENTAL")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        SettingsToggleRow(
                            title = "Constellation library",
                            subtitle = "The Shelf becomes a night sky: every artist is a constellation and every album a star. Zoom into an artist, then into an album's solar system",
                            checked = settings.constellationLibrary,
                            onCheckedChange = onSetConstellationLibrary
                        )
                        if (settings.constellationLibrary) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsToggleRow(
                                title = "Song names on the planets",
                                subtitle = if (settings.constellationSongNamesOnPlanets) {
                                    "Each planet in an album's solar system is labelled with its song"
                                } else {
                                    "Songs are listed beside the solar system; turn on to label the planets instead"
                                },
                                checked = settings.constellationSongNamesOnPlanets,
                                onCheckedChange = onSetConstellationSongNamesOnPlanets
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsToggleRow(
                                title = "Letter index",
                                subtitle = if (settings.constellationLetterIndex) {
                                    "An A–Z index runs down the left edge of the sky; tap or slide along it to fly to a letter"
                                } else {
                                    "Hidden; search or drag the sky to find artists"
                                },
                                checked = settings.constellationLetterIndex,
                                onCheckedChange = onSetConstellationLetterIndex
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsToggleRow(
                                title = "Astronomy science book playlists",
                                subtitle = if (settings.constellationScienceBookPlaylists) {
                                    "Observatory star-atlas background with framed specimen plates and field-note song descriptions"
                                } else {
                                    "Classic starry nebula background with a plain song list"
                                },
                                checked = settings.constellationScienceBookPlaylists,
                                onCheckedChange = onSetConstellationScienceBookPlaylists
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.cardBorder)
                            Text(
                                "Playlists, genres & languages style",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = colors.ink
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                "Choose how collections look in the Constellation Playlists tab",
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(modifier = Modifier.selectableGroup()) {
                                SpaceCollectionStyle.entries.forEach { style ->
                                    ShelfStyleOptionRow(
                                        label = style.label,
                                        description = style.description,
                                        selected = settings.constellationCollectionStyle == style,
                                        onClick = { onSetConstellationCollectionStyle(style) }
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.cardBorder)
                            Text(
                                "Stats background",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                color = colors.ink
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                "Choose the space backdrop behind the Constellation Stats tab",
                                fontSize = 12.sp,
                                color = colors.secondaryInk
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(modifier = Modifier.selectableGroup()) {
                                SpaceStatsBackground.entries.forEach { bg ->
                                    ShelfStyleOptionRow(
                                        label = bg.label,
                                        description = bg.description,
                                        selected = settings.constellationStatsBackground == bg,
                                        onClick = { onSetConstellationStatsBackground(bg) }
                                    )
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Hide bottom Now Playing bar",
                            subtitle = "Removes the floating bar at the bottom and expands the CD wallet with an extra row of discs",
                            checked = settings.hideBottomNowPlayingBar,
                            onCheckedChange = onSetHideBottomNowPlayingBar
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Preview current-year Recap early",
                            subtitle = "Unlock this year's Year in Review story before December",
                            checked = settings.previewYearlyRecapEarly,
                            onCheckedChange = onSetPreviewYearlyRecapEarly
                        )
                    }
                }

                // =========================================================================
                // RIGHT COLUMN (Standalone Local-First Order: Music -> Tools -> Backup -> Server)
                // =========================================================================

                // 1. YOUR MUSIC & FOLDERS
                item(column = SectionColumn.RIGHT, priority = -2, key = "library_sources") {
                    SectionLabel("YOUR MUSIC & FOLDERS")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        SettingsActionRow(
                            icon = Icons.Rounded.LibraryAdd,
                            title = "Import audio files",
                            subtitle = "Copies selected songs into Sun; your original files stay untouched",
                            onClick = onImportFiles
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.CreateNewFolder,
                            title = "Import music folder",
                            subtitle = "Copies a folder of music along with embedded tags and cover art",
                            onClick = onImportFolder
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.Link,
                            title = "Link folder (no copy)",
                            subtitle = "Reads music directly from a folder on your device and keeps it updated automatically",
                            onClick = onLinkFolder
                        )

                        if (localImportProgress.isRunning) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accentSoft.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                DiscLoader(
                                    isLoading = true,
                                    size = 34.dp,
                                    color = colors.accent,
                                    entrance = LoaderEntrance.Pop
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Importing · ${localImportProgress.processed} scanned",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = colors.ink
                                    )
                                    Text(
                                        text = localImportProgress.currentName,
                                        fontSize = 11.sp,
                                        color = colors.secondaryInk,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = onCancelLocalImport, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Rounded.Cancel, contentDescription = "Cancel import", tint = colors.danger)
                                }
                            }
                        } else if (!localImportProgress.lastSummary.isNullOrBlank()) {
                            Text(
                                text = localImportProgress.lastSummary,
                                fontSize = 12.sp,
                                color = colors.secondaryInk,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }

                        if (linkedFolders.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(10.dp))
                            linkedFolders.forEach { folder ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.segmentTrack.copy(alpha = 0.55f))
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.FolderOpen, null, tint = colors.accentInk, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(folder.displayName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${folder.trackCount} tracks", style = SunMonoTinyStyle, color = colors.secondaryInk)
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { onRescanLinkedFolder(folder) },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, "Rescan folder", tint = colors.ink, modifier = Modifier.size(19.dp))
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    IconButton(
                                        onClick = { folderPendingUnlink = folder },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(Icons.Rounded.LinkOff, "Unlink folder", tint = colors.danger, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. LIBRARY TOOLS
                item(column = SectionColumn.RIGHT, priority = -1, key = "metadata_tools") {
                    SectionLabel("LIBRARY TOOLS")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        if (enrichmentProgress.isRunning) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accentSoft.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DiscLoader(
                                        isLoading = true,
                                        size = 34.dp,
                                        color = colors.accent,
                                        entrance = LoaderEntrance.Pop
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (enrichmentProgress.total > 0) {
                                                "Fetching metadata · ${enrichmentProgress.processed} / ${enrichmentProgress.total}"
                                            } else {
                                                "Fetching metadata..."
                                            },
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = colors.ink
                                        )
                                        Text(
                                            text = enrichmentProgress.currentTitle.ifBlank {
                                                "${enrichmentProgress.genresFilled} genres · ${enrichmentProgress.languagesFilled} languages · ${enrichmentProgress.coversFilled} covers"
                                            },
                                            fontSize = 11.sp,
                                            color = colors.secondaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = onCancelFetchMissingMetadata, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Rounded.Cancel, contentDescription = "Cancel metadata fetch", tint = colors.danger)
                                    }
                                }
                                if (enrichmentProgress.total > 0) {
                                    LinearProgressIndicator(
                                        progress = {
                                            (enrichmentProgress.processed.toFloat() / enrichmentProgress.total.toFloat())
                                                .coerceIn(0f, 1f)
                                        },
                                        color = colors.accent,
                                        trackColor = colors.segmentTrack,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            }
                        } else {
                            val missingSummary = buildList {
                                if (missingGenreCount > 0) add("$missingGenreCount missing genre")
                                if (missingLangCount > 0) add("$missingLangCount missing language")
                                if (missingCoverCount > 0) add("$missingCoverCount missing cover")
                            }
                            SettingsActionRow(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Fetch missing metadata",
                                subtitle = if (missingSummary.isNotEmpty()) {
                                    "${missingSummary.joinToString(" · ")} · fills genre, language & cover art automatically"
                                } else {
                                    "All songs have genre, language, and cover art"
                                },
                                tint = if (missingSummary.isNotEmpty()) colors.accentInk else colors.ink,
                                onClick = onFetchMissingMetadata
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsActionRow(
                                icon = Icons.Rounded.Refresh,
                                title = "Re-fetch auto-detected metadata",
                                subtitle = "Re-checks auto-detected genres & languages using lyrics, ML Kit, Deezer, iTunes, MusicBrainz & Last.fm (keeps manual edits)",
                                onClick = { showRefetchConfirm = true }
                            )
                            if (!enrichmentProgress.lastSummary.isNullOrBlank()) {
                                Text(
                                    text = enrichmentProgress.lastSummary,
                                    fontSize = 12.sp,
                                    color = colors.secondaryInk,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        val hasLastFmKey = settings.lastFmApiKey.isNotBlank()
                        SettingsActionRow(
                            icon = Icons.Rounded.Key,
                            title = "Last.fm API key (optional)",
                            subtitle = if (hasLastFmKey) {
                                "Active · using your Last.fm key for richer subgenres & tags"
                            } else {
                                "Optional · paste your own free Last.fm API key for deeper subgenres, or leave blank to use built-in sources"
                            },
                            tint = if (hasLastFmKey) colors.accentInk else colors.ink,
                            onClick = { showLastFmKeyDialog = true }
                        )

                        if (pendingGenreCount > 0) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsActionRow(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Review suggested genres",
                                subtitle = "$pendingGenreCount track(s) waiting for approval",
                                onClick = onRunGenreReview
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsToggleRow(
                            title = "Show streamable server music",
                            subtitle = if (settings.libraryIncludesStreamable) {
                                "Your library shows downloaded songs and everything you can stream from your server"
                            } else {
                                "Your library shows only songs downloaded to this device; turn on to add the ones you can stream"
                            },
                            checked = settings.libraryIncludesStreamable,
                            onCheckedChange = onSetLibraryIncludesStreamable
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.VisibilityOff,
                            title = "Hidden artists",
                            subtitle = if (snapshot.hiddenArtistDisplayNames.isEmpty()) {
                                "No artists hidden from Shelf or Shuffle All"
                            } else {
                                "${snapshot.hiddenArtistDisplayNames.size} hidden from Shelf & Shuffle All"
                            },
                            onClick = onOpenHiddenArtists
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.ContentCopy,
                            title = "Duplicates finder",
                            subtitle = if (snapshot.duplicates.isEmpty()) {
                                "No duplicate songs detected"
                            } else {
                                "${snapshot.duplicates.size} potential duplicate group(s)"
                            },
                            onClick = onOpenDuplicates
                        )

                        if (playbackIssues.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsActionRow(
                                icon = Icons.Rounded.ReportProblem,
                                title = "Playback log",
                                subtitle = "${playbackIssues.size} recent playback issue(s)",
                                onClick = onOpenPlaybackIssues
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.DeleteForever,
                            title = "Reset library",
                            subtitle = "Removes imported copies, playlists, stats, recaps, and cached artwork",
                            tint = colors.danger,
                            onClick = { showResetConfirm = true }
                        )
                    }
                }

                // 3. BACKUP & TRANSFER
                item(column = SectionColumn.RIGHT, priority = 0, key = "backup_transfer") {
                    SectionLabel("BACKUP & TRANSFER")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        if (backupProgress.isRunning) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accentSoft.copy(alpha = 0.6f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val label = if (backupProgress.total > 0) {
                                    "${backupProgress.phase} (${backupProgress.completed} / ${backupProgress.total})"
                                } else {
                                    backupProgress.phase.ifBlank { "Working on backup..." }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DiscLoader(
                                        isLoading = true,
                                        size = 34.dp,
                                        color = colors.accent,
                                        entrance = LoaderEntrance.Pop
                                    )
                                    Text(
                                        text = label,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = colors.ink,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (backupProgress.total > 0) {
                                    LinearProgressIndicator(
                                        progress = {
                                            (backupProgress.completed.toFloat() / backupProgress.total.toFloat())
                                                .coerceIn(0f, 1f)
                                        },
                                        color = colors.accent,
                                        trackColor = colors.segmentTrack,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        }

                        SettingsActionRow(
                            icon = Icons.Rounded.Upload,
                            title = "Export library backup",
                            subtitle = "Saves playlists, favorites, stats, yearly recaps, overrides, EQ, lyrics, artwork & settings (.sunbackup.zip)",
                            tint = colors.accentInk,
                            onClick = { if (!backupProgress.isRunning) onExportBackup() }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                        SettingsActionRow(
                            icon = Icons.Rounded.Download,
                            title = "Import library backup",
                            subtitle = "Restore or merge a backup on a new device; missing songs auto-link once added",
                            onClick = { if (!backupProgress.isRunning) onImportBackup() }
                        )

                        if (!backupProgress.lastSummary.isNullOrBlank()) {
                            Text(
                                text = backupProgress.lastSummary,
                                fontSize = 12.sp,
                                color = colors.secondaryInk,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }

                        if (pendingRestoreCount > 0) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.accentSoft.copy(alpha = 0.5f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$pendingRestoreCount restored song(s) waiting",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = colors.ink
                                    )
                                    Text(
                                        text = "Favorites, playlists & overrides attach automatically when those songs are added",
                                        fontSize = 11.sp,
                                        color = colors.secondaryInk
                                    )
                                }
                                TextButton(onClick = onReconcilePendingRestores) {
                                    Text("Match", color = colors.accentInk, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                TextButton(onClick = onClearPendingRestores) {
                                    Text("Clear", color = colors.danger, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // 4. MEDIA SERVER (OPTIONAL)
                item(column = SectionColumn.RIGHT, priority = 1, key = "media_server") {
                    SectionLabel("MEDIA SERVER (OPTIONAL)")
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsCard {
                        val isSunServer = serverConfig.protocol == MediaServerProtocol.SUN_SERVER
                        val statusTitle = when {
                            !serverConfig.isConfigured -> "Connect a media server"
                            connectionStatus?.ok == true -> "${serverConfig.protocol.label} · Connected"
                            connectionStatus?.ok == false -> "${serverConfig.protocol.label} · Connection issue"
                            else -> "${serverConfig.protocol.label} · Configured"
                        }
                        val statusSubtitle = when {
                            !serverConfig.isConfigured -> "Optional — stream or download from Subsonic / Navidrome, Jellyfin, Plex, or a custom server. Stats, playlists & favorites stay on your device."
                            connectionStatus != null -> buildString {
                                append(serverConfig.serverUrl)
                                append('\n')
                                append(connectionStatus.message)
                                if (lastSyncLabel != null) append(" · Synced $lastSyncLabel")
                            }
                            lastSyncLabel != null -> "${serverConfig.serverUrl} · Synced $lastSyncLabel"
                            else -> "${serverConfig.serverUrl} · Tap to test or edit connection"
                        }
                        val statusTint = when {
                            connectionStatus?.ok == true -> colors.accentInk
                            connectionStatus?.ok == false -> colors.danger
                            else -> colors.ink
                        }

                        SettingsActionRow(
                            icon = Icons.Rounded.Dns,
                            title = statusTitle,
                            subtitle = statusSubtitle,
                            tint = statusTint,
                            onClick = onOpenMediaServerSetup
                        )

                        if (serverConfig.isConfigured) {
                            if (isSunServer) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.cardBorder)
                                Text("Library quality", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                                Spacer(modifier = Modifier.height(8.dp))
                                SegmentedPillRow(
                                    options = qualityLabels,
                                    selectedIndex = SunLibraryQuality.entries.indexOf(serverConfig.libraryQuality),
                                    onSelect = { onSetLibraryQuality(SunLibraryQuality.entries[it]) }
                                )
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            if (metadataSyncProgress.isRunning) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.accentSoft.copy(alpha = 0.6f))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val label = if (metadataSyncProgress.total > 0) {
                                        "${metadataSyncProgress.phase} (${metadataSyncProgress.completed} / ${metadataSyncProgress.total})"
                                    } else {
                                        metadataSyncProgress.phase.ifBlank { "Syncing server catalog..." }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        DiscLoader(
                                            isLoading = true,
                                            size = 34.dp,
                                            color = colors.accent,
                                            entrance = LoaderEntrance.Pop
                                        )
                                        Text(
                                            text = label,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = colors.ink,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (metadataSyncProgress.total > 0) {
                                        LinearProgressIndicator(
                                            progress = {
                                                (metadataSyncProgress.completed.toFloat() / metadataSyncProgress.total.toFloat())
                                                    .coerceIn(0f, 1f)
                                            },
                                            color = colors.accent,
                                            trackColor = colors.segmentTrack,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                    }
                                }
                                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            }
                            SettingsActionRow(
                                icon = Icons.Rounded.CloudSync,
                                title = "Sync server catalog",
                                subtitle = "Fetch new and updated songs from ${serverConfig.protocol.label}",
                                onClick = { if (!metadataSyncProgress.isRunning) onRefreshServerCatalog(false) }
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)
                            SettingsActionRow(
                                icon = Icons.Rounded.Refresh,
                                title = "Full rescan & refresh metadata",
                                subtitle = "Re-scan your ${serverConfig.protocol.label} catalog and refresh covers, genres & languages without touching local overrides",
                                onClick = { if (!metadataSyncProgress.isRunning) onRefreshServerCatalog(true) }
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = colors.cardBorder)

                            if (downloadProgress.isDownloading) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        DiscLoader(
                                            isLoading = true,
                                            size = 34.dp,
                                            color = colors.accent,
                                            entrance = LoaderEntrance.Pop
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Downloading ${downloadProgress.completed} / ${downloadProgress.total}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = colors.ink
                                            )
                                            Text(
                                                text = downloadProgress.currentTitle,
                                                fontSize = 12.sp,
                                                color = colors.secondaryInk,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = onCancelBulkDownload) {
                                            Icon(Icons.Rounded.Cancel, contentDescription = "Cancel download", tint = colors.danger)
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = {
                                            if (downloadProgress.total > 0) {
                                                downloadProgress.completed.toFloat() / downloadProgress.total.toFloat()
                                            } else 0f
                                        },
                                        color = colors.accent,
                                        trackColor = colors.segmentTrack,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            } else {
                                val offlineSubtitle = when {
                                    serverTrackCount == 0 ->
                                        "Sync your catalog first, then download songs for offline playback"
                                    isSunServer ->
                                        "$downloadedCount of $serverTrackCount song(s) saved offline (${serverConfig.libraryQuality.shortLabel})"
                                    else ->
                                        "$downloadedCount of $serverTrackCount song(s) saved offline"
                                }
                                SettingsActionRow(
                                    icon = Icons.Rounded.CloudDownload,
                                    title = "Download music to device",
                                    subtitle = offlineSubtitle,
                                    tint = colors.accentInk,
                                    onClick = onDownloadAllServerMusic
                                )
                                if (!downloadProgress.lastSummary.isNullOrBlank()) {
                                    Text(
                                        text = downloadProgress.lastSummary,
                                        fontSize = 12.sp,
                                        color = colors.secondaryInk,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = colors.cardBorder)
                            Text("Cellular streaming", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
                            Spacer(modifier = Modifier.height(8.dp))
                            SegmentedPillRow(
                                options = cellularPolicyLabels,
                                selectedIndex = CellularStreamingPolicy.entries.indexOf(serverConfig.cellularPolicy),
                                onSelect = { onSetCellularPolicy(CellularStreamingPolicy.entries[it]) }
                            )
                        }
                    }
                }
            }
        }
    }
    }

    folderPendingUnlink?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderPendingUnlink = null },
            containerColor = colors.card,
            title = { Text("Unlink Folder?", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Sun will stop indexing \"${folder.displayName}\" (${folder.trackCount} tracks) and remove its linked tracks from your library. Original files in the folder are untouched.",
                    color = colors.secondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        folderPendingUnlink = null
                        onUnlinkFolder(folder)
                    }
                ) {
                    Text("Unlink", color = colors.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { folderPendingUnlink = null }) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }

    if (showLastFmKeyDialog) {
        var draftKey by remember(settings.lastFmApiKey) { mutableStateOf(settings.lastFmApiKey) }
        AlertDialog(
            onDismissRequest = { showLastFmKeyDialog = false },
            containerColor = colors.card,
            title = { Text("Last.fm API key", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Optional. Create your own free API key at last.fm/api/account/create and paste it here for richer community subgenres. Leave blank to use the built-in keyless sources (LRCLIB, ML Kit, Deezer, iTunes & MusicBrainz).",
                        fontSize = 13.sp,
                        color = colors.secondaryInk
                    )
                    OutlinedTextField(
                        value = draftKey,
                        onValueChange = { draftKey = it },
                        placeholder = { Text("32-character API key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSetLastFmApiKey(draftKey.trim())
                        showLastFmKeyDialog = false
                    }
                ) {
                    Text("Save", color = colors.accentInk, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (settings.lastFmApiKey.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onSetLastFmApiKey("")
                                showLastFmKeyDialog = false
                            }
                        ) {
                            Text("Clear", color = colors.danger)
                        }
                    }
                    TextButton(onClick = { showLastFmKeyDialog = false }) {
                        Text("Cancel", color = colors.secondaryInk)
                    }
                }
            }
        )
    }

    if (showRefetchConfirm) {
        AlertDialog(
            onDismissRequest = { showRefetchConfirm = false },
            containerColor = colors.card,
            title = { Text("Re-fetch auto-detected metadata?", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Sun will re-check auto-detected genres and languages across your library using the upgraded pipeline. Any manual edits you made and valid embedded file tags will stay untouched.",
                    color = colors.secondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRefetchConfirm = false
                        onRefetchAutoMetadata()
                    }
                ) {
                    Text("Re-fetch", color = colors.accentInk, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRefetchConfirm = false }) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = colors.card,
            title = { Text("Reset Library?", color = colors.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This removes all imported copies, playlists, listening history, yearly recaps, and cached artwork from Sun. Original files outside the app are untouched.",
                    color = colors.secondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onResetLibrary()
                    }
                ) {
                    Text("Reset", color = colors.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("Cancel", color = colors.secondaryInk)
                }
            }
        )
    }
}

/** True inside the space-styled settings screen. */
private val LocalSettingsSpace = staticCompositionLocalOf { false }

/** Dark glass for cards on the eclipse sky. */
private val SettingsGlass = Color(0xE60A0A10)

@Composable
private fun SettingsSpaceFrame(space: Boolean, reducedMotion: Boolean, content: @Composable () -> Unit) {
    if (!space) return content()
    val base = LocalSunColors.current
    CompositionLocalProvider(
        LocalSunColors provides spaceSunColors(base).copy(card = SettingsGlass),
        LocalSettingsSpace provides true
    ) {
        StarryNightBackground(Modifier.fillMaxSize(), reducedMotion = reducedMotion, scene = SkyScene.ECLIPSE, underStatusBar = true, scrollParallax = 0.5f) { content() }
    }
}

/** A section title; in the space look it is led by a small star. */
@Composable
private fun SectionLabel(text: String) {
    val colors = LocalSunColors.current
    if (!LocalSettingsSpace.current) {
        Text(text = text, style = SunMonoMicroStyle, color = colors.secondaryInk)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(10.dp)) {
            val c = center
            drawCircle(Brush.radialGradient(listOf(SpaceTheme.accent.copy(alpha = 0.6f), Color.Transparent), center = c, radius = size.minDimension / 2f), size.minDimension / 2f, c)
            drawCircle(SpaceTheme.accentSoft, 1.6.dp.toPx(), c)
        }
        Spacer(Modifier.width(6.dp))
        Text(text = text, style = SunMonoMicroStyle, color = SpaceTheme.accentSoft.copy(alpha = 0.85f))
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    val colors = LocalSunColors.current
    val space = LocalSettingsSpace.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.card)
            .then(
                if (space) Modifier.border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f))),
                    RoundedCornerShape(22.dp)
                ) else Modifier.border(1.dp, colors.cardBorder, RoundedCornerShape(22.dp))
            )
            .padding(18.dp)
    ) {
        content()
    }
}

@Composable
private fun SegmentedPillRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean = true
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(colors.segmentTrack)
            .selectableGroup()
            .padding(4.dp)
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (selected) colors.pillDark else Color.Transparent)
                    .selectable(
                        selected = selected,
                        enabled = enabled,
                        role = Role.Tab,
                        onClick = { onSelect(idx) }
                    )
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = SunMonoTinyStyle.copy(
                        fontSize = if (options.size > 3) 9.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = if (options.size > 3) 0.sp else 0.2.sp
                    ),
                    color = if (selected) colors.pillDarkContent else colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
private fun SwatchCircleItem(
    label: String,
    swatchColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalSunColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(horizontal = 2.dp, vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .sizeIn(maxWidth = 42.dp, maxHeight = 42.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) colors.ink else colors.cardBorder,
                    shape = CircleShape
                )
                .padding(if (selected) 4.dp else 1.dp)
                .clip(CircleShape)
                .background(swatchColor)
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = SunMonoTinyStyle.copy(
                fontSize = 8.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            color = if (selected) colors.ink else colors.secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.ink)
            Text(subtitle, fontSize = 12.sp, color = colors.secondaryInk)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (LocalSettingsSpace.current) SpaceTheme.onAccent else colors.card,
                checkedTrackColor = colors.accent,
                uncheckedTrackColor = if (LocalSettingsSpace.current) colors.segmentTrack else SwitchDefaults.colors().uncheckedTrackColor
            )
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val colors = LocalSunColors.current
    val resolvedTint = tint ?: colors.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = resolvedTint, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = resolvedTint)
            Text(subtitle, fontSize = 12.sp, color = colors.secondaryInk)
        }
    }
}

@Composable
private fun ShelfStyleOptionRow(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalSunColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = colors.accentInk, unselectedColor = colors.secondaryInk)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.ink)
            Text(description, fontSize = 12.sp, lineHeight = 16.sp, color = colors.secondaryInk)
        }
    }
}
