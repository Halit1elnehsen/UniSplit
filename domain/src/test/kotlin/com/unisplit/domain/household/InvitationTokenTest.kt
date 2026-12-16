package com.unisplit.domain.household

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InvitationTokenTest {
    @Test
    fun `accepts only lowercase 32-byte hex and redacts logs`() {
        val raw = "ab".repeat(32)
        val token = requireNotNull(InvitationToken.parse(raw))
        assertEquals(raw, token.value)
        assertEquals("[REDACTED]", token.toString())
        assertNull(InvitationToken.parse(raw.uppercase()))
        assertNull(InvitationToken.parse("bad"))
    }
}
