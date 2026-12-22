package com.unisplit.data.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.EmailChangeVerificationOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@Suppress("TooManyFunctions")
class UnconfiguredAuthRepository : AuthRepository {
    override val authState: Flow<AuthState> = flowOf(AuthState.Unauthenticated)

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState> = AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): AuthResult<AuthSession> = AuthResult.Failure(AuthError.GoogleSignInNotConfigured)

    override suspend fun refreshSession(): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun signOut(): AuthResult<Unit> = AuthResult.Success(Unit)

    override suspend fun requestPasswordReset(email: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun verifyPasswordResetOtp(
        email: String,
        token: String
    ): AuthResult<AuthSession> = AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun completePasswordReset(newPassword: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun updateDisplayName(displayName: String): AuthResult<String> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun requestEmailChange(newEmail: String): AuthResult<String> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun verifyEmailChangeOtp(
        emailToVerify: String,
        token: String,
        expectedNewEmail: String
    ): AuthResult<EmailChangeVerificationOutcome> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    override suspend fun deleteAccount(idempotencyKey: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)
}
