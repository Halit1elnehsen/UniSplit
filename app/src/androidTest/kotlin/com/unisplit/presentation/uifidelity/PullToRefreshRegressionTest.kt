package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.unisplit.R
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardLoadError
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PullToRefreshRegressionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pullToRefreshAvailableOnDashboardExpensesDebtsPaymentsAndPreservesContent() {
        var refreshCount = 0
        var uiState by mutableStateOf(sampleState())
        composeRule.setContent {
            FidelityApplication(
                state = uiState,
                actions = dashboardActions(onPullToRefresh = { refreshCount += 1 }),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        // 1. Dashboard has pull-to-refresh and swipeDown invokes onPullToRefresh.
        composeRule.onNodeWithTag("fidelity-pull-to-refresh").assertIsDisplayed()
        composeRule.onNodeWithTag("fidelity-pull-to-refresh").performTouchInput {
            swipeDown(startY = top + 40f, endY = bottom - 40f)
        }
        composeRule.waitForIdle()
        assertTrue(refreshCount >= 1)

        // While refreshing, existing dashboard data stays visible (no full-screen skeleton wipe).
        composeRule.runOnUiThread { uiState = uiState.copy(isRefreshing = true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()

        // When manual refresh fails, existing data stays visible and error toast is displayed.
        composeRule.runOnUiThread {
            uiState = uiState.copy(
                isRefreshing = false,
                actionError = DashboardLoadError.NETWORK,
                feedback = DashboardFeedback.REFRESH_FAILED
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.dashboard_error_network)).assertIsDisplayed()
        composeRule.runOnUiThread {
            uiState = uiState.copy(actionError = null, feedback = null)
        }
        composeRule.waitForIdle()

        // 2. Expenses tab has pull-to-refresh.
        composeRule.onNodeWithText(str(R.string.ui_nav_expenses)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fidelity-pull-to-refresh").assertIsDisplayed()

        // 3. Debts tab has pull-to-refresh.
        composeRule.onNodeWithText(str(R.string.ui_nav_debts)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fidelity-pull-to-refresh").assertIsDisplayed()

        // 4. Payments screen has pull-to-refresh.
        composeRule.onNodeWithText(str(R.string.ui_nav_home)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.ui_dash_pending_payments)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fidelity-pull-to-refresh").assertIsDisplayed()
    }

    private fun str(resId: Int): String = composeRule.activity.getString(resId)

    private fun sampleState(): DashboardUiState = DashboardUiState(
        userId = "user-1",
        userEmail = "student@example.invalid",
        household = HouseholdSnapshot(
            householdId = "house-1",
            currentMemberId = "member-1",
            name = "Test House",
            members = listOf(
                HouseholdMember("member-1", "Ali", "owner"),
                HouseholdMember("member-2", "Veli", "member")
            )
        ),
        balance = HouseholdBalance(
            householdId = "house-1",
            pairs = listOf(BalancePair("member-1", "member-2", MinorAmount(12_000))),
            members = listOf(
                MemberBalance("member-1", -12_000),
                MemberBalance("member-2", 12_000)
            )
        )
    )

    private fun dashboardActions(onPullToRefresh: () -> Unit) = DashboardActions(
        onNavigate = {},
        onRefresh = {},
        onFeedbackShown = {},
        onHouseholdNameChanged = {},
        onInvitationTokenChanged = {},
        onCreateHousehold = {},
        onJoinHousehold = {},
        onExpenseAmountChanged = {},
        onExpenseDescriptionChanged = {},
        onExpenseCategoryChanged = {},
        onExpensePayerChanged = {},
        onExpenseModeChanged = {},
        onParticipantToggled = {},
        onCustomAmountChanged = { _, _ -> },
        onCreateExpense = {},
        onPreparePayment = {},
        onPaymentAmountChanged = {},
        onPaymentReasonChanged = {},
        onRequestPayment = {},
        onConfirmPayment = {},
        onRejectPayment = {},
        onCancelPayment = {},
        onPullToRefresh = onPullToRefresh
    )
}
