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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unisplit.presentation.uifidelity.components.StitchDarkChoice
import com.unisplit.presentation.uifidelity.components.WarmPrimaryButton
import com.unisplit.presentation.uifidelity.components.WarmScreenTransition
import com.unisplit.presentation.uifidelity.components.WarmSkeletonDashboard
import com.unisplit.presentation.uifidelity.components.WarmStateOverlay
import com.unisplit.presentation.uifidelity.components.WarmToastBanner
import com.unisplit.presentation.uifidelity.model.FidelityCategoryUi
import com.unisplit.presentation.uifidelity.model.FidelityCorrectionUi
import com.unisplit.presentation.uifidelity.model.FidelityDashboardSummaryUi
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseItemUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseRevisionUi
import com.unisplit.presentation.uifidelity.model.FidelityExpenseShareUi
import com.unisplit.presentation.uifidelity.model.FidelityHouseholdUi
import com.unisplit.presentation.uifidelity.model.FidelityLanguage
import com.unisplit.presentation.uifidelity.model.FidelityMemberItem
import com.unisplit.presentation.uifidelity.model.FidelityRoute
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import com.unisplit.presentation.uifidelity.model.FidelityThemeMode
import com.unisplit.presentation.uifidelity.model.FidelityToast
import com.unisplit.presentation.uifidelity.model.FidelityToastType
import com.unisplit.presentation.uifidelity.model.UiOverlayState
import com.unisplit.presentation.uifidelity.screens.CreateHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DashboardFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.DebtsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseDetailFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ExpenseFormUiState
import com.unisplit.presentation.uifidelity.screens.ExpensesListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.HouseholdManageFidelityScreen
import com.unisplit.presentation.uifidelity.screens.JoinHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NoHouseholdFidelityScreen
import com.unisplit.presentation.uifidelity.screens.NotificationsFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentCorrectionFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentsListFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ProfileFidelityScreen
import com.unisplit.presentation.uifidelity.screens.ReportsFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI, real Arabic RTL locale, 393x852 dp reference viewport, and animation keyframe
 * verification suite for T09 UI Fidelity screens. Strictly calls setContent once per test.
 */
