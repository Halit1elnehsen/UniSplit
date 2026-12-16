package com.unisplit.data.household

import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.InvitationTokenGenerator
import java.security.SecureRandom

class SecureInvitationTokens(private val random: SecureRandom = SecureRandom()) :
    InvitationTokenGenerator {
    override fun generate(): InvitationToken {
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val hex = bytes.joinToString("") { "%02x".format(it.toInt() and BYTE_MASK) }
        return requireNotNull(InvitationToken.parse(hex))
    }

    private companion object {
        const val TOKEN_BYTES = 32
        const val BYTE_MASK = 0xff
    }
}
