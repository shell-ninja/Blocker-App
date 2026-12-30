package com.blocker.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.R
import com.blocker.BlockerStore
import com.blocker.ui.theme.NordicColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Reusable press-scale tactile click modifier using InteractionSource + spring physics.
 * Scales elements to 0.96f when pressed and springs back to 1.0f on release.
 */
fun Modifier.pressScaleClickable(
    enabled: Boolean = true,
    haptic: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.97f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "press_scale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (haptic) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            }
        )
}

/**
 * Breathing / pulsing purple aura halo ring behind active protection shield.
 * Scales from 1.0f to 1.18f with alpha fading 0.55f -> 0.0f over 2000ms.
 */
@Composable
fun PulsingHaloShield(
    isActive: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (!isActive) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            listOf(
                                Color(0xFF64748B).copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        ),
                        shape = RoundedCornerShape(16.dp)
                    )
            )
            content()
        }
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "halo_transition")
    val scale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_scale"
    )
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_alpha"
    )

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        // Subtle radial amethyst glow behind active shield
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFF54ACBF).copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    ),
                    shape = RoundedCornerShape(16.dp)
                )
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .background(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFF54ACBF).copy(alpha = (alpha * 0.35f).coerceIn(0f, 1f)),
                            Color.Transparent
                        )
                    ),
                    shape = RoundedCornerShape(20.dp)
                )
        )
        content()
    }
}

/**
 * Animated rolling numbers for countdown timer digits & counters.
 * Digits smoothly roll and fade vertically on change.
 */
@Composable
fun RollingCounterText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = TextStyle(
        color = NordicColors.TextPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum"
    )
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { idx, char ->
            AnimatedContent(
                targetState = char,
                transitionSpec = {
                    (slideInVertically { it } + fadeIn()).togetherWith(slideOutVertically { -it } + fadeOut())
                },
                label = "digit_$idx"
            ) { targetChar ->
                Text(
                    text = targetChar.toString(),
                    style = style
                )
            }
        }
    }
}

enum class CardTone {
    DEFAULT, OK, ACCENT, DANGER, WARN
}

enum class BadgeTone {
    OK, WARN, DANGER, ACCENT, IDLE
}

enum class BtnKind {
    PRIMARY, SECONDARY, GHOST, DANGER
}

/**
 * Flagship Dark Nordic Bento Card Surface.
 * Elevated Nordic Slate (0xFF1C1F2B), 20.dp corner radius, 1.dp structural border (0xFF2A2E3D),
 * and subtle 1.dp top rim highlight (0xFF3A4054).
 */
@Composable
fun GlowCard(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tone: CardTone = CardTone.DEFAULT,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val clayTone = when (tone) {
        CardTone.DANGER -> ClayTone.DANGER
        CardTone.WARN -> ClayTone.WARN
        CardTone.OK -> ClayTone.SUCCESS
        CardTone.ACCENT -> ClayTone.ACCENT
        CardTone.DEFAULT -> ClayTone.DARK
    }
    ClayCard(
        modifier = modifier,
        cornerRadius = 22.dp,
        bevelHeight = 3.5.dp,
        tone = clayTone,
        active = active || tone == CardTone.ACCENT,
        onClick = onClick,
        contentPadding = PaddingValues(18.dp),
        content = content
    )
}

/**
 * Flagship Clay Status Pill Badge.
 */
