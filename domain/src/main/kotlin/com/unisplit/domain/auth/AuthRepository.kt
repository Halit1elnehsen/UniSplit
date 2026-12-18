package com.unisplit.domain.auth

import kotlinx.coroutines.flow.Flow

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
}
