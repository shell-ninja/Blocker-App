package com.blocker.ui.screens

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blocker.BuildConfig
import com.blocker.R
import com.blocker.ui.components.AccentGlassColors
import com.blocker.ui.components.BackgroundPatternCache
import com.blocker.ui.components.CyberIcons

@Composable
fun ProtectionFinalConfirmScreen(
    onConfirm: () -> Unit,
    onQuit: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val bgBitmap = remember(context) { BackgroundPatternCache.get(context) }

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

    // Standard Back returns safely to Home Briefing so user can tweak Settings/DO before confirming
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
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Centered frosted commitment card
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                val cardShape = RoundedCornerShape(24.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(cardFillGradient)
                        .background(AccentGlassColors.SpecularTopSheen)
                        .border(1.dp, cardRimGradient, cardShape)
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0x2E7C4DFF))
                            .border(1.dp, Color(0x4DB89BFF), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_shield_cyber),
                            contentDescription = null,
                            tint = Color(0xFFF8F6FF),
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Final Confirmation",
                            color = AccentGlassColors.Title,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Protection Mode will start immediately once you confirm.",
                            color = AccentGlassColors.Caption,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // 3 Crisp Bullet Points with SVG icons inside dark recessed rows
                    ConfirmBulletRow(
                        drawableRes = R.drawable.ic_shield_cyber,
                        text = "Content, keyword, and browser filtering turns ON right away."
                    )
                    ConfirmBulletRow(
                        drawableRes = R.drawable.ic_lock_cyber,
                        text = "Uninstall, App Info, and Settings tamper locks engage immediately."
                    )
                    ConfirmBulletRow(
                        imageVector = CyberIcons.Clock,
                        text = if (BuildConfig.DEBUG) {
                            "Turning Protection Mode off later requires completing the 5-second Debug test cooldown (24 hours in Release)."
                        } else {
                            "Turning Protection Mode off later requires completing the 24-hour tamper-proof waiting period."
                        }
                    )

                    CriticalAntiTamperWarningBox(isDebugBuild = BuildConfig.DEBUG)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Bottom action buttons: Confirm (Primary) & Quit (Secondary dark tinted glass)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFF5B32C7), Color(0xFF43209E))
                            )
                        )
                        .border(1.dp, AccentGlassColors.SecondaryPillBorder, RoundedCornerShape(14.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onConfirm()
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Confirm",
                        color = Color(0xFFF8F6FF),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x26A882FF))
                        .border(1.dp, Color(0x3DB89BFF), RoundedCornerShape(14.dp))
                        .clickable {
                            onQuit()
                            (context as? Activity)?.finish()
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Quit",
                        color = AccentGlassColors.Body,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmBulletRow(
    text: String,
    drawableRes: Int? = null,
    imageVector: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AccentGlassColors.RecessedSurface)
            .border(1.dp, AccentGlassColors.RecessedBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x2E9F7AEA))
                .border(1.dp, Color(0x3DB89BFF), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (drawableRes != null) {
                Icon(
                    painter = painterResource(id = drawableRes),
                    contentDescription = null,
                    tint = Color(0xFFC4B5FD),
                    modifier = Modifier.size(17.dp)
                )
            } else if (imageVector != null) {
                Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    tint = Color(0xFFC4B5FD),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
        Text(
            text = text,
            color = AccentGlassColors.Body,
            fontSize = 13.sp,
            lineHeight = 18.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CriticalAntiTamperWarningBox(
    isDebugBuild: Boolean
) {
    val warningShape = RoundedCornerShape(16.dp)
    val bullets = remember(isDebugBuild) {
        if (isDebugBuild) {
            listOf(
                "All production anti-tamper locks are ACTIVE in this Debug build using shortened test timers:",
                "Protection unlock cooldown: 5 seconds (24 hours in Release).",
                "Debugging typing challenge: 10 words (40 words in Release).",
                "Accessibility tamper penalty: 1-minute Settings lock, and at Stage 4 a 1-minute phone lockout (preventing unlock) followed by 1-minute Total Focus Mode blocking ALL apps including system apps."
            )
        } else {
            listOf(
                "Disabling Protection Mode requires a strict 24-hour unlock cooldown.",
                "Unlocking USB/Wireless debugging requires completing the full 40-word typing challenge.",
                "Tampering with Accessibility Settings immediately locks your phone and blocks the Settings app for 15 minutes.",
                "After 3 repeated warnings (Stage 4), Blocker will lock your phone and prevent unlocking for 15 minutes, and activate 1-hour Total Focus Mode blocking ALL apps — including system apps (only emergency calls remain accessible)."
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(warningShape)
            .background(Color(0xFF2D0A14))
            .background(Color(0x38FF2E4C))
            .border(1.5.dp, Color(0xFFFF3B57), warningShape)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x38FF3B57))
                    .border(1.dp, Color(0x88FF3B57), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_shield_info),
                    contentDescription = null,
                    tint = Color(0xFFFF3B57),
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = "CRITICAL ANTI-TAMPER WARNING",
                color = Color(0xFFFF5C75),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.4.sp
            )
        }

        if (isDebugBuild) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x47FF3B57))
                    .border(1.dp, Color(0xAAFF3B57), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "DEBUG MODE — FULL STRICTNESS ACTIVE (TEST TIMERS)",
                    color = Color(0xFFFFE4E8),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        bullets.forEach { bullet ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .size(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFFFF5C75))
                )
                Text(
                    text = bullet,
                    color = Color(0xFFFFEEF0),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
