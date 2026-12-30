package com.blocker.ui.screens

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.blocker.BlockerStore
import com.blocker.FocusSchedule
import com.blocker.FocusScheduleLockController
import com.blocker.OemPackageResolver
import com.blocker.PrayerSlot
import com.blocker.StudyModeEmergencyState
import com.blocker.data.AppItem
import com.blocker.data.BlockerRepository
import com.blocker.data.FocusState
import com.blocker.ui.components.*
import com.blocker.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.util.Date
import java.util.Locale

private data class StudyQuote(val quote: String, val source: String)

private val STUDY_QUOTES = listOf(
    StudyQuote(
        quote = "Take advantage of five before five: your youth before your old age, your health before your sickness, your wealth before your poverty, your free time before your busyness, and your life before your death.",
        source = "Hadith — Al-Hakim"
    ),
    StudyQuote(
        quote = "And that there is not for man except that [good] for which he strives, and that his effort is going to be seen.",
        source = "Surah An-Najm (53:39-40)"
    ),
    StudyQuote(
        quote = "You have power over your mind - not outside events. Realize this, and you will find strength.",
        source = "Marcus Aurelius"
    ),
    StudyQuote(
        quote = "The secret of getting ahead is getting started. The secret of getting started is breaking your complex overwhelming tasks into small manageable tasks.",
        source = "Mark Twain"
    ),
    StudyQuote(
        quote = "Indeed, with hardship comes ease. So when you have finished, still labor hard.",
        source = "Surah Ash-Sharh (94:6-7)"
    )
)

private fun clock12(totalMinutes: Int): String {
    val clean = totalMinutes.coerceIn(0, 1439)
    val h24 = (clean / 60) % 24
    val min = clean % 60
    val ampm = if (h24 < 12) "AM" else "PM"
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return String.format("%d:%02d %s", h12, min, ampm)
}

private fun formatDuration(startMin: Int, endMin: Int): String {
    val diff = if (endMin >= startMin) endMin - startMin else (1440 - startMin + endMin)
    if (diff == 0 || diff == 1440) return "24h"
    val h = diff / 60
    val m = diff % 60
    return when {
        h == 0 -> "${m}m"
        m == 0 -> "${h}h"
        else -> "${h}h ${m}m"
    }
}

internal fun formatHms(seconds: Long): String {
    val sec = seconds.coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return String.format("%02d:%02d:%02d", h, m, s)
}

private fun formatStartsIn(millis: Long): String {
    val sec = millis / 1000L
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    return when {
        h > 0 -> "Starts in ${h}h ${m}m"
        m > 0 -> "Starts in ${m}m"
        else -> "Starting soon"
    }
}

