package com.unisplit.domain.settlement

import com.unisplit.domain.model.MinorAmount

data class RequestSettlementParams(
    val householdId: String,
    val receiverMemberId: String,
    val amount: MinorAmount,
    val reason: String = "",
    val expectsReceipt: Boolean = false
) {
    init {
        require(householdId.isNotBlank() && receiverMemberId.isNotBlank())
        require(amount.value in MIN_AMOUNT_KURUS..MAX_AMOUNT_KURUS)
    }

    companion object {
        const val MIN_AMOUNT_KURUS = 1L
        const val MAX_AMOUNT_KURUS = 10_000_000L
    }
}

data class SettlementRecord(
    val settlementId: String,
    val payerMemberId: String,
    val receiverMemberId: String,
    val amount: MinorAmount,
    val status: String,
    val reason: String = "",
    val reversed: Boolean = false,
    val createdAt: String = "",
    val receiptPath: String? = null,
    val receiptFileName: String? = null,
    val receiptPending: Boolean = false
)

data class SettlementCorrectionRecord(
    val correctionId: String,
    val originalSettlementId: String,
    val approvalsCount: Int,
    val reversed: Boolean
)

data class SettlementReversalRecord(
    val correctionId: String,
    val reversalId: String,
    val originalSettlementId: String,
    val amount: MinorAmount
)

enum class SettlementError {
    AuthRequired,
    Forbidden,
    InvalidInput,
    PaymentExceedsDebt,
    PendingConflict,
    VersionConflict,
    MembershipConflict,
    IdempotencyConflict,
    NotFound,
    ReceiptNotFound,
    ReceiptUploadPending,
    ReceiptAlreadyAttached,
    NetworkUnavailable,
    NotConfigured,
    Unknown
}

sealed interface SettlementResult<out T> {
    data class Success<T>(val value: T) : SettlementResult<T>

    data class Failure(val error: SettlementError) : SettlementResult<Nothing>
}
