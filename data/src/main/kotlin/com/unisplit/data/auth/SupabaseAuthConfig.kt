package com.unisplit.data.auth

import java.net.URI

data class SupabaseAuthConfig(
    val supabaseUrl: String,
    val supabaseAnonKey: String,
    val googleWebClientId: String = ""
) {
    val isConfigured: Boolean
        get() = isSafeEndpoint(supabaseUrl) && supabaseAnonKey.isNotBlank()

    val isGoogleSignInConfigured: Boolean
        get() = isConfigured && googleWebClientId.isNotBlank()

    private fun isSafeEndpoint(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        val host = uri?.host?.lowercase()
        return when {
            trimmed.isEmpty() || host.isNullOrBlank() -> false
            scheme == "https" -> true
            scheme == "http" -> host in ALLOWED_LOCAL_HTTP_HOSTS
            else -> false
        }
    }

    private companion object {
        val ALLOWED_LOCAL_HTTP_HOSTS = setOf("127.0.0.1", "localhost", "10.0.2.2")
    }
}
