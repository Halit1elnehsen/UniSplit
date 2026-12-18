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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.unisplit.R

@Immutable
data class UniSplitExtendedColors(
    val surfaceFlat: Color,
    val success: Color,
    val successBg: Color,
    val errorBg: Color,
    val warning: Color,
    val warningBg: Color,
    val neutral: Color,
    val neutralBg: Color,
    val navBg: Color,
    val navIndicator: Color,
    val espressoHero: Color,
    val espressoText: Color,
    val amberPrimary: Color,
    val isDark: Boolean
)

val LightExtendedColors = UniSplitExtendedColors(
    surfaceFlat = Color(0xFFF8EFE2),
    success = Color(0xFF4E7A51),
    successBg = Color(0xFFEAF3EA),
    errorBg = Color(0xFFFBECE6),
    warning = Color(0xFFD9822B),
    warningBg = Color(0xFFFDF3E7),
    neutral = Color(0xFF8C7A6B),
    neutralBg = Color(0xFFEFE7DC),
    navBg = Color(0xFFFFFDF8),
    navIndicator = Color(0xFFFBE7CE),
    espressoHero = Color(0xFF2E1E16),
    espressoText = Color(0xFFFDF7EE),
    amberPrimary = Color(0xFFE89B4F),
    isDark = false
)

val DarkExtendedColors = UniSplitExtendedColors(
    surfaceFlat = Color(0xFF211712),
    success = Color(0xFF7BB07E),
    successBg = Color(0xFF1E2E20),
    errorBg = Color(0xFF382018),
    warning = Color(0xFFE8A866),
    warningBg = Color(0xFF362717),
    neutral = Color(0xFFB2A294),
    neutralBg = Color(0xFF2E221B),
    navBg = Color(0xFF221813),
    navIndicator = Color(0xFF4A3323),
    espressoHero = Color(0xFF2E1E16),
    espressoText = Color(0xFFFDF7EE),
    amberPrimary = Color(0xFFE89B4F),
    isDark = true
)

val LocalUniSplitColors = staticCompositionLocalOf { LightExtendedColors }

private val LightWarmScheme = lightColorScheme(
    primary = Color(0xFFE89B4F),
    onPrimary = Color(0xFF2E1E16),
    primaryContainer = Color(0xFFFBE7CE),
    onPrimaryContainer = Color(0xFF3B2618),
    secondary = Color(0xFF4E7A51),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEAF3EA),
    onSecondaryContainer = Color(0xFF1F3821),
    tertiary = Color(0xFFD9822B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFDF3E7),
    onTertiaryContainer = Color(0xFF3B240C),
    background = Color(0xFFFDF7EE),
    onBackground = Color(0xFF2E1E16),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF2E1E16),
    surfaceVariant = Color(0xFFF3E8D8),
    onSurfaceVariant = Color(0xFF7D6B5D),
    outline = Color(0xFFE6D9C7),
    outlineVariant = Color(0xFFD9C7B0),
    error = Color(0xFFC85A2B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBECE6),
    onErrorContainer = Color(0xFF6B280D)
)

private val DarkWarmScheme = darkColorScheme(
    primary = Color(0xFFE89B4F),
    onPrimary = Color(0xFF2E1E16),
    primaryContainer = Color(0xFF4A3323),
    onPrimaryContainer = Color(0xFFFBE7CE),
    secondary = Color(0xFF7BB07E),
    onSecondary = Color(0xFF132215),
    secondaryContainer = Color(0xFF1E2E20),
    onSecondaryContainer = Color(0xFFD5EED7),
    tertiary = Color(0xFFE8A866),
    onTertiary = Color(0xFF2E1E16),
    tertiaryContainer = Color(0xFF362717),
    onTertiaryContainer = Color(0xFFFBE7CE),
    background = Color(0xFF1B130F),
    onBackground = Color(0xFFFDF7EE),
    surface = Color(0xFF261B15),
    onSurface = Color(0xFFFDF7EE),
    surfaceVariant = Color(0xFF33241C),
    onSurfaceVariant = Color(0xFFC4B3A3),
    outline = Color(0xFF423127),
    outlineVariant = Color(0xFF523B2E),
    error = Color(0xFFE5835B),
    onError = Color(0xFF2E140B),
    errorContainer = Color(0xFF382018),
    onErrorContainer = Color(0xFFFFD8C8)
)

val FrauncesFontFamily = FontFamily(
    Font(R.font.fraunces_variable, FontWeight.SemiBold),
    Font(R.font.fraunces_variable, FontWeight.Bold)
)

val PlusJakartaFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans_variable, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_variable, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_variable, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_variable, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_variable, FontWeight.ExtraBold)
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
