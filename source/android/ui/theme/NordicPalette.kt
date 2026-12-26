package com.blocker.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

object BlockerThemeState {
    var isDark by mutableStateOf(true)
}

object NordicColors {
    val CanvasBg: Color get() = if (BlockerThemeState.isDark) Color(0xFF0E111A) else Color(0xFFF4F6FB)
    val CardSurface: Color get() = if (BlockerThemeState.isDark) Color(0xFF171C2B) else Color(0xFFFFFFFF)
    val CardSurfaceHero: Color get() = if (BlockerThemeState.isDark) Color(0xFF1D2336) else Color(0xFFF8FAFF)
    val CardSurfaceBottom: Color get() = if (BlockerThemeState.isDark) Color(0xFF131724) else Color(0xFFF1F5F9)
    val CardSurfaceSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF111521) else Color(0xFFE9EEF7)
    val HairlineBorder: Color get() = if (BlockerThemeState.isDark) Color.White.copy(alpha = 0.08f) else Color(0xFFCBD5E1).copy(alpha = 0.55f)
    val ActiveBorder: Color get() = Color(0xFF8F6BFF).copy(alpha = 0.30f)
    val InsetBorder: Color = Color.Transparent
    val TopEdgeHighlight: Color get() = if (BlockerThemeState.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.92f)
    val AccentPrimary = Color(0xFF7C53FA)
    val AccentSecondary = Color(0xFF8F6BFF)
    val AccentDeep = Color(0xFF6339E3)
    val OnAccentPrimary = Color(0xFFFFFFFF)
    val TextPrimary: Color get() = if (BlockerThemeState.isDark) Color(0xFFF8FAFC) else Color(0xFF111827)
    val TextSecondary: Color get() = if (BlockerThemeState.isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val TextMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF64748B) else Color(0xFF94A3B8)
    val TrackMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF23293D) else Color(0xFFE2E8F0)
    val AlertDanger = Color(0xFFF43F5E)
    val AlertMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFFFF708D) else Color(0xFFE11D48)
    val SuccessMuted: Color get() = if (BlockerThemeState.isDark) Color(0xFF5CE0B8) else Color(0xFF059669)
    val BlackoutShield = Color(0xFF0E111A)
}
