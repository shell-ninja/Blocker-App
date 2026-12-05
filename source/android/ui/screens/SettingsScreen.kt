package com.blocker.ui.screens

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.blocker.BlockerAccessibilityService
import com.blocker.BlockerDeviceAdminReceiver
import com.blocker.MainActivity
import com.blocker.PermissionFlowTracker
import com.blocker.data.BlockerBackupManager
import com.blocker.engine.tamper.AccessibilityPauseController
import com.blocker.engine.tamper.AccessibilityPauseState
import androidx.compose.ui.text.style.TextOverflow
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.blocker.BlockerStore
import com.blocker.DebuggingUnlockGate
import com.blocker.MonotonicClockGuard
import com.blocker.R
import com.blocker.TypingChallengeEngine
import com.blocker.data.BlockerRepository
import com.blocker.data.BrowserWhitelistState
import com.blocker.ui.components.*
import com.blocker.ui.theme.*

private fun formatCountdown(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return String.format("%02d:%02d:%02d", h, m, s)
}

private object ContactMeHelper {
    private const val ENCODED_NUMBER = "ODgwMTQwMTUyNDM5Mg=="
    private const val PREFILL_MESSAGE =
        "Hey there!\n\nI'm using your *Blocker App* and _it's really good_. I would like to discuss a few things about the app.\n\n_Please reply whenever you are free._"

    /** Opens WhatsApp (or fallback web wa.me link) without exposing the phone number in the UI. */
    fun openDeveloperWhatsApp(context: Context) {
        MainActivity.isLaunchingExternal = true
        val number = String(android.util.Base64.decode(ENCODED_NUMBER, android.util.Base64.NO_WRAP))
        val uri = Uri.parse("https://wa.me/$number?text=${Uri.encode(PREFILL_MESSAGE)}")

        val waPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in waPackages) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                runCatching { context.startActivity(intent) }
                return
            }
        }
        // Fallback to browser wa.me link if WhatsApp app is not installed
        val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }
    }
}

