package com.blocker.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.R
import com.blocker.ui.components.AccentGlassColors
import com.blocker.ui.components.BackgroundPatternCache
import com.blocker.ui.components.CyberIcons
import com.blocker.ui.theme.NordicColors

@Composable
fun ProtectionBriefingScreen(
    onBack: () -> Unit,
    onContinue: () -> Unit,
    onSetupDeviceOwnerFirst: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val bgBitmap = remember(context) { BackgroundPatternCache.get(context) }
    var understoodChecked by remember { mutableStateOf(false) }

    val backdropGradient = remember {
        Brush.verticalGradient(
            colors = listOf(Color(0xFF0C0718), Color(0xFF140B29), Color(0xFF0D081B))
        )
    }
    val cardFillGradient = remember {
        Brush.linearGradient(
            colors = listOf(Color(0xBA221047), Color(0xC9160A30), Color(0xD60D061E))
        )
    }
    val cardRimGradient = remember {
        Brush.linearGradient(
            colors = listOf(Color(0x4DB89BFF), Color(0x337A4CE0), Color(0x1AFFFFFF))
        )
    }

    BackHandler {
        onBack()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val dstSize = IntSize(size.width.toInt(), size.height.toInt())
                onDrawBehind {
                    drawRect(brush = backdropGradient)
                    if (bgBitmap != null && dstSize.width > 0 && dstSize.height > 0) {
                        drawImage(
                            image = bgBitmap,
                            dstSize = dstSize,
                            alpha = 0.16f
                        )
                    }
                    drawRect(color = Color(0x550C0718))
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Top bar with Back button and screen title
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x26A882FF))
                        .border(1.dp, Color(0x3DB89BFF), RoundedCornerShape(12.dp))
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CyberIcons.ArrowBack,
                        contentDescription = "Back",
                        tint = AccentGlassColors.Title,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "About Protection Mode",
                    color = AccentGlassColors.Title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // Scrollable breakdown content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                com.blocker.ui.components.ClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 24.dp,
                    bevelHeight = 4.dp,
                    tone = com.blocker.ui.components.ClayTone.HERO,
                    active = true,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            com.blocker.ui.components.ClayIconBadge(
                                size = 46.dp,
                                cornerRadius = 14.dp,
                                filledAccent = true
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_shield_cyber),
                                    contentDescription = null,
                                    tint = Color(0xFFF8F6FF),
                                    modifier = Modifier.size(23.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Before You Activate",
                                    color = AccentGlassColors.Title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Protection stays OFF until your final confirmation.",
                                    color = AccentGlassColors.Caption,
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Divider(color = Color(0xFF33265A), thickness = 0.8.dp)

                        BriefingDetailRow(
                            drawableRes = R.drawable.ic_shield_cyber,
                            title = "Always-On Content Filtering",
                            description = "Blocks adult websites, restricted keywords, short-form feeds, and unapproved browsers automatically."
                        )
                        BriefingDetailRow(
                            imageVector = CyberIcons.Clock,
                            title = "24-Hour Anti-Tamper Waiting Period",
                            description = "Once enabled, turning Protection Mode off or unblocking a locked app requires completing a tamper-proof 24-hour monotonic cooldown."
                        )
                        BriefingDetailRow(
                            drawableRes = R.drawable.ic_lock_cyber,
                            title = "Uninstall & Settings Lock",
                            description = "Prevents force-stopping, clearing data, disabling Accessibility/Device Admin, or uninstalling Blocker while protected."
                        )
                        BriefingDetailRow(
                            imageVector = CyberIcons.Clock,
                            title = "10-Minute Filtering Pause",
                            description = "Lets you pause filtering briefly when needed without weakening uninstall or anti-tamper protection."
                        )
                    }
                }

                // Optional Device Owner setup card
                com.blocker.ui.components.ClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    bevelHeight = 3.5.dp,
                    tone = com.blocker.ui.components.ClayTone.DARK,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BriefingDetailRow(
                            imageVector = CyberIcons.Code,
                            title = "Optional Kernel Lock (Tip)",
                            description = "USB Debugging is still unlocked right now if you want to set up optional ADB Device Owner first."
                        )
                        com.blocker.ui.components.ClaySecondaryButton(
                            text = "Set Up Device Owner First",
                            icon = CyberIcons.ChevronRight,
                            onClick = onSetupDeviceOwnerFirst,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Acknowledgment checkbox
                com.blocker.ui.components.ClayCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    bevelHeight = 3.dp,
                    tone = if (understoodChecked) com.blocker.ui.components.ClayTone.ACCENT else com.blocker.ui.components.ClayTone.DARK,
                    active = understoodChecked,
                    onClick = { understoodChecked = !understoodChecked },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Checkbox(
                            checked = understoodChecked,
                            onCheckedChange = { understoodChecked = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = NordicColors.AccentPrimary,
                                uncheckedColor = Color(0xFF8C80B8),
                                checkmarkColor = Color.White
                            )
                        )
                        Text(
                            text = "I have read and understand how Protection Mode and the 24-hour waiting period work.",
                            color = AccentGlassColors.Body,
                            fontSize = 12.5.sp,
                            lineHeight = 17.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Bottom primary Continue button (disabled until checkbox ticked)
            com.blocker.ui.components.ClayPrimaryButton(
                text = "Continue",
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onContinue()
                },
                enabled = understoodChecked,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BriefingDetailRow(
    title: String,
    description: String,
    drawableRes: Int? = null,
    imageVector: ImageVector? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        com.blocker.ui.components.ClayIconBadge(
            size = 40.dp,
            cornerRadius = 13.dp
        ) {
            when {
                drawableRes != null -> Icon(
                    painter = painterResource(id = drawableRes),
                    contentDescription = null,
                    tint = Color(0xFFD0C4FF),
                    modifier = Modifier.size(18.dp)
                )
                imageVector != null -> Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    tint = Color(0xFFD0C4FF),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = AccentGlassColors.Title,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                color = AccentGlassColors.Body,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
        }
    }
}
