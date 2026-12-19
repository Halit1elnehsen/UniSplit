@file:Suppress("FunctionNaming", "MagicNumber", "ktlint:standard:function-naming")

package com.unisplit.presentation.uifidelity.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.unisplit.R

@Immutable
data class UniSplitExtendedColors(
    val surfaceFlat: Color,
    val primaryHover: Color,
    val success: Color,
    val successBg: Color,
    val errorBg: Color,
    val warning: Color,
    val warningBg: Color,
    val neutral: Color,
    val neutralBg: Color,
    val navBg: Color,
    val navIndicator: Color,
    val scrim: Color,
    val espressoHero: Color,
    val espressoText: Color,
    val amberPrimary: Color,
    val isDark: Boolean
)

val LightExtendedColors = UniSplitExtendedColors(
    surfaceFlat = Color(0xFFFFFFFF),
    primaryHover = Color(0xFFDC8A3B),
    success = Color(0xFF3E6B42),
    successBg = Color(0xFFEDF4EE),
    errorBg = Color(0xFFFBECE5),
    warning = Color(0xFFB86716),
    warningBg = Color(0xFFFDF3E7),
    neutral = Color(0xFF635245),
    neutralBg = Color(0xFFF3E8D8),
    navBg = Color(0xFFFFFFFF),
    navIndicator = Color(0xFFFBE7CE),
    scrim = Color(0x8C2E1E16),
    espressoHero = Color(0xFF2E1E16),
    espressoText = Color(0xFFFDF7EE),
    amberPrimary = Color(0xFFE89B4F),
    isDark = false
)

val DarkExtendedColors = UniSplitExtendedColors(
    surfaceFlat = Color(0xFF2E1E16),
    primaryHover = Color(0xFFF2A961),
    success = Color(0xFF7DB381),
    successBg = Color(0xFF213323),
    errorBg = Color(0xFF442317),
    warning = Color(0xFFF0A352),
    warningBg = Color(0xFF442D16),
    neutral = Color(0xFFB5A394),
    neutralBg = Color(0xFF36251C),
    navBg = Color(0xFF2E1E16),
    navIndicator = Color(0xFF4A3323),
    scrim = Color(0xBF0F0906),
    espressoHero = Color(0xFF1A110C),
    espressoText = Color(0xFFFDF7EE),
    amberPrimary = Color(0xFFE89B4F),
    isDark = true
)

val LocalUniSplitColors = staticCompositionLocalOf { LightExtendedColors }

val LightWarmScheme = lightColorScheme(
    primary = Color(0xFFE89B4F),
    onPrimary = Color(0xFF2E1E16),
    primaryContainer = Color(0xFFFBE7CE),
    onPrimaryContainer = Color(0xFF2E1E16),
    secondary = Color(0xFF3E6B42),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDF4EE),
    onSecondaryContainer = Color(0xFF3E6B42),
    tertiary = Color(0xFFB86716),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFDF3E7),
    onTertiaryContainer = Color(0xFFB86716),
    background = Color(0xFFFDF7EE),
    onBackground = Color(0xFF2E1E16),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF2E1E16),
    surfaceVariant = Color(0xFFF3E8D8),
    onSurfaceVariant = Color(0xFF5E4A3E),
    outline = Color(0xFFDFCBB2),
    outlineVariant = Color(0xFFDFCBB2),
    error = Color(0xFFB84B1E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBECE5),
    onErrorContainer = Color(0xFFB84B1E),
    scrim = Color(0x8C2E1E16)
)

val DarkWarmScheme = darkColorScheme(
    primary = Color(0xFFE89B4F),
    onPrimary = Color(0xFF231711),
    primaryContainer = Color(0xFF4A3323),
    onPrimaryContainer = Color(0xFFFBE7CE),
    secondary = Color(0xFF7DB381),
    onSecondary = Color(0xFF231711),
    secondaryContainer = Color(0xFF213323),
    onSecondaryContainer = Color(0xFF7DB381),
    tertiary = Color(0xFFF0A352),
    onTertiary = Color(0xFF231711),
    tertiaryContainer = Color(0xFF442D16),
    onTertiaryContainer = Color(0xFFF0A352),
    background = Color(0xFF231711),
    onBackground = Color(0xFFFDF7EE),
    surface = Color(0xFF2E1E16),
    onSurface = Color(0xFFFDF7EE),
    surfaceVariant = Color(0xFF412E24),
    onSurfaceVariant = Color(0xFFDECFC1),
    outline = Color(0xFF5E4436),
    outlineVariant = Color(0xFF5E4436),
    error = Color(0xFFE57A4F),
    onError = Color(0xFF231711),
    errorContainer = Color(0xFF442317),
    onErrorContainer = Color(0xFFE57A4F),
    scrim = Color(0xBF0F0906)
)

@OptIn(ExperimentalTextApi::class)
val FrauncesFontFamily = FontFamily(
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

@OptIn(ExperimentalTextApi::class)
val PlusJakartaFontFamily = FontFamily(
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

val UniSplitFidelityTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FrauncesFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FrauncesFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontFeatureSettings = "tnum"
    ),
    headlineSmall = TextStyle(
        fontFamily = FrauncesFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FrauncesFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = "tnum"
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = "tnum"
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontFeatureSettings = "tnum"
    )
)

object UniSplitCategoryColors {
    val Market = Color(0xFFE89B4F)
    val Bills = Color(0xFFC85A2B)
    val Rent = Color(0xFF2E1E16)
    val Internet = Color(0xFF8C6239)
    val Cleaning = Color(0xFF4E7A51)
    val Other = Color(0xFF8C7A6B)

    fun forCode(code: String): Color = when (code.lowercase()) {
        "market", "groceries" -> Market
        "bills", "utilities" -> Bills
        "rent" -> Rent
        "internet" -> Internet
        "cleaning" -> Cleaning
        else -> Other
    }
}

object UniSplitAvatarColors {
    private val Palette = listOf(
        Color(0xFFE89B4F),
        Color(0xFF4E7A51),
        Color(0xFFC85A2B),
        Color(0xFF8C6239),
        Color(0xFF7D6B5D)
    )

    fun forKey(key: String): Color {
        val index = (key.hashCode() and Int.MAX_VALUE) % Palette.size
        return Palette[index]
    }
}

@Composable
fun UniSplitFidelityTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    isRtl: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) DarkWarmScheme else LightWarmScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val direction = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(
        LocalUniSplitColors provides extended,
        LocalLayoutDirection provides direction
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = UniSplitFidelityTypography,
            content = content
        )
    }
}
