package com.unisplit.presentation.expense

import androidx.lifecycle.SavedStateHandle
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.dashboard.ExpenseEntryMode
import com.unisplit.presentation.dashboard.ReceiptDraft
import java.io.File

internal data class PersistedReceiptRetryTarget(
    val householdId: String,
    val expenseId: String,
    val revisionId: String,
    val isEdit: Boolean,
    val uploadedStoragePath: String? = null
)

internal data class PendingPickSession(
    val userId: String,
    val formToken: String,
    val cameraUri: String?
)

internal data class RestoredExpenseDraft(
    val formToken: String,
    val editingExpenseId: String?,
    val editingExpectedVersion: Int?,
    val expenseAmount: String,
    val expenseDescription: String,
    val expenseDateIso: String,
    val expenseCategoryId: String,
    val expensePayerMemberId: String,
    val expenseParticipantIds: Set<String>,
    val expenseMode: ExpenseEntryMode,
    val customAmounts: Map<String, String>,
    val existingReceiptPath: String?,
    val pendingReceipt: ReceiptDraft?,
    val pendingReceiptFilePath: String?,
    val mutationOperationName: String?,
    val mutationIdempotencyKey: String?,
    val retryTarget: PersistedReceiptRetryTarget?
)

/**
 * Persists in-progress expense form fields, form token, pending picker session (user + form +
 * camera URI), receipt draft file path, expense idempotency key, receipt retry target, and
 * active Fidelity navigation back-stack inside [SavedStateHandle].
 */
@Suppress("TooManyFunctions")
internal class ExpenseFormDraftStore(private val savedStateHandle: SavedStateHandle) {

    fun savePendingPickSession(userId: String, formToken: String, cameraUri: String?) {
        savedStateHandle[KEY_PICK_USER_ID] = userId
        savedStateHandle[KEY_PICK_FORM_TOKEN] = formToken
        savedStateHandle[KEY_PENDING_CAMERA_URI] = cameraUri
    }

    fun consumePendingPickSession(): PendingPickSession? {
        val userId = savedStateHandle.get<String>(KEY_PICK_USER_ID)
        val formToken = savedStateHandle.get<String>(KEY_PICK_FORM_TOKEN)
        val cameraUri = savedStateHandle.get<String>(KEY_PENDING_CAMERA_URI)
        savedStateHandle[KEY_PICK_USER_ID] = null
        savedStateHandle[KEY_PICK_FORM_TOKEN] = null
        savedStateHandle[KEY_PENDING_CAMERA_URI] = null
        if (userId.isNullOrBlank() || formToken.isNullOrBlank()) return null
        return PendingPickSession(userId = userId, formToken = formToken, cameraUri = cameraUri)
    }

    fun clearPendingPickSession() {
        savedStateHandle[KEY_PICK_USER_ID] = null
        savedStateHandle[KEY_PICK_FORM_TOKEN] = null
        savedStateHandle[KEY_PENDING_CAMERA_URI] = null
    }

    fun saveMutationKey(operationName: String, idempotencyKey: String) {
        savedStateHandle[KEY_MUTATION_OP_NAME] = operationName
        savedStateHandle[KEY_MUTATION_OP_KEY] = idempotencyKey
    }

    fun clearMutationKey() {
        savedStateHandle[KEY_MUTATION_OP_NAME] = null
        savedStateHandle[KEY_MUTATION_OP_KEY] = null
    }

    fun saveRetryTarget(target: PersistedReceiptRetryTarget?) {
        if (target == null) {
            savedStateHandle[KEY_RETRY_HOUSEHOLD_ID] = null
            savedStateHandle[KEY_RETRY_EXPENSE_ID] = null
            savedStateHandle[KEY_RETRY_REVISION_ID] = null
            savedStateHandle[KEY_RETRY_IS_EDIT] = null
            savedStateHandle[KEY_RETRY_UPLOADED_PATH] = null
            return
        }
        savedStateHandle[KEY_RETRY_HOUSEHOLD_ID] = target.householdId
        savedStateHandle[KEY_RETRY_EXPENSE_ID] = target.expenseId
        savedStateHandle[KEY_RETRY_REVISION_ID] = target.revisionId
        savedStateHandle[KEY_RETRY_IS_EDIT] = target.isEdit
        savedStateHandle[KEY_RETRY_UPLOADED_PATH] = target.uploadedStoragePath
    }

    fun saveBackStackNames(names: List<String>) {
        savedStateHandle[KEY_BACK_STACK] = ArrayList(names)
    }

    fun getBackStackNames(defaultNames: List<String>): List<String> =
        savedStateHandle.get<ArrayList<String>>(KEY_BACK_STACK)
            ?.takeIf { it.isNotEmpty() }
            ?: defaultNames

    fun getPendingReceiptFilePath(): String? =
        savedStateHandle.get<String>(KEY_PENDING_RECEIPT_FILE)

