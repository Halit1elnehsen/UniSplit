@file:Suppress(
    "CyclomaticComplexMethod",
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "MaxLineLength",
    "TooManyFunctions",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.unisplit.R
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSplitCalculator
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.settlement.SettlementRecord
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(state: DashboardUiState, actions: DashboardActions, onSignOut: () -> Unit) {
    var showSignOutConfirmation by remember { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        floatingActionButton = {
            if (state.route == DashboardRoute.HOME && state.household != null) {
                QuickExpenseFab {
                    actions.onNavigate(DashboardRoute.ADD_EXPENSE)
                }
            }
        },
        bottomBar = {
            if (state.route in bottomRoutes && state.household != null) {
                DashboardBottomBar(route = state.route, onNavigate = actions.onNavigate)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { insets ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets)
                .imePadding()
        ) {
            AnimatedContent(
                targetState = state.route,
                transitionSpec = {
                    (fadeIn() + slideInVertically { it / 50 }) togetherWith fadeOut()
                },
                label = "dashboard-route"
            ) { route ->
                when (route) {
                    DashboardRoute.HOME -> if (state.userId.isBlank() ||
                        (state.isLoading && state.household == null)
                    ) {
                        LoadingScreen()
                    } else if (state.household == null && state.error != null) {
                        LoadFailedScreen(state.error, actions.onRefresh)
                    } else if (state.household == null) {
                        NoHouseholdScreen(actions)
                    } else {
                        DashboardHome(state, actions)
                    }
                    DashboardRoute.EXPENSES -> ExpensesScreen(state, actions)
                    DashboardRoute.DEBTS -> DebtsScreen(state, actions)
                    DashboardRoute.PAYMENTS -> PaymentsScreen(state, actions)
                    DashboardRoute.PROFILE -> ProfileScreen(state) {
                        showSignOutConfirmation = true
                    }
                    DashboardRoute.ADD_EXPENSE -> ExpenseFormScreen(state, actions)
                    DashboardRoute.PAYMENT_FORM -> PaymentFormScreen(state, actions)
                    DashboardRoute.CREATE_HOUSEHOLD -> CreateHouseholdScreen(state, actions)
                    DashboardRoute.JOIN_HOUSEHOLD -> JoinHouseholdScreen(state, actions)
                }
            }
            if (state.isLoading && state.household == null && state.error == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            state.error?.let { error ->
                ErrorBanner(
                    error = error,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onRetry = actions.onRefresh
                )
            }
            state.feedback?.let { feedback ->
                if (feedback != DashboardFeedback.ACTION_FAILED) {
                    SuccessToast(
                        feedback,
                        Modifier.align(Alignment.TopCenter),
                        actions.onFeedbackShown
                    )
                }
            }
        }
    }
    if (showSignOutConfirmation) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirmation = false },
            title = { Text(stringResource(R.string.dashboard_signout_title)) },
            text = { Text(stringResource(R.string.dashboard_signout_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirmation = false
                    onSignOut()
                }) { Text(stringResource(R.string.dashboard_signout)) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirmation = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }
}

data class DashboardActions(
    val onNavigate: (DashboardRoute) -> Unit,
    val onRefresh: () -> Unit,
    val onFeedbackShown: () -> Unit,
    val onHouseholdNameChanged: (String) -> Unit,
    val onInvitationTokenChanged: (String) -> Unit,
    val onCreateHousehold: () -> Unit,
    val onJoinHousehold: () -> Unit,
    val onExpenseAmountChanged: (String) -> Unit,
    val onExpenseDescriptionChanged: (String) -> Unit,
    val onExpenseCategoryChanged: (String) -> Unit,
    val onExpensePayerChanged: (String) -> Unit,
    val onExpenseModeChanged: (ExpenseEntryMode) -> Unit,
    val onParticipantToggled: (String) -> Unit,
    val onCustomAmountChanged: (String, String) -> Unit,
    val onCreateExpense: () -> Unit,
    val onPreparePayment: (String) -> Unit,
    val onPaymentAmountChanged: (String) -> Unit,
    val onPaymentReasonChanged: (String) -> Unit,
    val onRequestPayment: () -> Unit,
    val onConfirmPayment: (String) -> Unit,
    val onRejectPayment: (String) -> Unit,
    val onCancelPayment: (String) -> Unit,
    val onCreateInvitation: () -> Unit = {},
    val onTransferOwnership: (String) -> Unit = {},
    val onLeaveHousehold: () -> Unit = {},
    val onLoadExpenseRevisions: (String) -> Unit = {},
    val onCopyInvitation: (String) -> Unit = {},
    val onShareInvitation: (String) -> Unit = {},
    val onLocaleChanged: (String) -> Unit = {},
    val onPullToRefresh: () -> Unit = {},
    val onMarkNotificationRead: (String) -> Unit = {},
    val onMarkAllNotificationsRead: () -> Unit = {},
    val onExpenseDateChanged: (String) -> Unit = {},
    val onPrepareAddExpense: () -> Unit = {},
    val onPrepareEditExpense: (String) -> Unit = {},
    val onCancelEditingExpense: () -> Unit = {},
    val onPickReceiptFromGallery: () -> Unit = {},
    val onCaptureReceiptFromCamera: () -> Unit = {},
    val onClearReceipt: () -> Unit = {},
    val onLoadReceipt: (String) -> Unit = {},
    val onPickPaymentReceipt: () -> Unit = {},
    val onClearPaymentReceipt: () -> Unit = {},
    val onOpenSettlementReceipt: (String, String) -> Unit = { _, _ -> },
    val onCloseSettlementReceipt: () -> Unit = {}
)

private val bottomRoutes = setOf(
    DashboardRoute.HOME,
    DashboardRoute.EXPENSES,
    DashboardRoute.DEBTS,
    DashboardRoute.PROFILE
)

@Composable
private fun DashboardBottomBar(route: DashboardRoute, onNavigate: (DashboardRoute) -> Unit) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        val items = listOf(
            Triple(DashboardRoute.HOME, "⌂", R.string.dashboard_nav_home),
            Triple(DashboardRoute.EXPENSES, "▤", R.string.dashboard_nav_expenses),
            Triple(DashboardRoute.DEBTS, "↔", R.string.dashboard_nav_debts),
            Triple(null, "▥", R.string.dashboard_nav_reports),
            Triple(DashboardRoute.PROFILE, "◉", R.string.dashboard_nav_profile)
        )
        items.forEach { (destination, glyph, label) ->
            val enabled = destination != null
            NavigationBarItem(
                selected = destination == route,
                onClick = { destination?.let(onNavigate) },
                enabled = enabled,
                icon = { Text(glyph, fontSize = 21.sp, fontWeight = FontWeight.SemiBold) },
                label = { Text(stringResource(label), fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = 0.45f
                    ),
                    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = 0.45f
                    )
                )
            )
        }
    }
}

