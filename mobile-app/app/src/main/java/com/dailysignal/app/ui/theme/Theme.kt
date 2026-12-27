package com.dailysignal.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.dailysignal.app.data.model.ThemeMode

@Immutable
data class DailySignalColors(
    val canvas: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val border: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val accent: Color,
    val accentOn: Color,
    val accentContainer: Color,
    val slotTechBg: Color,
    val slotTechInk: Color,
    val slotAiBg: Color,
    val slotAiInk: Color,
    val slotStartupBg: Color,
    val slotStartupInk: Color,
    val successBg: Color,
    val successInk: Color,
    val codeBg: Color,
    val isDark: Boolean,
)

private val LightSemanticColors = DailySignalColors(
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceSubtle = LightSurfaceSubtle,
    border = LightBorder,
    inkPrimary = LightInkPrimary,
    inkSecondary = LightInkSecondary,
    accent = LightAccent,
    accentOn = LightAccentOn,
    accentContainer = LightAccentContainer,
    slotTechBg = LightSlotTechBg,
    slotTechInk = LightSlotTechInk,
    slotAiBg = LightSlotAiBg,
    slotAiInk = LightSlotAiInk,
    slotStartupBg = LightSlotStartupBg,
    slotStartupInk = LightSlotStartupInk,
    successBg = LightSuccessBg,
    successInk = LightSuccessInk,
    codeBg = LightCodeBg,
    isDark = false,
)

private val DarkSemanticColors = DailySignalColors(
    canvas = DarkCanvas,
    surface = DarkSurface,
    surfaceSubtle = DarkSurfaceSubtle,
    border = DarkBorder,
    inkPrimary = DarkInkPrimary,
    inkSecondary = DarkInkSecondary,
    accent = DarkAccent,
    accentOn = DarkAccentOn,
    accentContainer = DarkAccentContainer,
    slotTechBg = DarkSlotTechBg,
    slotTechInk = DarkSlotTechInk,
    slotAiBg = DarkSlotAiBg,
    slotAiInk = DarkSlotAiInk,
    slotStartupBg = DarkSlotStartupBg,
    slotStartupInk = DarkSlotStartupInk,
    successBg = DarkSuccessBg,
    successInk = DarkSuccessInk,
    codeBg = DarkCodeBg,
    isDark = true,
)

private val LightMaterialScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = LightAccentOn,
    primaryContainer = LightAccentContainer,
    onPrimaryContainer = LightInkPrimary,
    background = LightCanvas,
    onBackground = LightInkPrimary,
    surface = LightSurface,
    onSurface = LightInkPrimary,
    surfaceVariant = LightSurfaceSubtle,
    onSurfaceVariant = LightInkSecondary,
    outline = LightBorder,
)

private val DarkMaterialScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = DarkAccentOn,
    primaryContainer = DarkAccentContainer,
    onPrimaryContainer = DarkInkPrimary,
    background = DarkCanvas,
    onBackground = DarkInkPrimary,
    surface = DarkSurface,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkSurfaceSubtle,
    onSurfaceVariant = DarkInkSecondary,
    outline = DarkBorder,
)

val LocalDailySignalColors = staticCompositionLocalOf { LightSemanticColors }

object DailySignalTheme {
    val colors: DailySignalColors
        @Composable get() = LocalDailySignalColors.current
}

@Composable
fun DailySignalTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val semanticColors = if (useDark) DarkSemanticColors else LightSemanticColors
    val colorScheme = if (useDark) DarkMaterialScheme else LightMaterialScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDark
                isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalDailySignalColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = DailySignalTypography,
            content = content,
        )
    }
}
