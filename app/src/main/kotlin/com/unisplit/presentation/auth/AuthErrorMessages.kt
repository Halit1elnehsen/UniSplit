package com.unisplit.presentation.auth

import androidx.annotation.StringRes
import com.unisplit.R
import com.unisplit.domain.auth.AuthError

@StringRes
@Suppress("CyclomaticComplexMethod")
fun authErrorMessageRes(error: AuthError): Int = when (error) {
    AuthError.InvalidEmail -> R.string.auth_error_invalid_email
    AuthError.InvalidDisplayName -> R.string.auth_error_invalid_name
    AuthError.PasswordConfirmationMismatch -> R.string.auth_error_password_mismatch
    AuthError.WeakPassword -> R.string.auth_error_weak_password
    AuthError.InvalidCredentials -> R.string.auth_error_invalid_credentials
    AuthError.EmailNotVerified -> R.string.auth_error_email_not_verified
    AuthError.InvalidVerificationCode -> R.string.auth_error_invalid_verification_code
    AuthError.EmailAlreadyRegistered -> R.string.auth_error_email_already_registered
    AuthError.AnonymousSessionRejected -> R.string.auth_error_anonymous_rejected
    AuthError.GoogleSignInNotConfigured -> R.string.auth_error_google_not_configured
    AuthError.GoogleSignInCancelled -> R.string.auth_error_google_cancelled
    AuthError.NetworkUnavailable -> R.string.auth_error_network
    AuthError.RateLimited -> R.string.auth_error_rate_limited
    AuthError.SessionExpired -> R.string.auth_error_session_expired
    AuthError.ServiceNotConfigured -> R.string.auth_error_service_not_configured
    AuthError.Unknown -> R.string.auth_error_unknown
}
