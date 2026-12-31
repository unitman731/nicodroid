package org.nicotine_plus.nicodroid.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode { DARK, LIGHT, SYSTEM }

object NicoColors {
    val Amber = Color(0xFFF9AA40)
    val AmberDark = Color(0xFFD38C2D)
    val AdwaitaBlue = Color(0xFF3584E4)
    val Online = Color(0xFF2EC27E)
    val Away = Color(0xFFF5C211)
    val Offline = Color(0xFFE01B24)
    val DownloadSpeed = Color(0xFF3584E4)
    val UploadSpeed = Color(0xFF2EC27E)
}

data class AdwaitaPalette(
    val windowBg: Color,
    val headerBar: Color,
    val cardSurface: Color,
    val cardElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textDim: Color,
    val accent: Color,
    val accentSecondary: Color
)

val DarkAdwaita = AdwaitaPalette(
    windowBg = Color(0xFF242424),
    headerBar = Color(0xFF303030),
    cardSurface = Color(0xFF2E2E2E),
    cardElevated = Color(0xFF383838),
    border = Color(0xFF454545),
    textPrimary = Color(0xFFFFFFFF),
    textDim = Color(0xFF9A9996),
    accent = NicoColors.Amber,
    accentSecondary = NicoColors.AdwaitaBlue
)

val LightAdwaita = AdwaitaPalette(
    windowBg = Color(0xFFFAFAFA),
    headerBar = Color(0xFFEBEBEB),
    cardSurface = Color(0xFFFFFFFF),
    cardElevated = Color(0xFFF2F2F2),
    border = Color(0xFFDCDCDC),
    textPrimary = Color(0xFF2E3436),
    textDim = Color(0xFF5E5C64),
    accent = NicoColors.AmberDark,
    accentSecondary = NicoColors.AdwaitaBlue
)

val LocalAdwaita = staticCompositionLocalOf { DarkAdwaita }

private val DarkScheme = darkColorScheme(
    primary = NicoColors.Amber,
    onPrimary = Color(0xFF1E1E1E),
    secondary = NicoColors.AdwaitaBlue,
    onSecondary = Color.White,
    background = DarkAdwaita.windowBg,
    onBackground = DarkAdwaita.textPrimary,
    surface = DarkAdwaita.headerBar,
    onSurface = DarkAdwaita.textPrimary,
    surfaceVariant = DarkAdwaita.cardSurface,
    onSurfaceVariant = DarkAdwaita.textDim,
    outline = DarkAdwaita.border,
    error = NicoColors.Offline
)

private val LightScheme = lightColorScheme(
    primary = NicoColors.AmberDark,
    onPrimary = Color.White,
    secondary = NicoColors.AdwaitaBlue,
    onSecondary = Color.White,
    background = LightAdwaita.windowBg,
    onBackground = LightAdwaita.textPrimary,
    surface = LightAdwaita.headerBar,
    onSurface = LightAdwaita.textPrimary,
    surfaceVariant = LightAdwaita.cardSurface,
    onSurfaceVariant = LightAdwaita.textDim,
    outline = LightAdwaita.border,
    error = NicoColors.Offline
)

@Composable
fun NicodroidTheme(
    mode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (useDark) DarkAdwaita else LightAdwaita
    val scheme = if (useDark) DarkScheme else LightScheme

    CompositionLocalProvider(LocalAdwaita provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
