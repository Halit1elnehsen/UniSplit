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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        repo: TestAuthRepository,
        googleConfigured: Boolean = false
    ): AuthViewModel = AuthViewModel(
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

    @Test
    fun `signIn success animation starts after backend success and then authenticates`() =
        runTest(testDispatcher) {
            val gate = CompletableDeferred<AuthResult<AuthSession>>()
            val repo = TestAuthRepository(signInGate = gate)
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onEmailChanged("student@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            runCurrent()

            assertFalse(viewModel.state.value.passwordSuccess)
            assertTrue(viewModel.state.value.isLoading)
            assertTrue(viewModel.state.value.authState is AuthState.Unauthenticated)

            gate.complete(
                AuthResult.Success(
                    AuthSession(
                        AuthUser("user", "student@example.com", true),
                        1_900_000_000L
                    )
                )
            )
            runCurrent()

            assertTrue(viewModel.state.value.passwordSuccess)
            assertTrue(viewModel.state.value.isLoading)
            assertTrue(viewModel.state.value.authState is AuthState.Unauthenticated)

            advanceTimeBy(850)
            runCurrent()

            val state = viewModel.state.value
            assertFalse(state.isLoading)
            assertNull(state.error)
            assertEquals("", state.password)
            assertFalse(state.passwordSuccess)
            assertTrue(state.authState is AuthState.Authenticated)
        }

    @Test
    fun `submitEmailAuth blocks double tap while request is in flight`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<AuthResult<AuthSession>>()
        val repo = TestAuthRepository(signInGate = gate)
        val viewModel = createViewModel(repo)
        advanceUntilIdle()

        viewModel.onEmailChanged("student@example.com")
        viewModel.onPasswordChanged("ValidPass123!")
        viewModel.submitEmailAuth()
        viewModel.submitEmailAuth()
        advanceUntilIdle()

        assertEquals(1, repo.signInCalls)
        assertTrue(viewModel.state.value.isLoading)

        gate.complete(AuthResult.Failure(AuthError.InvalidCredentials))
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertEquals(AuthError.InvalidCredentials, viewModel.state.value.error)
        assertEquals("ValidPass123!".length, viewModel.state.value.failedPasswordLength)
        assertEquals("", viewModel.state.value.password)

        viewModel.onPasswordErrorAnimationComplete()

        assertEquals("", viewModel.state.value.password)
        assertEquals(0, viewModel.state.value.failedPasswordLength)
    }

    @Test
    fun `network sign in failure preserves password and does not mark invalid credentials`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository(
                signInResult = AuthResult.Failure(AuthError.NetworkUnavailable)
            )
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onEmailChanged("student@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            advanceUntilIdle()

            assertEquals(AuthError.NetworkUnavailable, viewModel.state.value.error)
            assertEquals("ValidPass123!", viewModel.state.value.password)
            assertEquals(0, viewModel.state.value.failedPasswordLength)
            assertFalse(viewModel.state.value.passwordSuccess)
        }

    @Test
    fun `sign in cancellation clears in flight state and allows auth state updates`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository(cancelAt = AuthRequestCancellation.SIGN_IN)
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onEmailChanged("student@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            runCurrent()

            assertFalse(viewModel.state.value.isLoading)
            repo.emitAuthState(
                AuthState.Authenticated(
                    AuthSession(AuthUser("user", "student@example.com", true), 1_900_000_000L)
                )
            )
            runCurrent()

            assertTrue(viewModel.state.value.authState is AuthState.Authenticated)
        }

    @Test
    fun `OTP verification cancellation clears in flight state and allows auth state updates`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository(cancelAt = AuthRequestCancellation.OTP_VERIFICATION)
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onEmailChanged("student@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("ValidPass123!")
            viewModel.onDisplayNameChanged("Student")
            viewModel.submitEmailAuth()
            advanceUntilIdle()
            viewModel.onVerificationCodeChanged("123456")
            viewModel.verifyEmailOtp()
            runCurrent()

            assertFalse(viewModel.state.value.isLoading)
            repo.emitAuthState(
                AuthState.Authenticated(
                    AuthSession(AuthUser("user", "student@example.com", true), 1_900_000_000L)
                )
            )
            runCurrent()

            assertTrue(viewModel.state.value.authState is AuthState.Authenticated)
        }

    @Test
    fun `signUp mode sets awaiting verification state and clears password`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onDisplayNameChanged("Student Name")
            viewModel.onEmailChanged("newuser@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals("", state.password)
            assertEquals("", state.passwordConfirmation)
            assertEquals("", state.displayName)
            assertEquals(
                AuthState.AwaitingEmailVerification("newuser@example.com"),
                state.authState
            )
        }

    @Test
    fun `signup starts resend countdown and OTP input accepts six ASCII digits`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            runCurrent()
            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onDisplayNameChanged("Student Name")
            viewModel.onEmailChanged("newuser@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            runCurrent()

            assertEquals(60, viewModel.state.value.resendCooldownSeconds)
            viewModel.onVerificationCodeChanged("12a345678")
            assertEquals("123456", viewModel.state.value.verificationCode)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(59, viewModel.state.value.resendCooldownSeconds)
        }

    @Test
    fun `verification waits for success animation and then authenticates`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            runCurrent()
            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onDisplayNameChanged("Student Name")
            viewModel.onEmailChanged("newuser@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            runCurrent()
            viewModel.onVerificationCodeChanged("012345")
            viewModel.verifyEmailOtp()
            runCurrent()

            assertTrue(viewModel.state.value.verificationSuccess)
            assertTrue(viewModel.state.value.authState is AuthState.AwaitingEmailVerification)
            advanceTimeBy(850)
            runCurrent()
            assertTrue(viewModel.state.value.authState is AuthState.Authenticated)
            assertFalse(viewModel.state.value.verificationSuccess)
            assertEquals(1, repo.verifyCalls)
        }

    @Test
    fun `invalid OTP reports error and increments shake sequence`() = runTest(testDispatcher) {
        val repo =
            TestAuthRepository(otpResult = AuthResult.Failure(AuthError.InvalidVerificationCode))
        val viewModel = createViewModel(repo)
        runCurrent()
        viewModel.onModeChanged(AuthFormMode.SIGN_UP)
        viewModel.onDisplayNameChanged("Student Name")
        viewModel.onEmailChanged("newuser@example.com")
        viewModel.onPasswordChanged("ValidPass123!")
        viewModel.onPasswordConfirmationChanged("ValidPass123!")
        viewModel.submitEmailAuth()
        runCurrent()
        viewModel.onVerificationCodeChanged("123456")
        viewModel.verifyEmailOtp()
        runCurrent()

        assertEquals(AuthError.InvalidVerificationCode, viewModel.state.value.error)
        assertEquals(1, viewModel.state.value.verificationErrorSequence)
        assertTrue(viewModel.state.value.authState is AuthState.AwaitingEmailVerification)
    }

    @Test
    fun `incomplete OTP reports local error and increments shake sequence without backend call`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            runCurrent()
            startSignUp(viewModel)
            runCurrent()

            viewModel.verifyEmailOtp()
            runCurrent()

            assertEquals(AuthError.InvalidVerificationCode, viewModel.state.value.error)
            assertEquals(1, viewModel.state.value.verificationErrorSequence)
            assertEquals(0, repo.verifyCalls)
        }

    @Test
    fun `OTP network failure does not trigger invalid code shake`() = runTest(testDispatcher) {
        val repo = TestAuthRepository(
            otpResult = AuthResult.Failure(AuthError.NetworkUnavailable)
        )
        val viewModel = createViewModel(repo)
        runCurrent()
        startSignUp(viewModel)
        runCurrent()
        viewModel.onVerificationCodeChanged("123456")

        viewModel.verifyEmailOtp()
        runCurrent()

        assertEquals(AuthError.NetworkUnavailable, viewModel.state.value.error)
        assertEquals(0, viewModel.state.value.verificationErrorSequence)
        assertEquals("123456", viewModel.state.value.verificationCode)
    }

    @Test
    fun `resend is disabled during cooldown and starts cooldown after success`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            runCurrent()
            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onDisplayNameChanged("Student Name")
            viewModel.onEmailChanged("newuser@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            runCurrent()
            viewModel.resendVerificationEmail()
            runCurrent()
            assertEquals(0, repo.resendCalls)

            advanceTimeBy(60_000)
            runCurrent()
            viewModel.resendVerificationEmail()
            runCurrent()
            assertEquals(1, repo.resendCalls)
            assertEquals(60, viewModel.state.value.resendCooldownSeconds)
            assertTrue(viewModel.state.value.resendConfirmationVisible)
        }

    @Test
    fun `signUp rejects mismatched passwords without calling repository`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onModeChanged(AuthFormMode.SIGN_UP)
            viewModel.onDisplayNameChanged("Student Name")
            viewModel.onEmailChanged("newuser@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.onPasswordConfirmationChanged("DifferentPass123!")
            viewModel.submitEmailAuth()
            advanceUntilIdle()

            assertEquals(0, repo.signUpCalls)
            assertEquals(AuthError.PasswordConfirmationMismatch, viewModel.state.value.error)
        }

    @Test
    fun `signOut clears sensitive inputs and returns to unauthenticated`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo)
            advanceUntilIdle()

            viewModel.onEmailChanged("student@example.com")
            viewModel.onPasswordChanged("ValidPass123!")
            viewModel.submitEmailAuth()
            advanceUntilIdle()

            viewModel.signOut()
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals("", state.email)
            assertEquals("", state.password)
            assertNull(state.error)
            assertEquals(AuthState.Unauthenticated, state.authState)
        }

    @Test
    fun `signOut clears OTP state and cancels resend countdown`() = runTest(testDispatcher) {
        val repo = TestAuthRepository(
            otpResult = AuthResult.Failure(AuthError.InvalidVerificationCode)
        )
        val viewModel = createViewModel(repo)
        runCurrent()
        startSignUp(viewModel)
        runCurrent()

        advanceTimeBy(60_000)
        runCurrent()
        viewModel.resendVerificationEmail()
        runCurrent()
        assertTrue(viewModel.state.value.resendConfirmationVisible)
        viewModel.onVerificationCodeChanged("123456")
        viewModel.verifyEmailOtp()
        runCurrent()
        assertEquals(1, viewModel.state.value.verificationErrorSequence)

        viewModel.signOut()
        runCurrent()

        assertOtpStateCleared(viewModel.state.value)
        advanceTimeBy(60_000)
        runCurrent()
        assertOtpStateCleared(viewModel.state.value)
    }

    @Test
    fun `late resend response cannot restore OTP state after signOut`() = runTest(testDispatcher) {
        val resendGate = CompletableDeferred<AuthResult<Unit>>()
        val repo = TestAuthRepository(resendGate = resendGate)
        val viewModel = createViewModel(repo)
        runCurrent()
        startSignUp(viewModel)
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()

        viewModel.resendVerificationEmail()
        runCurrent()
        assertTrue(viewModel.state.value.isResendingVerification)
        viewModel.onVerificationCodeChanged("123456")
        viewModel.signOut()
        runCurrent()
        assertOtpStateCleared(viewModel.state.value)

        resendGate.complete(AuthResult.Success(Unit))
        advanceUntilIdle()
        assertOtpStateCleared(viewModel.state.value)
    }

    @Test
    fun `google sign in surfaces GoogleSignInNotConfigured when disabled`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo, googleConfigured = false)
            advanceUntilIdle()

            viewModel.onGoogleIdTokenReceived("synthetic.id.token")
            advanceUntilIdle()

            assertEquals(AuthError.GoogleSignInNotConfigured, viewModel.state.value.error)
        }

    private fun startSignUp(viewModel: AuthViewModel) {
        viewModel.onModeChanged(AuthFormMode.SIGN_UP)
        viewModel.onDisplayNameChanged("Student Name")
        viewModel.onEmailChanged("newuser@example.com")
        viewModel.onPasswordChanged("ValidPass123!")
        viewModel.onPasswordConfirmationChanged("ValidPass123!")
        viewModel.submitEmailAuth()
    }

    private fun assertOtpStateCleared(state: AuthUiState) {
        assertEquals("", state.verificationCode)
        assertEquals(0, state.resendCooldownSeconds)
        assertFalse(state.isResendingVerification)
        assertFalse(state.resendConfirmationVisible)
        assertEquals(0, state.verificationErrorSequence)
        assertFalse(state.verificationSuccess)
    }
}

