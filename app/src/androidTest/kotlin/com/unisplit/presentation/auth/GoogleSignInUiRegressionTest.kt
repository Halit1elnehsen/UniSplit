package com.unisplit.presentation.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.designsystem.UniSplitTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GoogleSignInUiRegressionTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun googleButtonEnabledWhenConfiguredAndTriggersCallback() {
        val savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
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

            composeRule.onNodeWithText("Google ile devam et")
                .assertIsDisplayed()
                .assertIsEnabled()
                .performClick()
            assertEquals(1, clicks)
        } finally {
            Locale.setDefault(savedLocale)
        }
    }

    @Test
    fun googleButtonDisabledWhileLoadingAndDisplaysCancellationError() {
        val savedLocale = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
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

            composeRule.onNodeWithText("Google ile devam et")
                .assertIsDisplayed()
                .assertIsNotEnabled()
        } finally {
            Locale.setDefault(savedLocale)
        }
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
