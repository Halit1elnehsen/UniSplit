package com.unisplit.presentation.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.unisplit.data.auth.SupabaseAuthConfig
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface GoogleCredentialResult {
    data class Success(val idToken: String, val rawNonce: String) : GoogleCredentialResult {
        override fun toString(): String =
            "GoogleCredentialResult.Success(idToken=[REDACTED], rawNonce=[REDACTED])"
    }

    data object Cancelled : GoogleCredentialResult
    data object NotConfigured : GoogleCredentialResult
    data object NetworkError : GoogleCredentialResult
    data object Failed : GoogleCredentialResult
}

interface GoogleCredentialClient {
    suspend fun requestGoogleIdToken(activityContext: Context): GoogleCredentialResult
    suspend fun clearCredentialState(context: Context)
}

object SignOutCoordinator {
    const val CLEANUP_TIMEOUT_MS = 3_000L

    @Suppress("TooGenericExceptionCaught", "LongParameterList")
    suspend fun executeSignOut(
        inFlightGuard: SignOutInFlightGuard = SignOutInFlightGuard(),
        clearLocalSessionImmediately: () -> Unit,
        cachedPushToken: () -> String? = { null },
        fetchFcmToken: suspend () -> String? = { null },
        savePendingUnregisterToken: (String) -> Unit = {},
        clearPendingUnregisterToken: () -> Unit = {},
        unregisterPushToken: suspend (String) -> Boolean = { true },
        deleteFcmToken: suspend () -> Unit = {},
        clearCredentialState: suspend () -> Unit,
        signOutSupabase: suspend () -> Unit,
        timeoutMs: Long = CLEANUP_TIMEOUT_MS
    ): Boolean {
        if (!inFlightGuard.tryAcquire()) return false
        clearLocalSessionImmediately()
        try {
            // Persist any known cached push token synchronously BEFORE network calls so
            // timeouts or cancellations can never lose the pending unregister record.
            var candidateToken = cachedPushToken()?.trim()?.takeIf(String::isNotBlank)
            candidateToken?.let(savePendingUnregisterToken)

            withTimeoutOrNull(timeoutMs) {
                try {
                    val fetched = fetchFcmToken()?.trim()?.takeIf(String::isNotBlank)
                    if (fetched != null) {
                        candidateToken = fetched
                        savePendingUnregisterToken(fetched)
                    }
                    val tokenToUnregister = candidateToken
                    if (tokenToUnregister != null) {
                        val removed = unregisterPushToken(tokenToUnregister)
                        if (removed) {
                            clearPendingUnregisterToken()
                        }
                    }
                    deleteFcmToken()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort FCM cleanup; pending token remains saved on failure/timeout.
                }
            }
            withTimeoutOrNull(timeoutMs) {
                try {
                    clearCredentialState()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort Credential Manager cleanup; never block Supabase sign-out.
                }
            }
        } finally {
            try {
                withContext(NonCancellable) {
                    signOutSupabase()
                }
            } finally {
                inFlightGuard.release()
            }
        }
        return true
    }
}

class SignOutInFlightGuard {
    private val inFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    fun tryAcquire(): Boolean = inFlight.compareAndSet(false, true)

    fun release() {
        inFlight.set(false)
    }
}

@Singleton
class AndroidGoogleCredentialClient @Inject constructor(
    private val config: SupabaseAuthConfig,
    private val nonceGenerator: GoogleSignInNonceGenerator
) : GoogleCredentialClient {

    @Suppress("ReturnCount")
    override suspend fun requestGoogleIdToken(activityContext: Context): GoogleCredentialResult {
        if (!config.isGoogleSignInConfigured) {
            return GoogleCredentialResult.NotConfigured
        }
        val webClientId = config.googleWebClientId.trim()
        val nonce = nonceGenerator.generate()
        val googleOption = GetSignInWithGoogleOption.Builder(webClientId)
            .setNonce(nonce.hashedNonce)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleOption)
            .build()

        return try {
            val response = CredentialManager.create(activityContext)
                .getCredential(activityContext, request)
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data)
                    .idToken
                    .trim()
                if (googleIdToken.isNotEmpty()) {
                    GoogleCredentialResult.Success(
                        idToken = googleIdToken,
                        rawNonce = nonce.rawNonce
                    )
                } else {
                    GoogleCredentialResult.Failed
                }
            } else {
                GoogleCredentialResult.Failed
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: GetCredentialCancellationException) {
            GoogleCredentialResult.Cancelled
        } catch (_: GetCredentialInterruptedException) {
            GoogleCredentialResult.NetworkError
        } catch (_: GoogleIdTokenParsingException) {
            GoogleCredentialResult.Failed
        } catch (error: GetCredentialException) {
            if (error.cause is IOException) {
                GoogleCredentialResult.NetworkError
            } else {
                GoogleCredentialResult.Failed
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun clearCredentialState(context: Context) {
        try {
            CredentialManager.create(context)
                .clearCredentialState(ClearCredentialStateRequest())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Best-effort cleanup during sign-out; never block local or remote session teardown.
        }
    }
}
