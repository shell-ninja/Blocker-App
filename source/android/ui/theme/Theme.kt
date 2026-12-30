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
    primary = Color(0xFF26658C),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF54ACBF),
    onSecondary = Color(0xFF011C40),
    tertiary = Color(0xFF10B981),
    background = Color(0xFF011C40),
    onBackground = Color(0xFFF0F9FC),
    surface = Color(0xFF042E4D),
    onSurface = Color(0xFFF0F9FC),
    surfaceVariant = Color(0xFF02233E),
    onSurfaceVariant = Color(0xFF8DB8CC),
    outline = Color(0xFFA7EBF2).copy(alpha = 0.12f)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF1B5478),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF26658C),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF059669),
    background = Color(0xFFE4F2F6),
    onBackground = Color(0xFF011C40),
    surface = Color(0xFFF4FBFD),
    onSurface = Color(0xFF011C40),
    surfaceVariant = Color(0xFFD4EBF2),
    onSurfaceVariant = Color(0xFF3F6A7E),
    outline = Color(0xFF023859).copy(alpha = 0.16f)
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
            val activity = view.context as? Activity
            val window = activity?.window
            if (activity != null && !activity.isFinishing && !activity.isDestroyed && window != null) {
                runCatching {
                    window.statusBarColor = Color.Transparent.toArgb()
                    window.navigationBarColor = Color.Transparent.toArgb()
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = BlockerTypography,
        content = content
    )
}
