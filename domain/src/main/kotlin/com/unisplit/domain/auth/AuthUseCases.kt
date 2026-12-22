package com.unisplit.domain.auth

import kotlinx.coroutines.flow.Flow

class SignUpWithEmailUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(
        displayName: String,
        email: String,
        password: String
    ): AuthResult<AuthState> =
        when (val nameResult = AuthValidator.validateDisplayName(displayName)) {
            is AuthResult.Failure -> nameResult
            is AuthResult.Success -> when (val emailResult = AuthValidator.validateEmail(email)) {
                is AuthResult.Failure -> emailResult
                is AuthResult.Success -> when (
                    val passwordResult = AuthValidator.validatePassword(
                        password
                    )
                ) {
                    is AuthResult.Failure -> passwordResult
                    is AuthResult.Success -> authRepository.signUpWithEmail(
                        email = emailResult.value,
                        password = passwordResult.value,
                        displayName = nameResult.value
                    )
                }
            }
        }
}

class SignInWithEmailUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(email: String, password: String): AuthResult<AuthSession> =
        when (val emailResult = AuthValidator.validateEmail(email)) {
            is AuthResult.Failure -> emailResult
            is AuthResult.Success -> if (password.isBlank()) {
                AuthResult.Failure(AuthError.InvalidCredentials)
            } else {
                authRepository.signInWithEmail(emailResult.value, password)
            }
        }
}

class SignInWithGoogleUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(
        idToken: String,
        rawNonce: String? = null
    ): AuthResult<AuthSession> {
        val nonce = rawNonce?.trim().orEmpty()
        return if (nonce.isEmpty()) {
            AuthResult.Failure(AuthError.InvalidCredentials)
        } else {
            when (val result = AuthValidator.validateGoogleIdToken(idToken)) {
                is AuthResult.Success -> authRepository.signInWithGoogleIdToken(result.value, nonce)
                is AuthResult.Failure -> result
            }
        }
    }
}

class VerifyEmailOtpUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(email: String, token: String): AuthResult<AuthSession> =
        when (val emailResult = AuthValidator.validateEmail(email)) {
            is AuthResult.Failure -> emailResult
            is AuthResult.Success -> when (val otpResult = AuthValidator.validateEmailOtp(token)) {
                is AuthResult.Failure -> otpResult
                is AuthResult.Success -> authRepository.verifyEmailOtp(
                    emailResult.value,
                    otpResult.value
                )
            }
        }
}

class ResendSignupEmailOtpUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(email: String): AuthResult<Unit> =
        when (val emailResult = AuthValidator.validateEmail(email)) {
            is AuthResult.Success -> authRepository.resendSignupEmailOtp(emailResult.value)
            is AuthResult.Failure -> emailResult
        }
}

class SignOutUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(): AuthResult<Unit> = authRepository.signOut()
}

class RefreshSessionUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(): AuthResult<AuthSession> = authRepository.refreshSession()
}

class ObserveAuthStateUseCase(private val authRepository: AuthRepository) {
    operator fun invoke(): Flow<AuthState> = authRepository.authState
}

class RequestPasswordResetUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(email: String): AuthResult<Unit> =
        when (val emailResult = AuthValidator.validateEmail(email)) {
            is AuthResult.Success -> authRepository.requestPasswordReset(emailResult.value)
            is AuthResult.Failure -> emailResult
        }
}

class VerifyPasswordResetOtpUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(email: String, token: String): AuthResult<AuthSession> =
        when (val emailResult = AuthValidator.validateEmail(email)) {
            is AuthResult.Failure -> emailResult
            is AuthResult.Success -> when (val otpResult = AuthValidator.validateEmailOtp(token)) {
                is AuthResult.Failure -> otpResult
                is AuthResult.Success -> authRepository.verifyPasswordResetOtp(
                    emailResult.value,
                    otpResult.value
                )
            }
        }
}

class CompletePasswordResetUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(
        newPassword: String,
        passwordConfirmation: String
    ): AuthResult<Unit> = when (val passwordResult = AuthValidator.validatePassword(newPassword)) {
        is AuthResult.Failure -> passwordResult
        is AuthResult.Success -> if (passwordResult.value != passwordConfirmation) {
            AuthResult.Failure(AuthError.PasswordConfirmationMismatch)
        } else {
            authRepository.completePasswordReset(passwordResult.value)
        }
    }
}

class UpdateDisplayNameUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(displayName: String): AuthResult<String> =
        when (val nameResult = AuthValidator.validateDisplayName(displayName)) {
            is AuthResult.Success -> authRepository.updateDisplayName(nameResult.value)
            is AuthResult.Failure -> nameResult
        }
}

class RequestEmailChangeUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(
        newEmail: String,
        currentEmail: String,
        isGoogleOnlyAccount: Boolean
    ): AuthResult<String> {
        if (isGoogleOnlyAccount) {
            return AuthResult.Failure(AuthError.GoogleManagedEmail)
        }
        return when (val emailResult = AuthValidator.validateEmail(newEmail)) {
            is AuthResult.Failure -> emailResult
            is AuthResult.Success -> if (
                emailResult.value.equals(currentEmail.trim(), ignoreCase = true)
            ) {
                AuthResult.Failure(AuthError.SameEmail)
            } else {
                authRepository.requestEmailChange(emailResult.value)
            }
        }
    }
}

class VerifyEmailChangeOtpUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(
        emailToVerify: String,
        token: String,
        expectedNewEmail: String
    ): AuthResult<EmailChangeVerificationOutcome> =
        when (val emailResult = AuthValidator.validateEmail(emailToVerify)) {
            is AuthResult.Failure -> emailResult
            is AuthResult.Success -> when (
                val expectedResult = AuthValidator.validateEmail(expectedNewEmail)
            ) {
                is AuthResult.Failure -> expectedResult
                is AuthResult.Success -> when (
                    val otpResult = AuthValidator.validateEmailOtp(
                        token
                    )
                ) {
                    is AuthResult.Failure -> otpResult
                    is AuthResult.Success -> authRepository.verifyEmailChangeOtp(
                        emailToVerify = emailResult.value,
                        token = otpResult.value,
                        expectedNewEmail = expectedResult.value
                    )
                }
            }
        }
}

class DeleteAccountUseCase(private val authRepository: AuthRepository) {
    suspend operator fun invoke(idempotencyKey: String): AuthResult<Unit> {
        val normalized = idempotencyKey.trim()
        return if (normalized.isEmpty()) {
            AuthResult.Failure(AuthError.Unknown)
        } else {
            authRepository.deleteAccount(normalized)
        }
    }
}
