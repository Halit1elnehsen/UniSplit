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