@Composable
private fun DashboardHome(state: DashboardUiState, actions: DashboardActions) {
    val home = requireNotNull(state.household)
    val currentBalance = state.balance?.members?.firstOrNull { it.memberId == home.currentMemberId }
    val currentPairs = state.balance?.pairs.orEmpty().filter {
        it.debtorMemberId == home.currentMemberId || it.creditorMemberId == home.currentMemberId
    }
    val pendingCount = state.settlements.count { it.status == "pending" }
    ScreenScaffold(
        header = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        stringResource(R.string.dashboard_greeting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        home.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Avatar(
                    initials = home.members.firstOrNull {
                        it.memberId == home.currentMemberId
                    }?.displayName?.initials().orEmpty()
                ) {
                    actions.onNavigate(DashboardRoute.PROFILE)
                }
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            WarmCard(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    stringResource(R.string.dashboard_net_position),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = currentBalance?.netReceivableMinor?.let(MoneyText::formatTry) ?: "—",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                val netText = when {
                    currentBalance == null -> stringResource(R.string.dashboard_balance_unavailable)
                    currentBalance.netReceivableMinor > 0 -> stringResource(
                        R.string.dashboard_net_owed_to_you
                    )
                    currentBalance.netReceivableMinor < 0 -> stringResource(
                        R.string.dashboard_net_you_owe
                    )
                    else -> stringResource(R.string.dashboard_net_settled)
                }
                Text(
                    netText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            WarmAction(
                onClick = { actions.onNavigate(DashboardRoute.PAYMENTS) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "↗",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (pendingCount > 0) {
                                stringResource(R.string.dashboard_pending_title, pendingCount)
                            } else {
                                stringResource(R.string.dashboard_payment_history_title)
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Text(
                            if (pendingCount > 0) {
                                stringResource(R.string.dashboard_pending_subtitle)
                            } else {
                                stringResource(R.string.dashboard_payment_history_subtitle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f)
                        )
                    }
                    Text("›", fontSize = 25.sp, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.dashboard_my_debts),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = {
                    actions.onNavigate(DashboardRoute.DEBTS)
                }) { Text(stringResource(R.string.dashboard_see_all)) }
            }
            if (state.error != null) {
                EmptyInline(text = stringResource(R.string.dashboard_error_general))
            } else if (currentPairs.isEmpty()) {
                EmptyInline(text = stringResource(R.string.dashboard_no_balances))
            } else {
                Column(Modifier.clip(RoundedCornerShape(18.dp))) {
                    currentPairs.take(3).forEachIndexed { index, pair ->
                        PairRow(pair, state, actions)
                        if (index !=
                            currentPairs.take(3).lastIndex
                        ) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outline.copy(alpha = .55f)
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.dashboard_recent_expenses),
                    style = MaterialTheme.typography.titleMedium
                )
                TextButton(onClick = {
                    actions.onNavigate(DashboardRoute.EXPENSES)
                }) { Text(stringResource(R.string.dashboard_see_all)) }
            }
            if (state.expenses.isEmpty()) {
                EmptyInline(text = stringResource(R.string.dashboard_no_expenses))
            } else {
                ExpenseList(state.expenses.take(3), state, onClick = {
                    actions.onNavigate(DashboardRoute.EXPENSES)
                })
            }
        }
    }
}

@Composable
private fun QuickExpenseFab(onClick: () -> Unit) {
    WarmButton(onClick = onClick) {
        Text("＋", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.dashboard_add_expense), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NoHouseholdScreen(actions: DashboardActions) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = 82.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("⌂", fontSize = 48.sp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.household_empty_title),
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.household_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        WarmButton(onClick = {
            actions.onNavigate(DashboardRoute.CREATE_HOUSEHOLD)
        }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.household_create))
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = {
            actions.onNavigate(DashboardRoute.JOIN_HOUSEHOLD)
        }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.household_join))
        }
    }
}

