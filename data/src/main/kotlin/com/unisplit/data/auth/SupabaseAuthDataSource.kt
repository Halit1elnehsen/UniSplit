package com.unisplit.data.auth

import kotlinx.coroutines.flow.Flow

data class RemoteAuthSession(
    val userId: String,
    val email: String,
    val emailVerified: Boolean,
    val displayName: String?,
    val expiresAtEpochSeconds: Long?,
    val isAnonymous: Boolean,
    val providers: Set<String> = emptySet()
)

class AccountRpcException(val code: String) : IllegalStateException("Account RPC failed: $code")

sealed interface RemoteSessionStatus {
    data object Loading : RemoteSessionStatus

    data object Unauthenticated : RemoteSessionStatus

    data class Authenticated(val session: RemoteAuthSession) : RemoteSessionStatus
}

sealed interface RemoteAuthSignUpOutcome {
    data class Authenticated(val session: RemoteAuthSession) : RemoteAuthSignUpOutcome

    data class ConfirmationRequired(val email: String) : RemoteAuthSignUpOutcome
}

@Suppress("TooManyFunctions")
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

    suspend fun requestPasswordReset(email: String)

    suspend fun verifyPasswordResetOtp(email: String, token: String): RemoteAuthSession

    suspend fun completePasswordReset(newPassword: String)

    suspend fun updateDisplayName(displayName: String): String

    suspend fun requestEmailChange(newEmail: String)

    suspend fun verifyEmailChangeOtp(newEmail: String, token: String): RemoteAuthSession

    suspend fun deleteAccount(idempotencyKey: String)
}
