package com.unisplit.data.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountManagementDataTest {
    @Test
    fun mapsAccountDeletionRpcErrorCodesAccurately() {
        assertEquals(
            AuthError.AccountDeleteHasBalance,
            SupabaseAuthErrorMapper.map(AccountRpcException("ACCOUNT_DELETE_HAS_BALANCE"))
        )
        assertEquals(
            AuthError.AccountDeletePendingSettlement,
            SupabaseAuthErrorMapper.map(AccountRpcException("ACCOUNT_DELETE_PENDING_SETTLEMENT"))
        )
        assertEquals(
            AuthError.AccountDeleteOwnerMustTransfer,
            SupabaseAuthErrorMapper.map(AccountRpcException("ACCOUNT_DELETE_OWNER_MUST_TRANSFER"))
        )
        assertEquals(
            AuthError.SessionExpired,
            SupabaseAuthErrorMapper.map(AccountRpcException("AUTH_REQUIRED"))
        )
        assertEquals(
            AuthError.InvalidDisplayName,
            SupabaseAuthErrorMapper.map(AccountRpcException("INVALID_INPUT"))
        )
    }

    @Test
    fun distinguishesGoogleOnlyHybridAndEmailOnlyAccounts() {
        val googleOnly = AuthUser(
            id = "u-1",
            email = "g@example.com",
            emailVerified = true,
            providers = setOf("google")
        )
        assertTrue(googleOnly.isGoogleOnlyAccount)
        assertTrue(googleOnly.hasGoogleProvider)
        assertFalse(googleOnly.hasEmailProvider)

        val hybrid = AuthUser(
            id = "u-2",
            email = "h@example.com",
            emailVerified = true,
            providers = setOf("google", "email")
        )
        assertFalse(hybrid.isGoogleOnlyAccount)
        assertTrue(hybrid.hasGoogleProvider)
        assertTrue(hybrid.hasEmailProvider)

        val emailOnly = AuthUser(
            id = "u-3",
            email = "e@example.com",
            emailVerified = true,
            providers = setOf("email")
        )
        assertFalse(emailOnly.isGoogleOnlyAccount)
        assertFalse(emailOnly.hasGoogleProvider)
        assertTrue(emailOnly.hasEmailProvider)
    }
}