    fun saveDraft(
        userId: String,
        formToken: String,
        state: DashboardUiState,
        pendingReceiptFilePath: String? = savedStateHandle.get<String>(KEY_PENDING_RECEIPT_FILE)
    ) {
        if (userId.isBlank()) return
        savedStateHandle[KEY_DRAFT_USER_ID] = userId
        savedStateHandle[KEY_FORM_TOKEN] = formToken
        savedStateHandle[KEY_HAS_DRAFT] = true
        savedStateHandle[KEY_EDITING_EXPENSE_ID] = state.editingExpenseId
        savedStateHandle[KEY_EDITING_EXPECTED_VERSION] = state.editingExpectedVersion
        savedStateHandle[KEY_AMOUNT] = state.expenseAmount
        savedStateHandle[KEY_DESCRIPTION] = state.expenseDescription
        savedStateHandle[KEY_DATE_ISO] = state.expenseDateIso
        savedStateHandle[KEY_CATEGORY_ID] = state.expenseCategoryId
        savedStateHandle[KEY_PAYER_ID] = state.expensePayerMemberId
        savedStateHandle[KEY_PARTICIPANT_IDS] = ArrayList(state.expenseParticipantIds)
        savedStateHandle[KEY_MODE] = state.expenseMode.name
        savedStateHandle[KEY_CUSTOM_KEYS] = ArrayList(state.customAmounts.keys)
        savedStateHandle[KEY_CUSTOM_VALUES] = ArrayList(state.customAmounts.values)
        savedStateHandle[KEY_EXISTING_RECEIPT_PATH] = state.existingReceiptPath
        savedStateHandle[KEY_PENDING_RECEIPT_FILE] =
            if (state.pendingReceipt != null) pendingReceiptFilePath else null
        savedStateHandle[KEY_PENDING_RECEIPT_CONTENT_TYPE] =
            state.pendingReceipt?.contentType
    }

    fun restoreDraft(userId: String): RestoredExpenseDraft? {
        val hasDraft = savedStateHandle.get<Boolean>(KEY_HAS_DRAFT) == true
        val savedUserId = savedStateHandle.get<String>(KEY_DRAFT_USER_ID)
        val formToken = savedStateHandle.get<String>(KEY_FORM_TOKEN)
        if (!hasDraft || savedUserId != userId || formToken.isNullOrBlank()) return null

        val keys = savedStateHandle.get<ArrayList<String>>(KEY_CUSTOM_KEYS).orEmpty()
        val values = savedStateHandle.get<ArrayList<String>>(KEY_CUSTOM_VALUES).orEmpty()
        val customMap = keys.zip(values).toMap()
        val mode = savedStateHandle.get<String>(KEY_MODE)
            ?.let { runCatching { ExpenseEntryMode.valueOf(it) }.getOrNull() }
            ?: ExpenseEntryMode.EQUAL

        val receiptFilePath = savedStateHandle.get<String>(KEY_PENDING_RECEIPT_FILE)
        val receiptContentType = savedStateHandle.get<String>(KEY_PENDING_RECEIPT_CONTENT_TYPE)
            ?: "image/jpeg"
        val restoredReceipt = receiptFilePath?.let { path ->
            runCatching {
                val file = File(path)
                if (file.isFile && file.length() > 0L) {
                    ReceiptDraft(
                        id = file.lastModified().takeIf { it > 0L } ?: System.nanoTime(),
                        bytes = file.readBytes(),
                        contentType = receiptContentType
                    )
                } else {
                    null
                }
            }.getOrNull()
        }

        val retryTarget = restoreRetryTarget()

        return RestoredExpenseDraft(
            formToken = formToken,
            editingExpenseId = savedStateHandle.get<String>(KEY_EDITING_EXPENSE_ID),
            editingExpectedVersion = savedStateHandle.get<Int>(KEY_EDITING_EXPECTED_VERSION),
            expenseAmount = savedStateHandle.get<String>(KEY_AMOUNT).orEmpty(),
            expenseDescription = savedStateHandle.get<String>(KEY_DESCRIPTION).orEmpty(),
            expenseDateIso = savedStateHandle.get<String>(KEY_DATE_ISO).orEmpty(),
            expenseCategoryId = savedStateHandle.get<String>(KEY_CATEGORY_ID).orEmpty(),
            expensePayerMemberId = savedStateHandle.get<String>(KEY_PAYER_ID).orEmpty(),
            expenseParticipantIds = savedStateHandle.get<ArrayList<String>>(KEY_PARTICIPANT_IDS)
                ?.toSet().orEmpty(),
            expenseMode = mode,
            customAmounts = customMap,
            existingReceiptPath = savedStateHandle.get<String>(KEY_EXISTING_RECEIPT_PATH),
            pendingReceipt = restoredReceipt,
            pendingReceiptFilePath = receiptFilePath,
            mutationOperationName = savedStateHandle.get<String>(KEY_MUTATION_OP_NAME),
            mutationIdempotencyKey = savedStateHandle.get<String>(KEY_MUTATION_OP_KEY),
            retryTarget = retryTarget
        )
    }

