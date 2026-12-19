package com.unisplit.domain.household

class InvitationToken private constructor(val value: String) {
    override fun toString(): String = "[REDACTED]"

    companion object {
        private val FORMAT = Regex("[0-9a-f]{64}")

        fun parse(value: String): InvitationToken? =
            if (FORMAT.matches(value)) InvitationToken(value) else null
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
