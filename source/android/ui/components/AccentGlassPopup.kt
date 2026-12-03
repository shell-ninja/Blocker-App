package com.blocker.ui.components

import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

object GlassBackdropState {
    private val activeCount = mutableIntStateOf(0)

    val isBlurActive: Boolean
        get() = activeCount.intValue > 0

    fun push() {
        activeCount.intValue = activeCount.intValue + 1
    }

    fun pop() {
        activeCount.intValue = (activeCount.intValue - 1).coerceAtLeast(0)
    }
}

object AccentGlassColors {
    val Title = Color(0xFFFFFFFF)
    val Body = Color(0xFFE7DEFF)
    val Caption = Color(0xFFC7B8EE)

    val PrimaryButtonGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFF7C4DFF), Color(0xFF651FFF))
    )
    val DestructiveButtonGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFFE11D48), Color(0xFFBE123C))
    )
    val SecondaryPillBg = Color.White.copy(alpha = 0.10f)
    val SecondaryPillBorder = Color(0x66C4A7FF)
}

@Composable
fun ApplyAccentGlassWindowBlur(blurRadiusPx: Int = 40) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            runCatching {
                window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                window.setDimAmount(0.28f)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                    val attrs = window.attributes
                    attrs.blurBehindRadius = blurRadiusPx
                    window.attributes = attrs
                    window.setBackgroundBlurRadius(blurRadiusPx)
                }
            }
        }
    }
}

@Composable
fun AccentGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    isBottomSheet: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = if (isBottomSheet) {
        RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    } else {
        RoundedCornerShape(cornerRadius)
    }

    val accentFill = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Brush.linearGradient(
            colors = listOf(Color(0x9E4B23A0), Color(0xA824124D), Color(0xB3160B33))
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color(0xCC3C1C82), Color(0xD2281359), Color(0xD91A0D3D))
        )
    }

    val specularReflection = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.22f),
            Color(0xFFB58CFF).copy(alpha = 0.08f),
            Color.Transparent
        )
    )

    val frostedRim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.42f),
            Color(0xFF9F6BFF).copy(alpha = 0.35f),
            Color.White.copy(alpha = 0.10f)
        )
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(accentFill)
            .background(specularReflection)
            .border(1.2.dp, frostedRim, shape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isBottomSheet) Modifier.navigationBarsPadding() else Modifier)
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun AccentGlassDialog(
    onDismissRequest: () -> Unit,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    DisposableEffect(Unit) {
        GlassBackdropState.push()
        onDispose { GlassBackdropState.pop() }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside
        )
    ) {
        ApplyAccentGlassWindowBlur(40)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x55090414))
                .then(
                    if (dismissOnClickOutside) {
                        Modifier.clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) { onDismissRequest() }
                    } else Modifier
                )
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            AccentGlassSurface(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {},
                cornerRadius = 24.dp,
                isBottomSheet = false,
                contentPadding = contentPadding,
                content = content
            )
        }
    }
}

@Composable
fun AccentGlassPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false
) {
    val bgBrush = if (destructive) {
        AccentGlassColors.DestructiveButtonGradient
    } else {
        AccentGlassColors.PrimaryButtonGradient
    }
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgBrush)
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AccentGlassSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AccentGlassColors.SecondaryPillBg)
            .border(1.dp, AccentGlassColors.SecondaryPillBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = AccentGlassColors.Body,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
