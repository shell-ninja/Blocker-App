package com.prachir.ui.screens

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prachir.data.BlockerRepository
import com.prachir.data.DailyAppUsageItem
import com.prachir.data.DailyUsageSummary
import com.prachir.data.UsageStatsRepository
import com.prachir.ui.components.ClayColors
import com.prachir.ui.components.CyberIcons
import com.prachir.ui.theme.NordicColors
import kotlinx.coroutines.launch

@Composable
fun DailyAppUsageView(
    repo: BlockerRepository,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val usageRepo = remember { UsageStatsRepository(context) }

    var usageSummary by remember { mutableStateOf<DailyUsageSummary?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var filterTab by remember { mutableStateOf(0) } // 0 = User Apps, 1 = System Apps, 2 = All Apps

    fun refresh(force: Boolean = false) {
        coroutineScope.launch {
            isRefreshing = true
            usageSummary = usageRepo.getDailyUsage(force = force)
            isRefreshing = false
        }
    }

    LaunchedEffect(Unit) {
        refresh(force = false)
    }

    val summary = usageSummary

    if (summary != null && !summary.hasUsageAccess) {
        // Usage Access permission required card
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            com.prachir.ui.components.ClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                bevelHeight = 4.dp,
                tone = com.prachir.ui.components.ClayTone.HERO,
                contentPadding = PaddingValues(20.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    com.prachir.ui.components.ClayIconBadge(size = 48.dp, cornerRadius = 15.dp) {
                        Icon(
                            imageVector = CyberIcons.Apps,
                            contentDescription = null,
                            tint = Color(0xFF54ACBF),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Text(
                        text = "Usage Access Required",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = NordicColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = "To show accurate daily screen time and per-app usage graphs, please grant Usage Access in Android Settings.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = NordicColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )

                    com.prachir.ui.components.ClayPrimaryButton(
                        text = "Grant Usage Access",
                        onClick = {
                            repo.openPermissionSettings(context, "usageAccess", returnRoute = "apps")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        return
    }

    val displayedApps = remember(summary, filterTab) {
        if (summary == null) return@remember emptyList<DailyAppUsageItem>()
        when (filterTab) {
            0 -> summary.allApps.filter { !it.isSystem }
            1 -> summary.allApps.filter { it.isSystem }
            else -> summary.allApps
        }
    }

    val maxAppUsage = remember(summary) {
        summary?.allApps?.firstOrNull()?.usageMs ?: 1L
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = com.prachir.ui.LocalBottomNavClearance.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Card 1: Today's Total Screen Time & Top 5 Apps Bar Chart Card
        item {
            com.prachir.ui.components.ClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                bevelHeight = 3.5.dp,
                tone = com.prachir.ui.components.ClayTone.HERO,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "TODAY'S SCREEN TIME",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF54ACBF),
                        letterSpacing = 1.1.sp
                    )

                    val totalMs = summary?.totalScreenTimeMs ?: 0L
                    val totalHours = totalMs / (3600 * 1000L)
                    val totalMins = (totalMs % (3600 * 1000L)) / (60 * 1000L)
                    val formattedTotal = if (totalHours > 0) "${totalHours}h ${totalMins}m" else "${totalMins}m"

                    Text(
                        text = formattedTotal,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = NordicColors.TextPrimary,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                        fontFamily = FontFamily.Default
                    )

                    // Vertical Bar Chart for Top 5 Most Used Apps Today
                    val top5 = summary?.top5Apps ?: emptyList()
                    if (top5.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        val top1Usage = top5.first().usageMs.coerceAtLeast(1L)

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            top5.forEachIndexed { index, app ->
                                val fraction = (app.usageMs.toFloat() / top1Usage.toFloat()).coerceIn(0.08f, 1f)
                                val animatedFraction by animateFloatAsState(
                                    targetValue = fraction,
                                    animationSpec = tween(durationMillis = 650),
                                    label = "bar_height_$index"
                                )

                                val barColor = when (index) {
                                    0 -> Color(0xFFA7EBF2)
                                    1 -> Color(0xFF54ACBF)
                                    2 -> Color(0xFF26658C)
                                    3 -> Color(0xFF0E4569)
                                    else -> Color(0xFF023859)
                                }

                                val appMins = app.usageMs / 60_000L
                                val appHours = appMins / 60
                                val appRemMins = appMins % 60
                                val durStr = if (appHours > 0) "${appHours}h ${appRemMins}m" else "${appRemMins}m"

                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom
                                ) {
                                    Text(
                                        text = durStr,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = NordicColors.AccentSecondary,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                        maxLines = 1,
                                        softWrap = false
                                    )

                                    Spacer(modifier = Modifier.height(4.dp))

                                    Box(
                                        modifier = Modifier
                                            .width(26.dp)
                                            .height((100 * animatedFraction).dp)
                                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                            .background(barColor)
                                    )

                                    Spacer(modifier = Modifier.height(6.dp))

                                    AppIconView(
                                        drawable = app.icon,
                                        packageName = app.packageName,
                                        modifier = Modifier.size(24.dp)
                                    )

                                    Spacer(modifier = Modifier.height(2.dp))

                                    Text(
                                        text = app.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = NordicColors.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Filter Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val filters = listOf("User Apps", "System Apps", "All Apps")
                    filters.forEachIndexed { index, title ->
                        val isSelected = filterTab == index
                        com.prachir.ui.components.ClayPill(
                            label = title,
                            tone = if (isSelected) com.prachir.ui.components.ClayPillTone.ACCENT else com.prachir.ui.components.ClayPillTone.NEUTRAL,
                            onClick = { filterTab = index }
                        )
                    }
                }

                IconButton(
                    onClick = { refresh(force = true) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = CyberIcons.Refresh,
                        contentDescription = "Refresh",
                        tint = if (isRefreshing) Color(0xFF54ACBF) else NordicColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Card List: Per-App Daily Usage Rows (Horizontal Bar View)
        if (displayedApps.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isRefreshing) "Loading usage stats..." else "No usage recorded today for this category",
                        fontSize = 13.sp,
                        color = NordicColors.TextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            items(displayedApps, key = { it.packageName }, contentType = { "app_row" }) { app ->
                val fraction = (app.usageMs.toFloat() / maxAppUsage.toFloat()).coerceIn(0.02f, 1f)
                val animatedBar by animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = tween(durationMillis = 500),
                    label = "horizontal_bar_${app.packageName}"
                )

                val appMins = app.usageMs / 60_000L
                val appHours = appMins / 60
                val remMins = appMins % 60
                val durationStr = if (appHours > 0) "${appHours}h ${remMins}m" else "${remMins}m"

                val totalMs = summary?.totalScreenTimeMs?.coerceAtLeast(1L) ?: 1L
                val pct = ((app.usageMs.toFloat() / totalMs.toFloat()) * 100f).toInt()
                val readoutStr = "$durationStr ($pct%)"

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = ClayColors.CardBody,
                    border = BorderStroke(1.dp, NordicColors.HairlineBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AppIconView(
                            drawable = app.icon,
                            packageName = app.packageName,
                            modifier = Modifier.size(40.dp)
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = app.label,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NordicColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )

                                Text(
                                    text = readoutStr,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = NordicColors.AccentSecondary,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            // Animated horizontal progress bar
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ClayColors.WellBody)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animatedBar)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xFF26658C))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
