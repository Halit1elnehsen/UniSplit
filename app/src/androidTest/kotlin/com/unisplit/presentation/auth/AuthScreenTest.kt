package com.unisplit.presentation.auth

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.domain.auth.AuthError
import com.unisplit.domain.auth.AuthState
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.saveCiScreenshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        compose.onNodeWithTag("auth.brand.logo").assertIsDisplayed()
    }

    @Test
    fun approvedLogoRemainsVisibleInBothThemesAndRtlSignUp() {
        val darkTheme = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                UniSplitTheme(darkTheme = darkTheme.value) {
                    AuthScreen(
                        state = AuthUiState(
                            mode = AuthFormMode.SIGN_UP,
                            authState = AuthState.Unauthenticated
                        ),
                        actions = testActions()
                    )
                }
            }
        }

        compose.onNodeWithTag("auth.brand.logo").assertIsDisplayed()
        val lightLogo = compose.onNodeWithTag("auth.brand.logo").captureToImage().toPixelMap()
        assertTrue(lightLogo.containsAmber())
        assertTrue(lightLogo.containsCream())
        assertTrue(lightLogo.hasAmberOnRightSide())

        compose.runOnIdle { darkTheme.value = true }
        compose.waitForIdle()
        compose.onNodeWithTag("auth.brand.logo").assertIsDisplayed()
        val darkLogo = compose.onNodeWithTag("auth.brand.logo").captureToImage().toPixelMap()
        assertTrue(darkLogo.containsAmber())
        assertTrue(darkLogo.containsCream())
        assertTrue(darkLogo.hasAmberOnRightSide())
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
        compose.onAllNodesWithText("◎", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText("◉", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun invalidPasswordFailureFinishesWhileKeepingErrorMessage() {
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.Unauthenticated,
                error = AuthError.InvalidCredentials,
                failedPasswordLength = 10
            )
        )
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(
                        onPasswordErrorAnimationComplete = {
                            state.value = state.value.copy(failedPasswordLength = 0)
                        }
                    )
                )
            }
        }

        compose.waitForIdle()

        compose.onNodeWithTag("auth.password").assertIsDisplayed()
        compose.onAllNodesWithTag(
            "auth.password.failure.ball.0",
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onAllNodesWithTag("auth.password.visibility").assertCountEquals(0)
        compose.onNodeWithText("Invalid email or password.").assertIsDisplayed()
    }

    @Test
    fun invalidPasswordAnimationCapturesStartMiddleAndClearedEnd() {
        compose.mainClock.autoAdvance = false
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.Unauthenticated,
                password = "wrong-pass"
            )
        )
        compose.setContent {
            UniSplitTheme {
                AuthScreen(
                    state = state.value,
                    actions = testActions(
                        onPasswordErrorAnimationComplete = {
                            state.value = state.value.copy(failedPasswordLength = 0)
                        }
                    )
                )
            }
        }

        compose.onNodeWithTag("auth.password").performScrollTo()
        val email = compose.onNodeWithTag("auth.email")
        val submit = compose.onNodeWithTag("auth.submit")
        val emailBeforeFailure = email.getBoundsInRoot()
        val submitBeforeFailure = submit.getBoundsInRoot()
        compose.runOnIdle {
            state.value = state.value.copy(
                failedPasswordLength = state.value.password.length,
                password = "",
                error = AuthError.InvalidCredentials
            )
        }
        compose.mainClock.advanceTimeBy(16L)
        compose.onNodeWithText("Invalid email or password.").assertIsDisplayed()
        compose.onAllNodesWithText("Enter your password", useUnmergedTree = true)
            .assertCountEquals(0)
        assertEquals("", state.value.password)
        compose.onAllNodesWithTag("auth.password.visibility").assertCountEquals(0)
        assertEquals(emailBeforeFailure, email.getBoundsInRoot())
        assertEquals(submitBeforeFailure, submit.getBoundsInRoot())
        compose.onNodeWithTag("auth.password.failure.underline", useUnmergedTree = true)
            .assertExists()
        compose.onRoot().saveCiScreenshot("auth-password-error-start.png")
        val rootBounds = compose.onRoot().getBoundsInRoot()
        val underlineBounds = compose.onNodeWithTag(
            "auth.password.failure.underline",
            useUnmergedTree = true
        )
            .getBoundsInRoot()
        val startImage = compose.onRoot().captureToImage()
        val startUnderlineRow = startImage.terracottaUnderlineRow(underlineBounds, rootBounds)
        val startAnchorRow = startImage.terracottaUnderlineRow(
            underlineBounds,
            rootBounds,
            nearStart = true
        )
        val startBounds = compose.onNodeWithTag(
            "auth.password.failure.ball.0",
            useUnmergedTree = true
        ).getBoundsInRoot()

        compose.mainClock.advanceTimeBy(360L)
        val middleBounds = compose.onNodeWithTag(
            "auth.password.failure.ball.0",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val lastBallMiddleBounds = compose.onNodeWithTag(
            "auth.password.failure.ball.9",
            useUnmergedTree = true
        ).getBoundsInRoot()
        assertTrue("Password balls should move downward", middleBounds.top > startBounds.top)
        assertTrue(
            "Password balls should slide toward the end",
            middleBounds.left > startBounds.left
        )
        assertTrue(
            "Password balls further along the ramp should sit lower",
            lastBallMiddleBounds.top > middleBounds.top
        )
        assertEquals(emailBeforeFailure, email.getBoundsInRoot())
        assertEquals(submitBeforeFailure, submit.getBoundsInRoot())
        compose.onNodeWithTag("auth.password.failure.underline", useUnmergedTree = true)
            .assertExists()
        compose.onNodeWithText("Enter your password", useUnmergedTree = true).assertIsDisplayed()
        compose.onRoot().saveCiScreenshot("auth-password-error-middle.png")
        val middleImage = compose.onRoot().captureToImage()
        val middleUnderlineRow = middleImage.terracottaUnderlineRow(underlineBounds, rootBounds)
        val middleAnchorRow = middleImage.terracottaUnderlineRow(
            underlineBounds,
            rootBounds,
            nearStart = true
        )
        assertTrue(
            "Underline stroke should be visible and move down in the middle frame",
            startUnderlineRow != null && middleUnderlineRow != null &&
                middleUnderlineRow > startUnderlineRow + 1f
        )
        assertTrue(
            "The leading end of the stroke should stay anchored",
            startAnchorRow != null && middleAnchorRow != null &&
                kotlin.math.abs(startAnchorRow - middleAnchorRow) <= 2f
        )

        compose.mainClock.advanceTimeBy(560L)
        compose.waitForIdle()
        assertEquals(0, state.value.failedPasswordLength)
        compose.onAllNodesWithTag(
            "auth.password.failure.underline",
            useUnmergedTree = true
        ).assertCountEquals(0)
        compose.onNodeWithText("Invalid email or password.").assertIsDisplayed()
        compose.onRoot().saveCiScreenshot("auth-password-error-end.png")
    }

    @Test
    fun invalidOtpAnimationCapturesRedErrorAndHorizontalShakeAtAllStages() {
        compose.mainClock.autoAdvance = false
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.AwaitingEmailVerification("student@example.invalid"),
                verificationCode = "123456"
            )
        )
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                UniSplitTheme(darkTheme = true) {
                    AuthScreen(
                        state = state.value,
                        actions = testActions()
                    )
                }
            }
        }
        compose.onNodeWithTag("auth.otp.input").performScrollTo()
        val initialBounds = compose.onNodeWithTag("auth.otp.input").getBoundsInRoot()

        compose.runOnIdle {
            state.value = state.value.copy(
                error = AuthError.InvalidVerificationCode,
                verificationErrorSequence = 1
            )
        }
        compose.mainClock.advanceTimeBy(1L)
        compose.onNodeWithTag("auth.otp.error").assertIsDisplayed()
        compose.onNodeWithTag("auth.otp.digit.0", useUnmergedTree = true).assertIsDisplayed()
        compose.onRoot().saveCiScreenshot("auth-otp-error-start.png")

        compose.mainClock.advanceTimeBy(70L)
        val middleBounds = compose.onNodeWithTag("auth.otp.input").getBoundsInRoot()
        assertTrue(
            "OTP row should move horizontally during the shake",
            kotlin.math.abs(middleBounds.left.value - initialBounds.left.value) > 1f
        )
        compose.onRoot().saveCiScreenshot("auth-otp-error-middle.png")

        compose.mainClock.advanceTimeBy(220L)
        val endBounds = compose.onNodeWithTag("auth.otp.input").getBoundsInRoot()
        assertTrue(
            "OTP row should return to its initial position",
            kotlin.math.abs(endBounds.left.value - initialBounds.left.value) <= 1f
        )
        compose.onNodeWithTag("auth.otp.error").assertIsDisplayed()
        compose.onRoot().saveCiScreenshot("auth-otp-error-end.png")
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
    fun visiblePasswordFailureClearsPlainTextAndSlidesDotsTowardRtlEndInDarkTheme() {
        compose.mainClock.autoAdvance = false
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.Unauthenticated,
                password = "wrong-pass"
            )
        )
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                UniSplitTheme(darkTheme = true) {
                    AuthScreen(
                        state = state.value,
                        actions = testActions(
                            onPasswordErrorAnimationComplete = {
                                state.value = state.value.copy(failedPasswordLength = 0)
                            }
                        )
                    )
                }
            }
        }

        compose.onNodeWithTag("auth.password.visibility").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(16L)
        compose.onNodeWithText("wrong-pass").assertIsDisplayed()
        compose.runOnIdle {
            state.value = state.value.copy(
                failedPasswordLength = state.value.password.length,
                password = "",
                error = AuthError.InvalidCredentials
            )
        }
        compose.mainClock.advanceTimeBy(16L)
        compose.onAllNodesWithText("wrong-pass", useUnmergedTree = true).assertCountEquals(0)
        val ball = compose.onNodeWithTag(
            "auth.password.failure.ball.0",
            useUnmergedTree = true
        )
        val initialBounds = ball.getBoundsInRoot()
        compose.mainClock.advanceTimeBy(360L)
        val movingBounds = ball.getBoundsInRoot()
        assertTrue(movingBounds.top > initialBounds.top)
        assertTrue(movingBounds.left < initialBounds.left)
        compose.mainClock.advanceTimeBy(560L)
        compose.waitForIdle()
        compose.onAllNodesWithTag("auth.password.visibility").assertCountEquals(0)
        compose.onNodeWithText("Invalid email or password.").assertIsDisplayed()
    }

    @Test
    fun passwordBallsConvergeTowardCenterInRtl() {
        compose.mainClock.autoAdvance = false
        val state = mutableStateOf(
            AuthUiState(
                authState = AuthState.Unauthenticated,
                password = "secret"
            )
        )
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                UniSplitTheme {
                    AuthScreen(
                        state = state.value,
                        actions = testActions()
                    )
                }
            }
        }

        compose.onNodeWithTag("auth.password", useUnmergedTree = true).performScrollTo()
        val fieldBounds = compose.onNodeWithTag(
            "auth.password.balls",
            useUnmergedTree = true
        ).getBoundsInRoot()
        val initialCenters = (0 until 6).map { index ->
            val bounds = compose.onNodeWithTag(
                "auth.password.ball.$index",
                useUnmergedTree = true
            ).getBoundsInRoot()
            (bounds.left.value + bounds.right.value) / 2f
        }
        compose.runOnIdle { state.value = state.value.copy(passwordSuccess = true) }
        compose.mainClock.advanceTimeBy(180L)
        val animatedCenters = (0 until 6).map { index ->
            val bounds = compose.onNodeWithTag(
                "auth.password.ball.$index",
                useUnmergedTree = true
            ).getBoundsInRoot()
            (bounds.left.value + bounds.right.value) / 2f
        }
        val fieldCenter = (fieldBounds.left.value + fieldBounds.right.value) / 2f

        assertTrue(
            initialCenters.indices.all { index ->
                kotlin.math.abs(animatedCenters[index] - fieldCenter) <
                    kotlin.math.abs(initialCenters[index] - fieldCenter)
            }
        )
    }

    @Test
    fun darkThemePasswordBallsHaveReadableContrast() {
        compose.setContent {
            UniSplitTheme(darkTheme = true) {
                AuthScreen(
                    state = AuthUiState(
                        authState = AuthState.Unauthenticated,
                        password = "secret"
                    ),
                    actions = testActions()
                )
            }
        }
        compose.waitForIdle()

        val ball = compose.onNodeWithTag(
            "auth.password.ball.0",
            useUnmergedTree = true
        ).captureToImage()
        val centerPixel = ball.toPixelMap()[ball.width / 2, ball.height / 2]
        val eye = compose.onNodeWithTag("auth.password.visibility").captureToImage()
        val eyeCenterPixel = eye.toPixelMap()[eye.width / 2, eye.height / 2]

        assertTrue(centerPixel.luminance() >= 0.3f)
        assertTrue(eyeCenterPixel.luminance() >= 0.3f)
    }

    @Test
    fun heroHeaderBackgroundAdaptsBetweenLightAndDarkThemes() {
        val darkTheme = mutableStateOf(false)
        compose.setContent {
            UniSplitTheme(darkTheme = darkTheme.value) {
                AuthScreen(
                    state = AuthUiState(authState = AuthState.Unauthenticated),
                    actions = testActions(),
                    isDarkTheme = darkTheme.value
                )
            }
        }
        compose.waitForIdle()
        val lightHeader = compose.onNodeWithTag("auth.hero.header").captureToImage().toPixelMap()
        val lightPixel = lightHeader[4, 4]

        compose.runOnIdle { darkTheme.value = true }
        compose.waitForIdle()
        val darkHeader = compose.onNodeWithTag("auth.hero.header").captureToImage().toPixelMap()
        val darkPixel = darkHeader[4, 4]
        val sun = compose.onNodeWithTag("auth.theme.sun", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        assertTrue(sun.containsCream())
        assertFalse(sun.containsAmber())

        assertColorClose(
            expected = Color(0xFFF3E8D8),
            actual = lightPixel,
            label = "light auth hero header (#F3E8D8)"
        )
        assertColorClose(
            expected = Color(0xFF1A110C),
            actual = darkPixel,
            label = "dark Stitch auth hero (#1A110C)"
        )
    }

    private fun assertColorClose(expected: Color, actual: Color, label: String) {
        val tolerance = 0.02f
        val rDiff = kotlin.math.abs(expected.red - actual.red)
        val gDiff = kotlin.math.abs(expected.green - actual.green)
        val bDiff = kotlin.math.abs(expected.blue - actual.blue)
        assertTrue(
            "Expected $label rgb(${expected.red},${expected.green},${expected.blue}), " +
                "was rgb(${actual.red},${actual.green},${actual.blue})",
            rDiff <= tolerance && gDiff <= tolerance && bDiff <= tolerance
        )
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
        val sun = compose.onNodeWithTag("auth.theme.sun", useUnmergedTree = true)
            .captureToImage().toPixelMap()
        assertTrue("The sun should use the cream theme label color", sun.containsCream())
        assertTrue("The sun should not have amber pixels", !sun.containsAmber())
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

    private fun PixelMap.containsAmber(): Boolean = (0 until height).any { y ->
        (0 until width).any { x ->
            val pixel = this[x, y]
            pixel.red > 0.85f && pixel.green in 0.55f..0.75f && pixel.blue < 0.4f
        }
    }

    private fun PixelMap.containsCream(): Boolean = (0 until height).any { y ->
        (0 until width).any { x ->
            val pixel = this[x, y]
            pixel.red > 0.9f && pixel.green > 0.9f && pixel.blue > 0.8f
        }
    }

    private fun PixelMap.hasAmberOnRightSide(): Boolean {
        val rightPixels = (width / 2 until width).sumOf { x ->
            (0 until height).count { y ->
                val pixel = this[x, y]
                pixel.red > 0.85f && pixel.green in 0.55f..0.75f && pixel.blue < 0.4f
            }
        }
        val leftPixels = (0 until width / 2).sumOf { x ->
            (0 until height).count { y ->
                val pixel = this[x, y]
                pixel.red > 0.85f && pixel.green in 0.55f..0.75f && pixel.blue < 0.4f
            }
        }
        return rightPixels > leftPixels
    }

    private fun ImageBitmap.terracottaUnderlineRow(
        canvasBounds: DpRect,
        rootBounds: DpRect,
        nearStart: Boolean = false
    ): Float? {
        val pixels = toPixelMap()
        val rootWidth = rootBounds.right.value - rootBounds.left.value
        val rootHeight = rootBounds.bottom.value - rootBounds.top.value
        val scaleX = width / rootWidth
        val scaleY = height / rootHeight
        val canvasWidth = canvasBounds.right.value - canvasBounds.left.value
        val canvasLeft = canvasBounds.left.value - rootBounds.left.value
        val left = (canvasLeft + canvasWidth * (if (nearStart) 0.005f else 0.82f)) * scaleX
        val right = (canvasLeft + canvasWidth * (if (nearStart) 0.025f else 0.98f)) * scaleX
        val top = (canvasBounds.bottom.value - rootBounds.top.value - 3f) * scaleY
        val extraHeight = if (nearStart) 3f else 25f
        val bottom = (canvasBounds.bottom.value - rootBounds.top.value + extraHeight) * scaleY
        val matchingRows = buildList {
            for (y in top.toInt().coerceAtLeast(0)..bottom.toInt().coerceAtMost(height - 1)) {
                for (x in left.toInt().coerceAtLeast(0)..right.toInt().coerceAtMost(width - 1)) {
                    val pixel = pixels[x, y]
                    if (pixel.red > 0.55f && pixel.green < 0.5f && pixel.blue < 0.4f &&
                        pixel.red - pixel.green > 0.18f
                    ) {
                        add(y.toFloat())
                    }
                }
            }
        }
        return matchingRows.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }
}
