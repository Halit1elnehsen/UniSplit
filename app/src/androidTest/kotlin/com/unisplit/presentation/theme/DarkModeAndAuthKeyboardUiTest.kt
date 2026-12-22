package com.unisplit.presentation.theme

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.unisplit.R
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.presentation.auth.AuthFormMode
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthUiState
import com.unisplit.presentation.auth.PasswordResetStep
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DarkModeAndAuthKeyboardUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun authThemeToggleAccessibleOnSignInSignUpOtpAndPasswordReset() {
        var dark by mutableStateOf(false)
        var uiState by mutableStateOf(
            AuthUiState(authState = AuthState.Unauthenticated, mode = AuthFormMode.SIGN_IN)
        )
        rule.setContent {
            UniSplitTheme(darkTheme = dark) {
                AuthScreen(
                    state = uiState,
                    actions = emptyAuthActions(),
                    isDarkTheme = dark,
                    onToggleTheme = { dark = !dark }
                )
            }
        }

        // 1. Sign-in
        rule.onNodeWithTag("auth.theme.toggle").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(dark) }

        // 2. Sign-up
        rule.runOnIdle { uiState = uiState.copy(mode = AuthFormMode.SIGN_UP) }
        rule.onNodeWithTag("auth.theme.toggle").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(!dark) }

        // 3. Password reset
        rule.runOnIdle {
            uiState = uiState.copy(
                mode = AuthFormMode.SIGN_IN,
                passwordResetStep = PasswordResetStep.ENTER_EMAIL
            )
        }
        rule.onNodeWithTag("auth.theme.toggle").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(dark) }

        // 4. Email OTP verification
        rule.runOnIdle {
            uiState = uiState.copy(
                authState = AuthState.AwaitingEmailVerification("student@example.edu"),
                passwordResetStep = PasswordResetStep.NONE
            )
        }
        rule.onNodeWithTag("auth.theme.toggle").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(!dark) }
    }

    @Test
    fun darkModeInputFieldsDoNotOverflowBoundsAndExposeAutofill() {
        var email by mutableStateOf("")
        var password by mutableStateOf("")
        rule.setContent {
            UniSplitTheme(darkTheme = true) {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        mode = AuthFormMode.SIGN_IN,
                        email = email,
                        password = password
                    ),
                    actions = emptyAuthActions(
                        onEmailChanged = { email = it },
                        onPasswordChanged = { password = it }
                    ),
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }

        val emailNode = rule.onNodeWithTag("auth.email")
        val passwordNode = rule.onNodeWithTag("auth.password")
        emailNode.assertIsDisplayed().performTextInput("ali@example.edu")
        passwordNode.assertIsDisplayed().performTextInput("Secret123!")
        rule.waitForIdle()

        val emailSemantics = emailNode.fetchSemanticsNode().config
        val passwordSemantics = passwordNode.fetchSemanticsNode().config
        assertEquals(ContentType.EmailAddress, emailSemantics[SemanticsProperties.ContentType])
        assertEquals(ContentType.Password, passwordSemantics[SemanticsProperties.ContentType])

        val pwdBounds = passwordNode.getUnclippedBoundsInRoot()
        val ballsBounds = rule.onNodeWithTag("auth.password.balls", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Password balls container must stay within password field bounds " +
                "(pwd=$pwdBounds, balls=$ballsBounds)",
            ballsBounds.top >= pwdBounds.top && ballsBounds.bottom <= pwdBounds.bottom
        )
    }

    @Test
    fun fidelityThemeToggleVisibleAcrossNavigationTabs() {
        var dark by mutableStateOf(false)
        val household = HouseholdSnapshot(
            householdId = "h1",
            currentMemberId = "m1",
            name = "Evimiz",
            members = listOf(HouseholdMember("m1", "Ali", "owner"))
        )
        rule.setContent {
            FidelityApplication(
                state = DashboardUiState(
                    userId = "u1",
                    userEmail = "ali@example.edu",
                    household = household
                ),
                actions = emptyDashboardActions(),
                isDarkTheme = dark,
                onToggleTheme = { dark = !dark },
                onSignOut = {}
            )
        }

        // Dashboard: theme toggle is visible beside notifications
        rule.onNodeWithTag("fidelity-theme-toggle").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(dark) }

        // Navigate through Expenses, Debts, Reports, Profile: toggle stays visible on every page
        val tabLabels = listOf(
            R.string.ui_nav_expenses,
            R.string.ui_nav_debts,
            R.string.ui_nav_reports,
            R.string.ui_nav_profile
        )
        tabLabels.forEach { labelRes ->
            val label = rule.activity.getString(labelRes)
            rule.onNodeWithText(label).performClick()
            rule.waitForIdle()
            rule.onNodeWithTag("fidelity-theme-toggle").assertIsDisplayed()
        }
    }

    private fun emptyAuthActions(
        onEmailChanged: (String) -> Unit = {},
        onPasswordChanged: (String) -> Unit = {}
    ) = AuthScreenActions(
        onModeChanged = {},
        onDisplayNameChanged = {},
        onEmailChanged = onEmailChanged,
        onPasswordChanged = onPasswordChanged,
        onPasswordErrorAnimationComplete = {},
        onPasswordConfirmationChanged = {},
        onSubmitEmailAuth = {},
        onVerificationCodeChanged = {},
        onVerifyEmailOtp = {},
        onResendVerification = {},
        onReturnToSignIn = {},
        onGoogleSignInRequested = {},
        onRefreshSession = {},
        onSignOut = {}
    )

    private fun emptyDashboardActions() = DashboardActions(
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
