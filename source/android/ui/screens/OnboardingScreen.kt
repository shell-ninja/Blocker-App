package com.blocker.ui.screens

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.blocker.AllowedGrantType
import com.blocker.BlockerDeviceAdminReceiver
import com.blocker.PermissionAutoReturnMonitor
import com.blocker.PermissionType
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.blocker.MainActivity
import com.blocker.PermissionFlowTracker
import com.blocker.R
import com.blocker.data.BlockerRepository
import com.blocker.engine.tamper.AccessibilityPauseState
import com.blocker.ui.components.CyberIcons
import com.blocker.ui.components.Elevated3DCard
import com.blocker.ui.components.NordicSwitch

@Composable
fun OnboardingScreen(
    repo: BlockerRepository,
    onComplete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val perms by repo.permissionsState.collectAsState()
    val scrollState = rememberScrollState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var showPermissionGuideSheet by remember { mutableStateOf(false) }

    var isBatteryGranted by remember {
        mutableStateOf(
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true
        )
    }

    val deviceAdminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        PermissionFlowTracker.clearGrantWindow()
        PermissionAutoReturnMonitor.cancel()
        repo.refreshPermissions()
        if (PermissionAutoReturnMonitor.isPermissionGranted(context, PermissionType.DEVICE_ADMIN)) {
            PermissionAutoReturnMonitor.reportGrantedFeedback(PermissionType.DEVICE_ADMIN)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryGranted = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true
                repo.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val totalCount = 4
    val effectiveBatteryGranted = isBatteryGranted || perms.batteryOptimizationsIgnored
    val grantedCount = listOf(
        perms.accessibility,
        perms.overlay,
        perms.deviceAdmin,
        effectiveBatteryGranted
    ).count { it }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header Section
        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF1B1536)),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.mipmap.ic_launcher),
                contentDescription = "Blocker Icon",
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "System Permissions",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF5F3FF),
            textAlign = TextAlign.Center
        )

        Text(
            text = "Grant the permissions below so Blocker can enforce focus, silence distractions, and prevent tampering.",
            fontSize = 13.sp,
            color = Color(0xFF9E94C4),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Surface(
            color = Color(0xFF1B1536),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFF4C3B87))
        ) {
            Text(
                text = "$grantedCount of $totalCount Granted",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (grantedCount == totalCount) Color(0xFF34D399) else Color(0xFFA78BFA),
                maxLines = 1,
                softWrap = false
            )
        }

        // Prominent Trust Guide Trigger Button
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { showPermissionGuideSheet = true },
            color = Color(0xFF16102B),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color(0xFF5B44A3).copy(alpha = 0.7f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF8B5CF6).copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_shield_info),
                        contentDescription = null,
                        tint = Color(0xFFC4B5FD),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Why are these permissions needed?",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF5F3FF),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "100% offline • Zero data collected • Never leaves your device",
                        fontSize = 11.5.sp,
                        color = Color(0xFFA59BC8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = CyberIcons.ChevronRight,
                    contentDescription = "Open guide",
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 1. Display Over Other Apps (First for Android 10-15+ BAL exemption + reliable auto-return)
        PermissionSetupCard(
            title = "Display Over Other Apps",
            description = "Step 1: Shows instant block overlays and lets Blocker auto-return as permissions are granted.",
            iconVector = CyberIcons.Layers,
            isGranted = perms.overlay,
            onGrantClick = { repo.openPermissionSettings(context, "overlay", returnRoute = "onboarding") }
        )

        // 2. Accessibility Service
        PermissionSetupCard(
            title = "Accessibility Service",
            description = "Core web, app, and anti-tamper protection in real time.",
            iconVector = CyberIcons.Eye,
            isGranted = perms.accessibility,
            onGrantClick = { repo.openPermissionSettings(context, "accessibility", returnRoute = "onboarding") }
        )

        // 3. Device Administrator (Direct system activity result)
        PermissionSetupCard(
            title = "Device Administrator",
            description = "Prevents impulsive uninstallation while Protection Mode is active.",
            iconVector = CyberIcons.ShieldCheck,
            isGranted = perms.deviceAdmin,
            onGrantClick = {
                PermissionFlowTracker.beginFeatureGrant(AllowedGrantType.DEVICE_ADMIN)
                val adminComponent = ComponentName(context, BlockerDeviceAdminReceiver::class.java)
                val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                    putExtra(
                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Blocker requires Device Administrator permission to prevent unauthorized uninstallation while protection is active."
                    )
                }
                val launched = runCatching {
                    deviceAdminLauncher.launch(intent)
                    true
                }.getOrDefault(false)
                if (!launched) {
                    repo.openPermissionSettings(context, "deviceAdmin", returnRoute = "onboarding")
                }
            }
        )

        // 4. Unrestricted Battery / Background Survival (Direct system dialog + fallback watch)
        PermissionSetupCard(
            title = "Unrestricted Battery (Recommended)",
            description = "Stops system memory cleaners from closing Blocker in the background.",
            iconVector = CyberIcons.Battery,
            isGranted = effectiveBatteryGranted,
            onGrantClick = {
                PermissionFlowTracker.beginFeatureGrant(AllowedGrantType.BATTERY_UNRESTRICTED)
                PermissionAutoReturnMonitor.startWatching(
                    context,
                    PermissionType.BATTERY_UNRESTRICTED,
                    "onboarding"
                )
                val pkgUri = Uri.parse("package:${context.packageName}")
                val directOk = runCatching {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (!directOk) {
                    val fallbackOk = runCatching {
                        val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(fallback)
                        true
                    }.getOrDefault(false)
                    if (!fallbackOk) {
                        PermissionAutoReturnMonitor.cancel()
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(10.dp))

        val pauseState by AccessibilityPauseState.stateFlow.collectAsState()
        LaunchedEffect(Unit) { AccessibilityPauseState.load(context) }

        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = "10-Minute Filtering Pause (Optional)",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFF5F3FF),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Temporarily pauses website, keyword, and app filtering for 10 minutes. Accessibility Service and uninstall protection remain active.",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFF9E94C4)
                    )
                }
                NordicSwitch(
                    checked = pauseState.allowTempPauseOptIn,
                    onCheckedChange = { AccessibilityPauseState.setOptIn(context, it) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val coreGranted = perms.accessibility && perms.deviceAdmin && perms.overlay && effectiveBatteryGranted

        if (coreGranted) {
            Button(
                onClick = {
                    AccessibilityPauseState.finalizeOptInDecision(
                        context,
                        AccessibilityPauseState.load(context).allowTempPauseOptIn
                    )
                    repo.setCompletedPermissions(true)
                    com.blocker.PermissionFlowTracker.isOnPermissionSetupScreen = false
                    onComplete()
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF8B5CF6),
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Continue to Dashboard",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Button(
                onClick = { },
                enabled = false,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    disabledContainerColor = Color(0xFF2B224D).copy(alpha = 0.5f),
                    disabledContentColor = Color(0xFF9E94C4).copy(alpha = 0.6f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(
                    text = "Enable Required Permissions Above ($grantedCount/$totalCount)",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }

    if (showPermissionGuideSheet) {
        com.blocker.ui.components.GlassModalBottomSheet(
            onDismissRequest = { showPermissionGuideSheet = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF8B5CF6).copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_shield_info),
                            contentDescription = null,
                            tint = Color(0xFFC4B5FD),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Privacy & Permission Guide",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF5F3FF)
                        )
                        Text(
                            text = "Every permission is strictly on-device and transparent",
                            fontSize = 12.sp,
                            color = Color(0xFFA59BC8)
                        )
                    }
                }

                PermissionGuideItemCard(
                    icon = CyberIcons.Eye,
                    title = "Accessibility Service",
                    whyNeeded = "Detects blocked adult sites, keywords, short-form reels, and unauthorized settings changes in real time.",
                    privacyGuarantee = "Runs 100% on-device; never records keystrokes, passwords, or private chats (messaging apps are excluded)."
                )

                PermissionGuideItemCard(
                    icon = CyberIcons.Layers,
                    title = "Display Over Other Apps (Overlay)",
                    whyNeeded = "Shows the instant block screen when a restricted site, keyword, or locked app is opened.",
                    privacyGuarantee = "Only draws temporary block banners and tamper curtains."
                )

                PermissionGuideItemCard(
                    icon = CyberIcons.ShieldCheck,
                    title = "Device Administrator",
                    whyNeeded = "Prevents impulsive one-tap uninstallation while Protection Mode is active.",
                    privacyGuarantee = "Cannot wipe your phone or read personal files."
                )

                PermissionGuideItemCard(
                    icon = CyberIcons.Battery,
                    title = "Unrestricted Battery & Background Survival",
                    whyNeeded = "Stops Android's built-in memory and RAM cleaners from silently shutting Blocker down in the background.",
                    privacyGuarantee = "Uses minimal battery with no background network traffic."
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF10B981).copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = CyberIcons.Check,
                            contentDescription = null,
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Blocker works completely offline. No servers, no analytics, no personal data collection.",
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            color = Color(0xFFD1FAE5),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                com.blocker.ui.components.AccentGlassPrimaryButton(
                    text = "Got It",
                    onClick = { showPermissionGuideSheet = false },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun PermissionGuideItemCard(
    icon: ImageVector,
    title: String,
    whyNeeded: String,
    privacyGuarantee: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF151029),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF5F3FF)
                )
            }
            Text(
                text = "Why it's needed: $whyNeeded",
                fontSize = 12.sp,
                lineHeight = 16.5.sp,
                color = Color(0xFFD4CEF0)
            )
            Text(
                text = "Privacy guarantee: $privacyGuarantee",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = Color(0xFF34D399)
            )
        }
    }
}

@Composable
fun PermissionSetupCard(
    title: String,
    description: String,
    iconVector: ImageVector,
    isGranted: Boolean,
    onGrantClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF110D22),
        border = BorderStroke(1.dp, if (isGranted) Color(0xFF10B981) else Color(0xFF2B224D))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Left Icon Box (Fixed 42.dp)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF1B1536)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    iconVector,
                    contentDescription = null,
                    tint = Color(0xFFA78BFA),
                    modifier = Modifier.size(20.dp)
                )
            }

            // 2. Center Title & Description Column (Takes remaining width cleanly)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF5F3FF),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = description,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFF9E94C4),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 3. Right Action Button or Granted Badge (Fixed single-line pill, never wraps!)
            if (isGranted) {
                Surface(
                    color = Color(0xFF064E3B).copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "Granted",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF34D399),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                Button(
                    onClick = onGrantClick,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text(
                        text = "Enable",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
