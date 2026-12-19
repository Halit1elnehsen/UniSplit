package com.unisplit.presentation.dashboard

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTextTest {
    @Test
    fun `parses comma and dot decimals as integer minor units`() {
        assertEquals(12345L, MoneyText.parseMinor("123,45"))
        assertEquals(12345L, MoneyText.parseMinor("123.45"))
        assertEquals(12000L, MoneyText.parseMinor("120"))
    }

    @Test
    fun `rejects excessive precision and invalid amount strings`() {
        assertNull(MoneyText.parseMinor("1.001"))
        assertNull(MoneyText.parseMinor("-1.00"))
        assertNull(MoneyText.parseMinor("1,2,3"))
        assertNull(MoneyText.parseMinor("1e3"))
    }

    @Test
    fun `formats money without converting to floating point`() {
        val formatted = MoneyText.formatTry(12345)
        assert(formatted.contains("123"))
        assert(formatted.contains("45"))
        assert(formatted.contains("₺"))
    }

    @Test
    fun `Arabic digits and decimal separator parse to integer minor units`() {
        assertEquals(12345L, MoneyText.parseMinor("١٢٣٫٤٥"))
        assertEquals(12345L, MoneyText.parseMinor("۱۲۳,۴۵"))
    }

    @Test
    fun `full payment input remains ASCII under Arabic default locale`() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar"))
            assertEquals("123.45", MoneyText.formatInput(12345L))
            assertEquals(12345L, MoneyText.parseMinor(MoneyText.formatInput(12345L)))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }
}
