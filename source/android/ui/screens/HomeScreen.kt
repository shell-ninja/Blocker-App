package com.blocker.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val weekly by repo.weeklyInsights.collectAsState()
    LaunchedEffect(Unit) { repo.refreshWeeklyInsights() }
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
            ClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                cornerRadius = 18.dp,
                tone = ClayTone.WARN,
                onClick = { repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "home") },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ClayIconTile(
                        size = 34.dp,
                        cornerRadius = 11.dp,
                        accentTint = Color(0xFFFBBF24)
                    ) {
                        Icon(
                            imageVector = CyberIcons.Warning,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(18.dp)
                        )
                    }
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
            ClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                cornerRadius = 18.dp,
                tone = ClayTone.ACCENT,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ClayIconTile(size = 34.dp, cornerRadius = 11.dp) {
                        ClayLockGlyph(modifier = Modifier.size(19.dp))
                    }
                    Text(
                        text = statusText,
                        color = Color(0xFFEDE9FE),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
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
                            size = 54.dp,
                            cornerRadius = 17.dp,
                            accentTint = if (protection.isActive) NordicColors.AccentPrimary else ClayColors.NeutralChipBody
                        ) {
                            ClayShieldCheckGlyph(
                                active = protection.isActive,
                                modifier = Modifier.size(31.dp)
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

        // Interactive System Health Strip (single compact row collapsing to All Protections Active)
        val batteryOk = perms.batteryOptimizationsIgnored || remember(perms) {
            com.blocker.BackgroundSurvivalHelper.isIgnoringBatteryOptimizations(context)
        }
        var autostartOk by remember {
            mutableStateOf(com.blocker.BlockerStore.isAutostartConfigured(context))
        }
        val overlayOk = perms.overlay
        val allHealthOk = perms.accessibility && batteryOk && autostartOk && overlayOk

        if (allHealthOk) {
            ClayPill(
                label = "All Protections Active",
                tone = ClayPillTone.EMERALD,
                icon = CyberIcons.Check,
                onClick = { com.blocker.BackgroundSurvivalHelper.openBackgroundProtection(context, "home") }
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HealthPill(
                    label = "Accessibility",
                    ok = perms.accessibility,
                    onClick = {
                        if (!perms.accessibility) {
                            repo.openPermissionSettings(context, "accessibility", returnRoute = "home")
                        }
                    }
                )
                HealthPill(
                    label = "Battery",
                    ok = batteryOk,
                    onClick = {
                        if (!batteryOk) {
                            repo.openPermissionSettings(context, "battery", returnRoute = "home")
                        }
                    }
                )
                HealthPill(
                    label = "Autostart",
                    ok = autostartOk,
                    onClick = {
                        com.blocker.BlockerStore.setAutostartConfigured(context, true)
                        autostartOk = true
                        com.blocker.BackgroundSurvivalHelper.openOemAutoStartOrProtectedApps(context)
                    }
                )
                HealthPill(
                    label = "Overlay",
                    ok = overlayOk,
                    onClick = {
                        if (!overlayOk) {
                            repo.openPermissionSettings(context, "overlay", returnRoute = "home")
                        }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 2. Futuristic Telemetry HUD Summary Strip (cross-platform summary-pill-bar rhythm)
        Elevated3DCard(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ClayWell(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(17.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Column {
                        Text(
                            text = "TODAY",
                            color = NordicColors.TextMuted,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$todayBlocks",
                            color = NordicColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "blocked",
                            color = ClayColors.PrimaryTopLeft,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                ClayWell(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(17.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Column {
                        Text(
                            text = "MODE",
                            color = NordicColors.TextMuted,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = activeModeName,
                            color = NordicColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (focus.active || study.active) "enforced" else "standby",
                            color = if (focus.active || study.active) ClayColors.EmeraldText else NordicColors.TextSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                ClayWell(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(17.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Column {
                        Text(
                            text = "RULES",
                            color = NordicColors.TextMuted,
                            fontSize = 10.sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "$totalRulesCount",
                            color = NordicColors.TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "loaded",
                            color = ClayColors.PrimaryTopLeft,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 3. Futuristic Bezier Spline Telemetry Card (modeled after cross-platform SplineChart)
        Elevated3DCard(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    ClayIconTile(size = 42.dp, cornerRadius = 14.dp) {
                        ClayTelemetryPulseGlyph(modifier = Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Daily Blocked Activity",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        Text(
                            text = "7-day interception telemetry",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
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

        WeeklyInsightsCard(weekly = weekly)

        Spacer(modifier = Modifier.height(14.dp))

        // 4. Quick Distraction Shields Card
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClayIconTile(size = 46.dp, cornerRadius = 15.dp) {
                        ClayEyeShieldGlyph(modifier = Modifier.size(25.dp))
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

        // 5. System Tamper Matrix (2-column futuristic ClayWell matrix matching OverviewView)
        val matrixItems = listOf(
            Triple("Device Admin", perms.deviceAdmin, "deviceAdmin"),
            Triple("Usage Access", perms.usageAccess, "usageAccess"),
            Triple("Display Overlay", perms.overlay, "overlay"),
            Triple("Accessibility", perms.accessibility, "accessibility"),
            Triple("Do Not Disturb", perms.dndAccess, "dnd"),
            Triple("Notifications", perms.notificationAccess, "notification"),
            Triple("RAM Protection", perms.batteryOptimizationsIgnored, "battery")
        )
        val healthyCount = matrixItems.count { it.second }

        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClayIconTile(size = 42.dp, cornerRadius = 14.dp) {
                        ClayLockGlyph(modifier = Modifier.size(22.dp))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "System Tamper Matrix",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp
                        )
                        Text(
                            text = "$healthyCount / ${matrixItems.size} core shields online",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }

                ClayPill(
                    label = if (isHealthy) "Healthy" else "Attention",
                    tone = if (isHealthy) ClayPillTone.EMERALD else ClayPillTone.AMBER,
                    dotColor = if (isHealthy) ClayColors.EmeraldText else ClayColors.AmberText,
                    small = true
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                matrixItems.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (label, ok, kind) ->
                            val ledColor = if (ok) Color(0xFF10B981) else Color(0xFFF43F5E)
                            ClayWell(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(enabled = !ok) {
                                        repo.openPermissionSettings(context, kind, returnRoute = "home")
                                    },
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            text = label,
                                            color = NordicColors.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (ok) "Active" else "Tap to fix",
                                            color = if (ok) ClayColors.EmeraldText else ClayColors.CrimsonText,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }

                                    Box(
                                        modifier = Modifier.size(14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .alpha(0.28f)
                                                .clip(CircleShape)
                                                .background(ledColor)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(ledColor)
                                        )
                                    }
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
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
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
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

    val todayIndex = history.indexOfLast { it.isToday }.takeIf { it >= 0 } ?: history.lastIndex
    var selectedIndex by remember(history.size) { mutableStateOf<Int?>(null) }
    val focusedIdx = (selectedIndex ?: todayIndex).coerceIn(0, history.lastIndex)
    val focusedItem = history[focusedIdx]
    val maxCount = (history.maxOfOrNull { it.count } ?: 0).coerceAtLeast(1)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val dayTitle = if (focusedItem.isToday) "Today" else focusedItem.dayLabel
        ClayPill(
            label = "${focusedItem.count} blocked • $dayTitle (${focusedItem.dateIso})",
            tone = if (selectedIndex != null) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
            dotColor = if (focusedItem.count > 0) Color(0xFF38BDF8) else ClayColors.AccentChipText,
            small = true
        )

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val n = history.size
                if (n == 0) return@Canvas
                val slotW = size.width / n.toFloat()
                val padTop = 14.dp.toPx()
                val padBottom = 10.dp.toPx()
                val chartH = (size.height - padTop - padBottom).coerceAtLeast(24f)
                val baseLineY = padTop + chartH

                val points = history.mapIndexed { idx, point ->
                    val x = slotW * (idx + 0.5f)
                    val ratio = (point.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                    val y = baseLineY - ratio * chartH
                    Offset(x, y)
                }

                // Subtle dashed horizontal gridlines matching cross-platform SplineChart
                val gridEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 5.dp.toPx()), 0f)
                listOf(0f, 0.33f, 0.66f, 1f).forEach { frac ->
                    val gy = padTop + frac * chartH
                    drawLine(
                        color = Color.White.copy(alpha = 0.075f),
                        start = Offset(0f, gy),
                        end = Offset(size.width, gy),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = gridEffect
                    )
                }

                if (points.size >= 2) {
                    val splinePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 0 until points.size - 1) {
                            val p0 = points[(i - 1).coerceAtLeast(0)]
                            val p1 = points[i]
                            val p2 = points[i + 1]
                            val p3 = points[(i + 2).coerceAtMost(points.lastIndex)]
                            val cp1x = p1.x + (p2.x - p0.x) / 6f
                            val cp1y = (p1.y + (p2.y - p0.y) / 6f).coerceIn(padTop, baseLineY)
                            val cp2x = p2.x - (p3.x - p1.x) / 6f
                            val cp2y = (p2.y - (p3.y - p1.y) / 6f).coerceIn(padTop, baseLineY)
                            cubicTo(cp1x, cp1y, cp2x, cp2y, p2.x, p2.y)
                        }
                    }

                    val areaPath = Path().apply {
                        addPath(splinePath)
                        lineTo(points.last().x, baseLineY)
                        lineTo(points.first().x, baseLineY)
                        close()
                    }

                    drawPath(
                        path = areaPath,
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to Color(0xFF54ACBF).copy(alpha = 0.34f),
                                0.55f to Color(0xFF26658C).copy(alpha = 0.14f),
                                1f to Color.Transparent
                            ),
                            startY = padTop,
                            endY = baseLineY
                        )
                    )

                    val strokeStops = listOf(
                        Color(0xFF26658C),
                        Color(0xFF54ACBF),
                        Color(0xFFA7EBF2),
                        Color(0xFF5CE0B8)
                    )

                    // Zero-blur multi-pass luminous stroke
                    drawPath(
                        path = splinePath,
                        brush = Brush.horizontalGradient(strokeStops.map { it.copy(alpha = 0.14f) }),
                        style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = splinePath,
                        brush = Brush.horizontalGradient(strokeStops.map { it.copy(alpha = 0.26f) }),
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = splinePath,
                        brush = Brush.horizontalGradient(strokeStops),
                        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Active vertical crosshair guideline
                val activePt = points[focusedIdx]
                drawLine(
                    color = Color(0xFF54ACBF).copy(alpha = 0.38f),
                    start = Offset(activePt.x, padTop),
                    end = Offset(activePt.x, baseLineY),
                    strokeWidth = 1.4.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)
                )

                // Nodes cleanly plotted on curve
                points.forEachIndexed { idx, pt ->
                    val isFocus = idx == focusedIdx
                    if (isFocus) {
                        drawCircle(
                            color = Color(0xFF54ACBF).copy(alpha = 0.26f),
                            radius = 10.dp.toPx(),
                            center = pt
                        )
                    }
                    drawCircle(
                        color = if (isFocus) Color(0xFF26658C) else Color(0xFF54ACBF),
                        radius = if (isFocus) 5.dp.toPx() else 3.2.dp.toPx(),
                        center = pt
                    )
                    drawCircle(
                        color = Color.White,
                        radius = if (isFocus) 5.dp.toPx() else 3.2.dp.toPx(),
                        center = pt,
                        style = Stroke(width = if (isFocus) 2.2.dp.toPx() else 1.4.dp.toPx())
                    )
                }
            }

            // Equal tap targets aligned 1:1 with canvas spline slots
            Row(modifier = Modifier.fillMaxSize()) {
                history.forEachIndexed { index, _ ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable {
                                selectedIndex = if (selectedIndex == index) null else index
                            }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Aligned per-day counts + labels beneath spline
        Row(modifier = Modifier.fillMaxWidth()) {
            history.forEachIndexed { index, point ->
                val isFocus = index == focusedIdx
                val isToday = point.isToday
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selectedIndex = if (selectedIndex == index) null else index
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (isToday) "Today" else point.dayLabel,
                        color = when {
                            isFocus -> NordicColors.TextPrimary
                            isToday -> ClayColors.PrimaryTopLeft
                            else -> NordicColors.TextSecondary
                        },
                        fontSize = 10.5.sp,
                        fontWeight = if (isFocus || isToday) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = "${point.count}",
                        color = if (point.count > 0 || isFocus) ClayColors.AccentChipText else NordicColors.TextMuted,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}


@Composable
private fun WeeklyInsightsCard(
    weekly: com.blocker.WeeklyInsightsStore.WeeklySummary,
    modifier: Modifier = Modifier
) {
    Elevated3DCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Weekly Insights",
                    color = NordicColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Last 7 days",
                    color = NordicColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WeeklyKpiTile(
                    label = "Blocks (7d)",
                    value = "${weekly.totalBlocks7d}",
                    modifier = Modifier.weight(1f)
                )
                WeeklyKpiTile(
                    label = "Focus Streak",
                    value = "${weekly.focusStreakDays}d",
                    modifier = Modifier.weight(1f)
                )
                WeeklyKpiTile(
                    label = "Peak Risk Time",
                    value = weekly.peakRiskTime,
                    modifier = Modifier.weight(1f)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Top 3 Limited Sites",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (weekly.topLimitedSites.isEmpty()) {
                    Text(
                        text = "No site limits triggered this week",
                        color = NordicColors.TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    weekly.topLimitedSites.forEach { (site, hits) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = site,
                                color = NordicColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "$hits hits",
                                color = ClayColors.AccentChipText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }

            val maxBucket = maxOf(
                weekly.morningTotal,
                weekly.afternoonTotal,
                weekly.eveningTotal,
                weekly.lateNightTotal,
                1
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Blocked Attempts by Time of Day",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TimeBucketRow("Morning", weekly.morningTotal, maxBucket)
                TimeBucketRow("Afternoon", weekly.afternoonTotal, maxBucket)
                TimeBucketRow("Evening", weekly.eveningTotal, maxBucket)
                TimeBucketRow("Late Night", weekly.lateNightTotal, maxBucket)
            }
        }
    }
}

@Composable
private fun WeeklyKpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    ClayCard(
        modifier = modifier,
        cornerRadius = 16.dp,
        tone = ClayTone.DARK,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                color = NordicColors.TextSecondary,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                color = NordicColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            )
        }
    }
}

@Composable
private fun TimeBucketRow(
    label: String,
    count: Int,
    maxCount: Int
) {
    val fraction = (count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            color = NordicColors.TextSecondary,
            fontSize = 11.5.sp,
            modifier = Modifier.width(74.dp),
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(NordicColors.CardSurfaceSecondary)
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryBottomRight)
                            )
                        )
                )
            }
        }
        Text(
            text = "$count",
            color = NordicColors.TextPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.width(28.dp),
            maxLines = 1
        )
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
        tone = if (ok) ClayPillTone.EMERALD else ClayPillTone.AMBER,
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
