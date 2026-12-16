package com.unisplit.data.settlement

import com.unisplit.domain.settlement.RequestSettlementParams
import com.unisplit.domain.settlement.SettlementCorrectionRecord
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import com.unisplit.domain.settlement.SettlementReversalRecord

class UnconfiguredSettlementRepository : SettlementRepository {
    override suspend fun requestSettlement(
        params: RequestSettlementParams,
        idempotencyKey: String
    ): SettlementResult<SettlementRecord> = SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun confirmSettlement(
        householdId: String,
        settlementId: String,
        idempotencyKey: String
    ): SettlementResult<String> = SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun rejectSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String> = SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun cancelSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String> = SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun requestCorrection(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<SettlementCorrectionRecord> =
        SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun approveCorrection(
        householdId: String,
        correctionId: String,
        idempotencyKey: String
    ): SettlementResult<SettlementReversalRecord> =
        SettlementResult.Failure(SettlementError.NotConfigured)

    override suspend fun listHouseholdSettlements(
        householdId: String,
        limit: Int,
        offset: Int
    ): SettlementResult<List<SettlementRecord>> =
        SettlementResult.Failure(SettlementError.NotConfigured)
}
