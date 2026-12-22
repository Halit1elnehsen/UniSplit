@file:Suppress("MaxLineLength")

package com.unisplit.presentation.account

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.unisplit.R
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthUiState
import com.unisplit.presentation.auth.PasswordResetStep
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileAndPasswordResetUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun profileScreenShowsEditNameChangeEmailAndDeleteAccountDialogs() {
        var deleteConfirmed = false
        compose.setContent {
            UniSplitFidelityTheme(darkTheme = false) {
                ProfileFidelityScreen(
                    displayName = "Ali Yilmaz",
                    email = "ali@example.edu",
                    activeLanguage = FidelityLanguage.TR,
                    activeTheme = FidelityThemeMode.LIGHT,
                    onSelectLanguage = {},
                    onSelectTheme = {},
                    onSignOut = {},
                    onNavigateTab = {},
                    accountState = AccountManagementUiState(
                        deleteAccountError = AuthError.AccountDeleteOwnerMustTransfer
                    ),
                    accountActions = ProfileAccountActions(
                        onDeleteAccount = { deleteConfirmed = true }
                    ),
                    isGoogleOnlyAccount = false,
                    hasGoogleProvider = false
                )
            }
        }

        val cancelLabel = compose.activity.getString(R.string.ui_common_cancel)
        compose.onNodeWithTag("profile.editName.button").assertIsDisplayed().performClick()
        compose.onNodeWithTag("profile.editName.input").assertIsDisplayed()
        compose.onNodeWithTag("profile.editName.save").assertIsDisplayed()
        compose.onNodeWithText(cancelLabel).performClick()

        compose.onNodeWithTag("profile.changeEmail.button").assertIsDisplayed().performClick()
        compose.onNodeWithTag("profile.changeEmail.input").assertIsDisplayed()
        compose.onNodeWithTag("profile.changeEmail.send").assertIsDisplayed()
        compose.onNodeWithText(cancelLabel).performClick()

        compose.onNodeWithTag("profile.deleteAccount.button").assertIsDisplayed().performClick()
        compose.onNodeWithTag("profile.deleteAccount.error").assertIsDisplayed()
        compose.onNodeWithTag("profile.deleteAccount.confirm").assertIsDisplayed().performClick()
        assertTrue(deleteConfirmed)
    }

    @Test
    fun authScreenRendersPasswordResetNewPasswordStepWithTwoInputs() {
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        passwordResetStep = PasswordResetStep.NEW_PASSWORD,
                        passwordResetEmail = "ali@example.edu"
                    ),
                    actions = AuthScreenActions(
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
                        onGoogleSignInRequested = {},
                        onRefreshSession = {},
                        onSignOut = {}
                    )
                )
            }
        }

        compose.onNodeWithTag("auth.reset.newPassword").assertIsDisplayed()
        compose.onNodeWithTag("auth.reset.confirmPassword").assertIsDisplayed()
        compose.onNodeWithTag("auth.reset.savePassword").assertIsDisplayed()
    }
}
