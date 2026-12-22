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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
    fun toStringRedactsIdTokenAndNonceValues() {
        val nonce = SecureGoogleSignInNonceGenerator().generate()
        val nonceText = nonce.toString()
        assertFalse(nonceText.contains(nonce.rawNonce))
        assertFalse(nonceText.contains(nonce.hashedNonce))
        assertTrue(nonceText.contains("REDACTED"))

        val secretToken = "eyJhbGciOiJSUzI1NiJ9.secret-payload.signature"
        val result = GoogleCredentialResult.Success(
            idToken = secretToken,
            rawNonce = nonce.rawNonce
        )
        val resultText = result.toString()
        assertFalse(resultText.contains(secretToken))
        assertFalse(resultText.contains(nonce.rawNonce))
        assertTrue(resultText.contains("REDACTED"))
    }

    @Test
    fun signOutCoordinatorAlwaysSignsOutSupabaseOnCredentialErrorTimeoutAndCancellation() =
        runTest {
            // 1. Credential Manager throws an unexpected error -> FCM cleanup & Supabase sign-out still run.
            var localCleared = false
            var fcmCleaned = false
            var supabaseSignedOut = false
            SignOutCoordinator.executeSignOut(
                clearLocalSessionImmediately = { localCleared = true },
                cleanupFcmPushToken = { fcmCleaned = true },
                clearCredentialState = { throw IllegalStateException("Play Services crashed") },
                signOutSupabase = { supabaseSignedOut = true },
                timeoutMs = 100L
            )
            assertTrue(localCleared)
            assertTrue(fcmCleaned)
            assertTrue(supabaseSignedOut)

            // 2. Credential Manager hangs past timeout -> times out safely and Supabase sign-out still runs.
            supabaseSignedOut = false
            val timeoutJob = launch {
                SignOutCoordinator.executeSignOut(
                    clearLocalSessionImmediately = {},
                    cleanupFcmPushToken = {},
                    clearCredentialState = { delay(10_000L) },
                    signOutSupabase = { supabaseSignedOut = true },
                    timeoutMs = 100L
                )
            }
            advanceTimeBy(200L)
            advanceUntilIdle()
            assertTrue(timeoutJob.isCompleted)
            assertTrue(supabaseSignedOut)

            // 3. Coroutine cancelled during cleanup -> finally still triggers Supabase sign-out.
            localCleared = false
            supabaseSignedOut = false
            val cancelJob = launch {
                SignOutCoordinator.executeSignOut(
                    clearLocalSessionImmediately = { localCleared = true },
                    cleanupFcmPushToken = { delay(5_000L) },
                    clearCredentialState = {},
                    signOutSupabase = { supabaseSignedOut = true },
                    timeoutMs = 10_000L
                )
            }
            advanceTimeBy(10L)
            cancelJob.cancel(CancellationException("Activity destroyed"))
            advanceUntilIdle()
            assertTrue(localCleared)
            assertTrue(supabaseSignedOut)
        }

    @Test
    fun googleSignInEnforcesSingleRequestAndRejectsStaleDuplicates() = runTest {
        val repo = FakeGoogleAuthRepository()
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        // Single active request guard: second call while in-flight returns null.
        val req1 = vm.beginGoogleSignIn()
        assertNotNull(req1)
        assertTrue(vm.state.value.isLoading)
        assertNull(vm.beginGoogleSignIn())

        // Stale/wrong requestId is ignored without clearing loading or mutating authState.
        val nonceA = SecureGoogleSignInNonceGenerator().generate()
        vm.onGoogleCredentialResult(
            req1!! + 99L,
            GoogleCredentialResult.Success("stale-token", nonceA.rawNonce)
        )
        advanceUntilIdle()
        assertTrue(vm.state.value.isLoading)
        assertTrue(repo.googleCalls.isEmpty())

        // Cancelling req1 clears loading and sets GoogleSignInCancelled.
        vm.onGoogleCredentialResult(req1, GoogleCredentialResult.Cancelled)
        assertFalse(vm.state.value.isLoading)
        assertEquals(AuthError.GoogleSignInCancelled, vm.state.value.error)

        // Duplicate delivery for already-finished req1 is rejected.
        vm.onGoogleCredentialResult(
            req1,
            GoogleCredentialResult.Success("duplicate-token", nonceA.rawNonce)
        )
        advanceUntilIdle()
        assertTrue(repo.googleCalls.isEmpty())
    }

    @Test
    fun googleSignInBlocksNonceLessPathsAndSupportsRefreshSignOutAndAccountSwitch() = runTest {
        val repo = FakeGoogleAuthRepository()
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        // Nonce-less alternative entry paths fail closed with InvalidCredentials.
        vm.onGoogleIdTokenReceived("valid.id.token", null)
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
        assertEquals(AuthError.InvalidCredentials, vm.state.value.error)
        assertTrue(repo.googleCalls.isEmpty())

        vm.onGoogleIdTokenReceived("valid.id.token", "   ")
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
        assertEquals(AuthError.InvalidCredentials, vm.state.value.error)
        assertTrue(repo.googleCalls.isEmpty())

        // Domain use case also rejects null/blank nonce directly.
        val useCase = SignInWithGoogleUseCase(repo)
        assertEquals(
            AuthResult.Failure(AuthError.InvalidCredentials),
            useCase("valid.id.token", null)
        )
        assertTrue(repo.googleCalls.isEmpty())

        // Valid Account A login -> refresh -> sign-out -> Account B login.
        val nonceA = SecureGoogleSignInNonceGenerator().generate()
        val req2 = vm.beginGoogleSignIn()!!
        vm.onGoogleCredentialResult(
            req2,
            GoogleCredentialResult.Success("google-id-token-a", nonceA.rawNonce)
        )
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
        assertEquals("google-id-token-a" to nonceA.rawNonce, repo.googleCalls.last())
        assertEquals(
            "user-a",
            (vm.state.value.authState as AuthState.Authenticated).session.user.id
        )

        vm.refreshSession()
        advanceUntilIdle()
        assertEquals(1, repo.refreshCalls)

        vm.signOut()
        advanceUntilIdle()
        assertEquals(AuthState.Unauthenticated, vm.state.value.authState)
        assertEquals(1, repo.signOutCalls)

        repo.nextUserId = "user-b"
        val nonceB = SecureGoogleSignInNonceGenerator().generate()
        val req3 = vm.beginGoogleSignIn()!!
        vm.onGoogleCredentialResult(
            req3,
            GoogleCredentialResult.Success("google-id-token-b", nonceB.rawNonce)
        )
        advanceUntilIdle()
        assertEquals(
            "user-b",
            (vm.state.value.authState as AuthState.Authenticated).session.user.id
        )
        assertEquals("google-id-token-b" to nonceB.rawNonce, repo.googleCalls.last())
    }

    @Test
    fun googleSignInClearsLoadingInFinallyWhenCancelledMidExchange() = runTest {
        val repo = FakeGoogleAuthRepository(cancelOnGoogleExchange = true)
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        val nonce = SecureGoogleSignInNonceGenerator().generate()
        val reqId = vm.beginGoogleSignIn()!!
        vm.onGoogleCredentialResult(
            reqId,
            GoogleCredentialResult.Success("token-cancel", nonce.rawNonce)
        )
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun googleSignInBlocksWhenWebClientIdNotConfigured() = runTest {
        val repo = FakeGoogleAuthRepository()
        val vm = createViewModel(repo, googleConfigured = false)
        advanceUntilIdle()

        assertNull(vm.beginGoogleSignIn())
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

    private class FakeGoogleAuthRepository(private val cancelOnGoogleExchange: Boolean = false) :
        AuthRepository {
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
            if (cancelOnGoogleExchange) {
                throw CancellationException("Simulated exchange cancellation")
            }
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
