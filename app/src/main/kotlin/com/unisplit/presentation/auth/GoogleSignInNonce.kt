package com.unisplit.presentation.auth

import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

data class GoogleSignInNonce(val rawNonce: String, val hashedNonce: String) {
    override fun toString(): String =
        "GoogleSignInNonce(rawNonce=[REDACTED], hashedNonce=[REDACTED])"
}

fun interface GoogleSignInNonceGenerator {
    fun generate(): GoogleSignInNonce
}

@Singleton
class SecureGoogleSignInNonceGenerator @Inject constructor() : GoogleSignInNonceGenerator {
    private val secureRandom = SecureRandom()

    override fun generate(): GoogleSignInNonce {
        val randomBytes = ByteArray(NONCE_BYTE_LENGTH)
        secureRandom.nextBytes(randomBytes)
        val rawNonce = randomBytes.toLowerHex()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawNonce.toByteArray(Charsets.UTF_8))
        return GoogleSignInNonce(
            rawNonce = rawNonce,
            hashedNonce = digest.toLowerHex()
        )
    }

    private fun ByteArray.toLowerHex(): String = buildString(size * 2) {
        for (byte in this@toLowerHex) {
            val value = byte.toInt() and BYTE_MASK
            append(HEX_CHARS[value ushr HEX_SHIFT])
            append(HEX_CHARS[value and LOW_NIBBLE_MASK])
        }
    }

    private companion object {
        const val NONCE_BYTE_LENGTH = 32
        const val BYTE_MASK = 0xFF
        const val HEX_SHIFT = 4
        const val LOW_NIBBLE_MASK = 0x0F
        val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}
