@file:Suppress("MagicNumber")

package com.unisplit.presentation.uifidelity

import androidx.compose.ui.graphics.Color
import com.unisplit.presentation.uifidelity.theme.DarkExtendedColors
import com.unisplit.presentation.uifidelity.theme.DarkWarmScheme
import com.unisplit.presentation.uifidelity.theme.LightExtendedColors
import com.unisplit.presentation.uifidelity.theme.LightWarmScheme
import com.unisplit.presentation.uifidelity.theme.UniSplitCategoryColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards 1:1 color fidelity against the approved HTML prototype's
 * `.m3-theme-light` and `.m3-theme-dark` CSS variables and category palette.
 */
class UniSplitFidelityThemeTest {
    @Test
    fun `light theme scheme matches approved HTML m3-theme-light tokens exactly`() {
        assertEquals(Color(0xFFFDF7EE), LightWarmScheme.background)
        assertEquals(Color(0xFFFFFFFF), LightWarmScheme.surface)
        assertEquals(Color(0xFFF3E8D8), LightWarmScheme.surfaceVariant)
        assertEquals(Color(0xFFE89B4F), LightWarmScheme.primary)
        assertEquals(Color(0xFF2E1E16), LightWarmScheme.onPrimary)
        assertEquals(Color(0xFFFBE7CE), LightWarmScheme.primaryContainer)
        assertEquals(Color(0xFF2E1E16), LightWarmScheme.onPrimaryContainer)
        assertEquals(Color(0xFF2E1E16), LightWarmScheme.onBackground)
        assertEquals(Color(0xFF2E1E16), LightWarmScheme.onSurface)
        assertEquals(Color(0xFF5E4A3E), LightWarmScheme.onSurfaceVariant)
        assertEquals(Color(0xFFDFCBB2), LightWarmScheme.outline)
        assertEquals(Color(0xFF3E6B42), LightWarmScheme.secondary)
        assertEquals(Color(0xFFEDF4EE), LightWarmScheme.secondaryContainer)
        assertEquals(Color(0xFFB84B1E), LightWarmScheme.error)
        assertEquals(Color(0xFFFBECE5), LightWarmScheme.errorContainer)
        assertEquals(Color(0xFFB86716), LightWarmScheme.tertiary)
        assertEquals(Color(0xFFFDF3E7), LightWarmScheme.tertiaryContainer)
        assertEquals(Color(0x8C2E1E16), LightWarmScheme.scrim)
    }

    @Test
    fun `light extended colors match approved HTML m3-theme-light tokens exactly`() {
        assertFalse(LightExtendedColors.isDark)
        assertEquals(Color(0xFFFFFFFF), LightExtendedColors.surfaceFlat)
        assertEquals(Color(0xFFDC8A3B), LightExtendedColors.primaryHover)
        assertEquals(Color(0xFF3E6B42), LightExtendedColors.success)
        assertEquals(Color(0xFFEDF4EE), LightExtendedColors.successBg)
        assertEquals(Color(0xFFFBECE5), LightExtendedColors.errorBg)
        assertEquals(Color(0xFFB86716), LightExtendedColors.warning)
        assertEquals(Color(0xFFFDF3E7), LightExtendedColors.warningBg)
        assertEquals(Color(0xFF635245), LightExtendedColors.neutral)
        assertEquals(Color(0xFFF3E8D8), LightExtendedColors.neutralBg)
        assertEquals(Color(0xFFFFFFFF), LightExtendedColors.navBg)
        assertEquals(Color(0xFFFBE7CE), LightExtendedColors.navIndicator)
        assertEquals(Color(0x8C2E1E16), LightExtendedColors.scrim)
        assertEquals(Color(0xFF2E1E16), LightExtendedColors.espressoHero)
        assertEquals(Color(0xFFFDF7EE), LightExtendedColors.espressoText)
        assertEquals(Color(0xFFE89B4F), LightExtendedColors.amberPrimary)
    }

