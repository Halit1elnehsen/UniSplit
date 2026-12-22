@file:Suppress("MaxLineLength")

package com.unisplit.presentation.expense

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.screens.ExpenseFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormUiState
import com.unisplit.presentation.uifidelity.screens.ExpensesListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaidExpensesFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ExpenseT13UiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun expensesListShowsPaidExpensesButton() {
        var openedPaid = false
        compose.setContent {
            UniSplitFidelityTheme(darkTheme = false) {
                ExpensesListFidelityScreen(
                    periodLabel = "2026-12",
                    categories = listOf(FidelityCategoryUi("c1", "groceries", "Market")),
                    selectedCategoryCode = "all",
                    expenses = emptyList(),
                    onSelectCategory = {},
                    onOpenExpenseDetail = {},
                    onOpenAddExpense = {},
                    onNavigateTab = {},
                    paidCount = 2,
                    onOpenPaidExpenses = { openedPaid = true }
                )
            }
        }
        compose.onNodeWithTag("expenses.paid.button").assertIsDisplayed().performClick()
        assertTrue(openedPaid)
    }

    @Test
    fun paidExpensesScreenDisplaysSettledExpense() {
        compose.setContent {
            UniSplitFidelityTheme(darkTheme = false) {
                PaidExpensesFidelityScreen(
                    expenses = listOf(
                        FidelityExpenseItemUi(
                            expenseId = "e-paid-1",
                            title = "Elektrik Faturası",
                            categoryCode = "utilities",
                            categoryLabel = "Faturalar",
                            amountMinor = 45_000L,
                            payerMemberId = "m1",
                            payerName = "Ali",
                            dateLabel = "2026-12-01",
                            isCreator = true,
                            isCancelled = false,
                            shares = emptyList(),
                            revisions = emptyList(),
                            isSettled = true,
                            settledAt = "2026-12-05T10:00:00Z"
                        )
                    ),
                    onOpenExpenseDetail = {},
                    onBack = {}
                )
            }
        }
        compose.onNodeWithTag("paid.expenses.screen").assertIsDisplayed()
    }

    @Test
    fun expenseFormShowsClickableDateAndGalleryCameraReceiptActions() {
        var galleryClicked = false
        var cameraClicked = false
        compose.setContent {
            UniSplitFidelityTheme(darkTheme = false) {
                ExpenseFormFidelityScreen(
                    form = ExpenseFormUiState(
                        dateIso = "2026-12-22",
                        payerMemberId = "m1",
                        categoryId = "c1",
                        selectedParticipantIds = setOf("m1")
                    ),
                    categories = listOf(FidelityCategoryUi("c1", "groceries", "Market")),
                    members = listOf(FidelityMemberItem("m1", "Ali", true)),
                    onBack = {},
                    onTitleChanged = {},
                    onAmountChanged = {},
                    onPayerChanged = {},
                    onCategoryChanged = {},
                    onSplitModeChanged = {},
                    onParticipantToggled = {},
                    onCustomAmountChanged = { _, _ -> },
                    onEditReasonChanged = {},
                    onSave = {},
                    onDateChanged = {},
                    onPickFromGallery = { galleryClicked = true },
                    onCaptureFromCamera = { cameraClicked = true },
                    onClearReceipt = {}
                )
            }
        }
        compose.onNodeWithTag("expense.form.date").assertIsDisplayed()
        compose.onNodeWithTag("expense.receipt.gallery").assertIsDisplayed().performClick()
        compose.onNodeWithTag("expense.receipt.camera").assertIsDisplayed().performClick()
        assertTrue(galleryClicked)
        assertTrue(cameraClicked)
    }
}
