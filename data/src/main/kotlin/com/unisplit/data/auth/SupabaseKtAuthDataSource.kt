package com.unisplit.data.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import java.io.IOException
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Suppress("TooManyFunctions")
class SupabaseKtAuthDataSource(private val client: SupabaseClient) : SupabaseAuthDataSource {
    constructor(config: SupabaseAuthConfig) : this(
        createSupabaseClient(
            supabaseUrl = config.supabaseUrl.trim(),
            supabaseKey = config.supabaseAnonKey.trim()
        ) {
            install(Auth)
        }
    )

    override val sessionStatus: Flow<RemoteSessionStatus>
        get() = client.auth.sessionStatus.map(::mapSessionStatus)

    override suspend fun signUpWithEmail(
        email: String,
        password: String,
        displayName: String
    ): RemoteAuthSignUpOutcome {
        client.auth.signUpWith(Email) {
            this.email = email
            this.password = password
            data = buildJsonObject { put("display_name", displayName) }
        }
        val activeSession = client.auth.currentSessionOrNull()?.toRemoteSessionOrNull()
        return if (activeSession != null) {
            RemoteAuthSignUpOutcome.Authenticated(activeSession)
        } else {
            RemoteAuthSignUpOutcome.ConfirmationRequired(email)
        }
    }

    override suspend fun signInWithEmail(email: String, password: String): RemoteAuthSession {
        client.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
        return requireCurrentSession()
    }

    override suspend fun verifyEmailOtp(email: String, token: String): RemoteAuthSession {
        client.auth.verifyEmailOtp(
            type = OtpType.Email.EMAIL,
            email = email,
            token = token
        )
        return requireCurrentSession()
    }

    override suspend fun resendSignupEmailOtp(email: String) {
        client.auth.resendEmail(OtpType.Email.SIGNUP, email)
    }

    override suspend fun signInWithGoogleIdToken(
        idToken: String,
        rawNonce: String?
    ): RemoteAuthSession {
        client.auth.signInWith(IDToken) {
            this.idToken = idToken
            provider = Google
            if (!rawNonce.isNullOrBlank()) {
                nonce = rawNonce
            }
        }
        return requireCurrentSession()
    }

    override suspend fun refreshSession(): RemoteAuthSession {
        client.auth.refreshCurrentSession()
        return requireCurrentSession()
    }

    override suspend fun signOut() {
        client.auth.signOut(SignOutScope.GLOBAL)
    }

    override suspend fun requestPasswordReset(email: String) {
        client.auth.resetPasswordForEmail(email)
    }

    override suspend fun verifyPasswordResetOtp(email: String, token: String): RemoteAuthSession {
        client.auth.verifyEmailOtp(
            type = OtpType.Email.RECOVERY,
            email = email,
            token = token
        )
        return requireCurrentSession()
    }

    override suspend fun completePasswordReset(newPassword: String) {
        client.auth.updateUser {
            password = newPassword
        }
    }

    override suspend fun updateDisplayName(displayName: String): String {
        val response = client.postgrest.rpc(
            function = "update_my_display_name",
            parameters = buildJsonObject { put("p_display_name", displayName) }
        ).decodeAs<JsonObject>()
        val ok = response["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (!ok) {
            val code = response["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
            throw AccountRpcException(code.ifBlank { "UNKNOWN" })
        }
        val savedName = response["data"]?.jsonObject
            ?.get("display_name")?.jsonPrimitive?.contentOrNull
            ?: displayName
        syncDisplayNameMetadataBestEffort(savedName)
        return savedName
    }

    override suspend fun requestEmailChange(newEmail: String) {
        client.auth.updateUser {
            email = newEmail
        }
    }

    override suspend fun verifyEmailChangeOtp(newEmail: String, token: String): RemoteAuthSession {
        client.auth.verifyEmailOtp(
            type = OtpType.Email.EMAIL_CHANGE,
            email = newEmail,
            token = token
        )
        return refreshSession()
    }

    override suspend fun deleteAccount(idempotencyKey: String) {
        val response = client.postgrest.rpc(
            function = "delete_my_account",
            parameters = buildJsonObject { put("p_idempotency_key", idempotencyKey) }
        ).decodeAs<JsonObject>()
        val ok = response["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (!ok) {
            val code = response["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
            throw AccountRpcException(code.ifBlank { "UNKNOWN" })
        }
    }

    private suspend fun syncDisplayNameMetadataBestEffort(savedName: String) {
        try {
            client.auth.updateUser {
                data = buildJsonObject { put("display_name", savedName) }
            }
        } catch (_: RestException) {
            // DB profile update already succeeded; metadata sync is best-effort.
        } catch (_: HttpRequestException) {
            // DB profile update already succeeded; metadata sync is best-effort.
        } catch (_: IOException) {
            // DB profile update already succeeded; metadata sync is best-effort.
        }
    }

    private fun mapSessionStatus(status: SessionStatus): RemoteSessionStatus = when (status) {
        is SessionStatus.Initializing -> RemoteSessionStatus.Loading
        is SessionStatus.NotAuthenticated -> RemoteSessionStatus.Unauthenticated
        is SessionStatus.RefreshFailure -> RemoteSessionStatus.Unauthenticated
        is SessionStatus.Authenticated -> {
            val mapped = status.session.toRemoteSessionOrNull()
            if (mapped == null) {
                RemoteSessionStatus.Unauthenticated
            } else {
                RemoteSessionStatus.Authenticated(mapped)
            }
        }
    }

    private fun requireCurrentSession(): RemoteAuthSession =
        client.auth.currentSessionOrNull()?.toRemoteSessionOrNull()
            ?: error("Missing active session after authentication")

    @OptIn(ExperimentalTime::class)
    private fun UserSession.toRemoteSessionOrNull(): RemoteAuthSession? {
        val currentUser = user ?: return null
        val metadata = currentUser.userMetadata
        val displayName = metadata?.get("display_name")?.jsonPrimitive?.contentOrNull
            ?: metadata?.get("full_name")?.jsonPrimitive?.contentOrNull
            ?: metadata?.get("name")?.jsonPrimitive?.contentOrNull
        val emailAddress = currentUser.email.orEmpty()
        val isAnonymous = emailAddress.isBlank() &&
            currentUser.identities.isNullOrEmpty()
        val identityProviders = currentUser.identities
            ?.mapNotNull { it.provider.trim().lowercase().takeIf(String::isNotEmpty) }
            .orEmpty()
        val appProviders = buildList {
            val appMeta = currentUser.appMetadata
            val single = appMeta?.get("provider")?.jsonPrimitive?.contentOrNull
                ?.trim()?.lowercase()
            if (!single.isNullOrEmpty()) add(single)
            val list = appMeta?.get("providers") as? JsonArray
            list?.forEach { element ->
                val value = element.jsonPrimitive.contentOrNull?.trim()?.lowercase()
                if (!value.isNullOrEmpty()) add(value)
            }
        }
        return RemoteAuthSession(
            userId = currentUser.id,
            email = emailAddress,
            emailVerified = currentUser.emailConfirmedAt != null,
            displayName = displayName,
            expiresAtEpochSeconds = expiresAt.epochSeconds,
            isAnonymous = isAnonymous,
            providers = (identityProviders + appProviders).toSet()
        )
    }
}
