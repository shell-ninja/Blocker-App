package com.blocker.ui.theme

import androidx.compose.ui.graphics.Color

object NordicColors {
    val CanvasBg = Color(0xFF08080C)                     // Deep OLED obsidian canvas
    val CardSurface = Color(0xFF12121A)                  // Primary card base surface
    val CardSurfaceHero = Color(0xFF151520)              // Top vertical gradient / hero surface
    val CardSurfaceBottom = Color(0xFF101017)            // Bottom vertical gradient surface
    val CardSurfaceSecondary = Color(0xFF1A1A26)         // Inset / pill / secondary button surface
    val HairlineBorder = Color.White.copy(alpha = 0.07f) // 1.dp subtle crisp hairline border
    val ActiveBorder = Color(0xFF8B5CF6).copy(alpha = 0.42f) // Active / selected soft violet border
    val InsetBorder = Color.White.copy(alpha = 0.05f)    // Inset / pill surface border
    val TopEdgeHighlight = Color.White.copy(alpha = 0.09f) // Subtle top rim highlight
    val AccentPrimary = Color(0xFF8B5CF6)                // Vibrant Royal Purple
    val AccentSecondary = Color(0xFFA78BFA)              // Soft Lavender-Purple
    val AccentDeep = Color(0xFF6D28D9)                   // Deep Royal Violet
    val OnAccentPrimary = Color(0xFFFFFFFF)              // Crisp White text/icons on accent
    val TextPrimary = Color(0xFFF5F3FF)                  // Crisp Off-White headline/title text
    val TextSecondary = Color.White.copy(alpha = 0.66f)  // Softer readable body copy
    val TextMuted = Color.White.copy(alpha = 0.48f)      // Uppercase micro-headers & captions
    val TrackMuted = Color(0xFF232234)                   // Switch / bar muted track
    val AlertDanger = Color(0xFFF43F5E)                  // Rose / Crimson danger
    val AlertMuted = Color(0xFFF43F5E)                   // Rose / Crimson alerts
    val SuccessMuted = Color(0xFF10B981)                 // Emerald Green
    val BlackoutShield = Color(0xFF08080C)               // Instant Blackout Shield
}