    @Test
    fun `dark theme scheme matches approved HTML m3-theme-dark tokens exactly`() {
        assertEquals(Color(0xFF231711), DarkWarmScheme.background)
        assertEquals(Color(0xFF2E1E16), DarkWarmScheme.surface)
        assertEquals(Color(0xFF412E24), DarkWarmScheme.surfaceVariant)
        assertEquals(Color(0xFFE89B4F), DarkWarmScheme.primary)
        assertEquals(Color(0xFF231711), DarkWarmScheme.onPrimary)
        assertEquals(Color(0xFF4A3323), DarkWarmScheme.primaryContainer)
        assertEquals(Color(0xFFFBE7CE), DarkWarmScheme.onPrimaryContainer)
        assertEquals(Color(0xFFFDF7EE), DarkWarmScheme.onBackground)
        assertEquals(Color(0xFFFDF7EE), DarkWarmScheme.onSurface)
        assertEquals(Color(0xFFDECFC1), DarkWarmScheme.onSurfaceVariant)
        assertEquals(Color(0xFF5E4436), DarkWarmScheme.outline)
        assertEquals(Color(0xFF7DB381), DarkWarmScheme.secondary)
        assertEquals(Color(0xFF213323), DarkWarmScheme.secondaryContainer)
        assertEquals(Color(0xFFE57A4F), DarkWarmScheme.error)
        assertEquals(Color(0xFF442317), DarkWarmScheme.errorContainer)
        assertEquals(Color(0xFFF0A352), DarkWarmScheme.tertiary)
        assertEquals(Color(0xFF442D16), DarkWarmScheme.tertiaryContainer)
        assertEquals(Color(0xBF0F0906), DarkWarmScheme.scrim)
    }

    @Test
    fun `dark extended colors match approved HTML m3-theme-dark tokens exactly`() {
        assertTrue(DarkExtendedColors.isDark)
        assertEquals(Color(0xFF2E1E16), DarkExtendedColors.surfaceFlat)
        assertEquals(Color(0xFFF2A961), DarkExtendedColors.primaryHover)
        assertEquals(Color(0xFF7DB381), DarkExtendedColors.success)
        assertEquals(Color(0xFF213323), DarkExtendedColors.successBg)
        assertEquals(Color(0xFF442317), DarkExtendedColors.errorBg)
        assertEquals(Color(0xFFF0A352), DarkExtendedColors.warning)
        assertEquals(Color(0xFF442D16), DarkExtendedColors.warningBg)
        assertEquals(Color(0xFFB5A394), DarkExtendedColors.neutral)
        assertEquals(Color(0xFF36251C), DarkExtendedColors.neutralBg)
        assertEquals(Color(0xFF2E1E16), DarkExtendedColors.navBg)
        assertEquals(Color(0xFF4A3323), DarkExtendedColors.navIndicator)
        assertEquals(Color(0xBF0F0906), DarkExtendedColors.scrim)
        assertEquals(Color(0xFF1A110C), DarkExtendedColors.espressoHero)
        assertEquals(Color(0xFFFDF7EE), DarkExtendedColors.espressoText)
        assertEquals(Color(0xFFE89B4F), DarkExtendedColors.amberPrimary)
    }

    @Test
    fun `category colors match approved HTML getCatColor values`() {
        assertEquals(Color(0xFFE89B4F), UniSplitCategoryColors.forCode("market"))
        assertEquals(Color(0xFFC85A2B), UniSplitCategoryColors.forCode("bills"))
        assertEquals(Color(0xFF2E1E16), UniSplitCategoryColors.forCode("rent"))
        assertEquals(Color(0xFF8C6239), UniSplitCategoryColors.forCode("internet"))
        assertEquals(Color(0xFF4E7A51), UniSplitCategoryColors.forCode("cleaning"))
        assertEquals(Color(0xFF8C7A6B), UniSplitCategoryColors.forCode("other"))
    }
}
