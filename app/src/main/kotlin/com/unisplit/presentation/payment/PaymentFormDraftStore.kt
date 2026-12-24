package com.unisplit.presentation.payment

import androidx.lifecycle.SavedStateHandle
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.dashboard.PaymentPdfDraft
import java.io.File

internal data class PendingPaymentPickSession(val userId: String, val formToken: String)

internal data class PersistedPaymentReceiptRetryTarget(
    val householdId: String,
    val settlementId: String,
    val fileName: String,
    val uploadedStoragePath: String? = null
)

internal data class PersistedAmbiguousPaymentAttempt(
    val householdId: String,
    val receiverMemberId: String,
    val amountMinor: Long,
    val reason: String,
    val expectsReceipt: Boolean,
    val idempotencyKey: String,
    val pdfFileName: String? = null
)

internal data class RestoredPaymentDraft(
    val formToken: String,
    val selectedCreditorMemberId: String,
    val amountInput: String,
    val availablePaymentMinor: Long,
    val reason: String,
    val pendingReceipt: PaymentPdfDraft?,
    val pendingReceiptFilePath: String?,
    val mutationOperationName: String?,
    val mutationIdempotencyKey: String?,
    val retryTarget: PersistedPaymentReceiptRetryTarget?,
    val ambiguousAttempt: PersistedAmbiguousPaymentAttempt?
)

/**
 * T15-grade SavedStateHandle store for payment form fields, PDF pick session,
 * draft PDF file path, settlement request idempotency key, and PDF receipt retry target.
 */
@Suppress("TooManyFunctions")
internal class PaymentFormDraftStore(private val savedStateHandle: SavedStateHandle) {

    fun savePendingPickSession(userId: String, formToken: String) {
        savedStateHandle[KEY_PICK_USER_ID] = userId
        savedStateHandle[KEY_PICK_FORM_TOKEN] = formToken
    }

    fun consumePendingPickSession(): PendingPaymentPickSession? {
        val userId = savedStateHandle.get<String>(KEY_PICK_USER_ID)
        val formToken = savedStateHandle.get<String>(KEY_PICK_FORM_TOKEN)
        savedStateHandle[KEY_PICK_USER_ID] = null
        savedStateHandle[KEY_PICK_FORM_TOKEN] = null
        if (userId.isNullOrBlank() || formToken.isNullOrBlank()) return null
        return PendingPaymentPickSession(userId = userId, formToken = formToken)
    }

    fun clearPendingPickSession() {
        savedStateHandle[KEY_PICK_USER_ID] = null
        savedStateHandle[KEY_PICK_FORM_TOKEN] = null
    }

    fun saveMutationKey(operationName: String, idempotencyKey: String) {
        savedStateHandle[KEY_MUTATION_OP_NAME] = operationName
        savedStateHandle[KEY_MUTATION_OP_KEY] = idempotencyKey
    }

    fun clearMutationKey() {
        savedStateHandle[KEY_MUTATION_OP_NAME] = null
        savedStateHandle[KEY_MUTATION_OP_KEY] = null
    }

    fun saveRetryTarget(target: PersistedPaymentReceiptRetryTarget?) {
        if (target == null) {
            savedStateHandle[KEY_RETRY_HOUSEHOLD_ID] = null
            savedStateHandle[KEY_RETRY_SETTLEMENT_ID] = null
            savedStateHandle[KEY_RETRY_FILE_NAME] = null
            savedStateHandle[KEY_RETRY_UPLOADED_PATH] = null
            return
        }
        savedStateHandle[KEY_RETRY_HOUSEHOLD_ID] = target.householdId
        savedStateHandle[KEY_RETRY_SETTLEMENT_ID] = target.settlementId
        savedStateHandle[KEY_RETRY_FILE_NAME] = target.fileName
        savedStateHandle[KEY_RETRY_UPLOADED_PATH] = target.uploadedStoragePath
    }

    fun saveAmbiguousAttempt(attempt: PersistedAmbiguousPaymentAttempt?) {
        if (attempt == null) {
            savedStateHandle[KEY_AMBIG_HOUSEHOLD_ID] = null
            savedStateHandle[KEY_AMBIG_RECEIVER_ID] = null
            savedStateHandle[KEY_AMBIG_AMOUNT_MINOR] = null
            savedStateHandle[KEY_AMBIG_REASON] = null
            savedStateHandle[KEY_AMBIG_EXPECTS_RECEIPT] = null
            savedStateHandle[KEY_AMBIG_IDEM_KEY] = null
            savedStateHandle[KEY_AMBIG_PDF_NAME] = null
            return
        }
        savedStateHandle[KEY_AMBIG_HOUSEHOLD_ID] = attempt.householdId
        savedStateHandle[KEY_AMBIG_RECEIVER_ID] = attempt.receiverMemberId
        savedStateHandle[KEY_AMBIG_AMOUNT_MINOR] = attempt.amountMinor
        savedStateHandle[KEY_AMBIG_REASON] = attempt.reason
        savedStateHandle[KEY_AMBIG_EXPECTS_RECEIPT] = attempt.expectsReceipt
        savedStateHandle[KEY_AMBIG_IDEM_KEY] = attempt.idempotencyKey
        savedStateHandle[KEY_AMBIG_PDF_NAME] = attempt.pdfFileName
    }

