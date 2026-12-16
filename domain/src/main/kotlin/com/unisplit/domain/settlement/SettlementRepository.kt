package com.unisplit.domain.settlement

interface SettlementRepository {
    suspend fun requestSettlement(
        params: RequestSettlementParams,
        idempotencyKey: String
    ): SettlementResult<SettlementRecord>

    suspend fun confirmSettlement(
        householdId: String,
        settlementId: String,
        idempotencyKey: String
    ): SettlementResult<String>

    suspend fun rejectSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String>

    suspend fun cancelSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String>

    suspend fun requestCorrection(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<SettlementCorrectionRecord>

    suspend fun approveCorrection(
        householdId: String,
        correctionId: String,
        idempotencyKey: String
    ): SettlementResult<SettlementReversalRecord>

    suspend fun listHouseholdSettlements(
        householdId: String,
        limit: Int = DEFAULT_PAGE_LIMIT,
        offset: Int = 0
    ): SettlementResult<List<SettlementRecord>>

    companion object {
        const val DEFAULT_PAGE_LIMIT = 50
    }
}