@Composable
private fun LoadingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun LoadFailedScreen(error: DashboardLoadError?, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            stringResource(errorLabel(error ?: DashboardLoadError.GENERAL)),
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(12.dp))
        WarmButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
    }
}

@Composable
private fun ExpensesScreen(state: DashboardUiState, actions: DashboardActions) {
    ScreenScaffold(
        title = stringResource(R.string.dashboard_nav_expenses),
        trailing = {
            TextButton(onClick = { actions.onNavigate(DashboardRoute.ADD_EXPENSE) }) {
                Text(stringResource(R.string.dashboard_add))
            }
        }
    ) {
        if (state.error != null) {
            EmptyState(stringResource(R.string.dashboard_error_general))
        } else if (state.expenses.isEmpty()) {
            EmptyState(stringResource(R.string.dashboard_no_expenses))
        } else {
            ExpenseList(state.expenses, state, onClick = null)
        }
    }
}

@Composable
private fun ExpenseList(
    items: List<ExpenseSummary>,
    state: DashboardUiState,
    onClick: ((ExpenseSummary) -> Unit)?
) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)) {
        items.forEachIndexed { index, expense ->
            val rowContent: @Composable () -> Unit = { ExpenseRow(expense, state) }
            if (onClick == null) {
                rowContent()
            } else {
                WarmAction(onClick = { onClick(expense) }, modifier = Modifier.fillMaxWidth()) {
                    rowContent()
                }
            }
            if (index !=
                items.lastIndex
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = .6f))
            }
        }
    }
}

