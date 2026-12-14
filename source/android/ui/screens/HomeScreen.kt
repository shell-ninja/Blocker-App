package com.blocker.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import com.blocker.R
import com.blocker.data.BlockerRepository
import com.blocker.engine.tamper.AccessibilityPauseState
import com.blocker.ui.components.*
import com.blocker.ui.theme.NordicColors

@Composable
fun HomeScreen(
    repo: BlockerRepository,
    onNavigateToFocus: () -> Unit = {},
    onNavigateToProtectionBriefing: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pauseState by AccessibilityPauseState.stateFlow.collectAsState()
    LaunchedEffect(Unit) { AccessibilityPauseState.load(context) }
    val protection by repo.protectionState.collectAsState()
    val perms by repo.permissionsState.collectAsState()
    val stats by repo.statsState.collectAsState()
    val focus by repo.focusState.collectAsState()
    val study by repo.studyState.collectAsState()
    val distraction by repo.distractionShield.collectAsState()
    val apps by repo.installedApps.collectAsState()
    val domains by repo.blockedDomains.collectAsState()
    val keywords by repo.blockedKeywords.collectAsState()
    val builtinCounts by repo.builtinBlocklistCounts.collectAsState()
    val scrollState = rememberScrollState()

    val isHealthy = perms.allGranted

    val todayBlocks = remember(stats) {
        stats.dailyHistory.firstOrNull { it.isToday }?.count
            ?: (stats.appBlockCount + stats.nsfwCount + stats.reelsCount)
    }

    val activeModeName = when {
        focus.active -> "Focus"
        study.active -> "Study"
        else -> "Standard"
    }

    val totalRulesCount = remember(apps, domains, keywords, builtinCounts, distraction) {
        val blockedAppsCount = apps.count { it.isBlocked }
        var shieldCount = 0
        if (distraction.blockFbReels) shieldCount++
        if (distraction.blockInstaReels) shieldCount++
        if (distraction.blockYtShorts) shieldCount++
        if (distraction.enforceSafeSearchGuard) shieldCount++
        builtinCounts.first + builtinCounts.second + blockedAppsCount + domains.size + keywords.size + shieldCount
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        // Delay timer / confirmation banner
        if (protection.pendingUntil > 0L || protection.guardOpenUntil > 0L) {
            LockBar(
                pendingUntil = protection.pendingUntil,
                guardOpenUntil = protection.guardOpenUntil,
                onConfirm = { repo.confirmProtectionOff() },
                onCancel = { repo.cancelProtectionRequest() },
                modifier = Modifier.padding(bottom = 14.dp)
            )
        }

        // One-Tap Device Admin Recovery Alert (Protection active & Admin disabled in both Release & Debug)
        if (protection.isActive && !perms.deviceAdmin) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "home") },
                color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = CyberIcons.Warning,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Device Admin Inactive — Tap to Re-enable",
                        color = Color(0xFFFDE68A),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = CyberIcons.ChevronRight,
                        contentDescription = null,
                        tint = Color(0xFFFBBF24),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Lightweight Penalty Status Pill when Stage 4 Lockout, Total Focus, or Settings Lock is active (no cancel/bypass button)
        var settingsLockRemMs by remember { mutableLongStateOf(0L) }
        var phoneLockRemMs by remember { mutableLongStateOf(0L) }
        var penaltyFocusRemMs by remember { mutableLongStateOf(0L) }
        LaunchedEffect(protection.isActive) {
            while (true) {
                val nowEl = android.os.SystemClock.elapsedRealtime()
                settingsLockRemMs = com.blocker.AccessibilityPenaltyController.getSettingsLockRemainingMs(context, nowEl)
                phoneLockRemMs = com.blocker.AccessibilityPenaltyController.getPhoneLockRemainingMs(context, nowEl)
                penaltyFocusRemMs = com.blocker.AccessibilityPenaltyController.getPenaltyFocusRemainingMs(context, nowEl)
                if (settingsLockRemMs <= 0L && phoneLockRemMs <= 0L && penaltyFocusRemMs <= 0L) {
                    kotlinx.coroutines.delay(3000L)
                } else {
                    kotlinx.coroutines.delay(1000L)
                }
            }
        }
        if (phoneLockRemMs > 0L || penaltyFocusRemMs > 0L || settingsLockRemMs > 0L) {
            val statusText = when {
                phoneLockRemMs > 0L -> {
                    val compact = com.blocker.AccessibilityPenaltyController.formatRemainingMinutesCompact(phoneLockRemMs)
                    "Stage 4 Phone Lockout Active: $compact left"
                }
                penaltyFocusRemMs > 0L -> {
                    val compact = com.blocker.AccessibilityPenaltyController.formatRemainingMinutesCompact(penaltyFocusRemMs)
                    "Stage 4 Total Focus Active: $compact left (All apps & system apps blocked)"
                }
                else -> {
                    val compact = com.blocker.AccessibilityPenaltyController.formatRemainingMinutesCompact(settingsLockRemMs)
                    "Settings Lock Active: $compact left"
                }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                color = Color(0xFF1A0F36),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Color(0x668B5CF6))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_lock_cyber),
                        contentDescription = null,
                        tint = Color(0xFFC4B5FD),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = statusText,
                        color = Color(0xFFEDE9FE),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        val haptics = LocalHapticFeedback.current

        // Compact Protection Mode Off status card — opens dedicated full-screen briefing page
        if (!protection.isActive) {
            ProtectionOffStatusCard(
                onReviewAndActivate = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onNavigateToProtectionBriefing()
                },
                modifier = Modifier.padding(bottom = 14.dp)
            )
        }

        // 1. Primary Hero 3D Master Protection Card
        Hero3DCard(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                ) {
                    PulsingHaloShield(isActive = protection.isActive) {
                        ClayIconTile(
                            size = 50.dp,
                            cornerRadius = 16.dp,
                            accentTint = if (protection.isActive) NordicColors.AccentPrimary else ClayColors.NeutralChipBody
                        ) {
                            ClayVectorIcon(
                                imageVector = if (protection.isActive) CyberIcons.Check else CyberIcons.Shield,
                                topColor = if (protection.isActive) Color(0xFFC4B5FD) else Color(0xFFD6CFF2),
                                bottomColor = if (protection.isActive) ClayColors.PrimaryMid else Color(0xFF7B73A8),
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column {
                        val isDeviceOwner = remember { com.blocker.DeviceOwnerController.isDeviceOwner(context) }
                        var remainingPauseMs by remember {
                            mutableLongStateOf(com.blocker.engine.tamper.AccessibilityPauseState.getRemainingPauseMs(context))
                        }
                        LaunchedEffect(pauseState.pauseUntilEpochMs) {
                            remainingPauseMs = com.blocker.engine.tamper.AccessibilityPauseState.getRemainingPauseMs(context)
                            while (remainingPauseMs > 0L) {
                                kotlinx.coroutines.delay(1000L)
                                remainingPauseMs = com.blocker.engine.tamper.AccessibilityPauseState.getRemainingPauseMs(context)
                            }
                        }
                        val isFilteringPaused = remainingPauseMs > 0L
                        val pauseSec = (remainingPauseMs.coerceAtLeast(0L) / 1000L)
                        val pauseFmt = String.format(java.util.Locale.US, "%02d:%02d", pauseSec / 60L, pauseSec % 60L)
                        val statusLabel = when {
                            isFilteringPaused && protection.isActive -> "FILTERING PAUSED • $pauseFmt"
                            isDeviceOwner && protection.isActive -> "KERNEL LOCK • ACTIVE"
                            protection.isActive -> "MAXIMUM PROTECTION • ACTIVE"
                            else -> "PROTECTION INACTIVE"
                        }
                        AnimatedContent(
                            targetState = statusLabel,
                            label = "hero_status_pill"
                        ) { labelText ->
                            ClayPill(
                                label = labelText,
                                tone = when {
                                    isFilteringPaused && protection.isActive -> ClayPillTone.AMBER
                                    protection.isActive -> ClayPillTone.EMERALD
                                    else -> ClayPillTone.CRIMSON
                                },
                                small = true
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = when {
                                isFilteringPaused && protection.isActive -> "Filtering Paused (10m)"
                                protection.isActive -> "Maximum Protection"
                                else -> "Ready to Protect"
                            },
                            color = NordicColors.TextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val counts by repo.builtinBlocklistCounts.collectAsState()
                        Text(
                            text = when {
                                isFilteringPaused && protection.isActive -> "Anti-tamper & uninstall protection active"
                                protection.isActive -> "${counts.first} domains • ${counts.second} keywords encrypted"
                                else -> "Confirm the briefing card above to activate"
                            },
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }

                if (protection.isActive) {
                    NordicSwitch(
                        checked = protection.isActive,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            repo.toggleProtection(it)
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Interactive System Health Strip
        val batteryOk = remember { com.blocker.BackgroundSurvivalHelper.isIgnoringBatteryOptimizations(context) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HealthPill(
                label = "Accessibility",
                ok = perms.accessibility,
                onClick = {
                    if (!perms.accessibility) {
                        repo.openPermissionSettings(context, "accessibility", returnRoute = "home")
                    }
                },
                modifier = Modifier.weight(1f)
            )
            HealthPill(
                label = "Admin Lock",
                ok = perms.deviceAdmin,
                onClick = {
                    if (!perms.deviceAdmin) {
                        repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "home")
                    }
                },
                modifier = Modifier.weight(1f)
            )
            HealthPill(
                label = "RAM Guard",
                ok = com.blocker.DeviceOwnerController.isDeviceOwner(context) || batteryOk,
                onClick = {
                    if (!batteryOk) {
                        repo.openPermissionSettings(context, "battery", returnRoute = "home")
                    } else {
                        com.blocker.BackgroundSurvivalHelper.openBackgroundProtection(context, "home")
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 2. 3-Tile 3D Bento Status Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Tile 1: Today's Blocks
            Elevated3DCard(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp)
            ) {
                Text(
                    text = "Today's Blocks",
                    color = NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$todayBlocks",
                    color = NordicColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "intercepted",
                    color = NordicColors.AccentSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Tile 2: Active Mode
            Elevated3DCard(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp)
            ) {
                Text(
                    text = "Active Mode",
                    color = NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = activeModeName,
                    color = NordicColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (focus.active || study.active) "enforced" else "idle",
                    color = if (focus.active || study.active) NordicColors.SuccessMuted else NordicColors.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }

            // Tile 3: Active Rules
            Elevated3DCard(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp)
            ) {
                Text(
                    text = "Active Rules",
                    color = NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$totalRulesCount",
                    color = NordicColors.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "configured",
                    color = NordicColors.AccentSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 3. Matte-Satin 3D Daily Blocked Activity Chart in Recessed ClayWell
        Elevated3DCard(
            shape = RoundedCornerShape(26.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClayIconTile(size = 38.dp, cornerRadius = 13.dp) {
                        ClayVectorIcon(
                            imageVector = CyberIcons.ShieldCheck,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Daily Blocked Activity",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                ClayPill(
                    label = "Last 7 Days",
                    tone = ClayPillTone.ACCENT,
                    small = true
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            ClayWell(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
            ) {
                DailyBlockedActivityGraph(
                    history = stats.dailyHistory
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 4. Quick Distraction Shields Card
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClayIconTile(size = 46.dp, cornerRadius = 16.dp) {
                        ClayVectorIcon(
                            imageVector = CyberIcons.EyeOff,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Quick Distraction Shields",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Instant short-form video & reels blocking",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Row 1: Facebook Reels & Videos
            QuickShieldRow(
                title = "Block Facebook Reels & Videos",
                subtitle = "Blocks Reels, Watch feeds, and playing videos",
                icon = CyberIcons.Movie,
                checked = distraction.blockFacebookReels,
                pendingUnlockUntil = distraction.pendingUnlocks["block_fb_reels"] ?: 0L,
                onCancelUnlock = { repo.cancelDistractionUnlock("block_fb_reels") },
                onCheckedChange = { repo.toggleDistraction("block_fb_reels", it) }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))

            // Row 2: Instagram Reels
            QuickShieldRow(
                title = "Block Instagram Reels",
                subtitle = "Blocks the Reels tab and full-screen Reels feed",
                icon = CyberIcons.Movie,
                checked = distraction.blockInstaReels,
                pendingUnlockUntil = distraction.pendingUnlocks["block_insta_reels"] ?: 0L,
                onCancelUnlock = { repo.cancelDistractionUnlock("block_insta_reels") },
                onCheckedChange = { repo.toggleDistraction("block_insta_reels", it) }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))

            // Row 3: Instagram Explore
            QuickShieldRow(
                title = "Block Instagram Explore",
                subtitle = "Blocks the Explore discovery grid and media feed",
                icon = CyberIcons.Search,
                checked = distraction.blockInstaSearch,
                pendingUnlockUntil = distraction.pendingUnlocks["block_insta_search"] ?: 0L,
                onCancelUnlock = { repo.cancelDistractionUnlock("block_insta_search") },
                onCheckedChange = { repo.toggleDistraction("block_insta_search", it) }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 10.dp))

            // Row 4: YouTube Shorts
            QuickShieldRow(
                title = "Block YouTube Shorts",
                subtitle = "Blocks Shorts player and shorts feed",
                icon = CyberIcons.Movie,
                checked = distraction.blockYtShorts,
                pendingUnlockUntil = distraction.pendingUnlocks["block_yt_shorts"] ?: 0L,
                onCancelUnlock = { repo.cancelDistractionUnlock("block_yt_shorts") },
                onCheckedChange = { repo.toggleDistraction("block_yt_shorts", it) }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // System Health Card
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = CyberIcons.Shield,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "System Health",
                        color = NordicColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StatusPillBadge(
                    label = if (isHealthy) "Healthy" else "Attention",
                    tone = if (isHealthy) BadgeTone.OK else BadgeTone.WARN,
                    small = true
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            val healthItems = listOf(
                Triple("Device admin (uninstall guard)", perms.deviceAdmin, "deviceAdmin"),
                Triple("Usage access", perms.usageAccess, "usageAccess"),
                Triple("Display over other apps", perms.overlay, "overlay"),
                Triple("Accessibility service", perms.accessibility, "accessibility"),
                Triple("Do Not Disturb access", perms.dndAccess, "dnd"),
                Triple("Notification access", perms.notificationAccess, "notification"),
                Triple("Unrestricted battery", perms.batteryOptimizationsIgnored, "battery")
            )

            healthItems.forEachIndexed { idx, (label, ok, kind) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !ok) { repo.openPermissionSettings(context, kind, returnRoute = "home") }
                        .padding(vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        color = if (ok) NordicColors.TextSecondary else NordicColors.TextPrimary,
                        fontSize = 13.sp
                    )
                    StatusPillBadge(
                        label = if (ok) "On" else "Fix",
                        tone = if (ok) BadgeTone.OK else BadgeTone.DANGER,
                        small = true
                    )
                }
                if (idx < healthItems.size - 1) {
                    SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    if (!pauseState.hasDecidedOptIn) {
        AccentGlassDialog(
            onDismissRequest = { /* Non-dismissible: user must make a one-time choice */ },
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "NEW FEATURE SETUP",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    color = AccentGlassColors.Caption
                )
                Text(
                    text = "10-Minute Filtering Pause",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentGlassColors.Title
                )
                Text(
                    text = "Would you like to enable the 10-minute filtering pause option in Settings for Banking app compatibility? Uninstall & anti-tamper protection remain active during the pause.\n\nThis is a one-time choice: if you keep it hidden, it will not appear in Settings.",
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = AccentGlassColors.Body
                )
                AccentGlassPrimaryButton(
                    text = "Enable 10m Pause Option",
                    onClick = {
                        AccessibilityPauseState.finalizeOptInDecision(context, enabled = true)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                AccentGlassSecondaryButton(
                    text = "Keep Permanently Hidden",
                    onClick = {
                        AccessibilityPauseState.finalizeOptInDecision(context, enabled = false)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun QuickShieldRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean,
    pendingUnlockUntil: Long,
    onCancelUnlock: () -> Unit,
    onCheckedChange: (Boolean) -> Unit
) {
    val isPending = pendingUnlockUntil > 0L
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ClayIconTile(size = 46.dp, cornerRadius = 16.dp) {
                    ClayVectorIcon(
                        imageVector = icon,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = title,
                        color = NordicColors.TextPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        color = NordicColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            NordicSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        }
        if (isPending) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                LiveCountdownBadge(
                    targetEpochMs = pendingUnlockUntil,
                    prefix = "Unlocking in ",
                    tone = BadgeTone.WARN,
                    small = true
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onCancelUnlock,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = CyberIcons.Close,
                        contentDescription = "Cancel",
                        tint = NordicColors.AlertMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DailyBlockedActivityGraph(
    history: List<com.blocker.BlockerStore.DailyBlockPoint>,
    modifier: Modifier = Modifier
) {
    if (history.isEmpty()) return

    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val maxCount = (history.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)

    // Callout pill if selected
    val selectedItem = selectedIndex?.let { history.getOrNull(it) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (selectedItem != null) {
            ClayPill(
                label = "${selectedItem.count} blocks on ${selectedItem.dayLabel} (${selectedItem.dateIso})",
                tone = ClayPillTone.ACCENT,
                small = true
            )
            Spacer(modifier = Modifier.height(8.dp))
        } else {
            Spacer(modifier = Modifier.height(26.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .padding(bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            history.forEachIndexed { index, point ->
                val isSelected = selectedIndex == index
                val isToday = point.isToday
                val barFraction = if (maxCount > 0) {
                    (point.count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f)
                } else {
                    0.08f
                }
                val animBarFraction by animateFloatAsState(
                    targetValue = barFraction,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    label = "bar_anim_$index"
                )
                val barShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                val todayBrush = remember {
                    Brush.linearGradient(listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryMid, ClayColors.PrimaryBottomRight))
                }
                val activeHistBrush = remember {
                    Brush.verticalGradient(listOf(Color(0xFF5D4B9E), Color(0xFF423279)))
                }
                val emptyBrush = remember {
                    Brush.verticalGradient(listOf(Color(0xFF28243E), Color(0xFF201D33)))
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            selectedIndex = if (selectedIndex == index) null else index
                        }
                ) {
                    // Count above bar
                    Text(
                        text = "${point.count}",
                        color = when {
                            isSelected -> NordicColors.TextPrimary
                            isToday -> ClayColors.PrimaryTopLeft
                            point.count > 0 -> NordicColors.TextSecondary
                            else -> NordicColors.TextSecondary.copy(alpha = 0.58f)
                        },
                        fontSize = 10.5.sp,
                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )

                    // Flexible Bar Chamber (guarantees zero overlap/clipping on bottom day labels)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.56f)
                                .fillMaxHeight(animBarFraction)
                                .clip(barShape)
                                .background(
                                    when {
                                        isSelected -> Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD6CFF2)))
                                        isToday -> todayBrush
                                        point.count > 0 -> activeHistBrush
                                        else -> emptyBrush
                                    }
                                )
                                .matteClayCushion(
                                    topAlpha = if (isToday || isSelected) 0.22f else 0.10f,
                                    leftAlpha = 0.08f,
                                    bottomAlpha = 0.36f,
                                    rightAlpha = 0.18f,
                                    topSpreadDp = 6.dp,
                                    bottomSpreadDp = 6.dp
                                )
                        )
                    }

                    Spacer(modifier = Modifier.height(7.dp))

                    // Day label cleanly inside recessed ClayWell with generous bottom room
                    Text(
                        text = if (isToday) "Today" else point.dayLabel,
                        color = if (isToday) ClayColors.PrimaryTopLeft else NordicColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}


@Composable
private fun HealthPill(
    label: String,
    ok: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ClayPill(
        label = label,
        tone = if (ok) ClayPillTone.EMERALD else ClayPillTone.CRIMSON,
        icon = if (ok) CyberIcons.Check else CyberIcons.Shield,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
private fun ProtectionOffStatusCard(
    onReviewAndActivate: () -> Unit,
    modifier: Modifier = Modifier
) {
    ClayCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        tone = ClayTone.HERO,
        active = true,
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ClayIconTile(size = 48.dp, cornerRadius = 16.dp) {
                    ClayVectorIcon(
                        painter = painterResource(id = R.drawable.ic_shield_cyber),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Protection Mode is Off",
                        color = NordicColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Review how protection works to activate it",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            ClayPrimaryButton(
                text = "Review & Activate",
                icon = CyberIcons.ChevronRight,
                onClick = onReviewAndActivate,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
