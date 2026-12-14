package com.blocker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Lightweight zero-blur popup visibility counter preserving pop/push compatibility for modal hosts.
 */
object GlassBackdropState {
    private val activeCount = mutableIntStateOf(0)

    val isPopupActive: Boolean
        get() = activeCount.intValue > 0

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

    val BackdropScrim = ClayColors.DimmedPopupScrim
    val RecessedSurface = ClayColors.WellBody
    val RecessedBorder = Color.Transparent

    val CardFillGradient = Brush.linearGradient(
        colors = listOf(ClayColors.HeroTopLeft, ClayColors.HeroBottomRight)
    )
    val CardFillFallbackGradient = Brush.linearGradient(
        colors = listOf(ClayColors.CardTopLeft, ClayColors.CardBottomRight)
    )
    val SpecularTopSheen = Brush.verticalGradient(
        colors = listOf(Color.Transparent, Color.Transparent)
    )
    val RefinedRimBorder = Brush.linearGradient(
        colors = listOf(Color.Transparent, Color.Transparent)
    )

    val PrimaryButtonGradient = Brush.linearGradient(
        colors = listOf(ClayColors.PrimaryTopLeft, ClayColors.PrimaryMid, ClayColors.PrimaryBottomRight)
    )
    val PrimaryButtonDisabledGradient = Brush.linearGradient(
        colors = listOf(Color(0xFF211F31), Color(0xFF1A1828))
    )
    val DestructiveButtonGradient = Brush.linearGradient(
        colors = listOf(ClayColors.DangerTopLeft, ClayColors.DangerMid, ClayColors.DangerBottomRight)
    )
    val PrimaryButtonText = Color(0xFFF8F6FF)
    val SecondaryPillBg = ClayColors.SecondaryTopLeft
    val SecondaryPillBorder = Color.Transparent
}

@Composable
fun AccentGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    isBottomSheet: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (isBottomSheet) {
        val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            modifier = modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 16.dp,
                    shape = sheetShape,
                    clip = false,
                    ambientColor = ClayColors.OuterShadowAmbient,
                    spotColor = ClayColors.OuterShadowSpot
                )
                .clip(sheetShape)
                .background(AccentGlassColors.CardFillGradient)
                .matteClayCushion(
                    topAlpha = 0.16f,
                    leftAlpha = 0.08f,
                    bottomAlpha = 0.42f,
                    rightAlpha = 0.25f
                )
                .navigationBarsPadding()
                .padding(contentPadding),
            content = content
        )
    } else {
        ClayCard(
            modifier = modifier,
            cornerRadius = cornerRadius,
            tone = ClayTone.HERO,
            active = true,
            contentPadding = contentPadding,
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
        DimmedPopupScrim(
            onDismissRequest = if (dismissOnClickOutside) onDismissRequest else null,
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            AccentGlassSurface(
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                cornerRadius = 26.dp,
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
    ClayPrimaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        destructive = destructive,
        enabled = enabled,
        shape = RoundedCornerShape(50)
    )
}

@Composable
fun AccentGlassSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ClaySecondaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(50)
    )
}
