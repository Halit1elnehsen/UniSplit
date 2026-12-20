package com.unisplit.data.household

import com.unisplit.domain.household.InvitationToken
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureInvitationTokensTest {
    @Test
    fun `generates 8-char uppercase alphanumeric secure tokens`() {
        val generator = SecureInvitationTokens(SecureRandom())
        val generated = (1..32).map { generator.generate() }
        val pattern = Regex("^[A-Z0-9]{8}$")
        generated.forEach { token ->
            assertEquals(InvitationToken.SHORT_LENGTH, token.value.length)
            assertTrue("Token must match [A-Z0-9]{8}: ${token.value}", pattern.matches(token.value))
            assertFalse(token.isLegacy)
            assertEquals("[REDACTED]", token.toString())
        }
        assertTrue("Expected distinct random tokens", generated.map { it.value }.toSet().size > 25)
    }
}