    private fun restoreRetryTarget(): PersistedReceiptRetryTarget? {
        val retryHousehold = savedStateHandle.get<String>(KEY_RETRY_HOUSEHOLD_ID)
        val retryExpense = savedStateHandle.get<String>(KEY_RETRY_EXPENSE_ID)
        val retryRevision = savedStateHandle.get<String>(KEY_RETRY_REVISION_ID)
        if (retryHousehold.isNullOrBlank() ||
            retryExpense.isNullOrBlank() ||
            retryRevision.isNullOrBlank()
        ) {
            return null
        }
        return PersistedReceiptRetryTarget(
            householdId = retryHousehold,
            expenseId = retryExpense,
            revisionId = retryRevision,
            isEdit = savedStateHandle.get<Boolean>(KEY_RETRY_IS_EDIT) == true,
            uploadedStoragePath = savedStateHandle.get<String>(KEY_RETRY_UPLOADED_PATH)
        )
    }

    fun clearDraft(): String? {
        val oldFile = savedStateHandle.get<String>(KEY_PENDING_RECEIPT_FILE)
        savedStateHandle[KEY_HAS_DRAFT] = false
        savedStateHandle[KEY_DRAFT_USER_ID] = null
        savedStateHandle[KEY_FORM_TOKEN] = null
        savedStateHandle[KEY_EDITING_EXPENSE_ID] = null
        savedStateHandle[KEY_EDITING_EXPECTED_VERSION] = null
        savedStateHandle[KEY_AMOUNT] = null
        savedStateHandle[KEY_DESCRIPTION] = null
        savedStateHandle[KEY_DATE_ISO] = null
        savedStateHandle[KEY_CATEGORY_ID] = null
        savedStateHandle[KEY_PAYER_ID] = null
        savedStateHandle[KEY_PARTICIPANT_IDS] = null
        savedStateHandle[KEY_MODE] = null
        savedStateHandle[KEY_CUSTOM_KEYS] = null
        savedStateHandle[KEY_CUSTOM_VALUES] = null
        savedStateHandle[KEY_EXISTING_RECEIPT_PATH] = null
        savedStateHandle[KEY_PENDING_RECEIPT_FILE] = null
        savedStateHandle[KEY_PENDING_RECEIPT_CONTENT_TYPE] = null
        clearPendingPickSession()
        clearMutationKey()
        saveRetryTarget(null)
        return oldFile
    }

    fun clearAll(): String? {
        val oldFile = clearDraft()
        savedStateHandle[KEY_BACK_STACK] = null
        return oldFile
    }

    companion object {
        private const val KEY_BACK_STACK = "t15_fidelity_back_stack"
        private const val KEY_PENDING_CAMERA_URI = "t15_pending_camera_uri"
        private const val KEY_PICK_USER_ID = "t15_pick_user_id"
        private const val KEY_PICK_FORM_TOKEN = "t15_pick_form_token"
        private const val KEY_HAS_DRAFT = "t15_expense_has_draft"
        private const val KEY_DRAFT_USER_ID = "t15_expense_draft_user_id"
        private const val KEY_FORM_TOKEN = "t15_expense_form_token"
        private const val KEY_EDITING_EXPENSE_ID = "t15_expense_editing_id"
        private const val KEY_EDITING_EXPECTED_VERSION = "t15_expense_editing_version"
        private const val KEY_AMOUNT = "t15_expense_amount"
        private const val KEY_DESCRIPTION = "t15_expense_description"
        private const val KEY_DATE_ISO = "t15_expense_date_iso"
        private const val KEY_CATEGORY_ID = "t15_expense_category_id"
        private const val KEY_PAYER_ID = "t15_expense_payer_id"
        private const val KEY_PARTICIPANT_IDS = "t15_expense_participant_ids"
        private const val KEY_MODE = "t15_expense_mode"
        private const val KEY_CUSTOM_KEYS = "t15_expense_custom_keys"
        private const val KEY_CUSTOM_VALUES = "t15_expense_custom_values"
        private const val KEY_EXISTING_RECEIPT_PATH = "t15_expense_existing_receipt"
        private const val KEY_PENDING_RECEIPT_FILE = "t15_expense_pending_receipt_file"
        private const val KEY_PENDING_RECEIPT_CONTENT_TYPE = "t15_expense_pending_receipt_mime"
        private const val KEY_MUTATION_OP_NAME = "t15_expense_mutation_op_name"
        private const val KEY_MUTATION_OP_KEY = "t15_expense_mutation_op_key"
        private const val KEY_RETRY_HOUSEHOLD_ID = "t15_retry_household_id"
        private const val KEY_RETRY_EXPENSE_ID = "t15_retry_expense_id"
        private const val KEY_RETRY_REVISION_ID = "t15_retry_revision_id"
        private const val KEY_RETRY_IS_EDIT = "t15_retry_is_edit"
        private const val KEY_RETRY_UPLOADED_PATH = "t15_retry_uploaded_path"
    }
}