@RunWith(AndroidJUnit4::class)
class UiFidelityScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun darkFormChoicePassesSelectedIdBackToExistingAction() {
        val selection = mutableStateOf("member-a")
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = true) {
                StitchDarkChoice(
                    options = listOf("member-a" to "Member A", "member-b" to "Member B"),
                    selectedId = selection.value,
                    placeholder = "Choose member",
                    onSelect = { selection.value = it }
                )
            }
        }
        composeRule.onNodeWithText("Member A").performClick()
        composeRule.onNodeWithText("Member B").performClick()
        composeRule.onNodeWithText("Member B").assertIsDisplayed()
        assertEquals("member-b", selection.value)
    }

    private fun saveMediaStorePng(
        fileName: String,
        node: SemanticsNodeInteraction = composeRule.onRoot()
    ): Pair<Int, Int> {
        require(fileName.matches(Regex("[a-z0-9-]+\\.png")))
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
        return dimensions
    }

    @Composable
    private fun WithRealLocale(languageTag: String, content: @Composable () -> Unit) {
        val baseContext = LocalContext.current
        val baseConfig = LocalConfiguration.current
        val (localizedContext, localizedConfig) = remember(languageTag, baseContext, baseConfig) {
            val locale = Locale.forLanguageTag(languageTag)
            val config = Configuration(baseConfig).apply {
                setLocale(locale)
                setLayoutDirection(locale)
            }
            baseContext.createConfigurationContext(config) to config
        }
        CompositionLocalProvider(
            LocalContext provides localizedContext,
            LocalConfiguration provides localizedConfig,
            content = content
        )
    }

    private fun captureLightAndDark(
        baseName: String,
        includeArabicRtlLight: Boolean = false,
        onVerifyArabicRtl: (() -> Unit)? = null,
        content: @Composable (isDark: Boolean, isArabicRtl: Boolean) -> Unit
    ) {
        var darkTheme by mutableStateOf(false)
        var isArabicRtl by mutableStateOf(false)
        composeRule.setContent {
            val tag = if (isArabicRtl) "ar" else "en"
            WithRealLocale(tag) {
                UniSplitFidelityTheme(darkTheme = darkTheme, isRtl = isArabicRtl) {
                    content(darkTheme, isArabicRtl)
                }
            }
        }
        composeRule.waitForIdle()
        saveMediaStorePng("$baseName-light.png")

        composeRule.runOnIdle { darkTheme = true }
        composeRule.waitForIdle()
        saveMediaStorePng("$baseName-dark.png")

        if (includeArabicRtlLight) {
            composeRule.runOnIdle {
                darkTheme = false
                isArabicRtl = true
            }
            composeRule.waitForIdle()
            onVerifyArabicRtl?.invoke()
            saveMediaStorePng("$baseName-ar-rtl-light.png")
        }
    }

    @Test
    fun capturesNoHouseholdLightAndDark() {
        captureLightAndDark("house-none") { _, _ ->
            NoHouseholdFidelityScreen("MA", {}, {}, {})
        }
    }

    @Test
    fun capturesCreateHouseholdLightAndDark() {
        captureLightAndDark("house-create") { _, _ ->
            CreateHouseholdFidelityScreen(
                householdName = "House 4B",
                isSubmitting = false,
                onHouseholdNameChanged = {},
                onBack = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesJoinHouseholdLightAndDark() {
        captureLightAndDark("house-join") { _, _ ->
            JoinHouseholdFidelityScreen(
                invitationToken = "a".repeat(16),
                isSubmitting = false,
                onTokenChanged = {},
                onBack = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesHouseholdManageLightAndDark() {
        val household = FidelityHouseholdUi(
            householdId = "h1",
            name = "House 1",
            currentMemberId = "m1",
            isCurrentUserOwner = true,
            createdDateLabel = "2026-12-01",
            activeInviteCode = null,
            members = sampleMembers(isArabic = false)
        )
        captureLightAndDark("house-manage") { _, _ ->
            HouseholdManageFidelityScreen(household, false, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun capturesDashboardLightDarkRealArabicRtlAndCallback() {
        var addExpenseClicked = false
        captureLightAndDark(
            baseName = "dashboard",
            includeArabicRtlLight = true,
            onVerifyArabicRtl = {
                composeRule.onNodeWithText("الرصيد الصافي").assertIsDisplayed()
                composeRule.onNodeWithText("إضافة مصروف").assertIsDisplayed()
                composeRule.onNodeWithText("Net Balance").assertDoesNotExist()
                composeRule.onNodeWithText("Add Expense").assertDoesNotExist()
            }
        ) { _, isArabic ->
            val summary = FidelityDashboardSummaryUi(
                currentUserDisplayName = if (isArabic) "عضو أ" else "Member A",
                netBalanceMinor = 125000L,
                totalDebtMinor = 45000L,
                totalReceivableMinor = 170000L,
                monthlyHouseTotalMinor = 420000L,
                myShareMinor = 140000L,
                pendingPaymentsCount = 1,
                unreadNotificationsCount = 2
            )
            DashboardFidelityScreen(
                householdName = if (isArabic) "شقة الحرم 4B" else "House 1",
                summary = summary,
                recentExpenses = listOf(sampleExpense(isArabic)),
                onOpenHouseholdManage = {},
                onOpenNotifications = {},
                onOpenDebtsOwe = {},
                onOpenDebtsOwed = {},
                onOpenRecordPayment = {},
                onOpenPayments = {},
                onOpenAllExpenses = {},
                onOpenExpenseDetail = {},
                onOpenAddExpense = { addExpenseClicked = true },
                onNavigateTab = {}
            )
        }
        composeRule.onNodeWithText("إضافة مصروف").performClick()
        assertTrue(addExpenseClicked)
    }

    @Test
    fun capturesDashboardAtReference393x852DpViewport() {
        val summary = FidelityDashboardSummaryUi(
            currentUserDisplayName = "Member A",
            netBalanceMinor = 125000L,
            totalDebtMinor = 45000L,
            totalReceivableMinor = 170000L,
            monthlyHouseTotalMinor = 420000L,
            myShareMinor = 140000L,
            pendingPaymentsCount = 1,
            unreadNotificationsCount = 2
        )
        var measuredWidthPx = 0
        var measuredHeightPx = 0
        var measuredDensity = 0f
        composeRule.setContent {
            WithRealLocale("en") {
                CompositionLocalProvider(
                    LocalDensity provides Density(density = 2f, fontScale = 1f)
                ) {
                    UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopStart
                        ) {
                            val activeDensity = LocalDensity.current.density
                            Box(
                                modifier = Modifier
                                    .requiredSize(width = 393.dp, height = 852.dp)
                                    .testTag("ref.viewport.393x852")
                                    .onGloballyPositioned { coords ->
                                        measuredWidthPx = coords.size.width
                                        measuredHeightPx = coords.size.height
                                        measuredDensity = activeDensity
                                    }
                            ) {
                                DashboardFidelityScreen(
                                    householdName = "House 1",
                                    summary = summary,
                                    recentExpenses = listOf(sampleExpense(isArabic = false)),
                                    onOpenHouseholdManage = {},
                                    onOpenNotifications = {},
                                    onOpenDebtsOwe = {},
                                    onOpenDebtsOwed = {},
                                    onOpenRecordPayment = {},
                                    onOpenPayments = {},
                                    onOpenAllExpenses = {},
                                    onOpenExpenseDetail = {},
                                    onOpenAddExpense = {},
                                    onNavigateTab = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(2f, measuredDensity)
        assertEquals(786, measuredWidthPx)
        assertEquals(1704, measuredHeightPx)
        val (pngW, pngH) = saveMediaStorePng(
            "dashboard-ref-393x852-light.png",
            composeRule.onNodeWithTag("ref.viewport.393x852")
        )
        assertEquals(786, pngW)
        assertEquals(1704, pngH)
    }

    @Test
    fun capturesExpensesListLightAndDark() {
        captureLightAndDark("expenses-list") { _, _ ->
            ExpensesListFidelityScreen(
                periodLabel = "2026-12",
                categories = sampleCategories(isArabic = false),
                selectedCategoryCode = "all",
                expenses = listOf(sampleExpense(isArabic = false)),
                onSelectCategory = {},
                onOpenExpenseDetail = {},
                onOpenAddExpense = {},
                onNavigateTab = {}
            )
        }
    }

    @Test
    fun capturesExpenseFormLightDarkAndRealArabicRtl() {
        captureLightAndDark(
            baseName = "expense-form",
            includeArabicRtlLight = true,
            onVerifyArabicRtl = {
                composeRule.onNodeWithText("إضافة مصروف جديد").assertIsDisplayed()
                composeRule.onNodeWithText("حفظ المصروف").assertIsDisplayed()
                composeRule.onNodeWithText("Add New Expense").assertDoesNotExist()
            }
        ) { _, isArabic ->
            ExpenseFormFidelityScreen(
                form = ExpenseFormUiState(
                    title = if (isArabic) "مشتريات البقالة" else "Groceries",
                    amountInput = "120,00",
                    dateIso = "2026-12-16",
                    payerMemberId = "m1",
                    categoryId = "c1",
                    selectedParticipantIds = setOf("m1", "m2")
                ),
                categories = sampleCategories(isArabic),
                members = sampleMembers(isArabic),
                onBack = {},
                onTitleChanged = {},
                onAmountChanged = {},
                onPayerChanged = {},
                onCategoryChanged = {},
                onSplitModeChanged = {},
                onParticipantToggled = {},
                onCustomAmountChanged = { _, _ -> },
                onEditReasonChanged = {},
                onSave = {}
            )
        }
    }

    @Test
    fun capturesExpenseDetailLightAndDark() {
        captureLightAndDark("expense-detail") { _, _ ->
            ExpenseDetailFidelityScreen(sampleExpense(isArabic = false), {}, {})
        }
    }

    @Test
    fun capturesDebtsListLightDarkAndRealArabicRtl() {
        captureLightAndDark(
            baseName = "debts-list",
            includeArabicRtlLight = true,
            onVerifyArabicRtl = {
                composeRule.onNodeWithText("من أدين لهم").assertIsDisplayed()
                composeRule.onNodeWithText("Who I Owe").assertDoesNotExist()
            }
        ) { _, isArabic ->
            DebtsListFidelityScreen(true, listOf(sampleDebt(isArabic)), {}, {}, {})
        }
    }

    @Test
    fun capturesDebtDetailLightAndDark() {
        captureLightAndDark("debt-detail") { _, _ ->
            DebtDetailFidelityScreen(sampleDebt(isArabic = false), {}, {})
        }
    }

    @Test
    fun capturesPaymentsListLightAndDark() {
        val settlement = FidelitySettlementUi(
            settlementId = "s1",
            payerMemberId = "m1",
            payerName = "Member A",
            receiverMemberId = "m2",
            receiverName = "Member B",
            amountMinor = 10000L,
            dateLabel = "2026-12-16",
            status = FidelitySettlementStatus.PENDING,
            reason = "Partial payment",
            isCurrentUserReceiver = false,
            isCurrentUserPayer = true
        )
        captureLightAndDark("payments-list") { _, _ ->
            PaymentsListFidelityScreen(listOf(settlement), false, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    fun capturesPaymentFormLightAndDark() {
        captureLightAndDark("payment-form") { _, _ ->
            PaymentFormFidelityScreen(
                creditors = listOf(sampleDebt(isArabic = false)),
                selectedCreditorId = "m2",
                isFullPayment = true,
                amountInput = "350,00",
                note = "",
                isSubmitting = false,
                onBack = {},
                onSelectCreditor = {},
                onModeChanged = {},
                onAmountChanged = {},
                onNoteChanged = {},
                onSubmit = {}
            )
        }
    }

    @Test
    fun capturesPaymentCorrectionLightAndDark() {
        val correction = FidelityCorrectionUi(
            settlementId = "s2",
            payerName = "Member A",
            receiverName = "Member B",
            originalAmountMinor = 35000L,
            dateLabel = "2026-12-16",
            reason = "Duplicate record",
            receiverApproved = true,
            debtorApproved = false,
            canSubmit = false
        )
        captureLightAndDark("payment-correction") { _, _ ->
            PaymentCorrectionFidelityScreen(correction, false, {}, {}, {})
        }
    }

    @Test
    fun capturesReportsLightAndDark() {
        captureLightAndDark("reports") { _, _ ->
            ReportsFidelityScreen(emptyList(), null, {}, {})
        }
    }

    @Test
    fun capturesNotificationsLightAndDark() {
        captureLightAndDark("notifications") { _, _ ->
            NotificationsFidelityScreen(emptyList(), {}, null, {})
        }
    }

    @Test
    fun capturesProfileLightDarkAndRealArabicRtl() {
        captureLightAndDark(
            baseName = "profile",
            includeArabicRtlLight = true,
            onVerifyArabicRtl = {
                composeRule.onNodeWithText("اللغة").assertIsDisplayed()
                composeRule.onNodeWithText("المظهر").assertIsDisplayed()
                composeRule.onNodeWithText("Language").assertDoesNotExist()
            }
        ) { isDark, isArabic ->
            ProfileFidelityScreen(
                displayName = if (isArabic) "عضو أ" else "Member A",
                email = "member@example.test",
                activeLanguage = if (isArabic) FidelityLanguage.AR else FidelityLanguage.TR,
                activeTheme = if (isDark) FidelityThemeMode.DARK else FidelityThemeMode.LIGHT,
                onSelectLanguage = {},
                onSelectTheme = {},
                onSignOut = {},
                onNavigateTab = {}
            )
        }
    }

    @Test
    fun capturesSkeletonShimmerStartMidEndAndDarkFrames() {
        composeRule.mainClock.autoAdvance = false
        var darkTheme by mutableStateOf(false)
        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = darkTheme) {
                WarmSkeletonDashboard()
            }
        }
        composeRule.mainClock.advanceTimeBy(16L)
        saveMediaStorePng("skeleton-start.png")

        composeRule.mainClock.advanceTimeBy(450L)
        saveMediaStorePng("skeleton-mid.png")

        composeRule.mainClock.advanceTimeBy(550L)
        saveMediaStorePng("skeleton-end.png")

        darkTheme = true
        composeRule.mainClock.advanceTimeBy(350L)
        saveMediaStorePng("skeleton-dark.png")
    }

    @Test
    fun capturesToastEnterMidAndAutoDismissAnimationFrames() {
        composeRule.mainClock.autoAdvance = false
        var toast by mutableStateOf<FidelityToast?>(null)
        composeRule.setContent {
            WithRealLocale("en") {
                UniSplitFidelityTheme(darkTheme = false) {
                    Box(Modifier.fillMaxSize()) {
                        NotificationsFidelityScreen(emptyList(), {}, null, {})
                        WarmToastBanner(
                            toast = toast,
                            onDismiss = { toast = null },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(16L)
        saveMediaStorePng("anim-toast-start.png")

        toast = FidelityToast(1L, "Saved successfully", FidelityToastType.SUCCESS)
        composeRule.mainClock.advanceTimeBy(90L)
        saveMediaStorePng("anim-toast-mid.png")

        composeRule.mainClock.advanceTimeBy(260L)
        composeRule.onNodeWithText("Saved successfully").assertIsDisplayed()
        saveMediaStorePng("anim-toast-end.png")

        // Toast auto-dismiss exit animation: 3200ms timer triggers exit -> mid (~80ms) -> end (dismissed)
        saveMediaStorePng("anim-toast-exit-start.png")
        composeRule.mainClock.advanceTimeBy(2_912L)
        saveMediaStorePng("anim-toast-exit-mid.png")

        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.onNodeWithText("Saved successfully").assertDoesNotExist()
        saveMediaStorePng("anim-toast-exit-end.png")
    }

    @Test
    fun capturesScreenTransitionFadeSlideStartMidAndEndFrames() {
        composeRule.mainClock.autoAdvance = false
        var activeRoute by mutableStateOf(FidelityRoute.REPORTS)
        composeRule.setContent {
            WithRealLocale("en") {
                UniSplitFidelityTheme(darkTheme = false) {
                    WarmScreenTransition(targetRoute = activeRoute) { route ->
                        if (route == FidelityRoute.REPORTS) {
                            WarmStateOverlay(state = UiOverlayState.OFFLINE, onPrimaryAction = {})
                        } else {
                            NotificationsFidelityScreen(emptyList(), {}, null, {})
                        }
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(16L)
        saveMediaStorePng("anim-transition-start.png")

        activeRoute = FidelityRoute.NOTIFICATIONS
        composeRule.mainClock.advanceTimeBy(110L)
        saveMediaStorePng("anim-transition-mid.png")

        composeRule.mainClock.advanceTimeBy(220L)
        composeRule.onNodeWithText("Notifications").assertIsDisplayed()
        saveMediaStorePng("anim-transition-end.png")
    }

    @Test
    fun capturesSpringPressIdleAndPressedFrames() {
        composeRule.mainClock.autoAdvance = false
        var clicked = false
        composeRule.setContent {
            WithRealLocale("en") {
                UniSplitFidelityTheme(darkTheme = false) {
                    Box(
                        Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        WarmPrimaryButton(
                            text = "Confirm Action",
                            onClick = { clicked = true }
                        )
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(16L)
        saveMediaStorePng("anim-spring-idle.png")

        composeRule.onNodeWithText("Confirm Action").performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(120L)
        saveMediaStorePng("anim-spring-pressed.png")

        composeRule.onNodeWithText("Confirm Action").performTouchInput { up() }
        composeRule.mainClock.advanceTimeBy(120L)
        assertTrue(clicked)
    }

    private fun sampleMembers(isArabic: Boolean) = listOf(
        FidelityMemberItem("m1", if (isArabic) "عضو أ" else "Member A", true),
        FidelityMemberItem("m2", if (isArabic) "عضو ب" else "Member B", false)
    )

    private fun sampleCategories(isArabic: Boolean) = listOf(
        FidelityCategoryUi("c1", "market", if (isArabic) "البقالة" else "Market"),
        FidelityCategoryUi("c2", "bills", if (isArabic) "الفواتير" else "Bills"),
        FidelityCategoryUi("c3", "rent", if (isArabic) "الإيجار" else "Rent")
    )

    private fun sampleDebt(isArabic: Boolean) = FidelityDebtPairUi(
        otherMemberId = "m2",
        otherName = if (isArabic) "عضو ب" else "Member B",
        iOwe = true,
        totalAmountMinor = 45000L,
        rolloverMinor = 0L,
        pendingReservedMinor = 10000L,
        payableMinor = 35000L,
        note = if (isArabic) "الرصيد الصافي" else "Net balance"
    )

    private fun sampleExpense(isArabic: Boolean) = FidelityExpenseItemUi(
        expenseId = "exp-1",
        title = if (isArabic) "مشتريات البقالة" else "Groceries",
        categoryCode = "market",
        categoryLabel = if (isArabic) "البقالة" else "Market",
        amountMinor = 120000L,
        payerMemberId = "m1",
        payerName = if (isArabic) "عضو أ" else "Member A",
        dateLabel = "2026-12-16",
        isCreator = true,
        isCancelled = false,
        shares = listOf(
            FidelityExpenseShareUi("m1", if (isArabic) "عضو أ" else "Member A", 60000L),
            FidelityExpenseShareUi("m2", if (isArabic) "عضو ب" else "Member B", 60000L)
        ),
        revisions = listOf(
            FidelityExpenseRevisionUi(
                actionLabel = if (isArabic) "تم الإنشاء" else "Created",
                actorName = if (isArabic) "عضو أ" else "Member A",
                dateLabel = "2026-12-16"
            )
        )
    )
}
