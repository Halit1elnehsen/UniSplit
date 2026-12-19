package com.unisplit.presentation.uifidelity

import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FidelityMoneyFormatterTest {
    @Test
    fun `parses valid decimal inputs into exact integer kurus`() {
        assertEquals(1L, FidelityMoneyFormatter.parseMinor("0.01"))
        assertEquals(1L, FidelityMoneyFormatter.parseMinor("0,01"))
        assertEquals(12345L, FidelityMoneyFormatter.parseMinor("123,45"))
        assertEquals(12345L, FidelityMoneyFormatter.parseMinor("123.45"))
        assertEquals(10000000L, FidelityMoneyFormatter.parseMinor("100000"))
    }

    @Test
    fun `rejects invalid precision negative and scientific notation inputs`() {
        assertNull(FidelityMoneyFormatter.parseMinor(""))
        assertNull(FidelityMoneyFormatter.parseMinor("-5.00"))
        assertNull(FidelityMoneyFormatter.parseMinor("1.005"))
        assertNull(FidelityMoneyFormatter.parseMinor("1e4"))
        assertNull(FidelityMoneyFormatter.parseMinor("12,34,56"))
    }

    @Test
    fun `formats positive negative and zero minor units with BigDecimal`() {
        assertEquals("0,00 ₺", FidelityMoneyFormatter.formatTry(0L))
        assertEquals("1.640,00 ₺", FidelityMoneyFormatter.formatTry(164000L))
        assertEquals("-475,50 ₺", FidelityMoneyFormatter.formatTry(-47550L))
        assertEquals("+1.820,00 ₺", FidelityMoneyFormatter.formatSignedTry(182000L))
        assertEquals("-250,00 ₺", FidelityMoneyFormatter.formatSignedTry(-25000L))
    }

    @Test
    fun `maps language RTL flags and member initials accurately`() {
        assertFalse(FidelityLanguage.TR.isRtl)
        assertFalse(FidelityLanguage.EN.isRtl)
        assertTrue(FidelityLanguage.AR.isRtl)
        assertEquals("EK", FidelityMemberItem("m1", "Emre Kaya", true).initials)
        assertEquals("?", FidelityMemberItem("m2", "   ", false).initials)
    }
}
