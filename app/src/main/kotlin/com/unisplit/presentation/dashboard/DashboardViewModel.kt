package com.unisplit.presentation.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.unisplit.domain.balance.BalanceError
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.expense.CreateExpenseRequest
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSplitCalculator
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.expense.SplitMode
import com.unisplit.domain.expense.UpdateExpenseRequest
import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.notification.NotificationError
import com.unisplit.domain.notification.NotificationFeed
import com.unisplit.domain.notification.NotificationItem
import com.unisplit.domain.notification.NotificationRepository
import com.unisplit.domain.notification.NotificationResult
import com.unisplit.domain.realtime.HouseholdRealtimeEvent
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import com.unisplit.domain.settlement.RequestSettlementParams
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import com.unisplit.presentation.expense.ExpenseFormDraftStore
import com.unisplit.presentation.expense.PendingPickSession
import com.unisplit.presentation.expense.PersistedReceiptRetryTarget
import com.unisplit.presentation.expense.ReceiptImageProcessor
import com.unisplit.presentation.payment.PaymentFormDraftStore
import com.unisplit.presentation.payment.PaymentReceiptProcessor
import com.unisplit.presentation.payment.PendingPaymentPickSession
import com.unisplit.presentation.payment.PersistedAmbiguousPaymentAttempt
import com.unisplit.presentation.payment.PersistedPaymentReceiptRetryTarget
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DashboardRoute {
    HOME,
    EXPENSES,
    DEBTS,
    PAYMENTS,
    PROFILE,
    ADD_EXPENSE,
    PAYMENT_FORM,
    CREATE_HOUSEHOLD,
    JOIN_HOUSEHOLD
}

enum class ExpenseEntryMode {
    EQUAL,
    CUSTOM
}

enum class DashboardFeedback {
    HOUSEHOLD_CREATED,
    HOUSEHOLD_JOINED,
    HOUSEHOLD_LEFT,
    LEAVE_BLOCKED_OWNER_TRANSFER,
    LEAVE_BLOCKED_OPEN_BALANCE,
    LEAVE_BLOCKED_PENDING_SETTLEMENT,
    EXPENSE_CREATED,
    EXPENSE_UPDATED,
    EXPENSE_CANCELLED,
    PAYMENT_REQUESTED,
    PAYMENT_CONFIRMED,
    PAYMENT_REJECTED,
    PAYMENT_CANCELLED,
    ACTION_FAILED,
    REFRESH_FAILED,
    RECEIPT_UPLOAD_FAILED,
    RECEIPT_LOAD_FAILED,
    PAYMENT_RECEIPT_INVALID_PDF,
    PAYMENT_RECEIPT_TOO_LARGE,
    PAYMENT_RECEIPT_UPLOAD_FAILED,
    PAYMENT_RECEIPT_LOAD_FAILED,
    PAYMENT_RECEIPT_UPLOAD_PENDING,
    PAYMENT_RECEIPT_ALREADY_ATTACHED
}

private data class PendingReceiptAttachTarget(
    val householdId: String,
    val expenseId: String,
    val revisionId: String,
    val isEdit: Boolean,
    val uploadedStoragePath: String? = null
) {
    fun toPersisted() = PersistedReceiptRetryTarget(
        householdId = householdId,
        expenseId = expenseId,
        revisionId = revisionId,
        isEdit = isEdit,
        uploadedStoragePath = uploadedStoragePath
    )
}

private data class EarlyReceiptDelivery(
    val expectedUserId: String,
    val expectedFormToken: String,
    val bytes: ByteArray?,
    val contentType: String,
    val persistedFilePath: String?,
    val isFailure: Boolean
)

class ReceiptDraft(val id: Long, val bytes: ByteArray, val contentType: String = "image/jpeg") {
    override fun equals(other: Any?): Boolean = other is ReceiptDraft && other.id == id

    override fun hashCode(): Int = id.hashCode()
}

class PaymentPdfDraft(val id: Long, val fileName: String, val bytes: ByteArray) {
    val sizeBytes: Int get() = bytes.size

    override fun equals(other: Any?): Boolean = other is PaymentPdfDraft && other.id == id

    override fun hashCode(): Int = id.hashCode()
}

data class ViewingPaymentPdf(
    val storagePath: String,
    val fileName: String,
    val bytes: ByteArray? = null,
    val isLoading: Boolean = false,
    val hasError: Boolean = false
) {
    override fun equals(other: Any?): Boolean = other is ViewingPaymentPdf &&
        storagePath == other.storagePath &&
        fileName == other.fileName &&
        isLoading == other.isLoading &&
        hasError == other.hasError &&
        (
            bytes === other.bytes ||
                (bytes != null && other.bytes != null && bytes.size == other.bytes.size)
            )

    override fun hashCode(): Int =
        31 * storagePath.hashCode() + fileName.hashCode() + (bytes?.size ?: 0)
}

private data class PendingPaymentReceiptRetryTarget(
    val householdId: String,
    val settlementId: String,
    val fileName: String,
    val uploadedStoragePath: String? = null
) {
    fun toPersisted() = PersistedPaymentReceiptRetryTarget(
        householdId = householdId,
        settlementId = settlementId,
        fileName = fileName,
        uploadedStoragePath = uploadedStoragePath
    )
}

private data class EarlyPaymentPdfDelivery(
    val expectedUserId: String,
    val expectedFormToken: String,
    val bytes: ByteArray?,
    val fileName: String,
    val persistedFilePath: String?,
    val failureFeedback: DashboardFeedback?
)

data class DashboardUiState(
    val userId: String = "",
    val userEmail: String = "",
    val route: DashboardRoute = DashboardRoute.HOME,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isSubmitting: Boolean = false,
    val household: HouseholdSnapshot? = null,
    val balance: HouseholdBalance? = null,
    val periodBalance: HouseholdPeriodBalance? = null,
    val expenses: List<ExpenseSummary> = emptyList(),
    val categories: List<ExpenseCategory> = emptyList(),
    val settlements: List<SettlementRecord> = emptyList(),
    val notifications: List<NotificationItem> = emptyList(),
    val unreadNotificationsCount: Int = 0,
    val expenseRevisionHistory: Map<String, List<ExpenseRevision>> = emptyMap(),
    val activeInvitationCode: String? = null,
    val invitationTokenCandidate: String? = null,
    val invitationExpiresAt: String? = null,
    val selectedCreditorMemberId: String = "",
    val expenseAmount: String = "",
    val expenseDescription: String = "",
    val expenseDateIso: String = AppTime.today().toString(),
    val expenseCategoryId: String = "",
    val expensePayerMemberId: String = "",
    val expenseParticipantIds: Set<String> = emptySet(),
    val expenseMode: ExpenseEntryMode = ExpenseEntryMode.EQUAL,
    val customAmounts: Map<String, String> = emptyMap(),
    val editingExpenseId: String? = null,
    val editingExpectedVersion: Int? = null,
    val pendingReceipt: ReceiptDraft? = null,
    val existingReceiptPath: String? = null,
    val loadedReceipts: Map<String, ByteArray> = emptyMap(),
    val invitationToken: String = "",
    val householdName: String = "",
    val paymentAmount: String = "",
    val paymentReason: String = "",
    val availablePaymentMinor: Long = 0L,
    val pendingPaymentReceipt: PaymentPdfDraft? = null,
    val hasPendingPaymentReceiptRetry: Boolean = false,
    val loadedPaymentReceipts: Map<String, ByteArray> = emptyMap(),
    val viewingPaymentReceipt: ViewingPaymentPdf? = null,
    val error: DashboardLoadError? = null,
    val actionError: DashboardLoadError? = null,
    val feedback: DashboardFeedback? = null,
    val leaveErrorFeedback: DashboardFeedback? = null
)

enum class DashboardLoadError {
    NETWORK,
    FORBIDDEN,
    NOT_CONFIGURED,
    GENERAL
}