private fun formatScheduleCooldownRemaining(millis: Long): String {
    val totalSec = ((millis + 999L) / 1000L).coerceAtLeast(1L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return when {
        h > 0L -> "${h}h ${m}m"
        m > 0L -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

private fun formatClockTime(epochMs: Long): String {
    return SimpleDateFormat("hh:mm a", Locale.US).format(Date(epochMs))
}

private fun openEmergencyDialer(context: Context) {
    StudyModeEmergencyState.onEmergencyCallButtonTapped()
    val pm = context.packageManager
    // Attempt native Emergency Dialer first ONLY when resolvable & exported (restricted on many Android 12-15 OEMs)
    try {
        val emergIntent = Intent("com.android.phone.EmergencyDialer.DIAL").apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val resolved = pm.resolveActivity(emergIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val ai = resolved?.activityInfo
        if (ai != null && ai.exported) {
            emergIntent.setClassName(ai.packageName, ai.name)
            context.startActivity(emergIntent)
            return
        }
    } catch (_: Throwable) {}
    // Fallback cleanly to ACTION_DIAL targeting the resolved default dialer (no CALL_PHONE permission needed)
    try {
        val defaultDialer = OemPackageResolver.getDefaultDialerPackage(context)
        val dialIntent = Intent(Intent.ACTION_DIAL).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
            if (!defaultDialer.isNullOrBlank()) {
                setPackage(defaultDialer)
            }
        }
        if (dialIntent.resolveActivity(pm) != null) {
            context.startActivity(dialIntent)
            return
        }
        val genericDialIntent = Intent(Intent.ACTION_DIAL).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(genericDialIntent)
    } catch (_: Throwable) {
        try {
            val emergencyIntent = Intent("android.intent.action.EMERGENCY_ASSISTANCE").apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(emergencyIntent)
        } catch (_: Throwable) {
            StudyModeEmergencyState.onReturnedToBlocker(isVoiceCallInProgress = false)
        }
    }
}

@Composable
fun FocusScreen(
    repo: BlockerRepository,
    modifier: Modifier = Modifier
) {
    val focus by repo.focusState.collectAsState()
    val study by repo.studyState.collectAsState()
    val protection by repo.protectionState.collectAsState()
    val perms by repo.permissionsState.collectAsState()
    val apps by repo.installedApps.collectAsState()
    val context = LocalContext.current
    var pendingJitPrompt by remember { mutableStateOf<String?>(null) }
    var pendingFocusDurationMin by remember { mutableStateOf(0) }

    val isWifiOn = remember(focus.active) { repo.isWifiEnabled() }

    // Segmented page: 0 -> Focus Mode, 1 -> Study Mode
    var selectedTab by remember { mutableStateOf(if (study.active) 1 else 0) }

    LaunchedEffect(study.active) {
        if (study.active) selectedTab = 1
    }

    // Study Configurator State
    var studyFocusMins by remember { mutableStateOf(25) }
    var studyBreakMins by remember { mutableStateOf(5) }
    var studyRounds by remember { mutableStateOf(4) }
    val randomQuote = remember { STUDY_QUOTES.random() }

    // Daily Schedule Add/Edit State
    var showAddOrEditSchedule by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<FocusSchedule?>(null) }
    var scheduleFormLabel by remember { mutableStateOf("") }
    var scheduleFormStartMin by remember { mutableStateOf(0) } // Default 12:00 AM (0)
    var scheduleFormEndMin by remember { mutableStateOf(360) } // Default 06:00 AM (360)
    var scheduleFormDays by remember { mutableStateOf<Set<Int>>(setOf(1, 2, 3, 4, 5, 6, 7)) }
    var scheduleFormAllowedApps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showScheduleFormAppPicker by remember { mutableStateOf(false) }

    // Schedule Card Quick App Picker
    var editingScheduleForApps by remember { mutableStateOf<FocusSchedule?>(null) }

    // Manual Focus Duration Selector
    val coroutineScope = rememberCoroutineScope()
    @OptIn(ExperimentalFoundationApi::class)
    val customDurationBringIntoView = remember { BringIntoViewRequester() }
    val durationOptions = listOf(15 to "15m", 30 to "30m", 45 to "45m", 60 to "1h", 120 to "2h", 240 to "4h", -1 to "Custom")
    var selectedManualDurationMin by remember { mutableStateOf(45) }
    var customHoursText by remember { mutableStateOf("1") }
    var customMinutesText by remember { mutableStateOf("30") }
    val customHoursVal = (customHoursText.toIntOrNull() ?: 0).coerceIn(0, 23)
    val customMinutesVal = (customMinutesText.toIntOrNull() ?: 0).coerceIn(0, 59)
    val totalCustomMinutes = ((customHoursVal * 60) + customMinutesVal).coerceIn(1, 1440)

    // Essential Apps Search & Filter
    var appSearchQuery by remember { mutableStateOf("") }
    var appFilterTab by remember { mutableStateOf(0) } // 0: User Apps, 1: System Apps, 2: All Apps

    // Active Status Calculations
    var nowDt by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(15_000L)
            nowDt = LocalDateTime.now()
        }
    }
    val isManualActive = focus.active && focus.focusUntil > System.currentTimeMillis()
    val activeSchedule = focus.schedules.firstOrNull { BlockerStore.scheduleIsActiveNow(it, context) }
    val jumuahEnabled = remember(focus.prayerSlots) { focus.prayerSlots.any { it.id == "JUMUAH" && it.isEnabled } }
    val activePrayer = focus.prayerSlots.firstOrNull { it.isRunningAt(nowDt, jumuahEnabled) }
    val isFocusRunningNow = isManualActive || activeSchedule != null || activePrayer != null
    val isFocusCurrentlyLocked = isFocusRunningNow || study.active
    var livePendingScheduleRemainings by remember(focus.scheduleUnlockStatuses) {
        mutableStateOf(
            focus.scheduleUnlockStatuses
                .filterValues { it.state == FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING }
                .mapValues { it.value.remainingMs }
        )
    }
    LaunchedEffect(focus.scheduleUnlockStatuses) {
        val pendingIds = focus.scheduleUnlockStatuses
            .filterValues { it.state == FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING }
            .keys
        if (pendingIds.isEmpty()) {
            livePendingScheduleRemainings = emptyMap()
            return@LaunchedEffect
        }
        while (isActive) {
            val nextMap = mutableMapOf<String, Long>()
            var transitionedToUnlocked = false
            for (schedId in pendingIds) {
                val st = FocusScheduleLockController.getScheduleStatus(context, schedId)
                if (st.state == FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING) {
                    nextMap[schedId] = st.remainingMs
                } else {
                    transitionedToUnlocked = true
                }
            }
            livePendingScheduleRemainings = nextMap
            if (transitionedToUnlocked) {
                repo.refreshFocusAndStudy()
                break
            }
            delay(250L)
        }
    }

    // Consume Back presses while Study Mode is active so user stays inside Study Mode
    BackHandler(enabled = study.active) {}

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // 3D Recessed Segmented Switcher (Focus Mode vs Study Mode vs Prayer)
        val clayButtonBrush = remember(com.blocker.ui.theme.BlockerThemeState.isDark) {
            Brush.linearGradient(listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryMid, ClayColors.PrimaryBottomRight))
        }

        ClayWell(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Focus Tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(15.dp))
                        .then(
                            if (selectedTab == 0) {
                                Modifier
                                    .background(clayButtonBrush)
                                    .matteClayCushion(
                                        topAlpha = 0.24f,
                                        leftAlpha = 0.12f,
                                        bottomAlpha = 0.42f,
                                        rightAlpha = 0.22f,
                                        highlightColor = Color.White,
                                        shadowColor = ClayColors.PrimaryInnerShadow,
                                        topSpreadDp = 8.dp,
                                        bottomSpreadDp = 10.dp
                                    )
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable(enabled = !study.active) { selectedTab = 0 }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Focus,
                            contentDescription = null,
                            tint = if (selectedTab == 0) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Focus",
                            color = if (selectedTab == 0) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Study Tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(15.dp))
                        .then(
                            if (selectedTab == 1) {
                                Modifier
                                    .background(clayButtonBrush)
                                    .matteClayCushion(
                                        topAlpha = 0.24f,
                                        leftAlpha = 0.12f,
                                        bottomAlpha = 0.42f,
                                        rightAlpha = 0.22f,
                                        highlightColor = Color.White,
                                        shadowColor = ClayColors.PrimaryInnerShadow,
                                        topSpreadDp = 8.dp,
                                        bottomSpreadDp = 10.dp
                                    )
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable { selectedTab = 1 }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Book,
                            contentDescription = null,
                            tint = if (selectedTab == 1) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Study",
                            color = if (selectedTab == 1) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (study.active) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (selectedTab == 1) NordicColors.OnAccentPrimary else NordicColors.AccentPrimary)
                            )
                        }
                    }
                }

                // Prayer Tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(15.dp))
                        .then(
                            if (selectedTab == 2) {
                                Modifier
                                    .background(clayButtonBrush)
                                    .matteClayCushion(
                                        topAlpha = 0.24f,
                                        leftAlpha = 0.12f,
                                        bottomAlpha = 0.42f,
                                        rightAlpha = 0.22f,
                                        highlightColor = Color.White,
                                        shadowColor = ClayColors.PrimaryInnerShadow,
                                        topSpreadDp = 8.dp,
                                        bottomSpreadDp = 10.dp
                                    )
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable(enabled = !study.active) { selectedTab = 2 }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Clock,
                            contentDescription = null,
                            tint = if (selectedTab == 2) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "Prayer",
                            color = if (selectedTab == 2) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (activePrayer != null) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (selectedTab == 2) NordicColors.OnAccentPrimary else NordicColors.SuccessMuted)
                            )
                        }
                    }
                }
            }
        }

        if (selectedTab == 0) {
            // ==========================================
            // FOCUS MODE TAB (Single Scrollable LazyColumn)
            // ==========================================
            val filteredApps = remember(apps, appSearchQuery, focus.allowedApps, appFilterTab) {
                val q = appSearchQuery.trim().lowercase()
                val baseList = when (appFilterTab) {
                    0 -> apps.filter { !it.isSystem }
                    1 -> apps.filter { it.isSystem }
                    else -> apps
                }
                baseList
                    .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
                    .sortedWith(
                        compareByDescending<AppItem> { focus.allowedApps.contains(it.packageName) }
                            .thenBy { it.label.lowercase() }
                    )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Top Notification Access prompt ONLY when not granted (right below Focus/Study/Prayer selector)
                if (!focus.hasNotificationAccess) {
                    item(key = "notif_access_top_prompt") {
                        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = CyberIcons.NotificationsOff,
                                        contentDescription = null,
                                        tint = NordicColors.WarningStatus,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Notification Suppressor",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    InfoTooltipIcon(text = "Silence blocked app notifications during Focus, Study & Prayer. Calls, alarms, SMS & Prachir stay active.")
                                }
                                StatusPillBadge(
                                    label = "Permission Required",
                                    tone = BadgeTone.DANGER,
                                    small = true
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Btn(
                                label = "Grant Notification Access",
                                icon = CyberIcons.ShieldCheck,
                                onClick = { repo.requestNotificationAccess(context, returnRoute = "focus") },
                                kind = BtnKind.PRIMARY,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ----------------------------------------------------
                // Section 1: Focus Session Status & Live Timer Card
                // ----------------------------------------------------
                item(key = "focus_status_hero") {
                    if (isFocusRunningNow) {
                        FocusStatusHeroCard(
                            focus = focus,
                            isManualActive = isManualActive,
                            activeSchedule = activeSchedule,
                            activePrayer = activePrayer,
                            jumuahEnabled = jumuahEnabled,
                            onStopFocus = { repo.requestEndQuickFocus() },
                            onCancelUnlock = { repo.cancelFocusUnlock() },
                            onManagePrayer = { selectedTab = 2 },
                            onStopWaitExpired = { repo.endQuickFocus() }
                        )
                    } else {
                        // Focus Mode Inactive
                        val nextUpcomingSched = focus.schedules
                            .filter { it.enabled }
                            .minByOrNull { it.getNextStartMillis() ?: Long.MAX_VALUE }

                        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "Focus Mode Inactive",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    val subtitle = if (nextUpcomingSched != null) {
                                        "Next schedule starts at ${clock12(nextUpcomingSched.startMin)}"
                                    } else {
                                        "Instantly block distractions for a targeted interval"
                                    }
                                    Text(
                                        text = subtitle,
                                        color = NordicColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Duration Chips Row (FlowRow wraps cleanly without right-edge clipping)
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                durationOptions.forEach { (mins, lbl) ->
                                    val isSel = (selectedManualDurationMin == mins)
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isSel) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                                            .border(1.dp, if (isSel) NordicColors.AccentPrimary else NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                                            .clickable { selectedManualDurationMin = mins }
                                            .padding(horizontal = 13.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = lbl,
                                            color = if (isSel) NordicColors.OnAccentPrimary else NordicColors.TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            // Inline Custom Duration Input Row (Hours 0..23 + Minutes 0..59 with steppers)
                            @OptIn(ExperimentalFoundationApi::class)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bringIntoViewRequester(customDurationBringIntoView)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(NordicColors.CardSurfaceHero.copy(alpha = 0.65f))
                                    .border(
                                        width = 1.dp,
                                        color = if (selectedManualDurationMin == -1) NordicColors.AccentPrimary else NordicColors.HairlineBorder,
                                        shape = RoundedCornerShape(14.dp)
                                    )
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Custom Duration",
                                        color = if (selectedManualDurationMin == -1) NordicColors.AccentSecondary else NordicColors.TextSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = "1m – 24h",
                                        color = NordicColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Hours (0 to 23) + Steppers
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = customHoursText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(2)
                                                customHoursText = if (digits.isEmpty()) "" else digits.toInt().coerceIn(0, 23).toString()
                                                selectedManualDurationMin = -1
                                            },
                                            label = { Text("Hours", fontSize = 11.5.sp, maxLines = 1, softWrap = false) },
                                            singleLine = true,
                                            maxLines = 1,
                                            textStyle = TextStyle(
                                                color = NordicColors.TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            ),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Number,
                                                imeAction = ImeAction.Next
                                            ),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedContainerColor = ClayColors.WellBody,
                                                unfocusedContainerColor = ClayColors.WellBody,
                                                focusedBorderColor = NordicColors.AccentPrimary,
                                                unfocusedBorderColor = NordicColors.HairlineBorder,
                                                focusedTextColor = NordicColors.TextPrimary,
                                                unfocusedTextColor = NordicColors.TextPrimary,
                                                focusedLabelColor = NordicColors.AccentSecondary,
                                                unfocusedLabelColor = NordicColors.TextSecondary
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusEvent { st ->
                                                    if (st.isFocused) {
                                                        selectedManualDurationMin = -1
                                                        coroutineScope.launch {
                                                            delay(200L)
                                                            customDurationBringIntoView.bringIntoView()
                                                        }
                                                    }
                                                }
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(ClayColors.WellBody)
                                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val next = (customHoursVal - 1).coerceIn(0, 23)
                                                        customHoursText = next.toString()
                                                        if (next == 0 && customMinutesVal == 0) customMinutesText = "1"
                                                        selectedManualDurationMin = -1
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("-", color = NordicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(ClayColors.WellBody)
                                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val next = (customHoursVal + 1).coerceIn(0, 23)
                                                        customHoursText = next.toString()
                                                        selectedManualDurationMin = -1
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("+", color = NordicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }

                                    // Minutes (0 to 59) + Steppers
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = customMinutesText,
                                            onValueChange = { raw ->
                                                val digits = raw.filter { it.isDigit() }.take(2)
                                                customMinutesText = if (digits.isEmpty()) "" else digits.toInt().coerceIn(0, 59).toString()
                                                selectedManualDurationMin = -1
                                            },
                                            label = { Text("Minutes", fontSize = 11.5.sp, maxLines = 1, softWrap = false) },
                                            singleLine = true,
                                            maxLines = 1,
                                            textStyle = TextStyle(
                                                color = NordicColors.TextPrimary,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                textAlign = TextAlign.Center
                                            ),
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = KeyboardType.Number,
                                                imeAction = ImeAction.Done
                                            ),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedContainerColor = ClayColors.WellBody,
                                                unfocusedContainerColor = ClayColors.WellBody,
                                                focusedBorderColor = NordicColors.AccentPrimary,
                                                unfocusedBorderColor = NordicColors.HairlineBorder,
                                                focusedTextColor = NordicColors.TextPrimary,
                                                unfocusedTextColor = NordicColors.TextPrimary,
                                                focusedLabelColor = NordicColors.AccentSecondary,
                                                unfocusedLabelColor = NordicColors.TextSecondary
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .onFocusEvent { st ->
                                                    if (st.isFocused) {
                                                        selectedManualDurationMin = -1
                                                        coroutineScope.launch {
                                                            delay(200L)
                                                            customDurationBringIntoView.bringIntoView()
                                                        }
                                                    }
                                                }
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(ClayColors.WellBody)
                                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val rawMin = customMinutesVal - 5
                                                        val nextMin = if (customHoursVal == 0) rawMin.coerceAtLeast(1) else rawMin.coerceIn(0, 59)
                                                        customMinutesText = nextMin.toString()
                                                        selectedManualDurationMin = -1
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("-", color = NordicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(30.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(ClayColors.WellBody)
                                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(8.dp))
                                                    .clickable {
                                                        val nextMin = (customMinutesVal + 5).coerceIn(0, 59)
                                                        customMinutesText = nextMin.toString()
                                                        selectedManualDurationMin = -1
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("+", color = NordicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            val finalDurationMin = (if (selectedManualDurationMin == -1) totalCustomMinutes else selectedManualDurationMin).coerceIn(1, 1440)
                            val finalH = finalDurationMin / 60
                            val finalM = finalDurationMin % 60
                            val finalDurationLabel = when {
                                finalH > 0 && finalM > 0 -> "${finalH}h ${finalM}m"
                                finalH > 0 -> "${finalH}h"
                                else -> "${finalM}m"
                            }
                            Btn(
                                label = "Start Focus Session ($finalDurationLabel)",
                                icon = CyberIcons.Play,
                                onClick = {
                                    if (!perms.usageAccess) {
                                        pendingFocusDurationMin = finalDurationMin
                                        pendingJitPrompt = "focus_usage"
                                    } else {
                                        repo.startQuickFocus(finalDurationMin)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ----------------------------------------------------
                // Section 2: Daily Schedules Card
                // ----------------------------------------------------
                item(key = "daily_schedules_card") {
                    NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            ) {
                                Text(
                                    text = "DAILY SCHEDULES",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                InfoTooltipIcon(text = "Automate recurring focus windows with custom allowed apps")
                            }
                            Btn(
                                label = "New Schedule",
                                icon = CyberIcons.Plus,
                                compact = true,
                                onClick = {
                                    editingSchedule = null
                                    scheduleFormLabel = ""
                                    scheduleFormStartMin = 0 // 12:00 AM (0)
                                    scheduleFormEndMin = 360 // 06:00 AM (360)
                                    scheduleFormDays = setOf(1, 2, 3, 4, 5, 6, 7)
                                    scheduleFormAllowedApps = emptySet()
                                    showAddOrEditSchedule = true
                                },
                                kind = BtnKind.PRIMARY
                            )
                        }

                        if (focus.schedules.isEmpty()) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "No daily schedules yet — tap '+ New Schedule' to create a recurring focus window.",
                                color = NordicColors.TextSecondary,
                                fontSize = 12.5.sp
                            )
                        } else {
                            Spacer(modifier = Modifier.height(14.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                focus.schedules.forEach { s ->
                                    val isActiveNow = BlockerStore.scheduleIsActiveNow(s, context)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isActiveNow) NordicColors.CardSurfaceHero else NordicColors.CanvasBg)
                                            .border(
                                                1.dp,
                                                if (isActiveNow) NordicColors.AccentPrimary.copy(alpha = 0.6f) else NordicColors.HairlineBorder,
                                                RoundedCornerShape(12.dp)
                                            )
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                    ) {
                                        Column {
                                            // Row 1: Schedule Name & Status Pill
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = s.label,
                                                    color = NordicColors.TextPrimary,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                                )
                                                if (isActiveNow) {
                                                    val leftSec = s.getRemainingMillisNow() / 1000L
                                                    val leftStr = formatHms(leftSec)
                                                    StatusPillBadge(
                                                        label = "Running Now ($leftStr left)",
                                                        tone = BadgeTone.OK,
                                                        small = true,
                                                        breathing = true
                                                    )
                                                } else if (s.enabled) {
                                                    val nextMs = s.getNextStartMillis()
                                                    val statusStr = if (nextMs != null) formatStartsIn(nextMs) else "Upcoming at ${clock12(s.startMin)}"
                                                    StatusPillBadge(
                                                        label = statusStr,
                                                        tone = BadgeTone.ACCENT,
                                                        small = true
                                                    )
                                                } else {
                                                    StatusPillBadge(
                                                        label = "Disabled",
                                                        tone = BadgeTone.IDLE,
                                                        small = true
                                                    )
                                                }
                                            }

                                            // Row 2: Time Range
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "${clock12(s.startMin)} – ${clock12(s.endMin)} (${formatDuration(s.startMin, s.endMin)})",
                                                color = NordicColors.TextSecondary,
                                                fontSize = 12.sp
                                            )

                                            // Row 3: 7 Day Circles full width
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                listOf(1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S", 7 to "S").forEach { (dow, ch) ->
                                                    val isDayActive = s.daysOfWeek.contains(dow)
                                                    Box(
                                                        modifier = Modifier
                                                            .size(24.dp)
                                                            .clip(CircleShape)
                                                            .background(if (isDayActive) NordicColors.AccentPrimary.copy(alpha = 0.85f) else NordicColors.CardSurfaceHero)
                                                            .border(1.dp, NordicColors.HairlineBorder, CircleShape),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = ch,
                                                            color = if (isDayActive) Color.White else NordicColors.TextSecondary.copy(alpha = 0.6f),
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }

                                            Spacer(modifier = Modifier.height(12.dp))

                                            val lockStatus = focus.scheduleUnlockStatuses[s.id]
                                                ?: FocusScheduleLockController.ScheduleUnlockStatus(
                                                    state = FocusScheduleLockController.ScheduleLockState.PROTECTED,
                                                    remainingMs = 0L,
                                                    unlockReadyElapsedMs = 0L
                                                )
                                            val isPendingUnlock = lockStatus.state == FocusScheduleLockController.ScheduleLockState.UNLOCK_PENDING
                                            val isUnlockedForChange = lockStatus.state == FocusScheduleLockController.ScheduleLockState.UNLOCKED_FOR_CHANGE
                                            val pendingRemMs = livePendingScheduleRemainings[s.id] ?: lockStatus.remainingMs
                                            val blockActionsWhileActiveUnlocked = isUnlockedForChange && isActiveNow

                                            if (isPendingUnlock) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(CyberWarnSoft)
                                                        .border(1.dp, CyberWarnBorder, RoundedCornerShape(8.dp))
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = CyberIcons.Lock,
                                                            contentDescription = null,
                                                            tint = CyberWarn,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = "Change unlocks in ${formatScheduleCooldownRemaining(pendingRemMs)}",
                                                            color = CyberWarn,
                                                            fontSize = 11.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = "Cancel",
                                                        color = NordicColors.TextPrimary,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(NordicColors.CardSurfaceSecondary)
                                                            .clickable { repo.cancelScheduleUnlock(s.id) }
                                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(10.dp))
                                            } else if (isUnlockedForChange) {
                                                val activeRemStr = if (isActiveNow) formatHms(s.getRemainingMillisNow() / 1000L) else ""
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(if (isActiveNow) CyberWarnSoft else CyberOkSoft)
                                                        .border(1.dp, if (isActiveNow) CyberWarnBorder else CyberOkBorder, RoundedCornerShape(8.dp))
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = if (isActiveNow) CyberIcons.Clock else CyberIcons.LockOpen,
                                                            contentDescription = null,
                                                            tint = if (isActiveNow) CyberWarn else CyberOk,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = if (isActiveNow) {
                                                                "Unlocked after session ends ($activeRemStr)"
                                                            } else {
                                                                "Unlocked — Ready to edit, pause, or remove"
                                                            },
                                                            color = if (isActiveNow) CyberWarn else CyberOk,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { repo.cancelScheduleUnlock(s.id) },
                                                        modifier = Modifier.size(22.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = CyberIcons.Close,
                                                            contentDescription = "Lock again",
                                                            tint = NordicColors.TextSecondary,
                                                            modifier = Modifier.size(13.dp)
                                                        )
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(10.dp))
                                            }

                                            // Row 4: Allowed Apps Chip (Left) + Action Controls (Right)
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.clickable { editingScheduleForApps = s }
                                                ) {
                                                    StatusPillBadge(
                                                        label = "${s.allowedPackages.size} Apps Allowed",
                                                        tone = BadgeTone.IDLE,
                                                        small = true,
                                                        icon = CyberIcons.Apps
                                                    )
                                                }

                                                Spacer(modifier = Modifier.weight(1f))

                                                val controlsEnabled = !isPendingUnlock && !blockActionsWhileActiveUnlocked
                                                IconButton(
                                                    enabled = controlsEnabled,
                                                    onClick = {
                                                        if (isUnlockedForChange) {
                                                            if (!isActiveNow) {
                                                                editingSchedule = s
                                                                scheduleFormLabel = s.label
                                                                scheduleFormStartMin = s.startMin
                                                                scheduleFormEndMin = s.endMin
                                                                scheduleFormDays = s.daysOfWeek
                                                                scheduleFormAllowedApps = s.allowedPackages
                                                                showAddOrEditSchedule = true
                                                            }
                                                        } else if (!isPendingUnlock) {
                                                            repo.requestUnlockScheduleForChange(s.id)
                                                        }
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = CyberIcons.Edit,
                                                        contentDescription = "Edit",
                                                        tint = NordicColors.TextSecondary.copy(
                                                            alpha = if (controlsEnabled) 1f else 0.35f
                                                        ),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(2.dp))
                                                IconButton(
                                                    enabled = controlsEnabled,
                                                    onClick = {
                                                        if (controlsEnabled) repo.requestDeleteSchedule(s.id)
                                                    },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = CyberIcons.Delete,
                                                        contentDescription = "Delete",
                                                        tint = NordicColors.AlertMuted.copy(
                                                            alpha = if (controlsEnabled) 1f else 0.35f
                                                        ),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(6.dp))
                                                val switchEnabled = if (s.enabled) controlsEnabled else true
                                                NordicSwitch(
                                                    checked = s.enabled,
                                                    enabled = switchEnabled,
                                                    onCheckedChange = { wantEnabled ->
                                                        if (switchEnabled) {
                                                            repo.requestToggleScheduleEnabled(s.id, wantEnabled)
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }


                // ----------------------------------------------------
                // Section 2.6: Focus & Prayer Notification Suppressor
                // ----------------------------------------------------
                item(key = "notification_suppressor_card") {
                    NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(NordicColors.CardSurfaceHero)
                                        .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(11.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = CyberIcons.NotificationsOff,
                                        contentDescription = null,
                                        tint = NordicColors.AccentPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "Notification Suppressor",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    InfoTooltipIcon(text = "Silence blocked app notifications during Focus, Study & Prayer. Calls, alarms, SMS & Prachir stay active.")
                                }
                            }
                            if (focus.hasNotificationAccess) {
                                StatusPillBadge(
                                    label = "Granted",
                                    tone = BadgeTone.OK,
                                    small = true
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Silence notifications in Focus",
                                color = NordicColors.TextPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            )
                            NordicSwitch(
                                checked = focus.suppressNotificationsInFocus,
                                onCheckedChange = { enable ->
                                    if (enable && !focus.hasNotificationAccess) {
                                        pendingJitPrompt = "notif_suppress"
                                    } else {
                                        repo.setSuppressNotificationsInFocus(enable)
                                    }
                                }
                            )
                        }

                        val notifUnlockUntil = focus.pendingNotificationSuppressorUnlockUntil
                        if (notifUnlockUntil > 0L) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NordicColors.AlertMuted.copy(alpha = 0.1f))
                                    .border(1.dp, NordicColors.AlertMuted.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiveCountdownText(
                                    targetEpochMs = notifUnlockUntil,
                                    prefix = "Unlocking in ",
                                    color = NordicColors.AlertMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Abort",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { repo.cancelSuppressNotificationsUnlock() }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // ----------------------------------------------------
                // Section 3: Focus Mode Allowed Apps Whitelist Header & Filter
                // ----------------------------------------------------
                item(key = "allowed_apps_header") {
                    Column {
                        SectionHeader(
                            title = "Allowed Essential Apps",
                            icon = CyberIcons.Apps,
                            subtitle = "Apps permitted to open during manual or scheduled focus sessions"
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        // Lock Banner (strictly ONLY when a focus session is actively running right now!)
                        if (isFocusCurrentlyLocked) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NordicColors.CardSurfaceHero)
                                    .border(1.dp, NordicColors.AlertMuted, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = CyberIcons.Lock,
                                        contentDescription = null,
                                        tint = NordicColors.AlertMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "App selection is locked while a Focus session is active",
                                        color = NordicColors.AlertMuted,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        } else if (protection.isActive) {
                            val pendingAppsUnlock = focus.pendingAppsUnlockUntil
                            if (pendingAppsUnlock > 0L) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(NordicColors.CardSurfaceHero)
                                        .border(1.dp, NordicColors.AlertMuted, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = CyberIcons.Lock,
                                            contentDescription = null,
                                            tint = NordicColors.AlertMuted,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        LiveCountdownText(
                                            targetEpochMs = pendingAppsUnlock,
                                            prefix = "Modifying allowed apps unlocking in ",
                                            color = NordicColors.TextPrimary,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(NordicColors.AlertMuted.copy(alpha = 0.14f))
                                            .border(1.dp, NordicColors.AlertMuted.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                            .clickable { repo.cancelFocusAppsUnlock() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Abort",
                                            color = NordicColors.AlertMuted,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }

                        // 3-Tab Filter Chips: User Apps | System Apps | All Apps
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("User Apps", "System Apps", "All Apps").forEachIndexed { idx, title ->
                                val selected = appFilterTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                                        .border(
                                            1.dp,
                                            if (selected) NordicColors.AccentPrimary else NordicColors.HairlineBorder,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { appFilterTab = idx }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = title,
                                        color = if (selected) Color.White else NordicColors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Search box
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(NordicColors.CanvasBg)
                                .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            if (appSearchQuery.isEmpty()) {
                                Text(text = "Search apps to whitelist...", color = NordicColors.TextSecondary, fontSize = 13.sp)
                            }
                            BasicTextField(
                                value = appSearchQuery,
                                onValueChange = { appSearchQuery = it },
                                textStyle = TextStyle(color = NordicColors.TextPrimary, fontSize = 13.sp),
                                cursorBrush = SolidColor(NordicColors.AccentPrimary),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // ----------------------------------------------------
                // Section 3: App Rows
                // ----------------------------------------------------
                if (filteredApps.isEmpty()) {
                    item(key = "empty_apps") {
                        Text(
                            text = "No apps found matching query",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                } else {
                    items(filteredApps.take(40), key = { it.packageName }, contentType = { "app_row" }) { app ->
                        val isSettingsLocked = com.blocker.SystemExemptions.isFocusLockedSettingsPackagePure(app.packageName)
                        val isAllowed = !isSettingsLocked && focus.allowedApps.contains(app.packageName)
                        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                ) {
                                    AppIconView(
                                        drawable = app.icon,
                                        packageName = app.packageName,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = app.label,
                                                color = NordicColors.TextPrimary,
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (isSettingsLocked) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                StatusPillBadge(
                                                    label = "System Locked",
                                                    tone = BadgeTone.DANGER,
                                                    small = true
                                                )
                                            } else if (app.isSystem) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                StatusPillBadge(
                                                    label = "System",
                                                    tone = BadgeTone.ACCENT,
                                                    small = true
                                                )
                                            }
                                        }
                                        Text(
                                            text = app.packageName,
                                            color = NordicColors.TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                                NordicSwitch(
                                    checked = isAllowed,
                                    enabled = !isSettingsLocked && (!isFocusCurrentlyLocked || isAllowed),
                                    onCheckedChange = { repo.toggleAllowedFocusApp(app.packageName) }
                                )
                            }
                        }
                    }
                }
            }

        } else if (selectedTab == 1) {
            // ==========================================
            // STUDY MODE TAB (Clean Scrollable Column)
            // ==========================================
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .padding(bottom = 120.dp), // Clearance for bottom navigation
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (study.active) {
                    // Active Study Lockout State
                    val remSec = study.remainingMs / 1000L
                    val timeStr = formatHms(remSec)
                    val finishClock = formatClockTime(study.until)
                    val totalCycleSec = ((if (study.isBreak) study.breakMinutes else study.focusMinutes) * 60).coerceAtLeast(1)
                    val progressFraction = (remSec.toFloat() / totalCycleSec.toFloat()).coerceIn(0f, 1f)

                    NordicFoliageHeroCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            StatusPillBadge(
                                label = if (study.isBreak) "REST BREAK" else "FOCUS SESSION",
                                tone = if (study.isBreak) BadgeTone.OK else BadgeTone.ACCENT,
                                breathing = true,
                                icon = if (study.isBreak) CyberIcons.Check else CyberIcons.Lock
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            NordicArcGauge(
                                progress = progressFraction,
                                size = 185.dp
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = timeStr,
                                        color = NordicColors.TextPrimary,
                                        fontSize = 28.sp,
                                        fontWeight = FontWeight.Black,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                        letterSpacing = 1.sp
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = if (study.isBreak) "Break Remaining" else "Study Countdown",
                                        color = NordicColors.TextSecondary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = "Ends at $finishClock",
                                        color = NordicColors.AccentPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = "Round ${study.currentRound} of ${study.totalRounds}",
                                color = NordicColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Spacer(modifier = Modifier.height(10.dp))
                            NordicLinearBar(
                                progress = study.currentRound.toFloat() / study.totalRounds.coerceAtLeast(1).toFloat(),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            // Quick Controls Row (Wi-Fi + Emergency Dialer)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Btn(
                                    label = if (isWifiOn) "Turn Off Wi-Fi" else "Restore Wi-Fi",
                                    icon = if (isWifiOn) CyberIcons.WifiOff else CyberIcons.Wifi,
                                    onClick = { repo.toggleWifi(context) },
                                    kind = BtnKind.SECONDARY,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Btn(
                                    label = "Emergency Dialer",
                                    icon = CyberIcons.Phone,
                                    onClick = { openEmergencyDialer(context) },
                                    kind = BtnKind.SECONDARY,
                                    compact = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Session Actions Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (study.isBreak) {
                                    Btn(
                                        label = "Skip Break",
                                        icon = CyberIcons.Play,
                                        onClick = { repo.skipStudyBreak() },
                                        kind = BtnKind.PRIMARY,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HoldToEndStudyButton(
                                    onEndConfirmed = { repo.endStudySession() },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Active Motivation Quote Card
                    NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(2.dp)) {
                            Text(
                                text = "\"${randomQuote.quote}\"",
                                color = NordicColors.TextPrimary,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "— ${randomQuote.source}",
                                color = NordicColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                } else {
                    // Study Mode Setup & Configurator (Sequential Vertical Order)

                    // Card 1: Motivation Quote Card
                    NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(2.dp)) {
                            Text(
                                text = "\"${randomQuote.quote}\"",
                                color = NordicColors.TextPrimary,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "— ${randomQuote.source}",
                                color = NordicColors.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Card 2: System Readiness & Quick Controls Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Left Card: Do Not Disturb
                        NordicMicroGridCard(modifier = Modifier.weight(1f)) {
                            Column {
                                Text(
                                    text = "Do Not Disturb",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (study.hasDndAccess) "Granted" else "Required",
                                    color = if (study.hasDndAccess) NordicColors.SuccessMuted else NordicColors.AlertMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                if (!study.hasDndAccess) {
                                    Btn(
                                        label = "Enable DND",
                                        icon = CyberIcons.Dnd,
                                        onClick = { repo.requestDndAccess(context, returnRoute = "focus") },
                                        kind = BtnKind.PRIMARY,
                                        compact = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    Btn(
                                        label = "DND Ready",
                                        icon = CyberIcons.Check,
                                        onClick = {},
                                        kind = BtnKind.GHOST,
                                        enabled = false,
                                        compact = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        // Right Card: Wi-Fi Network
                        NordicMicroGridCard(modifier = Modifier.weight(1f)) {
                            Column {
                                Text(
                                    text = "Wi-Fi Network",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isWifiOn) "Connected" else "Off",
                                    color = if (isWifiOn) NordicColors.SuccessMuted else NordicColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Btn(
                                    label = "Toggle Wi-Fi",
                                    icon = if (isWifiOn) CyberIcons.WifiOff else CyberIcons.Wifi,
                                    onClick = { repo.toggleWifi(context) },
                                    kind = BtnKind.SECONDARY,
                                    compact = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    // Card 3: Study Session Configuration Card
                    NordicMicroGridCard(modifier = Modifier.fillMaxWidth().wrapContentHeight()) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Column {
                                Text(
                                    text = "Customize Study Cycles",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "Full device lockout during focus; relax during scheduled breaks.",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            // Section A: FOCUS DURATION
                            Column {
                                Text(
                                    text = "FOCUS DURATION",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(15, 25, 45, 60, 90, 120, 180).forEach { m ->
                                        val isSel = (studyFocusMins == m)
                                        ClayPill(
                                            label = "${m}m",
                                            tone = if (isSel) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
                                            onClick = { studyFocusMins = m }
                                        )
                                    }
                                }
                            }

                            // Section B: BREAK DURATION
                            Column {
                                Text(
                                    text = "BREAK DURATION",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(3, 5, 10, 15).forEach { m ->
                                        val isSel = (studyBreakMins == m)
                                        ClayPill(
                                            label = "${m}m",
                                            tone = if (isSel) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
                                            onClick = { studyBreakMins = m }
                                        )
                                    }
                                }
                            }

                            // Section C: TOTAL ROUNDS
                            Column {
                                Text(
                                    text = "TOTAL ROUNDS",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(1, 2, 3, 4, 5, 6).forEach { r ->
                                        val isSel = (studyRounds == r)
                                        ClayPill(
                                            label = "$r",
                                            tone = if (isSel) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
                                            onClick = { studyRounds = r }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            // Section D: Launch Button
                            Btn(
                                label = "Launch Study Lockout (${studyFocusMins}m, ${studyRounds} rounds)",
                                icon = CyberIcons.Play,
                                onClick = {
                                    if (!perms.dndAccess) {
                                        pendingJitPrompt = "study_dnd"
                                    } else {
                                        repo.startStudySession(studyFocusMins, studyBreakMins, studyRounds)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        } else {
            // ==========================================
            // PRAYER TIME (SALAH) FOCUS TAB
            // ==========================================
            PrayerFocusTab(
                focus = focus,
                repo = repo
            )
        }
    }

    when (pendingJitPrompt) {
        "focus_usage" -> {
            JustInTimePermissionSheet(
                title = "Usage Access Required",
                featureName = "Focus Mode",
                reason = "Allows Focus Mode to detect foreground apps and track app usage accurately during your session.",
                privacyNote = "Usage stats remain strictly on your device.",
                icon = CyberIcons.Apps,
                onGrant = {
                    pendingJitPrompt = null
                    repo.openPermissionSettings(context, "usageAccess", returnRoute = "focus")
                },
                onDismiss = { pendingJitPrompt = null },
                allowSkipLabel = "Start Focus Without Usage Access",
                onSkip = {
                    pendingJitPrompt = null
                    repo.startQuickFocus(pendingFocusDurationMin.coerceAtLeast(1))
                }
            )
        }
        "study_dnd" -> {
            JustInTimePermissionSheet(
                title = "Do Not Disturb Access Required",
                featureName = "Study Mode",
                reason = "Allows Study Mode to silence incoming alert sounds automatically during focus intervals.",
                privacyNote = "Only toggles DND mode during active study intervals.",
                icon = CyberIcons.Dnd,
                onGrant = {
                    pendingJitPrompt = null
                    repo.openPermissionSettings(context, "dnd", returnRoute = "focus")
                },
                onDismiss = { pendingJitPrompt = null },
                allowSkipLabel = "Launch Study Without Auto-DND",
                onSkip = {
                    pendingJitPrompt = null
                    repo.startStudySession(studyFocusMins, studyBreakMins, studyRounds)
                }
            )
        }
        "notif_suppress" -> {
            JustInTimePermissionSheet(
                title = "Notification Access Required",
                featureName = "Notification Suppressor",
                reason = "Automatically hides distracting notifications from blocked apps while Focus, Study, or Prayer Mode is active.",
                privacyNote = "Never reads, logs, or transmits message contents.",
                icon = CyberIcons.NotificationsOff,
                onGrant = {
                    pendingJitPrompt = null
                    repo.requestNotificationAccess(context, returnRoute = "focus")
                },
                onDismiss = { pendingJitPrompt = null }
            )
        }
    }

    // ==========================================
    // Add / Edit Schedule Dialog
    // ==========================================
    if (showAddOrEditSchedule) {
        DisposableEffect(Unit) {
            GlassBackdropState.push()
            onDispose { GlassBackdropState.pop() }
        }
    Dialog(
        onDismissRequest = { showAddOrEditSchedule = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DimmedPopupScrim(
            onDismissRequest = { showAddOrEditSchedule = false },
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp)
        ) {
            AccentGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {},
                cornerRadius = 24.dp
            ) {
                    // Title Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (editingSchedule != null) "Edit Schedule" else "New Schedule",
                            color = NordicColors.TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { showAddOrEditSchedule = false }) {
                            Icon(CyberIcons.Close, contentDescription = "Close", tint = NordicColors.TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Name Field
                    Text(text = "Schedule Name", color = NordicColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CanvasBg)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        if (scheduleFormLabel.isEmpty()) {
                            Text(text = "e.g. Bedtime, Deep Work", color = NordicColors.TextSecondary.copy(alpha = 0.6f), fontSize = 13.sp)
                        }
                        BasicTextField(
                            value = scheduleFormLabel,
                            onValueChange = { scheduleFormLabel = it },
                            textStyle = TextStyle(color = NordicColors.TextPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(NordicColors.AccentPrimary),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Start & End Time Pickers (12:00 AM converts to 0)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Starts", color = NordicColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NordicColors.CanvasBg)
                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        TimePickerDialog(
                                            context,
                                            { _, hourOfDay, minute ->
                                                scheduleFormStartMin = hourOfDay * 60 + minute
                                            },
                                            scheduleFormStartMin / 60,
                                            scheduleFormStartMin % 60,
                                            false
                                        ).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = clock12(scheduleFormStartMin),
                                    color = NordicColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "Ends", color = NordicColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NordicColors.CanvasBg)
                                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                                    .clickable {
                                        TimePickerDialog(
                                            context,
                                            { _, hourOfDay, minute ->
                                                scheduleFormEndMin = hourOfDay * 60 + minute
                                            },
                                            scheduleFormEndMin / 60,
                                            scheduleFormEndMin % 60,
                                            false
                                        ).show()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = clock12(scheduleFormEndMin),
                                    color = NordicColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Window: ${formatDuration(scheduleFormStartMin, scheduleFormEndMin)}",
                        color = NordicColors.AccentPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    // Days of Week
                    Text(text = "Days of Week", color = NordicColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf(1 to "M", 2 to "T", 3 to "W", 4 to "T", 5 to "F", 6 to "S", 7 to "S").forEach { (dow, ch) ->
                            val isSel = scheduleFormDays.contains(dow)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (isSel) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                                    .border(1.dp, if (isSel) NordicColors.AccentPrimary else NordicColors.HairlineBorder, CircleShape)
                                    .clickable {
                                        scheduleFormDays = if (isSel) {
                                            if (scheduleFormDays.size > 1) scheduleFormDays - dow else scheduleFormDays
                                        } else {
                                            scheduleFormDays + dow
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = ch,
                                    color = if (isSel) Color.White else NordicColors.TextSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Select Allowed Apps Button
                    Btn(
                        label = "Select Allowed Apps (${scheduleFormAllowedApps.size} selected)",
                        icon = CyberIcons.Apps,
                        onClick = { showScheduleFormAppPicker = true },
                        kind = BtnKind.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    // Actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccentGlassSecondaryButton(
                            text = "Cancel",
                            onClick = { showAddOrEditSchedule = false },
                            modifier = Modifier.weight(1f)
                        )
                        AccentGlassPrimaryButton(
                            text = "Save Schedule",
                            onClick = {
                                val label = scheduleFormLabel.ifBlank { "Focus Window" }
                                if (editingSchedule != null) {
                                    repo.updateSchedule(
                                        id = editingSchedule!!.id,
                                        label = label,
                                        startMin = scheduleFormStartMin,
                                        endMin = scheduleFormEndMin,
                                        enabled = editingSchedule!!.enabled,
                                        allowedApps = scheduleFormAllowedApps,
                                        daysOfWeek = scheduleFormDays
                                    )
                                } else {
                                    repo.addSchedule(
                                        label = label,
                                        startMin = scheduleFormStartMin,
                                        endMin = scheduleFormEndMin,
                                        allowedApps = scheduleFormAllowedApps,
                                        daysOfWeek = scheduleFormDays
                                    )
                                }
                                showAddOrEditSchedule = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    // Modal App Picker for Schedule Form
    if (showScheduleFormAppPicker) {
        ScheduleAppPickerDialog(
            title = "Allowed Apps for Schedule",
            initialAllowed = scheduleFormAllowedApps,
            allApps = apps,
            isLocked = false,
            unlockTargetMs = 0L,
            onToggleApp = { pkg ->
                scheduleFormAllowedApps = if (scheduleFormAllowedApps.contains(pkg)) {
                    scheduleFormAllowedApps - pkg
                } else {
                    scheduleFormAllowedApps + pkg
                }
            },
            onAbortUnlock = {},
            onDismiss = { showScheduleFormAppPicker = false }
        )
    }

    // Modal App Picker for Existing Schedule Card Quick Tap
    editingScheduleForApps?.let { sched ->
        val schedLockKey = "sched_apps_${sched.id}"
        val unlockTarget = BlockerStore.settingUnlockTarget(context, schedLockKey)
        val isLocked = sched.isRunningAt() || protection.isActive
        ScheduleAppPickerDialog(
            title = "Allowed Apps — ${sched.label}",
            initialAllowed = sched.allowedPackages,
            allApps = apps,
            isLocked = isLocked,
            unlockTargetMs = unlockTarget,
            onToggleApp = { pkg ->
                repo.toggleScheduleAllowedApp(sched.id, pkg)
            },
            onAbortUnlock = {
                repo.cancelScheduleAppsUnlock(sched.id)
            },
            onDismiss = { editingScheduleForApps = null }
        )
    }
}

@Composable
fun ScheduleAppPickerDialog(
    title: String,
    initialAllowed: Set<String>,
    allApps: List<AppItem>,
    isLocked: Boolean,
    unlockTargetMs: Long,
    onToggleApp: (String) -> Unit,
    onAbortUnlock: () -> Unit,
    onDismiss: () -> Unit,
    nowMillis: Long = 0L
) {
    var searchQuery by remember { mutableStateOf("") }
    var tabIndex by remember { mutableStateOf(0) } // 0: User, 1: System, 2: All

    DisposableEffect(Unit) {
        GlassBackdropState.push()
        onDispose { GlassBackdropState.pop() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        DimmedPopupScrim(
            onDismissRequest = onDismiss,
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
                .padding(16.dp)
        ) {
            AccentGlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {},
                cornerRadius = 24.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = NordicColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${initialAllowed.size} apps permitted during schedule",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(CyberIcons.Close, contentDescription = "Close", tint = NordicColors.TextSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Locked or Ticking Countdown Banner
                if (unlockTargetMs > 0L) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.AlertMuted, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(CyberIcons.Lock, contentDescription = null, tint = NordicColors.AlertMuted, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            LiveCountdownText(
                                targetEpochMs = unlockTargetMs,
                                prefix = "Modifying apps unlocking in ",
                                color = NordicColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(NordicColors.AlertMuted.copy(alpha = 0.14f))
                                .border(1.dp, NordicColors.AlertMuted.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .clickable { onAbortUnlock() }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Abort",
                                color = NordicColors.AlertMuted,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                } else if (isLocked) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(CyberIcons.Lock, contentDescription = null, tint = NordicColors.AlertMuted, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Adding new apps requires countdown while active/protected",
                                color = NordicColors.AlertMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                // 3 Tabs: User Apps | System Apps | All Apps
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("User Apps", "System Apps", "All Apps").forEachIndexed { idx, tabTitle ->
                        val selected = tabIndex == idx
                        ClayPill(
                            label = tabTitle,
                            tone = if (selected) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
                            small = true,
                            onClick = { tabIndex = idx },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Search box
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NordicColors.CanvasBg)
                        .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    if (searchQuery.isEmpty()) {
                        Text(text = "Search apps to allow...", color = NordicColors.TextSecondary, fontSize = 12.5.sp)
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        textStyle = TextStyle(color = NordicColors.TextPrimary, fontSize = 12.5.sp),
                        cursorBrush = SolidColor(NordicColors.AccentPrimary),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                val filtered = remember(allApps, searchQuery, tabIndex, initialAllowed) {
                    val q = searchQuery.trim().lowercase()
                    val base = when (tabIndex) {
                        0 -> allApps.filter { !it.isSystem }
                        1 -> allApps.filter { it.isSystem }
                        else -> allApps
                    }
                    base.filter { q.isEmpty() || it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
                        .sortedWith(
                            compareByDescending<AppItem> { initialAllowed.contains(it.packageName) }
                                .thenBy { it.label.lowercase() }
                        )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.packageName }, contentType = { "app_row" }) { app ->
                        val isSettingsLocked = com.blocker.SystemExemptions.isFocusLockedSettingsPackagePure(app.packageName)
                        val isAllowed = !isSettingsLocked && initialAllowed.contains(app.packageName)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                AppIconView(
                                    drawable = app.icon,
                                    packageName = app.packageName,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = app.label,
                                            color = NordicColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isSettingsLocked) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            StatusPillBadge(label = "System Locked", tone = BadgeTone.DANGER, small = true)
                                        } else if (app.isSystem) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            StatusPillBadge(label = "System", tone = BadgeTone.ACCENT, small = true)
                                        }
                                    }
                                    Text(
                                        text = app.packageName,
                                        color = NordicColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                            NordicSwitch(
                                checked = isAllowed,
                                enabled = !isSettingsLocked,
                                onCheckedChange = { onToggleApp(app.packageName) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                AccentGlassPrimaryButton(
                    text = "Done",
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun HoldToEndStudyButton(
    onEndConfirmed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val holdDurationMs = StudyModeEmergencyState.HOLD_TO_END_STUDY_DURATION_MS
    var isHolding by remember { mutableStateOf(false) }
    var holdStartElapsedMs by remember { mutableLongStateOf(0L) }
    var holdElapsedMs by remember { mutableLongStateOf(0L) }
    var lastHapticSec by remember { mutableIntStateOf(-1) }
    val currentOnEndConfirmed by rememberUpdatedState(onEndConfirmed)

    LaunchedEffect(isHolding, holdStartElapsedMs) {
        if (!isHolding) {
            holdElapsedMs = 0L
            lastHapticSec = -1
            return@LaunchedEffect
        }
        while (isHolding) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = (now - holdStartElapsedMs).coerceAtLeast(0L)
            holdElapsedMs = elapsed
            val secTick = (elapsed / 1000L).toInt()
            if (secTick != lastHapticSec && elapsed < holdDurationMs) {
                lastHapticSec = secTick
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            if (StudyModeEmergencyState.didCompleteEndStudyHold(elapsed)) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                isHolding = false
                holdElapsedMs = 0L
                currentOnEndConfirmed()
                break
            }
            delay(16L)
        }
    }

    val progress = StudyModeEmergencyState.holdProgressFraction(holdElapsedMs)
    val remainingSec = ((holdDurationMs - holdElapsedMs + 999L) / 1000L).coerceIn(1L, 5L)
    val label = if (isHolding) "Hold ${remainingSec}s..." else "Hold 5s to End Study Mode"
    val borderColor = if (isHolding) {
        NordicColors.AlertDanger.copy(alpha = 0.72f)
    } else {
        NordicColors.HairlineBorder
    }

    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(NordicColors.CardSurfaceSecondary)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    holdStartElapsedMs = SystemClock.elapsedRealtime()
                    holdElapsedMs = 0L
                    isHolding = true
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        isHolding = false
                        holdElapsedMs = 0L
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress)
                    .align(Alignment.CenterStart)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFF9F1239).copy(alpha = 0.78f),
                                NordicColors.AlertDanger.copy(alpha = 0.88f)
                            )
                        )
                    )
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Icon(
                imageVector = CyberIcons.Stop,
                contentDescription = null,
                tint = if (isHolding) NordicColors.OnAccentPrimary else NordicColors.AlertMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = if (isHolding) NordicColors.OnAccentPrimary else NordicColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FocusStatusHeroCard(
    focus: FocusState,
    isManualActive: Boolean,
    activeSchedule: FocusSchedule?,
    activePrayer: PrayerSlot?,
    jumuahEnabled: Boolean,
    onStopFocus: () -> Unit,
    onCancelUnlock: () -> Unit,
    onManagePrayer: () -> Unit,
    onStopWaitExpired: () -> Unit
) {
    val context = LocalContext.current
    val focusEndTimeMillis = remember(focus.focusUntil, activeSchedule, activePrayer, isManualActive) {
        when {
            isManualActive -> com.blocker.BlockerStore.normalizeEpochMillis(focus.focusUntil)
                .takeIf { it > System.currentTimeMillis() }
                ?: com.blocker.BlockerStore.getAuthoritativeFocusEndTimeMillis(context)
            activeSchedule != null -> System.currentTimeMillis() + activeSchedule.getRemainingMillisNow()
            else -> System.currentTimeMillis() + (activePrayer?.getRemainingMillisNow(LocalDateTime.now(), jumuahEnabled) ?: 0L)
        }
    }
    var remainingFocusMs by remember(focusEndTimeMillis) {
        mutableLongStateOf(com.blocker.BlockerStore.computeRemainingMs(focusEndTimeMillis))
    }
    var pendingUnlockRemMs by remember(focus.pendingUnlockUntil) {
        mutableLongStateOf(
            if (focus.pendingUnlockUntil > 0L) com.blocker.FocusStopController.getStopWaitRemainingMs(context)
            else 0L
        )
    }
    LaunchedEffect(focusEndTimeMillis, focus.pendingUnlockUntil) {
        while (isActive) {
            remainingFocusMs = com.blocker.BlockerStore.computeRemainingMs(focusEndTimeMillis)
            if (focus.pendingUnlockUntil > 0L) {
                val rem = com.blocker.FocusStopController.getStopWaitRemainingMs(context)
                pendingUnlockRemMs = rem
                if (rem <= 0L) {
                    onStopWaitExpired()
                    break
                }
                delay(250L)
            } else {
                delay(1000L)
            }
        }
    }
    val remainingSec = (remainingFocusMs / 1000L).coerceAtLeast(0L)

    val timeStr = formatHms(remainingSec)
    val finishClock = when {
        focusEndTimeMillis > 0L -> formatClockTime(focusEndTimeMillis)
        activeSchedule != null -> clock12(activeSchedule.endMin)
        else -> activePrayer?.let { clock12(it.endTotalMinutes()) } ?: ""
    }
    val sessionSubtitle = when {
        isManualActive -> "Manual Session"
        activeSchedule != null -> "Schedule: ${activeSchedule.label}"
        else -> "Prayer: ${activePrayer?.nameEn ?: "Salah"}"
    }

    NordicFoliageHeroCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StatusPillBadge(
                label = "FOCUS SESSION ACTIVE",
                tone = BadgeTone.ACCENT,
                breathing = true,
                icon = CyberIcons.Focus
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = sessionSubtitle,
                color = NordicColors.TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(modifier = Modifier.height(14.dp))

            NordicArcGauge(
                progress = (remainingSec % 3600L).toFloat() / 3600f,
                size = 175.dp
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = timeStr,
                        color = NordicColors.TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        letterSpacing = 1.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Remaining Time",
                        color = NordicColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Runs until $finishClock",
                        color = NordicColors.AccentPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Only essential allowed apps are accessible",
                color = NordicColors.TextSecondary,
                fontSize = 12.sp
            )

            val hasPendingUnlock = focus.pendingUnlockUntil > 0L
            val unlockRemMs = pendingUnlockRemMs.coerceAtLeast(0L)
            if (hasPendingUnlock) {
                val totalSec = ((unlockRemMs + 999L) / 1000L).coerceAtLeast(1L)
                val unlockTimeStr = formatHms(totalSec)
                Spacer(modifier = Modifier.height(14.dp))
                StatusPillBadge(
                    label = "Unlocking in $unlockTimeStr",
                    tone = BadgeTone.WARN,
                    breathing = true,
                    icon = CyberIcons.Clock
                )
                Spacer(modifier = Modifier.height(10.dp))
                Btn(
                    label = "Cancel Unlock",
                    icon = CyberIcons.Close,
                    onClick = onCancelUnlock,
                    kind = BtnKind.GHOST
                )
            } else if (!isManualActive && activeSchedule == null && activePrayer != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Btn(
                    label = "Manage in Prayer Tab",
                    icon = CyberIcons.Clock,
                    onClick = onManagePrayer,
                    kind = BtnKind.SECONDARY
                )
            } else {
                Spacer(modifier = Modifier.height(16.dp))
                Btn(
                    label = "Stop Focus Mode",
                    icon = CyberIcons.Stop,
                    onClick = onStopFocus,
                    kind = BtnKind.SECONDARY
                )
            }
        }
    }
}
