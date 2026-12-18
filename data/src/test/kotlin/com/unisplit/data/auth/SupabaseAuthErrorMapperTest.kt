package com.unisplit.data.auth

import com.unisplit.domain.auth.AuthError
import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.exception.AuthSessionMissingException
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Test

class SupabaseAuthErrorMapperTest {
    @Test
    fun `maps auth rest error codes without exposing raw details`() {
        assertEquals(
            AuthError.EmailNotVerified,
            SupabaseAuthErrorMapper.map(mockAuthRest(400, AuthErrorCode.EmailNotConfirmed))
        )
        assertEquals(
            AuthError.EmailAlreadyRegistered,
            SupabaseAuthErrorMapper.map(mockAuthRest(422, AuthErrorCode.UserAlreadyExists))
        )
        assertEquals(
            AuthError.WeakPassword,
            SupabaseAuthErrorMapper.map(mockAuthRest(422, AuthErrorCode.WeakPassword))
        )
        assertEquals(
            AuthError.InvalidCredentials,
            SupabaseAuthErrorMapper.map(mockAuthRest(400, AuthErrorCode.InvalidCredentials))
        )
        val invalidOtp = mockk<AuthRestException>(relaxed = true)
        every { invalidOtp.statusCode } returns 400
        every { invalidOtp.errorCode } returns null
        every { invalidOtp.errorDescription } returns "Invalid token"
        assertEquals(AuthError.InvalidVerificationCode, SupabaseAuthErrorMapper.map(invalidOtp))
        assertEquals(
            AuthError.AnonymousSessionRejected,
            SupabaseAuthErrorMapper.map(mockAuthRest(422, AuthErrorCode.AnonymousProviderDisabled))
        )
        assertEquals(
            AuthError.RateLimited,
            SupabaseAuthErrorMapper.map(mockAuthRest(429, null))
        )
        assertEquals(
            AuthError.SessionExpired,
            SupabaseAuthErrorMapper.map(mockk<AuthSessionMissingException>(relaxed = true))
        )
        assertEquals(
            AuthError.NetworkUnavailable,
            SupabaseAuthErrorMapper.map(IOException("timeout"))
        )
        assertEquals(
            AuthError.Unknown,
            SupabaseAuthErrorMapper.map(IllegalStateException("internal"))
        )
    }

    private fun mockAuthRest(statusCode: Int, code: AuthErrorCode?): AuthRestException {
        val exception = mockk<AuthRestException>(relaxed = true)
        every { exception.statusCode } returns statusCode
        every { exception.errorCode } returns code
        every { exception.errorDescription } returns ""
        return exception
    }
}
