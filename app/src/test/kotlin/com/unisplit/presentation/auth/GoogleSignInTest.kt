package com.unisplit.presentation.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.ResendSignupEmailOtpUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import com.unisplit.domain.auth.VerifyEmailOtpUseCase
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleSignInTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun nonceGeneratorProducesDistinct256BitRawNoncesWithExactSha256Hash() {
        val generator = SecureGoogleSignInNonceGenerator()
        val first = generator.generate()
        val second = generator.generate()

        assertEquals(64, first.rawNonce.length)
        assertEquals(64, first.hashedNonce.length)
        assertNotEquals(first.rawNonce, second.rawNonce)
        assertNotEquals(first.rawNonce, first.hashedNonce)

        val expectedHash = MessageDigest.getInstance("SHA-256")
            .digest(first.rawNonce.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
        assertEquals(expectedHash, first.hashedNonce)
    }

    @Test
    fun googleSignInHandlesDoubleClickCancellationNetworkErrorBlankNonceAndAccountSwitch() =
        runTest {
            val repo = FakeGoogleAuthRepository()
            val vm = createViewModel(repo, googleConfigured = true)
            advanceUntilIdle()

            // Double-click guard: first call acquires loading state, second is ignored.
            assertTrue(vm.onGoogleSignInStarted())
            assertTrue(vm.state.value.isLoading)
            assertFalse(vm.onGoogleSignInStarted())

            // User cancels Google sheet -> loading clears, cancelled error set, retry allowed.
            vm.onGoogleCredentialResult(GoogleCredentialResult.Cancelled)
            assertFalse(vm.state.value.isLoading)
            assertEquals(AuthError.GoogleSignInCancelled, vm.state.value.error)

            // Network error -> loading clears, NetworkUnavailable set.
            assertTrue(vm.onGoogleSignInStarted())
            vm.onGoogleCredentialResult(GoogleCredentialResult.NetworkError)
            assertFalse(vm.state.value.isLoading)
            assertEquals(AuthError.NetworkUnavailable, vm.state.value.error)

            // Blank nonce must be rejected (never bypass nonce verification).
            assertTrue(vm.onGoogleSignInStarted())
            vm.onGoogleCredentialResult(GoogleCredentialResult.Success("valid.id.token", "   "))
            advanceUntilIdle()
            assertFalse(vm.state.value.isLoading)
            assertEquals(AuthError.InvalidCredentials, vm.state.value.error)
            assertTrue(repo.googleCalls.isEmpty())

            // Account A signs in with valid token + rawNonce.
            val nonceA = SecureGoogleSignInNonceGenerator().generate()
            assertTrue(vm.onGoogleSignInStarted())
            vm.onGoogleCredentialResult(
                GoogleCredentialResult.Success("google-id-token-a", nonceA.rawNonce)
            )
            advanceUntilIdle()
            assertFalse(vm.state.value.isLoading)
            assertNull(vm.state.value.error)
            assertEquals("google-id-token-a" to nonceA.rawNonce, repo.googleCalls.last())
            val authA = vm.state.value.authState as AuthState.Authenticated
            assertEquals("user-a", authA.session.user.id)

            // Session refresh succeeds.
            vm.refreshSession()
            advanceUntilIdle()
            assertEquals(1, repo.refreshCalls)

            // Sign out clears session cleanly.
            vm.signOut()
            advanceUntilIdle()
            assertEquals(AuthState.Unauthenticated, vm.state.value.authState)
            assertEquals(1, repo.signOutCalls)

            // Account B signs in with a fresh nonce.
            repo.nextUserId = "user-b"
            val nonceB = SecureGoogleSignInNonceGenerator().generate()
            assertTrue(vm.onGoogleSignInStarted())
            vm.onGoogleCredentialResult(
                GoogleCredentialResult.Success("google-id-token-b", nonceB.rawNonce)
            )
            advanceUntilIdle()
            val authB = vm.state.value.authState as AuthState.Authenticated
            assertEquals("user-b", authB.session.user.id)
            assertEquals("google-id-token-b" to nonceB.rawNonce, repo.googleCalls.last())
        }

    @Test
    fun googleSignInBlocksWhenWebClientIdNotConfigured() = runTest {
        val repo = FakeGoogleAuthRepository()
        val vm = createViewModel(repo, googleConfigured = false)
        advanceUntilIdle()

        assertFalse(vm.onGoogleSignInStarted())
        assertEquals(AuthError.GoogleSignInNotConfigured, vm.state.value.error)
        assertTrue(repo.googleCalls.isEmpty())
    }

    private fun createViewModel(repo: AuthRepository, googleConfigured: Boolean): AuthViewModel =
        AuthViewModel(
            useCases = AuthUseCases(
                observeAuthState = ObserveAuthStateUseCase(repo),
                signUpWithEmail = SignUpWithEmailUseCase(repo),
                signInWithEmail = SignInWithEmailUseCase(repo),
                signInWithGoogle = SignInWithGoogleUseCase(repo),
                signOut = SignOutUseCase(repo),
                refreshSession = RefreshSessionUseCase(repo),
                verifyEmailOtp = VerifyEmailOtpUseCase(repo),
                resendSignupEmailOtp = ResendSignupEmailOtpUseCase(repo)
            ),
            isGoogleSignInConfigured = googleConfigured
        )

    private class FakeGoogleAuthRepository : AuthRepository {
        override val authState = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
        val googleCalls = mutableListOf<Pair<String, String?>>()
        var refreshCalls = 0
        var signOutCalls = 0
        var nextUserId = "user-a"

        override suspend fun signUpWithEmail(
            email: String,
            password: String,
            displayName: String
        ): AuthResult<AuthState> = AuthResult.Failure(AuthError.Unknown)

        override suspend fun signInWithEmail(
            email: String,
            password: String
        ): AuthResult<AuthSession> = AuthResult.Failure(AuthError.Unknown)

        override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> =
            AuthResult.Failure(AuthError.Unknown)

        override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> =
            AuthResult.Failure(AuthError.Unknown)

        override suspend fun signInWithGoogleIdToken(
            idToken: String,
            rawNonce: String?
        ): AuthResult<AuthSession> {
            googleCalls += idToken to rawNonce
            val session = AuthSession(
                user = AuthUser(
                    id = nextUserId,
                    email = "$nextUserId@example.edu",
                    emailVerified = true
                ),
                expiresAtEpochSeconds = 1_900_000_000L
            )
            authState.value = AuthState.Authenticated(session)
            return AuthResult.Success(session)
        }

        override suspend fun refreshSession(): AuthResult<AuthSession> {
            refreshCalls += 1
            val current = (authState.value as? AuthState.Authenticated)?.session
                ?: return AuthResult.Failure(AuthError.SessionExpired)
            return AuthResult.Success(current)
        }

        override suspend fun signOut(): AuthResult<Unit> {
            signOutCalls += 1
            authState.value = AuthState.Unauthenticated
            return AuthResult.Success(Unit)
        }
    }
}
