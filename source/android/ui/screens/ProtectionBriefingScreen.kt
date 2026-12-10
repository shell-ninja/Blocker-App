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
                val cardShape = RoundedCornerShape(22.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(cardFillGradient)
                        .background(AccentGlassColors.SpecularTopSheen)
                        .border(1.dp, cardRimGradient, cardShape)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x2E7C4DFF))
                                .border(1.dp, Color(0x4DB89BFF), RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_shield_cyber),
                                contentDescription = null,
                                tint = Color(0xFFF8F6FF),
                                modifier = Modifier.size(22.dp)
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

                // Optional Device Owner setup card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF1A1335).copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, Color(0xFF4C3B87).copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BriefingDetailRow(
                            imageVector = CyberIcons.Code,
                            title = "Optional Kernel Lock (Tip)",
                            description = "USB Debugging is still unlocked right now if you want to set up optional ADB Device Owner first."
                        )
                        OutlinedButton(
                            onClick = onSetupDeviceOwnerFirst,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFF7C4DFF).copy(alpha = 0.75f)),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Text(
                                text = "Set Up Device Owner First",
                                color = Color(0xFFC4B5FD),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = CyberIcons.ChevronRight,
                                contentDescription = null,
                                tint = Color(0xFFC4B5FD),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Acknowledgment checkbox
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(AccentGlassColors.RecessedSurface)
                        .border(
                            1.dp,
                            if (understoodChecked) NordicColors.AccentPrimary.copy(alpha = 0.75f)
                            else AccentGlassColors.RecessedBorder,
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { understoodChecked = !understoodChecked }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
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

                Spacer(modifier = Modifier.height(4.dp))
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Bottom primary Continue button (disabled until checkbox ticked)
            val buttonGradient = if (understoodChecked) {
                Brush.horizontalGradient(listOf(Color(0xFF5B32C7), Color(0xFF43209E)))
            } else {
                Brush.horizontalGradient(listOf(Color(0xFF2B224D).copy(alpha = 0.55f), Color(0xFF211A3D).copy(alpha = 0.55f)))
            }
            val buttonBorder = if (understoodChecked) {
                AccentGlassColors.SecondaryPillBorder
            } else {
                Color(0xFF4C3B87).copy(alpha = 0.35f)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(buttonGradient)
                    .border(1.dp, buttonBorder, RoundedCornerShape(14.dp))
                    .clickable(enabled = understoodChecked) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onContinue()
                    }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Continue",
                    color = if (understoodChecked) Color(0xFFF8F6FF) else Color(0xFF9E94C4).copy(alpha = 0.65f),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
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
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF8B5CF6).copy(alpha = 0.16f))
                .border(0.8.dp, Color(0x3DB89BFF), RoundedCornerShape(9.dp)),
            contentAlignment = Alignment.Center
        ) {
            when {
                drawableRes != null -> Icon(
                    painter = painterResource(id = drawableRes),
                    contentDescription = null,
                    tint = Color(0xFFD0C4FF),
                    modifier = Modifier.size(17.dp)
                )
                imageVector != null -> Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    tint = Color(0xFFD0C4FF),
                    modifier = Modifier.size(17.dp)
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