@Composable
fun SettingsScreen(
    repo: BlockerRepository,
    openDeviceOwnerSetup: Boolean = false,
    onDeviceOwnerSetupConsumed: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val protection by repo.protectionState.collectAsState()
    val securityLock by repo.securityLockState.collectAsState()
    val permissions by repo.permissionsState.collectAsState()
    val updateState by repo.updateState.collectAsState()
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    var showSetPasswordDialog by remember { mutableStateOf(false) }
    var showDisablePasswordDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showUpdateModal by remember { mutableStateOf(false) }
    var cacheStats by remember { mutableStateOf(repo.getCacheStats()) }

    val focus by repo.focusState.collectAsState()
    val study by repo.studyState.collectAsState()
    val browserWhitelist by repo.browserWhitelistState.collectAsState()
    LaunchedEffect(Unit) { repo.refreshBrowserWhitelist() }
    LaunchedEffect(openDeviceOwnerSetup) {
        if (openDeviceOwnerSetup) {
            kotlinx.coroutines.delay(120L)
            scrollState.animateScrollTo(scrollState.maxValue)
            onDeviceOwnerSetupConsumed()
        }
    }
    var backupStatusMessage by remember { mutableStateOf("") }
    var restoreUnlockTarget by remember {
        mutableStateOf(
            if (MonotonicClockGuard.hasTimer(context, "restore_backup")) 1L else 0L
        )
    }
    var currentEpochMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (isActive) {
            currentEpochMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        PermissionFlowTracker.isLaunchingPermissionIntent = false
        if (uri != null) {
            runCatching {
                val json = BlockerBackupManager.exportBackupJson(context)
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(json.toByteArray(Charsets.UTF_8))
                }
                backupStatusMessage = "Backup exported successfully"
            }.onFailure {
                backupStatusMessage = "Failed to export backup: ${it.localizedMessage}"
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        PermissionFlowTracker.isLaunchingPermissionIntent = false
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not read backup file")
                val res = BlockerBackupManager.restoreBackupJson(context, json)
                if (res.isSuccess) {
                    repo.refreshAll()
                    backupStatusMessage = "Settings restored successfully"
                } else {
                    backupStatusMessage = "Failed to restore: ${res.exceptionOrNull()?.message ?: "Invalid file"}"
                }
            }.onFailure {
                backupStatusMessage = "Failed to restore: ${it.localizedMessage}"
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        SectionHeader(
            title = "Hardware & Tamper Defense",
            icon = CyberIcons.ShieldCheck,
            subtitle = "Parental safety, 24-hour covenant lock, and hardware protection"
        )

        Spacer(modifier = Modifier.height(14.dp))

        // 1. Strict 24-Hour Delay Period Card
        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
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
                            imageVector = CyberIcons.Clock,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Protection Delay Period",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "24-Hour Fixed Covenant Timer",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                StatusPillBadge(label = "24h Locked", tone = BadgeTone.ACCENT, small = true)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Disarming protection or removing restrictions enforces a strict 24-hour waiting countdown. Instant bypass or shorter timers are permanently removed.",
                color = NordicColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 2. Parental Security & App Lock
        SectionHeader(
            title = "Parental & Child Safety Lock",
            icon = CyberIcons.Lock,
            subtitle = "Restricts children from opening the app, modifying filters, or changing settings"
        )

        Spacer(modifier = Modifier.height(10.dp))

        NordicMicroGridCard(
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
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
                            imageVector = CyberIcons.Lock,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Master Password Lock",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (securityLock.isParentLockEnabled) "App locked with strong password" else "Requires parent password to open app",
                            color = if (securityLock.isParentLockEnabled) NordicColors.AccentPrimary else NordicColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
                NordicSwitch(
                    checked = securityLock.isParentLockEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            showSetPasswordDialog = true
                        } else {
                            showDisablePasswordDialog = true
                        }
                    }
                )
            }

            if (securityLock.isParentLockEnabled) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Btn(
                        label = "Change Password",
                        icon = CyberIcons.Lock,
                        onClick = { showChangePasswordDialog = true },
                        kind = BtnKind.SECONDARY,
                        modifier = Modifier.weight(1f)
                    )
                    Btn(
                        label = "Lock App Now",
                        icon = CyberIcons.Lock,
                        onClick = { repo.lockApp() },
                        kind = BtnKind.GHOST,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 3. Hardware & System Defense
        SectionHeader(
            title = "Hardware & Admin Protection",
            icon = CyberIcons.ShieldCheck,
            subtitle = "Low-level system enforcement preventing circumvention and background termination"
        )

        Spacer(modifier = Modifier.height(10.dp))

        // One-tap Unrestricted Battery Button
        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Power,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Unrestricted Battery",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (permissions.batteryOptimizationsIgnored) "Exemption active — system cannot kill service" else "OEM battery optimization may stop protection",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                StatusPillBadge(
                    label = if (permissions.batteryOptimizationsIgnored) "Exempted" else "Optimized",
                    tone = if (permissions.batteryOptimizationsIgnored) BadgeTone.OK else BadgeTone.WARN,
                    small = true
                )
            }

            if (!permissions.batteryOptimizationsIgnored) {
                Spacer(modifier = Modifier.height(12.dp))
                Btn(
                    label = "Grant Unrestricted Battery",
                    icon = CyberIcons.Check,
                    onClick = { repo.openPermissionSettings(context, "battery", returnRoute = "settings") },
                    kind = BtnKind.PRIMARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Device Administrator Card
        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.ShieldCheck,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Device Administrator",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (permissions.deviceAdmin) "Admin active — uninstall attempts are guarded" else "Activate to prevent tampering and instant uninstall",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
                StatusPillBadge(
                    label = if (permissions.deviceAdmin) "Active" else "Inactive",
                    tone = if (permissions.deviceAdmin) BadgeTone.OK else BadgeTone.WARN,
                    small = true
                )
            }

            if (!permissions.deviceAdmin) {
                val deviceAdminLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) {
                    PermissionFlowTracker.clearGrantWindow()
                    com.blocker.PermissionAutoReturnMonitor.cancel()
                    repo.refreshPermissions()
                    if (com.blocker.PermissionAutoReturnMonitor.isPermissionGranted(context, com.blocker.PermissionType.DEVICE_ADMIN)) {
                        com.blocker.PermissionAutoReturnMonitor.reportGrantedFeedback(com.blocker.PermissionType.DEVICE_ADMIN)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Btn(
                    label = "Set Device Admin",
                    icon = CyberIcons.ShieldCheck,
                    onClick = {
                        PermissionFlowTracker.beginFeatureGrant(com.blocker.AllowedGrantType.DEVICE_ADMIN)
                        val adminComponent = ComponentName(context, BlockerDeviceAdminReceiver::class.java)
                        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                            putExtra(
                                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "Blocker requires Device Administrator permission to prevent unauthorized uninstallation while protection is active."
                            )
                        }
                        val ok = runCatching {
                            deviceAdminLauncher.launch(intent)
                            true
                        }.getOrDefault(false)
                        if (!ok) {
                            repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "settings")
                        }
                    },
                    kind = BtnKind.PRIMARY,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Prevent Power Off
        PreventPowerOffCard(
            preventPowerOff = protection.preventPowerOff,
            powerShieldCooldownUntil = protection.powerShieldCooldownUntil,
            onCheckedChange = { repo.setPreventPowerOff(it) },
            onCancelCooldown = { repo.cancelPowerOffCooldown() }
        )

        val pauseState by AccessibilityPauseState.stateFlow.collectAsState()
        LaunchedEffect(Unit) { AccessibilityPauseState.load(context) }

        if (pauseState.allowTempPauseOptIn) {
            Spacer(modifier = Modifier.height(10.dp))
            var remainingPauseMs by remember {
                mutableLongStateOf(AccessibilityPauseState.getRemainingPauseMs(context))
            }
            var showConfirmFilteringPause by remember { mutableStateOf(false) }

            LaunchedEffect(pauseState.pauseUntilEpochMs) {
                remainingPauseMs = AccessibilityPauseState.getRemainingPauseMs(context)
                while (remainingPauseMs > 0L) {
                    delay(1000L)
                    remainingPauseMs = AccessibilityPauseState.getRemainingPauseMs(context)
                }
            }

            val isPaused = remainingPauseMs > 0L
            val remainingSec = (remainingPauseMs.coerceAtLeast(0L) / 1000L)
            val formattedCountdown = String.format(Locale.US, "%02d:%02d", remainingSec / 60L, remainingSec % 60L)

            Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "BANKING APP COMPATIBILITY",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp,
                        color = Color(0xFFA78BFA)
                    )
                    Text(
                        text = "10-Minute Filtering Pause",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF5F3FF),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )

                    when {
                        isPaused -> {
                            Text(
                                text = "Filtering Paused • $formattedCountdown — Uninstall & Anti-Tamper Active",
                                fontSize = 12.5.sp,
                                color = Color(0xFF34D399),
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                            )
                            Tactile3DButton(
                                text = "Resume Filtering Now",
                                onClick = {
                                    AccessibilityPauseController.cancelFilteringPause(context)
                                    remainingPauseMs = 0L
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        else -> {
                            Text(
                                text = "Temporarily pauses website, keyword, and app filtering for 10 minutes. Accessibility Service and uninstall protection remain active.",
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                color = Color(0xFF9E94C4)
                            )
                            Tactile3DButton(
                                text = "Pause Filtering for 10 Minutes",
                                onClick = { showConfirmFilteringPause = true },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            if (showConfirmFilteringPause) {
                GlassModalBottomSheet(onDismissRequest = { showConfirmFilteringPause = false }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF8B5CF6).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.Shield,
                                contentDescription = null,
                                tint = Color(0xFFC4B5FD),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pause Content Filtering?",
                                color = Color(0xFFF6F4FF),
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "10-Minute Banking Compatibility Window",
                                color = Color(0xFFA78BFA),
                                fontSize = 12.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Temporarily pauses website, keyword, and app filtering for 10 minutes. Accessibility Service and uninstall protection remain active.",
                        color = Color(0xFFCFC7E8),
                        fontSize = 13.sp,
                        lineHeight = 18.5.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccentGlassSecondaryButton(
                            text = "Cancel",
                            onClick = { showConfirmFilteringPause = false },
                            modifier = Modifier.weight(1f)
                        )
                        AccentGlassPrimaryButton(
                            text = "Pause 10m",
                            onClick = {
                                AccessibilityPauseController.startTenMinutePause(context)
                                remainingPauseMs = AccessibilityPauseState.getRemainingPauseMs(context)
                                showConfirmFilteringPause = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Browser Whitelisting ("Approved Browsers" 3D Card)
        BrowserWhitelistCard(
            state = browserWhitelist,
            onToggleEnforcement = { repo.toggleBrowserWhitelistEnforcement(it) },
            onCancelEnforcementUnlock = { repo.cancelBrowserWhitelistEnforcementUnlock() },
            onToggleBrowser = { pkg, approve -> repo.toggleApprovedBrowser(pkg, approve) },
            onCancelBrowserUnlock = { pkg -> repo.cancelBrowserApprovalUnlock(pkg) }
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Background & RAM Protection (Universal across all Android OEMs)
        BackgroundSurvivalCard()

        Spacer(modifier = Modifier.height(16.dp))

        // Nuclear Protection (Device Owner)
        DeviceOwnerSetupCard(
            repo = repo,
            isProtectionLocked = protection.isActive || focus.active || study.active,
            isProtectionActive = protection.isActive,
            expandByDefault = openDeviceOwnerSetup
        )

        Spacer(modifier = Modifier.height(16.dp))

        // 4. Popup Language
        SectionHeader(
            title = "Warning Language",
            icon = CyberIcons.Web,
            subtitle = "Language used in religious reminders and covenant alerts"
        )

        Spacer(modifier = Modifier.height(10.dp))

        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val isBn = protection.popupLanguage == "bn"
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (!isBn) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                        .border(1.dp, if (!isBn) NordicColors.AccentPrimary else NordicColors.HairlineBorder, RoundedCornerShape(12.dp))
                        .clickable { repo.setPopupLanguage("en") }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "English",
                        color = if (!isBn) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isBn) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                        .border(1.dp, if (isBn) NordicColors.AccentPrimary else NordicColors.HairlineBorder, RoundedCornerShape(12.dp))
                        .clickable { repo.setPopupLanguage("bn") }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "বাংলা (Bengali)",
                        color = if (isBn) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Backup & Restore Card
        SectionHeader(
            title = "Backup & Restore Configuration",
            icon = CyberIcons.Download,
            subtitle = "Export or restore blocked apps, schedules, prayer slots, and safety configurations"
        )

        Spacer(modifier = Modifier.height(10.dp))

        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Save all settings to a JSON backup file or restore previously saved configurations. Guarded by covenant timer when protection or focus is active.",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                // Restore Unlock Countdown (Monotonic Anti-Bypass Security Gate)
                if (restoreUnlockTarget > 0L) {
                    RestoreGateView(
                        onAbort = {
                            MonotonicClockGuard.cancelTimer(context, "restore_backup")
                            restoreUnlockTarget = 0L
                        },
                        onReady = {
                            MonotonicClockGuard.cancelTimer(context, "restore_backup")
                            restoreUnlockTarget = 0L
                            PermissionFlowTracker.isLaunchingPermissionIntent = true
                            MainActivity.isLaunchingExternal = true
                            importLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    )
                }

                // Two Side-by-Side Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left Button: Primary Royal Purple 0xFF8B5CF6
                    Button(
                        onClick = {
                            PermissionFlowTracker.isLaunchingPermissionIntent = true
                            MainActivity.isLaunchingExternal = true
                            val todayStr = java.time.LocalDate.now().toString()
                            exportLauncher.launch("blocker-backup-$todayStr.json")
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6)),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.Download,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Backup Settings",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Right Button: Outlined 0xFF1B1536 with 1.dp 0xFF4C3B87 border
                    Surface(
                        onClick = {
                            val isGuarded = protection.isActive || focus.active || study.active
                            if (!isGuarded) {
                                PermissionFlowTracker.isLaunchingPermissionIntent = true
                                MainActivity.isLaunchingExternal = true
                                importLauncher.launch(arrayOf("application/json", "*/*"))
                            } else {
                                val delayMs = BlockerStore.resolveUnlockDelayDurationMs(context)
                                MonotonicClockGuard.startTimer(context, "restore_backup", delayMs)
                                restoreUnlockTarget = SystemClock.elapsedRealtime().coerceAtLeast(1L)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF1B1536),
                        border = BorderStroke(1.dp, Color(0xFF4C3B87)),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.Refresh,
                                contentDescription = null,
                                tint = Color(0xFFA78BFA),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Restore Backup",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFF5F3FF),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                if (backupStatusMessage.isNotBlank()) {
                    Text(
                        text = backupStatusMessage,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (backupStatusMessage.contains("successfully", ignoreCase = true)) Color(0xFF34D399) else Color(0xFFEF4444)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 5. App Updates & About Card
        SectionHeader(
            title = "App Updates & About",
            icon = CyberIcons.Shield,
            subtitle = "Direct GitHub release delivery, build version & cache"
        )

        Spacer(modifier = Modifier.height(10.dp))

        NordicMicroGridCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Download,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "App Updates",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Direct GitHub release delivery & in-app updater",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }

                if (updateState.hasUpdate) {
                    StatusPillBadge(
                        label = "New update",
                        tone = BadgeTone.WARN,
                        breathing = true
                    )
                } else if (updateState.release != null) {
                    StatusPillBadge(
                        label = "Up to date",
                        tone = BadgeTone.OK,
                        icon = CyberIcons.Check
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Installed Version
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Installed Version", color = NordicColors.TextSecondary, fontSize = 12.5.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Version ${com.blocker.BuildConfig.VERSION_NAME}",
                        color = NordicColors.TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (com.blocker.BuildConfig.DEBUG) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFF59E0B).copy(alpha = 0.2f))
                                .border(0.8.dp, Color(0xFFF59E0B).copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Debug",
                                color = Color(0xFFFBBF24),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Latest GitHub Release
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Latest GitHub Release", color = NordicColors.TextSecondary, fontSize = 12.5.sp)
                val relText = when {
                    updateState.checking -> "Checking..."
                    updateState.release != null -> updateState.release!!.tagName
                    else -> "Not checked yet"
                }
                Text(
                    text = relText,
                    color = if (updateState.hasUpdate) NordicColors.AlertMuted else NordicColors.AccentPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Download Cache
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Download Cache", color = NordicColors.TextSecondary, fontSize = 12.5.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val cacheMb = if (cacheStats.second > 0L) {
                        String.format("%.1f MB (%d file%s)", cacheStats.second / (1024f * 1024f), cacheStats.first, if (cacheStats.first > 1) "s" else "")
                    } else {
                        "Clean (0 MB)"
                    }
                    Text(text = cacheMb, color = NordicColors.TextSecondary, fontSize = 12.sp)
                    if (cacheStats.first > 0) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(NordicColors.CardSurfaceHero)
                                .border(1.dp, NordicColors.AlertMuted.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                                .clickable {
                                    repo.clearUpdateCache()
                                    cacheStats = repo.getCacheStats()
                                }
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(text = "Clear", color = NordicColors.AlertMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (updateState.error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = updateState.error!!,
                    color = NordicColors.AlertMuted,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (updateState.hasUpdate) {
                    Btn(
                        label = "View & Install",
                        icon = CyberIcons.Download,
                        onClick = { showUpdateModal = true },
                        kind = BtnKind.PRIMARY,
                        compact = true,
                        modifier = Modifier.weight(1.25f)
                    )
                    Btn(
                        label = if (updateState.checking) "Checking..." else "Check Again",
                        icon = CyberIcons.Refresh,
                        enabled = !updateState.checking,
                        onClick = { repo.checkForUpdates(true) },
                        kind = BtnKind.GHOST,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Btn(
                        label = if (updateState.checking) "Checking..." else "Check Updates",
                        icon = if (updateState.checking) CyberIcons.Refresh else CyberIcons.Clock,
                        enabled = !updateState.checking,
                        onClick = { repo.checkForUpdates(true) },
                        kind = BtnKind.PRIMARY,
                        compact = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (updateState.release != null) {
                        Btn(
                            label = "Release Notes",
                            icon = CyberIcons.Book,
                            onClick = { showUpdateModal = true },
                            kind = BtnKind.GHOST,
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Source Code Button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(NordicColors.CardSurface)
                .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(16.dp))
                .clickable {
                    runCatching {
                        MainActivity.isLaunchingExternal = true
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/shell-ninja/Blocker-App"))
                        context.startActivity(intent)
                    }
                }
                .padding(vertical = 12.dp, horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(imageVector = CyberIcons.Code, contentDescription = null, tint = NordicColors.AccentPrimary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Source Code", color = NordicColors.TextPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(imageVector = CyberIcons.OpenInNew, contentDescription = null, tint = NordicColors.TextSecondary, modifier = Modifier.size(14.dp))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Support & Feedback Card (WhatsApp Contact Me)
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "SUPPORT & FEEDBACK",
                color = Color(0xFFA78BFA),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Have feedback, feature ideas, or found a bug? Message the developer directly on WhatsApp.",
                color = Color(0xFF9E94C4),
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            val btnShape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        shadowElevation = 10.dp.toPx()
                        shape = btnShape
                        clip = false
                        spotShadowColor = Color(0xFF25D366).copy(alpha = 0.35f)
                        ambientShadowColor = Color.Black.copy(alpha = 0.4f)
                    }
                    .clip(btnShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF172B27), Color(0xFF0E1B1B), Color(0xFF0A1116))
                        )
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFF25D366).copy(alpha = 0.65f), Color(0xFF1A6B4A).copy(alpha = 0.45f))
                        ),
                        shape = btnShape
                    )
                    .pressScaleClickable {
                        ContactMeHelper.openDeveloperWhatsApp(context)
                    }
                    .padding(vertical = 13.dp, horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_whatsapp),
                        contentDescription = "WhatsApp",
                        tint = Color(0xFF25D366),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Contact Me",
                        color = Color(0xFFF5F3FF),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Shell Ninja Author Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable {
                    runCatching {
                        MainActivity.isLaunchingExternal = true
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/shell-ninja"))
                        context.startActivity(intent)
                    }
                }
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.drawable.shell_ninja_logo),
                contentDescription = "Shell Ninja Logo",
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .border(1.dp, NordicColors.HairlineBorder, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Developed by Shell Ninja",
                color = NordicColors.AccentPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = CyberIcons.OpenInNew,
                contentDescription = null,
                tint = NordicColors.TextSecondary,
                modifier = Modifier.size(12.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Version Footer
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher),
                contentDescription = "Blocker Icon",
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Spacer(modifier = Modifier.width(7.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Blocker • Version ${com.blocker.BuildConfig.VERSION_NAME}",
                    color = NordicColors.TextSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
                if (com.blocker.BuildConfig.DEBUG) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFFF59E0B).copy(alpha = 0.18f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "Debug",
                            color = Color(0xFFFBBF24),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
    }

    // --- Dialog for Update Release Notes & Download ---
    if (showUpdateModal && updateState.release != null) {
        UpdateModal(
            updateState = updateState,
            onDismiss = { showUpdateModal = false },
            onDownloadAndInstall = {
                repo.downloadAndInstallUpdate()
                cacheStats = repo.getCacheStats()
            },
            onOpenSettings = {
                repo.openInstallSettings()
            },
            canInstall = repo.canRequestPackageInstalls()
        )
    }

    // --- Dialogs for Password Management ---

    if (showSetPasswordDialog) {
        SetPasswordDialog(
            title = "Set Master Password",
            subtitle = "Create a strong master password to lock Blocker controls and protect against bypass",
            onDismiss = { showSetPasswordDialog = false },
            onConfirm = { pass ->
                repo.setParentPassword(pass)
                showSetPasswordDialog = false
            }
        )
    }

    if (showDisablePasswordDialog) {
        ConfirmPasswordDialog(
            title = "Disable Parental Lock",
            subtitle = "Enter your current master password to remove password protection",
            confirmLabel = "Disable Lock",
            onDismiss = { showDisablePasswordDialog = false },
            onConfirm = { currentPass ->
                val ok = repo.setParentLockEnabled(false, currentPass)
                if (ok) showDisablePasswordDialog = false
                ok
            }
        )
    }

    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            onDismiss = { showChangePasswordDialog = false },
            onConfirm = { currentPass, newPass ->
                val ok = repo.changeParentPassword(currentPass, newPass)
                if (ok) showChangePasswordDialog = false
                ok
            }
        )
    }
}

@Composable
private fun SetPasswordDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var isPassVisible by remember { mutableStateOf(false) }

    val strength = remember(password) { BlockerStore.validatePasswordStrength(password) }
    val passwordsMatch = password.isNotEmpty() && password == confirmPassword

    AccentGlassDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NordicColors.CardSurfaceHero)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CyberIcons.Lock,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = title,
                        color = NordicColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Password Input
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = { Text("Enter strong password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isPassVisible = !isPassVisible }) {
                            Icon(
                                imageVector = if (isPassVisible) CyberIcons.EyeOff else CyberIcons.Eye,
                                contentDescription = null,
                                tint = NordicColors.TextSecondary
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Confirm Password Input
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    placeholder = { Text("Confirm password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = if (confirmPassword.isNotEmpty() && !passwordsMatch) NordicColors.AlertMuted else NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Strong Password Requirements
                Text(
                    text = "STRONG PASSWORD REQUIREMENTS:",
                    color = NordicColors.TextSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp
                )

                Spacer(modifier = Modifier.height(6.dp))

                PasswordCheckItem("Minimum 8 characters", strength.minLength)
                PasswordCheckItem("Uppercase letter (A-Z)", strength.hasUpper)
                PasswordCheckItem("Lowercase letter (a-z)", strength.hasLower)
                PasswordCheckItem("Number (0-9)", strength.hasDigit)
                PasswordCheckItem("Special character (!@#$%...)", strength.hasSpecial)
                if (confirmPassword.isNotEmpty()) {
                    PasswordCheckItem("Passwords match", passwordsMatch)
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentGlassSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    AccentGlassPrimaryButton(
                        text = "Save Password",
                        enabled = strength.isValid && passwordsMatch,
                        onClick = { onConfirm(password) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

@Composable
private fun PasswordCheckItem(label: String, passed: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(if (passed) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                .border(1.dp, if (passed) NordicColors.AccentPrimary else NordicColors.HairlineBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (passed) {
                Icon(
                    imageVector = CyberIcons.Check,
                    contentDescription = null,
                    tint = NordicColors.OnAccentPrimary,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = if (passed) NordicColors.TextPrimary else NordicColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (passed) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun ConfirmPasswordDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Boolean
) {
    var password by remember { mutableStateOf("") }
    var isPassVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    AccentGlassDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = title,
                    color = NordicColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        if (error) error = false
                    },
                    placeholder = { Text("Enter current password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isPassVisible = !isPassVisible }) {
                            Icon(
                                imageVector = if (isPassVisible) CyberIcons.EyeOff else CyberIcons.Eye,
                                contentDescription = null,
                                tint = NordicColors.TextSecondary
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                if (error) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Incorrect master password. Please try again.",
                        color = NordicColors.AlertMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentGlassSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    AccentGlassPrimaryButton(
                        text = confirmLabel,
                        destructive = true,
                        enabled = password.isNotEmpty(),
                        onClick = {
                            val ok = onConfirm(password)
                            if (!ok) error = true
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

@Composable
private fun ChangePasswordDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Boolean
) {
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmNewPassword by remember { mutableStateOf("") }
    var isPassVisible by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val strength = remember(newPassword) { BlockerStore.validatePasswordStrength(newPassword) }
    val passwordsMatch = newPassword.isNotEmpty() && newPassword == confirmNewPassword

    AccentGlassDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Change Master Password",
                    color = NordicColors.TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Enter current password and choose a new strong master password",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                // Current Password
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = {
                        currentPassword = it
                        errorMsg = null
                    },
                    placeholder = { Text("Current master password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                // New Password
                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        errorMsg = null
                    },
                    placeholder = { Text("New strong password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isPassVisible = !isPassVisible }) {
                            Icon(
                                imageVector = if (isPassVisible) CyberIcons.EyeOff else CyberIcons.Eye,
                                contentDescription = null,
                                tint = NordicColors.TextSecondary
                            )
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Confirm New Password
                OutlinedTextField(
                    value = confirmNewPassword,
                    onValueChange = {
                        confirmNewPassword = it
                        errorMsg = null
                    },
                    placeholder = { Text("Confirm new password", color = NordicColors.TextSecondary, fontSize = 13.sp) },
                    visualTransformation = if (isPassVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = NordicColors.CardSurfaceHero,
                        unfocusedContainerColor = NordicColors.CardSurfaceHero,
                        focusedBorderColor = if (confirmNewPassword.isNotEmpty() && !passwordsMatch) NordicColors.AlertMuted else NordicColors.AccentPrimary,
                        unfocusedBorderColor = NordicColors.HairlineBorder,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary
                    )
                )

                Spacer(modifier = Modifier.height(10.dp))

                PasswordCheckItem("Minimum 8 characters", strength.minLength)
                PasswordCheckItem("Uppercase letter (A-Z)", strength.hasUpper)
                PasswordCheckItem("Lowercase letter (a-z)", strength.hasLower)
                PasswordCheckItem("Number (0-9)", strength.hasDigit)
                PasswordCheckItem("Special character (!@#$%...)", strength.hasSpecial)

                if (errorMsg != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMsg!!,
                        color = NordicColors.AlertMuted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AccentGlassSecondaryButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                    AccentGlassPrimaryButton(
                        text = "Update Password",
                        enabled = currentPassword.isNotEmpty() && strength.isValid && passwordsMatch,
                        onClick = {
                            val ok = onConfirm(currentPassword, newPassword)
                            if (!ok) {
                                errorMsg = "Incorrect current password"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

@Composable
private fun RestoreGateView(
    onAbort: () -> Unit,
    onReady: () -> Unit
) {
    val context = LocalContext.current
    var remainingMs by remember {
        mutableLongStateOf(MonotonicClockGuard.getRemainingMs(context, "restore_backup"))
    }
    LaunchedEffect(Unit) {
        while (isActive) {
            val rem = MonotonicClockGuard.getRemainingMs(context, "restore_backup")
            remainingMs = rem
            if (rem <= 0L) break
            delay(500L)
        }
    }
    val remSec = (remainingMs / 1000L).coerceAtLeast(0L)

    if (remSec > 0L) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color(0xFF1B1536),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFF4C3B87))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                StatusPillBadge(
                    label = "Unlocking Restore in ${formatCountdown(remSec * 1000L)}",
                    tone = BadgeTone.WARN,
                    small = true
                )
                Button(
                    onClick = onAbort,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(
                        text = "Abort",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    } else {
        Button(
            onClick = onReady,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(40.dp)
        ) {
            Text(
                text = "Unlock Ready — Choose Backup File",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun BrowserWhitelistCard(
    state: BrowserWhitelistState,
    onToggleEnforcement: (Boolean) -> Unit,
    onCancelEnforcementUnlock: () -> Unit,
    onToggleBrowser: (String, Boolean) -> Unit,
    onCancelBrowserUnlock: (String) -> Unit
) {
    Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f).padding(end = 10.dp)
            ) {
                RaisedSquirclePedestal(size = 38.dp) {
                    Icon(
                        imageVector = CyberIcons.Web,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Approved Browsers",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Allow only approved browsers and automatically block proxy or unapproved browsers",
                        color = NordicColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp
                    )
                }
            }
            NordicSwitch(
                checked = state.enforceWhitelist,
                onCheckedChange = onToggleEnforcement
            )
        }

        if (state.pendingDisableUntil > 0L) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                LiveCountdownBadge(
                    targetEpochMs = state.pendingDisableUntil,
                    prefix = "Disabling in ",
                    tone = BadgeTone.WARN,
                    small = true
                )
                Spacer(modifier = Modifier.width(6.dp))
                IconButton(
                    onClick = onCancelEnforcementUnlock,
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

        Spacer(modifier = Modifier.height(12.dp))

        if (state.browsers.isEmpty()) {
            Text(
                text = "No installed browsers detected yet.",
                color = NordicColors.TextSecondary,
                fontSize = 12.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.browsers.forEach { browser ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF140E29))
                            .border(
                                1.dp,
                                if (browser.isApproved) Color(0xFF31255A) else NordicColors.AlertMuted.copy(alpha = 0.45f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onToggleBrowser(browser.packageName, !browser.isApproved) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = browser.isApproved,
                                    onCheckedChange = { checked -> onToggleBrowser(browser.packageName, checked) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = Color(0xFF8B5CF6),
                                        uncheckedColor = NordicColors.TextSecondary,
                                        checkmarkColor = Color.White
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Column {
                                    Text(
                                        text = browser.label,
                                        color = NordicColors.TextPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = browser.packageName,
                                        color = NordicColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            StatusPillBadge(
                                label = if (browser.isApproved) "Approved" else "Blocked",
                                tone = if (browser.isApproved) BadgeTone.OK else BadgeTone.WARN,
                                small = true
                            )
                        }
                        if (browser.pendingUnlockUntil > 0L) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.End
                            ) {
                                LiveCountdownBadge(
                                    targetEpochMs = browser.pendingUnlockUntil,
                                    prefix = "Approving in ",
                                    tone = BadgeTone.WARN,
                                    small = true
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                IconButton(
                                    onClick = { onCancelBrowserUnlock(browser.packageName) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = CyberIcons.Close,
                                        contentDescription = "Cancel",
                                        tint = NordicColors.AlertMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun BackgroundSurvivalCard() {
    val context = LocalContext.current
    val guidance = remember { com.blocker.BackgroundSurvivalHelper.getBrandGuidance() }
    val batteryOk = remember { com.blocker.BackgroundSurvivalHelper.isIgnoringBatteryOptimizations(context) }

    Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = CyberIcons.Battery,
                    contentDescription = null,
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = guidance.title,
                    color = NordicColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (batteryOk) Color(0xFF10B981).copy(alpha = 0.16f)
                            else Color(0xFFF59E0B).copy(alpha = 0.16f)
                        )
                        .border(
                            0.8.dp,
                            if (batteryOk) Color(0xFF10B981).copy(alpha = 0.45f)
                            else Color(0xFFF59E0B).copy(alpha = 0.45f),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (batteryOk) "OPTIMIZED" else "ACTION NEEDED",
                        color = if (batteryOk) Color(0xFF34D399) else Color(0xFFFBBF24),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = "Prevent System Cleaners from Stopping Blocker. ${guidance.instruction}",
                color = NordicColors.TextSecondary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )

            Button(
                onClick = { com.blocker.BackgroundSurvivalHelper.openBackgroundProtection(context) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6)),
                modifier = Modifier.fillMaxWidth().height(42.dp)
            ) {
                Text(
                    text = if (batteryOk) "Open Auto-Start & Battery Settings" else "Allow Unrestricted Battery",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DeviceOwnerSetupCard(
    repo: BlockerRepository,
    isProtectionLocked: Boolean,
    isProtectionActive: Boolean = isProtectionLocked,
    expandByDefault: Boolean = false
) {
    val context = LocalContext.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val debuggingState by repo.debuggingUnlockState.collectAsState()
    var guideExpanded by remember(expandByDefault) { mutableStateOf(expandByDefault) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var showConfirmSetupDebugDialog by remember { mutableStateOf(false) }
    var showTypingChallengeDialog by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(isProtectionActive, debuggingState.isDeviceOwner, debuggingState.isWindowActive) {
        while (isActive) {
            repo.refreshDebuggingUnlockState()
            delay(if (debuggingState.isWindowActive) 1000L else 2500L)
        }
    }

    val isDeviceOwner = debuggingState.isDeviceOwner
    val adbSetupRemainingMs = debuggingState.remainingMs
    val isAdbWindowOpen = debuggingState.isWindowActive && adbSetupRemainingMs > 0L
    val adbCountdownFmt = DebuggingUnlockGate.formatCountdownMmSs(adbSetupRemainingMs)

    if (isDeviceOwner && showConfirmSetupDebugDialog) {
        showConfirmSetupDebugDialog = false
    }

    val bgBitmap = remember(context) { BackgroundPatternCache.get(context) }
    val cardShape = RoundedCornerShape(20.dp)
    val layeredBgBrush = remember {
        Brush.linearGradient(
            colors = listOf(Color(0xFF0C0718), Color(0xFF140B29), Color(0xFF0D081B))
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .drawWithCache {
                val dstSize = IntSize(size.width.toInt(), size.height.toInt())
                onDrawBehind {
                    if (bgBitmap != null && dstSize.width > 0 && dstSize.height > 0) {
                        drawImage(image = bgBitmap, dstSize = dstSize, alpha = 0.14f)
                    }
                    drawRect(brush = layeredBgBrush, alpha = 0.90f)
                }
            }
            .border(1.dp, Color(0x3D9B72FF), cardShape)
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = CyberIcons.Shield,
                    contentDescription = null,
                    tint = if (isDeviceOwner) Color(0xFF6EE7B7) else Color(0xFFA78BFA),
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Nuclear Protection",
                    color = NordicColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (isDeviceOwner) Color(0xFF10B981).copy(alpha = 0.18f)
                            else Color(0x337C4DFF)
                        )
                        .border(
                            0.8.dp,
                            if (isDeviceOwner) Color(0xFF10B981).copy(alpha = 0.5f)
                            else Color(0x4DB89BFF),
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isDeviceOwner) "ACTIVE" else "OPTIONAL",
                        color = if (isDeviceOwner) Color(0xFF6EE7B7) else Color(0xFFC4B5FD),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Text(
                text = if (isDeviceOwner) {
                    "OS Kernel Lock is active. Uninstall, Force-Stop, RAM cleaners, Date & Time, and Debugging are enforced directly by Android."
                } else {
                    "Standard maximum protection is already active by default. Optional PC/ADB Kernel Lock adds OS-level protection against RAM cleaners and force-stop."
                },
                color = NordicColors.TextSecondary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )

            if (!isDeviceOwner) {
                Surface(
                    onClick = { guideExpanded = !guideExpanded },
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xCC110924),
                    border = BorderStroke(1.dp, Color(0x33B794F4)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (guideExpanded) "Hide Setup" else "Show Optional PC Setup (Advanced)",
                            color = Color(0xFFE7DEFF),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (guideExpanded) CyberIcons.ExpandLess else CyberIcons.ExpandMore,
                            contentDescription = null,
                            tint = Color(0xFFA78BFA),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = guideExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (isProtectionActive) {
                                "1. Tap \"Enable Debugging for Setup (5 min)\" below to open a temporary 5-minute ADB window.\n" +
                                    "2. Connect your phone to a PC with ADB installed (remove work/Google accounts temporarily if Android prompts).\n" +
                                    "3. Run this command once on your PC:"
                            } else {
                                "1. USB Debugging is unlocked because Protection Mode is still off.\n" +
                                    "2. Connect your phone to a PC with ADB installed (remove work/Google accounts temporarily if Android prompts).\n" +
                                    "3. Run this command once on your PC:"
                            },
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )

                        val adbCmd = remember { com.blocker.DeviceOwnerController.getAdbCommand(context) }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xCC110924))
                                .border(1.dp, Color(0x33B794F4), RoundedCornerShape(12.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = adbCmd,
                                color = Color(0xFFE7DEFF),
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(adbCmd))
                                    copiedNotice = true
                                },
                                modifier = Modifier.weight(1f).height(42.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5B32C7)),
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = com.blocker.R.drawable.ic_copy),
                                    contentDescription = null,
                                    tint = Color(0xFFF8F6FF),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (copiedNotice) "Copied!" else "Copy Command",
                                    color = Color(0xFFF8F6FF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    repo.refreshDebuggingUnlockState()
                                    repo.refreshAll()
                                },
                                modifier = Modifier.weight(1f).height(42.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0x3DB89BFF)),
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Icon(
                                    imageVector = CyberIcons.Refresh,
                                    contentDescription = null,
                                    tint = Color(0xFFC4B5FD),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Verify Status",
                                    color = Color(0xFFE7DEFF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }

            if (isProtectionActive) {
                if (isAdbWindowOpen) {
                    val activePillLabel = if (isDeviceOwner) {
                        "Debugging Unlocked • $adbCountdownFmt"
                    } else {
                        "Setup Debugging Active • $adbCountdownFmt"
                    }
                    val activeDescription = if (isDeviceOwner) {
                        "USB & Wireless Debugging are temporarily unlocked for 15 minutes. Uninstall, App Info, Device Admin, Accessibility, and Date & Time remain 100% locked."
                    } else {
                        "USB & Wireless Debugging are unlocked for 5 minutes so you can activate Device Owner via ADB. App Info, Uninstall, Accessibility disable, Device Admin deactivation, and Date & Time locks remain 100% active."
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xCC110924))
                            .border(1.dp, Color(0x3D9B72FF), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0x2E9F7AEA))
                                .border(0.8.dp, Color(0x669F7AEA), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = CyberIcons.Clock,
                                contentDescription = null,
                                tint = Color(0xFFE7DEFF),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = activePillLabel,
                                color = Color(0xFFF8F6FF),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                            )
                        }
                        Text(
                            text = activeDescription,
                            color = Color(0xFFB4ABD4),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                        OutlinedButton(
                            onClick = { repo.lockDebuggingNow() },
                            modifier = Modifier.fillMaxWidth().height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFF6AD55).copy(alpha = 0.55f))
                        ) {
                            Icon(
                                imageVector = CyberIcons.Lock,
                                contentDescription = null,
                                tint = Color(0xFFF6AD55),
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Lock Debugging Now",
                                color = Color(0xFFF6AD55),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val buttonText = if (isDeviceOwner) {
                            "Unlock USB / Wireless Debugging (15 min)"
                        } else {
                            "Enable Debugging for Setup (5 min)"
                        }
                        val helperCopy = if (isDeviceOwner) {
                            "Requires completing a timed shuffled-word typing challenge before debugging can be enabled for 15 minutes."
                        } else {
                            "Temporarily allows USB & Wireless Debugging for 5 minutes so you can activate Device Owner via ADB."
                        }
                        OutlinedButton(
                            onClick = {
                                if (debuggingState.requiresTypingChallenge) {
                                    showTypingChallengeDialog = true
                                } else {
                                    showConfirmSetupDebugDialog = true
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0x26A882FF)
                            ),
                            border = BorderStroke(1.dp, Color(0x3DB89BFF))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_keyboard_shield),
                                contentDescription = null,
                                tint = Color(0xFFE7DEFF),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = buttonText,
                                color = Color(0xFFF8F6FF),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = helperCopy,
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            if (isDeviceOwner && !isProtectionLocked) {
                OutlinedButton(
                    onClick = { showRemoveDialog = true },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFFFF6B8A).copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "Remove Kernel Lock",
                        color = Color(0xFFFF6B8A),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (showConfirmSetupDebugDialog) {
        AccentGlassDialog(onDismissRequest = { showConfirmSetupDebugDialog = false }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x2E9F7AEA))
                        .border(1.dp, AccentGlassColors.SecondaryPillBorder, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_keyboard_shield),
                        contentDescription = null,
                        tint = AccentGlassColors.Title,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enable Setup Debugging?",
                        color = AccentGlassColors.Title,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "5-Minute Direct ADB Setup Window",
                        color = AccentGlassColors.Caption,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentGlassColors.RecessedSurface)
                    .border(1.dp, AccentGlassColors.RecessedBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "Temporarily allows USB & Wireless Debugging for 5 minutes so you can activate Device Owner via ADB.\n\nApp Info, Uninstall, Accessibility disable, Device Admin deactivation, and Date & Time locks remain 100% active. This window closes immediately as soon as Device Owner is activated.",
                    color = AccentGlassColors.Body,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccentGlassSecondaryButton(
                    text = "Cancel",
                    onClick = { showConfirmSetupDebugDialog = false },
                    modifier = Modifier.weight(1f)
                )
                AccentGlassPrimaryButton(
                    text = "Unlock 5 min",
                    onClick = {
                        repo.enableDebuggingForSetup5m()
                        showConfirmSetupDebugDialog = false
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showTypingChallengeDialog) {
        DebuggingTypingChallengeDialog(
            onDismiss = { showTypingChallengeDialog = false },
            onChallengePassed = {
                repo.unlockDebuggingAfterChallenge15m()
                showTypingChallengeDialog = false
            }
        )
    }

    if (showRemoveDialog) {
        AccentGlassDialog(onDismissRequest = { showRemoveDialog = false }) {
            Text(
                text = "Remove Kernel Lock?",
                color = AccentGlassColors.Title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "This will release kernel-level uninstall, Force Stop, and Date/Time locks. You can re-enable it anytime via ADB.",
                color = AccentGlassColors.Body,
                fontSize = 13.sp,
                lineHeight = 18.sp
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AccentGlassSecondaryButton(
                    text = "Cancel",
                    onClick = { showRemoveDialog = false },
                    modifier = Modifier.weight(1f)
                )
                AccentGlassPrimaryButton(
                    text = "Remove",
                    destructive = true,
                    onClick = {
                        com.blocker.DeviceOwnerController.clearDeviceOwner(context)
                        repo.refreshDebuggingUnlockState()
                        showRemoveDialog = false
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private object EmptyTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden
    override fun showMenu(
        rect: androidx.compose.ui.geometry.Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) = Unit
    override fun hide() = Unit
}

@Composable
private fun DebuggingTypingChallengeDialog(
    onDismiss: () -> Unit,
    onChallengePassed: () -> Unit
) {
    val context = LocalContext.current
    var challenge by remember { mutableStateOf(TypingChallengeEngine.generateChallenge()) }
    var typedText by remember { mutableStateOf("") }
    var startedElapsedMs by remember { mutableLongStateOf(0L) }
    var nowElapsedMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var pasteWarning by remember { mutableStateOf(false) }

    val progress = remember(challenge, typedText) {
        TypingChallengeEngine.evaluateProgress(challenge, typedText)
    }
    val remainingMs = TypingChallengeEngine.remainingMonotonicMs(startedElapsedMs, nowElapsedMs)
    val isFailed = startedElapsedMs > 0L && remainingMs <= 0L && !progress.isExactMatch
    val remSec = (remainingMs + 999L) / 1000L
    val countdownText = String.format(Locale.US, "%02d:%02d", remSec / 60L, remSec % 60L)

    val countdownTone = when {
        isFailed || (startedElapsedMs > 0L && remSec <= 15L) -> Color(0xFFFC8181)
        startedElapsedMs > 0L && remSec <= 30L -> Color(0xFFF6AD55)
        else -> Color(0xFF9F7AEA)
    }

    val progressFraction by animateFloatAsState(
        targetValue = (progress.matchedWordCount.toFloat() / progress.totalWordCount.coerceAtLeast(1)).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "typing_progress"
    )

    val inputInteraction = remember { MutableInteractionSource() }
    val isInputFocused by inputInteraction.collectIsFocusedAsState()

    val bgBitmap = remember(context) { BackgroundPatternCache.get(context) }
    val modalGradient = remember {
        Brush.linearGradient(
            colors = listOf(Color(0xFF0C0718), Color(0xFF140B29), Color(0xFF0D081B))
        )
    }
    val modalSheen = remember {
        Brush.verticalGradient(
            colors = listOf(Color(0x269D73FF), Color(0x0D6B3FD1), Color.Transparent)
        )
    }

    LaunchedEffect(startedElapsedMs, isFailed, progress.isExactMatch) {
        if (startedElapsedMs > 0L && !isFailed && !progress.isExactMatch) {
            while (isActive) {
                nowElapsedMs = SystemClock.elapsedRealtime()
                if (TypingChallengeEngine.remainingMonotonicMs(startedElapsedMs, nowElapsedMs) <= 0L) {
                    break
                }
                delay(150L)
            }
        }
    }

    LaunchedEffect(pasteWarning) {
        if (pasteWarning) {
            delay(2500L)
            pasteWarning = false
        }
    }

    DisposableEffect(Unit) {
        GlassBackdropState.push()
        onDispose { GlassBackdropState.pop() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        ApplyAccentGlassWindowBlur(56)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AccentGlassColors.BackdropScrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onDismiss() }
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            val modalShape = RoundedCornerShape(20.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(modalShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                    .drawWithCache {
                        val dstSize = IntSize(size.width.toInt(), size.height.toInt())
                        onDrawBehind {
                            if (bgBitmap != null && dstSize.width > 0 && dstSize.height > 0) {
                                drawImage(image = bgBitmap, dstSize = dstSize, alpha = 0.14f)
                            }
                            drawRect(brush = modalGradient, alpha = 0.93f)
                            drawRect(brush = modalSheen)
                        }
                    }
                    .border(1.dp, Color(0x3D9B72FF), modalShape)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header Row: custom SVG emblem, title/subtitle, monotonic countdown pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x2E7C4DFF))
                                .border(1.dp, Color(0x4DB89BFF), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_keyboard_shield),
                                contentDescription = null,
                                tint = Color(0xFFF8F6FF),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Debugging Unlock Challenge",
                                color = Color(0xFFF8F6FF),
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Type the exact paragraph before time runs out",
                                color = Color(0xFFB4ABD4),
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(countdownTone.copy(alpha = 0.16f))
                                .border(1.dp, countdownTone.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = countdownText,
                                color = countdownTone,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }

                    // Progress Strip: thin animated royal-purple bar + word counter
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Progress",
                                color = Color(0xFFB4ABD4),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${progress.matchedWordCount} / ${progress.totalWordCount} words",
                                color = Color(0xFFE7DEFF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color(0x33B794F4))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressFraction)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color(0xFF7C4DFF), Color(0xFF5B32C7))
                                        )
                                    )
                            )
                        }
                    }

                    // Shuffled Paragraph Reading Card (recessed dark-indigo glass, non-selectable)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 108.dp, max = 188.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xCC110924))
                            .border(1.dp, Color(0x33B794F4), RoundedCornerShape(16.dp))
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                    ) {
                        val annotatedParagraph = remember(challenge, progress) {
                            buildAnnotatedString {
                                challenge.words.forEachIndexed { idx, w ->
                                    if (idx > 0) append(" ")
                                    val status = progress.wordStatuses.getOrElse(idx) { TypingChallengeEngine.WordStatus.PENDING }
                                    when (status) {
                                        TypingChallengeEngine.WordStatus.MATCHED -> withStyle(
                                            SpanStyle(
                                                color = Color(0xFF6EE7B7),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        ) { append(w) }
                                        TypingChallengeEngine.WordStatus.CURRENT -> withStyle(
                                            SpanStyle(
                                                color = Color(0xFFFFFFFF),
                                                background = Color(0x3D7C4DFF),
                                                textDecoration = TextDecoration.Underline,
                                                fontWeight = FontWeight.Bold
                                            )
                                        ) { append(w) }
                                        TypingChallengeEngine.WordStatus.MISMATCH -> withStyle(
                                            SpanStyle(
                                                color = Color(0xFFFF6B8B),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        ) { append(w) }
                                        TypingChallengeEngine.WordStatus.PENDING -> withStyle(
                                            SpanStyle(
                                                color = Color(0xFF9E93C2)
                                            )
                                        ) { append(w) }
                                    }
                                }
                            }
                        }
                        Text(
                            text = annotatedParagraph,
                            fontSize = 15.sp,
                            lineHeight = 24.sp
                        )
                    }

                    if (isFailed) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x2EFC8181))
                                .border(1.dp, Color(0x66FC8181), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = CyberIcons.Warning,
                                contentDescription = null,
                                tint = Color(0xFFFC8181),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Challenge Failed — Time Expired",
                                color = Color(0xFFF8F6FF),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Typing Input Field (dark translucent recessed surface, 14dp corners, glowing purple border)
                    val fieldBorderColor = when {
                        pasteWarning || isFailed -> Color(0xFFFF6B8B)
                        isInputFocused -> Color(0xFF7C4DFF)
                        else -> Color(0x33B794F4)
                    }
                    CompositionLocalProvider(LocalTextToolbar provides EmptyTextToolbar) {
                        OutlinedTextField(
                            value = typedText,
                            onValueChange = { next ->
                                if (isFailed) return@OutlinedTextField
                                if (TypingChallengeEngine.shouldRejectInputChange(typedText, next)) {
                                    pasteWarning = true
                                    return@OutlinedTextField
                                }
                                if (startedElapsedMs == 0L && next.isNotEmpty()) {
                                    val nowEl = SystemClock.elapsedRealtime()
                                    startedElapsedMs = nowEl
                                    nowElapsedMs = nowEl
                                }
                                typedText = next
                                if (TypingChallengeEngine.evaluateProgress(challenge, next).isExactMatch) {
                                    onChallengePassed()
                                }
                            },
                            enabled = !isFailed,
                            interactionSource = inputInteraction,
                            placeholder = {
                                Text(
                                    text = "Type the exact words above...",
                                    color = Color(0xFF9E93C2),
                                    fontSize = 13.5.sp
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrect = false,
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            maxLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isInputFocused) {
                                        Modifier.border(
                                            width = 1.5.dp,
                                            color = Color(0x667C4DFF),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                    } else Modifier
                                ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color(0xB80A0516),
                                unfocusedContainerColor = Color(0xB80A0516),
                                disabledContainerColor = Color(0x880A0516),
                                focusedBorderColor = fieldBorderColor,
                                unfocusedBorderColor = fieldBorderColor,
                                disabledBorderColor = Color(0x4DFC8181),
                                focusedTextColor = Color(0xFFFFFFFF),
                                unfocusedTextColor = Color(0xFFFFFFFF),
                                disabledTextColor = Color(0xFFB4ABD4),
                                cursorColor = Color(0xFF7C4DFF)
                            )
                        )
                    }

                    if (pasteWarning) {
                        Text(
                            text = "Paste and dictation are disabled — type manually.",
                            color = Color(0xFFFF6B8B),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Balanced Full-Width Bottom Actions ("Cancel" + "Start" / "Retry")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AccentGlassSecondaryButton(
                            text = "Cancel",
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        )
                        if (isFailed || startedElapsedMs > 0L) {
                            AccentGlassPrimaryButton(
                                text = "Retry",
                                onClick = {
                                    challenge = TypingChallengeEngine.generateChallenge()
                                    typedText = ""
                                    startedElapsedMs = 0L
                                    nowElapsedMs = SystemClock.elapsedRealtime()
                                    pasteWarning = false
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            AccentGlassPrimaryButton(
                                text = "Start",
                                onClick = {
                                    val nowEl = SystemClock.elapsedRealtime()
                                    startedElapsedMs = nowEl
                                    nowElapsedMs = nowEl
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
