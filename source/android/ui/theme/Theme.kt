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
    secondary = NordicColors.AccentSecondary,
    onSecondary = Color(0xFF011C40),
    tertiary = Color(0xFF5CE0B8),
    background = Color(0xFF011C40),
    onBackground = Color(0xFFF0F9FC),
    surface = Color(0xFF023859),
    onSurface = Color(0xFFF0F9FC),
    surfaceVariant = Color(0xFF0A486E),
    onSurfaceVariant = Color(0xFF9AC6D4),
    outline = Color(0xFFA7EBF2).copy(alpha = 0.12f)
)

private val LightColorScheme = lightColorScheme(
    primary = NordicColors.AccentPrimary,
    onPrimary = NordicColors.OnAccentPrimary,
    secondary = NordicColors.AccentSecondary,
    onSecondary = Color(0xFF011C40),
    tertiary = Color(0xFF059669),
    background = Color(0xFFEEF7FA),
    onBackground = Color(0xFF011C40),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF011C40),
    surfaceVariant = Color(0xFFF0F9FC),
    onSurfaceVariant = Color(0xFF2B5B73),
    outline = Color(0xFF54ACBF).copy(alpha = 0.30f)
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
