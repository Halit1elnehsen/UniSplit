package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.R
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HouseholdSelectionRecreationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun sameHouseholdRecreationPreservesExpenseDetailAndRealHouseholdChangeResetsIt() {
        val restorationTester = StateRestorationTester(composeRule)
        val houseOne = sampleHouseholdState(
            householdId = "house-1",
            expenseId = "exp-h1",
            expenseTitle = "Ev1 Market"
        )
        val houseTwo = sampleHouseholdState(
            householdId = "house-2",
            expenseId = "exp-h2",
            expenseTitle = "Ev2 Fatura"
        )
        var uiState by mutableStateOf(houseOne)

        restorationTester.setContent {
            FidelityApplication(
                state = uiState,
                actions = emptyActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        // Navigate to expense detail inside house-1.
        composeRule.onNodeWithText("Ev1 Market").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_exp_detail_title)
        ).assertIsDisplayed()

        // Simulate Activity recreation while still in house-1 -> detail screen & selection MUST persist.
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_exp_detail_title)
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Ev1 Market").assertIsDisplayed()

        // Simulate transient loading during process-death restore into the SAME household -> MUST persist.
        composeRule.runOnUiThread {
            uiState = DashboardUiState(userId = "user-1", isLoading = true)
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            uiState = houseOne
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_exp_detail_title)
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Ev1 Market").assertIsDisplayed()

        // Simulate real leave (household = null, isLoading = false) then joining house-2 -> resets selection.
        composeRule.runOnUiThread {
            uiState = DashboardUiState(userId = "user-1", isLoading = false, household = null)
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            uiState = houseTwo
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ev2 Fatura").assertIsDisplayed()
    }

    private fun sampleHouseholdState(
        householdId: String,
        expenseId: String,
        expenseTitle: String
    ): DashboardUiState {
        val memberA = HouseholdMember("m-1", "Yönetici", "owner")
        val memberB = HouseholdMember("m-2", "Üye", "member")
        return DashboardUiState(
            userId = "user-1",
            userEmail = "student@example.invalid",
            household = HouseholdSnapshot(
                householdId = householdId,
                currentMemberId = memberA.memberId,
                name = "Ev $householdId",
                members = listOf(memberA, memberB)
            ),
            categories = listOf(ExpenseCategory("cat-1", "groceries", "Market")),
            expenses = listOf(
                ExpenseSummary(
                    expenseId = expenseId,
                    createdByMemberId = memberA.memberId,
                    createdAt = "2026-12-23T10:00:00Z",
                    revisionCount = 1,
                    currentRevision = ExpenseRevision(
                        revisionId = "rev-$expenseId",
                        version = 1,
                        payerMemberId = memberA.memberId,
                        amount = MinorAmount(12_000L),
                        categoryId = "cat-1",
                        expenseDateIso = "2026-12-23",
                        description = expenseTitle,
                        reason = "",
                        changedByMemberId = memberA.memberId,
                        status = "active",
                        createdAt = "2026-12-23T10:00:00Z",
                        splits = emptyList()
                    )
                )
            )
        )
    }

    private fun emptyActions(): DashboardActions = DashboardActions(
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
        onCancelPayment = {}
    )
}
