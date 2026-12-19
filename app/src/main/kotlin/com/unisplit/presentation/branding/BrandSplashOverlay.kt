@file:Suppress("FunctionNaming", "MagicNumber", "ktlint:standard:function-naming")

package com.unisplit.presentation.branding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.unisplit.R

@Composable
internal fun BrandSplashOverlay(onFinished: () -> Unit) {
    val joinProgress = remember { Animatable(1f) }
    val opacity = remember { Animatable(1f) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        joinProgress.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing)
        )
        kotlinx.coroutines.delay(100)
        opacity.animateTo(0f, animationSpec = tween(durationMillis = 160))
        onFinished()
    }

    val shiftPx = with(density) { 20.dp.toPx() } * joinProgress.value
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF2E1E16))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("branding.splash"),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.unisplit_mark_left),
            contentDescription = null,
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    translationX = -shiftPx
                    alpha = opacity.value
                }
                .testTag("branding.splash.left")
        )
        Image(
            painter = painterResource(R.drawable.unisplit_mark_right),
            contentDescription = null,
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    translationX = shiftPx
                    alpha = opacity.value
                }
                .testTag("branding.splash.right")
        )
    }
}
