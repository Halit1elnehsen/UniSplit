@file:Suppress(
    "FunctionNaming",
    "LongMethod",
    "MagicNumber",
    "TooManyFunctions",
    "ktlint:standard:function-naming"
)

package com.unisplit.presentation.uifidelity

import android.content.ContentValues
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.domain.auth.AuthState
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.presentation.auth.AuthFormMode
import com.unisplit.presentation.auth.AuthScreen
import com.unisplit.presentation.auth.AuthScreenActions
import com.unisplit.presentation.auth.AuthUiState
import com.unisplit.presentation.branding.BrandSplashOverlay
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.designsystem.UniSplitTheme
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import com.unisplit.presentation.uifidelity.model.FidelityCorrectionUi
import com.unisplit.presentation.uifidelity.screens.PaymentCorrectionFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Integrated navigation flow & 425x884 reference-aspect-ratio (850x1768 px at 2x density)
 * screenshot verification suite for T09-UI-REAL-DEVICE-R02.
 */
@RunWith(AndroidJUnit4::class)
class FidelityReferenceFlowScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun integratedAuthLoginSignUpAndDarkHeroCaptureAtReferenceRatio() {
        withTurkishDefaultLocale {
            val darkTheme = mutableStateOf(false)
            val authState = mutableStateOf(
                AuthUiState(authState = AuthState.Unauthenticated)
            )
            composeRule.setContent {
                ReferenceViewport425x884 {
                    UniSplitTheme(darkTheme = darkTheme.value) {
                        AuthScreen(
                            state = authState.value,
                            actions = authActions(
                                onModeChanged = { mode ->
                                    authState.value = authState.value.copy(mode = mode)
                                }
                            ),
                            isDarkTheme = darkTheme.value,
                            onToggleTheme = { darkTheme.value = !darkTheme.value }
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            saveReferencePng("ref425-01-auth-light.png")

            composeRule.runOnIdle { darkTheme.value = true }
            composeRule.waitForIdle()
            saveReferencePng("ref425-01-auth-dark.png")
            composeRule.onNodeWithTag("auth.tab.signUp").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-03-signup-dark.png")
            composeRule.onNodeWithTag("auth.tab.signIn").performClick()

            composeRule.runOnIdle { darkTheme.value = false }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("auth.tab.signUp").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("auth.name").assertIsDisplayed()
            saveReferencePng("ref425-03-signup-light.png")
        }
    }

    @Test
    fun integratedOtpScreenCaptureAtReferenceRatio() {
        withTurkishDefaultLocale {
            val darkTheme = mutableStateOf(false)
            composeRule.setContent {
                ReferenceViewport425x884 {
                    UniSplitTheme(darkTheme = darkTheme.value) {
                        AuthScreen(
                            state = AuthUiState(
                                authState = AuthState.AwaitingEmailVerification(
                                    "student@example.invalid"
                                ),
                                verificationCode = "583104",
                                resendCooldownSeconds = 0
                            ),
                            actions = authActions(),
                            isDarkTheme = darkTheme.value
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("auth.otp.title").assertIsDisplayed()
            saveReferencePng("ref425-02-otp-light.png")

            composeRule.runOnIdle { darkTheme.value = true }
            composeRule.waitForIdle()
            saveReferencePng("ref425-02-otp-dark.png")
        }
    }

    @Test
    fun integratedNoHouseholdNavigationFlowCaptureAtReferenceRatio() =
        captureNoHouseholdFlow(dark = false)

    @Test
    fun integratedNoHouseholdNavigationFlowDarkCaptureAtReferenceRatio() =
        captureNoHouseholdFlow(dark = true)

    private fun captureNoHouseholdFlow(dark: Boolean) {
        val theme = if (dark) "dark" else "light"
        withTurkishDefaultLocale {
            val state = mutableStateOf(
                DashboardUiState(userId = "member-a", userEmail = "student@example.invalid")
            )
            composeRule.setContent {
                ReferenceViewport425x884 {
                    FidelityApplication(
                        state = state.value,
                        actions = dashboardActions(),
                        isDarkTheme = dark,
                        onToggleTheme = {},
                        onSignOut = {}
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Yeni Ev Oluştur").assertIsDisplayed()
            saveReferencePng("ref425-04-house-none-$theme.png")

            composeRule.onNodeWithText("Yeni Ev Oluştur").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-05-house-create-$theme.png")

            composeRule.onNodeWithText("Geri").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Davet Bağlantısıyla Katıl").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-06-house-join-$theme.png")
        }
    }

    @Test
    fun integratedAuthenticatedHouseholdFlowCaptureAtReferenceRatio() =
        captureAuthenticatedHouseholdFlow(dark = false)

    @Test
    fun integratedAuthenticatedHouseholdFlowDarkCaptureAtReferenceRatio() =
        captureAuthenticatedHouseholdFlow(dark = true)

    private fun captureAuthenticatedHouseholdFlow(dark: Boolean) {
        val theme = if (dark) "dark" else "light"
        withTurkishDefaultLocale {
            val darkTheme = mutableStateOf(dark)
            val state = mutableStateOf(populatedHouseholdState())
            composeRule.setContent {
                ReferenceViewport425x884 {
                    FidelityApplication(
                        state = state.value,
                        actions = dashboardActions(
                            onPreparePayment = { creditorId ->
                                state.value = state.value.copy(
                                    selectedCreditorMemberId = creditorId,
                                    paymentAmount = "120.00",
                                    availablePaymentMinor = 12_000L
                                )
                            }
                        ),
                        isDarkTheme = darkTheme.value,
                        onToggleTheme = { darkTheme.value = !darkTheme.value },
                        onSignOut = {}
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("-320,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("320,00 ₺").assertIsDisplayed()
            saveReferencePng("ref425-08-dashboard-$theme.png")

            // Navigate to Household Manage via real household header click
            composeRule.onNodeWithText("Kampüs 4B Daire").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-07-house-manage-$theme.png")
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            // Navigate to Expenses tab -> Expense Detail -> Add Expense
            composeRule.onNodeWithText("Giderler").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-09-expenses-$theme.png")

            composeRule.onNodeWithText("Haftalık Market Alışverişi").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-11-expense-detail-$theme.png")
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithText("Gider Ekle").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-10-expense-add-$theme.png")
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            // Navigate to Debts tab -> Debt Detail (320 TL total / 200 TL pending / 120 TL payable)
            composeRule.onNodeWithText("Borçlar").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("320,00 ₺").assertIsDisplayed()
            saveReferencePng("ref425-12-debts-$theme.png")
            if (dark) {
                composeRule.onNodeWithText("Kimden Alacağım Var").performClick()
                composeRule.onNodeWithText("Açık Borcun Bulunmuyor").assertIsDisplayed()
                saveReferencePng("ref425-12-debts-empty-dark.png")
                composeRule.onNodeWithText("Kime Borçluyum").performClick()
            }

            composeRule.onNodeWithText("Selin Demir").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("320,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("200,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("120,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("Ödeme Kaydı Oluştur").assertIsDisplayed()
            saveReferencePng("ref425-13-debt-detail-$theme.png")
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            // Navigate to Dashboard -> Payments -> Payment Form (consistent 320 / 200 / 120 TL)
            composeRule.onNodeWithText("Ana Sayfa").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Bekleyen Ödeme Talepleri").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("200,00 ₺").assertIsDisplayed()
            saveReferencePng("ref425-14-payments-$theme.png")

            composeRule.onNodeWithText("+ Kaydet").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("320,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("200,00 ₺").assertIsDisplayed()
            composeRule.onNodeWithText("120,00 ₺").assertIsDisplayed()
            saveReferencePng("ref425-15-payment-add-$theme.png")
            // PaymentForm onBack returns to Payments, then back once more to Dashboard
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            // Navigate to Reports (T10 honest unavailable state)
            composeRule.onNodeWithText("Raporlar").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-17-reports-$theme.png")

            // Navigate to Notifications via Bell (real NotificationsFidelityScreen empty state)
            composeRule.onNodeWithText("Ana Sayfa").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Bildirimler").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Henüz Bildirim Yok").assertIsDisplayed()
            saveReferencePng("ref425-18-notifications-$theme.png")
            composeRule.onNodeWithContentDescription("Geri").performClick()
            composeRule.waitForIdle()

            // Navigate to Profile tab
            composeRule.onNodeWithText("Profil").performClick()
            composeRule.waitForIdle()
            saveReferencePng("ref425-19-profile-$theme.png")
        }
    }

    @Test
    fun standalonePaymentCorrectionCaptureAtReferenceRatio() =
        capturePaymentCorrection(dark = false)

    @Test
    fun standalonePaymentCorrectionDarkCaptureAtReferenceRatio() =
        capturePaymentCorrection(dark = true)

    private fun capturePaymentCorrection(dark: Boolean) {
        val theme = if (dark) "dark" else "light"
        withTurkishDefaultLocale {
            composeRule.setContent {
                ReferenceViewport425x884 {
                    UniSplitFidelityTheme(darkTheme = dark) {
                        PaymentCorrectionFidelityScreen(
                            correction = FidelityCorrectionUi(
                                settlementId = "set-1",
                                payerName = "Zeynep Arslan",
                                receiverName = "Emre Kaya",
                                originalAmountMinor = 350_000L,
                                dateLabel = "08 Ara 2026, 13:10",
                                reason = "Kira payı mahsuplaşması güncellendi",
                                receiverApproved = true,
                                debtorApproved = false,
                                canSubmit = false
                            ),
                            isSubmitting = false,
                            onReasonChanged = {},
                            onBack = {},
                            onApproveReversal = {}
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            saveReferencePng("ref425-16-payment-correction-$theme.png")
        }
    }

    @Test
    fun darkBrandedSplashCaptureAtReferenceRatio() {
        withTurkishDefaultLocale {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                ReferenceViewport425x884 { BrandSplashOverlay(isDarkTheme = true, onFinished = {}) }
            }
            composeRule.mainClock.advanceTimeBy(416)
            composeRule.onNodeWithText("Ortak ev, ortak düzen", useUnmergedTree = true)
                .assertIsDisplayed()
            saveReferencePng("ref425-20-splash-dark.png")
        }
    }

    @Composable
    private fun ReferenceViewport425x884(content: @Composable () -> Unit) {
        val baseContext = LocalContext.current
        val baseConfig = LocalConfiguration.current
        val (trContext, trConfig) = remember(baseContext, baseConfig) {
            val locale = Locale.forLanguageTag("tr")
            val config = Configuration(baseConfig).apply {
                setLocale(locale)
                setLayoutDirection(locale)
            }
            baseContext.createConfigurationContext(config) to config
        }
        CompositionLocalProvider(
            LocalContext provides trContext,
            LocalConfiguration provides trConfig,
            LocalDensity provides Density(density = 2.0f, fontScale = 1.0f)
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .requiredSize(width = 425.dp, height = 884.dp)
                        .testTag("ref425-viewport")
                ) {
                    content()
                }
            }
        }
    }

    private fun assertUnavailableTextIsReadable() {
        val pixels = composeRule.onNodeWithTag("fidelity-unavailable-message")
            .captureToImage().toPixelMap()
        val containsLightText = (0 until pixels.height).any { y ->
            (0 until pixels.width).any { x -> pixels[x, y].luminance() > 0.75f }
        }
        assertTrue("Unavailable screen text must be legible in dark mode", containsLightText)
    }

    private fun saveReferencePng(fileName: String) {
        val node: SemanticsNodeInteraction = composeRule.onNodeWithTag("ref425-viewport")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/UniSplit Fidelity CI"
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        )
        val bitmap = node.captureToImage().asAndroidBitmap()
        val dimensions = bitmap.width to bitmap.height
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            check(resolver.update(uri, ready, null, null) == 1)
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        } finally {
            bitmap.recycle()
        }
        assertEquals(850 to 1768, dimensions)
    }

    private fun withTurkishDefaultLocale(block: () -> Unit) {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr"))
        try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun populatedHouseholdState(): DashboardUiState {
        val rev1 = ExpenseRevision(
            revisionId = "rev-1",
            version = 1,
            payerMemberId = "member-b",
            amount = MinorAmount(164_000L),
            categoryId = "cat-market",
            expenseDateIso = "2026-12-15",
            description = "Haftalık Market Alışverişi",
            reason = "Gider oluşturuldu",
            changedByMemberId = "member-b",
            status = "active",
            createdAt = "2026-12-15T18:42:00Z",
            splits = listOf(
                ExpenseSplit("member-a", MinorAmount(82_000L)),
                ExpenseSplit("member-b", MinorAmount(82_000L))
            )
        )
        return DashboardUiState(
            userId = "user-a",
            userEmail = "student@example.invalid",
            household = HouseholdSnapshot(
                householdId = "house-1",
                currentMemberId = "member-a",
                name = "Kampüs 4B Daire",
                members = listOf(
                    HouseholdMember("member-a", "Emre Kaya", "owner"),
                    HouseholdMember("member-b", "Selin Demir", "member")
                )
            ),
            activeInvitationCode = "UNI-4B92-K8X",
            categories = listOf(
                ExpenseCategory("cat-market", "market", "Market"),
                ExpenseCategory("cat-bills", "bills", "Faturalar"),
                ExpenseCategory("cat-rent", "rent", "Kira")
            ),
            expenses = listOf(
                ExpenseSummary(
                    expenseId = "exp-1",
                    createdByMemberId = "member-b",
                    createdAt = "2026-12-15T18:42:00Z",
                    revisionCount = 1,
                    currentRevision = rev1
                )
            ),
            expenseRevisionHistory = mapOf("exp-1" to listOf(rev1)),
            balance = HouseholdBalance(
                householdId = "house-1",
                pairs = listOf(
                    BalancePair("member-a", "member-b", MinorAmount(32_000L))
                ),
                members = listOf(
                    MemberBalance("member-a", -32_000L),
                    MemberBalance("member-b", 32_000L)
                )
            ),
            periodBalance = HouseholdPeriodBalance(
                householdId = "house-1",
                period = BalancePeriod(2026, 12),
                pairs = emptyList(),
                members = emptyList()
            ),
            settlements = listOf(
                SettlementRecord(
                    settlementId = "set-pending",
                    payerMemberId = "member-a",
                    receiverMemberId = "member-b",
                    amount = MinorAmount(20_000L),
                    status = "pending"
                )
            ),
            expenseCategoryId = "cat-market",
            expensePayerMemberId = "member-a",
            expenseParticipantIds = setOf("member-a", "member-b"),
            expenseAmount = "400",
            selectedCreditorMemberId = "member-b",
            paymentAmount = "120.00",
            availablePaymentMinor = 12_000L
        )
    }

    private fun authActions(onModeChanged: (AuthFormMode) -> Unit = {}) = AuthScreenActions(
        onModeChanged = onModeChanged,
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

    private fun dashboardActions(onPreparePayment: (String) -> Unit = {}) = DashboardActions(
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
        onPreparePayment = onPreparePayment,
        onPaymentAmountChanged = {},
        onPaymentReasonChanged = {},
        onRequestPayment = {},
        onConfirmPayment = {},
        onRejectPayment = {},
        onCancelPayment = {}
    )
}
