@file:Suppress(
    "FunctionNaming",
    "MagicNumber",
    "MaxLineLength",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.components.UniSplitIcons
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelityMoneyFormatter
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.screens.DashboardFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormUiState
import com.unisplit.presentation.uifidelity.screens.HouseholdManageFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class UiMotionRegressionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dashboardAmountsAnimateToExactTargetAndKeepNullAsDash() {
        composeRule.mainClock.autoAdvance = false
        val summary = FidelityDashboardSummaryUi(
            currentUserDisplayName = "Member A",
            netBalanceMinor = 125_000L,
            totalDebtMinor = 45_000L,
            totalReceivableMinor = 170_000L,
            monthlyHouseTotalMinor = null,
            myShareMinor = null,
            pendingPaymentsCount = 0,
            unreadNotificationsCount = null
        )
        composeRule.setContent {
            WithMotionLocale("en") {
                UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                    DashboardFidelityScreen(
                        householdName = "House 1",
                        summary = summary,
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
        }
        composeRule.mainClock.advanceTimeBy(16L)
        val startNet = nodeText("dashboard-net-balance-amount")
        composeRule.onNodeWithTag("dashboard-monthly-total-amount").assertTextEquals("—")
        composeRule.onNodeWithTag("dashboard-my-share-amount").assertTextEquals("—")

        composeRule.mainClock.advanceTimeBy(200L)
        val midNet = nodeText("dashboard-net-balance-amount")

        composeRule.mainClock.advanceTimeBy(500L)
        val finalNet = nodeText("dashboard-net-balance-amount")
        val expectedNet = FidelityMoneyFormatter.formatSignedTry(125_000L)
        assertEquals(expectedNet, finalNet)
        assertNotEquals("Expected animated mid value distinct from start", startNet, midNet)
        assertNotEquals("Expected animated mid value distinct from final", expectedNet, midNet)
        composeRule.onNodeWithTag("dashboard-total-debt-amount", useUnmergedTree = true)
            .assertTextEquals(FidelityMoneyFormatter.formatTry(45_000L))
        composeRule.onNodeWithTag("dashboard-total-receivable-amount", useUnmergedTree = true)
            .assertTextEquals(FidelityMoneyFormatter.formatTry(170_000L))
        composeRule.onNodeWithTag("dashboard-monthly-total-amount").assertTextEquals("—")
        composeRule.onNodeWithTag("dashboard-my-share-amount").assertTextEquals("—")
    }

    @Test
    fun springButtonShiftsArrowForwardInLtr() {
        verifyArrowShiftOnPress(isRtl = false)
    }

    @Test
    fun springButtonShiftsArrowForwardInRtl() {
        verifyArrowShiftOnPress(isRtl = true)
    }

    @Test
    fun transferOwnershipWarmConfirmDialogWorksInDarkArabicRtl() {
        var transferredTo: String? = null
        val household = FidelityHouseholdUi(
            householdId = "h1",
            name = "المنزل ١",
            currentMemberId = "m1",
            isCurrentUserOwner = true,
            createdDateLabel = "",
            activeInviteCode = null,
            members = listOf(
                FidelityMemberItem("m1", "العضو أ", true),
                FidelityMemberItem("m2", "العضو ب", false)
            )
        )
        composeRule.setContent {
            WithMotionLocale("ar") {
                UniSplitFidelityTheme(darkTheme = true, isRtl = true) {
                    HouseholdManageFidelityScreen(
                        household = household,
                        isSubmitting = false,
                        onBack = {},
                        onCreateInvitation = {},
                        onCopyInvitation = {},
                        onShareInvitation = {},
                        onTransferOwnership = { transferredTo = it },
                        onLeaveHousehold = {},
                        canLeaveHousehold = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("نقل الإدارة").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("warm-confirm-dismiss").performClick()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertDoesNotExist()
        assertEquals(null, transferredTo)

        composeRule.onNodeWithText("نقل الإدارة").performClick()
        composeRule.onNodeWithTag("warm-confirm-accept").performClick()
        assertEquals("m2", transferredTo)
    }

    @Test
    fun signOutWarmConfirmDialogWorksInTurkishLightTheme() {
        var signedOut = false
        composeRule.setContent {
            WithMotionLocale("tr") {
                UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                    ProfileFidelityScreen(
                        displayName = "Üye A",
                        email = "uye@example.invalid",
                        activeLanguage = FidelityLanguage.TR,
                        activeTheme = FidelityThemeMode.LIGHT,
                        onSelectLanguage = {},
                        onSelectTheme = {},
                        onSignOut = { signedOut = true },
                        onNavigateTab = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("Hesaptan Çıkış Yap"))
        composeRule.onNodeWithText("Hesaptan Çıkış Yap").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("warm-confirm-accept").performClick()
        assertTrue(signedOut)
    }

    @Test
    fun expenseCancelWarmConfirmDialogWorksInLightTurkish() {
        verifyExpenseCancelConfirmDialog(
            languageTag = "tr",
            darkTheme = false,
            cancelLabel = "Gideri İptal Et"
        )
    }

    @Test
    fun expenseCancelWarmConfirmDialogWorksInDarkArabicRtl() {
        verifyExpenseCancelConfirmDialog(
            languageTag = "ar",
            darkTheme = true,
            cancelLabel = "إلغاء المصروف"
        )
    }

    private fun verifyExpenseCancelConfirmDialog(
        languageTag: String,
        darkTheme: Boolean,
        cancelLabel: String
    ) {
        var cancelled = false
        val isRtl = languageTag == "ar"
        composeRule.setContent {
            WithMotionLocale(languageTag) {
                UniSplitFidelityTheme(darkTheme = darkTheme, isRtl = isRtl) {
                    ExpenseFormFidelityScreen(
                        form = ExpenseFormUiState(
                            title = if (isRtl) "مشتريات" else "Market",
                            amountInput = "120.00",
                            dateIso = "2026-12-19",
                            payerMemberId = "m1",
                            categoryId = "c1",
                            selectedParticipantIds = setOf("m1", "m2"),
                            isEditing = true
                        ),
                        categories = listOf(FidelityCategoryUi("c1", "market", "Market")),
                        members = listOf(
                            FidelityMemberItem("m1", "A", true),
                            FidelityMemberItem("m2", "B", false)
                        ),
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
                        onCancelExpense = { cancelled = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodes(hasScrollAction()).onFirst()
            .performScrollToNode(hasText(cancelLabel))
        composeRule.onNodeWithText(cancelLabel).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("warm-confirm-dismiss").performClick()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertDoesNotExist()
        assertEquals(false, cancelled)

        composeRule.onNodeWithText(cancelLabel).performClick()
        composeRule.onNodeWithTag("warm-confirm-accept").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun bottomToastStaysAboveBottomNavBar() {
        val state = DashboardUiState(
            userId = "u1",
            userEmail = "a@example.invalid",
            household = HouseholdSnapshot(
                householdId = "h1",
                currentMemberId = "m1",
                name = "Ev 1",
                members = listOf(HouseholdMember("m1", "Üye A", "owner"))
            ),
            feedback = DashboardFeedback.EXPENSE_CREATED
        )
        composeRule.setContent {
            FidelityApplication(
                state = state,
                actions = emptyActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()
        val toastBounds = composeRule.onNodeWithTag("fidelity-toast").getBoundsInRoot()
        val navBounds = composeRule.onNodeWithTag("fidelity-bottom-nav").getBoundsInRoot()
        assertTrue(
            "Expected bottom toast (${toastBounds.bottom}) above bottom nav (${navBounds.top})",
            toastBounds.bottom <= navBounds.top
        )
    }

    private fun verifyArrowShiftOnPress(isRtl: Boolean) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            WithMotionLocale(if (isRtl) "ar" else "en") {
                UniSplitFidelityTheme(darkTheme = false, isRtl = isRtl) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        WarmPrimaryButton(
                            text = "Continue",
                            trailingIcon = UniSplitIcons.ArrowRight,
                            onClick = {}
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(16L)
        val idleArrowBounds = composeRule.onNodeWithTag(
            "warm-button-trailing-arrow",
            useUnmergedTree = true
        ).getBoundsInRoot()

        composeRule.onNodeWithText("Continue").performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(260L)
        val pressedArrowBounds = composeRule.onNodeWithTag(
            "warm-button-trailing-arrow",
            useUnmergedTree = true
        ).getBoundsInRoot()

        if (isRtl) {
            assertTrue(
                "Expected RTL arrow shift left (${pressedArrowBounds.left} < ${idleArrowBounds.left})",
                pressedArrowBounds.left < idleArrowBounds.left
            )
        } else {
            assertTrue(
                "Expected LTR arrow shift right (${pressedArrowBounds.left} > ${idleArrowBounds.left})",
                pressedArrowBounds.left > idleArrowBounds.left
            )
        }
        composeRule.onNodeWithText("Continue").performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(260L)
    }

    private fun nodeText(tag: String): String = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        .config[SemanticsProperties.Text].joinToString("") { it.text }

    @Composable
    private fun WithMotionLocale(languageTag: String, content: @Composable () -> Unit) {
        val locale = Locale.forLanguageTag(languageTag)
        val configuration = Configuration(LocalConfiguration.current).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        val localizedContext = LocalContext.current.createConfigurationContext(configuration)
        val direction = if (languageTag == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides configuration,
            LocalLayoutDirection provides direction,
            content = content
        )
    }

    private fun emptyActions() = DashboardActions(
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
