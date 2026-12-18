@file:Suppress("MagicNumber")

package com.unisplit.presentation.uifidelity

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.unisplit.presentation.uifidelity.components.WarmSkeletonDashboard
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityCorrectionUi
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseRevisionUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseShareUi
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.screens.DashboardFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormUiState
import com.unisplit.presentation.uifidelity.screens.ExpensesListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.HouseholdManageFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NoHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NotificationsFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentCorrectionFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ReportsFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Compose UI and Light/Dark PNG screenshot verification suite for T09 UI Fidelity screens.
 * Uses synthetic test-only fixtures strictly inside androidTest (never shipped in app code).
 */
class UiFidelityScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun saveScreenshot(name: String) {
        val dir =
            File(
                composeRule.activity.getExternalFilesDir(null) ?: composeRule.activity.cacheDir,
                "ui_fidelity_screenshots"
            )
        if (!dir.exists()) dir.mkdirs()
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val out = File(dir, "$name.png")
        out.outputStream().use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(out.exists() && out.length() > 0L)
    }

    private fun renderBothThemes(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, content = content)
        }
        composeRule.waitForIdle()
        saveScreenshot("${name}_light")

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = true, content = content)
        }
        composeRule.waitForIdle()
        saveScreenshot("${name}_dark")
    }

    @Test
    fun rendersDashboardAndNavigationCallbacksInLightAndDark() {
        var addExpenseClicked = false
        val summary = FidelityDashboardSummaryUi(
            currentUserDisplayName = "Member A",
            netBalanceMinor = 125000L,
            totalDebtMinor = 45000L,
            totalReceivableMinor = 170000L,
            monthlyHouseTotalMinor = 420000L,
            myShareMinor = 140000L,
            pendingPaymentsCount = 1,
            unreadNotificationsCount = 2
        )
        val recent = listOf(
            FidelityExpenseItemUi(
                expenseId = "exp-1",
                title = "Groceries",
                categoryCode = "market",
                categoryLabel = "Market",
                amountMinor = 120000L,
                payerMemberId = "m1",
                payerName = "Member A",
                dateLabel = "2026-12-16",
                isCreator = true,
                isCancelled = false,
                shares = listOf(FidelityExpenseShareUi("m1", "Member A", 60000L)),
                revisions = listOf(FidelityExpenseRevisionUi("Created", "Member A", "2026-12-16"))
            )
        )
        renderBothThemes("dashboard") {
            DashboardFidelityScreen(
                householdName = "House 1",
                summary = summary,
                recentExpenses = recent,
                onOpenHouseholdManage = {},
                onOpenNotifications = {},
                onOpenDebtsOwe = {},
                onOpenDebtsOwed = {},
                onOpenRecordPayment = {},
                onOpenPayments = {},
                onOpenAllExpenses = {},
                onOpenExpenseDetail = {},
                onOpenAddExpense = { addExpenseClicked = true },
                onNavigateTab = {}
            )
        }
        composeRule.onNodeWithText("House 1").assertIsDisplayed()
        composeRule.onNodeWithText("Add Expense").performClick()
        assertTrue(addExpenseClicked)
    }

    @Test
    fun rendersHouseholdExpensesDebtsPaymentsReportsNotificationsAndProfile() {
        val members = listOf(
            FidelityMemberItem("m1", "Member A", true),
            FidelityMemberItem("m2", "Member B", false)
        )
        val household = FidelityHouseholdUi(
            householdId = "h1",
            name = "House 1",
            currentMemberId = "m1",
            isCurrentUserOwner = true,
            createdDateLabel = "2026-12-01",
            activeInviteCode = null,
            members = members
        )
        val categories = listOf(
            FidelityCategoryUi("c1", "market", "Market"),
            FidelityCategoryUi("c2", "bills", "Bills"),
            FidelityCategoryUi("c3", "rent", "Rent")
        )
        val debt = FidelityDebtPairUi(
            otherMemberId = "m2",
            otherName = "Member B",
            iOwe = true,
            totalAmountMinor = 45000L,
            rolloverMinor = 0L,
            pendingReservedMinor = 10000L,
            payableMinor = 35000L,
            note = "Net balance"
        )
        val settlement = FidelitySettlementUi(
            settlementId = "s1",
            payerMemberId = "m1",
            payerName = "Member A",
            receiverMemberId = "m2",
            receiverName = "Member B",
            amountMinor = 10000L,
            dateLabel = "2026-12-16",
            status = FidelitySettlementStatus.PENDING,
            reason = "Partial payment",
            isCurrentUserReceiver = false,
            isCurrentUserPayer = true
        )
        val expense = FidelityExpenseItemUi(
            expenseId = "exp-1",
            title = "Groceries",
            categoryCode = "market",
            categoryLabel = "Market",
            amountMinor = 120000L,
            payerMemberId = "m1",
            payerName = "Member A",
            dateLabel = "2026-12-16",
            isCreator = true,
            isCancelled = false,
            shares = listOf(
                FidelityExpenseShareUi("m1", "Member A", 60000L),
                FidelityExpenseShareUi("m2", "Member B", 60000L)
            ),
            revisions = listOf(FidelityExpenseRevisionUi("Created", "Member A", "2026-12-16"))
        )

        renderBothThemes("house_none") {
            NoHouseholdFidelityScreen("MA", {}, {}, {})
        }
        renderBothThemes("house_manage") {
            HouseholdManageFidelityScreen(household, false, {}, {}, {}, {}, {}, {})
        }
        renderBothThemes("expenses_list") {
            ExpensesListFidelityScreen("2026-12", categories, "all", listOf(expense), {
            }, {}, {}, {})
        }
        renderBothThemes("expense_form") {
            ExpenseFormFidelityScreen(
                form = ExpenseFormUiState(
                    title = "Groceries",
                    amountInput = "120,00",
                    dateIso = "2026-12-16",
                    payerMemberId = "m1",
                    categoryId = "c1",
                    selectedParticipantIds = setOf("m1", "m2")
                ),
                categories = categories,
                members = members,
                onBack = {},
                onTitleChanged = {},
                onAmountChanged = {},
                onPayerChanged = {},
                onCategoryChanged = {},
                onSplitModeChanged = {},
                onParticipantToggled = {},
                onCustomAmountChanged = { _, _ -> },
                onEditReasonChanged = {},
                onSave = {}
            )
        }
        renderBothThemes("expense_detail") {
            ExpenseDetailFidelityScreen(expense, {}, {})
        }
        renderBothThemes("debts_list") {
            DebtsListFidelityScreen(true, listOf(debt), {}, {}, {})
        }
        renderBothThemes("debt_detail") {
            DebtDetailFidelityScreen(debt, {}, {})
        }
        renderBothThemes("payments_list") {
            PaymentsListFidelityScreen(listOf(settlement), false, {}, {}, {}, {}, {}, {})
        }
        renderBothThemes("payment_form") {
            PaymentFormFidelityScreen(listOf(debt), "m2", true, "350,00", "", false, {
            }, {}, {}, {}, {}, {})
        }
        renderBothThemes("payment_correction") {
            PaymentCorrectionFidelityScreen(
                correction = FidelityCorrectionUi(
                    settlementId = "s2",
                    payerName = "Member A",
                    receiverName = "Member B",
                    originalAmountMinor = 35000L,
                    dateLabel = "2026-12-16",
                    reason = "Duplicate record",
                    receiverApproved = true,
                    debtorApproved = false,
                    canSubmit = false
                ),
                isSubmitting = false,
                onBack = {},
                onReasonChanged = {},
                onApproveReversal = {}
            )
        }
        renderBothThemes("reports") {
            ReportsFidelityScreen(emptyList(), null, {}, {})
        }
        renderBothThemes("notifications") {
            NotificationsFidelityScreen(emptyList(), {}, null, {})
        }
        renderBothThemes("profile") {
            ProfileFidelityScreen(
                displayName = "Member A",
                email = "member@example.test",
                activeLanguage = FidelityLanguage.TR,
                activeTheme = FidelityThemeMode.LIGHT,
                onSelectLanguage = {},
                onSelectTheme = {},
                onSignOut = {},
                onNavigateTab = {}
            )
        }
        renderBothThemes("skeleton") {
            WarmSkeletonDashboard()
        }
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = true) {
                ProfileFidelityScreen(
                    displayName = "Member A",
                    email = "member@example.test",
                    activeLanguage = FidelityLanguage.AR,
                    activeTheme = FidelityThemeMode.LIGHT,
                    onSelectLanguage = {},
                    onSelectTheme = {},
                    onSignOut = {},
                    onNavigateTab = {}
                )
            }
        }
        composeRule.waitForIdle()
        saveScreenshot("profile_ar_rtl_light")
    }
}
