package com.unisplit.domain.settlement

@Suppress("TooManyFunctions")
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

    suspend fun uploadSettlementReceipt(
        householdId: String,
        settlementId: String,
        bytes: ByteArray
    ): SettlementResult<String> = SettlementResult.Failure(SettlementError.NotConfigured)

    suspend fun attachSettlementReceipt(
        householdId: String,
        settlementId: String,
        storagePath: String,
        fileName: String
    ): SettlementResult<Unit> = SettlementResult.Failure(SettlementError.NotConfigured)

    suspend fun clearSettlementReceiptRequirement(
        householdId: String,
        settlementId: String
    ): SettlementResult<Unit> = SettlementResult.Failure(SettlementError.NotConfigured)

    suspend fun downloadSettlementReceipt(storagePath: String): SettlementResult<ByteArray> =
        SettlementResult.Failure(SettlementError.NotConfigured)

    companion object {
        const val DEFAULT_PAGE_LIMIT = 50
    }
}