@HiltViewModel
@Suppress("TooManyFunctions", "LargeClass", "LongParameterList")
class DashboardViewModel @Inject constructor(
    private val householdRepository: HouseholdRepository,
    private val balanceRepository: HouseholdBalanceRepository,
    private val expenseRepository: ExpenseRepository,
    private val settlementRepository: SettlementRepository,
    private val invitationTokenGenerator: InvitationTokenGenerator,
    private val realtimeRepository: HouseholdRealtimeRepository =
        HouseholdRealtimeRepository { emptyFlow() },
    private val notificationRepository: NotificationRepository = NoOpNotificationRepository,
    savedStateHandle: SavedStateHandle = SavedStateHandle()
) : ViewModel() {
    private val draftStore = ExpenseFormDraftStore(savedStateHandle)
    private val paymentDraftStore = PaymentFormDraftStore(savedStateHandle)
    private val mutableState = MutableStateFlow(DashboardUiState())
    val state: StateFlow<DashboardUiState> = mutableState.asStateFlow()
    private val operationKeys = mutableMapOf<String, String>()
    private var boundUserId: String? = null
    private var selectedLocale: String = java.util.Locale.getDefault().language
    private var subscribedHouseholdId: String? = null
    private var realtimeJob: Job? = null
    private var realtimeDebounceJob: Job? = null
    private var activeSyncJob: Job? = null
    private var pendingResync = false
    private var pendingPullRefresh = false
    private var householdSessionGeneration = 0L
    private val householdDataJobs = mutableSetOf<Job>()
    private var activePushToken: String? = null
    private var pendingReceiptRetryTarget: PendingReceiptAttachTarget? = null
    private var pendingPaymentReceiptRetryTarget: PendingPaymentReceiptRetryTarget? = null
    private var pendingAmbiguousPaymentAttempt: PersistedAmbiguousPaymentAttempt? = null
    private var activeFormToken: String = UUID.randomUUID().toString()
    private var activePaymentFormToken: String = UUID.randomUUID().toString()
    private var pendingEarlyDelivery: EarlyReceiptDelivery? = null
    private var pendingEarlyPaymentPdfDelivery: EarlyPaymentPdfDelivery? = null

    fun start(userId: String, email: String) {
        if (boundUserId == userId) return
        stopRealtimeSubscription()
        activeSyncJob?.cancel()
        activeSyncJob = null
        pendingResync = false
        pendingPullRefresh = false
        boundUserId = userId
        selectedLocale = systemLocale()
        operationKeys.clear()
        pendingReceiptRetryTarget = null
        pendingPaymentReceiptRetryTarget = null
        pendingAmbiguousPaymentAttempt = null
        val restored = draftStore.restoreDraft(userId)
        val baseState = if (restored != null) {
            activeFormToken = restored.formToken
            if (!restored.mutationOperationName.isNullOrBlank() &&
                !restored.mutationIdempotencyKey.isNullOrBlank()
            ) {
                operationKeys[restored.mutationOperationName] = restored.mutationIdempotencyKey
            }
            pendingReceiptRetryTarget = restored.retryTarget?.let { rt ->
                PendingReceiptAttachTarget(
                    householdId = rt.householdId,
                    expenseId = rt.expenseId,
                    revisionId = rt.revisionId,
                    isEdit = rt.isEdit,
                    uploadedStoragePath = rt.uploadedStoragePath
                )
            }
            DashboardUiState(
                userId = userId,
                userEmail = email,
                editingExpenseId = restored.editingExpenseId,
                editingExpectedVersion = restored.editingExpectedVersion,
                expenseAmount = restored.expenseAmount,
                expenseDescription = restored.expenseDescription,
                expenseDateIso = restored.expenseDateIso.ifBlank { AppTime.today().toString() },
                expenseCategoryId = restored.expenseCategoryId,
                expensePayerMemberId = restored.expensePayerMemberId,
                expenseParticipantIds = restored.expenseParticipantIds,
                expenseMode = restored.expenseMode,
                customAmounts = restored.customAmounts,
                existingReceiptPath = restored.existingReceiptPath,
                pendingReceipt = restored.pendingReceipt
            )
        } else {
            activeFormToken = UUID.randomUUID().toString()
            ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
            DashboardUiState(userId = userId, userEmail = email)
        }
        val initialState = restorePaymentDraftState(userId, baseState)
        mutableState.value = initialState.copy(isLoading = true)
        flushPendingEarlyDelivery(userId)
        flushPendingEarlyPaymentPdfDelivery(userId)
        launchSync(showInitialLoading = true, showPullRefresh = false)
    }

    private fun restorePaymentDraftState(
        userId: String,
        baseState: DashboardUiState
    ): DashboardUiState {
        val restoredPayment = paymentDraftStore.restoreDraft(userId) ?: run {
            activePaymentFormToken = UUID.randomUUID().toString()
            PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.clearDraft())
            return baseState
        }
        activePaymentFormToken = restoredPayment.formToken
        if (!restoredPayment.mutationOperationName.isNullOrBlank() &&
            !restoredPayment.mutationIdempotencyKey.isNullOrBlank()
        ) {
            operationKeys[restoredPayment.mutationOperationName] =
                restoredPayment.mutationIdempotencyKey
        }
        pendingPaymentReceiptRetryTarget = restoredPayment.retryTarget?.let { rt ->
            PendingPaymentReceiptRetryTarget(
                householdId = rt.householdId,
                settlementId = rt.settlementId,
                fileName = rt.fileName,
                uploadedStoragePath = rt.uploadedStoragePath
            )
        }
        pendingAmbiguousPaymentAttempt = restoredPayment.ambiguousAttempt
        return baseState.copy(
            selectedCreditorMemberId = restoredPayment.selectedCreditorMemberId,
            paymentAmount = restoredPayment.amountInput,
            availablePaymentMinor = restoredPayment.availablePaymentMinor,
            paymentReason = restoredPayment.reason,
            pendingPaymentReceipt = restoredPayment.pendingReceipt,
            hasPendingPaymentReceiptRetry = pendingPaymentReceiptRetryTarget != null ||
                pendingAmbiguousPaymentAttempt != null ||
                !restoredPayment.mutationIdempotencyKey.isNullOrBlank()
        )
    }

    fun clear() {
        householdSessionGeneration += 1
        stopRealtimeSubscription()
        activeSyncJob?.cancel()
        activeSyncJob = null
        cancelHouseholdDataJobs()
        pendingResync = false
        pendingPullRefresh = false
        boundUserId = null
        activePushToken = null
        operationKeys.clear()
        pendingReceiptRetryTarget = null
        pendingPaymentReceiptRetryTarget = null
        pendingAmbiguousPaymentAttempt = null
        activeFormToken = UUID.randomUUID().toString()
        activePaymentFormToken = UUID.randomUUID().toString()
        pendingEarlyDelivery?.let { ReceiptImageProcessor.deleteFileQuietly(it.persistedFilePath) }
        pendingEarlyDelivery = null
        pendingEarlyPaymentPdfDelivery?.let {
            PaymentReceiptProcessor.deleteFileQuietly(it.persistedFilePath)
        }
        pendingEarlyPaymentPdfDelivery = null
        ReceiptImageProcessor.deleteFileQuietly(draftStore.clearAll())
        PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.clearDraft())
        mutableState.value = DashboardUiState()
    }

    fun beginReceiptPick(cameraUri: String? = null): Boolean {
        val uid = boundUserId ?: return false
        draftStore.savePendingPickSession(uid, activeFormToken, cameraUri)
        return true
    }

    internal fun consumePendingPickSession(): PendingPickSession? =
        draftStore.consumePendingPickSession()

    fun clearPendingPickSession() {
        draftStore.clearPendingPickSession()
    }

    fun beginPaymentReceiptPick(): Boolean {
        val uid = boundUserId ?: return false
        persistPaymentDraft(mutableState.value)
        paymentDraftStore.savePendingPickSession(uid, activePaymentFormToken)
        return true
    }

    internal fun consumePendingPaymentPickSession(): PendingPaymentPickSession? =
        paymentDraftStore.consumePendingPickSession()

    fun clearPendingPaymentPickSession() {
        paymentDraftStore.clearPendingPickSession()
    }

    fun deliverPickedPaymentReceipt(
        expectedUserId: String,
        expectedFormToken: String,
        bytes: ByteArray,
        fileName: String,
        persistedFilePath: String? = null
    ) {
        val currentUser = boundUserId
        when {
            bytes.isEmpty() -> {
                PaymentReceiptProcessor.deleteFileQuietly(persistedFilePath)
                deliverPickedPaymentReceiptFailure(
                    expectedUserId = expectedUserId,
                    expectedFormToken = expectedFormToken,
                    feedback = DashboardFeedback.PAYMENT_RECEIPT_INVALID_PDF
                )
            }
            currentUser == null -> {
                pendingEarlyPaymentPdfDelivery?.let {
                    PaymentReceiptProcessor.deleteFileQuietly(it.persistedFilePath)
                }
                pendingEarlyPaymentPdfDelivery = EarlyPaymentPdfDelivery(
                    expectedUserId = expectedUserId,
                    expectedFormToken = expectedFormToken,
                    bytes = bytes,
                    fileName = fileName,
                    persistedFilePath = persistedFilePath,
                    failureFeedback = null
                )
            }
            currentUser != expectedUserId || activePaymentFormToken != expectedFormToken -> {
                PaymentReceiptProcessor.deleteFileQuietly(persistedFilePath)
            }
            else -> onPaymentReceiptSelected(bytes, fileName, persistedFilePath)
        }
    }

    fun deliverPickedPaymentReceiptFailure(
        expectedUserId: String,
        expectedFormToken: String,
        feedback: DashboardFeedback
    ) {
        val currentUser = boundUserId
        if (currentUser == null) {
            pendingEarlyPaymentPdfDelivery?.let {
                PaymentReceiptProcessor.deleteFileQuietly(it.persistedFilePath)
            }
            pendingEarlyPaymentPdfDelivery = EarlyPaymentPdfDelivery(
                expectedUserId = expectedUserId,
                expectedFormToken = expectedFormToken,
                bytes = null,
                fileName = "",
                persistedFilePath = null,
                failureFeedback = feedback
            )
            return
        }
        if (currentUser != expectedUserId || activePaymentFormToken != expectedFormToken) return
        applyPaymentReceiptFailure(feedback)
    }

    private fun flushPendingEarlyPaymentPdfDelivery(activeUserId: String) {
        val delivery = pendingEarlyPaymentPdfDelivery ?: return
        pendingEarlyPaymentPdfDelivery = null
        if (delivery.expectedUserId != activeUserId ||
            delivery.expectedFormToken != activePaymentFormToken
        ) {
            PaymentReceiptProcessor.deleteFileQuietly(delivery.persistedFilePath)
            return
        }
        val failure = delivery.failureFeedback
        if (failure != null || delivery.bytes == null) {
            applyPaymentReceiptFailure(failure ?: DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED)
        } else {
            onPaymentReceiptSelected(delivery.bytes, delivery.fileName, delivery.persistedFilePath)
        }
    }

    private fun applyPaymentReceiptFailure(feedback: DashboardFeedback) {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = feedback
            )
        }
    }

    private fun persistPaymentDraft(
        snapshot: DashboardUiState,
        pendingPdfFilePath: String? = UNCHANGED_PATH
    ) {
        val uid = boundUserId ?: return
        val resolvedPath = if (pendingPdfFilePath == UNCHANGED_PATH) {
            paymentDraftStore.getPendingPdfFilePath()
        } else {
            pendingPdfFilePath
        }
        paymentDraftStore.saveDraft(uid, activePaymentFormToken, snapshot, resolvedPath)
    }

    fun deliverPickedReceipt(
        expectedUserId: String,
        expectedFormToken: String,
        bytes: ByteArray,
        contentType: String = "image/jpeg",
        persistedFilePath: String? = null
    ) {
        val currentUser = boundUserId
        when {
            bytes.isEmpty() -> {
                ReceiptImageProcessor.deleteFileQuietly(persistedFilePath)
                deliverPickedReceiptFailure(expectedUserId, expectedFormToken)
            }
            currentUser == null -> {
                pendingEarlyDelivery?.let {
                    ReceiptImageProcessor.deleteFileQuietly(it.persistedFilePath)
                }
                pendingEarlyDelivery = EarlyReceiptDelivery(
                    expectedUserId = expectedUserId,
                    expectedFormToken = expectedFormToken,
                    bytes = bytes,
                    contentType = contentType,
                    persistedFilePath = persistedFilePath,
                    isFailure = false
                )
            }
            currentUser != expectedUserId || activeFormToken != expectedFormToken -> {
                ReceiptImageProcessor.deleteFileQuietly(persistedFilePath)
            }
            else -> onReceiptSelected(bytes, contentType, persistedFilePath)
        }
    }

    fun deliverPickedReceiptFailure(expectedUserId: String, expectedFormToken: String) {
        val currentUser = boundUserId
        if (currentUser == null) {
            pendingEarlyDelivery?.let {
                ReceiptImageProcessor.deleteFileQuietly(it.persistedFilePath)
            }
            pendingEarlyDelivery = EarlyReceiptDelivery(
                expectedUserId = expectedUserId,
                expectedFormToken = expectedFormToken,
                bytes = null,
                contentType = "image/jpeg",
                persistedFilePath = null,
                isFailure = true
            )
            return
        }
        if (currentUser != expectedUserId || activeFormToken != expectedFormToken) return
        onReceiptLoadFailed()
    }

    private fun flushPendingEarlyDelivery(activeUserId: String) {
        val delivery = pendingEarlyDelivery ?: return
        pendingEarlyDelivery = null
        if (delivery.expectedUserId != activeUserId ||
            delivery.expectedFormToken != activeFormToken
        ) {
            ReceiptImageProcessor.deleteFileQuietly(delivery.persistedFilePath)
            return
        }
        if (delivery.isFailure || delivery.bytes == null) {
            onReceiptLoadFailed()
        } else {
            onReceiptSelected(delivery.bytes, delivery.contentType, delivery.persistedFilePath)
        }
    }

    fun getSavedBackStackNames(): List<String> = draftStore.getBackStackNames(listOf("DASHBOARD"))

    fun saveBackStackNames(names: List<String>) {
        draftStore.saveBackStackNames(names)
    }

    fun onReceiptLoadFailed() {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = DashboardFeedback.RECEIPT_LOAD_FAILED
            )
        }
    }

    override fun onCleared() {
        stopRealtimeSubscription()
        activeSyncJob?.cancel()
        cancelHouseholdDataJobs()
        super.onCleared()
    }

    private fun trackHouseholdDataJob(job: Job) {
        householdDataJobs += job
        job.invokeOnCompletion { householdDataJobs.remove(job) }
    }

    private fun cancelHouseholdDataJobs() {
        householdDataJobs.toList().forEach { it.cancel() }
        householdDataJobs.clear()
    }

    fun refresh() {
        val current = mutableState.value
        if (current.userId.isBlank()) return
        if (current.household == null) {
            if (current.isLoading) return
            launchSync(showInitialLoading = true, showPullRefresh = false)
        } else {
            launchSync(showInitialLoading = false, showPullRefresh = false)
        }
    }

    fun pullToRefresh() {
        val current = mutableState.value
        if (current.userId.isBlank() || current.isLoading || current.isRefreshing) return
        launchSync(showInitialLoading = false, showPullRefresh = true)
    }

    private fun launchSync(showInitialLoading: Boolean, showPullRefresh: Boolean) {
        if (activeSyncJob?.isActive == true) {
            pendingResync = true
            if (showPullRefresh) {
                pendingPullRefresh = true
                mutableState.update {
                    it.copy(isRefreshing = true, actionError = null, feedback = null)
                }
            }
            return
        }
        activeSyncJob = viewModelScope.launch {
            var nextInitial = showInitialLoading
            var nextPull = showPullRefresh
            try {
                while (true) {
                    if (nextInitial) {
                        mutableState.update { it.copy(isLoading = true, error = null) }
                    } else if (nextPull) {
                        mutableState.update {
                            it.copy(isRefreshing = true, actionError = null, feedback = null)
                        }
                    }
                    syncOnce(
                        preserveExistingOnFailure = !nextInitial,
                        notifyFailure = nextPull
                    )
                    if (!pendingResync || mutableState.value.userId.isBlank()) {
                        mutableState.update { it.copy(isLoading = false, isRefreshing = false) }
                        break
                    }
                    pendingResync = false
                    nextInitial = false
                    nextPull = pendingPullRefresh
                    pendingPullRefresh = false
                    if (!nextPull) {
                        mutableState.update { it.copy(isLoading = false, isRefreshing = false) }
                    }
                }
            } finally {
                pendingPullRefresh = false
                mutableState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    private suspend fun syncOnce(preserveExistingOnFailure: Boolean, notifyFailure: Boolean) {
        when (val home = householdRepository.getMyHousehold()) {
            is HouseholdResult.Failure -> {
                if (home.error == HouseholdError.NotFound) {
                    stopRealtimeSubscription()
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            household = null,
                            balance = null,
                            periodBalance = null,
                            expenses = emptyList(),
                            categories = emptyList(),
                            settlements = emptyList(),
                            notifications = emptyList(),
                            unreadNotificationsCount = 0,
                            error = null
                        )
                    }
                } else {
                    val loadError = home.error.toLoadError()
                    mutableState.update { old ->
                        old.copy(
                            isLoading = false,
                            isRefreshing = pendingPullRefresh,
                            error = if (preserveExistingOnFailure && old.household != null) {
                                old.error
                            } else {
                                loadError
                            },
                            actionError = if (notifyFailure) loadError else old.actionError,
                            feedback = if (notifyFailure) {
                                DashboardFeedback.REFRESH_FAILED
                            } else {
                                old.feedback
                            }
                        )
                    }
                }
            }
            is HouseholdResult.Success -> {
                ensureRealtimeSubscription(home.value.householdId)
                loadHouseholdData(home.value, preserveExistingOnFailure, notifyFailure)
            }
        }
    }

    private fun ensureRealtimeSubscription(householdId: String) {
        if (subscribedHouseholdId == householdId && realtimeJob?.isActive == true) return
        stopRealtimeSubscription()
        subscribedHouseholdId = householdId
        realtimeJob = viewModelScope.launch {
            realtimeRepository.observeHousehold(householdId).collect { event ->
                if (subscribedHouseholdId != householdId) return@collect
                when (event) {
                    HouseholdRealtimeEvent.DATA_CHANGED -> {
                        realtimeDebounceJob?.cancel()
                        realtimeDebounceJob = viewModelScope.launch {
                            delay(REALTIME_DEBOUNCE_MS)
                            if (subscribedHouseholdId == householdId &&
                                mutableState.value.userId.isNotBlank()
                            ) {
                                launchSync(showInitialLoading = false, showPullRefresh = false)
                            }
                        }
                    }
                    HouseholdRealtimeEvent.RECONNECTED -> {
                        realtimeDebounceJob?.cancel()
                        if (mutableState.value.userId.isNotBlank()) {
                            launchSync(showInitialLoading = false, showPullRefresh = false)
                        }
                    }
                }
            }
        }
    }

    private fun stopRealtimeSubscription() {
        subscribedHouseholdId = null
        realtimeDebounceJob?.cancel()
        realtimeDebounceJob = null
        realtimeJob?.cancel()
        realtimeJob = null
    }

    private suspend fun loadHouseholdData(
        household: HouseholdSnapshot,
        preserveExistingOnFailure: Boolean,
        notifyFailure: Boolean
    ) {
        applyHouseholdSnapshot(household)
        val balanceTask = viewModelScope.async {
            balanceRepository.getBalances(household.householdId)
        }
        val periodBalanceTask = viewModelScope.async {
            balanceRepository.getPeriodBalances(household.householdId, currentPeriod())
        }
        val expensesTask = viewModelScope.async {
            expenseRepository.listHouseholdExpenses(household.householdId)
        }
        val categoriesTask = viewModelScope.async {
            expenseRepository.listCategories(currentLocale())
        }
        val settlementsTask = viewModelScope.async {
            settlementRepository.listHouseholdSettlements(household.householdId)
        }
        val notificationsTask = viewModelScope.async {
            notificationRepository.listNotifications(household.householdId)
        }
        applyLoadedResources(
            balance = balanceTask.await(),
            periodBalance = periodBalanceTask.await(),
            expenses = expensesTask.await(),
            categories = categoriesTask.await(),
            settlements = settlementsTask.await(),
            notifications = notificationsTask.await(),
            preserveExistingOnFailure = preserveExistingOnFailure,
            notifyFailure = notifyFailure
        )
    }

    private fun applyHouseholdSnapshot(household: HouseholdSnapshot) {
        val activeMemberIds = household.members.map { member -> member.memberId }.toSet()
        mutableState.update { old ->
            val preserveDraft =
                old.household == null || old.household.householdId == household.householdId
            val nextPayer = if (preserveDraft && old.expensePayerMemberId in activeMemberIds) {
                old.expensePayerMemberId
            } else {
                household.currentMemberId
            }
            val nextParticipants = if (preserveDraft && old.expenseParticipantIds.isNotEmpty()) {
                old.expenseParticipantIds.intersect(activeMemberIds).ifEmpty { activeMemberIds }
            } else {
                activeMemberIds
            }
            old.copy(
                household = household,
                error = null,
                expensePayerMemberId = nextPayer,
                expenseParticipantIds = nextParticipants
            )
        }
    }

    @Suppress("LongParameterList", "LongMethod")
    private fun applyLoadedResources(
        balance: BalanceResult<HouseholdBalance>,
        periodBalance: BalanceResult<HouseholdPeriodBalance>,
        expenses: ExpenseResult<List<ExpenseSummary>>,
        categories: ExpenseResult<List<ExpenseCategory>>,
        settlements: SettlementResult<List<SettlementRecord>>,
        notifications: NotificationResult<NotificationFeed>,
        preserveExistingOnFailure: Boolean,
        notifyFailure: Boolean
    ) {
        val failureError = firstResourceLoadError(balance, expenses, categories, settlements)
        val failed = failureError != null
        val loadedFeed = (notifications as? NotificationResult.Success)?.value
        mutableState.update { old ->
            val loadedCategories = resolveOrPreserve(
                (categories as? ExpenseResult.Success)?.value,
                old.categories,
                emptyList(),
                preserveExistingOnFailure
            )
            old.copy(
                isLoading = false,
                isRefreshing = pendingPullRefresh,
                balance = resolveOrPreserve(
                    (balance as? BalanceResult.Success)?.value,
                    old.balance,
                    null,
                    preserveExistingOnFailure
                ),
                periodBalance = resolveOrPreserve(
                    (periodBalance as? BalanceResult.Success)?.value,
                    old.periodBalance,
                    null,
                    preserveExistingOnFailure
                ),
                expenses = resolveOrPreserve(
                    (expenses as? ExpenseResult.Success)?.value,
                    old.expenses,
                    emptyList(),
                    preserveExistingOnFailure
                ),
                categories = loadedCategories,
                expenseCategoryId = old.expenseCategoryId.ifBlank {
                    loadedCategories.firstOrNull()?.id.orEmpty()
                },
                settlements = resolveOrPreserve(
                    (settlements as? SettlementResult.Success)?.value,
                    old.settlements,
                    emptyList(),
                    preserveExistingOnFailure
                ),
                notifications = loadedFeed?.items ?: if (preserveExistingOnFailure) {
                    old.notifications
                } else {
                    emptyList()
                },
                unreadNotificationsCount =
                loadedFeed?.unreadCount ?: if (preserveExistingOnFailure) {
                    old.unreadNotificationsCount
                } else {
                    0
                },
                error = if (failed && !preserveExistingOnFailure) {
                    failureError
                } else {
                    null
                },
                actionError = if (failed && notifyFailure) failureError else old.actionError,
                feedback = if (failed && notifyFailure) {
                    DashboardFeedback.REFRESH_FAILED
                } else {
                    old.feedback
                }
            )
        }
    }

    private fun firstResourceLoadError(
        balance: BalanceResult<HouseholdBalance>,
        expenses: ExpenseResult<List<ExpenseSummary>>,
        categories: ExpenseResult<List<ExpenseCategory>>,
        settlements: SettlementResult<List<SettlementRecord>>
    ): DashboardLoadError? = (balance as? BalanceResult.Failure)?.error?.toLoadError()
        ?: (expenses as? ExpenseResult.Failure)?.error?.toLoadError()
        ?: (categories as? ExpenseResult.Failure)?.error?.toLoadError()
        ?: (settlements as? SettlementResult.Failure)?.error?.toLoadError()

    private fun <T> resolveOrPreserve(loaded: T?, existing: T, fallback: T, preserve: Boolean): T =
        loaded ?: if (preserve) existing else fallback

    fun navigate(route: DashboardRoute) {
        mutableState.update { it.copy(route = route, actionError = null, feedback = null) }
    }

    fun clearFeedback() = mutableState.update { it.copy(feedback = null) }

    fun setLocale(locale: String) {
        if (locale !in setOf("tr", "en", "ar") || selectedLocale == locale) return
        selectedLocale = locale
        val tokenToSync = activePushToken
        if (!tokenToSync.isNullOrBlank() && mutableState.value.userId.isNotBlank()) {
            viewModelScope.launch {
                notificationRepository.registerPushToken(token = tokenToSync, locale = locale)
            }
        }
        val householdId = mutableState.value.household?.householdId ?: return
        viewModelScope.launch {
            when (val result = expenseRepository.listCategories(locale)) {
                is ExpenseResult.Success -> mutableState.update {
                    it.copy(categories = result.value)
                }
                is ExpenseResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    fun registerPushToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty() || mutableState.value.userId.isBlank()) return
        activePushToken = trimmed
        viewModelScope.launch {
            notificationRepository.registerPushToken(
                token = trimmed,
                platform = NotificationRepository.PLATFORM_ANDROID,
                locale = currentLocale()
            )
        }
    }

    /**
     * Flushes any pending offline-sign-out token and registers the current device token.
     * Returns true only when [pendingUnregisterToken] was cleanly resolved on the server
     * (unregistered or atomically reassigned via register_push_token) and may be cleared.
     */
    suspend fun syncPushTokens(currentToken: String?, pendingUnregisterToken: String?): Boolean {
        val current = currentToken?.trim().orEmpty()
        val pending = pendingUnregisterToken?.trim().orEmpty()
        if (mutableState.value.userId.isBlank()) return false

        val pendingResolved = when {
            pending.isEmpty() -> true
            pending != current -> {
                val res = notificationRepository.unregisterPushToken(pending)
                res is NotificationResult.Success && res.value
            }
            else -> false
        }

        val registerSucceeded = if (current.isNotEmpty()) {
            activePushToken = current
            notificationRepository.registerPushToken(
                token = current,
                platform = NotificationRepository.PLATFORM_ANDROID,
                locale = currentLocale()
            ) is NotificationResult.Success
        } else {
            false
        }

        return if (pending.isNotEmpty() && pending == current) {
            registerSucceeded
        } else {
            pendingResolved
        }
    }

    fun currentPushToken(): String? = activePushToken

    suspend fun unregisterPushTokenBeforeSignOut(token: String? = null): Boolean {
        val candidate = (token ?: activePushToken)?.trim().orEmpty()
        activePushToken = null
        return if (candidate.isNotEmpty()) {
            val res = notificationRepository.unregisterPushToken(candidate)
            res is NotificationResult.Success && res.value
        } else {
            true
        }
    }

    fun markNotificationRead(notificationId: String) {
        val trimmed = notificationId.trim()
        if (trimmed.isEmpty()) return
        val existing = mutableState.value.notifications.firstOrNull { it.id == trimmed }
        if (existing != null && existing.isRead) return
        val optimisticallyDecremented = existing != null && !existing.isRead
        if (optimisticallyDecremented) {
            val nowIso = AppTime.today().toString()
            mutableState.update { old ->
                val updated = old.notifications.map { item ->
                    if (item.id == trimmed && !item.isRead) item.copy(readAt = nowIso) else item
                }
                old.copy(
                    notifications = updated,
                    unreadNotificationsCount = (old.unreadNotificationsCount - 1).coerceAtLeast(0)
                )
            }
        }
        viewModelScope.launch {
            when (val result = notificationRepository.markRead(trimmed)) {
                is NotificationResult.Success -> {
                    if (!optimisticallyDecremented && result.value) {
                        mutableState.update { old ->
                            old.copy(
                                unreadNotificationsCount =
                                (old.unreadNotificationsCount - 1).coerceAtLeast(0)
                            )
                        }
                    }
                }
                is NotificationResult.Failure -> refresh()
            }
        }
    }

    fun markAllNotificationsRead() {
        val householdId = mutableState.value.household?.householdId ?: return
        val nowIso = AppTime.today().toString()
        mutableState.update { old ->
            old.copy(
                notifications = old.notifications.map { item ->
                    if (item.isRead) item else item.copy(readAt = nowIso)
                },
                unreadNotificationsCount = 0
            )
        }
        viewModelScope.launch {
            if (notificationRepository.markAllRead(householdId) is NotificationResult.Failure) {
                refresh()
            }
        }
    }

    fun onHouseholdNameChanged(value: String) {
        if (mutableState.value.householdName != value) operationKeys.remove("create-household")
        mutableState.update { it.copy(householdName = value, actionError = null) }
    }

    fun onInvitationTokenChanged(value: String) {
        if (mutableState.value.invitationToken != value) operationKeys.remove("join-household")
        mutableState.update { it.copy(invitationToken = value, actionError = null) }
    }

    fun createHousehold() {
        val snapshot = mutableState.value
        val name = snapshot.householdName.trim()
        if (name.isEmpty()) return fail()
        mutate {
            when (
                val result = householdRepository.createHousehold(
                    name,
                    keyFor("create-household")
                )
            ) {
                is HouseholdResult.Success -> {
                    operationKeys.remove("create-household")
                    mutableState.update {
                        it.copy(
                            householdName = "",
                            route = DashboardRoute.HOME,
                            feedback = DashboardFeedback.HOUSEHOLD_CREATED
                        )
                    }
                    refresh()
                }
                is HouseholdResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    fun joinHousehold() {
        val token = InvitationToken.parse(mutableState.value.invitationToken)
            ?: return fail()
        mutate {
            when (val result = householdRepository.joinHousehold(token, keyFor("join-household"))) {
                is HouseholdResult.Success -> {
                    operationKeys.remove("join-household")
                    mutableState.update {
                        it.copy(
                            invitationToken = "",
                            route = DashboardRoute.HOME,
                            feedback = DashboardFeedback.HOUSEHOLD_JOINED
                        )
                    }
                    refresh()
                }
                is HouseholdResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    @Suppress("ReturnCount")
    fun createInvitation() {
        val snapshot = mutableState.value
        val household = snapshot.household ?: return fail()
        val currentMember = household.members.firstOrNull {
            it.memberId == household.currentMemberId
        } ?: return fail(DashboardLoadError.FORBIDDEN)
        if (!currentMember.role.equals("owner", ignoreCase = true)) {
            return fail(DashboardLoadError.FORBIDDEN)
        }
        var token = snapshot.invitationTokenCandidate?.let(InvitationToken::parseShort)
            ?: invitationTokenGenerator.generate()
        mutableState.update { it.copy(invitationTokenCandidate = token.value) }
        mutate {
            var attempt = 0
            while (attempt < MAX_INVITATION_COLLISION_ATTEMPTS) {
                attempt += 1
                val result = householdRepository.createInvitation(
                    household.householdId,
                    token,
                    keyFor("create-invitation")
                )
                when {
                    result is HouseholdResult.Success -> {
                        operationKeys.remove("create-invitation")
                        mutableState.update {
                            it.copy(
                                activeInvitationCode = token.value,
                                invitationTokenCandidate = null,
                                invitationExpiresAt = result.value.expiresAt,
                                feedback = null
                            )
                        }
                        return@mutate
                    }
                    result is HouseholdResult.Failure &&
                        result.error == HouseholdError.InvalidInput -> {
                        operationKeys.remove("create-invitation")
                        if (attempt < MAX_INVITATION_COLLISION_ATTEMPTS) {
                            token = invitationTokenGenerator.generate()
                            mutableState.update {
                                it.copy(invitationTokenCandidate = token.value)
                            }
                        } else {
                            mutableState.update { it.copy(invitationTokenCandidate = null) }
                            fail(result.error.toLoadError())
                        }
                    }
                    result is HouseholdResult.Failure -> {
                        if (result.error == HouseholdError.IdempotencyConflict) {
                            operationKeys.remove("create-invitation")
                            mutableState.update { it.copy(invitationTokenCandidate = null) }
                        }
                        fail(result.error.toLoadError())
                        return@mutate
                    }
                }
            }
        }
    }

    fun transferOwnership(targetMemberId: String) {
        val snapshot = mutableState.value
        val household = snapshot.household ?: return fail()
        val currentMember = household.members.firstOrNull {
            it.memberId == household.currentMemberId
        }
        if (currentMember?.role.equals("owner", ignoreCase = true).not() ||
            household.members.none { it.memberId == targetMemberId } ||
            targetMemberId == household.currentMemberId
        ) {
            return fail(DashboardLoadError.FORBIDDEN)
        }
        mutate {
            when (
                val result = householdRepository.transferOwnership(
                    household.householdId,
                    targetMemberId,
                    keyFor("transfer-ownership")
                )
            ) {
                is HouseholdResult.Success -> {
                    operationKeys.remove("transfer-ownership")
                    mutableState.update { it.copy(feedback = null, leaveErrorFeedback = null) }
                    refresh()
                }
                is HouseholdResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    fun leaveHousehold() {
        val household = mutableState.value.household ?: return fail()
        val opName = "leave-household-${household.householdId}"
        mutate {
            mutableState.update { it.copy(leaveErrorFeedback = null) }
            when (
                val result = householdRepository.leaveHousehold(
                    household.householdId,
                    keyFor(opName)
                )
            ) {
                is HouseholdResult.Success -> {
                    operationKeys.remove(opName)
                    handleLeaveHouseholdSuccess()
                }
                is HouseholdResult.Failure -> handleLeaveHouseholdFailure(opName, result.error)
            }
        }
    }

    private fun handleLeaveHouseholdSuccess() {
        householdSessionGeneration += 1
        stopRealtimeSubscription()
        activeSyncJob?.cancel()
        activeSyncJob = null
        cancelHouseholdDataJobs()
        pendingResync = false
        pendingPullRefresh = false
        operationKeys.clear()
        pendingReceiptRetryTarget = null
        pendingPaymentReceiptRetryTarget = null
        pendingAmbiguousPaymentAttempt = null
        activeFormToken = UUID.randomUUID().toString()
        activePaymentFormToken = UUID.randomUUID().toString()
        pendingEarlyDelivery?.let { ReceiptImageProcessor.deleteFileQuietly(it.persistedFilePath) }
        pendingEarlyDelivery = null
        pendingEarlyPaymentPdfDelivery?.let {
            PaymentReceiptProcessor.deleteFileQuietly(it.persistedFilePath)
        }
        pendingEarlyPaymentPdfDelivery = null
        ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
        PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.clearDraft())
        draftStore.clearPendingPickSession()
        draftStore.clearMutationKey()
        mutableState.update { old ->
            DashboardUiState(
                userId = old.userId,
                userEmail = old.userEmail,
                route = DashboardRoute.HOME,
                feedback = DashboardFeedback.HOUSEHOLD_LEFT
            )
        }
    }

    private fun handleLeaveHouseholdFailure(opName: String, error: HouseholdError) {
        if (error in setOf(
                HouseholdError.LeaveBlockedOwnerMustTransfer,
                HouseholdError.LeaveBlockedOpenBalance,
                HouseholdError.LeaveBlockedPendingSettlement,
                HouseholdError.MembershipConflict,
                HouseholdError.IdempotencyConflict
            )
        ) {
            operationKeys.remove(opName)
        }
        when (error) {
            HouseholdError.LeaveBlockedOwnerMustTransfer -> failLeave(
                DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER
            )
            HouseholdError.LeaveBlockedOpenBalance -> failLeave(
                DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE
            )
            HouseholdError.LeaveBlockedPendingSettlement -> failLeave(
                DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT
            )
            else -> fail(error.toLoadError())
        }
    }

    private fun failLeave(reason: DashboardFeedback) {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = reason,
                leaveErrorFeedback = reason
            )
        }
    }

    fun loadExpenseRevisions(expenseId: String) {
        val snapshot = mutableState.value
        val householdId = snapshot.household?.householdId
        val currentUser = boundUserId
        val alreadyLoadedOrMissing = snapshot.expenseRevisionHistory.containsKey(expenseId) ||
            snapshot.expenses.none { it.expenseId == expenseId }
        if (householdId == null || currentUser == null || alreadyLoadedOrMissing) {
            return
        }
        val expectedGeneration = householdSessionGeneration
        val job = viewModelScope.launch {
            val result = expenseRepository.getExpenseRevisions(householdId, expenseId)
            val stillValid = boundUserId == currentUser &&
                householdSessionGeneration == expectedGeneration &&
                mutableState.value.household?.householdId == householdId
            if (stillValid) {
                when (result) {
                    is ExpenseResult.Success -> mutableState.update {
                        it.copy(
                            expenseRevisionHistory =
                            it.expenseRevisionHistory + (expenseId to result.value)
                        )
                    }
                    is ExpenseResult.Failure -> fail(result.error.toLoadError())
                }
            }
        }
        trackHouseholdDataJob(job)
    }

    fun onExpenseAmountChanged(value: String) {
        if (mutableState.value.expenseAmount != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(expenseAmount = value, actionError = null) }
        persistCurrentExpenseDraft()
    }
    fun onExpenseDescriptionChanged(value: String) {
        if (mutableState.value.expenseDescription != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(expenseDescription = value) }
        persistCurrentExpenseDraft()
    }
    fun onExpenseDateChanged(dateIso: String) {
        val parsed = runCatching { java.time.LocalDate.parse(dateIso.trim()) }.getOrNull() ?: return
        if (parsed.isAfter(AppTime.today())) return
        val normalized = parsed.toString()
        if (mutableState.value.expenseDateIso != normalized) clearExpenseMutationKeys()
        mutableState.update { it.copy(expenseDateIso = normalized, actionError = null) }
        persistCurrentExpenseDraft()
    }
    fun onExpenseCategoryChanged(value: String) {
        if (mutableState.value.expenseCategoryId != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(expenseCategoryId = value) }
        persistCurrentExpenseDraft()
    }
    fun onExpensePayerChanged(value: String) {
        if (mutableState.value.expensePayerMemberId != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(expensePayerMemberId = value) }
        persistCurrentExpenseDraft()
    }
    fun onExpenseModeChanged(value: ExpenseEntryMode) {
        if (mutableState.value.expenseMode != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(expenseMode = value) }
        persistCurrentExpenseDraft()
    }
    fun onParticipantToggled(id: String) {
        clearExpenseMutationKeys()
        mutableState.update {
            it.copy(
                expenseParticipantIds = it.expenseParticipantIds.let { ids ->
                    if (id in ids) ids - id else ids + id
                }
            )
        }
        persistCurrentExpenseDraft()
    }
    fun onCustomAmountChanged(id: String, value: String) {
        if (mutableState.value.customAmounts[id] != value) clearExpenseMutationKeys()
        mutableState.update { it.copy(customAmounts = it.customAmounts + (id to value)) }
        persistCurrentExpenseDraft()
    }

    fun onReceiptSelected(
        bytes: ByteArray,
        contentType: String = "image/jpeg",
        persistedFilePath: String? = null
    ) {
        if (bytes.isEmpty()) return
        val previousPath = draftStore.getPendingReceiptFilePath()
        if (previousPath != null && previousPath != persistedFilePath) {
            ReceiptImageProcessor.deleteFileQuietly(previousPath)
        }
        pendingReceiptRetryTarget = pendingReceiptRetryTarget?.copy(uploadedStoragePath = null)
        draftStore.saveRetryTarget(pendingReceiptRetryTarget?.toPersisted())
        mutableState.update {
            it.copy(
                pendingReceipt = ReceiptDraft(
                    id = System.nanoTime(),
                    bytes = bytes,
                    contentType = contentType
                ),
                actionError = null,
                feedback = null
            )
        }
        persistCurrentExpenseDraft(pendingReceiptFilePath = persistedFilePath)
    }

    fun onReceiptCleared() {
        ReceiptImageProcessor.deleteFileQuietly(draftStore.getPendingReceiptFilePath())
        pendingReceiptRetryTarget = pendingReceiptRetryTarget?.copy(uploadedStoragePath = null)
        draftStore.saveRetryTarget(pendingReceiptRetryTarget?.toPersisted())
        mutableState.update { it.copy(pendingReceipt = null, existingReceiptPath = null) }
        persistCurrentExpenseDraft(pendingReceiptFilePath = null)
    }

    fun prepareAddExpense() {
        clearExpenseMutationKeys()
        pendingReceiptRetryTarget = null
        activeFormToken = UUID.randomUUID().toString()
        ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
        val snapshot = mutableState.value
        val household = snapshot.household
        val defaultCategory = snapshot.categories.firstOrNull()?.id.orEmpty()
        mutableState.update {
            it.copy(
                editingExpenseId = null,
                editingExpectedVersion = null,
                expenseAmount = "",
                expenseDescription = "",
                expenseDateIso = AppTime.today().toString(),
                expenseCategoryId = it.expenseCategoryId.ifBlank { defaultCategory },
                expensePayerMemberId = household?.currentMemberId ?: it.expensePayerMemberId,
                expenseParticipantIds = household?.members?.map { m -> m.memberId }?.toSet()
                    ?: it.expenseParticipantIds,
                expenseMode = ExpenseEntryMode.EQUAL,
                customAmounts = emptyMap(),
                pendingReceipt = null,
                existingReceiptPath = null,
                actionError = null,
                feedback = null
            )
        }
        persistCurrentExpenseDraft(pendingReceiptFilePath = null)
    }

    fun prepareEditExpense(expenseId: String) {
        val snapshot = mutableState.value
        val expense = snapshot.expenses.firstOrNull { it.expenseId == expenseId } ?: return
        if (expense.isSettled) return
        val rev = expense.currentRevision
        clearExpenseMutationKeys()
        pendingReceiptRetryTarget = null
        activeFormToken = UUID.randomUUID().toString()
        ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
        val participantIds = rev.splits.map { it.memberId }.toSet()
        val equalCheck = ExpenseSplitCalculator.calculateEqualSplits(
            total = rev.amount,
            participantMemberIds = participantIds.toList().sorted()
        )
        val isEqual = equalCheck is ExpenseResult.Success &&
            equalCheck.value.associate { it.memberId to it.amount.value } ==
            rev.splits.associate { it.memberId to it.amount.value }
        mutableState.update {
            it.copy(
                editingExpenseId = expense.expenseId,
                editingExpectedVersion = rev.version,
                expenseAmount = MoneyText.formatInput(rev.amount.value),
                expenseDescription = rev.description,
                expenseDateIso = rev.expenseDateIso,
                expenseCategoryId = rev.categoryId,
                expensePayerMemberId = rev.payerMemberId,
                expenseParticipantIds = participantIds,
                expenseMode = if (isEqual) ExpenseEntryMode.EQUAL else ExpenseEntryMode.CUSTOM,
                customAmounts = rev.splits.associate { s ->
                    s.memberId to MoneyText.formatInput(s.amount.value)
                },
                pendingReceipt = null,
                existingReceiptPath = rev.receiptPath,
                actionError = null,
                feedback = null
            )
        }
        persistCurrentExpenseDraft(pendingReceiptFilePath = null)
    }

    private fun persistCurrentExpenseDraft(pendingReceiptFilePath: String? = UNCHANGED_PATH) {
        val current = mutableState.value
        val uid = boundUserId ?: current.userId
        if (uid.isBlank()) return
        if (pendingReceiptFilePath == UNCHANGED_PATH) {
            draftStore.saveDraft(uid, activeFormToken, current)
        } else {
            draftStore.saveDraft(uid, activeFormToken, current, pendingReceiptFilePath)
        }
    }

    fun loadReceiptImage(storagePath: String) {
        val trimmed = storagePath.trim()
        val currentUser = boundUserId
        val householdId = mutableState.value.household?.householdId
        val invalidOrCached = trimmed.isEmpty() ||
            mutableState.value.loadedReceipts.containsKey(trimmed)
        if (currentUser == null || householdId == null || invalidOrCached) {
            return
        }
        val expectedGeneration = householdSessionGeneration
        val job = viewModelScope.launch {
            val result = expenseRepository.downloadReceipt(trimmed)
            val stillValid = boundUserId == currentUser &&
                householdSessionGeneration == expectedGeneration &&
                mutableState.value.household?.householdId == householdId
            if (result is ExpenseResult.Success && stillValid) {
                mutableState.update {
                    it.copy(loadedReceipts = it.loadedReceipts + (trimmed to result.value))
                }
            }
        }
        trackHouseholdDataJob(job)
    }

    @Suppress("ReturnCount")
    fun cancelEditingExpense() {
        val snapshot = mutableState.value
        val household = snapshot.household ?: return fail()
        val expenseId = snapshot.editingExpenseId ?: return fail()
        val expectedVersion = snapshot.editingExpectedVersion ?: return fail()
        val opKey = "cancel-expense-$expenseId"
        mutate {
            when (
                val result = expenseRepository.cancelExpense(
                    householdId = household.householdId,
                    expenseId = expenseId,
                    expectedVersion = expectedVersion,
                    reason = "",
                    idempotencyKey = keyFor(opKey)
                )
            ) {
                is ExpenseResult.Success -> {
                    operationKeys.remove(opKey)
                    activeFormToken = UUID.randomUUID().toString()
                    ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
                    mutableState.update {
                        it.copy(
                            editingExpenseId = null,
                            editingExpectedVersion = null,
                            pendingReceipt = null,
                            existingReceiptPath = null,
                            expenseRevisionHistory = it.expenseRevisionHistory - expenseId,
                            route = DashboardRoute.EXPENSES,
                            feedback = DashboardFeedback.EXPENSE_CANCELLED
                        )
                    }
                    refresh()
                }
                is ExpenseResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    private fun clearExpenseMutationKeys() {
        operationKeys.remove("create-expense")
        mutableState.value.editingExpenseId?.let { operationKeys.remove("update-expense-$it") }
        draftStore.clearMutationKey()
    }

    @Suppress("CyclomaticComplexMethod", "LongMethod", "ReturnCount")
    fun createExpense() {
        val snapshot = mutableState.value
        val retryTarget = pendingReceiptRetryTarget
        if (retryTarget != null) {
            mutate {
                attemptReceiptAttachAndFinish(
                    target = retryTarget,
                    pending = snapshot.pendingReceipt,
                    existingPath = snapshot.existingReceiptPath
                )
            }
            return
        }
        val household = snapshot.household ?: return fail()
        val amountMinor = MoneyText.parseMinor(snapshot.expenseAmount)
            ?.takeIf {
                it >= ExpenseSplitCalculator.MIN_EXPENSE_KURUS &&
                    it <= ExpenseSplitCalculator.MAX_EXPENSE_KURUS
            }
            ?: return fail()
        val ids = snapshot.expenseParticipantIds.toList().sorted()
        val splitMode = if (snapshot.expenseMode ==
            ExpenseEntryMode.EQUAL
        ) {
            SplitMode.EQUAL
        } else {
            SplitMode.CUSTOM
        }
        val customSplits = if (splitMode == SplitMode.CUSTOM) {
            ids.map { memberId ->
                val amount =
                    snapshot.customAmounts[memberId]?.let(MoneyText::parseMinor) ?: return fail()
                ExpenseSplit(memberId, MinorAmount(amount))
            }
        } else {
            emptyList()
        }
        if (splitMode == SplitMode.EQUAL &&
            ExpenseSplitCalculator.calculateEqualSplits(
                MinorAmount(amountMinor),
                ids
            ) !is ExpenseResult.Success
        ) {
            return fail()
        }
        if (splitMode == SplitMode.CUSTOM &&
            ExpenseSplitCalculator.validateCustomSplits(
                MinorAmount(amountMinor),
                customSplits
            ) !is ExpenseResult.Success
        ) {
            return fail()
        }
        val dateIso = snapshot.expenseDateIso.ifBlank { AppTime.today().toString() }
        val resolvedPayerId = snapshot.expensePayerMemberId.ifBlank { household.currentMemberId }
        val resolvedCategoryId = snapshot.expenseCategoryId.ifBlank {
            snapshot.categories.firstOrNull()?.id.orEmpty()
        }
        if (resolvedPayerId.isBlank() || resolvedCategoryId.isBlank()) return fail()
        val editingId = snapshot.editingExpenseId
        val editingVersion = snapshot.editingExpectedVersion
        mutate {
            val result = if (editingId != null && editingVersion != null) {
                val opName = "update-expense-$editingId"
                val idempotencyKey = keyFor(opName)
                draftStore.saveMutationKey(opName, idempotencyKey)
                expenseRepository.updateExpense(
                    UpdateExpenseRequest(
                        householdId = household.householdId,
                        expenseId = editingId,
                        expectedVersion = editingVersion,
                        payerMemberId = resolvedPayerId,
                        categoryId = resolvedCategoryId,
                        amount = MinorAmount(amountMinor),
                        expenseDateIso = dateIso,
                        splitMode = splitMode,
                        participantMemberIds = if (splitMode ==
                            SplitMode.EQUAL
                        ) {
                            ids
                        } else {
                            emptyList()
                        },
                        customSplits = customSplits,
                        description = snapshot.expenseDescription.trim(),
                        reason = ""
                    ),
                    idempotencyKey
                )
            } else {
                val opName = "create-expense"
                val idempotencyKey = keyFor(opName)
                draftStore.saveMutationKey(opName, idempotencyKey)
                expenseRepository.createExpense(
                    CreateExpenseRequest(
                        householdId = household.householdId,
                        payerMemberId = resolvedPayerId,
                        categoryId = resolvedCategoryId,
                        amount = MinorAmount(amountMinor),
                        expenseDateIso = dateIso,
                        splitMode = splitMode,
                        participantMemberIds = if (splitMode ==
                            SplitMode.EQUAL
                        ) {
                            ids
                        } else {
                            emptyList()
                        },
                        customSplits = customSplits,
                        description = snapshot.expenseDescription.trim()
                    ),
                    idempotencyKey
                )
            }
            when (result) {
                is ExpenseResult.Success -> {
                    val saved = result.value
                    clearExpenseMutationKeys()
                    val target = PendingReceiptAttachTarget(
                        householdId = household.householdId,
                        expenseId = saved.expenseId,
                        revisionId = saved.revisionId,
                        isEdit = editingId != null
                    )
                    // Persist retry target BEFORE uploading receipt so process death mid-upload
                    // cannot create a duplicate expense on retry.
                    pendingReceiptRetryTarget = target
                    draftStore.saveRetryTarget(target.toPersisted())
                    attemptReceiptAttachAndFinish(
                        target = target,
                        pending = snapshot.pendingReceipt,
                        existingPath = snapshot.existingReceiptPath
                    )
                }
                is ExpenseResult.Failure -> fail(result.error.toLoadError())
            }
        }
    }

    private suspend fun attemptReceiptAttachAndFinish(
        target: PendingReceiptAttachTarget,
        pending: ReceiptDraft?,
        existingPath: String?
    ) {
        val hasReceiptToAttach =
            target.uploadedStoragePath != null || pending != null || !existingPath.isNullOrBlank()
        if (!hasReceiptToAttach) {
            finishExpenseSave(target.expenseId, target.isEdit)
            return
        }
        val resolvedPath: String = when {
            !target.uploadedStoragePath.isNullOrBlank() -> target.uploadedStoragePath
            pending != null -> {
                when (
                    val uploaded = expenseRepository.uploadReceipt(
                        householdId = target.householdId,
                        bytes = pending.bytes,
                        contentType = pending.contentType
                    )
                ) {
                    is ExpenseResult.Success -> uploaded.value
                    is ExpenseResult.Failure -> {
                        failReceiptAttach(target, uploaded.error.toLoadError())
                        return
                    }
                }
            }
            else -> existingPath.orEmpty()
        }
        val withUploaded = target.copy(uploadedStoragePath = resolvedPath)
        pendingReceiptRetryTarget = withUploaded
        draftStore.saveRetryTarget(withUploaded.toPersisted())
        when (
            val attached = expenseRepository.attachReceipt(
                householdId = target.householdId,
                expenseId = target.expenseId,
                revisionId = target.revisionId,
                storagePath = resolvedPath
            )
        ) {
            is ExpenseResult.Success -> finishExpenseSave(target.expenseId, target.isEdit)
            is ExpenseResult.Failure -> failReceiptAttach(
                withUploaded,
                attached.error.toLoadError()
            )
        }
    }

    private fun failReceiptAttach(target: PendingReceiptAttachTarget, error: DashboardLoadError) {
        pendingReceiptRetryTarget = target
        draftStore.saveRetryTarget(target.toPersisted())
        mutableState.update {
            it.copy(
                actionError = error,
                feedback = DashboardFeedback.RECEIPT_UPLOAD_FAILED
            )
        }
        refresh()
    }

    private fun finishExpenseSave(expenseId: String, isEdit: Boolean) {
        pendingReceiptRetryTarget = null
        activeFormToken = UUID.randomUUID().toString()
        ReceiptImageProcessor.deleteFileQuietly(draftStore.clearDraft())
        mutableState.update {
            it.copy(
                expenseAmount = "",
                expenseDescription = "",
                expenseDateIso = AppTime.today().toString(),
                expenseMode = ExpenseEntryMode.EQUAL,
                customAmounts = emptyMap(),
                editingExpenseId = null,
                editingExpectedVersion = null,
                pendingReceipt = null,
                existingReceiptPath = null,
                expenseRevisionHistory = it.expenseRevisionHistory - expenseId,
                route = DashboardRoute.EXPENSES,
                feedback = if (isEdit) {
                    DashboardFeedback.EXPENSE_UPDATED
                } else {
                    DashboardFeedback.EXPENSE_CREATED
                }
            )
        }
        refresh()
    }

    private fun shouldResumePendingPayment(
        current: DashboardUiState,
        creditorMemberId: String
    ): Boolean {
        val householdId = current.household?.householdId
        val activeRetry = pendingPaymentReceiptRetryTarget
        val ambiguousAttempt = pendingAmbiguousPaymentAttempt
        val opName = "request-payment-$creditorMemberId"
        val hasSubmitRetry = operationKeys.containsKey(opName) &&
            current.selectedCreditorMemberId == creditorMemberId
        val hasReceiptRetry = activeRetry != null &&
            current.selectedCreditorMemberId == creditorMemberId &&
            (householdId == null || activeRetry.householdId == householdId)
        val hasAmbiguous = ambiguousAttempt != null &&
            (householdId == null || ambiguousAttempt.householdId == householdId)
        return hasReceiptRetry || hasSubmitRetry || hasAmbiguous
    }

    fun preparePayment(creditorMemberId: String) {
        val current = mutableState.value
        if (shouldResumePendingPayment(current, creditorMemberId)) {
            mutableState.update {
                it.copy(
                    route = DashboardRoute.PAYMENT_FORM,
                    hasPendingPaymentReceiptRetry = true,
                    actionError = null,
                    feedback = null
                )
            }
            return
        }
        val debt = currentDebtTo(creditorMemberId) ?: 0L
        val amount = if (debt > 0L) MoneyText.formatInput(debt) else ""
        val changed = current.selectedCreditorMemberId != creditorMemberId ||
            current.paymentAmount != amount ||
            current.paymentReason.isNotEmpty()
        if (changed) {
            operationKeys.remove("request-payment-$creditorMemberId")
            paymentDraftStore.clearMutationKey()
        }
        pendingPaymentReceiptRetryTarget = null
        activePaymentFormToken = UUID.randomUUID().toString()
        PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.clearDraft())
        mutableState.update {
            it.copy(
                route = DashboardRoute.PAYMENT_FORM,
                selectedCreditorMemberId = creditorMemberId,
                paymentAmount = amount,
                availablePaymentMinor = debt,
                paymentReason = "",
                pendingPaymentReceipt = null,
                hasPendingPaymentReceiptRetry = false,
                actionError = null,
                feedback = null
            )
        }
        persistPaymentDraft(mutableState.value, pendingPdfFilePath = null)
    }

    fun onPaymentAmountChanged(value: String) {
        if (pendingPaymentReceiptRetryTarget != null) return
        val snapshot = mutableState.value
        if (pendingAmbiguousPaymentAttempt == null && snapshot.paymentAmount != value) {
            operationKeys.remove("request-payment-${snapshot.selectedCreditorMemberId}")
            paymentDraftStore.clearMutationKey()
        }
        mutableState.update { it.copy(paymentAmount = value) }
        persistPaymentDraft(mutableState.value)
    }

    fun onPaymentReasonChanged(value: String) {
        if (pendingPaymentReceiptRetryTarget != null) return
        val snapshot = mutableState.value
        if (pendingAmbiguousPaymentAttempt == null && snapshot.paymentReason != value) {
            operationKeys.remove("request-payment-${snapshot.selectedCreditorMemberId}")
            paymentDraftStore.clearMutationKey()
        }
        mutableState.update { it.copy(paymentReason = value) }
        persistPaymentDraft(mutableState.value)
    }

    fun onPaymentReceiptSelected(
        bytes: ByteArray,
        fileName: String,
        persistedFilePath: String? = null
    ) {
        if (bytes.isEmpty()) return onPaymentReceiptInvalidFormat()
        val safeName = fileName.trim().ifBlank { "dekont.pdf" }
        val previousPath = paymentDraftStore.getPendingPdfFilePath()
        if (previousPath != null && previousPath != persistedFilePath) {
            PaymentReceiptProcessor.deleteFileQuietly(previousPath)
        }
        pendingPaymentReceiptRetryTarget = pendingPaymentReceiptRetryTarget?.copy(
            fileName = safeName,
            uploadedStoragePath = null
        )
        paymentDraftStore.saveRetryTarget(pendingPaymentReceiptRetryTarget?.toPersisted())
        mutableState.update {
            it.copy(
                pendingPaymentReceipt = PaymentPdfDraft(
                    id = System.nanoTime(),
                    fileName = safeName,
                    bytes = bytes
                ),
                actionError = null,
                feedback = null
            )
        }
        persistPaymentDraft(mutableState.value, pendingPdfFilePath = persistedFilePath)
    }

    fun onPaymentReceiptCleared() {
        PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.getPendingPdfFilePath())
        pendingPaymentReceiptRetryTarget = pendingPaymentReceiptRetryTarget?.copy(
            uploadedStoragePath = null
        )
        paymentDraftStore.saveRetryTarget(pendingPaymentReceiptRetryTarget?.toPersisted())
        mutableState.update { it.copy(pendingPaymentReceipt = null) }
        persistPaymentDraft(mutableState.value, pendingPdfFilePath = null)
    }

    fun onPaymentReceiptInvalidFormat() {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = DashboardFeedback.PAYMENT_RECEIPT_INVALID_PDF
            )
        }
    }

    fun onPaymentReceiptTooLarge() {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = DashboardFeedback.PAYMENT_RECEIPT_TOO_LARGE
            )
        }
    }

    fun onPaymentReceiptLoadFailed() {
        mutableState.update {
            it.copy(
                actionError = DashboardLoadError.GENERAL,
                feedback = DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED
            )
        }
    }

    @Suppress("ReturnCount")
    fun openSettlementReceipt(storagePath: String, fileName: String) {
        val trimmed = storagePath.trim()
        val currentUser = boundUserId
        val householdId = mutableState.value.household?.householdId
        if (trimmed.isEmpty() || currentUser == null || householdId == null) return
        val safeName = fileName.trim().ifBlank { "dekont.pdf" }
        val cached = mutableState.value.loadedPaymentReceipts[trimmed]
        if (cached != null) {
            mutableState.update {
                it.copy(
                    viewingPaymentReceipt = ViewingPaymentPdf(
                        storagePath = trimmed,
                        fileName = safeName,
                        bytes = cached,
                        isLoading = false,
                        hasError = false
                    )
                )
            }
            return
        }
        mutableState.update {
            it.copy(
                viewingPaymentReceipt = ViewingPaymentPdf(
                    storagePath = trimmed,
                    fileName = safeName,
                    bytes = null,
                    isLoading = true,
                    hasError = false
                )
            )
        }
        val expectedGeneration = householdSessionGeneration
        val job = viewModelScope.launch {
            val result = settlementRepository.downloadSettlementReceipt(trimmed)
            val stillValid = boundUserId == currentUser &&
                householdSessionGeneration == expectedGeneration &&
                mutableState.value.household?.householdId == householdId
            if (stillValid) {
                applySettlementReceiptDownload(trimmed, result)
            }
        }
        trackHouseholdDataJob(job)
    }

    private fun applySettlementReceiptDownload(
        storagePath: String,
        result: SettlementResult<ByteArray>
    ) {
        when (result) {
            is SettlementResult.Success -> mutableState.update {
                val active = it.viewingPaymentReceipt
                val updatedReceipts = it.loadedPaymentReceipts + (storagePath to result.value)
                it.copy(
                    loadedPaymentReceipts = updatedReceipts,
                    viewingPaymentReceipt = if (active?.storagePath == storagePath) {
                        active.copy(bytes = result.value, isLoading = false, hasError = false)
                    } else {
                        active
                    }
                )
            }
            is SettlementResult.Failure -> mutableState.update {
                val active = it.viewingPaymentReceipt
                it.copy(
                    viewingPaymentReceipt = if (active?.storagePath == storagePath) {
                        active.copy(isLoading = false, hasError = true)
                    } else {
                        active
                    },
                    actionError = result.error.toLoadError(),
                    feedback = DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED
                )
            }
        }
    }

    fun closeSettlementReceipt() {
        mutableState.update { it.copy(viewingPaymentReceipt = null) }
    }

    @Suppress("ReturnCount")
    fun requestPayment() {
        val snapshot = mutableState.value
        val retryTarget = pendingPaymentReceiptRetryTarget
        if (retryTarget != null) {
            mutate {
                attemptPaymentReceiptAttachAndFinish(
                    target = retryTarget,
                    pending = snapshot.pendingPaymentReceipt
                )
            }
            return
        }
        val ambiguous = pendingAmbiguousPaymentAttempt
        if (ambiguous != null) {
            mutate { verifyAmbiguousPaymentAttempt(ambiguous, snapshot.pendingPaymentReceipt) }
            return
        }
        val household = snapshot.household ?: return fail()
        val amountMinor = MoneyText.parseMinor(snapshot.paymentAmount)
            ?.takeIf {
                it >= RequestSettlementParams.MIN_AMOUNT_KURUS &&
                    it <= RequestSettlementParams.MAX_AMOUNT_KURUS
            }
            ?: return fail()
        val opName = "request-payment-${snapshot.selectedCreditorMemberId}"
        val isReplayingPreviousAttempt = operationKeys.containsKey(opName)
        val available = currentDebtTo(snapshot.selectedCreditorMemberId)
        if (!isReplayingPreviousAttempt && (available == null || amountMinor > available)) {
            return fail()
        }
        val key = keyFor(opName)
        val attempt = PersistedAmbiguousPaymentAttempt(
            householdId = household.householdId,
            receiverMemberId = snapshot.selectedCreditorMemberId,
            amountMinor = amountMinor,
            reason = snapshot.paymentReason,
            expectsReceipt = snapshot.pendingPaymentReceipt != null,
            idempotencyKey = key,
            pdfFileName = snapshot.pendingPaymentReceipt?.fileName
        )
        pendingAmbiguousPaymentAttempt = attempt
        paymentDraftStore.saveMutationKey(opName, key)
        paymentDraftStore.saveAmbiguousAttempt(attempt)
        mutate { verifyAmbiguousPaymentAttempt(attempt, snapshot.pendingPaymentReceipt) }
    }

    private suspend fun verifyAmbiguousPaymentAttempt(
        attempt: PersistedAmbiguousPaymentAttempt,
        currentPendingPdf: PaymentPdfDraft?
    ) {
        val opName = "request-payment-${attempt.receiverMemberId}"
        val request = RequestSettlementParams(
            householdId = attempt.householdId,
            receiverMemberId = attempt.receiverMemberId,
            amount = MinorAmount(attempt.amountMinor),
            reason = attempt.reason,
            expectsReceipt = attempt.expectsReceipt
        )
        when (
            val result = settlementRepository.requestSettlement(
                request,
                attempt.idempotencyKey
            )
        ) {
            is SettlementResult.Success -> handlePaymentRequestSuccess(
                opName = opName,
                householdId = attempt.householdId,
                settlementId = result.value.settlementId,
                expectsReceipt = attempt.expectsReceipt,
                fallbackPdfName = attempt.pdfFileName,
                pendingPdf = currentPendingPdf
            )
            is SettlementResult.Failure -> {
                if (result.error == SettlementError.NetworkUnavailable) {
                    mutableState.update { it.copy(hasPendingPaymentReceiptRetry = true) }
                } else {
                    clearAmbiguousPaymentAttempt(opName)
                }
                fail(result.error.toLoadError())
            }
        }
    }

    private fun clearAmbiguousPaymentAttempt(opName: String) {
        pendingAmbiguousPaymentAttempt = null
        operationKeys.remove(opName)
        paymentDraftStore.clearMutationKey()
        paymentDraftStore.saveAmbiguousAttempt(null)
        mutableState.update {
            it.copy(hasPendingPaymentReceiptRetry = pendingPaymentReceiptRetryTarget != null)
        }
    }

    private suspend fun handlePaymentRequestSuccess(
        opName: String,
        householdId: String,
        settlementId: String,
        expectsReceipt: Boolean,
        fallbackPdfName: String?,
        pendingPdf: PaymentPdfDraft?
    ) {
        pendingAmbiguousPaymentAttempt = null
        operationKeys.remove(opName)
        paymentDraftStore.clearMutationKey()
        paymentDraftStore.saveAmbiguousAttempt(null)
        if (!expectsReceipt && pendingPdf == null) {
            finishPaymentRequest()
        } else {
            val target = PendingPaymentReceiptRetryTarget(
                householdId = householdId,
                settlementId = settlementId,
                fileName =
                pendingPdf?.fileName ?: fallbackPdfName.orEmpty().ifBlank { "dekont.pdf" }
            )
            pendingPaymentReceiptRetryTarget = target
            paymentDraftStore.saveRetryTarget(target.toPersisted())
            attemptPaymentReceiptAttachAndFinish(target, pendingPdf)
        }
    }

    private suspend fun attemptPaymentReceiptAttachAndFinish(
        target: PendingPaymentReceiptRetryTarget,
        pending: PaymentPdfDraft?
    ) {
        if (pending == null && target.uploadedStoragePath.isNullOrBlank()) {
            when (
                val cleared = settlementRepository.clearSettlementReceiptRequirement(
                    householdId = target.householdId,
                    settlementId = target.settlementId
                )
            ) {
                is SettlementResult.Success -> finishPaymentRequest()
                is SettlementResult.Failure -> failPaymentReceiptAttach(
                    target = target,
                    error = cleared.error.toLoadError()
                )
            }
            return
        }
        val storagePath = resolvePaymentReceiptStoragePath(target, pending) ?: return
        val withPath = target.copy(uploadedStoragePath = storagePath)
        pendingPaymentReceiptRetryTarget = withPath
        paymentDraftStore.saveRetryTarget(withPath.toPersisted())
        val fileName = pending?.fileName ?: target.fileName
        when (
            val attached = settlementRepository.attachSettlementReceipt(
                householdId = target.householdId,
                settlementId = target.settlementId,
                storagePath = storagePath,
                fileName = fileName
            )
        ) {
            is SettlementResult.Success -> finishPaymentRequest()
            is SettlementResult.Failure -> {
                val feedback = if (attached.error == SettlementError.ReceiptAlreadyAttached) {
                    DashboardFeedback.PAYMENT_RECEIPT_ALREADY_ATTACHED
                } else {
                    DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED
                }
                failPaymentReceiptAttach(
                    target = withPath,
                    error = attached.error.toLoadError(),
                    feedback = feedback
                )
            }
        }
    }

    private suspend fun resolvePaymentReceiptStoragePath(
        target: PendingPaymentReceiptRetryTarget,
        pending: PaymentPdfDraft?
    ): String? = when {
        !target.uploadedStoragePath.isNullOrBlank() -> target.uploadedStoragePath
        pending == null -> null
        else -> when (
            val uploaded = settlementRepository.uploadSettlementReceipt(
                householdId = target.householdId,
                settlementId = target.settlementId,
                bytes = pending.bytes
            )
        ) {
            is SettlementResult.Success -> uploaded.value
            is SettlementResult.Failure -> {
                failPaymentReceiptAttach(target, uploaded.error.toLoadError())
                null
            }
        }
    }

    private fun failPaymentReceiptAttach(
        target: PendingPaymentReceiptRetryTarget,
        error: DashboardLoadError,
        feedback: DashboardFeedback = DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED
    ) {
        pendingPaymentReceiptRetryTarget = target
        paymentDraftStore.saveRetryTarget(target.toPersisted())
        mutableState.update {
            it.copy(
                hasPendingPaymentReceiptRetry = true,
                actionError = error,
                feedback = feedback
            )
        }
        refresh()
    }

    private fun finishPaymentRequest() {
        pendingPaymentReceiptRetryTarget = null
        pendingAmbiguousPaymentAttempt = null
        activePaymentFormToken = UUID.randomUUID().toString()
        PaymentReceiptProcessor.deleteFileQuietly(paymentDraftStore.clearDraft())
        mutableState.update {
            it.copy(
                pendingPaymentReceipt = null,
                hasPendingPaymentReceiptRetry = false,
                paymentReason = "",
                route = DashboardRoute.PAYMENTS,
                feedback = DashboardFeedback.PAYMENT_REQUESTED
            )
        }
        refresh()
    }

    fun confirmPayment(settlementId: String) =
        updatePayment("confirm-$settlementId", DashboardFeedback.PAYMENT_CONFIRMED) {
                key,
                home
            ->
            settlementRepository.confirmSettlement(home, settlementId, key)
        }

    fun rejectPayment(settlementId: String) =
        updatePayment("reject-$settlementId", DashboardFeedback.PAYMENT_REJECTED) {
                key,
                home
            ->
            settlementRepository.rejectSettlement(home, settlementId, "", key)
        }

    fun cancelPayment(settlementId: String) =
        updatePayment("cancel-$settlementId", DashboardFeedback.PAYMENT_CANCELLED) {
                key,
                home
            ->
            settlementRepository.cancelSettlement(home, settlementId, "", key)
        }

    private fun updatePayment(
        operation: String,
        success: DashboardFeedback,
        action: suspend (String, String) -> SettlementResult<String>
    ) {
        val householdId = mutableState.value.household?.householdId ?: return fail()
        mutate {
            when (val result = action(keyFor(operation), householdId)) {
                is SettlementResult.Success -> {
                    operationKeys.remove(operation)
                    mutableState.update { it.copy(feedback = success) }
                    refresh()
                }
                is SettlementResult.Failure -> {
                    if (result.error == SettlementError.ReceiptUploadPending) {
                        operationKeys.remove(operation)
                        mutableState.update {
                            it.copy(
                                actionError = DashboardLoadError.GENERAL,
                                feedback = DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_PENDING
                            )
                        }
                        refresh()
                    } else {
                        fail(result.error.toLoadError())
                    }
                }
            }
        }
    }

    @Suppress("ReturnCount")
    private fun currentDebtTo(creditorMemberId: String): Long? {
        val snapshot = mutableState.value
        val household = snapshot.household ?: return null
        val balances = snapshot.balance ?: return null
        val memberId = household.currentMemberId
        val total = balances.pairs
            .filter { it.debtorMemberId == memberId && it.creditorMemberId == creditorMemberId }
            .fold(0L) { acc, pair -> Math.addExact(acc, pair.amount.value) }
        val reserved = snapshot.settlements
            .filter {
                it.payerMemberId == memberId && it.receiverMemberId == creditorMemberId &&
                    it.status == "pending"
            }
            .fold(0L) { acc, settlement -> Math.addExact(acc, settlement.amount.value) }
        return (total - reserved).coerceAtLeast(0L)
    }

    private fun mutate(block: suspend () -> Unit) {
        if (mutableState.value.isSubmitting) return
        viewModelScope.launch {
            mutableState.update {
                it.copy(isSubmitting = true, actionError = null, feedback = null)
            }
            try {
                block()
            } catch (_: Exception) {
                fail()
            } finally {
                mutableState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    private fun keyFor(operation: String): String = operationKeys.getOrPut(operation) {
        UUID.randomUUID().toString()
    }

    private fun fail(error: DashboardLoadError = DashboardLoadError.GENERAL) {
        mutableState.update {
            it.copy(
                actionError = error,
                feedback = DashboardFeedback.ACTION_FAILED
            )
        }
    }

    private fun currentLocale(): String = selectedLocale

    private fun systemLocale(): String = java.util.Locale.getDefault().language
        .lowercase()
        .takeIf { it in setOf("tr", "en", "ar") }
        ?: "tr"

    private fun currentPeriod(): BalancePeriod {
        val today = AppTime.today()
        return BalancePeriod(today.year, today.monthValue)
    }

    private fun HouseholdError.toLoadError() = when (this) {
        HouseholdError.AuthRequired,
        HouseholdError.Forbidden -> DashboardLoadError.FORBIDDEN
        HouseholdError.NetworkUnavailable -> DashboardLoadError.NETWORK
        HouseholdError.NotConfigured -> DashboardLoadError.NOT_CONFIGURED
        else -> DashboardLoadError.GENERAL
    }

    private fun BalanceError.toLoadError() = when (this) {
        BalanceError.AuthRequired,
        BalanceError.Forbidden -> DashboardLoadError.FORBIDDEN
        BalanceError.NetworkUnavailable -> DashboardLoadError.NETWORK
        BalanceError.NotConfigured -> DashboardLoadError.NOT_CONFIGURED
        else -> DashboardLoadError.GENERAL
    }

    private fun ExpenseError.toLoadError() = when (this) {
        ExpenseError.AuthRequired,
        ExpenseError.Forbidden -> DashboardLoadError.FORBIDDEN
        ExpenseError.NetworkUnavailable -> DashboardLoadError.NETWORK
        ExpenseError.NotConfigured -> DashboardLoadError.NOT_CONFIGURED
        else -> DashboardLoadError.GENERAL
    }

    private fun SettlementError.toLoadError() = when (this) {
        SettlementError.AuthRequired,
        SettlementError.Forbidden -> DashboardLoadError.FORBIDDEN
        SettlementError.NetworkUnavailable -> DashboardLoadError.NETWORK
        SettlementError.NotConfigured -> DashboardLoadError.NOT_CONFIGURED
        else -> DashboardLoadError.GENERAL
    }

    private companion object {
        const val MAX_INVITATION_COLLISION_ATTEMPTS = 3
        const val REALTIME_DEBOUNCE_MS = 250L
        const val UNCHANGED_PATH = "__UNCHANGED__"
    }
}

private object NoOpNotificationRepository : NotificationRepository {
    override suspend fun listNotifications(
        householdId: String,
        limit: Int,
        offset: Int
    ): NotificationResult<NotificationFeed> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun markRead(notificationId: String): NotificationResult<Boolean> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun markAllRead(householdId: String): NotificationResult<Int> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun registerPushToken(
        token: String,
        platform: String,
        locale: String
    ): NotificationResult<Unit> = NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun unregisterPushToken(token: String): NotificationResult<Boolean> =
        NotificationResult.Failure(NotificationError.NotConfigured)
}
