package com.unisplit.presentation.uifidelity

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.unisplit.R
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardLoadError
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FidelityApplicationReviewRegressionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun successfulExpenseCreationNavigatesToExpenseList() {
        val state = mutableStateOf(householdState())
        composeRule.setContent {
            FidelityApplication(
                state = state.value,
                actions = dashboardActions(
                    onCreateExpense = {
                        state.value = state.value.copy(
                            route = com.unisplit.presentation.dashboard.DashboardRoute.EXPENSES,
                            feedback = DashboardFeedback.EXPENSE_CREATED
                        )
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_dash_quick_expense)
        ).performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_exp_save)
        ).performScrollTo().performClick()

        composeRule.onNodeWithText("2026-12").assertIsDisplayed()
    }

    @Test
    fun successfulPaymentRequestNavigatesToPaymentList() {
        val state = mutableStateOf(householdState(withDebt = true))
        composeRule.setContent {
            FidelityApplication(
                state = state.value,
                actions = dashboardActions(
                    onPreparePayment = { memberId ->
                        state.value = state.value.copy(
                            selectedCreditorMemberId = memberId,
                            paymentAmount = "50.00",
                            availablePaymentMinor = 5_000L
                        )
                    },
                    onRequestPayment = {
                        state.value = state.value.copy(
                            route = com.unisplit.presentation.dashboard.DashboardRoute.PAYMENTS,
                            feedback = DashboardFeedback.PAYMENT_REQUESTED
                        )
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_dash_record_payment)
        ).performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_pay_send_approval)
        ).performScrollTo().performClick()

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_pay_title)
        ).assertIsDisplayed()
    }

    @Test
    fun invalidHouseholdNameKeepsCreateFormAndShowsAuthorizationError() {
        val state = mutableStateOf(DashboardUiState(userId = "test-user"))
        composeRule.setContent {
            FidelityApplication(
                state = state.value,
                actions = dashboardActions(
                    onHouseholdNameChanged = { name ->
                        state.value = state.value.copy(householdName = name)
                    },
                    onCreateHousehold = {
                        state.value = state.value.copy(
                            actionError = DashboardLoadError.FORBIDDEN,
                            feedback = DashboardFeedback.ACTION_FAILED
                        )
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_create_cta)
        ).performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_name_placeholder)
        ).performTextInput("Flat 4")
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_create_submit)
        ).performClick()

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_create_title)
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.dashboard_error_forbidden)
        ).assertIsDisplayed()
    }

    @Test
    fun invalidInvitationKeepsJoinFormAndShowsNetworkError() {
        val state = mutableStateOf(DashboardUiState(userId = "test-user"))
        composeRule.setContent {
            FidelityApplication(
                state = state.value,
                actions = dashboardActions(
                    onInvitationTokenChanged = { token ->
                        state.value = state.value.copy(invitationToken = token)
                    },
                    onJoinHousehold = {
                        state.value = state.value.copy(
                            actionError = DashboardLoadError.NETWORK,
                            feedback = DashboardFeedback.ACTION_FAILED
                        )
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_join_cta)
        ).performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_join_placeholder)
        ).performTextInput("invalid-token")
        val joinSubmit = composeRule.activity.getString(R.string.ui_house_join_submit)
        composeRule.onAllNodesWithText(joinSubmit).filterToOne(hasClickAction()).performClick()

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_join_title)
        ).assertIsDisplayed()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.dashboard_error_network)
        ).assertIsDisplayed()
    }

    @Test
    fun arabicLocaleFullPaymentAmountRemainsAsciiForFinancialParser() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar"))
            val state = mutableStateOf(householdState(withDebt = true))
            composeRule.setContent {
                FidelityApplication(
                    state = state.value,
                    actions = dashboardActions(
                        onPreparePayment = { memberId ->
                            state.value = state.value.copy(
                                selectedCreditorMemberId = memberId,
                                paymentAmount = "",
                                availablePaymentMinor = 5_000L
                            )
                        },
                        onPaymentAmountChanged = { amount ->
                            state.value = state.value.copy(paymentAmount = amount)
                        }
                    ),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onSignOut = {}
                )
            }

            composeRule.onNodeWithText(
                localizedString(R.string.ui_dash_record_payment, "ar")
            ).performScrollTo().performClick()
            composeRule.onNodeWithText(
                localizedString(R.string.ui_pay_full, "ar")
            ).performScrollTo().performClick()

            composeRule.onNodeWithText("50.00").assertIsDisplayed()
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun successToastIsPositionedAboveTheBottomNavigationBar() {
        composeRule.setContent {
            FidelityApplication(
                state = householdState().copy(feedback = DashboardFeedback.EXPENSE_CREATED),
                actions = dashboardActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        val toastBottom = composeRule.onNodeWithTag("fidelity-toast")
            .fetchSemanticsNode().boundsInRoot.bottom
        val navTop = composeRule.onNodeWithTag("fidelity-bottom-nav")
            .fetchSemanticsNode().boundsInRoot.top

        assertTrue("Toast must remain above bottom navigation", toastBottom <= navTop)
    }

    @Test
    fun authenticatedFidelityFlowRendersApprovedLightAndDarkPalette() {
        val darkTheme = mutableStateOf(false)
        composeRule.setContent {
            FidelityApplication(
                state = DashboardUiState(userId = "test-user"),
                actions = dashboardActions(),
                isDarkTheme = darkTheme.value,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()
        val lightPixel = composeRule.onRoot().captureToImage().asAndroidBitmap().getPixel(0, 0)
        assertEquals(Color(0xFFFDF7EE).toArgb(), lightPixel)

        composeRule.runOnIdle { darkTheme.value = true }
        composeRule.waitForIdle()
        val darkPixel = composeRule.onRoot().captureToImage().asAndroidBitmap().getPixel(0, 0)
        assertEquals(Color(0xFF231711).toArgb(), darkPixel)
    }

    private fun householdState(withDebt: Boolean = false): DashboardUiState = DashboardUiState(
        userId = "test-user",
        household = HouseholdSnapshot(
            householdId = "house-1",
            currentMemberId = "member-a",
            name = "Test home",
            members = listOf(
                HouseholdMember("member-a", "Member A", "owner"),
                HouseholdMember("member-b", "Member B", "member")
            )
        ),
        balance = HouseholdBalance(
            "house-1",
            if (withDebt) {
                listOf(BalancePair("member-a", "member-b", MinorAmount(5_000)))
            } else {
                emptyList()
            },
            emptyList()
        ),
        periodBalance = HouseholdPeriodBalance(
            householdId = "house-1",
            period = BalancePeriod(2026, 12),
            pairs = emptyList(),
            members = emptyList()
        )
    )

    private fun dashboardActions(
        onHouseholdNameChanged: (String) -> Unit = {},
        onInvitationTokenChanged: (String) -> Unit = {},
        onCreateHousehold: () -> Unit = {},
        onJoinHousehold: () -> Unit = {},
        onCreateExpense: () -> Unit = {},
        onPreparePayment: (String) -> Unit = {},
        onPaymentAmountChanged: (String) -> Unit = {},
        onRequestPayment: () -> Unit = {}
    ) = DashboardActions(
        onNavigate = {},
        onRefresh = {},
        onFeedbackShown = {},
        onHouseholdNameChanged = onHouseholdNameChanged,
        onInvitationTokenChanged = onInvitationTokenChanged,
        onCreateHousehold = onCreateHousehold,
        onJoinHousehold = onJoinHousehold,
        onExpenseAmountChanged = {},
        onExpenseDescriptionChanged = {},
        onExpenseCategoryChanged = {},
        onExpensePayerChanged = {},
        onExpenseModeChanged = {},
        onParticipantToggled = {},
        onCustomAmountChanged = { _, _ -> },
        onCreateExpense = onCreateExpense,
        onPreparePayment = onPreparePayment,
        onPaymentAmountChanged = onPaymentAmountChanged,
        onPaymentReasonChanged = {},
        onRequestPayment = onRequestPayment,
        onConfirmPayment = {},
        onRejectPayment = {},
        onCancelPayment = {}
    )

    private fun localizedString(resourceId: Int, languageCode: String): String {
        val configuration = Configuration(composeRule.activity.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(languageCode))
        }
        return composeRule.activity.createConfigurationContext(configuration).getString(resourceId)
    }
}
