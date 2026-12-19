package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.unisplit.R
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import org.junit.Rule
import org.junit.Test

class FidelityApplicationNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun signedInWithoutHouseholdCanNavigateToHouseholdCreation() {
        composeRule.setContent {
            FidelityApplication(
                state = DashboardUiState(userId = "test-user"),
                actions = dashboardActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_create_cta)
        ).assertIsDisplayed().performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_create_title)
        ).assertIsDisplayed()
    }

    @Test
    fun signedInWithoutHouseholdCanNavigateToInvitationJoin() {
        composeRule.setContent {
            FidelityApplication(
                state = DashboardUiState(userId = "test-user"),
                actions = dashboardActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_join_cta)
        ).assertIsDisplayed().performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.ui_house_join_placeholder)
        ).assertIsDisplayed()
    }

    private fun dashboardActions() = DashboardActions(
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
