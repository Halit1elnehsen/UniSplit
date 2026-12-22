package com.unisplit.domain.auth

data class AuthUser(
    val id: String,
    val email: String,
    val emailVerified: Boolean,
    val displayName: String? = null,
    val providers: Set<String> = emptySet()
) {
    val hasGoogleProvider: Boolean
        get() = "google" in providers

    val hasEmailProvider: Boolean
        get() = "email" in providers

    val isGoogleOnlyAccount: Boolean
        get() = hasGoogleProvider && !hasEmailProvider
}

data class AuthSession(val user: AuthUser, val expiresAtEpochSeconds: Long?)

sealed interface AuthState {
    data object Loading : AuthState

    data object Unauthenticated : AuthState

    data class AwaitingEmailVerification(val email: String) : AuthState

    data class Authenticated(val session: AuthSession) : AuthState
}

sealed interface AuthError {
    data object InvalidEmail : AuthError

    data object InvalidDisplayName : AuthError

    data object PasswordConfirmationMismatch : AuthError

    data object WeakPassword : AuthError

    data object InvalidCredentials : AuthError

    data object EmailNotVerified : AuthError

    data object InvalidVerificationCode : AuthError

    data object VerificationCodeExpired : AuthError

    data object SameEmail : AuthError

    data object GoogleManagedEmail : AuthError

    data object AccountDeleteHasBalance : AuthError

    data object AccountDeletePendingSettlement : AuthError

    data object AccountDeleteOwnerMustTransfer : AuthError

    data object EmailAlreadyRegistered : AuthError

    data object AnonymousSessionRejected : AuthError

    data object GoogleSignInNotConfigured : AuthError

    data object GoogleSignInCancelled : AuthError

    data object NetworkUnavailable : AuthError

    data object RateLimited : AuthError

    data object SessionExpired : AuthError

    data object ServiceNotConfigured : AuthError

    data object Unknown : AuthError
}

sealed interface AuthResult<out T> {
    data class Success<T>(val value: T) : AuthResult<T>

    data class Failure(val error: AuthError) : AuthResult<Nothing>
}

sealed interface EmailChangeVerificationOutcome {
    data class Completed(val session: AuthSession) : EmailChangeVerificationOutcome

    data class RequiresCurrentEmailConfirmation(val currentEmail: String, val newEmail: String) :
        EmailChangeVerificationOutcome
}
