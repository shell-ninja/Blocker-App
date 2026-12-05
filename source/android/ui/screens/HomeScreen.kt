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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.blocker.data.BlockerRepository
import com.blocker.engine.tamper.AccessibilityPauseState
import com.blocker.ui.components.*
import com.blocker.ui.theme.NordicColors

@Composable
fun HomeScreen(
    repo: BlockerRepository,
    onNavigateToFocus: () -> Unit = {},
    onNavigateToDeviceOwnerSetup: () -> Unit = {},
    onNavigateToProtectionFinalConfirm: () -> Unit = {},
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
        if (distraction.blockIncognitoMode) shieldCount++
        if (distraction.enforceSafeSearchGuard) shieldCount++
        builtinCounts.first + builtinCounts.second + blockedAppsCount + domains.size + keywords.size + shieldCount
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 6.dp)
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

        // One-Tap Device Admin Recovery Alert (Release builds when Protection is active & Admin disabled)
        if (!com.blocker.BuildConfig.DEBUG && protection.isActive && !perms.deviceAdmin) {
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

        val haptics = LocalHapticFeedback.current

        // Protection Mode Briefing Card (Shown prominently until user explicitly activates Protection Mode)
        AnimatedVisibility(
            visible = !protection.isActive,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            ProtectionBriefingCard(
                onActivate = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onNavigateToProtectionFinalConfirm()
                },
                onSetupDeviceOwnerFirst = onNavigateToDeviceOwnerSetup,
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
                        RaisedSquirclePedestal(size = 46.dp) {
                            Icon(
                                imageVector = if (protection.isActive) CyberIcons.Check else CyberIcons.Shield,
                                contentDescription = null,
                                tint = if (protection.isActive) NordicColors.AccentPrimary else NordicColors.TextSecondary,
                                modifier = Modifier.size(22.dp)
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
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when {
                                            isFilteringPaused && protection.isActive -> Color(0xFFF59E0B).copy(alpha = 0.2f)
                                            protection.isActive -> NordicColors.AccentPrimary.copy(alpha = 0.2f)
                                            else -> Color(0xFF2A1D42)
                                        }
                                    )
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = labelText,
                                    color = when {
                                        isFilteringPaused && protection.isActive -> Color(0xFFFBBF24)
                                        protection.isActive -> Color(0xFFC4B5FD)
                                        else -> NordicColors.TextSecondary
                                    },
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = when {
                                isFilteringPaused && protection.isActive -> "Filtering Paused (10m)"
                                protection.isActive -> "Maximum Protection"
                                else -> "Ready to Protect"
                            },
                            color = NordicColors.TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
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
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp)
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
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp)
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
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp)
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

        // 3. 3D Daily Blocked Activity Chart in Recessed3DWell
        Elevated3DCard(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = CyberIcons.ShieldCheck,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Daily Blocked Activity",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                StatusPillBadge(
                    label = "Last 7 Days",
                    tone = BadgeTone.OK,
                    small = true
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Recessed3DWell(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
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
                    RaisedSquirclePedestal(size = 36.dp) {
                        Icon(
                            imageVector = CyberIcons.EyeOff,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(18.dp)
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

        Spacer(modifier = Modifier.height(14.dp))

        // System Safeguards
        SectionHeader(
            title = "System Safeguards",
            subtitle = "Protects against hardware key tampering and unauthorized shutdowns",
            icon = CyberIcons.Power
        )

        Spacer(modifier = Modifier.height(10.dp))

        // Prevent Power Off Card
        PreventPowerOffCard(
            preventPowerOff = protection.preventPowerOff,
            powerShieldCooldownUntil = protection.powerShieldCooldownUntil,
            onCheckedChange = { repo.setPreventPowerOff(it) },
            onCancelCooldown = { repo.cancelPowerOffCooldown() }
        )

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
                RaisedSquirclePedestal(size = 42.dp) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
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
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (selectedItem != null) {
            Surface(
                color = NordicColors.CardSurfaceSecondary,
                shape = RoundedCornerShape(8.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, NordicColors.AccentPrimary)
            ) {
                Text(
                    text = "${selectedItem.count} blocks on ${selectedItem.dayLabel} (${selectedItem.dateIso})",
                    color = NordicColors.TextPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else {
            Spacer(modifier = Modifier.height(26.dp))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            history.forEachIndexed { index, point ->
                val isSelected = selectedIndex == index
                val isToday = point.isToday
                val barFraction = if (maxCount > 0) {
                    (point.count.toFloat() / maxCount.toFloat()).coerceIn(0.06f, 1f)
                } else {
                    0.06f
                }
                val animBarFraction by animateFloatAsState(
                    targetValue = barFraction,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessLow
                    ),
                    label = "bar_anim_$index"
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            selectedIndex = if (selectedIndex == index) null else index
                        },
                    verticalArrangement = Arrangement.Bottom
                ) {
                    // Count above bar
                    Text(
                        text = "${point.count}",
                        color = when {
                            isSelected -> NordicColors.TextPrimary
                            isToday -> NordicColors.AccentSecondary
                            point.count > 0 -> NordicColors.TextSecondary
                            else -> NordicColors.TextSecondary.copy(alpha = 0.5f)
                        },
                        fontSize = 10.sp,
                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )

                    // Vertical Bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .fillMaxHeight(animBarFraction * 0.72f)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                            .background(
                                when {
                                    isSelected -> NordicColors.TextPrimary
                                    isToday -> NordicColors.AccentPrimary
                                    point.count > 0 -> Color(0xFF4C3B87)
                                    else -> Color(0xFF231B45)
                                }
                            )
                            .then(
                                if (isToday) {
                                    Modifier.border(
                                        1.dp,
                                        NordicColors.AccentSecondary,
                                        RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 3.dp, bottomEnd = 3.dp)
                                    )
                                } else Modifier
                            )
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Day label at bottom
                    Text(
                        text = if (isToday) "Today" else point.dayLabel,
                        color = if (isToday) NordicColors.AccentPrimary else NordicColors.TextSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal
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
    val bgColor = if (ok) Color(0xFF10B981).copy(alpha = 0.14f) else Color(0xFFF59E0B).copy(alpha = 0.16f)
    val borderColor = if (ok) Color(0xFF10B981).copy(alpha = 0.4f) else Color(0xFFF59E0B).copy(alpha = 0.5f)
    val textColor = if (ok) Color(0xFF34D399) else Color(0xFFFBBF24)

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(0.8.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (ok) CyberIcons.Check else CyberIcons.Shield,
            contentDescription = null,
            tint = textColor,
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = textColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun ProtectionBriefingCard(
    onActivate: () -> Unit,
    onSetupDeviceOwnerFirst: () -> Unit,
    modifier: Modifier = Modifier
) {
    var understoodChecked by remember { mutableStateOf(false) }

    Elevated3DCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                RaisedSquirclePedestal(size = 42.dp) {
                    Icon(
                        imageVector = CyberIcons.ShieldCheck,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ready to Activate Protection Mode",
                        color = NordicColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tamper locks stay off until you confirm below.",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Divider(color = Color(0xFF33265A), thickness = 0.8.dp)

            BriefingSectionRow(
                icon = CyberIcons.Shield,
                title = "Always-On Content Filtering",
                description = "Blocks adult websites, restricted keywords, short-form feeds, and unapproved browsers automatically."
            )
            BriefingSectionRow(
                icon = CyberIcons.Clock,
                title = "24-Hour Anti-Tamper Waiting Period",
                description = "Once enabled, turning Protection Mode off or unblocking a locked app requires completing a tamper-proof 24-hour cooldown."
            )
            BriefingSectionRow(
                icon = CyberIcons.Lock,
                title = "Uninstall & Settings Lock",
                description = "Prevents force-stopping, clearing data, disabling Accessibility/Device Admin, or uninstalling Blocker while protected."
            )
            BriefingSectionRow(
                icon = CyberIcons.Clock,
                title = "10-Minute Filtering Pause",
                description = "Lets you pause filtering briefly when needed without weakening uninstall protection."
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF1A1335),
                border = BorderStroke(1.dp, Color(0xFF4C3B87).copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BriefingSectionRow(
                        icon = CyberIcons.Code,
                        title = "Optional Kernel Lock (Tip)",
                        description = "USB Debugging is still unlocked right now if you want to set up optional ADB Device Owner first."
                    )
                    OutlinedButton(
                        onClick = onSetupDeviceOwnerFirst,
                        modifier = Modifier.fillMaxWidth().height(38.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF7C4DFF).copy(alpha = 0.75f)),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Text(
                            text = "Set Up Device Owner First",
                            color = Color(0xFFC4B5FD),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = CyberIcons.ChevronRight,
                            contentDescription = null,
                            tint = Color(0xFFC4B5FD),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF150F2B))
                    .border(
                        0.8.dp,
                        if (understoodChecked) NordicColors.AccentPrimary.copy(alpha = 0.65f) else Color(0xFF3A2D63),
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { understoodChecked = !understoodChecked }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Checkbox(
                    checked = understoodChecked,
                    onCheckedChange = { understoodChecked = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = NordicColors.AccentPrimary,
                        uncheckedColor = Color(0xFF8C80B8),
                        checkmarkColor = Color.White
                    )
                )
                Text(
                    text = "I have read and understand how Protection Mode and the 24-hour waiting period work.",
                    color = NordicColors.TextPrimary,
                    fontSize = 12.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onActivate,
                enabled = understoodChecked,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF8B5CF6),
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFF2B224D).copy(alpha = 0.5f),
                    disabledContentColor = Color(0xFF9E94C4).copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = CyberIcons.ShieldCheck,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Activate Protection Mode",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun BriefingSectionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF8B5CF6).copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color(0xFFC4B5FD),
                modifier = Modifier.size(15.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = NordicColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                color = NordicColors.TextSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )
        }
    }
}
