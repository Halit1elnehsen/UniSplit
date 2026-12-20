package com.unisplit.data.household

import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.InvitationTokenGenerator
import java.security.SecureRandom

class SecureInvitationTokens(private val random: SecureRandom = SecureRandom()) :
    InvitationTokenGenerator {
    override fun generate(): InvitationToken {
        val alphabet = InvitationToken.SHORT_ALPHABET
        val code = buildString(InvitationToken.SHORT_LENGTH) {
            repeat(InvitationToken.SHORT_LENGTH) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
        return requireNotNull(InvitationToken.parseShort(code))
    }
}
