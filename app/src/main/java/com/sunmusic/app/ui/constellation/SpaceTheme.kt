package com.sunmusic.app.ui.constellation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sunmusic.app.core.files.ArtworkCache
import com.sunmusic.app.core.model.AlbumGroup

/** Constellation design tokens (guide §2). Screens read colours and type from here only. */
object SpaceTheme {
    val space = Color(0xFF000000)
    val surfacePanel = Color(0xFF0A0A0D)
    val surfaceCard = Color(0xFF141418)
    val surfaceRaised = Color(0xFF17171C)
    val surfaceSelected = Color(0xFF1F1F26)
    val divider = Color(0xFF1E1E24)
    val border = Color(0xFF2A2A32)
    val borderStrong = Color(0xFF33333C)
    val textPrimary = Color(0xFFF5F5F7)
    val textBody = Color(0xFFECECEF)
    val textLabel = Color(0xFFC4C4CC)
    val textMuted = Color(0xFFA6A6B0)
    val textFaint = Color(0xFF8C8C96)

    val accent = Color(0xFFFFD08A)
    val accentSoft = Color(0xFFFFE6C2)
    val onAccent = Color(0xFF1A1206)
    val accentTint = accent.copy(alpha = 0.16f)
    val glass = Color(16, 16, 20).copy(alpha = 0.72f)
    val glassBorder = Color.White.copy(alpha = 0.16f)
    val tagFill = Color(10, 10, 14).copy(alpha = 0.66f)
    val lineFaint = Color(225, 225, 235).copy(alpha = 0.26f)
    val lineSelected = Color(255, 214, 160)
    val orbitLine = Color(225, 225, 235).copy(alpha = 0.16f)

    // Type. The guide asks for Inter / Space Grotesk / JetBrains Mono as downloadable fonts; until the
    // Google Fonts provider is added the system sans and mono stand in with the same sizes and weights.
    private val display = FontFamily.SansSerif
    private val body = FontFamily.SansSerif
    private val mono = FontFamily.Monospace

    val screenTitle = TextStyle(fontFamily = display, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, color = textPrimary)
    val artistTitle = TextStyle(fontFamily = display, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = textPrimary)
    val body15 = TextStyle(fontFamily = body, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = textPrimary)
    val body14 = TextStyle(fontFamily = body, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = textBody)
    val meta = TextStyle(fontFamily = body, fontSize = 13.sp, color = textMuted)
    val meta12 = TextStyle(fontFamily = body, fontSize = 12.sp, color = textMuted)
    val caption = TextStyle(fontFamily = body, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.08.em, color = textFaint)
    val nameTag = TextStyle(fontFamily = body, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.02.em, color = textBody)
    val railLetter = TextStyle(fontFamily = body, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = textLabel)
    val monoLabel = TextStyle(fontFamily = mono, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.14.em, color = textLabel)

    // Motion curves (guide appendix)
    val glideEasing = CubicBezierEasing(0.22f, 0.80f, 0.22f, 1.00f)
    val levelZoomEasing = CubicBezierEasing(0.55f, 0f, 0.15f, 1f)
    val coverToSunEasing = CubicBezierEasing(0.6f, 0f, 0.2f, 1f)
    val orbitsUnfoldEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    val sheetEasing = CubicBezierEasing(0.3f, 0.8f, 0.2f, 1f)
    val ease = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
}

/** channel + (255 − channel) × amount, per RGB channel. */
fun Color.mixTowardWhite(amount: Float): Color = Color(
    red = red + (1f - red) * amount,
    green = green + (1f - green) * amount,
    blue = blue + (1f - blue) * amount,
    alpha = alpha
)

/** Colours derived from an album's primary colour (guide §2 "Album colour"). */
data class AlbumColors(val primary: Color) {
    val star: Color = primary.mixTowardWhite(0.22f)
    val c1: Color = primary
    val c2: Color = primary.mixTowardWhite(0.45f)
    val c3: Color = primary.mixTowardWhite(0.85f)
}

/** Lifts very dark colours toward white until their relative luminance reaches 0.12 (guide §10 step 4). */
fun liftToMinimumLuminance(color: Color, minimum: Float = 0.12f): Color {
    if (color.luminance() >= minimum) return color
    var lo = 0f
    var hi = 1f
    repeat(14) {
        val mid = (lo + hi) / 2f
        if (color.mixTowardWhite(mid).luminance() >= minimum) hi = mid else lo = mid
    }
    return color.mixTowardWhite(hi)
}

/** The seed colour an album shows before (or without) its cover being sampled. */
internal fun albumSeedColor(album: AlbumGroup): Color =
    liftToMinimumLuminance(ArtworkCache.paletteForSeed("${album.artist} ${album.title}").start)
