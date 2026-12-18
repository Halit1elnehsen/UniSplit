package com.unisplit.presentation.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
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
    fun signUpShowsNameAndPasswordConfirmationFields() {
        val state = mutableStateOf(AuthUiState(authState = AuthState.Unauthenticated))
        compose.setContent {
            UniSplitTheme {
                AuthScreen(state = state.value, actions = testActions { state.value = it })
            }
        }

        compose.onNodeWithTag("auth.tab.signUp").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("auth.name").assertIsDisplayed()
        compose.onNodeWithTag("auth.password.confirm").performScrollTo().assertIsDisplayed()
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

    private fun testActions(onModeChanged: (AuthUiState) -> Unit = {}) = AuthScreenActions(
        onModeChanged = { mode ->
            onModeChanged(AuthUiState(mode = mode, authState = AuthState.Unauthenticated))
        },
        onDisplayNameChanged = {},
        onEmailChanged = {},
        onPasswordChanged = {},
        onPasswordConfirmationChanged = {},
        onSubmitEmailAuth = {},
        onGoogleSignInRequested = {},
        onRefreshSession = {},
        onSignOut = {}
    )
}