@Composable
private fun ExpenseRow(expense: ExpenseSummary, state: DashboardUiState) {
    val revision = expense.currentRevision
    val payer = state.household?.members?.firstOrNull {
        it.memberId == revision.payerMemberId
    }?.displayName ?: stringResource(R.string.common_member)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val category = state.categories.firstOrNull { it.id == revision.categoryId }
        CategoryBadge(category?.code ?: stringResource(R.string.common_member))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                revision.description.ifBlank { stringResource(R.string.expense_untitled) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold
            )
            Text(
                "$payer · ${revision.expenseDateIso}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(MoneyText.formatTry(revision.amount.value), fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun CategoryBadge(category: String) {
    val color = when (category.lowercase()) {
        "rent" -> MaterialTheme.colorScheme.secondary
        "bills", "utilities" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(
            category.take(2).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary
        )
    }
}

@Composable
private fun DebtsScreen(state: DashboardUiState, actions: DashboardActions) {
    val memberId = state.household?.currentMemberId
    val pairs = state.balance?.pairs.orEmpty().filter {
        it.debtorMemberId == memberId || it.creditorMemberId == memberId
    }
    ScreenScaffold(title = stringResource(R.string.dashboard_nav_debts)) {
        if (state.error != null) {
            EmptyState(stringResource(R.string.dashboard_error_general))
        } else if (pairs.isEmpty()) {
            EmptyState(stringResource(R.string.dashboard_no_balances))
        } else {
            Column(
                Modifier.clip(
                    RoundedCornerShape(18.dp)
                ).background(MaterialTheme.colorScheme.surface)
            ) {
                pairs.forEachIndexed { index, pair ->
                    PairRow(pair, state, actions, roomy = true)
                    if (index !=
                        pairs.lastIndex
                    ) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = .6f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PairRow(
    pair: BalancePair,
    state: DashboardUiState,
    actions: DashboardActions,
    roomy: Boolean = false
) {
    val home = state.household
    val myMember = home?.currentMemberId
    val iOwe = myMember == pair.debtorMemberId
    val otherId = if (iOwe) pair.creditorMemberId else pair.debtorMemberId
    val otherName =
        home?.members?.firstOrNull { it.memberId == otherId }?.displayName
            ?: stringResource(R.string.common_member)
    WarmAction(
        onClick = { if (iOwe) actions.onPreparePayment(otherId) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = 14.dp,
                vertical = if (roomy) 16.dp else 12.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            Avatar(initials = otherName.initials(), size = if (roomy) 42.dp else 36.dp) {}
            Column(Modifier.weight(1f)) {
                Text(otherName, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(if (iOwe) R.string.debt_you_owe else R.string.debt_owes_you),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (iOwe) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    MoneyText.formatTry(pair.amount.value),
                    fontWeight = FontWeight.ExtraBold,
                    color = if (iOwe) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
                if (iOwe) {
                    Text(
                        stringResource(R.string.debt_pay),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun PaymentsScreen(state: DashboardUiState, actions: DashboardActions) {
    val current = state.household?.currentMemberId
    val pending = state.settlements.filter { it.status == "pending" }
    val history = state.settlements.filter { it.status != "pending" }
    ScreenScaffold(
        title = stringResource(R.string.payments_title),
        onBack = { actions.onNavigate(DashboardRoute.HOME) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WarmCard(color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(
                    stringResource(R.string.payments_no_transfer_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                stringResource(R.string.payments_pending),
                style = MaterialTheme.typography.titleMedium
            )
            if (pending.isEmpty()) EmptyInline(stringResource(R.string.payments_none_pending))
            pending.forEach { item -> SettlementCard(item, current, state, actions) }
            Text(
                stringResource(R.string.payments_history),
                style = MaterialTheme.typography.titleMedium
            )
            if (history.isEmpty()) EmptyInline(stringResource(R.string.payments_no_history))
            history.forEach { item -> SettlementHistoryRow(item, state) }
        }
    }
}

@Composable
private fun SettlementCard(
    item: SettlementRecord,
    currentMemberId: String?,
    state: DashboardUiState,
    actions: DashboardActions
) {
    val members = state.household?.members.orEmpty()
    val payer =
        members.firstOrNull { it.memberId == item.payerMemberId }?.displayName
            ?: stringResource(R.string.common_member)
    val receiver =
        members.firstOrNull { it.memberId == item.receiverMemberId }?.displayName
            ?: stringResource(R.string.common_member)
    val incoming = item.receiverMemberId == currentMemberId
    WarmCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "$payer  →  $receiver",
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(MoneyText.formatTry(item.amount.value), fontWeight = FontWeight.ExtraBold)
        }
        if (item.reason.isNotBlank()) {
            Text(
                item.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (incoming) {
                WarmButton(onClick = {
                    actions.onConfirmPayment(item.settlementId)
                }, modifier = Modifier.weight(1f), enabled = !state.isSubmitting) {
                    Text(stringResource(R.string.payments_confirm))
                }
                OutlinedButton(onClick = {
                    actions.onRejectPayment(item.settlementId)
                }, modifier = Modifier.weight(1f), enabled = !state.isSubmitting) {
                    Text(stringResource(R.string.payments_reject))
                }
            } else if (item.payerMemberId == currentMemberId) {
                OutlinedButton(onClick = {
                    actions.onCancelPayment(item.settlementId)
                }, modifier = Modifier.fillMaxWidth(), enabled = !state.isSubmitting) {
                    Text(stringResource(R.string.payments_cancel_request))
                }
            }
        }
    }
}

@Composable
private fun SettlementHistoryRow(item: SettlementRecord, state: DashboardUiState) {
    val members = state.household?.members.orEmpty()
    val payer =
        members.firstOrNull { it.memberId == item.payerMemberId }?.displayName
            ?: stringResource(R.string.common_member)
    val receiver =
        members.firstOrNull { it.memberId == item.receiverMemberId }?.displayName
            ?: stringResource(R.string.common_member)
    WarmCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(
                    "$payer  →  $receiver",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    stringResource(statusLabel(item.status)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(MoneyText.formatTry(item.amount.value), fontWeight = FontWeight.ExtraBold)
        }
        if (item.reversed) {
            Text(
                stringResource(R.string.payments_reversed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

private fun statusLabel(status: String): Int = when (status) {
    "confirmed" -> R.string.payments_status_confirmed
    "rejected" -> R.string.payments_status_rejected
    "cancelled" -> R.string.payments_status_cancelled
    else -> R.string.payments_status_unknown
}

@Composable
private fun PaymentFormScreen(state: DashboardUiState, actions: DashboardActions) {
    val creditorName = state.household?.members?.firstOrNull {
        it.memberId ==
            state.selectedCreditorMemberId
    }?.displayName.orEmpty()
    ScreenScaffold(title = stringResource(R.string.payment_form_title), onBack = {
        actions.onNavigate(DashboardRoute.DEBTS)
    }) {
        val available = state.availablePaymentMinor
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WarmCard(color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(
                    stringResource(R.string.payment_form_no_transfer),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                stringResource(R.string.payment_form_to, creditorName),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.payment_form_available, MoneyText.formatTry(available)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = state.paymentAmount,
                onValueChange = actions.onPaymentAmountChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.payment_form_amount)) },
                suffix = { Text("₺") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                enabled = !state.isSubmitting
            )
            OutlinedTextField(
                value = state.paymentReason,
                onValueChange = actions.onPaymentReasonChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.payment_form_reason)) },
                singleLine = true,
                enabled = !state.isSubmitting
            )
            WarmButton(
                onClick = actions.onRequestPayment,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(stringResource(R.string.payment_form_submit))
                }
            }
        }
    }
}

@Composable
private fun ExpenseFormScreen(state: DashboardUiState, actions: DashboardActions) {
    ScreenScaffold(title = stringResource(R.string.expense_form_title), onBack = {
        actions.onNavigate(DashboardRoute.EXPENSES)
    }) {
        val home = state.household
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = state.expenseDescription,
                onValueChange = actions.onExpenseDescriptionChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.expense_form_description)) },
                singleLine = true
            )
            OutlinedTextField(
                value = state.expenseAmount,
                onValueChange = actions.onExpenseAmountChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.expense_form_amount)) },
                suffix = { Text("₺") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true
            )
            Text(
                stringResource(R.string.expense_form_category),
                style = MaterialTheme.typography.titleSmall
            )
            state.categories.forEach { category ->
                ChoiceRow(
                    label = category.label,
                    selected = category.id == state.expenseCategoryId,
                    onClick = { actions.onExpenseCategoryChanged(category.id) }
                )
            }
            Text(
                stringResource(R.string.expense_form_payer),
                style = MaterialTheme.typography.titleSmall
            )
            home?.members.orEmpty().forEach { member ->
                ChoiceRow(
                    label = member.displayName,
                    selected = member.memberId == state.expensePayerMemberId,
                    onClick = { actions.onExpensePayerChanged(member.memberId) }
                )
            }
            Text(
                stringResource(R.string.expense_form_split),
                style = MaterialTheme.typography.titleSmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChoice(
                    stringResource(R.string.expense_form_equal),
                    state.expenseMode == ExpenseEntryMode.EQUAL
                ) {
                    actions.onExpenseModeChanged(ExpenseEntryMode.EQUAL)
                }
                FilterChoice(
                    stringResource(R.string.expense_form_custom),
                    state.expenseMode == ExpenseEntryMode.CUSTOM
                ) {
                    actions.onExpenseModeChanged(ExpenseEntryMode.CUSTOM)
                }
            }
            home?.members.orEmpty().forEach { member ->
                val selected = member.memberId in state.expenseParticipantIds
                ChoiceRow(member.displayName, selected, {
                    actions.onParticipantToggled(member.memberId)
                })
                if (selected && state.expenseMode == ExpenseEntryMode.CUSTOM) {
                    OutlinedTextField(
                        value = state.customAmounts[member.memberId].orEmpty(),
                        onValueChange = { actions.onCustomAmountChanged(member.memberId, it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(stringResource(R.string.expense_form_share, member.displayName))
                        },
                        suffix = { Text("₺") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            }
            if (state.expenseMode == ExpenseEntryMode.EQUAL && state.expenseAmount.isNotBlank()) {
                val amount = MoneyText.parseMinor(state.expenseAmount)
                val preview: List<ExpenseSplit>? = amount?.let {
                    when (
                        val result = ExpenseSplitCalculator.calculateEqualSplits(
                            com.unisplit.domain.model.MinorAmount(it),
                            state.expenseParticipantIds.toList()
                        )
                    ) {
                        is ExpenseResult.Success -> result.value
                        is ExpenseResult.Failure -> null
                    }
                }
                if (preview != null) {
                    val shares = preview.joinToString(" · ") { split ->
                        val name = home?.members?.firstOrNull {
                            it.memberId == split.memberId
                        }?.displayName.orEmpty()
                        "$name ${MoneyText.formatTry(split.amount.value)}"
                    }
                    Text(
                        shares,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            WarmButton(
                onClick = actions.onCreateExpense,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting
            ) {
                if (state.isSubmitting) {
                    CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text(stringResource(R.string.expense_form_submit))
                }
            }
        }
    }
}

@Composable
private fun CreateHouseholdScreen(state: DashboardUiState, actions: DashboardActions) {
    ScreenScaffold(title = stringResource(R.string.household_create), onBack = {
        actions.onNavigate(DashboardRoute.HOME)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OutlinedTextField(
                value = state.householdName,
                onValueChange = actions.onHouseholdNameChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.household_name)) },
                singleLine = true
            )
            WarmCard(color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(
                    stringResource(R.string.household_rules),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            WarmButton(
                onClick = actions.onCreateHousehold,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting
            ) {
                Text(stringResource(R.string.household_create))
            }
        }
    }
}

@Composable
private fun JoinHouseholdScreen(state: DashboardUiState, actions: DashboardActions) {
    ScreenScaffold(title = stringResource(R.string.household_join), onBack = {
        actions.onNavigate(DashboardRoute.HOME)
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                stringResource(R.string.household_invitation_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = state.invitationToken,
                onValueChange = actions.onInvitationTokenChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.household_invitation_token)) },
                singleLine = true
            )
            WarmButton(
                onClick = actions.onJoinHousehold,
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.isSubmitting
            ) {
                Text(stringResource(R.string.household_join))
            }
        }
    }
}

@Composable
private fun ProfileScreen(state: DashboardUiState, onSignOut: () -> Unit) {
    ScreenScaffold(title = stringResource(R.string.dashboard_nav_profile)) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            WarmCard {
                Text(
                    stringResource(R.string.profile_account),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(state.userEmail, style = MaterialTheme.typography.titleMedium)
            }
            WarmCard {
                Text(
                    stringResource(R.string.profile_household),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    state.household?.name ?: stringResource(R.string.household_none),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.dashboard_signout))
            }
        }
    }
}

@Composable
private fun ScreenScaffold(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        if (header != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) { header() }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    TextButton(onClick = onBack) { Text("‹", fontSize = 26.sp) }
                }
                Text(
                    title.orEmpty(),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                trailing?.invoke()
            }
        }
        Column(
            Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { content() }
            }
        }
    }
}

@Composable
private fun WarmCard(
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(color)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}

@Composable
private fun WarmButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) UNISPLIT_PRESS_SCALE else 1f
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) { content() }
}

