package com.unisplit.presentation.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.auth.ObserveAuthStateUseCase
import com.unisplit.domain.auth.RefreshSessionUseCase
import com.unisplit.domain.auth.SignInWithEmailUseCase
import com.unisplit.domain.auth.SignInWithGoogleUseCase
import com.unisplit.domain.auth.SignOutUseCase
import com.unisplit.domain.auth.SignUpWithEmailUseCase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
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
            refreshSession = RefreshSessionUseCase(repo)
        ),
        isGoogleSignInConfigured = googleConfigured
    )

    @Test
    fun `signInWithEmail succeeds and clears password from UI state`() = runTest(testDispatcher) {
        val repo = TestAuthRepository()
        val viewModel = createViewModel(repo)
        advanceUntilIdle()

        viewModel.onEmailChanged("student@example.com")
        viewModel.onPasswordChanged("ValidPass123!")
        viewModel.submitEmailAuth()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.isLoading)
        assertNull(state.error)
        assertEquals("", state.password)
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
    fun `google sign in surfaces GoogleSignInNotConfigured when disabled`() =
        runTest(testDispatcher) {
            val repo = TestAuthRepository()
            val viewModel = createViewModel(repo, googleConfigured = false)
            advanceUntilIdle()

            viewModel.onGoogleIdTokenReceived("synthetic.id.token")
            advanceUntilIdle()

            assertEquals(AuthError.GoogleSignInNotConfigured, viewModel.state.value.error)
        }
}

private class TestAuthRepository(
    private val signInGate: CompletableDeferred<AuthResult<AuthSession>>? = null
) : AuthRepository {
    private val stateFlow = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    override val authState: Flow<AuthState> = stateFlow
    var signInCalls = 0
    var signUpCalls = 0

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
        if (signInGate != null) {
            return signInGate.await()
        }
        val session = sampleSession(email)
        stateFlow.value = AuthState.Authenticated(session)
        return AuthResult.Success(session)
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