    fun getPendingPdfFilePath(): String? = savedStateHandle.get<String>(KEY_PENDING_PDF_FILE)

    fun saveDraft(
        userId: String,
        formToken: String,
        state: DashboardUiState,
        pendingPdfFilePath: String? = savedStateHandle.get<String>(KEY_PENDING_PDF_FILE)
    ) {
        if (userId.isBlank()) return
        savedStateHandle[KEY_HAS_DRAFT] = true
        savedStateHandle[KEY_DRAFT_USER_ID] = userId
        savedStateHandle[KEY_FORM_TOKEN] = formToken
        savedStateHandle[KEY_RECEIVER_ID] = state.selectedCreditorMemberId
        savedStateHandle[KEY_AMOUNT] = state.paymentAmount
        savedStateHandle[KEY_AVAILABLE_MINOR] = state.availablePaymentMinor
        savedStateHandle[KEY_REASON] = state.paymentReason
        savedStateHandle[KEY_PENDING_PDF_FILE] =
            if (state.pendingPaymentReceipt != null) pendingPdfFilePath else null
        savedStateHandle[KEY_PENDING_PDF_NAME] = state.pendingPaymentReceipt?.fileName
    }

    fun restoreDraft(userId: String): RestoredPaymentDraft? {
        val hasDraft = savedStateHandle.get<Boolean>(KEY_HAS_DRAFT) == true
        val savedUserId = savedStateHandle.get<String>(KEY_DRAFT_USER_ID)
        val formToken = savedStateHandle.get<String>(KEY_FORM_TOKEN)
        if (!hasDraft || savedUserId != userId || formToken.isNullOrBlank()) return null

        val filePath = savedStateHandle.get<String>(KEY_PENDING_PDF_FILE)
        val fileName = savedStateHandle.get<String>(KEY_PENDING_PDF_NAME).orEmpty()
            .ifBlank { "dekont.pdf" }
        val restoredPdf = filePath?.let { path ->
            runCatching {
                val file = File(path)
                if (file.isFile && file.length() > 0L) {
                    val bytes = file.readBytes()
                    if (PaymentReceiptProcessor.isValidPdfBytes(bytes)) {
                        PaymentPdfDraft(
                            id = file.lastModified().takeIf { it > 0L } ?: System.nanoTime(),
                            fileName = fileName,
                            bytes = bytes
                        )
                    } else {
                        null
                    }
                } else {
                    null
                }
            }.getOrNull()
        }

        return RestoredPaymentDraft(
            formToken = formToken,
            selectedCreditorMemberId = savedStateHandle.get<String>(KEY_RECEIVER_ID).orEmpty(),
            amountInput = savedStateHandle.get<String>(KEY_AMOUNT).orEmpty(),
            availablePaymentMinor = savedStateHandle.get<Long>(KEY_AVAILABLE_MINOR) ?: 0L,
            reason = savedStateHandle.get<String>(KEY_REASON).orEmpty(),
            pendingReceipt = restoredPdf,
            pendingReceiptFilePath = filePath,
            mutationOperationName = savedStateHandle.get<String>(KEY_MUTATION_OP_NAME),
            mutationIdempotencyKey = savedStateHandle.get<String>(KEY_MUTATION_OP_KEY),
            retryTarget = restoreRetryTarget(),
            ambiguousAttempt = restoreAmbiguousAttempt()
        )
    }

