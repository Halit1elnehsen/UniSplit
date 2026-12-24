package com.unisplit.presentation.uifidelity

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.unisplit.presentation.uifidelity.model.FidelityDebtPairUi
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import com.unisplit.presentation.uifidelity.model.FidelitySettlementUi
import com.unisplit.presentation.uifidelity.screens.PaymentFormFidelityScreen
import com.unisplit.presentation.uifidelity.screens.PaymentsListFidelityScreen
import com.unisplit.presentation.uifidelity.theme.UniSplitFidelityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PaymentPdfReceiptUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun paymentFormShowsAddPdfButtonAndPreviewReplaceRemoveActions() {
        var pickClicks = 0
        var clearClicks = 0
        val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
        val creditor = FidelityDebtPairUi(
            otherMemberId = "m-1",
            otherName = "Ali",
            iOwe = true,
            totalAmountMinor = 10_000L,
            rolloverMinor = 0L,
            pendingReservedMinor = 0L,
            payableMinor = 10_000L,
            note = ""
        )

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                PaymentFormFidelityScreen(
                    creditors = listOf(creditor),
                    selectedCreditorId = "m-1",
                    isFullPayment = true,
                    amountInput = "100.00",
                    note = "Havale",
                    isSubmitting = false,
                    onBack = {},
                    onSelectCreditor = {},
                    onModeChanged = {},
                    onAmountChanged = {},
                    onNoteChanged = {},
                    onSubmit = {},
                    pendingReceiptFileName = "banka_dekont.pdf",
                    pendingReceiptSizeBytes = 2048,
                    pendingReceiptBytes = pdfBytes,
                    onPickReceipt = { pickClicks += 1 },
                    onClearReceipt = { clearClicks += 1 }
                )
            }
        }

        composeRule.onNodeWithTag("payment.receipt.pick").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("payment.receipt.card").assertIsDisplayed()
        composeRule.onNodeWithText("banka_dekont.pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("payment.receipt.replace").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("payment.receipt.remove").assertIsDisplayed().performClick()

        assertEquals(2, pickClicks)
        assertEquals(1, clearClicks)
    }

    @Test
    fun paymentsListAllowsReceiverToOpenPdfReceiptWithoutAutoApproving() {
        var openedPath = ""
        var openedName = ""
        val pendingWithPdf = FidelitySettlementUi(
            settlementId = "set-1",
            payerMemberId = "m-2",
            payerName = "Veli",
            receiverMemberId = "m-1",
            receiverName = "Ali",
            amountMinor = 10_000L,
            dateLabel = "2026-12-24",
            status = FidelitySettlementStatus.PENDING,
            reason = "Havale",
            isCurrentUserReceiver = true,
            isCurrentUserPayer = false,
            receiptPath = "11111111-1111-4111-8111-111111111111/" +
                "22222222-2222-4222-8222-222222222222/" +
                "33333333-3333-4333-8333-333333333333.pdf",
            receiptFileName = "havale.pdf"
        )

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                PaymentsListFidelityScreen(
                    settlements = listOf(pendingWithPdf),
                    isSubmitting = false,
                    onBack = {},
                    onOpenRecordPayment = {},
                    onConfirmSettlement = {},
                    onRejectSettlement = {},
                    onCancelSettlement = {},
                    onOpenReceipt = { path, name ->
                        openedPath = path
                        openedName = name
                    }
                )
            }
        }

        composeRule.onNodeWithTag("payment.receipt.view.set-1").assertIsDisplayed().performClick()
        assertEquals(pendingWithPdf.receiptPath, openedPath)
        assertEquals("havale.pdf", openedName)
    }

    @Test
    fun paymentsListDisablesApproveWhileReceiptUploadIsPending() {
        var confirmClicks = 0
        val pendingReceiptUpload = FidelitySettlementUi(
            settlementId = "set-pending-pdf",
            payerMemberId = "m-2",
            payerName = "Veli",
            receiverMemberId = "m-1",
            receiverName = "Ali",
            amountMinor = 10_000L,
            dateLabel = "2026-12-24",
            status = FidelitySettlementStatus.PENDING,
            reason = "Havale",
            isCurrentUserReceiver = true,
            isCurrentUserPayer = false,
            receiptPath = null,
            receiptFileName = null,
            receiptPending = true
        )

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                PaymentsListFidelityScreen(
                    settlements = listOf(pendingReceiptUpload),
                    isSubmitting = false,
                    onBack = {},
                    onOpenRecordPayment = {},
                    onConfirmSettlement = { confirmClicks += 1 },
                    onRejectSettlement = {},
                    onCancelSettlement = {}
                )
            }
        }

        composeRule.onNodeWithTag("payment.receipt.pending.set-pending-pdf").assertIsDisplayed()
        composeRule.onNodeWithTag("payment.approve.set-pending-pdf")
            .assertIsDisplayed()
            .performClick()
        assertEquals(0, confirmClicks)
    }

    @Test
    fun paymentFormKeepsSubmitEnabledForFullDebtReceiptRetryWhenPayableIsZero() {
        var submitClicks = 0
        val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
        val fullReservedCreditor = FidelityDebtPairUi(
            otherMemberId = "m-1",
            otherName = "Ali",
            iOwe = true,
            totalAmountMinor = 10_000L,
            rolloverMinor = 0L,
            pendingReservedMinor = 10_000L,
            payableMinor = 0L,
            note = ""
        )

        composeRule.setContent {
            UniSplitFidelityTheme(darkTheme = false, isRtl = false) {
                PaymentFormFidelityScreen(
                    creditors = listOf(fullReservedCreditor),
                    selectedCreditorId = "m-1",
                    isFullPayment = true,
                    amountInput = "100.00",
                    note = "Tam borc",
                    isSubmitting = false,
                    onBack = {},
                    onSelectCreditor = {},
                    onModeChanged = {},
                    onAmountChanged = {},
                    onNoteChanged = {},
                    onSubmit = { submitClicks += 1 },
                    pendingReceiptFileName = "tam_borc.pdf",
                    pendingReceiptSizeBytes = pdfBytes.size,
                    pendingReceiptBytes = pdfBytes,
                    onPickReceipt = {},
                    onClearReceipt = {},
                    isRetryingReceiptUpload = true
                )
            }
        }

        composeRule.onNodeWithTag("payment.form.submit").assertIsDisplayed().performClick()
        assertEquals(1, submitClicks)
    }
}
