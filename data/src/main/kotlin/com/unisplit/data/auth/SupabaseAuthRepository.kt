package com.unisplit.data.auth

import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthRepository
import com.unisplit.domain.auth.AuthResult
import com.unisplit.domain.auth.AuthSession
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.auth.AuthUser
import com.unisplit.domain.auth.EmailChangeVerificationOutcome
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Suppress("TooManyFunctions")
class SupabaseAuthRepository(
    private val config: SupabaseAuthConfig,
    private val dataSource: SupabaseAuthDataSource
) : AuthRepository {
    override val authState: Flow<AuthState> = dataSource.sessionStatus.map { status ->
        when (status) {
            RemoteSessionStatus.Loading -> AuthState.Loading
            RemoteSessionStatus.Unauthenticated -> AuthState.Unauthenticated
            is RemoteSessionStatus.Authenticated -> {
                if (status.session.isAnonymous) {
                    safeSignOut()
                    AuthState.Unauthenticated
                } else {
                    AuthState.Authenticated(status.session.toDomain())
                }
            }
        }
    }

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): AuthResult<AuthState> = executeGuarded {
        when (val outcome = dataSource.signUpWithEmail(email, password, displayName)) {
            is RemoteAuthSignUpOutcome.ConfirmationRequired -> {
                AuthResult.Success(AuthState.AwaitingEmailVerification(outcome.email))
            }
            is RemoteAuthSignUpOutcome.Authenticated -> {
                if (outcome.session.isAnonymous) {
                    safeSignOut()
                    AuthResult.Failure(AuthError.AnonymousSessionRejected)
                } else {
                    AuthResult.Success(AuthState.Authenticated(outcome.session.toDomain()))
                }
            }
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): AuthResult<AuthSession> =
        executeGuarded {
            val remote = dataSource.signInWithEmail(email, password)
            validatePermanentSession(remote)
        }

    override suspend fun verifyEmailOtp(email: String, token: String): AuthResult<AuthSession> =
        executeGuarded {
            val remote = dataSource.verifyEmailOtp(email, token)
            when (val result = validatePermanentSession(remote)) {
                is AuthResult.Failure -> result
                is AuthResult.Success -> if (result.value.user.emailVerified) {
                    result
                } else {
                    safeSignOut()
                    AuthResult.Failure(AuthError.EmailNotVerified)
                }
            }
        }

    override suspend fun resendSignupEmailOtp(email: String): AuthResult<Unit> = executeGuarded {
        dataSource.resendSignupEmailOtp(email)
        AuthResult.Success(Unit)
    }

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): AuthResult<AuthSession> {
        val nonce = rawNonce?.trim().orEmpty()
        return when {
            !config.isGoogleSignInConfigured -> AuthResult.Failure(
                AuthError.GoogleSignInNotConfigured
            )
            nonce.isEmpty() -> AuthResult.Failure(AuthError.InvalidCredentials)
            else -> executeGuarded {
                val remote = dataSource.signInWithGoogleIdToken(idToken, nonce)
                validatePermanentSession(remote)
            }
        }
    }

    override suspend fun refreshSession(): AuthResult<AuthSession> = executeGuarded {
        val remote = dataSource.refreshSession()
        validatePermanentSession(remote)
    }

    override suspend fun signOut(): AuthResult<Unit> = executeGuarded {
        dataSource.signOut()
        AuthResult.Success(Unit)
    }

    override suspend fun requestPasswordReset(email: String): AuthResult<Unit> = executeGuarded {
        dataSource.requestPasswordReset(email)
        AuthResult.Success(Unit)
    }

    override suspend fun verifyPasswordResetOtp(
        email: String,
        token: String
    ): AuthResult<AuthSession> = executeGuarded {
        val remote = dataSource.verifyPasswordResetOtp(email, token)
        validatePermanentSession(remote)
    }

    override suspend fun completePasswordReset(newPassword: String): AuthResult<Unit> =
        executeGuarded {
            dataSource.completePasswordReset(newPassword)
            AuthResult.Success(Unit)
        }

    override suspend fun updateDisplayName(displayName: String): AuthResult<String> =
        executeGuarded {
            AuthResult.Success(dataSource.updateDisplayName(displayName))
        }

    override suspend fun requestEmailChange(newEmail: String): AuthResult<String> = executeGuarded {
        dataSource.requestEmailChange(newEmail)
        AuthResult.Success(newEmail)
    }

    override suspend fun verifyEmailChangeOtp(
        emailToVerify: String,
        token: String,
        expectedNewEmail: String
    ): AuthResult<EmailChangeVerificationOutcome> = executeGuarded {
        val remote = dataSource.verifyEmailChangeOtp(emailToVerify, token)
        when (val sessionResult = validatePermanentSession(remote)) {
            is AuthResult.Failure -> sessionResult
            is AuthResult.Success -> {
                val updatedEmail = sessionResult.value.user.email.trim()
                if (updatedEmail.equals(expectedNewEmail.trim(), ignoreCase = true)) {
                    AuthResult.Success(
                        EmailChangeVerificationOutcome.Completed(sessionResult.value)
                    )
                } else {
                    AuthResult.Success(
                        EmailChangeVerificationOutcome.RequiresCurrentEmailConfirmation(
                            currentEmail = updatedEmail,
                            newEmail = expectedNewEmail.trim()
                        )
                    )
                }
            }
        }
    }

    override suspend fun deleteAccount(idempotencyKey: String): AuthResult<Unit> = executeGuarded {
        dataSource.deleteAccount(idempotencyKey)
        AuthResult.Success(Unit)
    }

    private suspend fun validatePermanentSession(
        remote: RemoteAuthSession
    ): AuthResult<AuthSession> = if (remote.isAnonymous) {
        safeSignOut()
        AuthResult.Failure(AuthError.AnonymousSessionRejected)
    } else {
        AuthResult.Success(remote.toDomain())
    }

    private suspend fun safeSignOut() {
        try {
            dataSource.signOut()
        } catch (_: RestException) {
            // Best-effort cleanup when rejecting an unauthorized anonymous session.
        } catch (_: HttpRequestException) {
            // Best-effort cleanup when rejecting an unauthorized anonymous session.
        } catch (_: IOException) {
            // Best-effort cleanup when rejecting an unauthorized anonymous session.
        }
    }

    private suspend fun <T> executeGuarded(block: suspend () -> AuthResult<T>): AuthResult<T> =
        try {
            block()
        } catch (error: RestException) {
            AuthResult.Failure(SupabaseAuthErrorMapper.map(error))
        } catch (error: HttpRequestException) {
            AuthResult.Failure(SupabaseAuthErrorMapper.map(error))
        } catch (error: IOException) {
            AuthResult.Failure(SupabaseAuthErrorMapper.map(error))
        } catch (error: IllegalStateException) {
            AuthResult.Failure(SupabaseAuthErrorMapper.map(error))
        }

    private fun RemoteAuthSession.toDomain(): AuthSession = AuthSession(
        user = AuthUser(
            id = userId,
            email = email,
            emailVerified = emailVerified,
            displayName = displayName,
            providers = providers
        ),
        expiresAtEpochSeconds = expiresAtEpochSeconds
    )
}
