package com.blocker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.data.BlockerRepository
import com.blocker.ui.components.ClayCard
import com.blocker.ui.components.ClayColors
import com.blocker.ui.components.ClayPill
import com.blocker.ui.components.ClayPillTone
import com.blocker.ui.components.ClayTone
import com.blocker.ui.components.ClayWell
import com.blocker.ui.components.CyberIcons
import com.blocker.ui.theme.BlockerThemeState
import com.blocker.ui.theme.NordicColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Dedicated full-screen Weekly Insights page opened from BrandTopBar.
 * Uses Luna Light & Dark clay styling with semantic gradient progress bars,
 * zero third-party libraries, zero blur, and single entry animation (~450ms).
 */
@Composable
fun WeeklyInsightsScreen(
    repo: BlockerRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val isDark = BlockerThemeState.isDark

    val weekly by repo.weeklyInsights.collectAsState()
    val stats by repo.statsState.collectAsState()
    val siteLimits by repo.siteUsageLimits.collectAsState()

    val animEnabled = remember(context) {
        runCatching {
            android.animation.ValueAnimator.areAnimatorsEnabled() &&
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f
                ) > 0f
        }.getOrDefault(true)
    }
    val barReveal = remember { Animatable(if (animEnabled) 0f else 1f) }

    LaunchedEffect(Unit) {
        repo.refreshWeeklyInsights()
        repo.refreshSiteUsageLimits()
        repo.refreshStats()
        if (animEnabled) {
            barReveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing)
            )
        } else {
            barReveal.snapTo(1f)
        }
    }

    BackHandler {
        onBack()
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        // Top Header: Back arrow + "Weekly Insights" + subtle "Last 7 days" pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .shadow(
                        elevation = if (isDark) 8.dp else 5.dp,
                        shape = RoundedCornerShape(13.dp),
                        clip = false,
                        ambientColor = ClayColors.OuterShadowAmbient,
                        spotColor = ClayColors.OuterShadowSpot
                    )
                    .clip(RoundedCornerShape(13.dp))
                    .background(ClayColors.CardBody)
                    .border(1.dp, NordicColors.HairlineBorder, RoundedCornerShape(13.dp))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onBack()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CyberIcons.ArrowBack,
                    contentDescription = "Back",
                    tint = NordicColors.TextPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Text(
                text = "Weekly Insights",
                color = NordicColors.TextPrimary,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            ClayPill(
                label = "Last 7 days",
                tone = ClayPillTone.NEUTRAL,
                small = true
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Top KPI Row (3 Clay Cards)
            val skyAccent = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
            val skyTileBg = if (isDark) Color(0xFF0A3A5C) else Color(0xFFE0F2FE)

            val emeraldAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
            val emeraldTileBg = if (isDark) Color(0xFF07342D) else Color(0xFFD1FAE5)

            val amberAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)
            val amberTileBg = if (isDark) Color(0xFF312612) else Color(0xFFFEF3C7)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InsightKpiCard(
                    label = "Blocks (7d)",
                    value = "${weekly.totalBlocks7d}",
                    icon = CyberIcons.ShieldCheck,
                    accentColor = skyAccent,
                    tileBackground = skyTileBg,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                InsightKpiCard(
                    label = "Focus Streak",
                    value = "${weekly.focusStreakDays}d",
                    icon = CyberIcons.Streak,
                    accentColor = emeraldAccent,
                    tileBackground = emeraldTileBg,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                InsightKpiCard(
                    label = "Peak Risk",
                    value = weekly.peakRiskTime,
                    icon = CyberIcons.Clock,
                    accentColor = amberAccent,
                    tileBackground = amberTileBg,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }

            // 2. Blocked Attempts by Time of Day (Colorful Clay Progress Bars)
            val bucketTotal = weekly.morningTotal + weekly.afternoonTotal + weekly.eveningTotal + weekly.lateNightTotal
            val maxBucket = maxOf(
                weekly.morningTotal,
                weekly.afternoonTotal,
                weekly.eveningTotal,
                weekly.lateNightTotal,
                1
            )

            ClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                tone = ClayTone.DARK,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(skyTileBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.BarChart,
                                contentDescription = null,
                                tint = skyAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Blocked Attempts by Time of Day",
                                color = NordicColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (bucketTotal > 0) "$bucketTotal recorded attempts across 4 time windows"
                                else "Time-of-day distribution over the last 7 days",
                                color = NordicColors.TextSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    TimeOfDayProgressRow(
                        label = "Morning",
                        count = weekly.morningTotal,
                        totalSum = bucketTotal,
                        maxCount = maxBucket,
                        revealProvider = { barReveal.value },
                        gradientStart = Color(0xFF059669),
                        gradientEnd = Color(0xFF34D399),
                        badgeTextLight = Color(0xFF047857),
                        badgeTextDark = Color(0xFF34D399),
                        isDark = isDark
                    )
                    TimeOfDayProgressRow(
                        label = "Afternoon",
                        count = weekly.afternoonTotal,
                        totalSum = bucketTotal,
                        maxCount = maxBucket,
                        revealProvider = { barReveal.value },
                        gradientStart = Color(0xFF0284C7),
                        gradientEnd = Color(0xFF38BDF8),
                        badgeTextLight = Color(0xFF0369A1),
                        badgeTextDark = Color(0xFF38BDF8),
                        isDark = isDark
                    )
                    TimeOfDayProgressRow(
                        label = "Evening",
                        count = weekly.eveningTotal,
                        totalSum = bucketTotal,
                        maxCount = maxBucket,
                        revealProvider = { barReveal.value },
                        gradientStart = Color(0xFFD97706),
                        gradientEnd = Color(0xFFFBBF24),
                        badgeTextLight = Color(0xFFB45309),
                        badgeTextDark = Color(0xFFFBBF24),
                        isDark = isDark
                    )
                    TimeOfDayProgressRow(
                        label = "Late Night",
                        count = weekly.lateNightTotal,
                        totalSum = bucketTotal,
                        maxCount = maxBucket,
                        revealProvider = { barReveal.value },
                        gradientStart = Color(0xFFE11D48),
                        gradientEnd = Color(0xFFFB7185),
                        badgeTextLight = Color(0xFFBE123C),
                        badgeTextDark = Color(0xFFFB7185),
                        isDark = isDark
                    )
                }
            }

            // 3. Top Limited Sites Card (Threshold-colored Green <50%, Amber 50-75%, Coral >75%)
            val limitByPattern = remember(siteLimits) {
                siteLimits.associateBy { it.pattern.lowercase(Locale.US) }
            }
            val maxSiteHits = (weekly.topLimitedSites.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)

            ClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                tone = ClayTone.DARK,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(emeraldTileBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = CyberIcons.Web,
                                contentDescription = null,
                                tint = emeraldAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = "Top Limited Sites",
                            color = NordicColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (weekly.topLimitedSites.isEmpty()) {
                        ClayWell(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (isDark) Color(0xFF063759) else Color(0xFFCBE6EE)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = CyberIcons.Web,
                                        contentDescription = null,
                                        tint = NordicColors.TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "No site limits triggered this week",
                                        color = NordicColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Custom URL limits reached in the last 7 days will rank here.",
                                        color = NordicColors.TextMuted,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.5.sp
                                    )
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            weekly.topLimitedSites.forEachIndexed { idx, (site, hits) ->
                                val matchedLimit = limitByPattern[site.lowercase(Locale.US)]
                                val ratio: Float
                                val subtitle: String
                                if (matchedLimit != null && matchedLimit.usedSecondsToday > 0L) {
                                    ratio = (matchedLimit.usedSecondsToday.toFloat() / matchedLimit.limitSeconds.toFloat()).coerceIn(0f, 1f)
                                    val usedMin = matchedLimit.usedSecondsToday / 60L
                                    subtitle = "${usedMin}m / ${matchedLimit.dailyLimitMinutes}m today • $hits ${if (hits == 1) "block" else "blocks"} (7d)"
                                } else {
                                    ratio = (hits.toFloat() / maxSiteHits.toFloat()).coerceIn(0f, 1f)
                                    subtitle = if (matchedLimit != null) {
                                        "0m / ${matchedLimit.dailyLimitMinutes}m today • $hits ${if (hits == 1) "block" else "blocks"} (7d)"
                                    } else {
                                        "$hits ${if (hits == 1) "limit trigger" else "limit triggers"} this week"
                                    }
                                }

                                val (barStart, barEnd, pillTextColor) = when {
                                    ratio < 0.50f -> Triple(
                                        Color(0xFF059669),
                                        Color(0xFF34D399),
                                        if (isDark) Color(0xFF34D399) else Color(0xFF047857)
                                    )
                                    ratio <= 0.75f -> Triple(
                                        Color(0xFFD97706),
                                        Color(0xFFFBBF24),
                                        if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
                                    )
                                    else -> Triple(
                                        Color(0xFFE11D48),
                                        Color(0xFFFB7185),
                                        if (isDark) Color(0xFFFB7185) else Color(0xFFBE123C)
                                    )
                                }
                                val pct = (ratio * 100f).roundToInt().coerceIn(0, 100)

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (isDark) Color(0xFF02233E).copy(alpha = 0.55f) else Color(0xFFE7F4F8))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(barEnd.copy(alpha = if (isDark) 0.18f else 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "#${idx + 1}",
                                                color = pillTextColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                            )
                                        }

                                        Text(
                                            text = site,
                                            color = NordicColors.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )

                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(barEnd.copy(alpha = if (isDark) 0.18f else 0.15f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "${pct}%",
                                                color = pillTextColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                                            )
                                        }
                                    }

                                    LunaClayProgressBar(
                                        fraction = ratio,
                                        revealProvider = { barReveal.value },
                                        gradientStart = barStart,
                                        gradientEnd = barEnd,
                                        isDark = isDark,
                                        height = 9.dp
                                    )

                                    Text(
                                        text = subtitle,
                                        color = NordicColors.TextMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Weekly Activity Breakdown / Highlight Card (strictly from real 7-day data)
            val dailyHistory = stats.dailyHistory
            val dailyTotal = dailyHistory.sumOf { it.count }
            val activeDays = dailyHistory.count { it.count > 0 }
            val avgPerDay = if (dailyTotal > 0) dailyTotal / 7f else weekly.totalBlocks7d / 7f
            val peakDay = dailyHistory.maxByOrNull { it.count }
            val quietDay = dailyHistory.minByOrNull { it.count }

            ClayCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                tone = ClayTone.DARK,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Weekly Activity Breakdown",
                                color = NordicColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "7-day telemetry summary",
                                color = NordicColors.TextSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                        ClayPill(
                            label = "$activeDays / 7 active days",
                            tone = ClayPillTone.NEUTRAL,
                            dotColor = if (activeDays > 0) emeraldAccent else NordicColors.TextMuted,
                            small = true
                        )
                    }

                    ClayWell(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val hasAnyDailyActivity = dailyTotal > 0
                            BreakdownMetricItem(
                                label = "Daily Average",
                                value = String.format(Locale.US, "%.1f", avgPerDay),
                                sublabel = "blocks / day",
                                accentColor = skyAccent,
                                modifier = Modifier.weight(1f)
                            )
                            BreakdownMetricItem(
                                label = "Peak Day",
                                value = if (peakDay != null && peakDay.count > 0) peakDay.dayLabel else "None",
                                sublabel = if (peakDay != null && peakDay.count > 0) "${peakDay.count} blocked" else "0 blocked",
                                accentColor = amberAccent,
                                modifier = Modifier.weight(1f)
                            )
                            BreakdownMetricItem(
                                label = "Quietest Day",
                                value = if (hasAnyDailyActivity && quietDay != null) quietDay.dayLabel else "None",
                                sublabel = if (hasAnyDailyActivity && quietDay != null) "${quietDay.count} blocked" else "0 blocked",
                                accentColor = emeraldAccent,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun InsightKpiCard(
    label: String,
    value: String,
    icon: ImageVector,
    accentColor: Color,
    tileBackground: Color,
    modifier: Modifier = Modifier
) {
    ClayCard(
        modifier = modifier,
        cornerRadius = 20.dp,
        tone = ClayTone.DARK,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(tileBackground),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = value,
                    color = NordicColors.TextPrimary,
                    fontSize = if (value.length >= 8) 14.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
                Text(
                    text = label,
                    color = NordicColors.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TimeOfDayProgressRow(
    label: String,
    count: Int,
    totalSum: Int,
    maxCount: Int,
    revealProvider: () -> Float,
    gradientStart: Color,
    gradientEnd: Color,
    badgeTextLight: Color,
    badgeTextDark: Color,
    isDark: Boolean
) {
    val fraction = if (count > 0) (count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f) else 0f
    val pct = if (totalSum > 0) ((count * 100f) / totalSum.toFloat()).roundToInt().coerceIn(0, 100) else 0
    val badgeTextColor = if (isDark) badgeTextDark else badgeTextLight

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(gradientEnd)
                )
                Text(
                    text = label,
                    color = NordicColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(
                    text = "$count",
                    color = NordicColors.TextPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(gradientEnd.copy(alpha = if (isDark) 0.18f else 0.15f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "$pct%",
                        color = badgeTextColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        LunaClayProgressBar(
            fraction = fraction,
            revealProvider = revealProvider,
            gradientStart = gradientStart,
            gradientEnd = gradientEnd,
            isDark = isDark,
            height = 10.dp
        )
    }
}

@Composable
private fun LunaClayProgressBar(
    fraction: Float,
    revealProvider: () -> Float,
    gradientStart: Color,
    gradientEnd: Color,
    isDark: Boolean,
    height: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val trackColor = if (isDark) Color(0xFF02233E) else Color(0xFFD4EBF2)
    val trackBorder = if (isDark) Color(0x1AA7EBF2) else Color(0x1A023859)
    val fillBrush = remember(gradientStart, gradientEnd) {
        Brush.horizontalGradient(listOf(gradientStart, gradientEnd))
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val radius = h * 0.5f
        val corner = CornerRadius(radius, radius)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = corner
        )
        drawRoundRect(
            color = trackBorder,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = corner,
            style = Stroke(width = 0.8.dp.toPx())
        )

        val r = revealProvider().coerceIn(0f, 1f)
        val animatedFraction = fraction.coerceIn(0f, 1f) * r
        if (animatedFraction > 0f) {
            val minPillWidth = h * r
            val fillW = (w * animatedFraction).coerceAtLeast(minPillWidth).coerceAtMost(w)
            drawRoundRect(
                brush = fillBrush,
                topLeft = Offset.Zero,
                size = Size(fillW, h),
                cornerRadius = corner
            )
        }
    }
}

@Composable
private fun BreakdownMetricItem(
    label: String,
    value: String,
    sublabel: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = NordicColors.TextMuted,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            color = accentColor,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sublabel,
            color = NordicColors.TextSecondary,
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
    }
}
