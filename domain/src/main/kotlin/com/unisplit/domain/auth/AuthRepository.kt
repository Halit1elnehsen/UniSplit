package com.unisplit.domain.auth

import kotlinx.coroutines.flow.Flow

@Suppress("TooManyFunctions")
interface AuthRepository {
    val authState: Flow<AuthState>

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState>

    suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession>

    suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession>

    suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit>

    suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String? = null
    ): AuthResult<AuthSession>

    suspend fun refreshSession(): AuthResult<AuthSession>

    suspend fun signOut(): AuthResult<Unit>

    suspend fun requestPasswordReset(email: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun verifyPasswordResetOtp(email: String, token: String): AuthResult<AuthSession> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun completePasswordReset(newPassword: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun updateDisplayName(displayName: String): AuthResult<String> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun requestEmailChange(newEmail: String): AuthResult<String> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun verifyEmailChangeOtp(
        emailToVerify: String,
        token: String,
        expectedNewEmail: String
    ): AuthResult<EmailChangeVerificationOutcome> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)

    suspend fun deleteAccount(idempotencyKey: String): AuthResult<Unit> =
        AuthResult.Failure(AuthError.ServiceNotConfigured)
}
