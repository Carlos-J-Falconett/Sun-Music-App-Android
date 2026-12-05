package com.sunmusic.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.sunmusic.app.ui.constellation.SpaceGlyph
import com.sunmusic.app.ui.constellation.SpaceIcon
import com.sunmusic.app.ui.constellation.SpaceTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunmusic.app.ui.theme.LocalSunColors
import com.sunmusic.app.ui.theme.SunMonoTinyStyle

enum class RootTab(val label: String) {
    SHELF("SHELF"),
    PLAYLISTS("PLAYLISTS"),
    STATS("STATS"),
    SETTINGS("SETTINGS")
}

@Composable
fun SunBottomBar(
    activeTab: RootTab,
    isNowPlayingOpen: Boolean,
    onSelectTab: (RootTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    spaceStyle: Boolean = false
) = CompositionLocalProvider(LocalSpaceChrome provides spaceStyle) {
    val chrome = navChrome()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = chrome.shadow,
                spotColor = chrome.shadow
            )
            .clip(RoundedCornerShape(22.dp))
            .background(chrome.background)
            .border(1.dp, chrome.border, RoundedCornerShape(22.dp))
            .padding(horizontal = 5.dp, vertical = 5.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ShelfNavPillItem(
            selected = !isNowPlayingOpen && activeTab == RootTab.SHELF,
            onClick = { onSelectTab(RootTab.SHELF) },
            modifier = Modifier.weight(1f)
        )
        NavPillItem(
            label = "PLAYING",
            glyph = NavGlyph.PLAYING,
            selected = isNowPlayingOpen,
            onClick = onOpenNowPlaying,
            modifier = Modifier.weight(1f)
        )
        NavPillItem(
            label = "PLAYLISTS",
            glyph = NavGlyph.PLAYLISTS,
            selected = !isNowPlayingOpen && activeTab == RootTab.PLAYLISTS,
            onClick = { onSelectTab(RootTab.PLAYLISTS) },
            modifier = Modifier.weight(1f)
        )
        NavPillItem(
            label = "STATS",
            glyph = NavGlyph.STATS,
            selected = !isNowPlayingOpen && activeTab == RootTab.STATS,
            onClick = { onSelectTab(RootTab.STATS) },
            modifier = Modifier.weight(1f)
        )
        NavPillItem(
            label = "SETTINGS",
            glyph = NavGlyph.SETTINGS,
            selected = !isNowPlayingOpen && activeTab == RootTab.SETTINGS,
            onClick = { onSelectTab(RootTab.SETTINGS) },
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Vertical variant of [SunBottomBar] used in short landscape windows (e.g. a foldable's cover
 * screen turned sideways) so navigation costs width instead of the scarce vertical space.
 */
@Composable
fun SunNavRail(
    activeTab: RootTab,
    isNowPlayingOpen: Boolean,
    onSelectTab: (RootTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    spaceStyle: Boolean = false
) = CompositionLocalProvider(LocalSpaceChrome provides spaceStyle) {
    val chrome = navChrome()

    BoxWithConstraints(
        modifier = modifier
            .width(76.dp)
            .fillMaxHeight()
    ) {
        val iconOnly = maxHeight < 300.dp
        val itemVerticalPadding = when {
            maxHeight < 220.dp -> 4.dp
            iconOnly -> 6.dp
            else -> 8.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = 10.dp,
                    shape = RoundedCornerShape(22.dp),
                    ambientColor = chrome.shadow,
                    spotColor = chrome.shadow
                )
                .clip(RoundedCornerShape(22.dp))
                .background(chrome.background)
                .border(1.dp, chrome.border, RoundedCornerShape(22.dp))
                .padding(horizontal = 5.dp, vertical = 5.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ShelfNavPillItem(
                selected = !isNowPlayingOpen && activeTab == RootTab.SHELF,
                onClick = { onSelectTab(RootTab.SHELF) },
                showLabel = !iconOnly,
                verticalPadding = itemVerticalPadding,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            )
            NavPillItem(
                label = "PLAYING",
                glyph = NavGlyph.PLAYING,
                selected = isNowPlayingOpen,
                onClick = onOpenNowPlaying,
                showLabel = !iconOnly,
                verticalPadding = itemVerticalPadding,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            )
            NavPillItem(
                label = "PLAYLISTS",
                glyph = NavGlyph.PLAYLISTS,
                selected = !isNowPlayingOpen && activeTab == RootTab.PLAYLISTS,
                onClick = { onSelectTab(RootTab.PLAYLISTS) },
                showLabel = !iconOnly,
                verticalPadding = itemVerticalPadding,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            )
            NavPillItem(
                label = "STATS",
                glyph = NavGlyph.STATS,
                selected = !isNowPlayingOpen && activeTab == RootTab.STATS,
                onClick = { onSelectTab(RootTab.STATS) },
                showLabel = !iconOnly,
                verticalPadding = itemVerticalPadding,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            )
            NavPillItem(
                label = "SETTINGS",
                glyph = NavGlyph.SETTINGS,
                selected = !isNowPlayingOpen && activeTab == RootTab.SETTINGS,
                onClick = { onSelectTab(RootTab.SETTINGS) },
                showLabel = !iconOnly,
                verticalPadding = itemVerticalPadding,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
            )
        }
    }
}

@Composable
private fun ShelfNavPillItem(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    verticalPadding: Dp = 8.dp
) = NavPillItem(
    // In the constellation look the Shelf tab is the sky: the whole library.
    label = if (LocalSpaceChrome.current) "LIBRARY" else "SHELF",
    glyph = NavGlyph.LIBRARY,
    selected = selected,
    onClick = onClick,
    modifier = modifier,
    showLabel = showLabel,
    verticalPadding = verticalPadding
)

@Composable
private fun NavPillItem(
    label: String,
    glyph: NavGlyph,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    verticalPadding: Dp = 8.dp
) {
    val chrome = navChrome()
    val bg = if (selected) chrome.selectedBackground else Color.Transparent
    val tint = if (selected) chrome.selectedTint else chrome.tint

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            )
            .let { mod ->
                if (showLabel) mod else mod.semantics { contentDescription = label }
            }
            .padding(vertical = verticalPadding, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        NavGlyphIcon(glyph, tint, selected, 20.dp)
        if (showLabel) {
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                style = SunMonoTinyStyle.copy(
                    fontSize = 8.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 0.6.sp
                ),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ShelfGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        val topY = size.height * 0.16f
        val bottomY = size.height * 0.84f
        // Top & bottom shelf rails
        drawLine(tint, Offset(size.width * 0.10f, topY), Offset(size.width * 0.90f, topY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.10f, bottomY), Offset(size.width * 0.90f, bottomY), stroke, StrokeCap.Round)
        // 3 upright spines + 1 slightly leaning spine
        drawLine(tint, Offset(size.width * 0.24f, topY), Offset(size.width * 0.24f, bottomY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.43f, topY), Offset(size.width * 0.43f, bottomY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.62f, topY), Offset(size.width * 0.62f, bottomY), stroke, StrokeCap.Round)
        drawLine(tint, Offset(size.width * 0.74f, topY), Offset(size.width * 0.86f, bottomY), stroke, StrokeCap.Round)
    }
}

/**
 * Icon-only tab switcher that sits centred in each page header on wide layouts (unfolded inner
 * screen): Shelf, Now Playing, Playlists, Stats, Settings.
 */
@Composable
fun SunHeaderTabPill(
    activeTab: RootTab,
    onSelectTab: (RootTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    spaceStyle: Boolean = false
) = CompositionLocalProvider(LocalSpaceChrome provides spaceStyle) {
    val chrome = navChrome()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(chrome.background)
            .border(1.dp, chrome.border, RoundedCornerShape(22.dp))
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HeaderTabItem(activeTab == RootTab.SHELF, if (spaceStyle) "Library" else "Shelf", NavGlyph.LIBRARY) { onSelectTab(RootTab.SHELF) }
        HeaderTabItem(false, "Now Playing", NavGlyph.PLAYING, onOpenNowPlaying)
        HeaderTabItem(activeTab == RootTab.PLAYLISTS, "Playlists", NavGlyph.PLAYLISTS) { onSelectTab(RootTab.PLAYLISTS) }
        HeaderTabItem(activeTab == RootTab.STATS, "Stats", NavGlyph.STATS) { onSelectTab(RootTab.STATS) }
        HeaderTabItem(activeTab == RootTab.SETTINGS, "Settings", NavGlyph.SETTINGS) { onSelectTab(RootTab.SETTINGS) }
    }
}

@Composable
private fun HeaderTabItem(
    selected: Boolean,
    label: String,
    glyph: NavGlyph,
    onClick: () -> Unit
) {
    val chrome = navChrome()
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) chrome.selectedBackground else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            )
            .semantics {
                contentDescription = label
            },
        contentAlignment = Alignment.Center
    ) {
        NavGlyphIcon(glyph, if (selected) chrome.selectedTint else chrome.tint, selected, 24.dp)
    }
}

/** True while the Constellation library is on: navigation and the mini player take the space look. */
val LocalSpaceChrome = staticCompositionLocalOf { false }

enum class NavGlyph { LIBRARY, PLAYING, PLAYLISTS, STATS, SETTINGS }

private data class NavChrome(
    val background: Color,
    val border: Color,
    val shadow: Color,
    val selectedBackground: Color,
    val selectedTint: Color,
    val tint: Color
)

@Composable
private fun navChrome(): NavChrome {
    if (LocalSpaceChrome.current) {
        return NavChrome(
            background = Color(0xFF0B0B10).copy(alpha = 0.88f),
            border = SpaceTheme.glassBorder.copy(alpha = 0.12f),
            shadow = Color.Black.copy(alpha = 0.45f),
            selectedBackground = SpaceTheme.accent.copy(alpha = 0.12f),
            selectedTint = SpaceTheme.accent,
            tint = SpaceTheme.textMuted
        )
    }
    val colors = LocalSunColors.current
    return NavChrome(
        background = colors.cardTranslucent,
        border = colors.cardBorder,
        shadow = Color.Black.copy(alpha = 0.10f),
        selectedBackground = colors.accentSoft,
        selectedTint = colors.ink,
        tint = colors.secondaryInk
    )
}

@Composable
private fun NavGlyphIcon(glyph: NavGlyph, tint: Color, selected: Boolean, size: Dp) {
    if (LocalSpaceChrome.current) {
        SpaceNavGlyph(glyph, tint, selected, Modifier.size(size))
        return
    }
    val vector: ImageVector = when (glyph) {
        NavGlyph.LIBRARY -> {
            ShelfGlyph(tint = tint, modifier = Modifier.size(size)); return
        }
        NavGlyph.PLAYING -> Icons.Rounded.Album
        NavGlyph.PLAYLISTS -> Icons.AutoMirrored.Rounded.PlaylistAdd
        NavGlyph.STATS -> Icons.Rounded.BarChart
        NavGlyph.SETTINGS -> Icons.Rounded.Settings
    }
    Icon(imageVector = vector, contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

@Composable
private fun SpaceNavGlyph(glyph: NavGlyph, tint: Color, selected: Boolean, modifier: Modifier) = SpaceGlyph(
    icon = when (glyph) {
        NavGlyph.LIBRARY -> SpaceIcon.LIBRARY
        NavGlyph.PLAYING -> SpaceIcon.PLAYING
        NavGlyph.PLAYLISTS -> SpaceIcon.PLAYLISTS
        NavGlyph.STATS -> SpaceIcon.STATS
        NavGlyph.SETTINGS -> SpaceIcon.SETTINGS
    },
    tint = tint,
    glow = selected,
    modifier = modifier
)
