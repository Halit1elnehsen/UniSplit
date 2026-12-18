package com.unisplit.domain.auth

object AuthValidator {
    private const val EMAIL_OTP_LENGTH = 6
    private const val MAX_EMAIL_LENGTH = 254
    private const val MIN_PASSWORD_LENGTH = 8
    private const val MAX_PASSWORD_LENGTH = 128
    private const val MIN_DISPLAY_NAME_LENGTH = 2
    private const val MAX_DISPLAY_NAME_LENGTH = 80
    private val EMAIL_REGEX = Regex(
        pattern = "^[A-Za-z0-9+_.-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$"
    )

    fun validateEmail(rawEmail: String): AuthResult<String> {
        val normalized = rawEmail.trim().lowercase()
        return when {
            normalized.isEmpty() || normalized.length > MAX_EMAIL_LENGTH -> {
                AuthResult.Failure(AuthError.InvalidEmail)
            }
            !EMAIL_REGEX.matches(normalized) -> AuthResult.Failure(AuthError.InvalidEmail)
            else -> AuthResult.Success(normalized)
        }
    }

    fun validateDisplayName(rawName: String): AuthResult<String> {
        val normalized = rawName.trim().replace(Regex("\\s+"), " ")
        return if (normalized.length !in MIN_DISPLAY_NAME_LENGTH..MAX_DISPLAY_NAME_LENGTH ||
            '@' in normalized
        ) {
            AuthResult.Failure(AuthError.InvalidDisplayName)
        } else {
            AuthResult.Success(normalized)
        }
    }

    fun validatePassword(password: String): AuthResult<String> = when {
        password.isBlank() -> AuthResult.Failure(AuthError.WeakPassword)
        password.length !in MIN_PASSWORD_LENGTH..MAX_PASSWORD_LENGTH -> {
            AuthResult.Failure(AuthError.WeakPassword)
        }
        else -> AuthResult.Success(password)
    }

    fun validateEmailOtp(rawOtp: String): AuthResult<String> =
        if (rawOtp.length == EMAIL_OTP_LENGTH && rawOtp.all { it in '0'..'9' }) {
            AuthResult.Success(rawOtp)
        } else {
            AuthResult.Failure(AuthError.InvalidVerificationCode)
        }

    fun validateGoogleIdToken(rawIdToken: String): AuthResult<String> {
        val normalized = rawIdToken.trim()
        return if (normalized.isEmpty()) {
            AuthResult.Failure(AuthError.InvalidCredentials)
        } else {
            AuthResult.Success(normalized)
        }
    }
}