@Composable
fun StatusPillBadge(
    label: String,
    modifier: Modifier = Modifier,
    tone: BadgeTone = BadgeTone.OK,
    icon: ImageVector? = null,
    breathing: Boolean = false,
    small: Boolean = false
) {
    val infiniteTransition = rememberInfiniteTransition(label = "badge_pulse")
    val alphaAnim by if (breathing) {
        infiniteTransition.animateFloat(
            initialValue = 1f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(
                animation = tween(1200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_alpha"
        )
    } else {
        remember { mutableStateOf(1f) }
    }

    val clayTone = when (tone) {
        BadgeTone.OK, BadgeTone.ACCENT -> ClayPillTone.ACCENT
        BadgeTone.WARN -> ClayPillTone.AMBER
        BadgeTone.DANGER -> ClayPillTone.CRIMSON
        BadgeTone.IDLE -> ClayPillTone.NEUTRAL
    }
    ClayPill(
        label = label,
        modifier = modifier.alpha(alphaAnim),
        tone = clayTone,
        icon = icon,
        dotColor = if (icon == null) Color.White else null,
        dotAlpha = if (icon == null) alphaAnim else 1f,
        small = small
    )
}

/**
 * Flagship Bento Stat Card with 3D Clay container & icon badge.
 */
@Composable
fun BentoStatCard(
    value: Int,
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    ClayCard(
        modifier = modifier.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        cornerRadius = 22.dp,
        bevelHeight = 3.5.dp,
        tone = ClayTone.DARK,
        onClick = onClick,
        contentPadding = PaddingValues(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            RollingCounterText(
                text = "$value",
                style = TextStyle(
                    color = NordicColors.TextPrimary,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Normal,
                    fontFeatureSettings = "tnum"
                )
            )

            ClayIconTile(size = 44.dp, cornerRadius = 15.dp) {
                ClayVectorIcon(
                    imageVector = icon,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = label,
            color = NordicColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal
        )
    }
}

/**
 * Flagship 3D Clay Button wrapper preserving BtnKind API.
 */
@Composable
fun Btn(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    kind: BtnKind = BtnKind.PRIMARY,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    when (kind) {
        BtnKind.PRIMARY -> ClayPrimaryButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            icon = icon,
            destructive = false,
            enabled = enabled,
            compact = compact,
            shape = RoundedCornerShape(50)
        )
        BtnKind.DANGER -> ClayPrimaryButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            icon = icon,
            destructive = true,
            enabled = enabled,
            compact = compact,
            shape = RoundedCornerShape(50)
        )
        BtnKind.SECONDARY -> ClaySecondaryButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            icon = icon,
            enabled = enabled,
            compact = compact,
            ghost = false,
            shape = RoundedCornerShape(50)
        )
        BtnKind.GHOST -> ClaySecondaryButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            icon = icon,
            enabled = enabled,
            compact = compact,
            ghost = true,
            shape = RoundedCornerShape(50)
        )
    }
}

/**
 * CyberSwitch mapped directly to flagship NordicSwitch.
 */
@Composable
fun CyberSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    NordicSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled
    )
}

/**
 * Countdown delay lock bar with live ticker and NordicLinearBar.
 */
