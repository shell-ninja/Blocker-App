package com.blocker.ui.theme

import androidx.compose.ui.graphics.Color

object NordicColors {
    val CanvasBg = Color(0xFF0D0C15)                     // Warm Deep Obsidian canvas
    val CardSurface = Color(0xFF1D1B2B)                  // Matte-satin dark violet-slate clay
    val CardSurfaceHero = Color(0xFF242038)              // Elevated royal-violet hero clay tint
    val CardSurfaceBottom = Color(0xFF191726)            // Subtle ~5% darker tonal bottom-right clay
    val CardSurfaceSecondary = Color(0xFF13121E)         // Recessed / debossed dark clay well
    val HairlineBorder = Color.White.copy(alpha = 0.05f) // Ultra-soft legacy fallback only
    val ActiveBorder = Color(0xFF8F6BFF).copy(alpha = 0.25f)
    val InsetBorder = Color.Transparent
    val TopEdgeHighlight = Color(0xFFB8A9FF).copy(alpha = 0.14f)
    val AccentPrimary = Color(0xFF7C53FA)                // Matte-satin Royal Purple Clay
    val AccentSecondary = Color(0xFF8F6BFF)              // Soft Lavender-Purple top tone
    val AccentDeep = Color(0xFF6339E3)                   // Deep Royal Violet bottom tone
    val OnAccentPrimary = Color(0xFFFFFFFF)              // Crisp White text/icons on accent
    val TextPrimary = Color(0xFFF5F3FF)                  // Crisp Off-White headline/title text
    val TextSecondary = Color.White.copy(alpha = 0.68f)  // Readable matte body copy
    val TextMuted = Color.White.copy(alpha = 0.48f)      // Uppercase micro-headers & captions
    val TrackMuted = Color(0xFF232036)                   // Muted bar / dot track
    val AlertDanger = Color(0xFFF43F5E)                  // Crimson-Rose danger
    val AlertMuted = Color(0xFFFF708D)                   // Soft coral-crimson pill text
    val SuccessMuted = Color(0xFF5CE0B8)                 // Soft emerald-mint pill text
    val BlackoutShield = Color(0xFF0D0C15)               // Instant Blackout Shield
}
