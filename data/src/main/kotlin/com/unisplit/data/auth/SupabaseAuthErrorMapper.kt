package com.unisplit.data.auth

import com.unisplit.domain.auth.AuthError
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.exception.AuthSessionMissingException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException

object SupabaseAuthErrorMapper {
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_UNAUTHORIZED = 401

    fun map(error: Throwable): AuthError = when (error) {
        is AccountRpcException -> mapRpcCode(error.code)
        is AuthSessionMissingException -> AuthError.SessionExpired
        is AuthRestException -> mapAuthRestException(error)
        is RestException -> mapRestStatus(error.statusCode)
        is HttpRequestException, is IOException -> AuthError.NetworkUnavailable
        else -> AuthError.Unknown
    }

    private fun mapRpcCode(code: String): AuthError = when (code.trim().uppercase()) {
        "AUTH_REQUIRED" -> AuthError.SessionExpired
        "INVALID_INPUT" -> AuthError.InvalidDisplayName
        "ACCOUNT_DELETE_HAS_BALANCE" -> AuthError.AccountDeleteHasBalance
        "ACCOUNT_DELETE_PENDING_SETTLEMENT" -> AuthError.AccountDeletePendingSettlement
        "ACCOUNT_DELETE_OWNER_MUST_TRANSFER" -> AuthError.AccountDeleteOwnerMustTransfer
        else -> AuthError.Unknown
    }

    private fun mapAuthRestException(error: AuthRestException): AuthError {
        val code = error.errorCode?.value?.lowercase().orEmpty()
        val message = error.errorDescription.lowercase()
        if (error.statusCode == HTTP_TOO_MANY_REQUESTS || code.contains("rate_limit")) {
            return AuthError.RateLimited
        }
        return mapAuthCode(code, message)
            ?: if (error.statusCode ==
                HTTP_UNAUTHORIZED
            ) {
                AuthError.SessionExpired
            } else {
                AuthError.Unknown
            }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun mapAuthCode(code: String, message: String): AuthError? = when {
        code == "email_not_confirmed" || message.contains("email not confirmed") -> {
            AuthError.EmailNotVerified
        }
        code == "user_already_exists" || message.contains("already registered") -> {
            AuthError.EmailAlreadyRegistered
        }
        code == "weak_password" || message.contains("weak password") -> AuthError.WeakPassword
        code == "invalid_credentials" || message.contains("invalid login credentials") -> {
            AuthError.InvalidCredentials
        }
        code == "anonymous_provider_disabled" -> AuthError.AnonymousSessionRejected
        code == "same_email" || message.contains("same email") -> AuthError.SameEmail
        isExpiredVerificationCode(code, message) -> AuthError.VerificationCodeExpired
        isInvalidVerificationCode(code, message) -> AuthError.InvalidVerificationCode
        else -> null
    }

    private fun isExpiredVerificationCode(code: String, message: String): Boolean =
        code == "otp_expired" ||
            message.contains("token has expired") ||
            message.contains("otp expired") ||
            message.contains("code has expired")

    private fun isInvalidVerificationCode(code: String, message: String): Boolean =
        code.contains("otp") || message.contains("invalid token") ||
            message.contains("invalid otp")

    private fun mapRestStatus(statusCode: Int): AuthError = when (statusCode) {
        HTTP_TOO_MANY_REQUESTS -> AuthError.RateLimited
        HTTP_UNAUTHORIZED -> AuthError.SessionExpired
        else -> AuthError.Unknown
    }
}
