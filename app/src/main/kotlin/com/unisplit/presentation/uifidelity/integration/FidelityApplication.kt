@file:Suppress(
    "LongMethod",
    "LongParameterList",
    "ComplexMethod",
    "MaxLineLength",
    "FunctionNaming",
    "MagicNumber",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity.integration

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.unisplit.R
import com.unisplit.domain.expense.ExpenseVisibilityPolicy
import com.unisplit.presentation.account.AccountFeedback
import com.unisplit.presentation.account.AccountManagementUiState
import com.unisplit.presentation.account.ProfileAccountActions
import com.unisplit.presentation.dashboard.AppTime
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardLoadError
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.dashboard.ExpenseEntryMode
import com.unisplit.presentation.dashboard.MoneyText
import com.unisplit.presentation.notifications.NotificationDeepLink
import com.unisplit.presentation.notifications.NotificationNavigationTarget
import com.unisplit.presentation.uifidelity.components.LocalThemeToggleAction
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.components.WarmSkeletonDashboard
import com.unisplit.presentation.uifidelity.components.WarmToastBanner
import com.unisplit.presentation.uifidelity.components.WarmTopBar
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.model.FidelityToast
import com.unisplit.presentation.uifidelity.model.FidelityToastType
import com.unisplit.presentation.uifidelity.screens.CreateHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DashboardFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormUiState
import com.unisplit.presentation.uifidelity.screens.ExpensesListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.HouseholdManageFidelityScreen
import com.unisplit.presentation.uifidelity.screens.JoinHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NoHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NotificationsFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaidExpensesFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentPdfViewerDialog
import com.unisplit.presentation.uifidelity.screens.PaymentsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ReportsFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import java.util.Locale

@Composable
fun FidelityApplication(
    state: DashboardUiState,
    actions: DashboardActions,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSignOut: () -> Unit,
    pendingNotificationTarget: NotificationNavigationTarget? = null,
    onNotificationTargetConsumed: () -> Unit = {},
    accountState: AccountManagementUiState = AccountManagementUiState(),
    accountActions: ProfileAccountActions = ProfileAccountActions(),
    isGoogleOnlyAccount: Boolean = false,
    hasGoogleProvider: Boolean = false,
    initialBackStackNames: List<String> = listOf(FidelityRoute.DASHBOARD.name),
    onBackStackChanged: (List<String>) -> Unit = {}
) {
    var backStackNames by rememberSaveable {
        mutableStateOf(
            initialBackStackNames.ifEmpty { listOf(FidelityRoute.DASHBOARD.name) }
        )
    }
    LaunchedEffect(backStackNames) {
        onBackStackChanged(backStackNames)
    }
    var selectedCategory by rememberSaveable { mutableStateOf("all") }
    var selectedDebtId by rememberSaveable { mutableStateOf("") }
    var selectedExpenseId by rememberSaveable { mutableStateOf("") }
    var oweTab by rememberSaveable { mutableStateOf(true) }
    var lastObservedHouseholdId by rememberSaveable {
        mutableStateOf(state.household?.householdId)
    }
    var language by rememberSaveable {
        mutableStateOf(
            FidelityLanguage.entries.firstOrNull {
                it.code == Locale.getDefault().language.lowercase()
            } ?: FidelityLanguage.TR
        )
    }
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val localizedConfiguration = remember(baseConfiguration, language) {
        Configuration(baseConfiguration).apply {
            setLocale(Locale.forLanguageTag(language.code))
            setLayoutDirection(Locale.forLanguageTag(language.code))
        }
    }
    val localizedContext = remember(baseContext, localizedConfiguration) {
        baseContext.createConfigurationContext(localizedConfiguration)
    }
    val rootRoute = when {
        state.household != null || state.error != null -> FidelityRoute.DASHBOARD
        state.isLoading && backStackNames.firstOrNull() == FidelityRoute.HOUSE_NONE.name ->
            FidelityRoute.HOUSE_NONE
        state.isLoading -> FidelityRoute.DASHBOARD
        else -> FidelityRoute.HOUSE_NONE
    }
    val backStack = FidelityBackStack.deserialize(backStackNames, rootRoute)
    val currentRoute = backStack.current
    val household = state.household?.let {
        FidelityUiMapper.household(it, state.activeInvitationCode)
    }
    val categories = FidelityUiMapper.categories(state)
    val expenses = FidelityUiMapper.expenses(state, state.expenseRevisionHistory)
    val settlements = FidelityUiMapper.settlements(state)
    val notifications = FidelityUiMapper.notifications(state, localizedContext)
    val debts = FidelityUiMapper.debts(state, state.periodBalance)
    val summary = FidelityUiMapper.dashboardSummary(state)
    val currentDebt = debts.firstOrNull { it.otherMemberId == selectedDebtId }
    val currentExpense = expenses.firstOrNull { it.expenseId == selectedExpenseId }
    val currentName = state.household?.members
        ?.firstOrNull { it.memberId == state.household.currentMemberId }
        ?.displayName.orEmpty()
    val toast = state.feedback?.let { feedback ->
        val (messageId, type) = when (feedback) {
            DashboardFeedback.HOUSEHOLD_CREATED ->
                R.string.feedback_household_created to FidelityToastType.SUCCESS
            DashboardFeedback.HOUSEHOLD_JOINED ->
                R.string.feedback_household_joined to FidelityToastType.SUCCESS
            DashboardFeedback.HOUSEHOLD_LEFT ->
                R.string.feedback_household_left to FidelityToastType.INFO
            DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER ->
                R.string.ui_house_leave_blocked_owner to FidelityToastType.ERROR
            DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE ->
                R.string.ui_house_leave_blocked_balance to FidelityToastType.ERROR
            DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT ->
                R.string.ui_house_leave_blocked_pending to FidelityToastType.ERROR
            DashboardFeedback.EXPENSE_CREATED ->
                R.string.feedback_expense_created to FidelityToastType.SUCCESS
            DashboardFeedback.EXPENSE_UPDATED ->
                R.string.feedback_expense_updated to FidelityToastType.SUCCESS
            DashboardFeedback.EXPENSE_CANCELLED ->
                R.string.feedback_expense_cancelled to FidelityToastType.INFO
            DashboardFeedback.PAYMENT_REQUESTED ->
                R.string.feedback_payment_requested to FidelityToastType.SUCCESS
            DashboardFeedback.PAYMENT_CONFIRMED ->
                R.string.feedback_payment_confirmed to FidelityToastType.SUCCESS
            DashboardFeedback.PAYMENT_REJECTED ->
                R.string.feedback_payment_rejected to FidelityToastType.INFO
            DashboardFeedback.PAYMENT_CANCELLED ->
                R.string.feedback_payment_cancelled to FidelityToastType.INFO
            DashboardFeedback.ACTION_FAILED ->
                R.string.dashboard_error_general to FidelityToastType.ERROR
            DashboardFeedback.REFRESH_FAILED ->
                (state.actionError?.messageResource() ?: R.string.dashboard_error_general) to
                    FidelityToastType.ERROR
            DashboardFeedback.RECEIPT_UPLOAD_FAILED ->
                R.string.feedback_receipt_upload_failed to FidelityToastType.ERROR
            DashboardFeedback.RECEIPT_LOAD_FAILED ->
                R.string.feedback_receipt_load_failed to FidelityToastType.ERROR
            DashboardFeedback.PAYMENT_RECEIPT_INVALID_PDF ->
                R.string.feedback_payment_receipt_invalid_pdf to FidelityToastType.ERROR
            DashboardFeedback.PAYMENT_RECEIPT_TOO_LARGE ->
                R.string.feedback_payment_receipt_too_large to FidelityToastType.ERROR
            DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED ->
                R.string.feedback_payment_receipt_upload_failed to FidelityToastType.ERROR
            DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED ->
                R.string.feedback_payment_receipt_load_failed to FidelityToastType.ERROR
            DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_PENDING ->
                R.string.feedback_payment_receipt_upload_pending to FidelityToastType.INFO
            DashboardFeedback.PAYMENT_RECEIPT_ALREADY_ATTACHED ->
                R.string.feedback_payment_receipt_already_attached to FidelityToastType.ERROR
        }
        FidelityToast(feedback.ordinal.toLong(), stringResource(messageId), type)
    } ?: accountState.feedback?.let { accountFeedback ->
        val messageId = when (accountFeedback) {
            AccountFeedback.DISPLAY_NAME_UPDATED -> R.string.profile_edit_name_success
            AccountFeedback.EMAIL_UPDATED -> R.string.profile_change_email_success
        }
        FidelityToast(
            id = 1_000L + accountFeedback.ordinal,
            message = stringResource(messageId),
            type = FidelityToastType.SUCCESS
        )
    }

    LaunchedEffect(state.household?.householdId, state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        val currentHouseholdId = state.household?.householdId
        if (lastObservedHouseholdId != currentHouseholdId) {
            if (lastObservedHouseholdId != null) {
                selectedCategory = "all"
                selectedDebtId = ""
                selectedExpenseId = ""
                oweTab = true
            }
            lastObservedHouseholdId = currentHouseholdId
        }
    }

    LaunchedEffect(state.household?.householdId, state.isLoading, state.error) {
        if (shouldShowNoHousehold(state, currentRoute)) {
            backStackNames = backStack.replaceRoot(FidelityRoute.HOUSE_NONE).serialize()
        } else if (shouldShowDashboardAfterHouseholdSetup(state, currentRoute)) {
            backStackNames = backStack.replaceRoot(FidelityRoute.DASHBOARD).serialize()
        }
    }

    LaunchedEffect(state.feedback) {
        when (state.feedback) {
            DashboardFeedback.EXPENSE_CREATED,
            DashboardFeedback.EXPENSE_UPDATED,
            DashboardFeedback.EXPENSE_CANCELLED -> {
                backStackNames = backStack
                    .replaceAfterSubmit(FidelityRoute.EXPENSES, rootRoute)
                    .serialize()
            }
            DashboardFeedback.PAYMENT_REQUESTED -> {
                backStackNames = backStack
                    .replaceAfterSubmit(FidelityRoute.PAYMENTS, rootRoute)
                    .serialize()
            }
            else -> Unit
        }
    }

    fun navigate(target: FidelityRoute) {
        backStackNames = backStack.push(target).serialize()
    }

    fun openNotificationTarget(target: NotificationNavigationTarget) {
        val activeHouseholdId = state.household?.householdId ?: return
        if (target.householdId != null && target.householdId != activeHouseholdId) {
            return
        }
        target.notificationId?.let(actions.onMarkNotificationRead)
        when (target.route) {
            FidelityRoute.EXPENSE_DETAIL -> {
                val expenseId = target.entityId
                if (!expenseId.isNullOrBlank() && expenses.any { it.expenseId == expenseId }) {
                    selectedExpenseId = expenseId
                    actions.onLoadExpenseRevisions(expenseId)
                    navigate(FidelityRoute.EXPENSE_DETAIL)
                } else {
                    navigate(FidelityRoute.EXPENSES)
                }
            }
            FidelityRoute.HOUSE_MANAGE -> navigate(FidelityRoute.HOUSE_MANAGE)
            FidelityRoute.PAYMENTS -> navigate(FidelityRoute.PAYMENTS)
            FidelityRoute.EXPENSES -> navigate(FidelityRoute.EXPENSES)
            else -> navigate(FidelityRoute.NOTIFICATIONS)
        }
    }

    LaunchedEffect(pendingNotificationTarget, state.household?.householdId, state.isLoading) {
        val target = pendingNotificationTarget ?: return@LaunchedEffect
        if (state.isLoading || state.household == null) return@LaunchedEffect
        openNotificationTarget(target)
        onNotificationTargetConsumed()
    }

    fun navigateTab(target: FidelityRoute) {
        backStackNames = backStack.selectTab(target, rootRoute).serialize()
    }

    fun navigateBack() {
        if (!state.isSubmitting && !state.isLoading) {
            backStackNames = backStack.pop(rootRoute).serialize()
        }
    }

    BackHandler(enabled = backStack.canPop(rootRoute) || state.isSubmitting) {
        navigateBack()
    }

    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
        LocalLayoutDirection provides
            if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        LocalThemeToggleAction provides onToggleTheme
    ) {
        UniSplitFidelityTheme(darkTheme = isDarkTheme, isRtl = language.isRtl) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                if (state.isLoading) {
                    WarmSkeletonDashboard()
                } else if (state.error != null && state.household == null &&
                    currentRoute !in setOf(FidelityRoute.HOUSE_CREATE, FidelityRoute.HOUSE_JOIN)
                ) {
                    HouseholdLoadError(state.error, actions.onRefresh)
                } else {
                    when (currentRoute) {
                        FidelityRoute.HOUSE_NONE -> NoHouseholdFidelityScreen(
                            userInitials = currentName.initials(),
                            onCreateHousehold = { navigate(FidelityRoute.HOUSE_CREATE) },
                            onJoinHousehold = { navigate(FidelityRoute.HOUSE_JOIN) },
                            onOpenProfile = { navigate(FidelityRoute.PROFILE) }
                        )
                        FidelityRoute.HOUSE_CREATE -> CreateHouseholdFidelityScreen(
                            householdName = state.householdName,
                            isSubmitting = state.isSubmitting,
                            errorMessage = state.actionError?.let {
                                stringResource(it.messageResource())
                            },
                            onHouseholdNameChanged = actions.onHouseholdNameChanged,
                            onBack = ::navigateBack,
                            onSubmit = actions.onCreateHousehold
                        )
                        FidelityRoute.HOUSE_JOIN -> JoinHouseholdFidelityScreen(
                            invitationToken = state.invitationToken,
                            isSubmitting = state.isSubmitting,
                            errorMessage = state.actionError?.let {
                                stringResource(it.messageResource())
                            },
                            onTokenChanged = actions.onInvitationTokenChanged,
                            onBack = ::navigateBack,
                            onSubmit = actions.onJoinHousehold
                        )
                        FidelityRoute.HOUSE_MANAGE -> household?.let { model ->
                            val leaveErrorMessage = when (state.leaveErrorFeedback) {
                                DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER ->
                                    stringResource(R.string.ui_house_leave_blocked_owner)
                                DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE ->
                                    stringResource(R.string.ui_house_leave_blocked_balance)
                                DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT ->
                                    stringResource(R.string.ui_house_leave_blocked_pending)
                                else -> null
                            }
                            HouseholdManageFidelityScreen(
                                household = model,
                                isSubmitting = state.isSubmitting,
                                onBack = ::navigateBack,
                                onCreateInvitation = actions.onCreateInvitation,
                                onCopyInvitation = actions.onCopyInvitation,
                                onShareInvitation = actions.onShareInvitation,
                                onTransferOwnership = actions.onTransferOwnership,
                                onLeaveHousehold = actions.onLeaveHousehold,
                                canLeaveHousehold = true,
                                leaveErrorMessage = leaveErrorMessage
                            )
                        } ?: UnavailableFidelityScreen()
                        FidelityRoute.DASHBOARD -> DashboardFidelityScreen(
                            householdName = household?.name.orEmpty(),
                            summary = summary,
                            recentExpenses = expenses.take(3),
                            onOpenHouseholdManage = { navigate(FidelityRoute.HOUSE_MANAGE) },
                            onOpenNotifications = { navigate(FidelityRoute.NOTIFICATIONS) },
                            onOpenDebtsOwe = {
                                oweTab = true
                                navigate(FidelityRoute.DEBTS)
                            },
                            onOpenDebtsOwed = {
                                oweTab = false
                                navigate(FidelityRoute.DEBTS)
                            },
                            onOpenRecordPayment = {
                                debts.firstOrNull { it.iOwe && it.payableMinor > 0L }?.let {
                                    actions.onPreparePayment(it.otherMemberId)
                                    navigate(FidelityRoute.PAYMENT_FORM)
                                }
                            },
                            onOpenPayments = { navigate(FidelityRoute.PAYMENTS) },
                            onOpenAllExpenses = { navigate(FidelityRoute.EXPENSES) },
                            onOpenExpenseDetail = { id ->
                                selectedExpenseId = id
                                actions.onLoadExpenseRevisions(id)
                                navigate(FidelityRoute.EXPENSE_DETAIL)
                            },
                            onOpenAddExpense = {
                                actions.onPrepareAddExpense()
                                navigate(FidelityRoute.EXPENSE_FORM)
                            },
                            onNavigateTab = ::navigateTab,
                            isRefreshing = state.isRefreshing,
                            onRefresh = actions.onPullToRefresh
                        )
                        FidelityRoute.EXPENSES -> {
                            val nowMs = System.currentTimeMillis()
                            val visibleActiveIds = ExpenseVisibilityPolicy.filterActiveList(
                                state.expenses
                            ).mapTo(hashSetOf()) { it.expenseId }
                            val paidIds = ExpenseVisibilityPolicy.filterPaidExpenses(
                                state.expenses,
                                nowMs
                            ).mapTo(hashSetOf()) { it.expenseId }
                            ExpensesListFidelityScreen(
                                periodLabel = state.periodBalance?.period?.let {
                                    "%04d-%02d".format(it.year, it.month)
                                }.orEmpty(),
                                categories = categories,
                                selectedCategoryCode = selectedCategory,
                                expenses = expenses.filter { it.expenseId in visibleActiveIds },
                                onSelectCategory = { selectedCategory = it },
                                onOpenExpenseDetail = { id ->
                                    selectedExpenseId = id
                                    actions.onLoadExpenseRevisions(id)
                                    navigate(FidelityRoute.EXPENSE_DETAIL)
                                },
                                onOpenAddExpense = {
                                    actions.onPrepareAddExpense()
                                    navigate(FidelityRoute.EXPENSE_FORM)
                                },
                                onNavigateTab = ::navigateTab,
                                isRefreshing = state.isRefreshing,
                                onRefresh = actions.onPullToRefresh,
                                paidCount = paidIds.size,
                                onOpenPaidExpenses = { navigate(FidelityRoute.PAID_EXPENSES) }
                            )
                        }
                        FidelityRoute.PAID_EXPENSES -> {
                            val nowMs = System.currentTimeMillis()
                            val paidIds = ExpenseVisibilityPolicy.filterPaidExpenses(
                                state.expenses,
                                nowMs
                            ).mapTo(hashSetOf()) { it.expenseId }
                            PaidExpensesFidelityScreen(
                                expenses = expenses.filter { it.expenseId in paidIds },
                                onOpenExpenseDetail = { id ->
                                    selectedExpenseId = id
                                    actions.onLoadExpenseRevisions(id)
                                    navigate(FidelityRoute.EXPENSE_DETAIL)
                                },
                                onBack = ::navigateBack
                            )
                        }
                        FidelityRoute.EXPENSE_FORM -> ExpenseFormFidelityScreen(
                            form = ExpenseFormUiState(
                                isEditing = state.editingExpenseId != null,
                                title = state.expenseDescription,
                                amountInput = state.expenseAmount,
                                dateIso = state.expenseDateIso.ifBlank {
                                    AppTime.today().toString()
                                },
                                payerMemberId = state.expensePayerMemberId,
                                categoryId = state.expenseCategoryId,
                                isEqualSplit = state.expenseMode.name == "EQUAL",
                                selectedParticipantIds = state.expenseParticipantIds,
                                customAmounts = state.customAmounts,
                                isSubmitting = state.isSubmitting
                            ),
                            categories = categories,
                            members = household?.members.orEmpty(),
                            onBack = ::navigateBack,
                            onTitleChanged = actions.onExpenseDescriptionChanged,
                            onAmountChanged = actions.onExpenseAmountChanged,
                            onPayerChanged = actions.onExpensePayerChanged,
                            onCategoryChanged = actions.onExpenseCategoryChanged,
                            onSplitModeChanged = {
                                actions.onExpenseModeChanged(
                                    if (it) ExpenseEntryMode.EQUAL else ExpenseEntryMode.CUSTOM
                                )
                            },
                            onParticipantToggled = actions.onParticipantToggled,
                            onCustomAmountChanged = actions.onCustomAmountChanged,
                            onEditReasonChanged = {},
                            onSave = actions.onCreateExpense,
                            onCancelExpense = if (state.editingExpenseId != null) {
                                actions.onCancelEditingExpense
                            } else {
                                null
                            },
                            onDateChanged = actions.onExpenseDateChanged,
                            pendingReceiptBytes = state.pendingReceipt?.bytes,
                            existingReceiptBytes = state.existingReceiptPath?.let {
                                state.loadedReceipts[it]
                            },
                            hasExistingReceipt = !state.existingReceiptPath.isNullOrBlank(),
                            onPickFromGallery = actions.onPickReceiptFromGallery,
                            onCaptureFromCamera = actions.onCaptureReceiptFromCamera,
                            onClearReceipt = actions.onClearReceipt
                        )
                        FidelityRoute.EXPENSE_DETAIL -> currentExpense?.let { detail ->
                            ExpenseDetailFidelityScreen(
                                expense = detail,
                                onBack = ::navigateBack,
                                onEdit = if (detail.isCreator &&
                                    !detail.isCancelled &&
                                    !detail.isSettled
                                ) {
                                    {
                                        actions.onPrepareEditExpense(detail.expenseId)
                                        navigate(FidelityRoute.EXPENSE_FORM)
                                    }
                                } else {
                                    null
                                },
                                receiptBytes = detail.receiptPath?.let {
                                    state.loadedReceipts[it]
                                },
                                onLoadReceipt = actions.onLoadReceipt
                            )
                        } ?: UnavailableFidelityScreen(onBack = ::navigateBack)
                        FidelityRoute.DEBTS -> DebtsListFidelityScreen(
                            showOweTab = oweTab,
                            debts = debts,
                            onToggleTab = { oweTab = it },
                            onOpenDebtDetail = {
                                selectedDebtId = it
                                navigate(FidelityRoute.DEBT_DETAIL)
                            },
                            onNavigateTab = ::navigateTab,
                            isRefreshing = state.isRefreshing,
                            onRefresh = actions.onPullToRefresh
                        )
                        FidelityRoute.DEBT_DETAIL -> currentDebt?.let {
                            DebtDetailFidelityScreen(
                                debt = it,
                                onBack = ::navigateBack,
                                onRecordPayment = {
                                    actions.onPreparePayment(it.otherMemberId)
                                    navigate(FidelityRoute.PAYMENT_FORM)
                                }
                            )
                        } ?: UnavailableFidelityScreen(onBack = ::navigateBack)
                        FidelityRoute.PAYMENTS -> PaymentsListFidelityScreen(
                            settlements = settlements,
                            isSubmitting = state.isSubmitting,
                            onBack = ::navigateBack,
                            onOpenRecordPayment = {
                                debts.firstOrNull { it.iOwe && it.payableMinor > 0L }?.let {
                                    actions.onPreparePayment(it.otherMemberId)
                                    navigate(FidelityRoute.PAYMENT_FORM)
                                }
                            },
                            onConfirmSettlement = actions.onConfirmPayment,
                            onRejectSettlement = actions.onRejectPayment,
                            onCancelSettlement = actions.onCancelPayment,
                            onOpenCorrection = { navigate(FidelityRoute.PAYMENT_CORRECTION) },
                            isRefreshing = state.isRefreshing,
                            onRefresh = actions.onPullToRefresh,
                            onOpenReceipt = actions.onOpenSettlementReceipt
                        )
                        FidelityRoute.PAYMENT_FORM -> PaymentFormFidelityScreen(
                            creditors = debts.filter {
                                it.iOwe && (
                                    it.payableMinor > 0L ||
                                        (
                                            state.hasPendingPaymentReceiptRetry &&
                                                it.otherMemberId == state.selectedCreditorMemberId
                                            )
                                    )
                            },
                            selectedCreditorId = state.selectedCreditorMemberId,
                            isFullPayment = state.paymentAmount ==
                                MoneyText.formatInput(state.availablePaymentMinor),
                            amountInput = state.paymentAmount,
                            note = state.paymentReason,
                            isSubmitting = state.isSubmitting,
                            onBack = ::navigateBack,
                            onSelectCreditor = actions.onPreparePayment,
                            onModeChanged = { full ->
                                if (full) {
                                    actions.onPaymentAmountChanged(
                                        MoneyText.formatInput(state.availablePaymentMinor)
                                    )
                                } else if (state.paymentAmount ==
                                    MoneyText.formatInput(state.availablePaymentMinor)
                                ) {
                                    actions.onPaymentAmountChanged("")
                                }
                            },
                            onAmountChanged = actions.onPaymentAmountChanged,
                            onNoteChanged = actions.onPaymentReasonChanged,
                            onSubmit = actions.onRequestPayment,
                            pendingReceiptFileName = state.pendingPaymentReceipt?.fileName,
                            pendingReceiptSizeBytes = state.pendingPaymentReceipt?.sizeBytes,
                            pendingReceiptBytes = state.pendingPaymentReceipt?.bytes,
                            onPickReceipt = actions.onPickPaymentReceipt,
                            onClearReceipt = actions.onClearPaymentReceipt,
                            isRetryingReceiptUpload = state.hasPendingPaymentReceiptRetry
                        )
                        FidelityRoute.PAYMENT_CORRECTION -> UnavailableFidelityScreen(
                            title = stringResource(R.string.ui_pay_correction_title),
                            onBack = ::navigateBack
                        )
                        FidelityRoute.REPORTS -> ReportsFidelityScreen(emptyList(), null, {
                        }, ::navigateTab)
                        FidelityRoute.NOTIFICATIONS -> NotificationsFidelityScreen(
                            notifications = notifications,
                            onBack = ::navigateBack,
                            onMarkAllRead = actions.onMarkAllNotificationsRead,
                            onNotificationClick = { notificationId ->
                                val item = state.notifications.firstOrNull {
                                    it.id == notificationId
                                }
                                if (item != null) {
                                    openNotificationTarget(NotificationDeepLink.fromItem(item))
                                } else {
                                    actions.onMarkNotificationRead(notificationId)
                                }
                            }
                        )
                        FidelityRoute.PROFILE -> ProfileFidelityScreen(
                            displayName = accountState.displayNameOverride ?: currentName,
                            email = accountState.emailOverride ?: state.userEmail,
                            activeLanguage = language,
                            activeTheme = if (isDarkTheme) {
                                FidelityThemeMode.DARK
                            } else {
                                FidelityThemeMode.LIGHT
                            },
                            onSelectLanguage = {
                                language = it
                                actions.onLocaleChanged(it.code)
                            },
                            onSelectTheme = {
                                if ((it == FidelityThemeMode.DARK) !=
                                    isDarkTheme
                                ) {
                                    onToggleTheme()
                                }
                            },
                            onSignOut = onSignOut,
                            onNavigateTab = ::navigateTab,
                            accountState = accountState,
                            accountActions = accountActions,
                            isGoogleOnlyAccount = isGoogleOnlyAccount,
                            hasGoogleProvider = hasGoogleProvider
                        )
                    }
                }
                state.viewingPaymentReceipt?.let { viewing ->
                    PaymentPdfViewerDialog(
                        fileName = viewing.fileName,
                        pdfBytes = viewing.bytes,
                        isLoading = viewing.isLoading,
                        hasError = viewing.hasError,
                        onDismiss = actions.onCloseSettlementReceipt
                    )
                }
                WarmToastBanner(
                    toast = toast,
                    onDismiss = {
                        actions.onFeedbackShown()
                        accountActions.onFeedbackShown()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            bottom = if (currentRoute in fidelityBottomNavRoutes) 80.dp else 0.dp
                        )
                        .navigationBarsPadding()
                        .testTag("fidelity-toast")
                )
            }
        }
    }
}

