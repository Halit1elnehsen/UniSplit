@file:Suppress("FunctionNaming", "MagicNumber", "ktlint:standard:function-naming")

package com.unisplit.presentation.branding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unisplit.R
import com.unisplit.presentation.uifidelity.theme.FrauncesFontFamily
import com.unisplit.presentation.uifidelity.theme.PlusJakartaFontFamily

@Composable
internal fun BrandSplashOverlay(isDarkTheme: Boolean = false, onFinished: () -> Unit) {
    BackHandler(enabled = true) {}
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier.size(if (isDarkTheme) 80.dp else 116.dp),
                contentAlignment = Alignment.Center
            ) {
                SplashMarkPiece(R.drawable.unisplit_mark_left, -shiftPx, opacity.value, "left")
                SplashMarkPiece(R.drawable.unisplit_mark_right, shiftPx, opacity.value, "right")
            }
            if (isDarkTheme) {
                Spacer(Modifier.height(14.dp))
                DarkSplashLabel(opacity.value)
            }
        }
    }
}

@Composable
private fun SplashMarkPiece(drawable: Int, shift: Float, opacity: Float, side: String) {
    Image(
        painter = painterResource(drawable),
        contentDescription = null,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = shift
                alpha = opacity
            }
            .testTag("branding.splash.$side")
    )
}

@Composable
private fun DarkSplashLabel(opacity: Float) {
    Column(
        modifier = Modifier.graphicsLayer { alpha = opacity },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.app_name),
            color = Color(0xFFFDF7EE),
            fontFamily = FrauncesFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 30.sp
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.splash_tagline),
            color = Color(0xFFDECFC1),
            fontFamily = PlusJakartaFontFamily,
            fontSize = 12.sp
        )
    }
}
