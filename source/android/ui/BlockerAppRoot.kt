package com.blocker.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.blocker.ProtectionRoutes
import com.blocker.R
import com.blocker.data.BlockerRepository
import com.blocker.ui.components.AccentGlassColors
import com.blocker.ui.components.BrandTopBar
import com.blocker.ui.components.ClayCard
import com.blocker.ui.components.ClayColors
import com.blocker.ui.components.ClayIconBadge
import com.blocker.ui.components.ClayIconTile
import com.blocker.ui.components.ClayTone
import com.blocker.ui.components.ClayVectorIcon
import com.blocker.ui.components.CyberIcons
import com.blocker.ui.components.NordicTexturedScaffold
import com.blocker.ui.components.matteClayCushion
import com.blocker.ui.screens.*
import com.blocker.ui.theme.NordicColors

enum class NavTab(val label: String, val icon: ImageVector) {
    HOME("Home", CyberIcons.Home),
    FOCUS("Focus", CyberIcons.Focus),
    APPS("Apps", CyberIcons.Apps),
    WEB("Web", CyberIcons.Web),
    SETTINGS("Settings", CyberIcons.Settings)
}

@Composable
fun BlockerAppRoot(
    repo: BlockerRepository,
    modifier: Modifier = Modifier
) {
    val perms by repo.permissionsState.collectAsState()
    val focus by repo.focusState.collectAsState()
    val study by repo.studyState.collectAsState()
    val protection by repo.protectionState.collectAsState()
    val securityLock by repo.securityLockState.collectAsState()

    var currentTab by remember { mutableStateOf(NavTab.HOME) }
    var openDeviceOwnerSetup by remember { mutableStateOf(false) }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ProtectionRoutes.HOME
    val fullScreenRoutes = remember {
        setOf(
            ProtectionRoutes.PROTECTION_BRIEFING,
            ProtectionRoutes.PROTECTION_FINAL_CONFIRM
        )
    }

    LaunchedEffect(com.blocker.MainActivity.requestedTab) {
        when (com.blocker.MainActivity.requestedTab) {
            "focus" -> {
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.FOCUS
                com.blocker.MainActivity.requestedTab = null
            }
            "device_owner" -> {
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.SETTINGS
                openDeviceOwnerSetup = true
                com.blocker.MainActivity.requestedTab = null
            }
        }
    }
    val permissionsDone = remember { repo.hasCompletedPermissions() }
    var showOnboarding by remember { mutableStateOf(!permissionsDone) }

    val autoReturnRoute by com.blocker.PermissionAutoReturnMonitor.pendingReturnRoute.collectAsState()
    val grantedFeedback by com.blocker.PermissionAutoReturnMonitor.grantedFeedback.collectAsState()

    LaunchedEffect(autoReturnRoute) {
        val route = autoReturnRoute ?: return@LaunchedEffect
        when (route) {
            "onboarding" -> if (!repo.hasCompletedPermissions()) showOnboarding = true
            "home" -> {
                showOnboarding = false
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.HOME
            }
            "focus" -> {
                showOnboarding = false
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.FOCUS
            }
            "apps" -> {
                showOnboarding = false
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.APPS
            }
            "settings" -> {
                showOnboarding = false
                navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                currentTab = NavTab.SETTINGS
            }
        }
        repo.refreshPermissions()
        com.blocker.PermissionAutoReturnMonitor.consumePendingReturnRoute()
    }

    LaunchedEffect(grantedFeedback) {
        if (grantedFeedback != null) {
            kotlinx.coroutines.delay(2400L)
            com.blocker.PermissionAutoReturnMonitor.clearGrantedFeedback()
        }
    }

    DisposableEffect(showOnboarding) {
        com.blocker.PermissionFlowTracker.isOnPermissionSetupScreen = showOnboarding
        onDispose {
            com.blocker.PermissionFlowTracker.isOnPermissionSetupScreen = false
        }
    }
    val isAppLocked = securityLock.isParentLockEnabled && !securityLock.isAppUnlocked

    // Back button interception during active lockouts
    BackHandler(enabled = study.active || focus.active || isAppLocked) {
        // Prevent exiting during active lockout
    }

    NordicTexturedScaffold(modifier = modifier) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!showOnboarding && !study.active && !isAppLocked &&
                    currentRoute !in fullScreenRoutes
                ) {
                    CyberBottomNav(
                        selectedTab = currentTab,
                        onTabSelected = { currentTab = it },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isAppLocked -> {
                        ParentLockScreen(
                            repo = repo,
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(innerPadding)
                        )
                    }
                    showOnboarding -> {
                        OnboardingScreen(
                            repo = repo,
                            onComplete = {
                                repo.setCompletedPermissions(true)
                                showOnboarding = false
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(innerPadding)
                        )
                    }
                    study.active -> {
                        FocusScreen(
                            repo = repo,
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .imePadding()
                                .padding(innerPadding)
                        )
                    }
                    else -> {
                        NavHost(
                            navController = navController,
                            startDestination = ProtectionRoutes.HOME,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(ProtectionRoutes.HOME) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .imePadding()
                                        .padding(innerPadding)
                                ) {
                                    val isDarkTheme = com.blocker.ui.theme.BlockerThemeState.isDark
                                    val themeReveal = com.blocker.LocalThemeRevealController.current
                                    BrandTopBar(
                                        isProtected = protection.isActive,
                                        isDarkTheme = isDarkTheme,
                                        onToggleTheme = { center ->
                                            if (themeReveal != null) {
                                                themeReveal(center)
                                            } else {
                                                val next = if (isDarkTheme) {
                                                    com.blocker.BlockerStore.THEME_LIGHT
                                                } else {
                                                    com.blocker.BlockerStore.THEME_DARK
                                                }
                                                repo.setAppThemeMode(next)
                                            }
                                        },
                                        onWarningClick = {
                                            navController.navigate(ProtectionRoutes.PROTECTION_BRIEFING) {
                                                launchSingleTop = true
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        Crossfade(
                                            targetState = currentTab,
                                            animationSpec = tween(180),
                                            label = "tab_crossfade"
                                        ) { tab ->
                                            when (tab) {
                                                NavTab.HOME -> HomeScreen(
                                                    repo = repo,
                                                    onNavigateToFocus = { currentTab = NavTab.FOCUS },
                                                    onNavigateToProtectionBriefing = {
                                                        navController.navigate(ProtectionRoutes.PROTECTION_BRIEFING) {
                                                            launchSingleTop = true
                                                        }
                                                    }
                                                )
                                                NavTab.FOCUS -> FocusScreen(repo = repo)
                                                NavTab.APPS -> AppBlockerScreen(repo = repo)
                                                NavTab.WEB -> BlocklistScreen(repo = repo)
                                                NavTab.SETTINGS -> SettingsScreen(
                                                    repo = repo,
                                                    openDeviceOwnerSetup = openDeviceOwnerSetup,
                                                    onDeviceOwnerSetupConsumed = { openDeviceOwnerSetup = false },
                                                    onNavigateToProtectionBriefing = {
                                                        navController.navigate(ProtectionRoutes.PROTECTION_BRIEFING) {
                                                            launchSingleTop = true
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            composable(ProtectionRoutes.PROTECTION_BRIEFING) {
                                ProtectionBriefingScreen(
                                    onBack = { navController.popBackStack() },
                                    onContinue = {
                                        navController.navigate(ProtectionRoutes.PROTECTION_FINAL_CONFIRM) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onSetupDeviceOwnerFirst = {
                                        navController.popBackStack(ProtectionRoutes.HOME, inclusive = false)
                                        openDeviceOwnerSetup = true
                                        currentTab = NavTab.SETTINGS
                                    }
                                )
                            }

                            composable(ProtectionRoutes.PROTECTION_FINAL_CONFIRM) {
                                ProtectionFinalConfirmScreen(
                                    onConfirm = {
                                        repo.activateProtectionMode()
                                        currentTab = NavTab.HOME
                                        navController.navigate(ProtectionRoutes.HOME) {
                                            popUpTo(ProtectionRoutes.HOME) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    },
                                    onQuit = {
                                        // Leaves isProtectionActive == false; Activity finished inside screen
                                    },
                                    onBack = { navController.popBackStack() }
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = grantedFeedback != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            grantedFeedback?.let { feedback ->
                ClayCard(
                    cornerRadius = 22.dp,
                    tone = ClayTone.HERO,
                    active = true,
                    onClick = { com.blocker.PermissionAutoReturnMonitor.clearGrantedFeedback() },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ClayIconTile(
                            size = 38.dp,
                            cornerRadius = 12.dp,
                            accentTint = NordicColors.SuccessMuted
                        ) {
                            ClayVectorIcon(
                                imageVector = CyberIcons.Check,
                                topColor = ClayColors.EmeraldText,
                                bottomColor = Color(0xFF10B981),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "${feedback.permissionType.displayName} Granted",
                                color = AccentGlassColors.Title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Returned to Prachir",
                                color = AccentGlassColors.Caption,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CyberBottomNav(
    selectedTab: NavTab,
    onTabSelected: (NavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val dockShape = RoundedCornerShape(24.dp)
    val haptics = LocalHapticFeedback.current
    val isDarkTheme = com.blocker.ui.theme.BlockerThemeState.isDark
    val dockBrush = remember(isDarkTheme) {
        Brush.linearGradient(listOf(ClayColors.CardTopLeft, ClayColors.CardBottomRight))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 16.dp,
                    shape = dockShape,
                    clip = false,
                    ambientColor = ClayColors.OuterShadowAmbient,
                    spotColor = ClayColors.OuterShadowSpot
                )
                .clip(dockShape)
                .background(dockBrush)
                .matteClayCushion(
                    topAlpha = 0.10f,
                    leftAlpha = 0.06f,
                    bottomAlpha = 0.48f,
                    rightAlpha = 0.26f,
                    highlightColor = Color.White,
                    shadowColor = ClayColors.CushionShadow,
                    topSpreadDp = 12.dp,
                    bottomSpreadDp = 14.dp,
                    cornerRadiusDp = 24.dp,
                    microRimAlpha = 0.08f
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavTab.values().forEach { tab ->
                val isSelected = selectedTab == tab
                val inactiveColor = if (isDarkTheme) Color(0xFF7BA8BC) else Color(0xFF4C768A)
                val activeLabelColor = if (isDarkTheme) Color(0xFFA7EBF2) else Color(0xFF011C40)
                val activeIconColor = if (isDarkTheme) Color(0xFFA7EBF2) else Color(0xFFFFFFFF)
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) activeLabelColor else inactiveColor,
                    animationSpec = tween(180),
                    label = "dock_label_color"
                )
                val iconColor by animateColorAsState(
                    targetValue = if (isSelected) activeIconColor else inactiveColor,
                    animationSpec = tween(180),
                    label = "dock_icon_color"
                )
                val pillWidth by animateDpAsState(
                    targetValue = if (isSelected) 54.dp else 40.dp,
                    animationSpec = tween(180),
                    label = "dock_pill_width"
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTabSelected(tab)
                        }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val activePillBrush = remember(isDarkTheme) {
                        Brush.linearGradient(
                            listOf(Color(0xFF26658C), Color(0xFF1F5D83))
                        )
                    }

                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(width = pillWidth, height = 32.dp)
                                .shadow(
                                    elevation = 8.dp,
                                    shape = RoundedCornerShape(50),
                                    clip = false,
                                    ambientColor = ClayColors.PrimaryShadowAmbient,
                                    spotColor = ClayColors.PrimaryShadowSpot
                                )
                                .clip(RoundedCornerShape(50))
                                .background(activePillBrush)
                                .matteClayCushion(
                                    topAlpha = 0.22f,
                                    leftAlpha = 0.12f,
                                    bottomAlpha = 0.36f,
                                    rightAlpha = 0.18f,
                                    highlightColor = Color.White,
                                    shadowColor = ClayColors.PrimaryInnerShadow,
                                    topSpreadDp = 10.dp,
                                    bottomSpreadDp = 12.dp,
                                    cornerRadiusDp = 16.dp,
                                    microRimAlpha = 0.15f
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = iconColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier.size(width = pillWidth, height = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = iconColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = tab.label,
                        color = labelColor,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
