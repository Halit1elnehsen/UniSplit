@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions")

package com.unisplit.presentation.uifidelity

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.presentation.uifidelity.components.WarmScreenTransition
import com.unisplit.presentation.uifidelity.components.WarmSkeletonDashboard
import com.unisplit.presentation.uifidelity.components.WarmStateOverlay
import com.unisplit.presentation.uifidelity.components.WarmToastBanner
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
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.model.FidelityToast
import com.unisplit.presentation.uifidelity.model.FidelityToastType
import com.unisplit.presentation.uifidelity.model.UiOverlayState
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
import com.unisplit.presentation.uifidelity.screens.PaymentCorrectionFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ReportsFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI and Light/Dark/RTL PNG screenshot verification suite for T09 UI Fidelity screens.
 * Strictly follows ComposeContentTestRule's single-setContent-per-test contract and saves real
 * PNGs through MediaStore so CI pulls and validates every screenshot cleanly.
 */
@RunWith(AndroidJUnit4::class)
class UiFidelityScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun saveMediaStorePng(fileName: String) {
        require(fileName.matches(Regex("[a-z0-9-]+\\.png")))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/UniSplit Fidelity CI"
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        )
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            check(resolver.update(uri, ready, null, null) == 1)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        } finally {
            bitmap.recycle()
        }
    }

    private fun captureLightAndDark(
        baseName: String,
        includeRtlLight: Boolean = false,
        content: @Composable (isDark: Boolean, isRtl: Boolean) -> Unit
    ) {
        var darkTheme by mutableStateOf(false)
        var isRtl by mutableStateOf(false)
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = darkTheme, isRtl = isRtl) {
                content(darkTheme, isRtl)
            }
        }
        composeRule.waitForIdle()
        saveMediaStorePng("$baseName-light.png")

        composeRule.runOnIdle { darkTheme = true }
        composeRule.waitForIdle()
        saveMediaStorePng("$baseName-dark.png")

        if (includeRtlLight) {
            composeRule.runOnIdle {
                darkTheme = false
                isRtl = true
            }
            composeRule.waitForIdle()
            saveMediaStorePng("$baseName-ar-rtl-light.png")
        }
    }

    @Test
    fun capturesNoHouseholdLightAndDark() {
        captureLightAndDark("house-none") { _, _ ->
            NoHouseholdFidelityScreen("MA", {}, {}, {})
        }
    }

    @Test
    fun capturesCreateHouseholdLightAndDark() {
        captureLightAndDark("house-create") { _, _ ->
            CreateHouseholdFidelityScreen(
                householdName = "House 4B",
                isSubmitting = false,
                onHouseholdNameChanged = {},
                onBack = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesJoinHouseholdLightAndDark() {
        captureLightAndDark("house-join") { _, _ ->
            JoinHouseholdFidelityScreen(
                invitationToken = "a".repeat(16),
                isSubmitting = false,
                onTokenChanged = {},
                onBack = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesHouseholdManageLightAndDark() {
        val household = FidelityHouseholdUi(
            householdId = "h1",
            name = "House 1",
            currentMemberId = "m1",
            isCurrentUserOwner = true,
            createdDateLabel = "2026-12-01",
            activeInviteCode = null,
            members = sampleMembers()
        )
        captureLightAndDark("house-manage") { _, _ ->
            HouseholdManageFidelityScreen(household, false, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun capturesDashboardLightDarkRtlAndTriggersAddExpenseCallback() {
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
        captureLightAndDark("dashboard", includeRtlLight = true) { _, _ ->
            DashboardFidelityScreen(
                householdName = "House 1",
                summary = summary,
                recentExpenses = listOf(sampleExpense()),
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
    fun capturesExpensesListLightAndDark() {
        captureLightAndDark("expenses-list") { _, _ ->
            ExpensesListFidelityScreen(
                periodLabel = "2026-12",
                categories = sampleCategories(),
                selectedCategoryCode = "all",
                expenses = listOf(sampleExpense()),
                onSelectCategory = {},
                onOpenExpenseDetail = {},
                onOpenAddExpense = {},
                onNavigateTab = {}
            )
        }
    }

    @Test
    fun capturesExpenseFormLightDarkAndRtl() {
        captureLightAndDark("expense-form", includeRtlLight = true) { _, _ ->
            ExpenseFormFidelityScreen(
                form = ExpenseFormUiState(
                    title = "Groceries",
                    amountInput = "120,00",
                    dateIso = "2026-12-16",
                    payerMemberId = "m1",
                    categoryId = "c1",
                    selectedParticipantIds = setOf("m1", "m2")
                ),
                categories = sampleCategories(),
                members = sampleMembers(),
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
    }

    @Test
    fun capturesExpenseDetailLightAndDark() {
        captureLightAndDark("expense-detail") { _, _ ->
            ExpenseDetailFidelityScreen(sampleExpense(), {}, {})
        }
    }

    @Test
    fun capturesDebtsListLightDarkAndRtl() {
        captureLightAndDark("debts-list", includeRtlLight = true) { _, _ ->
            DebtsListFidelityScreen(true, listOf(sampleDebt()), {}, {}, {})
        }
    }

    @Test
    fun capturesDebtDetailLightAndDark() {
        captureLightAndDark("debt-detail") { _, _ ->
            DebtDetailFidelityScreen(sampleDebt(), {}, {})
        }
    }

    @Test
    fun capturesPaymentsListLightAndDark() {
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
        captureLightAndDark("payments-list") { _, _ ->
            PaymentsListFidelityScreen(listOf(settlement), false, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun capturesPaymentFormLightAndDark() {
        captureLightAndDark("payment-form") { _, _ ->
            PaymentFormFidelityScreen(
                creditors = listOf(sampleDebt()),
                selectedCreditorId = "m2",
                isFullPayment = true,
                amountInput = "350,00",
                note = "",
                isSubmitting = false,
                onBack = {},
                onSelectCreditor = {},
                onModeChanged = {},
                onAmountChanged = {},
                onNoteChanged = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesPaymentCorrectionLightAndDark() {
        val correction = FidelityCorrectionUi(
            settlementId = "s2",
            payerName = "Member A",
            receiverName = "Member B",
            originalAmountMinor = 35000L,
            dateLabel = "2026-12-16",
            reason = "Duplicate record",
            receiverApproved = true,
            debtorApproved = false,
            canSubmit = false
        )
        captureLightAndDark("payment-correction") { _, _ ->
            PaymentCorrectionFidelityScreen(correction, false, {}, {}, {})
        }
    }

    @Test
    fun capturesReportsLightAndDark() {
        captureLightAndDark("reports") { _, _ ->
            ReportsFidelityScreen(emptyList(), null, {}, {})
        }
    }

    @Test
    fun capturesNotificationsLightAndDark() {
        captureLightAndDark("notifications") { _, _ ->
            NotificationsFidelityScreen(emptyList(), {}, null, {})
        }
    }

    @Test
    fun capturesProfileLightDarkAndRtl() {
        captureLightAndDark("profile", includeRtlLight = true) { isDark, isRtl ->
            ProfileFidelityScreen(
                displayName = "Member A",
                email = "member@example.test",
                activeLanguage = if (isRtl) FidelityLanguage.AR else FidelityLanguage.TR,
                activeTheme = if (isDark) FidelityThemeMode.DARK else FidelityThemeMode.LIGHT,
                onSelectLanguage = {},
                onSelectTheme = {},
                onSignOut = {},
                onNavigateTab = {}
            )
        }
    }

    @Test
    fun capturesSkeletonShimmerWithControlledClockInLightAndDark() {
        composeRule.mainClock.autoAdvance = false
        var darkTheme by mutableStateOf(false)
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = darkTheme) {
                WarmSkeletonDashboard()
            }
        }
        composeRule.mainClock.advanceTimeBy(350L)
        saveMediaStorePng("skeleton-light.png")

        darkTheme = true
        composeRule.mainClock.advanceTimeBy(350L)
        saveMediaStorePng("skeleton-dark.png")
    }

    @Test
    fun verifiesToastOverlayAndScreenTransitionAnimations() {
        var toast by mutableStateOf<FidelityToast?>(
            FidelityToast(1L, "Saved successfully", FidelityToastType.SUCCESS)
        )
        var activeRoute by mutableStateOf(FidelityRoute.REPORTS)
        var retryClicked = false

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    WarmScreenTransition(targetRoute = activeRoute) { route ->
                        if (route == FidelityRoute.REPORTS) {
                            WarmStateOverlay(
                                state = UiOverlayState.OFFLINE,
                                onPrimaryAction = { retryClicked = true }
                            )
                        } else {
                            NotificationsFidelityScreen(emptyList(), {}, null, {})
                        }
                    }
                    WarmToastBanner(
                        toast = toast,
                        onDismiss = { toast = null },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }

        composeRule.onNodeWithText("Saved successfully").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        assertTrue(retryClicked)

        composeRule.runOnIdle { activeRoute = FidelityRoute.NOTIFICATIONS }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Notifications").assertIsDisplayed()
    }

    private fun sampleMembers() = listOf(
        FidelityMemberItem("m1", "Member A", true),
        FidelityMemberItem("m2", "Member B", false)
    )

    private fun sampleCategories() = listOf(
        FidelityCategoryUi("c1", "market", "Market"),
        FidelityCategoryUi("c2", "bills", "Bills"),
        FidelityCategoryUi("c3", "rent", "Rent")
    )

    private fun sampleDebt() = FidelityDebtPairUi(
        otherMemberId = "m2",
        otherName = "Member B",
        iOwe = true,
        totalAmountMinor = 45000L,
        rolloverMinor = 0L,
        pendingReservedMinor = 10000L,
        payableMinor = 35000L,
        note = "Net balance"
    )

    private fun sampleExpense() = FidelityExpenseItemUi(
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
}
