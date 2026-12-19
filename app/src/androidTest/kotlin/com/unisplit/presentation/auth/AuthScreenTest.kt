package com.unisplit.presentation.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.saveCiScreenshot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun signInUsesApprovedHeroAndSegmentedAuthTabs() {
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = AuthUiState(authState = AuthState.Unauthenticated),
                    actions = testActions()
                )
            }
        }

        compose.onNodeWithTag("auth.headline.first").assertIsDisplayed()
        compose.onNodeWithTag("auth.headline.second").assertIsDisplayed()
        compose.onNodeWithTag("auth.hero.image").assertIsDisplayed()
        compose.onNodeWithTag("auth.tab.signIn").assertIsDisplayed()
        compose.onNodeWithTag("auth.tab.signUp").assertIsDisplayed()
    }

    @Test
    fun unsupportedPasswordRecoveryIsClearlyUnavailableAndNotInteractive() {
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = AuthUiState(authState = AuthState.Unauthenticated),
                    actions = testActions()
                )
            }
        }

        compose.onNodeWithTag("auth.password.recovery.unavailable")
            .assertIsDisplayed()
            .assertHasNoClickAction()
        compose.onNodeWithText("Forgot password? (coming soon)").assertIsDisplayed()
    }

    @Test
    fun signUpShowsNameAndPasswordConfirmationFields() {
        val state = mutableStateOf(AuthUiState(authState = AuthState.Unauthenticated))
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(onModeChanged = {
                        state.value =
                            it
                    })
                )
            }
        }

        compose.onNodeWithTag("auth.tab.signUp").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("auth.name").assertIsDisplayed()
        compose.onNodeWithTag("auth.password.confirm").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun verificationShowsSixDigitEntryAndResendCountdown() {
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.AwaitingEmailVerification("student@example.invalid"),
                resendCooldownSeconds = 42,
                error = AuthError.InvalidVerificationCode
            )
        )
        var verified = false
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(
                        onOtpChanged = { code ->
                            state.value =
                                state.value.copy(verificationCode = code)
                        },
                        onVerify = { verified = true }
                    )
                )
            }
        }

        compose.onNodeWithText("Enter the 6-digit code sent to student@example.invalid")
            .assertIsDisplayed()
        compose.onNodeWithTag("auth.otp.input").performScrollTo().assertIsDisplayed()
        (0..5).forEach {
            compose.onNodeWithTag("auth.otp.digit.$it", useUnmergedTree = true)
                .assertIsDisplayed()
        }
        compose.onNodeWithTag("auth.otp.error").assertIsDisplayed()
        compose.onNodeWithText("Resend code in 42 s").assertIsDisplayed()
        compose.onNodeWithText("Verify email").assertIsEnabled()
        compose.onNodeWithTag("auth.otp.input").performTextInput("123456")
        compose.onNodeWithText("Verify email").performClick()
        compose.runOnIdle { assert(verified) }
    }

    @Test
    fun passwordEyeIsHiddenUntilInputAndCharactersRenderAsBalls() {
        val state = mutableStateOf(AuthUiState(authState = AuthState.Unauthenticated))
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(
                        onPasswordChanged = { password ->
                            state.value = state.value.copy(password = password, error = null)
                        }
                    )
                )
            }
        }

        compose.onAllNodesWithTag("auth.password.visibility").assertCountEquals(0)
        compose.onNodeWithTag("auth.password").performTextInput("secret")
        compose.waitForIdle()

        compose.onNodeWithTag("auth.password.visibility").assertIsDisplayed()
        (0 until 6).forEach { index ->
            compose.onNodeWithTag("auth.password.ball.$index", useUnmergedTree = true)
                .assertIsDisplayed()
        }
        compose.onNodeWithTag("auth.password.visibility").performClick()
        compose.onNodeWithText("secret").assertIsDisplayed()
    }

    @Test
    fun invalidPasswordDropsBallsThenClearsFieldWhileKeepingErrorMessage() {
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.Unauthenticated,
                password = "wrong-pass",
                error = AuthError.InvalidCredentials,
                passwordErrorSequence = 1
            )
        )
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(
                        onPasswordErrorAnimationComplete = {
                            state.value = state.value.copy(password = "", passwordErrorSequence = 0)
                        }
                    )
                )
            }
        }

        compose.waitForIdle()

        compose.onNodeWithTag("auth.password").assertIsDisplayed()
        compose.onAllNodesWithTag(
            "auth.password.ball.0",
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onAllNodesWithTag("auth.password.visibility").assertCountEquals(0)
        compose.onNodeWithText("Invalid email or password.").assertIsDisplayed()
    }

    @Test
    fun confirmedSignInCanRenderGreenPasswordCheckmark() {
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        password = "secret",
                        isLoading = true,
                        passwordSuccess = true
                    ),
                    actions = testActions()
                )
            }
        }

        compose.waitForIdle()

        compose.onNodeWithTag("auth.password.success", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun ciScreenshotsCaptureApprovedAuthScreenInLightAndDarkModes() {
        val darkTheme = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            UniSplitTheme(darkTheme = darkTheme.value) {
                AuthScreen(
                    state = AuthUiState(authState = AuthState.Unauthenticated),
                    actions = testActions()
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().saveCiScreenshot("auth-light.png")
        compose.runOnIdle { darkTheme.value = true }
        compose.waitForIdle()
        compose.onRoot().saveCiScreenshot("auth-dark.png")
    }

    @Test
    fun ciScreenshotsCaptureOtpScreenInLightAndDarkModes() {
        val darkTheme = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            UniSplitTheme(darkTheme = darkTheme.value) {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.AwaitingEmailVerification("student@example.invalid"),
                        verificationCode = "583104",
                        resendCooldownSeconds = 42
                    ),
                    actions = testActions()
                )
            }
        }
        compose.onNodeWithTag("auth.otp.title").assertIsDisplayed()
        compose.waitForIdle()
        compose.onRoot().saveCiScreenshot("auth-otp-light.png")
        compose.runOnIdle { darkTheme.value = true }
        compose.waitForIdle()
        compose.onNodeWithTag("auth.otp.title").assertIsDisplayed()
        (0..5).forEach {
            compose.onNodeWithTag("auth.otp.digit.$it", useUnmergedTree = true)
                .assertIsDisplayed()
        }
        compose.onRoot().saveCiScreenshot("auth-otp-dark.png")
    }

    private fun testActions(
        onModeChanged: (AuthUiState) -> Unit = {},
        onPasswordChanged: (String) -> Unit = {},
        onPasswordErrorAnimationComplete: () -> Unit = {},
        onOtpChanged: (String) -> Unit = {},
        onVerify: () -> Unit = {}
    ) = AuthScreenActions(
        onModeChanged = { mode ->
            onModeChanged(AuthUiState(mode = mode, authState = AuthState.Unauthenticated))
        },
        onDisplayNameChanged = {},
        onEmailChanged = {},
        onPasswordChanged = onPasswordChanged,
        onPasswordErrorAnimationComplete = onPasswordErrorAnimationComplete,
        onPasswordConfirmationChanged = {},
        onSubmitEmailAuth = {},
        onVerificationCodeChanged = onOtpChanged,
        onVerifyEmailOtp = onVerify,
        onResendVerification = {},
        onReturnToSignIn = {},
        onGoogleSignInRequested = {},
        onRefreshSession = {},
        onSignOut = {}
    )
}
