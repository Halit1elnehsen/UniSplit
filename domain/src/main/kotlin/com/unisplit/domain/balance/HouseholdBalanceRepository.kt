package com.unisplit.domain.balance

interface HouseholdBalanceRepository {
    suspend fun getBalances(householdId: String): BalanceResult<HouseholdBalance>

    suspend fun getPeriodBalances(
        householdId: String,
        period: BalancePeriod
    ): BalanceResult<HouseholdPeriodBalance>
}
