package com.blocker.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object BlockerThemeState {
    var isDark by mutableStateOf(true)
}

object NordicColors {
    // Strict Luna Palette (Dark & Light Clay):
    // #011C40 (Midnight Navy), #023859 / #042E4D (Deep Ocean), #26658C (Steel Blue), #54ACBF (Teal), #A7EBF2 (Ice Cyan)
    val CanvasBg: Color get() = if (BlockerThemeState.isDark) Color(0xFF011C40) else Color(0xFFE4F2F6)
    val CanvasBgEnd: Color get() = if (BlockerThemeState.isDark) Color(0xFF02264A) else Color(0xFFE4F2F6)
    val CardSurface: Color get() = if (BlockerThemeState.isDark) Color(0xFF042E4D) else Color(0xFFF4FBFD)
    val CardSurfaceHero: Color get() = if (BlockerThemeState.isDark) Color(0xFF063A5E) else Color(0xFFF4FBFD)
    val CardSurfaceBottom: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFEAF6FA)
    val CardSurfaceSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFD4EBF2)
    val HairlineBorder: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2).copy(alpha = 0.12f) else Color(0xFF023859).copy(alpha = 0.12f)
    val ActiveBorder: Color get() = Color(0xFF54ACBF).copy(alpha = 0.42f)
    val InsetBorder: Color = Color.Transparent
    val TopEdgeHighlight: Color get() = if (BlockerThemeState.isDark) Color(0xFFA7EBF2).copy(alpha = 0.12f) else Color.White
    val AccentPrimary: Color get() = if (BlockerThemeState.isDark) Color(0xFF26658C) else Color(0xFF1B5478)
    val AccentSecondary = Color(0xFF54ACBF)
    val AccentDeep: Color get() = if (BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF26658C)
    val AccentLight = Color(0xFFA7EBF2)
    val OnAccentPrimary = Color(0xFFFFFFFF)
    val TextPrimary: Color get() = if (BlockerThemeState.isDark) Color(0xFFF0F9FC) else Color(0xFF011C40)
    val TextBody: Color get() = if (BlockerThemeState.isDark) Color(0xFFCFE7EE) else Color(0xFF244B61)
    val TextSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF8DB8CC) else Color(0xFF244B61)
    val TextMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF7BA8BC) else Color(0xFF3F6A7E)
    val TrackMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF02233E) else Color(0xFFD4EBF2)
    val AlertDanger: Color get() = if (BlockerThemeState.isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
    val AlertMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFFEF4444) else Color(0xFFDC2626)
    val SuccessMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF10B981) else Color(0xFF059669)
    val WarningStatus: Color get() = if (BlockerThemeState.isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val BlackoutShield = Color(0xFF011C40)
}
