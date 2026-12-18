package com.unisplit.domain.auth

import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthUseCasesTest {
    @Test
    fun `signUpWithEmail validates before calling repository and normalizes email`() = runTest {
        val fakeRepo = FakeAuthRepository()
        val useCase = SignUpWithEmailUseCase(fakeRepo)

        val invalidResult = useCase("Student Name", "bad-email", "ValidPass123!")
        assertEquals(AuthResult.Failure(AuthError.InvalidEmail), invalidResult)
        assertFalse(fakeRepo.signUpCalled)

        val weakResult = useCase("Student Name", "user@example.com", "1234")
        assertEquals(AuthResult.Failure(AuthError.WeakPassword), weakResult)
        assertFalse(fakeRepo.signUpCalled)

        val invalidName = useCase("student@example.com", "user@example.com", "ValidPass123!")
        assertEquals(AuthResult.Failure(AuthError.InvalidDisplayName), invalidName)
        assertFalse(fakeRepo.signUpCalled)

        val validResult = useCase("  Student   Name ", "  User@Example.COM ", "ValidPass123!")
        assertTrue(validResult is AuthResult.Success)
        assertTrue(fakeRepo.signUpCalled)
        assertEquals("user@example.com", fakeRepo.lastEmail)
        assertEquals("Student Name", fakeRepo.lastDisplayName)
    }

    @Test
    fun `signInWithEmail rejects invalid email or empty password before repository call`() =
        runTest {
            val fakeRepo = FakeAuthRepository()
            val useCase = SignInWithEmailUseCase(fakeRepo)

            assertEquals(
                AuthResult.Failure(AuthError.InvalidEmail),
                useCase("invalid", "ValidPass123!")
            )
            assertEquals(
                AuthResult.Failure(AuthError.InvalidCredentials),
                useCase("user@example.com", "   ")
            )
            assertFalse(fakeRepo.signInCalled)

            val result = useCase("  User@Example.COM ", "ValidPass123!")
            assertTrue(result is AuthResult.Success)
            assertTrue(fakeRepo.signInCalled)
            assertEquals("user@example.com", fakeRepo.lastEmail)
        }

    @Test
    fun `verifyEmailOtp validates code and normalized email before delegating`() = runTest {
        val fakeRepo = FakeAuthRepository()
        val useCase = VerifyEmailOtpUseCase(fakeRepo)
        assertEquals(
            AuthResult.Failure(AuthError.InvalidVerificationCode),
            useCase("student@example.com", "12345")
        )
        assertEquals(
            AuthResult.Failure(AuthError.InvalidEmail),
            useCase("invalid-email", "123456")
        )
        assertTrue(useCase("Student@Example.com", "012345") is AuthResult.Success)
        assertEquals("student@example.com", fakeRepo.lastEmail)
    }

    @Test
    fun `resendSignupEmailOtp validates email before delegating`() = runTest {
        val fakeRepo = FakeAuthRepository()
        val useCase = ResendSignupEmailOtpUseCase(fakeRepo)
        assertEquals(AuthResult.Failure(AuthError.InvalidEmail), useCase("bad"))
        assertEquals(AuthResult.Success(Unit), useCase("Student@Example.com"))
        assertEquals("student@example.com", fakeRepo.lastEmail)
    }

    @Test
    fun `signInWithGoogle rejects blank token and delegates valid token`() = runTest {
        val fakeRepo = FakeAuthRepository()
        val useCase = SignInWithGoogleUseCase(fakeRepo)

        assertEquals(AuthResult.Failure(AuthError.InvalidCredentials), useCase("   "))
        assertFalse(fakeRepo.googleSignInCalled)

        val result = useCase("  header.payload.signature  ", "nonce-123")
        assertTrue(result is AuthResult.Success)
        assertTrue(fakeRepo.googleSignInCalled)
        assertEquals("header.payload.signature", fakeRepo.lastGoogleToken)
        assertEquals("nonce-123", fakeRepo.lastGoogleNonce)
    }

    @Test
    fun `observeAuthState emits repository state transitions`() = runTest {
        val fakeRepo = FakeAuthRepository()
        val observeUseCase = ObserveAuthStateUseCase(fakeRepo)
        val signOutUseCase = SignOutUseCase(fakeRepo)
        val refreshUseCase = RefreshSessionUseCase(fakeRepo)

        observeUseCase().test {
            assertEquals(AuthState.Unauthenticated, awaitItem())

            fakeRepo.signInWithEmail("user@example.com", "ValidPass123!")
            val authenticated = awaitItem()
            assertTrue(authenticated is AuthState.Authenticated)

            assertTrue(refreshUseCase() is AuthResult.Success)

            assertEquals(AuthResult.Success(Unit), signOutUseCase())
            assertEquals(AuthState.Unauthenticated, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }
}

private class FakeAuthRepository : AuthRepository {
    private val mutableState = MutableStateFlow<AuthState>(AuthState.Unauthenticated)
    override val authState: Flow<AuthState> = mutableState

    var signUpCalled = false
    var signInCalled = false
    var googleSignInCalled = false
    var lastEmail: String? = null
    var lastDisplayName: String? = null
    var lastGoogleToken: String? = null
    var lastGoogleNonce: String? = null

    private fun sampleSession(email: String): AuthSession = AuthSession(
        user = AuthUser(
            id = "00000000-0000-4000-8000-000000000001",
            email = email,
            emailVerified = true,
            displayName = "Test User"
        ),
        expiresAtEpochSeconds = 1_900_000_000L
    )

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState> {
        signUpCalled = true
        lastEmail = email
        lastDisplayName = displayName
        val next = AuthState.AwaitingEmailVerification(email)
        mutableState.value = next
        return AuthResult.Success(next)
    }

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> {
        lastEmail = email
        return AuthResult.Success(sampleSession(email))
    }

    override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> {
        lastEmail = email
        return AuthResult.Success(Unit)
    }

    override suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession> {
        signInCalled = true
        lastEmail = email
        val session = sampleSession(email)
        mutableState.value = AuthState.Authenticated(session)
        return AuthResult.Success(session)
    }

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): AuthResult<AuthSession> {
        googleSignInCalled = true
        lastGoogleToken = idToken
        lastGoogleNonce = rawNonce
        val session = sampleSession("google@example.com")
        mutableState.value = AuthState.Authenticated(session)
        return AuthResult.Success(session)
    }

    override suspend fun refreshSession(): AuthResult<AuthSession> {
        val session = sampleSession(lastEmail ?: "user@example.com")
        mutableState.value = AuthState.Authenticated(session)
        return AuthResult.Success(session)
    }

    override suspend fun signOut(): AuthResult<Unit> {
        mutableState.value = AuthState.Unauthenticated
        return AuthResult.Success(Unit)
    }
}
