package com.blocker.ui.screens

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.data.AppItem
import com.blocker.data.BlockerRepository
import com.blocker.ui.components.*
import com.blocker.ui.theme.*

@Composable
fun AppBlockerScreen(
    repo: BlockerRepository,
    modifier: Modifier = Modifier
) {
    val apps by repo.installedApps.collectAsState()
    val isRefreshing by repo.isRefreshingApps.collectAsState()
    val pendingAppUnblocks by repo.pendingAppUnblocks.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var filterTab by remember { mutableStateOf(0) } // 0 = All, 1 = Blocked, 2 = User, 3 = System
    var selectedAppForLimit by remember { mutableStateOf<AppItem?>(null) }
    var pendingUnblockConfirmApp by remember { mutableStateOf<AppItem?>(null) }
    var appsSubTab by remember { mutableStateOf(0) } // 0 = Block Apps, 1 = Daily Usage

    LaunchedEffect(Unit) {
        repo.tickPendingAppUnblocks()
    }
    LaunchedEffect(pendingAppUnblocks.isNotEmpty()) {
        while (pendingAppUnblocks.isNotEmpty()) {
            kotlinx.coroutines.delay(1000L)
            repo.tickPendingAppUnblocks()
        }
    }

    val filteredApps = remember(apps, searchQuery, filterTab) {
        apps.filter { app ->
            val matchesQuery = searchQuery.isBlank() ||
                app.label.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)

            val matchesTab = when (filterTab) {
                1 -> app.isBlocked
                2 -> !app.isSystem
                3 -> app.isSystem
                else -> true
            }

            matchesQuery && matchesTab
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        // Top Sub-Tab Switcher: Block Apps vs Usage Limits vs Daily Usage
        val activeKeycapBrush = remember {
            Brush.verticalGradient(
                listOf(Color(0xFF8B5CF6), Color(0xFF6D28D9))
            )
        }
        val activeKeycapBorder = remember {
            Brush.verticalGradient(
                listOf(Color(0xFFA78BFA).copy(alpha = 0.85f), Color(0xFF4C1D95).copy(alpha = 0.35f))
            )
        }

        Recessed3DWell(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // 1. Block Apps
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (appsSubTab == 0) {
                                Modifier
                                    .background(activeKeycapBrush)
                                    .border(1.2.dp, activeKeycapBorder, RoundedCornerShape(12.dp))
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable { appsSubTab = 0 }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Block Apps",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (appsSubTab == 0) Color.White else NordicColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // 2. Usage Limits
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (appsSubTab == 1) {
                                Modifier
                                    .background(activeKeycapBrush)
                                    .border(1.2.dp, activeKeycapBorder, RoundedCornerShape(12.dp))
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable { appsSubTab = 1 }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Usage Limits",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (appsSubTab == 1) Color.White else NordicColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // 3. Daily Usage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (appsSubTab == 2) {
                                Modifier
                                    .background(activeKeycapBrush)
                                    .border(1.2.dp, activeKeycapBorder, RoundedCornerShape(12.dp))
                            } else {
                                Modifier.background(Color.Transparent)
                            }
                        )
                        .clickable { appsSubTab = 2 }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Daily Usage",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (appsSubTab == 2) Color.White else NordicColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (appsSubTab == 2) {
            DailyAppUsageView(repo = repo)
        } else if (appsSubTab == 1) {
            SectionHeader(
                title = "App Usage Limits",
                icon = CyberIcons.Clock,
                subtitle = "Set daily runtime allowances before apps are automatically locked"
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search apps to limit...", color = NordicColors.TextSecondary, fontSize = 13.5.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = CyberIcons.Search,
                        contentDescription = null,
                        tint = NordicColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NordicColors.CardSurfaceHero,
                    unfocusedContainerColor = NordicColors.CardSurfaceHero,
                    focusedTextColor = NordicColors.TextPrimary,
                    unfocusedTextColor = NordicColors.TextPrimary,
                    focusedBorderColor = NordicColors.AccentPrimary,
                    unfocusedBorderColor = NordicColors.HairlineBorder
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            val appsWithLimits = remember(apps) { apps.count { it.limitMinutes > 0 } }
            Text(
                text = "$appsWithLimits application(s) have daily time limits active",
                color = NordicColors.AccentSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredApps, key = { it.packageName }, contentType = { "app_row_limit" }) { app ->
                    AppRow(
                        app = app,
                        onToggle = { repo.toggleAppBlock(app.packageName) },
                        onLimitClick = { selectedAppForLimit = app },
                        showLimitSetterOnly = true
                    )
                }
            }
        } else {
            SectionHeader(
                title = "Apps & packages",
                icon = CyberIcons.Apps,
                subtitle = "Prevent launches of distracting or addictive applications"
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Search Input
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search installed apps...", color = NordicColors.TextSecondary, fontSize = 13.5.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = CyberIcons.Search,
                        contentDescription = null,
                        tint = NordicColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = NordicColors.CardSurfaceHero,
                    unfocusedContainerColor = NordicColors.CardSurfaceHero,
                    focusedTextColor = NordicColors.TextPrimary,
                    unfocusedTextColor = NordicColors.TextPrimary,
                    focusedBorderColor = NordicColors.AccentPrimary,
                    unfocusedBorderColor = NordicColors.HairlineBorder
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Filter Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf("All", "Blocked (${apps.count { it.isBlocked }})", "User", "System")
                tabs.forEachIndexed { index, label ->
                    val isSelected = filterTab == index
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) NordicColors.AccentPrimary else NordicColors.CardSurfaceHero)
                            .border(1.dp, if (isSelected) NordicColors.AccentPrimary else NordicColors.HairlineBorder, RoundedCornerShape(10.dp))
                            .clickable { filterTab = index }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) NordicColors.OnAccentPrimary else NordicColors.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (isRefreshing && apps.isEmpty()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(6) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF130F21))
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF1F1938))
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .width(120.dp)
                                            .height(12.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF231C40))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(80.dp)
                                            .height(9.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF1A1432))
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredApps, key = { it.packageName }, contentType = { "app_row" }) { app ->
                        AppRow(
                            app = app,
                            pendingUnblockMs = pendingAppUnblocks[app.packageName] ?: 0L,
                            onToggle = {
                                val isProtected = com.blocker.BlockerStore.active(context) ||
                                    com.blocker.BlockerStore.focusActive(context)
                                if (app.isBlocked && isProtected) {
                                    pendingUnblockConfirmApp = app
                                } else {
                                    repo.toggleAppBlock(app.packageName)
                                }
                            },
                            onCancelUnblock = { repo.cancelAppUnblock(app.packageName) },
                            onLimitClick = { selectedAppForLimit = app },
                            showLimitSetterOnly = false
                        )
                    }
                }
            }
        }
    }

    // Unblock Waiting Period Confirmation Bottom Sheet
    if (pendingUnblockConfirmApp != null) {
        val targetApp = pendingUnblockConfirmApp!!
        val waitText = if (com.blocker.BlockerStore.isTimerDebug()) "3 seconds" else "24 hours"
        GlassModalBottomSheet(
            onDismissRequest = { pendingUnblockConfirmApp = null }
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Start Unblock Waiting Period?",
                    color = NordicColors.TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Protection is active. ${targetApp.label} will remain blocked during the $waitText cooling-off period and will automatically unblock when the timer completes.",
                    color = NordicColors.TextSecondary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AccentGlassSecondaryButton(
                        text = "Keep Blocked",
                        onClick = { pendingUnblockConfirmApp = null },
                        modifier = Modifier.weight(1f)
                    )
                    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
                    AccentGlassPrimaryButton(
                        text = "Start $waitText",
                        onClick = {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            repo.requestAppUnblock(targetApp.packageName)
                            pendingUnblockConfirmApp = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    // App Limit Modal
    if (selectedAppForLimit != null) {
        val app = selectedAppForLimit!!
        AccentGlassDialog(
            onDismissRequest = { selectedAppForLimit = null }
        ) {
            Text(
                text = "Daily Limit: ${app.label}",
                color = AccentGlassColors.Title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Block app once daily usage exceeds limit:",
                color = AccentGlassColors.Body,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(14.dp))
            val limits = listOf(0 to "No Limit", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "1 hour", 120 to "2 hours")
            limits.forEach { (mins, text) ->
                val isCurrent = app.limitMinutes == mins
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isCurrent) Color(0xFF7C4DFF).copy(alpha = 0.25f) else Color.White.copy(alpha = 0.05f))
                        .border(
                            1.dp,
                            if (isCurrent) Color(0xFF9F6BFF).copy(alpha = 0.6f) else Color.Transparent,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable {
                            repo.setAppLimit(app.packageName, mins)
                            selectedAppForLimit = null
                        }
                        .padding(vertical = 10.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = text,
                        color = if (isCurrent) AccentGlassColors.Title else AccentGlassColors.Body,
                        fontSize = 14.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                    )
                    if (isCurrent) {
                        Icon(
                            imageVector = CyberIcons.Check,
                            contentDescription = null,
                            tint = Color(0xFFC4B5FD),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
            Spacer(modifier = Modifier.height(10.dp))
            AccentGlassSecondaryButton(
                text = "Close",
                onClick = { selectedAppForLimit = null },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AppRow(
    app: AppItem,
    pendingUnblockMs: Long = 0L,
    onToggle: () -> Unit,
    onCancelUnblock: () -> Unit = {},
    onLimitClick: () -> Unit,
    showLimitSetterOnly: Boolean = false
) {
    Elevated3DCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // App Icon on Raised Squircle Pedestal
                RaisedSquirclePedestal(size = 44.dp) {
                    AppIconView(
                        drawable = app.icon,
                        modifier = Modifier.size(34.dp),
                        packageName = app.packageName
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Label and Usage
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        color = NordicColors.TextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(2.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val usageMins = app.todayUsageMs / 60_000L
                        Text(
                            text = "${usageMins}m today",
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp
                        )

                        if (app.limitMinutes > 0) {
                            Text(text = " • ", color = NordicColors.TrackMuted, fontSize = 11.sp)
                            Text(
                                text = "Limit: ${app.limitMinutes}m",
                                color = NordicColors.AlertMuted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Limit Picker Button
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (app.limitMinutes > 0) NordicColors.AccentPrimary.copy(alpha = 0.25f) else Color(0xFF1E153D))
                        .border(1.dp, if (app.limitMinutes > 0) NordicColors.AccentPrimary else Color(0xFF2B224D), RoundedCornerShape(8.dp))
                        .clickable(onClick = onLimitClick)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            imageVector = CyberIcons.Clock,
                            contentDescription = null,
                            tint = if (app.limitMinutes > 0) NordicColors.AccentPrimary else NordicColors.TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        if (showLimitSetterOnly) {
                            Text(
                                text = if (app.limitMinutes > 0) "${app.limitMinutes}m" else "Set limit",
                                color = if (app.limitMinutes > 0) NordicColors.AccentPrimary else NordicColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (!showLimitSetterOnly) {
                    Spacer(modifier = Modifier.width(10.dp))
                    NordicSwitch(
                        checked = app.isBlocked,
                        onCheckedChange = { onToggle() }
                    )
                }
            }

            if (pendingUnblockMs > 0L) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1A1033))
                        .border(0.8.dp, NordicColors.AccentPrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val totalSec = (pendingUnblockMs / 1000L).coerceAtLeast(1L)
                    val hrs = totalSec / 3600L
                    val mins = (totalSec % 3600L) / 60L
                    val secs = totalSec % 60L
                    val timeLabel = when {
                        hrs > 0 -> "${hrs}h ${mins}m"
                        mins > 0 -> "${mins}m ${secs}s"
                        else -> "${secs}s"
                    }
                    Text(
                        text = "Unblocking in $timeLabel",
                        color = NordicColors.AccentPrimary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Cancel",
                        color = Color(0xFFFF6B8A),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onCancelUnblock() }
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            // Recessed usage track when limit is configured
            if (app.limitMinutes > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                val usageRatio = ((app.todayUsageMs / 60_000L).toFloat() / app.limitMinutes.toFloat()).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF080512))
                        .border(0.6.dp, Color(0xFF1E153D), RoundedCornerShape(2.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(usageRatio)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (usageRatio >= 1f) NordicColors.AlertMuted
                                else NordicColors.AccentPrimary
                            )
                    )
                }
            }
        }
    }
}

@Composable
fun AppIconView(
    drawable: Drawable?,
    modifier: Modifier = Modifier,
    packageName: String? = null
) {
    if (drawable == null) {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(CyberCardSurface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = CyberIcons.Apps,
                contentDescription = null,
                tint = CyberTextSub,
                modifier = Modifier.size(20.dp)
            )
        }
        return
    }

    val bitmap = remember(drawable, packageName) {
        if (packageName != null) {
            com.blocker.ui.components.AppIconCache.getOrCreate(packageName, drawable)
        } else {
            val targetSize = 96
            val bm = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bm)
            drawable.setBounds(0, 0, targetSize, targetSize)
            drawable.draw(canvas)
            bm.asImageBitmap()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = modifier.clip(RoundedCornerShape(12.dp))
        )
    } else {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(CyberCardSurface)
        )
    }
}
