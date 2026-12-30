package com.blocker.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import com.blocker.AccessibilityPenaltyController
import com.blocker.BlockerAccessibilityService
import com.blocker.MainActivity
import com.blocker.PermissionFlowTracker
import com.blocker.data.BlockerBackupManager
import com.blocker.engine.tamper.AccessibilityPauseController
import com.blocker.engine.tamper.AccessibilityPauseState
import androidx.compose.ui.text.style.TextOverflow
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.blocker.BackupRestoreFlowGuard
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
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
    private const val SUPPORT_EMAIL = "shellninja.sh@gmail.com"

    fun openEmailSupport(context: Context) {
        MainActivity.isLaunchingExternal = true
        val appVerName = com.blocker.BuildConfig.VERSION_NAME
        val appVerCode = com.blocker.BuildConfig.VERSION_CODE
        val subject = "Prachir App v$appVerName - Support"
        val body = buildString {
            appendLine("[Describe your issue or feedback here]")
            appendLine()
            appendLine("---")
            appendLine("App Version: $appVerName ($appVerCode)")
            appendLine("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            append("Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Support Email", SUPPORT_EMAIL))
            android.widget.Toast.makeText(
                context,
                "Email copied: $SUPPORT_EMAIL",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        } catch (_: Throwable) {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("Support Email", SUPPORT_EMAIL))
            android.widget.Toast.makeText(
                context,
                "Email copied: $SUPPORT_EMAIL",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }
    }
}

@Composable
fun SettingsScreen(
    repo: BlockerRepository,
    openDeviceOwnerSetup: Boolean = false,
    onDeviceOwnerSetupConsumed: () -> Unit = {},
    onNavigateToProtectionBriefing: () -> Unit = {},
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
    LaunchedEffect(Unit) {
        repo.refreshPermissions()
        repo.refreshFocusAndStudy()
        repo.refreshBrowserWhitelist()
    }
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

    val backupScope = rememberCoroutineScope()
    var isBackupBusy by remember { mutableStateOf(false) }

    fun handleExportUri(uri: Uri?) {
        BackupRestoreFlowGuard.end()
        PermissionFlowTracker.isLaunchingPermissionIntent = false
        if (uri == null) return
        isBackupBusy = true
        backupScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = BlockerBackupManager.exportBackupJson(context)
                    BlockerBackupManager.writeUriTextSafely(context, uri, json).getOrThrow()
                }
            }
            isBackupBusy = false
            backupStatusMessage = if (result.isSuccess) {
                "Backup saved successfully"
            } else {
                "Failed to export backup: ${result.exceptionOrNull()?.message ?: "Unable to write file"}"
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> handleExportUri(uri) }

    val exportFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri -> handleExportUri(uri) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        BackupRestoreFlowGuard.end()
        PermissionFlowTracker.isLaunchingPermissionIntent = false
        if (uri == null) return@rememberLauncherForActivityResult
        isBackupBusy = true
        backupScope.launch {
            val result = withContext(Dispatchers.IO) {
                BlockerBackupManager.readUriTextSafely(context, uri).fold(
                    onSuccess = { json -> BlockerBackupManager.restoreBackupJson(context, json) },
                    onFailure = { Result.failure(it) }
                )
            }
            if (result.isSuccess) {
                repo.refreshAll()
                backupStatusMessage = "Backup restored successfully"
            } else {
                backupStatusMessage = result.exceptionOrNull()?.message ?: "Invalid backup file"
            }
            isBackupBusy = false
        }
    }

    fun launchBackupExport() {
        BackupRestoreFlowGuard.begin(context)
        PermissionFlowTracker.isLaunchingPermissionIntent = true
        MainActivity.isLaunchingExternal = true
        val stamp = java.time.LocalDateTime.now().format(
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)
        )
        val fileName = "blocker-backup-$stamp.json"
        val primaryOk = runCatching {
            exportLauncher.launch(fileName)
            true
        }.getOrDefault(false)
        if (!primaryOk) {
            val fallbackOk = runCatching {
                exportFallbackLauncher.launch(fileName)
                true
            }.getOrDefault(false)
            if (!fallbackOk) {
                BackupRestoreFlowGuard.end()
                PermissionFlowTracker.isLaunchingPermissionIntent = false
                backupStatusMessage = "No file manager available to save backup"
            }
        }
    }

    fun launchBackupRestore() {
        BackupRestoreFlowGuard.begin(context)
        PermissionFlowTracker.isLaunchingPermissionIntent = true
        MainActivity.isLaunchingExternal = true
        val ok = runCatching {
            importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
            true
        }.getOrDefault(false)
        if (!ok) {
            BackupRestoreFlowGuard.end()
            PermissionFlowTracker.isLaunchingPermissionIntent = false
            backupStatusMessage = "No file picker available to open backup"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(scrollState)
            .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = com.blocker.ui.LocalBottomNavClearance.current)
    ) {
        // 0. Compact Dismissible OEM Autostart & Unrestricted Battery Warning Banner
        val batteryUnrestricted = remember(permissions) {
            com.blocker.BackgroundSurvivalHelper.isIgnoringBatteryOptimizations(context)
        }
        var batteryBannerDismissed by remember {
            mutableStateOf(com.blocker.BlockerStore.isBatteryWarningDismissed(context))
        }
        if (!batteryUnrestricted && !batteryBannerDismissed) {
            ClayCard(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                cornerRadius = 20.dp,
                tone = ClayTone.DARK,
                contentPadding = PaddingValues(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = CyberIcons.Battery,
                                contentDescription = null,
                                tint = Color(0xFFFBBF24),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Background Reliability Warning",
                                color = NordicColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Icon(
                            imageVector = CyberIcons.Close,
                            contentDescription = "Dismiss warning",
                            tint = NordicColors.TextSecondary,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable {
                                    batteryBannerDismissed = true
                                    com.blocker.BlockerStore.setBatteryWarningDismissed(context, true)
                                }
                        )
                    }
                    Text(
                        text = com.blocker.BackgroundSurvivalHelper.getBrandGuidance().instruction,
                        color = NordicColors.TextSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ClayPill(
                            label = "Unrestricted Battery",
                            tone = ClayPillTone.ACCENT,
                            small = true,
                            onClick = { com.blocker.BackgroundSurvivalHelper.requestIgnoreBatteryOptimizations(context) },
                            modifier = Modifier.weight(1f)
                        )
                        ClayPill(
                            label = "OEM Autostart",
                            tone = ClayPillTone.NEUTRAL,
                            small = true,
                            onClick = { com.blocker.BackgroundSurvivalHelper.openOemAutoStartOrProtectedApps(context) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // 0. Protection Mode Card
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            val counts by repo.builtinBlocklistCounts.collectAsState()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                ) {
                    ClayIconTile(
                        size = 44.dp,
                        cornerRadius = 15.dp,
                        accentTint = if (protection.isActive) NordicColors.SuccessMuted else NordicColors.WarningStatus
                    ) {
                        ClayShieldCheckGlyph(
                            active = protection.isActive,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Protection Mode",
                                color = NordicColors.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            InfoTooltipIcon(text = "Blocks adult domains, restricted keywords, and anti-tamper settings bypasses.")
                        }
                        Text(
                            text = if (protection.isActive) {
                                "${counts.first} domains • ${counts.second} keywords active"
                            } else {
                                "Protection inactive"
                            },
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }
                if (protection.isActive) {
                    NordicSwitch(
                        checked = protection.isActive,
                        onCheckedChange = { repo.toggleProtection(it) }
                    )
                } else {
                    ClayPill(
                        label = "Activate",
                        tone = ClayPillTone.ACCENT,
                        small = true,
                        onClick = onNavigateToProtectionBriefing
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // 0b. Dedicated Permissions Status Card (wired strictly to existing permission checks)
        val batteryOkPerm = permissions.batteryOptimizationsIgnored || remember(permissions) {
            com.blocker.BackgroundSurvivalHelper.isIgnoringBatteryOptimizations(context)
        }
        var autostartOk by remember {
            mutableStateOf(com.blocker.BlockerStore.isAutostartConfigured(context))
        }
        val grantedPermsCount = listOf(
            permissions.accessibility,
            permissions.notificationAccess,
            permissions.dndAccess,
            permissions.usageAccess,
            permissions.overlay,
            batteryOkPerm,
            autostartOk,
            permissions.deviceAdmin
        ).count { it }

        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    ClayIconTile(
                        size = 40.dp,
                        cornerRadius = 13.dp,
                        accentTint = if (grantedPermsCount == 8) NordicColors.SuccessMuted else NordicColors.AccentPrimary
                    ) {
                        Icon(
                            imageVector = CyberIcons.ShieldCheck,
                            contentDescription = null,
                            tint = if (grantedPermsCount == 8) ClayColors.EmeraldText else NordicColors.AccentSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Permissions",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                ClayPill(
                    label = "$grantedPermsCount / 8 granted",
                    tone = if (grantedPermsCount == 8) ClayPillTone.EMERALD else ClayPillTone.NEUTRAL,
                    small = true
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            SettingsPermissionRow(
                title = "Accessibility Service",
                subtitle = "Enforces blocking & anti-tamper guards",
                icon = CyberIcons.Shield,
                granted = permissions.accessibility,
                onAllow = { repo.openPermissionSettings(context, "accessibility", returnRoute = "settings") }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Notification Access",
                subtitle = "Silences blocked alerts in Focus & Prayer",
                icon = CyberIcons.NotificationsOff,
                granted = permissions.notificationAccess,
                onAllow = { repo.requestNotificationAccess(context, returnRoute = "settings") }
            )

            if (permissions.notificationAccess) {
                Spacer(modifier = Modifier.height(8.dp))
                ClayWell(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "Notification Suppressor",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Silence notifications in Focus",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            NordicSwitch(
                                checked = focus.suppressNotificationsInFocus,
                                onCheckedChange = { enable -> repo.setSuppressNotificationsInFocus(enable) }
                            )
                        }

                        val notifUnlockUntil = focus.pendingNotificationSuppressorUnlockUntil
                        if (notifUnlockUntil > 0L) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiveCountdownBadge(
                                    targetEpochMs = notifUnlockUntil,
                                    prefix = "Unlocking in ",
                                    tone = BadgeTone.WARN,
                                    small = true
                                )
                                ClayPill(
                                    label = "Abort",
                                    tone = ClayPillTone.NEUTRAL,
                                    small = true,
                                    onClick = { repo.cancelSuppressNotificationsUnlock() }
                                )
                            }
                        }
                    }
                }
            }

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Do Not Disturb",
                subtitle = "Auto-silences calls & alerts in Study & Prayer",
                icon = CyberIcons.Dnd,
                granted = permissions.dndAccess,
                onAllow = { repo.openPermissionSettings(context, "dnd", returnRoute = "settings") }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Usage Access",
                subtitle = "Tracks app limits & Focus guard fallback",
                icon = CyberIcons.Clock,
                granted = permissions.usageAccess,
                onAllow = { repo.openPermissionSettings(context, "usageAccess", returnRoute = "settings") }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Display Over Apps (Overlay)",
                subtitle = "Shows block screens over restricted apps",
                icon = CyberIcons.Layers,
                granted = permissions.overlay,
                onAllow = { repo.openPermissionSettings(context, "overlay", returnRoute = "settings") }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Battery Optimization",
                subtitle = "Keeps background protection unrestricted",
                icon = CyberIcons.Battery,
                granted = batteryOkPerm,
                onAllow = { repo.openPermissionSettings(context, "battery", returnRoute = "settings") }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "OEM Autostart",
                subtitle = "Restarts protection reliably on boot",
                icon = CyberIcons.Refresh,
                granted = autostartOk,
                allowLabel = "Enable",
                reopenOnGranted = true,
                onAllow = {
                    com.blocker.BlockerStore.setAutostartConfigured(context, true)
                    autostartOk = true
                    com.blocker.BackgroundSurvivalHelper.openOemAutoStartOrProtectedApps(context)
                }
            )

            SoftGradientHairlineDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsPermissionRow(
                title = "Device Admin",
                subtitle = "Prevents unauthorized app uninstall",
                icon = CyberIcons.Lock,
                granted = permissions.deviceAdmin,
                onAllow = { repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "settings") }
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // 1. Parental Security & App Lock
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
                    ClayIconBadge(size = 42.dp, cornerRadius = 14.dp) {
                        Icon(
                            imageVector = CyberIcons.Lock,
                            contentDescription = null,
                            tint = NordicColors.AccentSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Master Password Lock",
                                color = NordicColors.TextPrimary,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            InfoTooltipIcon(text = "Requires parent password to open Prachir, modify filters, or change settings")
                        }
                        if (securityLock.isParentLockEnabled) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Active",
                                color = NordicColors.SuccessMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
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
                        color = NordicColors.AccentSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "10-Minute Filtering Pause",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NordicColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        InfoTooltipIcon(text = "Temporarily pauses website, keyword, and app filtering for 10 minutes. Accessibility Service and uninstall protection remain active.")
                    }

                    when {
                        isPaused -> {
                            Text(
                                text = "Filtering Paused • $formattedCountdown — Uninstall & Anti-Tamper Active",
                                fontSize = 12.5.sp,
                                color = NordicColors.SuccessMuted,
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
                                .background(Color(0xFF26658C).copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.Shield,
                                contentDescription = null,
                                tint = AccentGlassColors.Title,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Pause Content Filtering?",
                                color = AccentGlassColors.Title,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "10-Minute Banking Compatibility Window",
                                color = NordicColors.AccentSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Temporarily pauses website, keyword, and app filtering for 10 minutes. Accessibility Service and uninstall protection remain active.",
                        color = AccentGlassColors.Body,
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

        // Device Ownership (Device Owner)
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
            val isBn = protection.popupLanguage == "bn"
            val langHaptics = LocalHapticFeedback.current
            ClayWell(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(false to "English", true to "বাংলা (Bengali)").forEach { (targetBn, label) ->
                        val selected = (isBn == targetBn)
                        val inactiveColor by animateColorAsState(
                            targetValue = if (selected) Color.White else NordicColors.TextSecondary,
                            animationSpec = tween(180),
                            label = "lang_segment_$targetBn"
                        )
                        if (selected) {
                            ClayPill(
                                label = label,
                                tone = ClayPillTone.ACCENT,
                                onClick = {
                                    langHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    repo.setPopupLanguage(if (targetBn) "bn" else "en")
                                },
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        langHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        repo.setPopupLanguage(if (targetBn) "bn" else "en")
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = inactiveColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Blocked Popup Message Card
        ClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(18.dp)
        ) {
            val isCustomMode = protection.popupMessageMode == BlockerStore.POPUP_MODE_CUSTOM
            var customHeadingDraft by remember(protection.customPopupHeading) {
                mutableStateOf(protection.customPopupHeading)
            }
            var customDraft by remember(protection.customPopupMessage) {
                mutableStateOf(protection.customPopupMessage)
            }
            var sliderDuration by remember(protection.popupDurationSeconds) {
                mutableStateOf(protection.popupDurationSeconds.toFloat())
            }
            val popupHaptics = LocalHapticFeedback.current

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ClayIconTile(
                        size = 44.dp,
                        cornerRadius = 15.dp,
                        accentTint = NordicColors.AccentPrimary
                    ) {
                        ClayVectorIcon(
                            imageVector = CyberIcons.Shield,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Blocked Popup Message",
                            color = NordicColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Customize message style and popup display duration",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                ClayWell(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            BlockerStore.POPUP_MODE_ISLAMIC to "Islamic Messages",
                            BlockerStore.POPUP_MODE_CUSTOM to "Custom Message"
                        ).forEach { (modeKey, label) ->
                            val selected = protection.popupMessageMode == modeKey
                            if (selected) {
                                ClayPill(
                                    label = label,
                                    tone = ClayPillTone.ACCENT,
                                    onClick = {
                                        popupHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        repo.setPopupMessageMode(modeKey)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            popupHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            repo.setPopupMessageMode(modeKey)
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = NordicColors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (isCustomMode) {
                    OutlinedTextField(
                        value = customHeadingDraft,
                        onValueChange = { next ->
                            val capped = next.take(BlockerStore.MAX_CUSTOM_POPUP_HEADING_LEN)
                            customHeadingDraft = capped
                            repo.setCustomPopupHeading(capped)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Custom Heading (max 60 chars)", fontSize = 12.sp) },
                        placeholder = {
                            Text(
                                "Leave empty to use \"Stay Focused\"",
                                color = NordicColors.TextMuted,
                                fontSize = 12.sp
                            )
                        },
                        supportingText = {
                            Text(
                                "${customHeadingDraft.trim().length}/${BlockerStore.MAX_CUSTOM_POPUP_HEADING_LEN}",
                                color = NordicColors.TextMuted,
                                fontSize = 11.sp
                            )
                        },
                        maxLines = 1,
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NordicColors.TextPrimary,
                            unfocusedTextColor = NordicColors.TextPrimary,
                            focusedBorderColor = NordicColors.AccentPrimary,
                            unfocusedBorderColor = NordicColors.HairlineBorder,
                            focusedLabelColor = NordicColors.AccentPrimary,
                            unfocusedLabelColor = NordicColors.TextSecondary
                        )
                    )

                    OutlinedTextField(
                        value = customDraft,
                        onValueChange = { next ->
                            val capped = next.take(BlockerStore.MAX_CUSTOM_POPUP_MESSAGE_LEN)
                            customDraft = capped
                            repo.setCustomPopupMessage(capped)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Custom Body Message (max 200 chars)", fontSize = 12.sp) },
                        placeholder = {
                            Text(
                                "Leave empty to use \"This app or content is blocked.\"",
                                color = NordicColors.TextMuted,
                                fontSize = 12.sp
                            )
                        },
                        supportingText = {
                            Text(
                                "${customDraft.trim().length}/${BlockerStore.MAX_CUSTOM_POPUP_MESSAGE_LEN}",
                                color = NordicColors.TextMuted,
                                fontSize = 11.sp
                            )
                        },
                        maxLines = 3,
                        singleLine = false,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NordicColors.TextPrimary,
                            unfocusedTextColor = NordicColors.TextPrimary,
                            focusedBorderColor = NordicColors.AccentPrimary,
                            unfocusedBorderColor = NordicColors.HairlineBorder,
                            focusedLabelColor = NordicColors.AccentPrimary,
                            unfocusedLabelColor = NordicColors.TextSecondary
                        )
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Popup Duration",
                            color = NordicColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${sliderDuration.toInt()}s",
                            color = NordicColors.AccentPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = sliderDuration,
                        onValueChange = { v -> sliderDuration = v },
                        onValueChangeFinished = {
                            repo.setPopupDurationSeconds(sliderDuration.toInt())
                        },
                        valueRange = BlockerStore.MIN_POPUP_DURATION_SECONDS.toFloat()..BlockerStore.MAX_POPUP_DURATION_SECONDS.toFloat(),
                        steps = BlockerStore.MAX_POPUP_DURATION_SECONDS - BlockerStore.MIN_POPUP_DURATION_SECONDS - 1,
                        colors = SliderDefaults.colors(
                            thumbColor = NordicColors.AccentPrimary,
                            activeTrackColor = NordicColors.AccentPrimary,
                            inactiveTrackColor = ClayColors.WellBody
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Tamper Diagnostic History Card
        ClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(18.dp)
        ) {
            val clipboard = LocalClipboardManager.current
            var diagEntries by remember {
                mutableStateOf(AccessibilityPenaltyController.getDiagnosticEntries(context))
            }
            val timeFmt = remember {
                java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tamper Diagnostic History",
                            color = NordicColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Last ${diagEntries.size} tamper detections & penalty events",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ClayPill(
                            label = "Copy Diagnostics",
                            tone = ClayPillTone.ACCENT,
                            onClick = {
                                val text = AccessibilityPenaltyController.formatDiagnosticsForExport(context)
                                clipboard.setText(AnnotatedString(text))
                                android.widget.Toast.makeText(
                                    context,
                                    "Diagnostics copied to clipboard",
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }

                if (diagEntries.isEmpty()) {
                    Text(
                        text = "No tamper events recorded yet.",
                        color = NordicColors.TextMuted,
                        fontSize = 12.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        diagEntries.take(10).forEach { entry ->
                            ClayWell(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(10.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${timeFmt.format(java.util.Date(entry.timestamp))} • ${entry.detectionRule}",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${entry.packageName} (${entry.windowClass.ifBlank { "-" }}) • strike ${entry.strikeBefore}→${entry.strikeAfter} • ${entry.actionTaken}",
                                        color = NordicColors.TextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (entry.reason.isNotBlank()) {
                                        Text(
                                            text = entry.reason,
                                            color = NordicColors.TextMuted,
                                            fontSize = 10.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Backup & Restore Card (Matte-Satin Claymorphism)
        ClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ClayIconTile(
                        size = 44.dp,
                        cornerRadius = 15.dp,
                        accentTint = NordicColors.AccentPrimary
                    ) {
                        ClayVectorIcon(
                            imageVector = CyberIcons.Download,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Backup & Restore",
                            color = NordicColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Export or restore blocked apps, rules & schedules",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Text(
                    text = "Save your configuration to a portable JSON backup file or restore from an existing backup. Guarded by unlock timer while protection or focus is active.",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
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
                            launchBackupRestore()
                        }
                    )
                }

                // Sculpted Matte-Satin Clay Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ClayButton(
                        onClick = { launchBackupExport() },
                        style = ClayButtonStyle.PRIMARY,
                        enabled = !isBackupBusy && !study.active,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = CyberIcons.Download,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isBackupBusy) "Working..." else "Backup",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    ClayButton(
                        onClick = {
                            val isGuarded = protection.isActive || focus.active || study.active
                            if (!isGuarded) {
                                launchBackupRestore()
                            } else {
                                val delayMs = BlockerStore.resolveUnlockDelayDurationMs(context)
                                MonotonicClockGuard.startTimer(context, "restore_backup", delayMs)
                                restoreUnlockTarget = SystemClock.elapsedRealtime().coerceAtLeast(1L)
                            }
                        },
                        style = ClayButtonStyle.SECONDARY,
                        enabled = !isBackupBusy && !study.active,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Icon(
                            imageVector = CyberIcons.Refresh,
                            contentDescription = null,
                            tint = if (com.blocker.ui.theme.BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF1B5478),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Restore",
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NordicColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (backupStatusMessage.isNotBlank()) {
                    val isOk = backupStatusMessage.contains("successfully", ignoreCase = true)
                    ClayPill(
                        label = backupStatusMessage,
                        tone = if (isOk) ClayPillTone.EMERALD else ClayPillTone.CRIMSON,
                        dotColor = if (isOk) ClayColors.EmeraldText else ClayColors.CrimsonText,
                        small = true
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
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/shell-ninja/Prachir"))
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

        // Support & Feedback Card (Matte-Satin Claymorphism matching app cards)
        ClayCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            tone = ClayTone.DARK,
            contentPadding = PaddingValues(18.dp)
        ) {
            val isDarkSupport = com.blocker.ui.theme.BlockerThemeState.isDark
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ClayIconTile(
                    size = 44.dp,
                    cornerRadius = 15.dp,
                    accentTint = Color(0xFFEA4335)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_mail_3d),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SUPPORT & FEEDBACK",
                        color = ClayColors.CrimsonText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Reach the Developer",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Have feedback, feature ideas, or found a bug? Reach the developer via email.",
                color = NordicColors.TextSecondary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            val btnShape = RoundedCornerShape(50)
            val emailGradient = remember(isDarkSupport) {
                if (isDarkSupport) {
                    Brush.verticalGradient(listOf(Color(0xFF3E1C24), Color(0xFF2B1218)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFFFFF5F4), Color(0xFFFDE2E0)))
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (isDarkSupport) 10.dp else 7.dp,
                        shape = btnShape,
                        clip = false,
                        ambientColor = ClayColors.OuterShadowAmbient,
                        spotColor = ClayColors.OuterShadowSpot
                    )
                    .clip(btnShape)
                    .background(emailGradient)
                    .matteClayCushion(
                        topAlpha = if (isDarkSupport) 0.16f else 0.82f,
                        leftAlpha = if (isDarkSupport) 0.08f else 0.42f,
                        bottomAlpha = if (isDarkSupport) 0.46f else 0.18f,
                        rightAlpha = if (isDarkSupport) 0.24f else 0.10f,
                        highlightColor = Color.White,
                        shadowColor = ClayColors.CushionShadow,
                        topSpreadDp = 10.dp,
                        leftSpreadDp = 8.dp,
                        bottomSpreadDp = 12.dp,
                        rightSpreadDp = 8.dp,
                        cornerRadiusDp = 26.dp,
                        microRimAlpha = if (isDarkSupport) 0.14f else 0.68f
                    )
                    .pressScaleClickable {
                        ContactMeHelper.openEmailSupport(context)
                    }
                    .padding(vertical = 12.dp, horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_mail_3d),
                    contentDescription = "Email Support",
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Email Support",
                        color = NordicColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "shellninja.sh@gmail.com",
                        color = NordicColors.TextSecondary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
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
                painter = painterResource(id = R.drawable.ic_prachir_logo),
                contentDescription = "Prachir Icon",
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
                    text = "Prachir • Version ${com.blocker.BuildConfig.VERSION_NAME}",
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
            subtitle = "Create a strong master password to lock Prachir controls and protect against bypass",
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
            color = ClayColors.WellBody,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, NordicColors.HairlineBorder)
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
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
            shape = RoundedCornerShape(50),
            modifier = Modifier.fillMaxWidth().height(42.dp)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Approved Browsers",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    InfoTooltipIcon(text = "Allow only approved browsers and automatically block proxy or unapproved browsers")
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
                            .background(ClayColors.WellBody)
                            .border(
                                1.dp,
                                if (browser.isApproved) NordicColors.HairlineBorder else NordicColors.AlertMuted.copy(alpha = 0.45f),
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
                                        checkedColor = Color(0xFF26658C),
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
                    tint = Color(0xFF54ACBF),
                    modifier = Modifier.size(20.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = guidance.title,
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    InfoTooltipIcon(text = "Prevent System Cleaners from Stopping Prachir. ${guidance.instruction}")
                }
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

            Button(
                onClick = { com.blocker.BackgroundSurvivalHelper.openBackgroundProtection(context) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF26658C)),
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

    ClayCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        tone = if (isDeviceOwner) ClayTone.HERO else ClayTone.DARK,
        active = isDeviceOwner,
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ClayIconTile(
                    size = 44.dp,
                    cornerRadius = 15.dp,
                    accentTint = if (isDeviceOwner) ClayColors.EmeraldText else NordicColors.AccentPrimary
                ) {
                    ClayVectorIcon(
                        imageVector = CyberIcons.Shield,
                        topColor = if (isDeviceOwner) ClayColors.EmeraldText else if (com.blocker.ui.theme.BlockerThemeState.isDark) Color(0xFFA7EBF2) else Color(0xFF26658C),
                        bottomColor = if (isDeviceOwner) Color(0xFF059669) else if (com.blocker.ui.theme.BlockerThemeState.isDark) Color(0xFF54ACBF) else Color(0xFF023859),
                        modifier = Modifier.size(21.dp)
                    )
                }
                Text(
                    text = "Device Ownership",
                    color = NordicColors.TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                ClayPill(
                    label = if (isDeviceOwner) "Active" else "Not Enabled",
                    tone = if (isDeviceOwner) ClayPillTone.EMERALD else ClayPillTone.NEUTRAL,
                    dotColor = if (isDeviceOwner) ClayColors.EmeraldText else ClayColors.NeutralChipText,
                    small = true
                )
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
                ClayWell(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { guideExpanded = !guideExpanded },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (guideExpanded) "Hide Setup" else "Show Optional PC Setup (Advanced)",
                            color = NordicColors.TextPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (guideExpanded) CyberIcons.ExpandLess else CyberIcons.ExpandMore,
                            contentDescription = null,
                            tint = Color(0xFF54ACBF),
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
                        ClayWell(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                Text(
                                    text = adbCmd,
                                    color = NordicColors.TextPrimary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ClayButton(
                                onClick = {
                                    clipboardManager.setText(androidx.compose.ui.text.AnnotatedString(adbCmd))
                                    copiedNotice = true
                                },
                                modifier = Modifier.weight(1f).height(44.dp),
                                style = ClayButtonStyle.PRIMARY,
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    painter = painterResource(id = com.blocker.R.drawable.ic_copy),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (copiedNotice) "Copied!" else "Copy Command",
                                    color = Color.White,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            ClayButton(
                                onClick = {
                                    repo.refreshDebuggingUnlockState()
                                    repo.refreshAll()
                                },
                                modifier = Modifier.weight(1f).height(44.dp),
                                style = ClayButtonStyle.SECONDARY,
                                shape = RoundedCornerShape(16.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Icon(
                                    imageVector = CyberIcons.Refresh,
                                    contentDescription = null,
                                    tint = Color(0xFF54ACBF),
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Verify Status",
                                    color = NordicColors.TextPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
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

                    ClayWell(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ClayPill(
                                label = activePillLabel,
                                tone = ClayPillTone.ACCENT,
                                icon = CyberIcons.Clock,
                                small = true
                            )
                            Text(
                                text = activeDescription,
                                color = NordicColors.TextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                            ClayButton(
                                onClick = { repo.lockDebuggingNow() },
                                modifier = Modifier.fillMaxWidth().height(42.dp),
                                style = ClayButtonStyle.SECONDARY,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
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
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val buttonText = if (isDeviceOwner) {
                            "Unlock USB / Wireless Debugging (15 min)"
                        } else {
                            "Unlock USB / Wireless Debugging (5 min)"
                        }
                        val helperCopy = if (isDeviceOwner) {
                            "Requires completing a timed shuffled-word typing challenge before debugging can be enabled for 15 minutes."
                        } else {
                            "Requires completing a timed shuffled-word typing challenge before debugging can be enabled for 5 minutes."
                        }
                        ClayButton(
                            onClick = { showTypingChallengeDialog = true },
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            style = ClayButtonStyle.SECONDARY,
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_keyboard_shield),
                                contentDescription = null,
                                tint = Color(0xFF54ACBF),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = buttonText,
                                color = NordicColors.TextPrimary,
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
                ClayButton(
                    onClick = { showRemoveDialog = true },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    style = ClayButtonStyle.DESTRUCTIVE,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = "Remove Kernel Lock",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (showTypingChallengeDialog) {
        DebuggingTypingChallengeDialog(
            onDismiss = { showTypingChallengeDialog = false },
            onChallengePassed = {
                repo.unlockDebuggingAfterChallenge()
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
        else -> Color(0xFF54ACBF)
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
            colors = listOf(Color(0xFF011C40), Color(0xFF042E4D), Color(0xFF02233E))
        )
    }
    val modalSheen = remember {
        Brush.verticalGradient(
            colors = listOf(Color(0x2654ACBF), Color(0x0D26658C), Color.Transparent)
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
        DimmedPopupScrim(
            onDismissRequest = onDismiss,
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            ClayCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                cornerRadius = 26.dp,
                tone = ClayTone.HERO,
                active = true,
                contentPadding = PaddingValues(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    // Header Row: custom SVG emblem, title/subtitle, monotonic countdown pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ClayIconTile(size = 44.dp, cornerRadius = 15.dp) {
                            ClayVectorIcon(
                                painter = painterResource(id = R.drawable.ic_keyboard_shield),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Debugging Unlock Challenge",
                                color = NordicColors.TextPrimary,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Type the exact paragraph before time runs out",
                                color = NordicColors.TextSecondary,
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

                    // Progress Strip: thin animated Luna bar + word counter
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Progress",
                                color = NordicColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${progress.matchedWordCount} / ${progress.totalWordCount} words",
                                color = NordicColors.AccentPrimary,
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
                                .background(ClayColors.WellBody)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressFraction)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = listOf(Color(0xFF54ACBF), Color(0xFF26658C))
                                        )
                                    )
                            )
                        }
                    }

                    // Shuffled Paragraph Reading Card (full height for all words without scrolling on standard viewports)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                            .clip(RoundedCornerShape(14.dp))
                            .background(ClayColors.WellBody)
                            .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(14.dp))
                            .padding(14.dp)
                    ) {
                        val isDarkChallenge = com.blocker.ui.theme.BlockerThemeState.isDark
                        val completedAccent = if (isDarkChallenge) Color(0xFFA7EBF2).copy(alpha = 0.65f) else Color(0xFF1B5478)
                        val upcomingMuted = if (isDarkChallenge) Color.White.copy(alpha = 0.45f) else Color(0xFF3F6A7E)
                        val errorRed = NordicColors.AlertDanger
                        val focusBg = if (isDarkChallenge) Color(0x3D26658C) else Color(0xFFBAE6FD)
                        val activeOkColor = if (isDarkChallenge) Color.White else Color(0xFF011C40)

                        val annotatedParagraph = remember(challenge, progress) {
                            buildAnnotatedString {
                                challenge.words.forEachIndexed { idx, w ->
                                    if (idx > 0) {
                                        withStyle(SpanStyle(color = upcomingMuted)) {
                                            append(" ")
                                        }
                                    }
                                    val wordState = progress.wordVisualStates.getOrNull(idx)
                                    if (wordState == null) {
                                        withStyle(SpanStyle(color = upcomingMuted)) { append(w) }
                                    } else if (wordState.isUpcoming) {
                                        withStyle(SpanStyle(color = upcomingMuted)) { append(w) }
                                    } else if (wordState.isFocused) {
                                        val charStates = wordState.charStates
                                        w.forEachIndexed { charIdx, ch ->
                                            val cs = charStates.getOrElse(charIdx) { TypingChallengeEngine.CharRenderState.ACTIVE_UNTYPED }
                                            val chColor = if (cs == TypingChallengeEngine.CharRenderState.ACTIVE_MISTYPED) errorRed else activeOkColor
                                            withStyle(
                                                SpanStyle(
                                                    color = chColor,
                                                    background = focusBg,
                                                    textDecoration = TextDecoration.Underline,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            ) {
                                                append(ch)
                                            }
                                        }
                                        if (wordState.overflowTyped.isNotEmpty()) {
                                            withStyle(
                                                SpanStyle(
                                                    color = errorRed,
                                                    background = focusBg,
                                                    textDecoration = TextDecoration.Underline,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            ) {
                                                append(wordState.overflowTyped)
                                            }
                                        }
                                    } else {
                                        // Completed word (idx < activeWordIndex)
                                        val charStates = wordState.charStates
                                        if (!wordState.hasMismatch) {
                                            withStyle(
                                                SpanStyle(
                                                    color = completedAccent,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            ) {
                                                append(w)
                                            }
                                        } else {
                                            w.forEachIndexed { charIdx, ch ->
                                                val cs = charStates.getOrElse(charIdx) { TypingChallengeEngine.CharRenderState.COMPLETED_MISMATCH }
                                                val chColor = if (cs == TypingChallengeEngine.CharRenderState.COMPLETED_MISMATCH) errorRed else completedAccent
                                                withStyle(
                                                    SpanStyle(
                                                        color = chColor,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                ) {
                                                    append(ch)
                                                }
                                            }
                                            if (wordState.overflowTyped.isNotEmpty()) {
                                                withStyle(SpanStyle(color = errorRed, fontWeight = FontWeight.Bold)) {
                                                    append(wordState.overflowTyped)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = annotatedParagraph,
                            fontSize = 14.5.sp,
                            lineHeight = 21.sp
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
                                color = NordicColors.TextPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Typing Input Field (recessed surface, 14dp corners, Luna focus border)
                    val fieldBorderColor = when {
                        pasteWarning || isFailed -> NordicColors.AlertDanger
                        isInputFocused -> NordicColors.AccentPrimary
                        else -> NordicColors.HairlineBorder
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
                                    color = NordicColors.TextMuted,
                                    fontSize = 13.5.sp
                                )
                            },
                            keyboardOptions = KeyboardOptions(
                                autoCorrect = false,
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (isInputFocused) {
                                        Modifier.border(
                                            width = 1.5.dp,
                                            color = NordicColors.AccentPrimary.copy(alpha = 0.55f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                    } else Modifier
                                ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ClayColors.WellBody,
                                unfocusedContainerColor = ClayColors.WellBody,
                                disabledContainerColor = ClayColors.WellBody.copy(alpha = 0.65f),
                                focusedBorderColor = fieldBorderColor,
                                unfocusedBorderColor = fieldBorderColor,
                                disabledBorderColor = Color(0x4DEF4444),
                                focusedTextColor = NordicColors.TextPrimary,
                                unfocusedTextColor = NordicColors.TextPrimary,
                                disabledTextColor = NordicColors.TextMuted,
                                cursorColor = NordicColors.AccentPrimary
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

@Composable
private fun SettingsPermissionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    granted: Boolean,
    allowLabel: String = "Allow",
    reopenOnGranted: Boolean = false,
    onAllow: () -> Unit
) {
    val isDark = BlockerThemeState.isDark
    val tileBg = if (granted) ClayColors.EmeraldBody else if (isDark) Color(0xFF0A3A5C) else Color(0xFFD9EEF4)
    val iconTint = if (granted) ClayColors.EmeraldText else if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tileBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    color = NordicColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (granted) {
            ClayPill(
                label = "Granted",
                tone = ClayPillTone.EMERALD,
                icon = CyberIcons.Check,
                small = true,
                onClick = if (reopenOnGranted) onAllow else null
            )
        } else {
            ClayPill(
                label = allowLabel,
                tone = ClayPillTone.ACCENT,
                small = true,
                onClick = onAllow
            )
        }
    }
}
