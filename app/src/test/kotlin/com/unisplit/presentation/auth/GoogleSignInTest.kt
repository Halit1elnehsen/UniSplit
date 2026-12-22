package com.unisplit.presentation.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.auth.CompletePasswordResetUseCase
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.RequestPasswordResetUseCase
import com.unisplit.domain.auth.ResendSignupEmailOtpUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import com.unisplit.domain.auth.VerifyEmailOtpUseCase
import com.unisplit.domain.auth.VerifyPasswordResetOtpUseCase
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
            // 1. Credential Manager throws -> FCM cleanup & Supabase sign-out still run.
            var localCleared = false
            var fcmDeleted = false
            var supabaseSignedOut = false
            assertTrue(
                SignOutCoordinator.executeSignOut(
                    clearLocalSessionImmediately = { localCleared = true },
                    deleteFcmToken = { fcmDeleted = true },
                    clearCredentialState = { throw IllegalStateException("Play Services crashed") },
                    signOutSupabase = { supabaseSignedOut = true },
                    timeoutMs = 100L
                )
            )
            assertTrue(localCleared)
            assertTrue(fcmDeleted)
            assertTrue(supabaseSignedOut)

            // 2. Credential Manager hangs past timeout -> times out and Supabase sign-out runs.
            supabaseSignedOut = false
            val timeoutJob = launch {
                SignOutCoordinator.executeSignOut(
                    clearLocalSessionImmediately = {},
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
                    fetchFcmToken = {
                        delay(5_000L)
                        null
                    },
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
    fun signOutCoordinatorBlocksDoubleClickAndPreservesPendingTokenOnFcmTimeout() = runTest {
        val guard = SignOutInFlightGuard()
        var pendingToken: String? = null
        var signOutCount = 0
        val token = "fcm_token_timeout_0123456789abcdef"

        // Concurrent double-click while FCM unregister hangs past timeoutMs.
        val first = launch {
            assertTrue(
                SignOutCoordinator.executeSignOut(
                    inFlightGuard = guard,
                    clearLocalSessionImmediately = {},
                    cachedPushToken = { token },
                    fetchFcmToken = { token },
                    savePendingUnregisterToken = { pendingToken = it },
                    clearPendingUnregisterToken = { pendingToken = null },
                    unregisterPushToken = {
                        delay(10_000L)
                        true
                    },
                    clearCredentialState = {},
                    signOutSupabase = { signOutCount += 1 },
                    timeoutMs = 100L
                )
            )
        }
        val second = launch {
            assertFalse(
                SignOutCoordinator.executeSignOut(
                    inFlightGuard = guard,
                    clearLocalSessionImmediately = {},
                    clearCredentialState = {},
                    signOutSupabase = { signOutCount += 1 },
                    timeoutMs = 100L
                )
            )
        }
        advanceTimeBy(200L)
        advanceUntilIdle()
        assertTrue(first.isCompleted && second.isCompleted)
        assertEquals(1, signOutCount)
        assertEquals(token, pendingToken)

        // When unregister succeeds cleanly, pending token is cleared.
        assertTrue(
            SignOutCoordinator.executeSignOut(
                inFlightGuard = guard,
                clearLocalSessionImmediately = {},
                cachedPushToken = { token },
                fetchFcmToken = { token },
                savePendingUnregisterToken = { pendingToken = it },
                clearPendingUnregisterToken = { pendingToken = null },
                unregisterPushToken = { true },
                clearCredentialState = {},
                signOutSupabase = { signOutCount += 1 },
                timeoutMs = 100L
            )
        )
        assertNull(pendingToken)
    }

    @Test
    fun signOutIsNotSkippedWhenLoadingAndBlocksConcurrentSignOut() = runTest {
        val repo = FakeGoogleAuthRepository(refreshDelayMs = 5_000L, signOutDelayMs = 200L)
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        val nonce = SecureGoogleSignInNonceGenerator().generate()
        val req = vm.beginGoogleSignIn()!!
        vm.onGoogleCredentialResult(req, GoogleCredentialResult.Success("tok-a", nonce.rawNonce))
        advanceUntilIdle()

        vm.refreshSession()
        assertTrue(vm.state.value.isLoading)

        // Sign-out MUST NOT be skipped because refreshSession() set isLoading == true.
        vm.signOut()
        // Second rapid sign-out click while sign-out is in flight MUST be ignored.
        vm.signOut()
        advanceUntilIdle()

        assertEquals(1, repo.signOutCalls)
        assertEquals(AuthState.Unauthenticated, vm.state.value.authState)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun delayedSignOutDoesNotOverwriteNewlyAuthenticatedAccount() = runTest {
        val repo = FakeGoogleAuthRepository(
            signOutDelayMs = 500L,
            mutateAuthStateOnSignOut = false
        )
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        val sessionA = AuthSession(
            user = AuthUser("user-a", "a@example.edu", true),
            expiresAtEpochSeconds = 1_900_000_000L
        )
        val sessionB = AuthSession(
            user = AuthUser("user-b", "b@example.edu", true),
            expiresAtEpochSeconds = 1_900_000_000L
        )
        repo.authState.value = AuthState.Authenticated(sessionA)
        advanceUntilIdle()

        vm.signOut()
        advanceTimeBy(100L)

        // Account B authenticates before delayed Account A sign-out returns.
        repo.authState.value = AuthState.Authenticated(sessionB)
        advanceUntilIdle()

        val finalState = vm.state.value.authState as AuthState.Authenticated
        assertEquals("user-b", finalState.session.user.id)
    }

    @Test
    fun signOutGuardRemainsHeldUntilSupabaseSignOutCompletes() = runTest {
        val guard = SignOutInFlightGuard()
        var supabaseCalls = 0
        var concurrentAttemptWhileSigningOut = true

        val first = launch {
            assertTrue(
                SignOutCoordinator.executeSignOut(
                    inFlightGuard = guard,
                    clearLocalSessionImmediately = {},
                    clearCredentialState = {},
                    signOutSupabase = {
                        supabaseCalls += 1
                        delay(500L)
                    }
                )
            )
        }

        // Advance past cleanup into the middle of signOutSupabase() suspension.
        advanceTimeBy(100L)
        concurrentAttemptWhileSigningOut = SignOutCoordinator.executeSignOut(
            inFlightGuard = guard,
            clearLocalSessionImmediately = {},
            clearCredentialState = {},
            signOutSupabase = { supabaseCalls += 1 }
        )
        assertFalse(concurrentAttemptWhileSigningOut)
        assertEquals(1, supabaseCalls)

        // Once Supabase sign-out finishes, guard is released for future sign-outs.
        advanceUntilIdle()
        assertTrue(first.isCompleted)
        assertTrue(
            SignOutCoordinator.executeSignOut(
                inFlightGuard = guard,
                clearLocalSessionImmediately = {},
                clearCredentialState = {},
                signOutSupabase = { supabaseCalls += 1 }
            )
        )
        assertEquals(2, supabaseCalls)
    }

    @Test
    fun earlyAuthenticatedEmissionDuringGoogleSignInDoesNotLeaveIsLoadingStuck() = runTest {
        val repo = FakeGoogleAuthRepository(emitAuthenticatedBeforeReturnDelayMs = 200L)
        val vm = createViewModel(repo, googleConfigured = true)
        advanceUntilIdle()

        val nonce = SecureGoogleSignInNonceGenerator().generate()
        val req = vm.beginGoogleSignIn()!!
        assertTrue(vm.state.value.isLoading)

        vm.onGoogleCredentialResult(
            req,
            GoogleCredentialResult.Success("tok-early", nonce.rawNonce)
        )
        // Advance to trigger early authState Authenticated emission before signInWithGoogle returns
        advanceTimeBy(50L)
        assertTrue(vm.state.value.authState is AuthState.Authenticated)
        assertFalse(vm.state.value.isLoading)

        // Complete the remaining delay of signInWithGoogle() and confirm isLoading stays false.
        advanceUntilIdle()
        assertTrue(vm.state.value.authState is AuthState.Authenticated)
        assertFalse(vm.state.value.isLoading)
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
                resendSignupEmailOtp = ResendSignupEmailOtpUseCase(repo),
                requestPasswordReset = RequestPasswordResetUseCase(repo),
                verifyPasswordResetOtp = VerifyPasswordResetOtpUseCase(repo),
                completePasswordReset = CompletePasswordResetUseCase(repo)
            ),
            isGoogleSignInConfigured = googleConfigured
        )

    private class FakeGoogleAuthRepository(
        private val cancelOnGoogleExchange: Boolean = false,
        private val refreshDelayMs: Long = 0L,
        private val signOutDelayMs: Long = 0L,
        private val mutateAuthStateOnSignOut: Boolean = true,
        private val emitAuthenticatedBeforeReturnDelayMs: Long = 0L
    ) : AuthRepository {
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
            if (emitAuthenticatedBeforeReturnDelayMs > 0L) {
                delay(emitAuthenticatedBeforeReturnDelayMs)
            }
            return AuthResult.Success(session)
        }

        override suspend fun refreshSession(): AuthResult<AuthSession> {
            refreshCalls += 1
            if (refreshDelayMs > 0L) delay(refreshDelayMs)
            val current = (authState.value as? AuthState.Authenticated)?.session
                ?: return AuthResult.Failure(AuthError.SessionExpired)
            return AuthResult.Success(current)
        }

        override suspend fun signOut(): AuthResult<Unit> {
            signOutCalls += 1
            if (signOutDelayMs > 0L) delay(signOutDelayMs)
            if (mutateAuthStateOnSignOut) {
                authState.value = AuthState.Unauthenticated
            }
            return AuthResult.Success(Unit)
        }
    }
}
