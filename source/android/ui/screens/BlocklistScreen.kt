package com.blocker.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.blocker.BlockerStore
import com.blocker.SiteLimitMutationResult
import com.blocker.SiteUsageLimit
import com.blocker.data.BlockerRepository
import com.blocker.ui.components.*
import com.blocker.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BlocklistScreen(
    repo: BlockerRepository,
    modifier: Modifier = Modifier
) {
    val domains by repo.blockedDomains.collectAsState()
    val keywords by repo.blockedKeywords.collectAsState()
    val siteUsageLimits by repo.siteUsageLimits.collectAsState()
    val builtinCounts by repo.builtinBlocklistCounts.collectAsState()
    val protection by repo.protectionState.collectAsState()
    val focus by repo.focusState.collectAsState()
    val distraction by repo.distractionShield.collectAsState()
    val isLocked = protection.isActive || focus.active
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    val rulesBringIntoView = remember { BringIntoViewRequester() }
    val testBringIntoView = remember { BringIntoViewRequester() }

    var rulesTab by remember { mutableStateOf(0) } // 0 = Domains, 1 = Keywords
    var ruleInput by remember { mutableStateOf("") }
    var limitUrlInput by remember { mutableStateOf("") }
    var limitMinutesInput by remember { mutableStateOf("30") }
    var limitError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteConfirmTarget by remember { mutableStateOf<SiteUsageLimit?>(null) }
    var nowEpochTickMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var testInput by remember { mutableStateOf("") }
    var testResult by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        repo.refreshSiteUsageLimits()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                repo.refreshSiteUsageLimits()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(siteUsageLimits) {
        val hasPendingDelete = siteUsageLimits.any { it.isPendingDelete }
        while (hasPendingDelete) {
            val now = System.currentTimeMillis()
            nowEpochTickMs = now
            if (siteUsageLimits.any { val d = it.pendingDeleteAtMillis; d != null && now >= d }) {
                repo.refreshSiteUsageLimits()
            }
            delay(1_000L)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .imePadding()
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp)
    ) {
        SectionHeader(
            title = "Web Security Studio",
            icon = CyberIcons.Web,
            subtitle = "Browser privacy defense, custom filtering rules, and inspection simulation"
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Default Block List Indicator
        Elevated3DCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    RaisedSquirclePedestal(size = 36.dp) {
                        Icon(
                            imageVector = CyberIcons.Shield,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Text(
                            text = "Native Engine Core",
                            color = NordicColors.TextPrimary,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                        val numFmt = remember { NumberFormat.getIntegerInstance(Locale.US) }
                        val totalDomains = builtinCounts.first + domains.size
                        val totalKeywords = builtinCounts.second + keywords.size
                        Text(
                            text = if (totalDomains > 0 || totalKeywords > 0) {
                                "${numFmt.format(totalDomains)} adult sites & ${numFmt.format(totalKeywords)} keyword patterns loaded"
                            } else {
                                "Loading encrypted filter database..."
                            },
                            color = NordicColors.TextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                StatusPillBadge(label = "Active", tone = BadgeTone.OK, small = true)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // SECTION 1: 3D Browser & Search Shields Card (Incognito + SafeSearch together)
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RaisedSquirclePedestal(size = 36.dp) {
                        Icon(
                            imageVector = CyberIcons.ShieldCheck,
                            contentDescription = null,
                            tint = NordicColors.AccentPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Browser & Search Shields",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Strict SafeSearch and harmful query protection",
                            color = NordicColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // SafeSearch & Query Guard
            WebShieldRow(
                title = "SafeSearch & Query Guard",
                subtitle = "Enforces strict SafeSearch and blocks unfiltered adult search queries",
                icon = CyberIcons.Search,
                checked = distraction.enforceSafeSearchGuard,
                pendingUnlockUntil = distraction.pendingUnlocks["enforce_safesearch_guard"] ?: 0L,
                onCancelUnlock = { repo.cancelDistractionUnlock("enforce_safesearch_guard") },
                onCheckedChange = { repo.toggleDistraction("enforce_safesearch_guard", it) }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // SECTION 2: 3D Custom Rules Manager Card (Domains + Keywords combined)
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RaisedSquirclePedestal(size = 36.dp) {
                    Icon(
                        imageVector = CyberIcons.Edit,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Custom Rules Manager",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "User-defined blocked websites and restricted keywords",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2-Tab Pill Switcher in Recessed ClayWell (zero wireframe borders)
            val activeTabBrush = remember {
                Brush.linearGradient(
                    listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryMid, ClayColors.PrimaryBottomRight)
                )
            }

            Recessed3DWell(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (rulesTab == 0) {
                                    Modifier
                                        .background(activeTabBrush)
                                        .matteClayCushion(
                                            topAlpha = 0.22f,
                                            leftAlpha = 0.10f,
                                            bottomAlpha = 0.42f,
                                            rightAlpha = 0.22f,
                                            highlightColor = Color.White,
                                            shadowColor = ClayColors.PrimaryInnerShadow,
                                            topSpreadDp = 8.dp,
                                            bottomSpreadDp = 10.dp,
                                            cornerRadiusDp = 12.dp,
                                            microRimAlpha = 0.14f
                                        )
                                } else {
                                    Modifier.background(Color.Transparent)
                                }
                            )
                            .clickable { rulesTab = 0 }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Domains (${domains.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rulesTab == 0) Color.White else NordicColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (rulesTab == 1) {
                                    Modifier
                                        .background(activeTabBrush)
                                        .matteClayCushion(
                                            topAlpha = 0.22f,
                                            leftAlpha = 0.10f,
                                            bottomAlpha = 0.42f,
                                            rightAlpha = 0.22f,
                                            highlightColor = Color.White,
                                            shadowColor = ClayColors.PrimaryInnerShadow,
                                            topSpreadDp = 8.dp,
                                            bottomSpreadDp = 10.dp,
                                            cornerRadiusDp = 12.dp,
                                            microRimAlpha = 0.14f
                                        )
                                } else {
                                    Modifier.background(Color.Transparent)
                                }
                            )
                            .clickable { rulesTab = 1 }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Keywords (${keywords.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rulesTab == 1) Color.White else NordicColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Recessed Input Well
            Recessed3DWell(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = ruleInput,
                        onValueChange = { ruleInput = it },
                        placeholder = {
                            Text(
                                if (rulesTab == 0) "e.g. reddit.com or badsite.org" else "e.g. adult term or phrase",
                                color = NordicColors.TextSecondary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .bringIntoViewRequester(rulesBringIntoView)
                            .onFocusEvent { focusState ->
                                if (focusState.isFocused) {
                                    coroutineScope.launch {
                                        delay(200L)
                                        rulesBringIntoView.bringIntoView()
                                    }
                                }
                            },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ClayColors.WellBody,
                            unfocusedContainerColor = ClayColors.WellBody,
                            focusedTextColor = NordicColors.TextPrimary,
                            unfocusedTextColor = NordicColors.TextPrimary,
                            focusedBorderColor = NordicColors.AccentPrimary.copy(alpha = 0.55f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.06f)
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Tactile3DButton(
                        onClick = {
                            if (ruleInput.isNotBlank()) {
                                if (rulesTab == 0) {
                                    repo.addDomain(ruleInput.trim())
                                } else {
                                    repo.addKeyword(ruleInput.trim())
                                }
                                ruleInput = ""
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = CyberIcons.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Add",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Active rules list
            val activeList = if (rulesTab == 0) domains else keywords
            if (activeList.isEmpty()) {
                Text(
                    text = if (rulesTab == 0) "No custom domains added yet" else "No custom keywords added yet",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
            } else {
                LaunchedEffect(siteUsageLimits) {
        val hasPendingDelete = siteUsageLimits.any { it.isPendingDelete }
        while (hasPendingDelete) {
            val now = System.currentTimeMillis()
            nowEpochTickMs = now
            if (siteUsageLimits.any { val d = it.pendingDeleteAtMillis; d != null && now >= d }) {
                repo.refreshSiteUsageLimits()
            }
            delay(1_000L)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activeList.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF160F30))
                                .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item,
                                color = NordicColors.TextPrimary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            Icon(
                                imageVector = CyberIcons.Delete,
                                contentDescription = "Delete",
                                tint = if (isLocked) NordicColors.TextSecondary.copy(alpha = 0.35f) else NordicColors.AlertMuted,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable(enabled = !isLocked) {
                                        if (rulesTab == 0) repo.removeDomain(item)
                                        else repo.removeKeyword(item)
                                    }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // SECTION 2B: Site Usage Limits Card (Custom Daily Caps)
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RaisedSquirclePedestal(size = 36.dp) {
                    Icon(
                        imageVector = CyberIcons.Clock,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Site Usage Limits",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Cap daily time on allowed websites & forums",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = limitUrlInput,
                onValueChange = {
                    limitUrlInput = it
                    limitError = null
                },
                placeholder = {
                    Text(
                        "e.g. forum.example.com or reddit.com/r/linux",
                        color = NordicColors.TextSecondary.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ClayColors.WellBody,
                    unfocusedContainerColor = ClayColors.WellBody,
                    focusedTextColor = NordicColors.TextPrimary,
                    unfocusedTextColor = NordicColors.TextPrimary,
                    focusedBorderColor = NordicColors.AccentPrimary.copy(alpha = 0.55f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.06f)
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = limitMinutesInput,
                    onValueChange = { next ->
                        limitMinutesInput = next.filter { it.isDigit() }.take(4)
                        limitError = null
                    },
                    label = { Text("Min/day", fontSize = 11.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(104.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ClayColors.WellBody,
                        unfocusedContainerColor = ClayColors.WellBody,
                        focusedTextColor = NordicColors.TextPrimary,
                        unfocusedTextColor = NordicColors.TextPrimary,
                        focusedBorderColor = NordicColors.AccentPrimary.copy(alpha = 0.55f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.06f)
                    )
                )
                listOf(15 to "15m", 30 to "30m", 60 to "1h").forEach { (mins, label) ->
                    ClayPill(
                        label = label,
                        tone = if (limitMinutesInput == mins.toString()) ClayPillTone.ACCENT else ClayPillTone.NEUTRAL,
                        onClick = {
                            limitMinutesInput = mins.toString()
                            limitError = null
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (limitError != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = limitError.orEmpty(),
                    color = NordicColors.AlertMuted,
                    fontSize = 11.5.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Tactile3DButton(
                onClick = {
                    val norm = BlockerStore.normalizeSiteLimitPattern(limitUrlInput)
                    val mins = limitMinutesInput.toIntOrNull() ?: 0
                    when {
                        norm.isEmpty() -> limitError = "Enter a valid website or path."
                        mins < 1 || mins > 1440 -> limitError = "Daily limit must be between 1 and 1440 minutes."
                        else -> {
                            when (repo.addSiteUsageLimit(norm, mins)) {
                                SiteLimitMutationResult.ADDED -> {
                                    limitUrlInput = ""
                                    limitError = null
                                }
                                SiteLimitMutationResult.DUPLICATE_OR_CONFLICT -> {
                                    limitError = "Limit already active for this site"
                                }
                                SiteLimitMutationResult.INVALID_PATTERN -> {
                                    limitError = "Enter a valid website or path."
                                }
                                SiteLimitMutationResult.INVALID_MINUTES -> {
                                    limitError = "Daily limit must be between 1 and 1440 minutes."
                                }
                                SiteLimitMutationResult.LOCKED -> {
                                    limitError = "Limit already active for this site"
                                }
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = CyberIcons.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Add Limit",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (siteUsageLimits.isEmpty()) {
                Text(
                    text = "No site usage limits added yet",
                    color = NordicColors.TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                LaunchedEffect(siteUsageLimits) {
        val hasPendingDelete = siteUsageLimits.any { it.isPendingDelete }
        while (hasPendingDelete) {
            val now = System.currentTimeMillis()
            nowEpochTickMs = now
            if (siteUsageLimits.any { val d = it.pendingDeleteAtMillis; d != null && now >= d }) {
                repo.refreshSiteUsageLimits()
            }
            delay(1_000L)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    siteUsageLimits.forEach { limit ->
                        val usedMin = (limit.usedSecondsToday / 60L).toInt()
                        val progress = (limit.usedSecondsToday.toFloat() / limit.limitSeconds.toFloat()).coerceIn(0f, 1f)
                        LaunchedEffect(siteUsageLimits) {
        val hasPendingDelete = siteUsageLimits.any { it.isPendingDelete }
        while (hasPendingDelete) {
            val now = System.currentTimeMillis()
            nowEpochTickMs = now
            if (siteUsageLimits.any { val d = it.pendingDeleteAtMillis; d != null && now >= d }) {
                repo.refreshSiteUsageLimits()
            }
            delay(1_000L)
        }
    }

    Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF160F30))
                                .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = limit.pattern,
                                    color = NordicColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (limit.isBlockedToday) Color(0xFF4A1D2D) else Color(0xFF18362D)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (limit.isBlockedToday) "Blocked Today" else "Active",
                                        color = if (limit.isBlockedToday) Color(0xFFFF7A96) else Color(0xFF5CE1B8),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            LinearProgressIndicator(
                                progress = progress,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                                color = if (limit.isBlockedToday) Color(0xFFFF5C7C) else NordicColors.AccentPrimary,
                                trackColor = Color.White.copy(alpha = 0.08f)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${usedMin}m / ${limit.dailyLimitMinutes}m today",
                                    color = NordicColors.TextSecondary,
                                    fontSize = 11.5.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val deleteTarget = limit.pendingDeleteAtMillis
                                    if (deleteTarget != null && deleteTarget > 0L) {
                                        val remMs = (deleteTarget - nowEpochTickMs).coerceAtLeast(0L)
                                        val totalMin = remMs / 60_000L
                                        val hrs = totalMin / 60L
                                        val mins = totalMin % 60L
                                        val label = if (hrs > 0L) "Deletes in ${hrs}h ${mins}m" else "Deletes in ${mins}m"
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color(0xFF3E2918))
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                color = Color(0xFFFFB86C),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        ClayPill(
                                            label = "Cancel",
                                            tone = ClayPillTone.NEUTRAL,
                                            small = true,
                                            onClick = { repo.cancelDeleteSiteUsageLimit(limit.pattern) }
                                        )
                                    } else {
                                        Icon(
                                            imageVector = CyberIcons.Lock,
                                            contentDescription = "Timer locked",
                                            tint = NordicColors.TextSecondary.copy(alpha = 0.65f),
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Locked",
                                            color = NordicColors.TextSecondary.copy(alpha = 0.65f),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Icon(
                                            imageVector = CyberIcons.Delete,
                                            contentDescription = "Schedule 24h delete",
                                            tint = NordicColors.AlertMuted,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .clickable { pendingDeleteConfirmTarget = limit }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val confirmDel = pendingDeleteConfirmTarget
        if (confirmDel != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteConfirmTarget = null },
                containerColor = Color(0xFF1A1728),
                title = { Text("Delete Site Limit?", color = NordicColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold) },
                text = {
                    Text(
                        text = "Deleting ${confirmDel.pattern} starts a 24-hour waiting period. The daily limit remains active and enforced until the countdown finishes.",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.5.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        repo.requestDeleteSiteUsageLimit(confirmDel.pattern)
                        pendingDeleteConfirmTarget = null
                    }) { Text("Start 24h Delete", color = NordicColors.AlertMuted, fontWeight = FontWeight.Bold) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteConfirmTarget = null }) { Text("Cancel", color = NordicColors.TextSecondary) }
                }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // SECTION 3: 3D Block Engine Simulator Card
        Elevated3DCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RaisedSquirclePedestal(size = 36.dp) {
                    Icon(
                        imageVector = CyberIcons.Search,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Block Engine Simulator",
                        color = NordicColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Simulate URL evaluation against native C++ engine & rules",
                        color = NordicColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Recessed3DWell(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = testInput,
                        onValueChange = {
                            testInput = it
                            testResult = null
                        },
                        placeholder = { Text("https://example.com/page", color = NordicColors.TextSecondary, fontSize = 12.5.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        maxLines = 1,
                        modifier = Modifier
                            .weight(1f)
                            .bringIntoViewRequester(testBringIntoView)
                            .onFocusEvent { focusState ->
                                if (focusState.isFocused) {
                                    coroutineScope.launch {
                                        delay(200L)
                                        testBringIntoView.bringIntoView()
                                    }
                                }
                            },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = ClayColors.WellBody,
                            unfocusedContainerColor = ClayColors.WellBody,
                            focusedTextColor = NordicColors.TextPrimary,
                            unfocusedTextColor = NordicColors.TextPrimary,
                            focusedBorderColor = NordicColors.AccentPrimary.copy(alpha = 0.55f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.06f)
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Tactile3DButton(
                        onClick = {
                            if (testInput.isNotBlank()) {
                                val isBlocked = repo.simulateBlockCheck(testInput.trim())
                                testResult = if (isBlocked) "BLOCKED" else "ALLOWED"
                            }
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "Test",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (testResult != null) {
                Spacer(modifier = Modifier.height(12.dp))
                val isBlk = testResult == "BLOCKED"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isBlk) Color(0xFF2A0D18) else Color(0xFF0F261C))
                        .border(
                            1.dp,
                            if (isBlk) NordicColors.AlertMuted else NordicColors.SuccessMuted,
                            RoundedCornerShape(10.dp)
                        )
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isBlk) CyberIcons.Ban else CyberIcons.Check,
                            contentDescription = null,
                            tint = if (isBlk) NordicColors.AlertMuted else NordicColors.SuccessMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isBlk) "$testInput is BLOCKED" else "$testInput is ALLOWED",
                            color = if (isBlk) NordicColors.AlertMuted else NordicColors.SuccessMuted,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(40.dp))
    }
}

@Composable
private fun WebShieldRow(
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
                RaisedSquirclePedestal(size = 36.dp) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = NordicColors.AccentPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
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
                        lineHeight = 15.sp,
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