private enum class AuthRequestCancellation {
    SIGN_IN,
    OTP_VERIFICATION
}

private class TestAuthRepository(
    private val signInGate: CompletableDeferred<AuthResult<AuthSession>>? = null,
    private val cancelAt: AuthRequestCancellation? = null,
    private val signInResult: AuthResult<AuthSession> = AuthResult.Success(
        AuthSession(AuthUser("user", "student@example.com", true), 1_900_000_000L)
    ),
    private val otpResult: AuthResult<AuthSession> = AuthResult.Success(
        AuthSession(AuthUser("user", "newuser@example.com", true), 1_900_000_000L)
    ),
    private val resendResult: AuthResult<Unit> = AuthResult.Success(Unit),
    private val resendGate: CompletableDeferred<AuthResult<Unit>>? = null
) : AuthRepository {
    private val stateFlow = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    override val authState: Flow<AuthState> = stateFlow
    var signInCalls = 0
    var signUpCalls = 0
    var verifyCalls = 0
    var resendCalls = 0

    fun emitAuthState(authState: AuthState) {
        stateFlow.value = authState
    }

    private fun sampleSession(email: String) = AuthSession(
        user = AuthUser(
            id = "00000000-0000-4000-8000-000000000001",
            email = email,
            emailVerified = true
        ),
        expiresAtEpochSeconds = 1_900_000_000L
    )

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState> {
        signUpCalls++
        val next = AuthState.AwaitingEmailVerification(email)
        stateFlow.value = next
        return AuthResult.Success(next)
    }

    override suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession> {
        signInCalls++
        if (cancelAt == AuthRequestCancellation.SIGN_IN) {
            throw CancellationException("simulated sign-in cancellation")
        }
        if (signInGate != null) {
            return signInGate.await()
        }
        if (signInResult is AuthResult.Success) {
            stateFlow.value = AuthState.Authenticated(signInResult.value)
        }
        return signInResult
    }

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> {
        verifyCalls++
        if (cancelAt == AuthRequestCancellation.OTP_VERIFICATION) {
            throw CancellationException("simulated OTP verification cancellation")
        }
        if (otpResult is AuthResult.Success) {
            stateFlow.value =
                AuthState.Authenticated(otpResult.value)
        }
        return otpResult
    }

    override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> {
        resendCalls++
        if (resendGate != null) return resendGate.await()
        return resendResult
    }

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): AuthResult<AuthSession> = AuthResult.Failure(AuthError.GoogleSignInNotConfigured)

    override suspend fun refreshSession(): AuthResult<AuthSession> {
        val session = sampleSession("student@example.com")
        stateFlow.value = AuthState.Authenticated(session)
        return AuthResult.Success(session)
    }

    override suspend fun signOut(): AuthResult<Unit> {
        stateFlow.value = AuthState.Unauthenticated
        return AuthResult.Success(Unit)
    }
}