@Composable
private fun UnavailableFidelityScreen(title: String? = null, onBack: (() -> Unit)? = null) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        onBack?.let {
            WarmTopBar(
                title = title ?: stringResource(R.string.ui_feature_not_available),
                onBack = it
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                stringResource(R.string.ui_feature_not_available),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.testTag("fidelity-unavailable-message")
            )
        }
    }
}

@Composable
private fun HouseholdLoadError(error: DashboardLoadError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(error.messageResource()),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.bodyLarge
        )
        WarmPrimaryButton(
            text = stringResource(R.string.ui_common_retry),
            onClick = onRetry,
            modifier = Modifier.padding(top = 16.dp)
        )
    }
}

private fun String.initials(): String = trim().split(Regex("\\s+")).take(2)
    .mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("").ifBlank { "?" }

private fun DashboardLoadError.messageResource(): Int = when (this) {
    DashboardLoadError.NETWORK -> R.string.dashboard_error_network
    DashboardLoadError.FORBIDDEN -> R.string.dashboard_error_forbidden
    DashboardLoadError.NOT_CONFIGURED -> R.string.dashboard_error_not_configured
    DashboardLoadError.GENERAL -> R.string.dashboard_error_general
}

private val fidelityBottomNavRoutes = setOf(
    FidelityRoute.DASHBOARD,
    FidelityRoute.EXPENSES,
    FidelityRoute.DEBTS,
    FidelityRoute.REPORTS,
    FidelityRoute.PROFILE
)

private fun shouldShowNoHousehold(state: DashboardUiState, route: FidelityRoute): Boolean {
    val waitingForSession = state.userId.isBlank() || state.isLoading
    if (waitingForSession || state.household != null || state.error != null) {
        return false
    }
    return route !in
        setOf(FidelityRoute.HOUSE_CREATE, FidelityRoute.HOUSE_JOIN, FidelityRoute.PROFILE)
}

private fun shouldShowDashboardAfterHouseholdSetup(
    state: DashboardUiState,
    route: FidelityRoute
): Boolean {
    if (state.isLoading || state.household == null) return false
    return route in
        setOf(FidelityRoute.HOUSE_NONE, FidelityRoute.HOUSE_CREATE, FidelityRoute.HOUSE_JOIN)
}
