@file:Suppress("FunctionNaming", "MagicNumber", "ktlint:standard:function-naming")

package com.unisplit.presentation.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.unisplit.R

private val WarmCream = Color(0xFFFDF7EE)
private val SoftBeige = Color(0xFFF3E8D8)
private val Amber = Color(0xFFE89B4F)
private val Espresso = Color(0xFF2E1E16)
private val WarmBrown = Color(0xFF5E4A3E)
private val Outline = Color(0xFFDFCBB2)
private val Olive = Color(0xFF3E6B42)
private val Terracotta = Color(0xFFB84B1E)
private val DeepBackground = Color(0xFF231711)
private val DeepSurface = Color(0xFF2E1E16)

@OptIn(ExperimentalTextApi::class)
private val JakartaSans = FontFamily(
    Font(
        R.font.plus_jakarta_sans_variable,
        FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))
    ),
    Font(
        R.font.plus_jakarta_sans_variable,
        FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))
    ),
    Font(
        R.font.plus_jakarta_sans_variable,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        R.font.plus_jakarta_sans_variable,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    ),
    Font(
        R.font.plus_jakarta_sans_variable,
        FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800))
    )
)

@OptIn(ExperimentalTextApi::class)
private val Fraunces = FontFamily(
    Font(
        R.font.fraunces_variable,
        FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))
    ),
    Font(
        R.font.fraunces_variable,
        FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))
    ),
    Font(
        R.font.fraunces_variable,
        FontWeight.ExtraBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(800))
    )
)

private val WarmLightScheme = lightColorScheme(
    primary = Amber,
    onPrimary = Espresso,
    primaryContainer = Color(0xFFFBE7CE),
    onPrimaryContainer = Espresso,
    secondary = Olive,
    onSecondary = Color.White,
    background = WarmCream,
    onBackground = Espresso,
    surface = Color.White,
    onSurface = Espresso,
    surfaceVariant = SoftBeige,
    onSurfaceVariant = WarmBrown,
    outline = Outline,
    error = Terracotta,
    onError = Color.White
)

private val WarmDarkScheme = darkColorScheme(
    primary = Amber,
    onPrimary = DeepBackground,
    primaryContainer = Color(0xFF4A3323),
    onPrimaryContainer = Color(0xFFFBE7CE),
    secondary = Color(0xFF7DB381),
    onSecondary = DeepBackground,
    background = DeepBackground,
    onBackground = WarmCream,
    surface = DeepSurface,
    onSurface = WarmCream,
    surfaceVariant = Color(0xFF412E24),
    onSurfaceVariant = Color(0xFFDECFC1),
    outline = Color(0xFF5E4436),
    error = Color(0xFFE57A4F),
    onError = DeepBackground
)

private val WarmTypography = androidx.compose.material3.Typography().let { base ->
    androidx.compose.material3.Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Fraunces, fontWeight = FontWeight.Bold),
        displayMedium = base.displayMedium.copy(
            fontFamily = Fraunces,
            fontWeight = FontWeight.Bold
        ),
        displaySmall = base.displaySmall.copy(fontFamily = Fraunces, fontWeight = FontWeight.Bold),
        headlineLarge = base.headlineLarge.copy(
            fontFamily = Fraunces,
            fontWeight = FontWeight.Bold
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = Fraunces,
            fontWeight = FontWeight.Bold
        ),
        headlineSmall = base.headlineSmall.copy(
            fontFamily = Fraunces,
            fontWeight = FontWeight.Bold
        ),
        titleLarge = base.titleLarge.copy(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontFamily = JakartaSans, fontWeight = FontWeight.Bold),
        titleSmall = base.titleSmall.copy(
            fontFamily = JakartaSans,
            fontWeight = FontWeight.SemiBold
        ),
        bodyLarge = base.bodyLarge.copy(fontFamily = JakartaSans),
        bodyMedium = base.bodyMedium.copy(fontFamily = JakartaSans),
        bodySmall = base.bodySmall.copy(fontFamily = JakartaSans),
        labelLarge = base.labelLarge.copy(fontFamily = JakartaSans, fontWeight = FontWeight.Bold),
        labelMedium = base.labelMedium.copy(
            fontFamily = JakartaSans,
            fontWeight = FontWeight.SemiBold
        ),
        labelSmall = base.labelSmall.copy(fontFamily = JakartaSans, fontWeight = FontWeight.Medium)
    )
}

@Composable
fun UniSplitTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) WarmDarkScheme else WarmLightScheme,
        typography = WarmTypography,
        content = content
    )
}

object UniSplitMotion {
    const val SCREEN_DURATION_MILLIS = 220
    const val PRESS_SCALE = 0.96f
    const val SCREEN_OFFSET_DP = 6
}

object UniSplitTypeTokens {
    val compactLabel = TextStyle(fontFamily = JakartaSans, fontSize = 11.sp, lineHeight = 16.sp)
}