@Composable
fun LockBar(
    pendingUntil: Long,
    guardOpenUntil: Long = 0L,
    nowMillis: Long = 0L,
    onConfirm: () -> Unit = {},
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (pendingUntil <= 0L && guardOpenUntil <= 0L) return

    val context = androidx.compose.ui.platform.LocalContext.current
    val initialPendingRemMs = remember(pendingUntil) {
        if (com.blocker.MonotonicClockGuard.hasTimer(context, "pending_protection")) {
            com.blocker.MonotonicClockGuard.getRemainingMs(context, "pending_protection")
        } else {
            (pendingUntil - System.currentTimeMillis()).coerceAtLeast(0L)
        }
    }
    val initialGuardRemMs = remember(guardOpenUntil) {
        if (com.blocker.MonotonicClockGuard.hasTimer(context, "open_protection")) {
            com.blocker.MonotonicClockGuard.getRemainingMs(context, "open_protection")
        } else {
            (guardOpenUntil - System.currentTimeMillis()).coerceAtLeast(0L)
        }
    }
    val anchorElapsedMs = remember(pendingUntil, guardOpenUntil) { android.os.SystemClock.elapsedRealtime() }
    var elapsedNowMs by remember(pendingUntil, guardOpenUntil) { mutableStateOf(anchorElapsedMs) }
    var autoTimeDisabled by remember { mutableStateOf(com.blocker.MonotonicClockGuard.isAutoTimeDisabled(context)) }

    LaunchedEffect(pendingUntil, guardOpenUntil) {
        while (isActive) {
            elapsedNowMs = android.os.SystemClock.elapsedRealtime()
            autoTimeDisabled = com.blocker.MonotonicClockGuard.isAutoTimeDisabled(context)
            delay(500L)
        }
    }

    val deltaSinceAnchor = (elapsedNowMs - anchorElapsedMs).coerceAtLeast(0L)
    val liveGuardRemMs = if (com.blocker.MonotonicClockGuard.hasTimer(context, "open_protection")) {
        com.blocker.MonotonicClockGuard.getRemainingMs(context, "open_protection")
    } else if (guardOpenUntil > 0L) {
        (initialGuardRemMs - deltaSinceAnchor).coerceAtLeast(0L)
    } else 0L

    val livePendingRemMs = if (com.blocker.MonotonicClockGuard.hasTimer(context, "pending_protection")) {
        com.blocker.MonotonicClockGuard.getRemainingMs(context, "pending_protection")
    } else if (pendingUntil > 0L) {
        (initialPendingRemMs - deltaSinceAnchor).coerceAtLeast(0L)
    } else 0L

    val isGuardOpen = guardOpenUntil > 0L && liveGuardRemMs > 0L
    val isPendingReady = pendingUntil > 0L && livePendingRemMs <= 0L
    val isReady = isGuardOpen || isPendingReady

    val shape = RoundedCornerShape(18.dp)

    if (isReady) {
        val guardRemainingMs = liveGuardRemMs
        val guardMins = (guardRemainingMs / 1000L) / 60L
        val guardSecs = (guardRemainingMs / 1000L) % 60L
        val windowText = if (guardRemainingMs > 0L) {
            String.format("%02dm %02ds remaining to confirm", guardMins, guardSecs)
        } else {
            "Ready to turn off"
        }

        ClayCard(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            cornerRadius = 26.dp,
            tone = ClayTone.SUCCESS,
            active = true,
            contentPadding = PaddingValues(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClayIconTile(
                    size = 46.dp,
                    cornerRadius = 16.dp,
                    accentTint = NordicColors.SuccessMuted
                ) {
                    ClayVectorIcon(
                        imageVector = CyberIcons.Check,
                        topColor = ClayColors.EmeraldText,
                        bottomColor = Color(0xFF10B981),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Timer Complete",
                        color = NordicColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = windowText,
                        color = NordicColors.SuccessMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "The waiting period has finished. Confirm below to turn off protection, or cancel to keep your fortress locked.",
                color = NordicColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Btn(
                    label = "Keep Active",
                    onClick = onCancel,
                    kind = BtnKind.GHOST,
                    modifier = Modifier.weight(1f)
                )
                Btn(
                    label = "Confirm & Turn Off",
                    onClick = onConfirm,
                    kind = BtnKind.DANGER,
                    modifier = Modifier.weight(1.3f)
                )
            }
        }
    } else {
        val remainingMs = livePendingRemMs
        val remainingSec = remainingMs / 1000L
        val hours = remainingSec / 3600L
        val minutes = (remainingSec % 3600L) / 60L
        val seconds = remainingSec % 60L

        val timeStr = if (hours > 0) {
            String.format("%02dh %02dm %02ds", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }

        val totalSpan = if (BlockerStore.isTimerDebug()) BlockerStore.resolveUnlockDelayDurationMs().toFloat() else 86_400_000f
        val progress = (1f - (remainingMs.toFloat() / totalSpan)).coerceIn(0f, 1f)

        ClayCard(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            cornerRadius = 26.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClayIconTile(size = 46.dp, cornerRadius = 16.dp) {
                    ClayVectorIcon(
                        imageVector = CyberIcons.Lock,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Protection Delay Active",
                        color = NordicColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RollingCounterText(
                            text = timeStr,
                            style = TextStyle(
                                color = NordicColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "remaining",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = NordicColors.AlertMuted)
                ) {
                    Text(text = "Cancel", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Signature Nordic Linear Bar
            NordicLinearBar(progress = progress)

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Strict waiting period active. Protection remains fully engaged until countdown completes and you confirm.",
                color = NordicColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            if (autoTimeDisabled) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Clock tamper protection active — monotonic timer running",
                    color = NordicColors.AlertMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Top App Header matching the Obsidian & Royal Purple Blocker design.
 */
@Composable
fun TopHeader(
    isLive: Boolean,
    modifier: Modifier = Modifier
) {
    BrandTopBar(
        isProtected = isLive,
        modifier = modifier
    )
}

/**
 * Section Header Title.
 */
@Composable
fun SectionHeader(
    title: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    kicker: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (!kicker.isNullOrEmpty()) {
            Text(
                text = kicker.uppercase(),
                color = NordicColors.TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                ClayIconTile(size = 44.dp, cornerRadius = 15.dp) {
                    ClayVectorIcon(
                        imageVector = icon,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
            }
            Text(
                text = title,
                color = NordicColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.5).sp
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(modifier = Modifier.width(8.dp))
                InfoTooltipIcon(text = subtitle)
            }
        }
    }
}

/**
 * Isolated leaf card for Prevent Power Off with local ticking cooldown.
 * Eliminates screen-wide 1-second recomposition while cooldown is running or idle.
 */
@Composable
fun PreventPowerOffCard(
    preventPowerOff: Boolean,
    powerShieldCooldownUntil: Long,
    onCheckedChange: (Boolean) -> Unit,
    onCancelCooldown: () -> Unit,
    modifier: Modifier = Modifier
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val hasPowerCooldown = powerShieldCooldownUntil > 0L

    LaunchedEffect(powerShieldCooldownUntil) {
        while (isActive && powerShieldCooldownUntil > System.currentTimeMillis()) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
        nowMs = System.currentTimeMillis()
    }

    val powerCooldownRem = (powerShieldCooldownUntil - nowMs).coerceAtLeast(0L)
    val isCooldownFinished = hasPowerCooldown && powerCooldownRem <= 0L

    NordicMicroGridCard(modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    ClayIconTile(
                        size = 46.dp,
                        cornerRadius = 16.dp,
                        accentTint = if (hasPowerCooldown) NordicColors.AlertMuted else NordicColors.AccentPrimary
                    ) {
                        ClayVectorIcon(
                            imageVector = CyberIcons.Power,
                            topColor = if (hasPowerCooldown) Color(0xFFFCA5A5) else if (com.blocker.ui.theme.BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color(0xFF26658C),
                            bottomColor = if (hasPowerCooldown) ClayColors.CrimsonText else if (com.blocker.ui.theme.BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF023859),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Prevent Power Off",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (hasPowerCooldown && !isCooldownFinished) {
                                val totalSec = (powerCooldownRem / 1000).coerceAtLeast(0)
                                val h = totalSec / 3600
                                val m = (totalSec % 3600) / 60
                                val s = totalSec % 60
                                val timeStr = String.format("%02d:%02d:%02d", h, m, s)
                                "Cooldown: $timeStr before unlock"
                            } else if (isCooldownFinished) {
                                "Cooldown complete — Tap toggle to turn off"
                            } else {
                                "Blocks power menu tampering while protected"
                            },
                            color = if (hasPowerCooldown) NordicColors.AlertMuted else NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                NordicSwitch(
                    checked = preventPowerOff,
                    onCheckedChange = onCheckedChange
                )
            }

            if (hasPowerCooldown && !isCooldownFinished) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Btn(
                        label = "Cancel Cooldown",
                        icon = CyberIcons.Close,
                        onClick = onCancelCooldown,
                        kind = BtnKind.GHOST
                    )
                }
            }
        }
    }
}
