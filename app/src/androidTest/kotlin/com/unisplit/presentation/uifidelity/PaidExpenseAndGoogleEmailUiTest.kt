package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.presentation.account.AccountManagementUiState
import com.unisplit.presentation.account.ProfileAccountActions
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.screens.DashboardFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaidExpenseAndGoogleEmailUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun settledExpenseHidesEditButtonOnDetailScreen() {
        val settled = sampleExpense(isSettled = true)
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                ExpenseDetailFidelityScreen(
                    expense = settled,
                    onBack = {},
                    onEdit = {}
                )
            }
        }
        composeRule.onNodeWithTag("expense.detail.edit").assertDoesNotExist()
    }

    @Test
    fun unsettledExpenseShowsClickableEditButtonOnDetailScreen() {
        var editClicks = 0
        val unsettled = sampleExpense(isSettled = false)
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                ExpenseDetailFidelityScreen(
                    expense = unsettled,
                    onBack = {},
                    onEdit = { editClicks += 1 }
                )
            }
        }
        composeRule.onNodeWithTag("expense.detail.edit").assertIsDisplayed().performClick()
        assertEquals(1, editClicks)
    }

    @Test
    fun googleUserCanOpenChangeEmailOtpDialogFromProfile() {
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                ProfileFidelityScreen(
                    displayName = "Ali",
                    email = "ali.google@example.edu",
                    activeLanguage = FidelityLanguage.TR,
                    activeTheme = FidelityThemeMode.LIGHT,
                    onSelectLanguage = {},
                    onSelectTheme = {},
                    onSignOut = {},
                    onNavigateTab = {},
                    accountState = AccountManagementUiState(),
                    accountActions = ProfileAccountActions(),
                    isGoogleOnlyAccount = true,
                    hasGoogleProvider = true
                )
            }
        }
        composeRule.onNodeWithTag("profile.changeEmail.button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("profile.changeEmail.input").assertIsDisplayed()
    }

    @Test
    fun dashboardDisplaysZeroTryWhenCurrentMonthHasNoExpenses() {
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                DashboardFidelityScreen(
                    householdName = "Evim",
                    summary = FidelityDashboardSummaryUi(
                        currentUserDisplayName = "Ali",
                        netBalanceMinor = 0L,
                        totalDebtMinor = 0L,
                        totalReceivableMinor = 0L,
                        monthlyHouseTotalMinor = 0L,
                        myShareMinor = 0L,
                        pendingPaymentsCount = 0,
                        unreadNotificationsCount = 0
                    ),
                    recentExpenses = emptyList(),
                    onOpenHouseholdManage = {},
                    onOpenNotifications = {},
                    onOpenDebtsOwe = {},
                    onOpenDebtsOwed = {},
                    onOpenRecordPayment = {},
                    onOpenPayments = {},
                    onOpenAllExpenses = {},
                    onOpenExpenseDetail = {},
                    onOpenAddExpense = {},
                    onNavigateTab = {}
                )
            }
        }
        composeRule.onNodeWithTag("dashboard-monthly-total-amount")
            .assertIsDisplayed()
            .assertTextEquals("0,00 ₺")
        composeRule.onNodeWithTag("dashboard-my-share-amount")
            .assertIsDisplayed()
            .assertTextEquals("0,00 ₺")
    }

    private fun sampleExpense(isSettled: Boolean) = FidelityExpenseItemUi(
        expenseId = "exp-1",
        title = "Market",
        categoryCode = "groceries",
        categoryLabel = "Market",
        amountMinor = 20_000L,
        payerMemberId = "member-1",
        payerName = "Ali",
        dateLabel = "2026-12-24",
        isCreator = true,
        isCancelled = false,
        shares = emptyList(),
        revisions = emptyList(),
        isSettled = isSettled
    )
}