    private fun restoreAmbiguousAttempt(): PersistedAmbiguousPaymentAttempt? {
        val householdId = savedStateHandle.get<String>(KEY_AMBIG_HOUSEHOLD_ID)
        val receiverId = savedStateHandle.get<String>(KEY_AMBIG_RECEIVER_ID)
        val amountMinor = savedStateHandle.get<Long>(KEY_AMBIG_AMOUNT_MINOR)
        val idempotencyKey = savedStateHandle.get<String>(KEY_AMBIG_IDEM_KEY)
        val hasStrings = !householdId.isNullOrBlank() &&
            !receiverId.isNullOrBlank() &&
            !idempotencyKey.isNullOrBlank()
        if (!hasStrings || amountMinor == null || amountMinor <= 0L) return null
        return PersistedAmbiguousPaymentAttempt(
            householdId = householdId!!,
            receiverMemberId = receiverId!!,
            amountMinor = amountMinor,
            reason = savedStateHandle.get<String>(KEY_AMBIG_REASON).orEmpty(),
            expectsReceipt = savedStateHandle.get<Boolean>(KEY_AMBIG_EXPECTS_RECEIPT) == true,
            idempotencyKey = idempotencyKey!!,
            pdfFileName = savedStateHandle.get<String>(KEY_AMBIG_PDF_NAME)
        )
    }

    private fun restoreRetryTarget(): PersistedPaymentReceiptRetryTarget? {
        val householdId = savedStateHandle.get<String>(KEY_RETRY_HOUSEHOLD_ID)
        val settlementId = savedStateHandle.get<String>(KEY_RETRY_SETTLEMENT_ID)
        if (householdId.isNullOrBlank() || settlementId.isNullOrBlank()) return null
        return PersistedPaymentReceiptRetryTarget(
            householdId = householdId,
            settlementId = settlementId,
            fileName = savedStateHandle.get<String>(KEY_RETRY_FILE_NAME).orEmpty()
                .ifBlank { "dekont.pdf" },
            uploadedStoragePath = savedStateHandle.get<String>(KEY_RETRY_UPLOADED_PATH)
        )
    }

    fun clearDraft(): String? {
        val oldFile = savedStateHandle.get<String>(KEY_PENDING_PDF_FILE)
        savedStateHandle[KEY_HAS_DRAFT] = false
        savedStateHandle[KEY_DRAFT_USER_ID] = null
        savedStateHandle[KEY_FORM_TOKEN] = null
        savedStateHandle[KEY_RECEIVER_ID] = null
        savedStateHandle[KEY_AMOUNT] = null
        savedStateHandle[KEY_AVAILABLE_MINOR] = null
        savedStateHandle[KEY_REASON] = null
        savedStateHandle[KEY_PENDING_PDF_FILE] = null
        savedStateHandle[KEY_PENDING_PDF_NAME] = null
        clearPendingPickSession()
        clearMutationKey()
        saveRetryTarget(null)
        saveAmbiguousAttempt(null)
        return oldFile
    }

    companion object {
        private const val KEY_PICK_USER_ID = "t16_pick_user_id"
        private const val KEY_PICK_FORM_TOKEN = "t16_pick_form_token"
        private const val KEY_HAS_DRAFT = "t16_payment_has_draft"
        private const val KEY_DRAFT_USER_ID = "t16_payment_draft_user_id"
        private const val KEY_FORM_TOKEN = "t16_payment_form_token"
        private const val KEY_RECEIVER_ID = "t16_payment_receiver_id"
        private const val KEY_AMOUNT = "t16_payment_amount"
        private const val KEY_AVAILABLE_MINOR = "t16_payment_available_minor"
        private const val KEY_REASON = "t16_payment_reason"
        private const val KEY_PENDING_PDF_FILE = "t16_payment_pending_pdf_file"
        private const val KEY_PENDING_PDF_NAME = "t16_payment_pending_pdf_name"
        private const val KEY_MUTATION_OP_NAME = "t16_payment_mutation_op_name"
        private const val KEY_MUTATION_OP_KEY = "t16_payment_mutation_op_key"
        private const val KEY_RETRY_HOUSEHOLD_ID = "t16_retry_household_id"
        private const val KEY_RETRY_SETTLEMENT_ID = "t16_retry_settlement_id"
        private const val KEY_RETRY_FILE_NAME = "t16_retry_file_name"
        private const val KEY_RETRY_UPLOADED_PATH = "t16_retry_uploaded_path"
        private const val KEY_AMBIG_HOUSEHOLD_ID = "t16_ambig_household_id"
        private const val KEY_AMBIG_RECEIVER_ID = "t16_ambig_receiver_id"
        private const val KEY_AMBIG_AMOUNT_MINOR = "t16_ambig_amount_minor"
        private const val KEY_AMBIG_REASON = "t16_ambig_reason"
        private const val KEY_AMBIG_EXPECTS_RECEIPT = "t16_ambig_expects_receipt"
        private const val KEY_AMBIG_IDEM_KEY = "t16_ambig_idem_key"
        private const val KEY_AMBIG_PDF_NAME = "t16_ambig_pdf_name"
    }
}
