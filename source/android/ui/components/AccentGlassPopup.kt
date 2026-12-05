package com.blocker.ui.components

import com.blocker.OverlayBackdropBlur
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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

    val isPopupBlurActive: Boolean
        get() = activeCount.intValue > 0

    val isBlurActive: Boolean
        get() = isPopupBlurActive

    val targetBlurRadius: Dp
        get() = if (isPopupBlurActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 16.dp else 0.dp

    @Composable
    fun rememberAnimatedBlurRadius(): Dp {
        val blurRadius by animateDpAsState(
            targetValue = targetBlurRadius,
            animationSpec = tween(durationMillis = 220),
            label = "popup_backdrop_blur"
        )
        return blurRadius
    }

    fun push() {
        activeCount.intValue = activeCount.intValue + 1
    }

    fun pop() {
        activeCount.intValue = (activeCount.intValue - 1).coerceAtLeast(0)
    }
}

object AccentGlassColors {
    val Title = Color(0xFFF8F6FF)
    val Body = Color(0xFFE7DEFF)
    val Caption = Color(0xFFB4ABD4)

    val BackdropScrim = Color(0x78070312)
    val RecessedSurface = Color(0x66090417)
    val RecessedBorder = Color(0x2EB89BFF)

    val CardFillGradient = Brush.linearGradient(
        colors = listOf(Color(0xBA221047), Color(0xC9160A30), Color(0xD60D061E))
    )
    val CardFillFallbackGradient = Brush.linearGradient(
        colors = listOf(Color(0xDE221047), Color(0xE8160A30), Color(0xF00D061E))
    )
    val SpecularTopSheen = Brush.verticalGradient(
        colors = listOf(Color(0x269D73FF), Color(0x0D6B3FD1), Color.Transparent)
    )
    val RefinedRimBorder = Brush.linearGradient(
        colors = listOf(Color(0x4DB89BFF), Color(0x337A4CE0), Color(0x1AFFFFFF))
    )

    val PrimaryButtonGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFF5B32C7), Color(0xFF43209E))
    )
    val PrimaryButtonDisabledGradient = Brush.horizontalGradient(
        colors = listOf(Color(0x665B32C7), Color(0x6643209E))
    )
    val DestructiveButtonGradient = Brush.horizontalGradient(
        colors = listOf(Color(0xFFC81E4A), Color(0xFF9F1239))
    )
    val PrimaryButtonText = Color(0xFFF8F6FF)
    val SecondaryPillBg = Color(0x26A882FF)
    val SecondaryPillBorder = Color(0x3DB89BFF)
}

@Composable
fun ApplyAccentGlassWindowBlur(blurRadiusPx: Int = 56) {
    val view = LocalView.current
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window
        if (window != null) {
            runCatching {
                window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setDimAmount(0.22f)
                OverlayBackdropBlur.applyCrossWindowBlur(view.context, window, blurRadiusPx)
            }
        } else {
            runCatching {
                val rootView = view.rootView
                val rootLp = rootView.layoutParams as? WindowManager.LayoutParams
                if (rootLp != null && rootView.isAttachedToWindow) {
                    rootLp.flags = rootLp.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
                    rootLp.dimAmount = 0.22f
                    OverlayBackdropBlur.applyCrossWindowBlur(view.context, rootLp, blurRadiusPx)
                    val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.updateViewLayout(rootView, rootLp)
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
        AccentGlassColors.CardFillGradient
    } else {
        AccentGlassColors.CardFillFallbackGradient
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(accentFill)
            .background(AccentGlassColors.SpecularTopSheen)
            .border(1.dp, AccentGlassColors.RefinedRimBorder, shape)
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
        ApplyAccentGlassWindowBlur(56)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AccentGlassColors.BackdropScrim)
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
    destructive: Boolean = false,
    enabled: Boolean = true
) {
    val bgBrush = when {
        !enabled -> AccentGlassColors.PrimaryButtonDisabledGradient
        destructive -> AccentGlassColors.DestructiveButtonGradient
        else -> AccentGlassColors.PrimaryButtonGradient
    }
    Box(
        modifier = modifier
            .height(44.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clip(RoundedCornerShape(12.dp))
            .background(bgBrush)
            .border(1.dp, AccentGlassColors.SecondaryPillBorder, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = AccentGlassColors.PrimaryButtonText,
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
