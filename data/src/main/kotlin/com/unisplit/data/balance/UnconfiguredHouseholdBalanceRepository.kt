package com.unisplit.data.balance

import com.unisplit.domain.balance.BalanceError
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance

class UnconfiguredHouseholdBalanceRepository : HouseholdBalanceRepository {
    override suspend fun getBalances(householdId: String): BalanceResult<HouseholdBalance> =
        BalanceResult.Failure(BalanceError.NotConfigured)

    override suspend fun getPeriodBalances(
        householdId: String,
        period: BalancePeriod
    ): BalanceResult<HouseholdPeriodBalance> = BalanceResult.Failure(BalanceError.NotConfigured)
}
