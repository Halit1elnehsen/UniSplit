package com.unisplit.data.auth

import kotlinx.coroutines.flow.Flow

data class RemoteAuthSession(
    val userId: String,
    val email: String,
    val emailVerified: Boolean,
    val displayName: String?,
    val expiresAtEpochSeconds: Long?,
    val isAnonymous: Boolean
)

sealed interface RemoteSessionStatus {
    data object Loading : RemoteSessionStatus

    data object Unauthenticated : RemoteSessionStatus

    data class Authenticated(val session: RemoteAuthSession) : RemoteSessionStatus
}

sealed interface RemoteAuthSignUpOutcome {
    data class Authenticated(val session: RemoteAuthSession) : RemoteAuthSignUpOutcome

    data class ConfirmationRequired(val email: String) : RemoteAuthSignUpOutcome
}

interface SupabaseAuthDataSource {
    val sessionStatus: Flow<RemoteSessionStatus>

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): RemoteAuthSignUpOutcome

    suspend fun signInWithEmail(email: String, password: String): RemoteAuthSession

    suspend fun verifyEmailOtp(email: String, token: String): RemoteAuthSession

    suspend fun resendSignupEmailOtp(email: String)

    suspend fun signInWithGoogleIdToken(idToken: String, rawNonce: String?): RemoteAuthSession

    suspend fun refreshSession(): RemoteAuthSession

    suspend fun signOut()
}
