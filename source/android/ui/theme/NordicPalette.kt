package com.blocker.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object BlockerThemeState {
    var isDark by mutableStateOf(true)
}

object NordicColors {
    // LUNA Dark & Light Clay Palette:
    // #A7EBF2 (Ice Cyan), #54ACBF (Teal), #26658C (Steel Blue), #023859 (Deep Ocean), #011C40 (Midnight Navy)
    val CanvasBg: Color get() = if (BlockerThemeState.isDark) Color(0xFF011C40) else Color(0xFFEEF7FA)
    val CardSurface: Color get() = if (BlockerThemeState.isDark) Color(0xFF023859) else Color(0xFFFFFFFF)
    val CardSurfaceHero: Color get() = if (BlockerThemeState.isDark) Color(0xFF0A486E) else Color(0xFFF0F9FC)
    val CardSurfaceBottom: Color get() = if (BlockerThemeState.isDark) Color(0xFF022644) else Color(0xFFE6F3F8)
    val CardSurfaceSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF012240) else Color(0xFFDFF0F5)
    val HairlineBorder: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2).copy(alpha = 0.10f) else Color(0xFF54ACBF).copy(alpha = 0.24f)
    val ActiveBorder: Color get() = Color(0xFF54ACBF).copy(alpha = 0.38f)
    val InsetBorder: Color = Color.Transparent
    val TopEdgeHighlight: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2).copy(alpha = 0.12f) else Color.White.copy(alpha = 0.92f)
    val AccentPrimary = Color(0xFF26658C)
    val AccentSecondary = Color(0xFF54ACBF)
    val AccentDeep = Color(0xFF0E4569)
    val OnAccentPrimary = Color(0xFFFFFFFF)
    val TextPrimary: Color get() = if (BlockerThemeState.isDark) Color(0xFFF0F9FC) else Color(0xFF011C40)
    val TextSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF9AC6D4) else Color(0xFF2B5B73)
    val TextMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF608EA0) else Color(0xFF5D8699)
    val TrackMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF0B3F61) else Color(0xFFD2E7EE)
    val AlertDanger = Color(0xFFF43F5E)
    val AlertMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFFFF708D) else Color(0xFFE11D48)
    val SuccessMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF5CE0B8) else Color(0xFF059669)
    val BlackoutShield = Color(0xFF011C40)
}
