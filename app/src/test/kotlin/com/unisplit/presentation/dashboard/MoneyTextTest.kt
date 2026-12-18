package com.unisplit.presentation.dashboard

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
}
