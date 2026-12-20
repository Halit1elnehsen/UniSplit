package com.unisplit.domain.household

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvitationTokenTest {
    @Test
    fun `accepts 8-char uppercase alphanumeric code and normalizes case`() {
        val token = requireNotNull(InvitationToken.parse(" k7m9p2x4 "))
        assertEquals("K7M9P2X4", token.value)
        assertFalse(token.isLegacy)
        assertEquals("[REDACTED]", token.toString())

        val shortOnly = requireNotNull(InvitationToken.parseShort("ab12cd34"))
        assertEquals("AB12CD34", shortOnly.value)
        assertFalse(shortOnly.isLegacy)
    }

    @Test
    fun `accepts legacy 64-char hex without truncating and rejects it in parseShort`() {
        val raw = "ab".repeat(32)
        val legacy = requireNotNull(InvitationToken.parse(" ${raw.uppercase()} "))
        assertEquals(raw, legacy.value)
        assertEquals(64, legacy.value.length)
        assertTrue(legacy.isLegacy)
        assertEquals("[REDACTED]", legacy.toString())
        assertNull(InvitationToken.parseShort(raw))
    }

    @Test
    fun `rejects invalid lengths and non-alphanumeric characters`() {
        assertNull(InvitationToken.parse(""))
        assertNull(InvitationToken.parse("K7M9P2X"))
        assertNull(InvitationToken.parse("K7M9P2X49"))
        assertNull(InvitationToken.parse("K7M9-2X4"))
        assertNull(InvitationToken.parse("K7M9P2Xİ"))
        assertNull(InvitationToken.parse("g".repeat(64)))
        assertNull(InvitationToken.parse("a".repeat(63)))
    }
}
