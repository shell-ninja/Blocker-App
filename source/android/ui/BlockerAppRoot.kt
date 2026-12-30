package com.blocker.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

val LocalBottomNavClearance = compositionLocalOf<Dp> { 0.dp }

private val CIRCLE_NAV_BAR_HEIGHT_DP = 68.dp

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
            ProtectionRoutes.WEEKLY_INSIGHTS,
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

    val showBottomBar = !showOnboarding && !study.active && !isAppLocked &&
        currentRoute !in fullScreenRoutes
    val bottomBarClearanceDp = if (showBottomBar) 16.dp else 0.dp

    NordicTexturedScaffold(modifier = modifier) {
        CompositionLocalProvider(LocalBottomNavClearance provides bottomBarClearanceDp) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            isAppLocked -> {
                                ParentLockScreen(
                                    repo = repo,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .navigationBarsPadding()
                                        .imePadding()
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
                                                onInsightsClick = {
                                                    navController.navigate(ProtectionRoutes.WEEKLY_INSIGHTS) {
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

                                    composable(ProtectionRoutes.WEEKLY_INSIGHTS) {
                                        WeeklyInsightsScreen(
                                            repo = repo,
                                            onBack = { navController.popBackStack() }
                                        )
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

                    // Docked CircleBar cleanly below viewport starting strictly at topEdgeY = 0f
                    if (showBottomBar) {
                        CyberBottomNav(
                            selectedTab = currentTab,
                            onTabSelected = { currentTab = it },
                            modifier = Modifier.fillMaxWidth()
                        )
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
    val tabs = remember { NavTab.values() }
    val selectedIndex = tabs.indexOf(selectedTab).coerceAtLeast(0)
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val isDarkTheme = com.blocker.ui.theme.BlockerThemeState.isDark

    // Strict Luna Palette (Light & Dark, zero purple, #AARRGGBB only)
    val pocketFillColor = if (isDarkTheme) Color(0xFF011C40) else Color(0xFFE4F2F6)
    val barFillColor = if (isDarkTheme) Color(0xFF042E4D) else Color(0xFFF4FBFD)
    val barStrokeColor = if (isDarkTheme) Color(0x26A7EBF2) else Color(0xFFC8E1EB)
    val circleFillColor = if (isDarkTheme) Color(0xFF073B60) else Color(0xFFFFFFFF)
    val circleRimColor = if (isDarkTheme) Color(0x33A7EBF2) else Color(0xFFC2DDE8)
    val activeIconColor = if (isDarkTheme) Color(0xFFA7EBF2) else Color(0xFF1B5478)
    val inactiveColor = if (isDarkTheme) Color(0xFF7BA8BC) else Color(0xFF4C768A)

    // Level CircleBar geometry from topEdgeY = 0f (zero top overhang)
    val barHeightDp = CIRCLE_NAV_BAR_HEIGHT_DP // 68.dp
    val circleDiameterDp = 44.dp
    val iconSizeDp = 24.dp
    val iconCenterYDp = 25.dp // 13dp top .. 37dp bottom for both active & inactive icons
    val circleTopYDp = iconCenterYDp - circleDiameterDp / 2f // 3.dp
    val notchDepthDp = 53.5.dp // ~6.5dp transparent moat around 44dp circle; 14.5dp solid floor
    val rowSidePaddingDp = 8.dp

    val navBottomInsetDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val totalHeightDp = barHeightDp + navBottomInsetDp

    val containerWidthPxRef = remember { floatArrayOf(0f) }
    val hasInitializedRef = remember { booleanArrayOf(false) }
    var measuredWidthPx by remember { mutableStateOf(0f) }
    val centerXAnim = remember { Animatable(0f) }
    val tabProgress = remember {
        tabs.map { Animatable(if (it == selectedTab) 1f else 0f) }
    }

    val animSpecSlide = remember {
        tween<Float>(durationMillis = 280, easing = FastOutSlowInEasing)
    }
    val animSpecLabel = remember {
        tween<Float>(durationMillis = 160, easing = FastOutSlowInEasing)
    }

    fun targetCenterForIndex(index: Int, widthPx: Float): Float {
        if (widthPx <= 0f) return 0f
        val sidePadPx = with(density) { rowSidePaddingDp.toPx() }
        val usableWidth = (widthPx - sidePadPx * 2f).coerceAtLeast(1f)
        val slotWidth = usableWidth / tabs.size.toFloat()
        return sidePadPx + slotWidth * (index + 0.5f)
    }

    LaunchedEffect(measuredWidthPx) {
        if (measuredWidthPx > 0f) {
            val targetX = targetCenterForIndex(selectedIndex, measuredWidthPx)
            centerXAnim.snapTo(targetX)
            hasInitializedRef[0] = true
        }
    }

    LaunchedEffect(selectedIndex) {
        val animEnabled = runCatching {
            android.animation.ValueAnimator.areAnimatorsEnabled() &&
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) > 0f
        }.getOrDefault(true)

        val widthPx = containerWidthPxRef[0]
        if (widthPx > 0f) {
            val targetX = targetCenterForIndex(selectedIndex, widthPx)
            if (!hasInitializedRef[0] || !animEnabled) {
                centerXAnim.snapTo(targetX)
                hasInitializedRef[0] = true
            } else {
                launch {
                    centerXAnim.animateTo(targetValue = targetX, animationSpec = animSpecSlide)
                }
            }
        }

        tabs.indices.forEach { idx ->
            val targetP = if (idx == selectedIndex) 1f else 0f
            if (!animEnabled) {
                tabProgress[idx].snapTo(targetP)
            } else {
                launch {
                    tabProgress[idx].animateTo(
                        targetValue = targetP,
                        animationSpec = if (idx == selectedIndex) animSpecSlide else animSpecLabel
                    )
                }
            }
        }
    }

    val circleRadiusPx = with(density) { (circleDiameterDp / 2f).toPx() }
    val circleTopYPx = with(density) { circleTopYDp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(totalHeightDp)
            .clipToBounds()
            .background(Color.Transparent)
            .onSizeChanged { size ->
                val newW = size.width.toFloat()
                if (newW > 0f && newW != containerWidthPxRef[0]) {
                    containerWidthPxRef[0] = newW
                    measuredWidthPx = newW
                }
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                val barFillPath = Path()
                val topCurvePath = Path()
                val strokePx = 1.dp.toPx()
                val strokeHalf = strokePx * 0.5f
                val rimStroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)

                val sidePadPx = rowSidePaddingDp.toPx()
                val fallbackCx = sidePadPx + ((w - sidePadPx * 2f).coerceAtLeast(1f) / tabs.size.toFloat()) * (selectedIndex + 0.5f)
                val baseHalfSpan = 46.5.dp.toPx()
                val baseP1x = 28.5.dp.toPx()
                val c2y = 10.5.dp.toPx()
                val p1y = iconCenterYDp.toPx() // 25.dp equator
                val bottomY = notchDepthDp.toPx() // 53.5.dp
                val arcOffsetY = (bottomY - p1y) * 0.55228475f
                val c3y = p1y + arcOffsetY
                val minPocketClearancePx = 8.dp.toPx()
                val minShoulderLeadPx = 6.dp.toPx()
                val edgeMarginPx = 1.5.dp.toPx()

                onDrawBehind {
                    if (w <= 0f || h <= 0f) return@onDrawBehind

                    // Read animated centerX strictly in Draw phase (zero recomposition / relayout)
                    val cx = if (hasInitializedRef[0]) centerXAnim.value else fallbackCx

                    val maxEdgeBound = minOf(cx, w - cx).coerceAtLeast(1f)
                    val pocketScale = (maxEdgeBound / (baseP1x + minPocketClearancePx)).coerceIn(0.84f, 1f)
                    val p1x = baseP1x * pocketScale
                    val c2x = p1x
                    val arcOffsetX = p1x * 0.55228475f

                    val minSpan = p1x + minShoulderLeadPx
                    val leftSpan = minOf(baseHalfSpan, (cx - edgeMarginPx).coerceAtLeast(minSpan))
                    val rightSpan = minOf(baseHalfSpan, (w - cx - edgeMarginPx).coerceAtLeast(minSpan))
                    val leftC1x = leftSpan - 0.62f * (leftSpan - p1x)
                    val rightC1x = rightSpan - 0.62f * (rightSpan - p1x)

                    topCurvePath.reset()
                    topCurvePath.moveTo(0f, strokeHalf)
                    topCurvePath.lineTo((cx - leftSpan).coerceIn(0f, w), strokeHalf)
                    topCurvePath.cubicTo(
                        cx - leftC1x, strokeHalf,
                        cx - c2x, c2y,
                        cx - p1x, p1y
                    )
                    topCurvePath.cubicTo(
                        cx - p1x, c3y,
                        cx - arcOffsetX, bottomY,
                        cx, bottomY
                    )
                    topCurvePath.cubicTo(
                        cx + arcOffsetX, bottomY,
                        cx + p1x, c3y,
                        cx + p1x, p1y
                    )
                    topCurvePath.cubicTo(
                        cx + c2x, c2y,
                        cx + rightC1x, strokeHalf,
                        (cx + rightSpan).coerceIn(0f, w), strokeHalf
                    )
                    topCurvePath.lineTo(w, strokeHalf)

                    barFillPath.reset()
                    barFillPath.addPath(topCurvePath)
                    barFillPath.lineTo(w, h)
                    barFillPath.lineTo(0f, h)
                    barFillPath.close()

                    // Recessed pocket fill strictly inside navbar bounds (y >= 0f), then bar path + 1dp contour
                    drawRect(color = pocketFillColor)
                    drawPath(path = barFillPath, color = barFillColor)
                    drawPath(path = topCurvePath, color = barStrokeColor, style = rimStroke)
                }
            }
    ) {
        // Inactive tab items aligned so 24dp icons sit strictly at 13dp..37dp (iconCenterY = 25dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = navBottomInsetDp)
                .height(barHeightDp)
                .padding(horizontal = rowSidePaddingDp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top
        ) {
            tabs.forEachIndexed { idx, tab ->
                val progress = tabProgress[idx]
                val interactionSource = remember { MutableInteractionSource() }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTabSelected(tab)
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 13.dp)
                            .size(iconSizeDp)
                            .graphicsLayer {
                                val p = progress.value
                                alpha = 1f - p
                                translationY = 5.dp.toPx() * p
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = inactiveColor,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Text(
                        text = tab.label,
                        color = inactiveColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .padding(top = 41.dp)
                            .graphicsLayer {
                                val p = progress.value
                                alpha = 1f - p
                                translationY = 5.dp.toPx() * p
                            }
                    )
                }
            }
        }

        // Active 44dp circular button centered at (centerX, 25dp) moving strictly horizontally in graphicsLayer
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val ready = hasInitializedRef[0] && containerWidthPxRef[0] > 0f
                    alpha = if (ready) 1f else 0f
                    val cx = if (ready) centerXAnim.value else 0f
                    translationX = cx - circleRadiusPx
                    translationY = circleTopYPx
                }
                .size(circleDiameterDp)
                .clip(CircleShape)
                .background(circleFillColor)
                .border(width = 1.dp, color = circleRimColor, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            tabs.forEachIndexed { idx, tab ->
                val progress = tabProgress[idx]
                Icon(
                    imageVector = tab.icon,
                    contentDescription = if (idx == selectedIndex) tab.label else null,
                    tint = activeIconColor,
                    modifier = Modifier
                        .size(iconSizeDp)
                        .graphicsLayer {
                            val p = progress.value
                            alpha = p
                            val s = 0.90f + 0.10f * p
                            scaleX = s
                            scaleY = s
                        }
                )
            }
        }
    }
}
