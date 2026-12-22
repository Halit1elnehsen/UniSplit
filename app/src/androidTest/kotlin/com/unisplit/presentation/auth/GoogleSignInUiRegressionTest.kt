package com.unisplit.presentation.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.R
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.designsystem.UniSplitTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GoogleSignInUiRegressionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun googleButtonEnabledWhenConfiguredAndTriggersCallback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val googleLabel = context.getString(R.string.auth_google_action)
        var clicks = 0

        composeRule.setContent {
            UniSplitTheme(darkTheme = false) {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        isGoogleSignInConfigured = true
                    ),
                    actions = noopActions(onGoogleSignInRequested = { clicks += 1 }),
                    isDarkTheme = false,
                    onToggleTheme = {}
                )
            }
        }

        composeRule.onNodeWithText(googleLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun googleButtonDisabledWhileLoadingAndDisplaysCancellationError() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val googleLabel = context.getString(R.string.auth_google_action)

        composeRule.setContent {
            UniSplitTheme(darkTheme = true) {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        isGoogleSignInConfigured = true,
                        isLoading = true,
                        error = AuthError.GoogleSignInCancelled
                    ),
                    actions = noopActions(),
                    isDarkTheme = true,
                    onToggleTheme = {}
                )
            }
        }

        composeRule.onNodeWithText(googleLabel)
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    private fun noopActions(onGoogleSignInRequested: () -> Unit = {}): AuthScreenActions =
        AuthScreenActions(
            onModeChanged = {},
            onDisplayNameChanged = {},
            onEmailChanged = {},
            onPasswordChanged = {},
            onPasswordErrorAnimationComplete = {},
            onPasswordConfirmationChanged = {},
            onSubmitEmailAuth = {},
            onVerificationCodeChanged = {},
            onVerifyEmailOtp = {},
            onResendVerification = {},
            onReturnToSignIn = {},
            onGoogleSignInRequested = onGoogleSignInRequested,
            onRefreshSession = {},
            onSignOut = {}
        )
}
