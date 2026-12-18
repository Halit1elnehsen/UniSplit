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
        is AuthSessionMissingException -> AuthError.SessionExpired
        is AuthRestException -> mapAuthRestException(error)
        is RestException -> mapRestStatus(error.statusCode)
        is HttpRequestException, is IOException -> AuthError.NetworkUnavailable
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
        isInvalidVerificationCode(code, message) -> AuthError.InvalidVerificationCode
        else -> null
    }

    private fun isInvalidVerificationCode(code: String, message: String): Boolean =
        code.contains("otp") || message.contains("token has expired") ||
            message.contains("invalid token")

    private fun mapRestStatus(statusCode: Int): AuthError = when (statusCode) {
        HTTP_TOO_MANY_REQUESTS -> AuthError.RateLimited
        HTTP_UNAUTHORIZED -> AuthError.SessionExpired
        else -> AuthError.Unknown
    }
}
