package com.sunmusic.app.ui.nowplaying

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.Track
import com.sunmusic.app.ui.theme.SunColors

/** The cover's dominant colour, or the seed palette's while the art loads (or when there is none). */
@Composable
internal fun rememberCoverAccent(track: Track, artworkCache: ArtworkCache): Color {
    val seed = "${track.artist} ${track.album}"
    val artworkKey = track.artworkKey
    val fallback = remember(seed) { ArtworkCache.paletteForSeed(seed).start }
    return key(artworkKey, fallback) {
        val initial = artworkCache.peekArtworkAccent(artworkKey) ?: fallback
        val accent by produceState(initial, artworkCache) {
            value = artworkKey?.let { artworkCache.loadArtworkAccent(it) } ?: fallback
        }
        accent
    }
}

/** The cover's main and contrasting colours (for the Solar Flares visualizer); null until known. */
@Composable
internal fun rememberCoverDuoTone(track: Track, artworkCache: ArtworkCache): com.sunmusic.app.core.files.CoverDuoTone? {
    val artworkKey = track.artworkKey ?: return null
    return key(artworkKey) {
        val duo by produceState(artworkCache.peekCoverDuoTone(artworkKey), artworkCache) {
            value = artworkCache.loadCoverDuoTone(artworkKey)
        }
        duo
    }
}

/** Colours for Now Playing's buttons when they follow the cover; null means they use the theme. */
internal val LocalNowPlayingButtonColors = staticCompositionLocalOf<SunColors?> { null }

private val DarkOnCover = Color(0xFF1A1A1A)

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = maxOf(la, lb)
    val darker = minOf(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * Gently nudges [color] toward white or black until it achieves at least [minRatio] WCAG contrast
 * against every surface in [surfaces], preserving hue and saturation as closely as possible.
 */
private fun ensureContrast(
    color: Color,
    minRatio: Float,
    preferLighter: Boolean,
    surfaces: List<Color>
): Color {
    fun worstContrast(candidate: Color): Float =
        surfaces.minOf { contrastRatio(candidate, it) }

    if (worstContrast(color) >= minRatio) return color

    val primaryTarget = if (preferLighter) Color.White else Color.Black
    val fallbackTarget = if (preferLighter) Color.Black else Color.White
    val target = if (worstContrast(primaryTarget) >= worstContrast(fallbackTarget)) {
        primaryTarget
    } else {
        fallbackTarget
    }

    var lo = 0f
    var hi = 1f
    repeat(12) {
        val mid = (lo + hi) * 0.5f
        if (worstContrast(lerp(color, target, mid)) >= minRatio) {
            hi = mid
        } else {
            lo = mid
        }
    }
    return lerp(color, target, hi)
}

/**
 * The theme with its accent swapped for [cover], and button icons drawn in the cover colour
 * nudged until it reads against the page (darker on light themes, lighter on dark ones). Text keeps
 * the theme's colours: callers read labels from the theme, and badges keep the theme's pill colours.
 */
internal fun SunColors.withCoverButtons(cover: Color): SunColors {
    val adjustedAccent = ensureContrast(
        color = cover,
        minRatio = 3.0f,
        preferLighter = isDark,
        surfaces = listOf(card)
    )
    val adjustedAccentInk = ensureContrast(
        color = cover,
        minRatio = 4.5f,
        preferLighter = isDark,
        surfaces = listOf(card, paper)
    )
    val onCover = if (contrastRatio(adjustedAccent, DarkOnCover) >= contrastRatio(adjustedAccent, Color.White)) {
        DarkOnCover
    } else {
        Color.White
    }
    return copy(
        accent = adjustedAccent,
        accentInk = adjustedAccentInk,
        accentSoft = adjustedAccent.copy(alpha = 0.26f),
        accentTextDark = onCover,
        ink = adjustedAccentInk,
        secondaryInk = adjustedAccentInk.copy(alpha = 0.72f)
    )
}
