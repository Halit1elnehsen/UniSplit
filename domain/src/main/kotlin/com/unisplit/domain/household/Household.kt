package com.unisplit.domain.household

import java.util.Locale

class InvitationToken private constructor(val value: String, val isLegacy: Boolean) {
    override fun toString(): String = "[REDACTED]"

    override fun equals(other: Any?): Boolean =
        this === other || (other is InvitationToken && value == other.value)

    override fun hashCode(): Int = value.hashCode()

    companion object {
        const val SHORT_LENGTH = 8
        const val LEGACY_HEX_LENGTH = 64
        const val SHORT_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val SHORT_FORMAT = Regex("[A-Z0-9]{8}")
        private val LEGACY_FORMAT = Regex("[0-9a-f]{64}")

        fun parseShort(value: String): InvitationToken? {
            val trimmed = value.trim()
            if (trimmed.length != SHORT_LENGTH) return null
            val upper = trimmed.uppercase(Locale.US)
            return if (SHORT_FORMAT.matches(upper)) {
                InvitationToken(upper, isLegacy = false)
            } else {
                null
            }
        }

        fun parse(value: String): InvitationToken? {
            val trimmed = value.trim()
            return when (trimmed.length) {
                SHORT_LENGTH -> parseShort(trimmed)
                LEGACY_HEX_LENGTH -> {
                    val lower = trimmed.lowercase(Locale.US)
                    if (LEGACY_FORMAT.matches(lower)) {
                        InvitationToken(lower, isLegacy = true)
                    } else {
                        null
                    }
                }
                else -> null
            }
        }
    }
}

data class HouseholdMembership(val householdId: String, val memberId: String, val role: String)

data class HouseholdInvitation(val invitationId: String, val expiresAt: String)

data class OwnershipTransfer(val householdId: String, val newOwnerMemberId: String)

enum class HouseholdError {
    AuthRequired,
    Forbidden,
    InvalidInput,
    InvalidInvitation,
    RateLimited,
    MembershipConflict,
    LeaveBlockedOwnerMustTransfer,
    LeaveBlockedOpenBalance,
    LeaveBlockedPendingSettlement,
    IdempotencyConflict,
    NetworkUnavailable,
    NotFound,
    NotConfigured,
    Unknown
}

sealed interface HouseholdResult<out T> {
    data class Success<T>(val value: T) : HouseholdResult<T>
    data class Failure(val error: HouseholdError) : HouseholdResult<Nothing>
}

fun interface InvitationTokenGenerator {
    fun generate(): InvitationToken
}

data class HouseholdMember(val memberId: String, val displayName: String, val role: String)

data class HouseholdSnapshot(
    val householdId: String,
    val currentMemberId: String,
    val name: String,
    val members: List<HouseholdMember>
)
