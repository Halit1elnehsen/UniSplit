package com.unisplit.presentation.expense

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.presentation.dashboard.DashboardActions
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.dashboard.ReceiptDraft
import com.unisplit.presentation.uifidelity.integration.FidelityApplication
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RecreationHolderViewModel(val savedStateHandle: SavedStateHandle) : ViewModel()

class ExpenseReceiptLifecycleUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val household = HouseholdSnapshot(
        householdId = "h1",
        currentMemberId = "m1",
        name = "Evimiz",
        members = listOf(
            HouseholdMember("m1", "Ali", "owner"),
            HouseholdMember("m2", "Veli", "member")
        )
    )

    @Test
    fun realActivityRecreatePreservesDraftStoreCameraUriRouteAndReceiptPreview() {
        val sampleJpeg = createTinyJpegBytes()
        var activityBefore: ComponentActivity? = null
        var draftFilePath = ""

        rule.activityRule.scenario.onActivity { activity ->
            activityBefore = activity
            val holder = ViewModelProvider(activity)[RecreationHolderViewModel::class.java]
            val store = ExpenseFormDraftStore(holder.savedStateHandle)
            draftFilePath = ReceiptImageProcessor.persistDraftReceipt(activity, sampleJpeg)!!
            val state = DashboardUiState(
                userId = "u1",
                userEmail = "ali@example.edu",
                household = household,
                categories = listOf(ExpenseCategory("cat-1", "food", "Market")),
                expenseAmount = "210.25",
                expenseDescription = "Eczane",
                expenseCategoryId = "cat-1",
                expensePayerMemberId = "m1",
                expenseParticipantIds = setOf("m1", "m2"),
                pendingReceipt = ReceiptDraft(id = 7L, bytes = sampleJpeg)
            )
            store.saveBackStackNames(listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"))
            store.saveDraft("u1", "form-token-1", state, draftFilePath)
            store.savePendingPickSession("u1", "form-token-1", "content://unisplit/cam/1.jpg")
        }

        // Trigger real Android Activity recreation (onSaveInstanceState -> onDestroy -> onCreate)
        rule.activityRule.scenario.recreate()

        var activityAfter: ComponentActivity? = null
        rule.activityRule.scenario.onActivity { recreated ->
            activityAfter = recreated
            val holder = ViewModelProvider(recreated)[RecreationHolderViewModel::class.java]
            val store = ExpenseFormDraftStore(holder.savedStateHandle)
            val restored = store.restoreDraft("u1")!!
            val pickSession = store.consumePendingPickSession()!!
            val backStack = store.getBackStackNames(listOf("DASHBOARD"))

            assertEquals("content://unisplit/cam/1.jpg", pickSession.cameraUri)
            assertEquals("form-token-1", pickSession.formToken)
            assertEquals(listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"), backStack)

            val restoredUiState = DashboardUiState(
                userId = "u1",
                userEmail = "ali@example.edu",
                household = household,
                categories = listOf(ExpenseCategory("cat-1", "food", "Market")),
                expenseAmount = restored.expenseAmount,
                expenseDescription = restored.expenseDescription,
                expenseCategoryId = restored.expenseCategoryId,
                expensePayerMemberId = restored.expensePayerMemberId,
                expenseParticipantIds = restored.expenseParticipantIds,
                pendingReceipt = restored.pendingReceipt
            )
            recreated.setContent {
                FidelityApplication(
                    state = restoredUiState,
                    actions = emptyActions(),
                    isDarkTheme = false,
                    onToggleTheme = {},
                    onSignOut = {},
                    initialBackStackNames = backStack
                )
            }
        }

        assertNotSame(activityBefore, activityAfter)
        rule.onNodeWithText("210.25").assertIsDisplayed()
        rule.onNodeWithText("Eczane").assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("expense.receipt.preview"))
        rule.onNodeWithTag("expense.receipt.preview").assertIsDisplayed()
        assertTrue(File(draftFilePath).delete())
    }

    @Test
    fun restoredExpenseFormStaysOpenOnPickerReturnErrorAndShowsPreview() {
        val sampleJpeg = createTinyJpegBytes()
        var uiState by mutableStateOf(
            DashboardUiState(
                userId = "u1",
                userEmail = "ali@example.edu",
                household = household,
                categories = listOf(ExpenseCategory("cat-1", "food", "Market")),
                expenseAmount = "175.50",
                expenseDescription = "Manav",
                expenseCategoryId = "cat-1",
                expensePayerMemberId = "m1",
                expenseParticipantIds = setOf("m1", "m2")
            )
        )

        rule.setContent {
            FidelityApplication(
                state = uiState,
                actions = emptyActions(),
                isDarkTheme = false,
                onToggleTheme = {},
                onSignOut = {},
                initialBackStackNames = listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM")
            )
        }

        rule.onNodeWithText("175.50").assertIsDisplayed()
        rule.onNodeWithText("Manav").assertIsDisplayed()

        rule.runOnIdle {
            uiState = uiState.copy(feedback = DashboardFeedback.RECEIPT_LOAD_FAILED)
        }
        rule.onNodeWithText("175.50").assertIsDisplayed()
        rule.onNodeWithText("Manav").assertIsDisplayed()

        rule.runOnIdle {
            uiState = uiState.copy(
                feedback = null,
                pendingReceipt = ReceiptDraft(id = 1L, bytes = sampleJpeg)
            )
        }
        rule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("expense.receipt.preview"))
        rule.onNodeWithTag("expense.receipt.preview").assertIsDisplayed()
    }

    @Test
    fun restoredEditingExpenseFormKeepsEditStateAndPreview() {
        val sampleJpeg = createTinyJpegBytes()
        val uiState = DashboardUiState(
            userId = "u1",
            userEmail = "ali@example.edu",
            household = household,
            categories = listOf(ExpenseCategory("cat-1", "food", "Market")),
            editingExpenseId = "exp-1",
            editingExpectedVersion = 2,
            expenseAmount = "320",
            expenseDescription = "Duzenlenen Gider",
            expenseCategoryId = "cat-1",
            expensePayerMemberId = "m1",
            expenseParticipantIds = setOf("m1", "m2"),
            pendingReceipt = ReceiptDraft(id = 2L, bytes = sampleJpeg)
        )

        rule.setContent {
            FidelityApplication(
                state = uiState,
                actions = emptyActions(),
                isDarkTheme = true,
                onToggleTheme = {},
                onSignOut = {},
                initialBackStackNames = listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM")
            )
        }

        rule.onNodeWithText("320").assertIsDisplayed()
        rule.onNodeWithText("Duzenlenen Gider").assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("expense.receipt.preview"))
        rule.onNodeWithTag("expense.receipt.preview").assertIsDisplayed()
    }

    private fun createTinyJpegBytes(): ByteArray {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun emptyActions() = DashboardActions(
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
