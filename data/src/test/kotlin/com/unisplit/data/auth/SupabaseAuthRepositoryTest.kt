package com.unisplit.data.auth

import app.cash.turbine.test
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseAuthRepositoryTest {
    private val validConfig = SupabaseAuthConfig(
        supabaseUrl = "http://127.0.0.1:55321",
        supabaseAnonKey = "synthetic-local-anon-key",
        googleWebClientId = "synthetic-google-client-id"
    )

    private fun sampleRemoteSession(isAnonymous: Boolean = false) = RemoteAuthSession(
        userId = "00000000-0000-4000-8000-000000000001",
        email = "student@example.com",
        emailVerified = true,
        displayName = "Student",
        expiresAtEpochSeconds = 1_900_000_000L,
        isAnonymous = isAnonymous
    )

    @Test
    fun `config allows https and loopback http but rejects remote plaintext http`() {
        assertTrue(
            SupabaseAuthConfig("https://example.supabase.co", "key").isConfigured
        )
        assertTrue(
            SupabaseAuthConfig("http://127.0.0.1:55321", "key").isConfigured
        )
        assertTrue(
            SupabaseAuthConfig("http://10.0.2.2:55321", "key").isConfigured
        )
        assertFalse(
            SupabaseAuthConfig("http://example.supabase.co", "key").isConfigured
        )
        assertFalse(
            SupabaseAuthConfig("", "key").isConfigured
        )
        assertFalse(
            SupabaseAuthConfig("https://example.supabase.co", "").isConfigured
        )
    }

    @Test
    fun `signInWithEmail succeeds for permanent user`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery {
            dataSource.signInWithEmail("student@example.com", "ValidPass123!")
        } returns sampleRemoteSession()

        val repo = SupabaseAuthRepository(validConfig, dataSource)
        val result = repo.signInWithEmail("student@example.com", "ValidPass123!")

        assertTrue(result is AuthResult.Success)
        val session = (result as AuthResult.Success).value
        assertEquals("student@example.com", session.user.email)
        assertTrue(session.user.emailVerified)
    }

    @Test
    fun `signInWithEmail rejects anonymous session and triggers signOut`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery {
            dataSource.signInWithEmail("student@example.com", "ValidPass123!")
        } returns sampleRemoteSession(isAnonymous = true)

        val repo = SupabaseAuthRepository(validConfig, dataSource)
        val result = repo.signInWithEmail("student@example.com", "ValidPass123!")

        assertEquals(AuthResult.Failure(AuthError.AnonymousSessionRejected), result)
        coVerify(exactly = 1) { dataSource.signOut() }
    }

    @Test
    fun `signUpWithEmail returns awaiting verification when email confirmation is required`() =
        runTest {
            val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
            every { dataSource.sessionStatus } returns
                MutableStateFlow(RemoteSessionStatus.Unauthenticated)
            coEvery {
                dataSource.signUpWithEmail("student@example.com", "ValidPass123!", "Student")
            } returns RemoteAuthSignUpOutcome.ConfirmationRequired("student@example.com")

            val repo = SupabaseAuthRepository(validConfig, dataSource)
            val result = repo.signUpWithEmail("student@example.com", "ValidPass123!", "Student")

            assertEquals(
                AuthResult.Success(AuthState.AwaitingEmailVerification("student@example.com")),
                result
            )
            coVerify(exactly = 1) {
                dataSource.signUpWithEmail("student@example.com", "ValidPass123!", "Student")
            }
        }

    @Test
    fun `verifyEmailOtp delegates and returns verified permanent session`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery { dataSource.verifyEmailOtp("student@example.com", "012345") } returns
            sampleRemoteSession()

        val result = SupabaseAuthRepository(validConfig, dataSource)
            .verifyEmailOtp("student@example.com", "012345")

        assertTrue(result is AuthResult.Success)
        assertTrue((result as AuthResult.Success).value.user.emailVerified)
        coVerify(exactly = 1) { dataSource.verifyEmailOtp("student@example.com", "012345") }
    }

    @Test
    fun `verifyEmailOtp rejects anonymous session and signs it out`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery { dataSource.verifyEmailOtp(any(), any()) } returns
            sampleRemoteSession(isAnonymous = true)

        val result = SupabaseAuthRepository(validConfig, dataSource)
            .verifyEmailOtp("student@example.com", "012345")

        assertEquals(AuthResult.Failure(AuthError.AnonymousSessionRejected), result)
        coVerify(exactly = 1) { dataSource.signOut() }
    }

    @Test
    fun `verifyEmailOtp rejects a session without server-confirmed email`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery { dataSource.verifyEmailOtp(any(), any()) } returns
            sampleRemoteSession().copy(emailVerified = false)

        val result = SupabaseAuthRepository(validConfig, dataSource)
            .verifyEmailOtp("student@example.com", "012345")

        assertEquals(AuthResult.Failure(AuthError.EmailNotVerified), result)
        coVerify(exactly = 1) { dataSource.signOut() }
    }

    @Test
    fun `resend signup OTP delegates and maps service failures`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        val repository = SupabaseAuthRepository(validConfig, dataSource)
        assertEquals(
            AuthResult.Success(Unit),
            repository.resendSignupEmailOtp("student@example.com")
        )
        coVerify(exactly = 1) { dataSource.resendSignupEmailOtp("student@example.com") }

        coEvery { dataSource.resendSignupEmailOtp(any()) } throws
            IOException("internal endpoint detail")
        assertEquals(
            AuthResult.Failure(AuthError.NetworkUnavailable),
            repository.resendSignupEmailOtp("student@example.com")
        )
    }

    @Test
    fun `signInWithGoogleIdToken fails closed when Google client ID is not configured`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        val noGoogleConfig = validConfig.copy(googleWebClientId = "")

        val repo = SupabaseAuthRepository(noGoogleConfig, dataSource)
        val result = repo.signInWithGoogleIdToken("id.token.value", "nonce-1")

        assertEquals(AuthResult.Failure(AuthError.GoogleSignInNotConfigured), result)
        coVerify(exactly = 0) { dataSource.signInWithGoogleIdToken(any(), any()) }
    }

    @Test
    fun `signInWithGoogleIdToken delegates when Google client ID is configured`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery {
            dataSource.signInWithGoogleIdToken("id.token.value", "nonce-1")
        } returns sampleRemoteSession()

        val repo = SupabaseAuthRepository(validConfig, dataSource)
        val result = repo.signInWithGoogleIdToken("id.token.value", "nonce-1")

        assertTrue(result is AuthResult.Success)
        coVerify(exactly = 1) { dataSource.signInWithGoogleIdToken("id.token.value", "nonce-1") }
    }

    @Test
    fun `maps network errors without leaking raw exception details`() = runTest {
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns
            MutableStateFlow(RemoteSessionStatus.Unauthenticated)
        coEvery {
            dataSource.signInWithEmail("student@example.com", "ValidPass123!")
        } throws IOException("secret internal host unreachable")

        val repo = SupabaseAuthRepository(validConfig, dataSource)
        val result = repo.signInWithEmail("student@example.com", "ValidPass123!")

        assertEquals(AuthResult.Failure(AuthError.NetworkUnavailable), result)
    }

    @Test
    fun `authState maps anonymous status to Unauthenticated and signs out`() = runTest {
        val statusFlow = MutableStateFlow<RemoteSessionStatus>(RemoteSessionStatus.Loading)
        val dataSource = mockk<SupabaseAuthDataSource>(relaxed = true)
        every { dataSource.sessionStatus } returns statusFlow

        val repo = SupabaseAuthRepository(validConfig, dataSource)
        repo.authState.test {
            assertEquals(AuthState.Loading, awaitItem())

            statusFlow.value = RemoteSessionStatus.Authenticated(
                sampleRemoteSession(isAnonymous = true)
            )
            assertEquals(AuthState.Unauthenticated, awaitItem())
            coVerify(atLeast = 1) { dataSource.signOut() }

            statusFlow.value = RemoteSessionStatus.Authenticated(
                sampleRemoteSession(isAnonymous = false)
            )
            val authed = awaitItem()
            assertTrue(authed is AuthState.Authenticated)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `unconfigured repository fails closed safely`() = runTest {
        val repo = UnconfiguredAuthRepository()

        assertEquals(
            AuthResult.Failure(AuthError.ServiceNotConfigured),
            repo.signInWithEmail("student@example.com", "ValidPass123!")
        )
        assertEquals(
            AuthResult.Failure(AuthError.GoogleSignInNotConfigured),
            repo.signInWithGoogleIdToken("token")
        )
        assertEquals(AuthResult.Success(Unit), repo.signOut())
    }
}
