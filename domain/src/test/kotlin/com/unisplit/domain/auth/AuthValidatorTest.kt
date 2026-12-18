package com.unisplit.domain.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthValidatorTest {
    @Test
    fun `display name is trimmed collapsed and rejects email addresses`() {
        assertEquals(
            AuthResult.Success("Student Name"),
            AuthValidator.validateDisplayName(" Student   Name ")
        )
        assertEquals(
            AuthResult.Failure(AuthError.InvalidDisplayName),
            AuthValidator.validateDisplayName("student@example.com")
        )
        assertEquals(
            AuthResult.Failure(AuthError.InvalidDisplayName),
            AuthValidator.validateDisplayName("A")
        )
    }

    @Test
    fun `normalizes and accepts standard email per BR-001 without edu restriction`() {
        val result = AuthValidator.validateEmail("  Student.User+1@Gmail.COM  ")

        assertEquals(AuthResult.Success("student.user+1@gmail.com"), result)
    }

    @Test
    fun `rejects blank and malformed email addresses`() {
        val invalidInputs = listOf(
            "",
            "   ",
            "not-an-email",
            "missing-domain@",
            "@missing-local.com",
            "user@nodot",
            "user name@example.com",
            "a".repeat(250) + "@example.com"
        )

        invalidInputs.forEach { input ->
            val result = AuthValidator.validateEmail(input)
            assertEquals(
                "Expected InvalidEmail for '$input'",
                AuthResult.Failure(AuthError.InvalidEmail),
                result
            )
        }
    }

    @Test
    fun `accepts valid password meeting minimum length`() {
        val result = AuthValidator.validatePassword("ValidPass123!")

        assertEquals(AuthResult.Success("ValidPass123!"), result)
    }

    @Test
    fun `rejects blank short or overly long passwords`() {
        val invalidPasswords = listOf(
            "",
            "       ",
            "short7!",
            "a".repeat(129)
        )

        invalidPasswords.forEach { input ->
            val result = AuthValidator.validatePassword(input)
            assertTrue(
                "Expected WeakPassword for length ${input.length}",
                result == AuthResult.Failure(AuthError.WeakPassword)
            )
        }
    }

    @Test
    fun `rejects blank Google ID token`() {
        assertEquals(
            AuthResult.Failure(AuthError.InvalidCredentials),
            AuthValidator.validateGoogleIdToken("   ")
        )
    }
}