private const val UNISPLIT_PRESS_SCALE = 0.96f

@Composable
private fun WarmAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .graphicsLayer {
                scaleX = if (pressed) UNISPLIT_PRESS_SCALE else 1f
                scaleY =
                    if (pressed) UNISPLIT_PRESS_SCALE else 1f
            }
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick
            )
    ) { content() }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val border = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clip(
            RoundedCornerShape(13.dp)
        ).clickable(onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, border)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (selected) "●" else "○", color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(9.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun FilterChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        WarmButton(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun Avatar(
    initials: String,
    size: androidx.compose.ui.unit.Dp = 42.dp,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(
            size
        ).clip(
            CircleShape
        ).background(MaterialTheme.colorScheme.primary).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            initials.ifBlank {
                "·"
            },
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun EmptyInline(text: String) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text,
            Modifier.padding(14.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmptyState(text: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("◇", color = MaterialTheme.colorScheme.primary, fontSize = 30.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ErrorBanner(error: DashboardLoadError, modifier: Modifier, onRetry: () -> Unit) {
    Surface(
        modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            Modifier.padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(errorLabel(error)),
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
        }
    }
}

private fun errorLabel(error: DashboardLoadError): Int = when (error) {
    DashboardLoadError.NETWORK -> R.string.dashboard_error_network
    DashboardLoadError.FORBIDDEN -> R.string.dashboard_error_forbidden
    DashboardLoadError.NOT_CONFIGURED -> R.string.dashboard_error_not_configured
    DashboardLoadError.GENERAL -> R.string.dashboard_error_general
}

@Composable
private fun SuccessToast(feedback: DashboardFeedback, modifier: Modifier, onDismiss: () -> Unit) {
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.padding(top = 8.dp)
    ) {
        LaunchedEffect(feedback) {
            delay(2200)
            onDismiss()
        }
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(
                stringResource(feedbackLabel(feedback)),
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun feedbackLabel(feedback: DashboardFeedback): Int = when (feedback) {
    DashboardFeedback.HOUSEHOLD_CREATED -> R.string.feedback_household_created
    DashboardFeedback.HOUSEHOLD_JOINED -> R.string.feedback_household_joined
    DashboardFeedback.HOUSEHOLD_LEFT -> R.string.feedback_household_left
    DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER -> R.string.ui_house_leave_blocked_owner
    DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE -> R.string.ui_house_leave_blocked_balance
    DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT -> R.string.ui_house_leave_blocked_pending
    DashboardFeedback.EXPENSE_CREATED -> R.string.feedback_expense_created
    DashboardFeedback.EXPENSE_UPDATED -> R.string.feedback_expense_updated
    DashboardFeedback.EXPENSE_CANCELLED -> R.string.feedback_expense_cancelled
    DashboardFeedback.PAYMENT_REQUESTED -> R.string.feedback_payment_requested
    DashboardFeedback.PAYMENT_CONFIRMED -> R.string.feedback_payment_confirmed
    DashboardFeedback.PAYMENT_REJECTED -> R.string.feedback_payment_rejected
    DashboardFeedback.PAYMENT_CANCELLED -> R.string.feedback_payment_cancelled
    DashboardFeedback.ACTION_FAILED,
    DashboardFeedback.REFRESH_FAILED -> R.string.dashboard_error_general
    DashboardFeedback.RECEIPT_UPLOAD_FAILED -> R.string.feedback_receipt_upload_failed
    DashboardFeedback.RECEIPT_LOAD_FAILED -> R.string.feedback_receipt_load_failed
    DashboardFeedback.PAYMENT_RECEIPT_INVALID_PDF -> R.string.feedback_payment_receipt_invalid_pdf
    DashboardFeedback.PAYMENT_RECEIPT_TOO_LARGE -> R.string.feedback_payment_receipt_too_large
    DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED ->
        R.string.feedback_payment_receipt_upload_failed
    DashboardFeedback.PAYMENT_RECEIPT_LOAD_FAILED -> R.string.feedback_payment_receipt_load_failed
    DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_PENDING ->
        R.string.feedback_payment_receipt_upload_pending
    DashboardFeedback.PAYMENT_RECEIPT_ALREADY_ATTACHED ->
        R.string.feedback_payment_receipt_already_attached
}

private fun String.initials(): String = trim().split(Regex("\\s+")).take(2).mapNotNull {
    it.firstOrNull()?.uppercase()
}.joinToString("")
