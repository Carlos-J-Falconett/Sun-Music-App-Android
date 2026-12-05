package com.sunmusic.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import com.sunmusic.app.core.model.AppSettings
import com.sunmusic.app.core.model.AppearanceMode
import com.sunmusic.app.core.model.ShelfMaterial

@Immutable
data class SunColors(
    val isDark: Boolean,
    val paper: Color,
    val card: Color,
    val cardTranslucent: Color,
    val cardBorder: Color,
    val ink: Color,
    val secondaryInk: Color,
    val mutedInk: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentTextDark: Color,
    val pillDark: Color,
    val pillDarkContent: Color,
    val segmentTrack: Color,
    val miniPlayerBg: Color,
    val miniPlayerTitle: Color,
    val miniPlayerSubtitle: Color,
    val shelfFrameLight: Color,
    val shelfFrameDark: Color,
    val shelfSlotBg: Color,
    val danger: Color,
    val accentInk: Color = if (isDark) lerp(accent, Color(0xFFF6F7F0), 0.15f) else lerp(accent, Color(0xFF1A1710), 0.50f)
)

val LocalSunColors = staticCompositionLocalOf {
    buildSunColors(AppSettings(), isDark = false)
}

val LocalAppSettings = compositionLocalOf {
    AppSettings()
}

fun buildSunColors(settings: AppSettings, isDark: Boolean): SunColors {
    val paper = Color(if (isDark) settings.paperPreset.darkPaperHex else settings.paperPreset.lightPaperHex)
    val card = Color(if (isDark) settings.paperPreset.darkCardHex else settings.paperPreset.lightCardHex)
    val accent = Color(settings.accentPreset.colorHex)
    val accentInk = if (isDark) {
        lerp(accent, Color(0xFFF6F7F0), 0.15f)
    } else {
        lerp(accent, Color(0xFF1A1710), 0.50f)
    }
    val accentSoft = if (isDark) {
        lerp(card, accent, 0.30f)
    } else {
        lerp(Color.White, accent, 0.32f)
    }

    val (shelfLight, shelfDark, shelfSlot) = when (settings.shelfMaterial) {
        ShelfMaterial.WOOD -> Triple(
            if (isDark) Color(0xFF7B6345) else Color(0xFFE0CCA8),
            if (isDark) Color(0xFF4D3C27) else Color(0xFFC2A67C),
            if (isDark) Color(0xFF281F14) else Color(0xFF8C7452)
        )
        ShelfMaterial.GLASS -> Triple(
            if (isDark) Color(0xFF3E4D57) else Color(0xFFDCE7EC),
            if (isDark) Color(0xFF27343D) else Color(0xFFBDD0DA),
            if (isDark) Color(0xFF1A2329) else Color(0xFF90A9B8)
        )
        ShelfMaterial.METAL -> Triple(
            if (isDark) Color(0xFF5A5E66) else Color(0xFFC9CDD4),
            if (isDark) Color(0xFF393C42) else Color(0xFF9DA3AE),
            if (isDark) Color(0xFF222428) else Color(0xFF6B717C)
        )
        ShelfMaterial.MATTE -> Triple(
            if (isDark) Color(0xFF2D2E2C) else Color(0xFF3B3C3A),
            if (isDark) Color(0xFF1D1E1C) else Color(0xFF272826),
            if (isDark) Color(0xFF111210) else Color(0xFF1A1B19)
        )
    }

    return SunColors(
        isDark = isDark,
        paper = paper,
        card = card,
        cardTranslucent = card.copy(alpha = if (isDark) 0.90f else 0.92f),
        cardBorder = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f),
        ink = if (isDark) Color(0xFFF3F4EB) else Color(0xFF191916),
        secondaryInk = if (isDark) Color(0xFFB4B6A9) else Color(0xFF56574E),
        mutedInk = if (isDark) Color(0xFF9C9E92) else Color(0xFF66685C),
        accent = accent,
        accentSoft = accentSoft,
        accentTextDark = Color(0xFF1A1710),
        pillDark = if (isDark) Color(0xFFF2F3EA) else Color(0xFF1A1A17),
        pillDarkContent = if (isDark) Color(0xFF171714) else Color(0xFFF8F9F2),
        segmentTrack = if (isDark) Color(0xFF2B2D26) else Color(0xFFDFE2D3),
        miniPlayerBg = if (isDark) Color(0xFF0E0F0D) else Color(0xFF181815),
        miniPlayerTitle = Color(0xFFF8F9F4),
        miniPlayerSubtitle = Color(0xFFB5B6AE),
        shelfFrameLight = shelfLight,
        shelfFrameDark = shelfDark,
        shelfSlotBg = shelfSlot,
        danger = if (isDark) Color(0xFFF26B5E) else Color(0xFFC83E32),
        accentInk = accentInk
    )
}

val SunMonoMicroStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    letterSpacing = 1.4.sp
)

val SunMonoTinyStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 10.sp,
    letterSpacing = 1.1.sp
)

private val SunTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Black,
        fontSize = 36.sp,
        letterSpacing = (-1.1).sp,
        lineHeight = 40.sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        letterSpacing = (-0.8).sp,
        lineHeight = 34.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        letterSpacing = (-0.5).sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 1.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 9.5.sp,
        letterSpacing = 1.0.sp
    )
)

@Composable
fun SunTheme(
    settings: AppSettings,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (settings.appearanceMode) {
        AppearanceMode.AUTOMATIC -> systemDark
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }
    val sunColors = remember(
        settings.paperPreset,
        settings.accentPreset,
        settings.shelfMaterial,
        isDark
    ) {
        buildSunColors(settings, isDark)
    }

    val m3Scheme = remember(sunColors, isDark) {
        if (isDark) {
            darkColorScheme(
                primary = sunColors.accent,
                onPrimary = sunColors.accentTextDark,
                background = sunColors.paper,
                onBackground = sunColors.ink,
                surface = sunColors.card,
                onSurface = sunColors.ink,
                surfaceVariant = sunColors.segmentTrack,
                onSurfaceVariant = sunColors.secondaryInk,
                error = sunColors.danger
            )
        } else {
            lightColorScheme(
                primary = sunColors.accent,
                onPrimary = sunColors.accentTextDark,
                background = sunColors.paper,
                onBackground = sunColors.ink,
                surface = sunColors.card,
                onSurface = sunColors.ink,
                surfaceVariant = sunColors.segmentTrack,
                onSurfaceVariant = sunColors.secondaryInk,
                error = sunColors.danger
            )
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowInsetsControllerCompat(window, view).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalSunColors provides sunColors,
        LocalAppSettings provides settings
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = SunTypography,
            content = content
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
