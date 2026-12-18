package com.unisplit.presentation.dashboard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.saveCiScreenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DashboardScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyHouseholdShowsOnlyRealSetupActions() {
        compose.setContent {
            com.unisplit.presentation.designsystem.UniSplitTheme {
                DashboardScreen(
                    state = DashboardUiState(userId = "synthetic-user"),
                    actions = testActions(),
                    onSignOut = {}
                )
            }
        }

        compose.onNodeWithText("You are not in a household yet").assertIsDisplayed()
        compose.onNodeWithText("Create household").assertIsDisplayed()
        compose.onNodeWithText("Join household").assertIsDisplayed()
        compose.onAllNodesWithText("Your net position").assertCountEquals(0)
    }

    @Test
    fun dashboardUsesSuppliedBackendModelsAndNavigatesToBalances() {
        val household = HouseholdSnapshot(
            householdId = "synthetic-house",
            currentMemberId = "synthetic-member-1",
            name = "Test household",
            members = listOf(
                HouseholdMember("synthetic-member-1", "Member One", "owner"),
                HouseholdMember("synthetic-member-2", "Member Two", "member")
            )
        )
        val balance = HouseholdBalance(
            householdId = household.householdId,
            pairs = listOf(
                BalancePair("synthetic-member-1", "synthetic-member-2", MinorAmount(1250))
            ),
            members = listOf(
                MemberBalance("synthetic-member-1", -1250),
                MemberBalance("synthetic-member-2", 1250)
            )
        )
        compose.setContent {
            var uiState by mutableStateOf(
                DashboardUiState(
                    userId = "synthetic-user",
                    household = household,
                    balance = balance
                )
            )
            com.unisplit.presentation.designsystem.UniSplitTheme {
                DashboardScreen(
                    state = uiState,
                    actions = testActions(onNavigate = { uiState = uiState.copy(route = it) }),
                    onSignOut = {}
                )
            }
        }

        compose.onNodeWithText("Test household").assertIsDisplayed()
        compose.onNodeWithText("Net amount you owe").assertIsDisplayed()
        compose.onNodeWithText("Add expense").assertIsDisplayed()
        compose.onNodeWithText("Member Two").assertIsDisplayed()
        compose.onNodeWithText("Balances").performClick()
        compose.onAllNodesWithText("Balances").assertCountEquals(2)
    }

    @Test
    fun successFeedbackRemainsUntilToastTimeout() {
        compose.mainClock.autoAdvance = false
        var clearCalls = 0
        val household = HouseholdSnapshot(
            householdId = "synthetic-house",
            currentMemberId = "synthetic-member-1",
            name = "Test household",
            members = listOf(HouseholdMember("synthetic-member-1", "Member One", "owner"))
        )
        compose.setContent {
            com.unisplit.presentation.designsystem.UniSplitTheme {
                DashboardScreen(
                    state = DashboardUiState(
                        userId = "synthetic-user",
                        household = household,
                        feedback = DashboardFeedback.HOUSEHOLD_CREATED
                    ),
                    actions = testActions(onFeedbackShown = { clearCalls++ }),
                    onSignOut = {}
                )
            }
        }

        compose.mainClock.advanceTimeBy(100)
        assert(clearCalls == 0)
        compose.onNodeWithText("Household created.").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(2200)
        compose.waitForIdle()
        assert(clearCalls == 1)
    }

    @Test
    fun paymentHistoryIsReachableWhenThereAreNoPendingRequests() {
        val household = HouseholdSnapshot(
            householdId = "synthetic-house",
            currentMemberId = "synthetic-member-1",
            name = "Test household",
            members = listOf(HouseholdMember("synthetic-member-1", "Member One", "owner"))
        )
        var route by mutableStateOf(DashboardRoute.HOME)
        compose.setContent {
            com.unisplit.presentation.designsystem.UniSplitTheme {
                DashboardScreen(
                    state = DashboardUiState(
                        userId = "synthetic-user",
                        route = route,
                        household = household,
                        balance = HouseholdBalance("synthetic-house", emptyList(), emptyList())
                    ),
                    actions = testActions(onNavigate = { route = it }),
                    onSignOut = {}
                )
            }
        }

        compose.onNodeWithText("Payments and history").assertIsDisplayed().performClick()
        compose.onNodeWithText("No payment history.").assertIsDisplayed()
    }

    @Test
    fun ciScreenshotsCaptureDashboardInLightAndDarkModes() {
        val household = HouseholdSnapshot(
            householdId = "synthetic-house",
            currentMemberId = "synthetic-member-1",
            name = "Test household",
            members = listOf(
                HouseholdMember("synthetic-member-1", "Member One", "owner"),
                HouseholdMember("synthetic-member-2", "Member Two", "member")
            )
        )
        val balance = HouseholdBalance(
            householdId = household.householdId,
            pairs = listOf(
                BalancePair("synthetic-member-1", "synthetic-member-2", MinorAmount(1250))
            ),
            members = listOf(
                MemberBalance("synthetic-member-1", -1250),
                MemberBalance("synthetic-member-2", 1250)
            )
        )
        val darkTheme = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            com.unisplit.presentation.designsystem.UniSplitTheme(darkTheme = darkTheme.value) {
                DashboardScreen(
                    state = DashboardUiState(
                        userId = "synthetic-user",
                        household = household,
                        balance = balance
                    ),
                    actions = testActions(),
                    onSignOut = {}
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().saveCiScreenshot("dashboard-light.png")
        compose.runOnIdle { darkTheme.value = true }
        compose.waitForIdle()
        compose.onRoot().saveCiScreenshot("dashboard-dark.png")
    }

    private fun testActions(
        onNavigate: (DashboardRoute) -> Unit = {},
        onFeedbackShown: () -> Unit = {}
    ) = DashboardActions(
        onNavigate = onNavigate,
        onRefresh = {},
        onFeedbackShown = onFeedbackShown,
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
