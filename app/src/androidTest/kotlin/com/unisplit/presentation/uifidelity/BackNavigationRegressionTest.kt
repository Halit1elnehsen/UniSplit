package com.unisplit.presentation.uifidelity

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.R
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.presentation.auth.AuthFormMode
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthUiState
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class BackNavigationRegressionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun noHouseholdBackReturnsFromCreateToRootAndPreservesUnsavedInput() {
        var uiState by mutableStateOf(DashboardUiState(userId = "user-1"))
        composeRule.setContent {
            FidelityApplication(
                state = uiState,
                actions = dashboardActions(
                    onHouseholdNameChanged = { uiState = uiState.copy(householdName = it) }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        // Root start screen (HOUSE_NONE) allows system exit.
        assertFalse(hasEnabledBackCallbacks())

        composeRule.onNodeWithText(str(R.string.ui_house_create_cta))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertTrue(hasEnabledBackCallbacks())
        composeRule.onNodeWithText(str(R.string.ui_house_name_placeholder))
            .performTextInput("Kampus Evi")
        composeRule.waitForIdle()
        assertEquals("Kampus Evi", uiState.householdName)

        // System back returns to HOUSE_NONE without exiting or clearing draft text.
        dispatchSystemBack()
        composeRule.waitForIdle()

        assertFalse(composeRule.activity.isFinishing)
        assertFalse(hasEnabledBackCallbacks())
        composeRule.onNodeWithText(str(R.string.ui_house_create_cta)).assertIsDisplayed()
        assertEquals("Kampus Evi", uiState.householdName)

        // Re-opening create form still shows unsaved household name.
        // Wait for any IME hide animation triggered by leaving the TextField to finish settling.
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(str(R.string.ui_house_create_cta)).performClick()
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())
        composeRule.onNodeWithText("Kampus Evi").assertIsDisplayed()
    }

    @Test
    fun householdBackReturnsFromExpenseFormToDashboardPreservingUnsavedInput() {
        var uiState by mutableStateOf(sampleHouseholdState())
        composeRule.setContent {
            FidelityApplication(
                state = uiState,
                actions = dashboardActions(
                    onExpenseDescriptionChanged = {
                        uiState = uiState.copy(expenseDescription = it)
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        // Root start screen (DASHBOARD) allows system exit.
        assertFalse(hasEnabledBackCallbacks())

        composeRule.onNodeWithText(str(R.string.ui_dash_quick_expense))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        assertTrue(hasEnabledBackCallbacks())
        composeRule.onNodeWithText(str(R.string.ui_exp_title_placeholder))
            .performTextInput("Market")
        composeRule.waitForIdle()
        assertEquals("Market", uiState.expenseDescription)

        // System back returns to DASHBOARD without exiting or clearing draft description.
        dispatchSystemBack()
        composeRule.waitForIdle()

        assertFalse(composeRule.activity.isFinishing)
        assertFalse(hasEnabledBackCallbacks())
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()
        assertEquals("Market", uiState.expenseDescription)
    }

    @Test
    fun subScreenBackDoesNotExitDuringLoadingOrSubmittingAndReturnsOnceIdle() {
        var uiState by mutableStateOf(sampleHouseholdState())
        composeRule.setContent {
            FidelityApplication(
                state = uiState,
                actions = dashboardActions(
                    onExpenseDescriptionChanged = {
                        uiState = uiState.copy(expenseDescription = it)
                    }
                ),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.ui_dash_quick_expense))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.ui_exp_title_placeholder))
            .performTextInput("Elektrik")
        composeRule.waitForIdle()

        // While loading on a sub-screen, BackHandler stays enabled and prevents exiting the app.
        composeRule.runOnUiThread { uiState = uiState.copy(isLoading = true) }
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertTrue(hasEnabledBackCallbacks())

        // While submitting on a sub-screen, BackHandler stays enabled and preserves form state.
        composeRule.runOnUiThread { uiState = uiState.copy(isLoading = false, isSubmitting = true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Elektrik").assertIsDisplayed()
        assertTrue(hasEnabledBackCallbacks())
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        composeRule.onNodeWithText("Elektrik").assertIsDisplayed()

        // Once idle again, system back returns to Dashboard and preserves unsaved input.
        composeRule.runOnUiThread { uiState = uiState.copy(isSubmitting = false) }
        composeRule.waitForIdle()
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertFalse(hasEnabledBackCallbacks())
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()
        assertEquals("Elektrik", uiState.expenseDescription)
    }

    @Test
    fun householdBackNavigatesSecondaryTabsBeforeAllowingExitAtDashboard() {
        composeRule.setContent {
            FidelityApplication(
                state = sampleHouseholdState(),
                actions = dashboardActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        assertFalse(hasEnabledBackCallbacks())

        composeRule.onNodeWithText(str(R.string.ui_nav_expenses)).performClick()
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())

        composeRule.onNodeWithText(str(R.string.ui_nav_debts)).performClick()
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())

        // Back from DEBTS returns to EXPENSES.
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertTrue(hasEnabledBackCallbacks())

        // Back from EXPENSES returns to DASHBOARD where exit is allowed.
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertFalse(hasEnabledBackCallbacks())
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()
    }

    @Test
    fun openConfirmDialogDismissesBeforePoppingUnderlyingScreen() {
        composeRule.setContent {
            FidelityApplication(
                state = sampleHouseholdState(),
                actions = dashboardActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {}
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(str(R.string.ui_nav_profile)).performClick()
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())

        composeRule.onNodeWithText(str(R.string.ui_profile_sign_out))
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertIsDisplayed()

        // First system back dismisses only the open dialog; user stays on Profile.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("warm-confirm-dialog").assertDoesNotExist()
        assertFalse(composeRule.activity.isFinishing)
        assertTrue(hasEnabledBackCallbacks())
        composeRule.onNodeWithText(str(R.string.ui_profile_sign_out)).assertIsDisplayed()

        // Second system back returns to Dashboard.
        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(hasEnabledBackCallbacks())
        composeRule.onNodeWithTag("dashboard-net-balance-amount").assertIsDisplayed()
    }

    @Test
    fun authBackReturnsFromSignUpAndOtpToSignInAndAllowsExitOnlyOnSignIn() {
        var authState by mutableStateOf(
            AuthUiState(mode = AuthFormMode.SIGN_IN, authState = AuthState.Unauthenticated)
        )
        var returnedToSignIn = false
        composeRule.setContent {
            UniSplitTheme(darkTheme = false) {
                AuthScreen(
                    state = authState,
                    actions = AuthScreenActions(
                        onModeChanged = { authState = authState.copy(mode = it) },
                        onDisplayNameChanged = {},
                        onEmailChanged = {},
                        onPasswordChanged = {},
                        onPasswordErrorAnimationComplete = {},
                        onPasswordConfirmationChanged = {},
                        onSubmitEmailAuth = {},
                        onVerificationCodeChanged = {},
                        onVerifyEmailOtp = {},
                        onResendVerification = {},
                        onReturnToSignIn = {
                            returnedToSignIn = true
                            authState = authState.copy(
                                mode = AuthFormMode.SIGN_IN,
                                authState = AuthState.Unauthenticated
                            )
                        },
                        onGoogleSignInRequested = {},
                        onRefreshSession = {},
                        onSignOut = {}
                    ),
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Root Auth screen (SIGN_IN) allows system exit.
        assertFalse(hasEnabledBackCallbacks())

        // SIGN_UP intercepts back and returns to SIGN_IN without exiting.
        composeRule.runOnUiThread {
            authState = authState.copy(mode = AuthFormMode.SIGN_UP)
        }
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())

        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertEquals(AuthFormMode.SIGN_IN, authState.mode)
        assertFalse(hasEnabledBackCallbacks())

        // OTP verification intercepts back and returns to SIGN_IN without exiting.
        composeRule.runOnUiThread {
            authState = authState.copy(
                authState = AuthState.AwaitingEmailVerification("student@example.invalid")
            )
        }
        composeRule.waitForIdle()
        assertTrue(hasEnabledBackCallbacks())

        dispatchSystemBack()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
        assertTrue(returnedToSignIn)
        assertEquals(AuthState.Unauthenticated, authState.authState)
        assertFalse(hasEnabledBackCallbacks())
    }

    private fun hasEnabledBackCallbacks(): Boolean {
        var enabled = false
        composeRule.runOnUiThread {
            enabled = composeRule.activity.onBackPressedDispatcher.hasEnabledCallbacks()
        }
        return enabled
    }

    private fun dispatchSystemBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
    }

    private fun str(resId: Int): String = composeRule.activity.getString(resId)

    private fun sampleHouseholdState(): DashboardUiState = DashboardUiState(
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
        )
    )

    private fun dashboardActions(
        onHouseholdNameChanged: (String) -> Unit = {},
        onExpenseDescriptionChanged: (String) -> Unit = {}
    ) = DashboardActions(
        onNavigate = {},
        onRefresh = {},
        onFeedbackShown = {},
        onHouseholdNameChanged = onHouseholdNameChanged,
        onInvitationTokenChanged = {},
        onCreateHousehold = {},
        onJoinHousehold = {},
        onExpenseAmountChanged = {},
        onExpenseDescriptionChanged = onExpenseDescriptionChanged,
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
