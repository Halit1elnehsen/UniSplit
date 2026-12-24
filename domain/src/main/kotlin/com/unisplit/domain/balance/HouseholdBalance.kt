package com.unisplit.domain.balance

import com.unisplit.domain.model.MinorAmount

data class BalancePair(
    val debtorMemberId: String,
    val creditorMemberId: String,
    val amount: MinorAmount
) {
    init {
        require(debtorMemberId != creditorMemberId && amount.value > 0)
    }
}

data class MemberBalance(val memberId: String, val netReceivableMinor: Long)

data class HouseholdBalance(
    val householdId: String,
    val pairs: List<BalancePair>,
    val members: List<MemberBalance>
)

data class BalancePeriod(val year: Int, val month: Int) {
    init {
        require(year in MIN_YEAR..MAX_YEAR && month in 1..MONTHS_PER_YEAR)
    }

    private companion object {
        const val MIN_YEAR = 2020
        const val MAX_YEAR = 2100
        const val MONTHS_PER_YEAR = 12
    }
}

// Signed pair amounts use the lower UUID as debtor when positive.
data class PeriodBalancePair(
    val lowMemberId: String,
    val highMemberId: String,
    val openingMinor: Long,
    val movementMinor: Long,
    val closingMinor: Long
) {
    init {
        require(lowMemberId != highMemberId)
        require(Math.addExact(openingMinor, movementMinor) == closingMinor)
    }
}

data class PeriodMemberBalance(
    val memberId: String,
    val openingNetMinor: Long,
    val movementNetMinor: Long,
    val closingNetMinor: Long
) {
    init {
        require(Math.addExact(openingNetMinor, movementNetMinor) == closingNetMinor)
    }
}

data class HouseholdPeriodBalance(
    val householdId: String,
    val period: BalancePeriod,
    val pairs: List<PeriodBalancePair>,
    val members: List<PeriodMemberBalance>,
    val monthlyHouseTotalMinor: Long? = null,
    val myShareMinor: Long? = null
)

enum class BalanceError {
    AuthRequired,
    Forbidden,
    InvalidInput,
    NetworkUnavailable,
    NotConfigured,
    Unknown
}

sealed interface BalanceResult<out T> {
    data class Success<T>(val value: T) : BalanceResult<T>
    data class Failure(val error: BalanceError) : BalanceResult<Nothing>
}
