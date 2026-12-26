package com.blocker.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = NordicColors.AccentPrimary,
    onPrimary = NordicColors.OnAccentPrimary,
    secondary = NordicColors.AccentPrimary,
    onSecondary = NordicColors.OnAccentPrimary,
    tertiary = Color(0xFF5CE0B8),
    background = Color(0xFF0E111A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF171C2B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1D2336),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color.White.copy(alpha = 0.08f)
)

private val LightColorScheme = lightColorScheme(
    primary = NordicColors.AccentPrimary,
    onPrimary = NordicColors.OnAccentPrimary,
    secondary = NordicColors.AccentPrimary,
    onSecondary = NordicColors.OnAccentPrimary,
    tertiary = Color(0xFF059669),
    background = Color(0xFFF4F6FB),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFF8FAFF),
    onSurfaceVariant = Color(0xFF64748B),
    outline = Color(0xFFCBD5E1)
)

@Composable
fun BlockerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    BlockerThemeState.isDark = darkTheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = Color.Transparent.toArgb()
                window.navigationBarColor = Color.Transparent.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = BlockerTypography,
        content = content
    )
}
