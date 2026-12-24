package com.unisplit.presentation.dashboard

import androidx.lifecycle.SavedStateHandle
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.RequestSettlementParams
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardPaymentPdfReceiptTest {
    private val dispatcher = StandardTestDispatcher()
    private val householdRepository = mockk<HouseholdRepository>()
    private val balanceRepository = mockk<HouseholdBalanceRepository>()
    private val expenseRepository = mockk<ExpenseRepository>()
    private val settlementRepository = mockk<SettlementRepository>()
    private val invitationTokenGenerator = mockk<InvitationTokenGenerator>()

    private val household = HouseholdSnapshot(
        householdId = "house-1",
        currentMemberId = "member-a",
        name = "Test home",
        members = listOf(
            HouseholdMember("member-a", "Member A", "owner"),
            HouseholdMember("member-b", "Member B", "member")
        )
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { householdRepository.getMyHousehold() } returns HouseholdResult.Success(household)
        coEvery { balanceRepository.getBalances("house-1") } returns BalanceResult.Success(
            HouseholdBalance(
                "house-1",
                listOf(BalancePair("member-a", "member-b", MinorAmount(5_000L))),
                listOf(MemberBalance("member-a", -5_000L))
            )
        )
        coEvery { balanceRepository.getPeriodBalances("house-1", any()) } returns
            BalanceResult.Success(
                HouseholdPeriodBalance(
                    "house-1",
                    BalancePeriod(2026, 12),
                    emptyList(),
                    emptyList()
                )
            )
        coEvery { expenseRepository.listHouseholdExpenses("house-1", any(), any()) } returns
            ExpenseResult.Success(emptyList())
        coEvery { expenseRepository.listCategories(any()) } returns ExpenseResult.Success(
            listOf(ExpenseCategory("category-1", "food", "Food"))
        )
        coEvery { settlementRepository.listHouseholdSettlements("house-1", any(), any()) } returns
            SettlementResult.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `payment receipt upload failure preserves form and retry avoids duplicate settlement`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val storagePath = sampleReceiptStoragePath()
            val paramsSlot = slot<RequestSettlementParams>()
            coEvery { settlementRepository.requestSettlement(capture(paramsSlot), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending",
                        receiptPending = true
                    )
                )
            coEvery {
                settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
            } returnsMany listOf(
                SettlementResult.Failure(SettlementError.NetworkUnavailable),
                SettlementResult.Success(storagePath)
            )
            coEvery {
                settlementRepository.attachSettlementReceipt(
                    "house-1",
                    settlementId,
                    storagePath,
                    "havale.pdf"
                )
            } returns SettlementResult.Success(Unit)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")
            viewModel.onPaymentReasonChanged("Banka havalesi")
            viewModel.onPaymentReceiptSelected(pdfBytes, "havale.pdf")

            viewModel.requestPayment()
            advanceUntilIdle()
            assertTrue(paramsSlot.captured.expectsReceipt)
            assertEquals(DashboardRoute.PAYMENT_FORM, viewModel.state.value.route)
            assertEquals(
                DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED,
                viewModel.state.value.feedback
            )
            assertEquals("havale.pdf", viewModel.state.value.pendingPaymentReceipt?.fileName)
            assertEquals("Banka havalesi", viewModel.state.value.paymentReason)

            viewModel.requestPayment()
            advanceUntilIdle()
            assertEquals(DashboardRoute.PAYMENTS, viewModel.state.value.route)
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, viewModel.state.value.feedback)
            assertEquals(null, viewModel.state.value.pendingPaymentReceipt)
            coVerify(exactly = 1) { settlementRepository.requestSettlement(any(), any()) }
            coVerify(exactly = 2) {
                settlementRepository.uploadSettlementReceipt(any(), any(), any())
            }
            coVerify(exactly = 1) {
                settlementRepository.attachSettlementReceipt(any(), any(), any(), any())
            }
        }

    @Test
    fun `process death after settlement preserves retry target without duplicate request`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val tempPdf = File.createTempFile("t16_retry_", ".pdf").apply { writeBytes(pdfBytes) }
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val storagePath = sampleReceiptStoragePath()
            coEvery { settlementRepository.requestSettlement(any(), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending",
                        receiptPending = true
                    )
                )
            coEvery {
                settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
            } returnsMany listOf(
                SettlementResult.Failure(SettlementError.NetworkUnavailable),
                SettlementResult.Success(storagePath)
            )
            coEvery {
                settlementRepository.attachSettlementReceipt(
                    "house-1",
                    settlementId,
                    storagePath,
                    "havale.pdf"
                )
            } returns SettlementResult.Success(Unit)

            val firstVm = createStartedViewModel(savedState)
            advanceUntilIdle()
            firstVm.preparePayment("member-b")
            firstVm.onPaymentReasonChanged("Kira havalesi")
            firstVm.onPaymentReceiptSelected(pdfBytes, "havale.pdf", tempPdf.absolutePath)
            firstVm.requestPayment()
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_FAILED,
                firstVm.state.value.feedback
            )

            // Simulate process death: brand-new ViewModel with the same SavedStateHandle
            val restoredVm = createStartedViewModel(savedState)
            advanceUntilIdle()
            assertEquals("Kira havalesi", restoredVm.state.value.paymentReason)
            assertEquals("havale.pdf", restoredVm.state.value.pendingPaymentReceipt?.fileName)

            restoredVm.requestPayment()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, restoredVm.state.value.feedback)
            assertFalse(tempPdf.exists())
            coVerify(exactly = 1) { settlementRepository.requestSettlement(any(), any()) }
            coVerify(exactly = 1) {
                settlementRepository.attachSettlementReceipt(any(), any(), any(), any())
            }
        }

    @Test
    fun `early picked PDF before start is applied after restore and stale delivery is rejected`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val validTemp = File.createTempFile("t16_early_", ".pdf").apply { writeBytes(pdfBytes) }
            val staleTemp = File.createTempFile("t16_stale_", ".pdf").apply { writeBytes(pdfBytes) }

            val firstVm = createStartedViewModel(savedState)
            advanceUntilIdle()
            firstVm.preparePayment("member-b")
            firstVm.onPaymentReasonChanged("Elektrik payi")
            assertTrue(firstVm.beginPaymentReceiptPick())
            val session = firstVm.consumePendingPaymentPickSession()
            assertNotNull(session)

            // Simulate Activity recreation where ActivityResult arrives BEFORE start()
            val recreatedVm = DashboardViewModel(
                householdRepository,
                balanceRepository,
                expenseRepository,
                settlementRepository,
                invitationTokenGenerator,
                savedStateHandle = savedState
            )
            recreatedVm.deliverPickedPaymentReceipt(
                expectedUserId = session!!.userId,
                expectedFormToken = session.formToken,
                bytes = pdfBytes,
                fileName = "elektrik.pdf",
                persistedFilePath = validTemp.absolutePath
            )
            recreatedVm.start("user-1", "student@example.invalid")
            advanceUntilIdle()
            assertEquals("Elektrik payi", recreatedVm.state.value.paymentReason)
            assertEquals("elektrik.pdf", recreatedVm.state.value.pendingPaymentReceipt?.fileName)

            // Stale delivery from another user/form is ignored and its temp file is deleted
            recreatedVm.deliverPickedPaymentReceipt(
                expectedUserId = "other-user",
                expectedFormToken = session.formToken,
                bytes = pdfBytes,
                fileName = "wrong.pdf",
                persistedFilePath = staleTemp.absolutePath
            )
            assertEquals("elektrik.pdf", recreatedVm.state.value.pendingPaymentReceipt?.fileName)
            assertFalse(staleTemp.exists())
            validTemp.delete()
        }

    @Test
    fun `confirmPayment maps ReceiptUploadPending and attach maps ReceiptAlreadyAttached`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val storagePath = sampleReceiptStoragePath()
            coEvery {
                settlementRepository.confirmSettlement("house-1", settlementId, any())
            } returns SettlementResult.Failure(SettlementError.ReceiptUploadPending)
            coEvery { settlementRepository.requestSettlement(any(), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending",
                        receiptPending = true
                    )
                )
            coEvery {
                settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
            } returns SettlementResult.Success(storagePath)
            coEvery {
                settlementRepository.attachSettlementReceipt(
                    "house-1",
                    settlementId,
                    storagePath,
                    "baska.pdf"
                )
            } returns SettlementResult.Failure(SettlementError.ReceiptAlreadyAttached)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.confirmPayment(settlementId)
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.PAYMENT_RECEIPT_UPLOAD_PENDING,
                viewModel.state.value.feedback
            )

            viewModel.preparePayment("member-b")
            viewModel.onPaymentReceiptSelected(pdfBytes, "baska.pdf")
            viewModel.requestPayment()
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.PAYMENT_RECEIPT_ALREADY_ATTACHED,
                viewModel.state.value.feedback
            )
        }

    @Test
    fun `receiver opens and caches settlement PDF receipt cleanly`() = runTest(dispatcher) {
        val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
        val path = sampleReceiptStoragePath()
        coEvery { settlementRepository.downloadSettlementReceipt(path) } returns
            SettlementResult.Success(pdfBytes)

        val viewModel = createStartedViewModel()
        advanceUntilIdle()

        viewModel.openSettlementReceipt(path, "dekont.pdf")
        advanceUntilIdle()
        assertEquals("dekont.pdf", viewModel.state.value.viewingPaymentReceipt?.fileName)
        assertEquals(pdfBytes.size, viewModel.state.value.viewingPaymentReceipt?.bytes?.size)
        assertEquals(false, viewModel.state.value.viewingPaymentReceipt?.isLoading)

        viewModel.closeSettlementReceipt()
        assertEquals(null, viewModel.state.value.viewingPaymentReceipt)
    }

    @Test
    fun `removing PDF after upload failure clears receipt requirement on backend`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            coEvery { settlementRepository.requestSettlement(any(), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending",
                        receiptPending = true
                    )
                )
            coEvery {
                settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
            } returns SettlementResult.Failure(SettlementError.NetworkUnavailable)
            coEvery {
                settlementRepository.clearSettlementReceiptRequirement("house-1", settlementId)
            } returns SettlementResult.Success(Unit)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")
            viewModel.onPaymentReceiptSelected(pdfBytes, "havale.pdf")
            viewModel.requestPayment()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.hasPendingPaymentReceiptRetry)

            viewModel.onPaymentReceiptCleared()
            viewModel.requestPayment()
            advanceUntilIdle()

            assertFalse(viewModel.state.value.hasPendingPaymentReceiptRetry)
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, viewModel.state.value.feedback)
            coVerify(exactly = 1) { settlementRepository.requestSettlement(any(), any()) }
            coVerify(exactly = 1) {
                settlementRepository.clearSettlementReceiptRequirement("house-1", settlementId)
            }
        }

    @Test
    fun `re-entering payment form after upload failure resumes retry without duplicate`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val storagePath = sampleReceiptStoragePath()
            coEvery { settlementRepository.requestSettlement(any(), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending",
                        receiptPending = true
                    )
                )
            coEvery {
                settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
            } returnsMany listOf(
                SettlementResult.Failure(SettlementError.NetworkUnavailable),
                SettlementResult.Success(storagePath)
            )
            coEvery {
                settlementRepository.attachSettlementReceipt(
                    "house-1",
                    settlementId,
                    storagePath,
                    "havale.pdf"
                )
            } returns SettlementResult.Success(Unit)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")
            viewModel.onPaymentReceiptSelected(pdfBytes, "havale.pdf")
            viewModel.requestPayment()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.hasPendingPaymentReceiptRetry)

            // User goes back and opens payment form again for the same creditor
            viewModel.preparePayment("member-b")
            assertTrue(viewModel.state.value.hasPendingPaymentReceiptRetry)
            assertEquals("havale.pdf", viewModel.state.value.pendingPaymentReceipt?.fileName)

            viewModel.requestPayment()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, viewModel.state.value.feedback)
            coVerify(exactly = 1) { settlementRepository.requestSettlement(any(), any()) }
            coVerify(exactly = 1) {
                settlementRepository.attachSettlementReceipt(any(), any(), any(), any())
            }
        }

    @Test
    fun `process death after requestSettlement network error reuses exact idempotency key`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val keys = mutableListOf<String>()
            coEvery { settlementRepository.requestSettlement(any(), any()) } coAnswers {
                keys += secondArg<String>()
                SettlementResult.Failure(SettlementError.NetworkUnavailable)
            }

            val firstVm = createStartedViewModel(savedState)
            advanceUntilIdle()
            firstVm.preparePayment("member-b")
            firstVm.onPaymentReasonChanged("Kira")
            firstVm.requestPayment()
            advanceUntilIdle()

            val restoredVm = createStartedViewModel(savedState)
            advanceUntilIdle()
            restoredVm.requestPayment()
            advanceUntilIdle()

            assertEquals(2, keys.size)
            assertEquals(keys[0], keys[1])
        }

    @Test
    fun `re-entering payment form after network drop preserves idempotency key and draft`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val keys = stubNetworkDropThenReplay(settlementId, pdfBytes)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")
            viewModel.onPaymentReasonChanged("Kira havalesi")
            viewModel.onPaymentReceiptSelected(pdfBytes, "havale.pdf")
            viewModel.requestPayment()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.hasPendingPaymentReceiptRetry)

            coEvery {
                settlementRepository.listHouseholdSettlements("house-1", any(), any())
            } returns SettlementResult.Success(listOf(samplePendingSettlement(settlementId)))
            viewModel.refresh()
            advanceUntilIdle()

            viewModel.preparePayment("member-b")
            assertEquals("Kira havalesi", viewModel.state.value.paymentReason)
            assertEquals("havale.pdf", viewModel.state.value.pendingPaymentReceipt?.fileName)
            assertTrue(viewModel.state.value.hasPendingPaymentReceiptRetry)

            viewModel.requestPayment()
            advanceUntilIdle()
            assertEquals(2, keys.size)
            assertEquals(keys[0], keys[1])
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, viewModel.state.value.feedback)
            coVerify(exactly = 1) {
                settlementRepository.attachSettlementReceipt(any(), any(), any(), any())
            }
        }

    @Test
    fun `ambiguous payment verifies original attempt first even after PDF amount creditor edits`() =
        runTest(dispatcher) {
            val pdfBytes = "%PDF-1.4\n%%EOF".toByteArray()
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val capturedParams = mutableListOf<RequestSettlementParams>()
            val capturedKeys = mutableListOf<String>()
            var attemptNo = 0
            coEvery { settlementRepository.requestSettlement(any(), any()) } coAnswers {
                capturedParams += firstArg<RequestSettlementParams>()
                capturedKeys += secondArg<String>()
                attemptNo += 1
                if (attemptNo == 1) {
                    SettlementResult.Failure(SettlementError.NetworkUnavailable)
                } else {
                    SettlementResult.Success(samplePendingSettlement(settlementId))
                }
            }
            coEvery {
                settlementRepository.clearSettlementReceiptRequirement("house-1", settlementId)
            } returns SettlementResult.Success(Unit)

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")
            viewModel.onPaymentReasonChanged("Kira")
            viewModel.onPaymentReceiptSelected(pdfBytes, "havale.pdf")
            viewModel.requestPayment()
            advanceUntilIdle()

            viewModel.onPaymentReceiptCleared()
            viewModel.onPaymentAmountChanged("20.00")
            viewModel.preparePayment("member-c")
            viewModel.requestPayment()
            advanceUntilIdle()

            assertEquals(2, capturedKeys.size)
            assertEquals(capturedKeys[0], capturedKeys[1])
            assertEquals(capturedParams[0], capturedParams[1])
            assertTrue(capturedParams[1].expectsReceipt)
            assertEquals("member-b", capturedParams[1].receiverMemberId)
            assertEquals(5_000L, capturedParams[1].amount.value)
            coVerify(exactly = 1) {
                settlementRepository.clearSettlementReceiptRequirement("house-1", settlementId)
            }
            assertEquals(DashboardFeedback.PAYMENT_REQUESTED, viewModel.state.value.feedback)
        }

    private fun samplePendingSettlement(settlementId: String) = SettlementRecord(
        settlementId = settlementId,
        payerMemberId = "member-a",
        receiverMemberId = "member-b",
        amount = MinorAmount(5_000L),
        status = "pending",
        receiptPending = true
    )

    private fun stubNetworkDropThenReplay(
        settlementId: String,
        pdfBytes: ByteArray
    ): MutableList<String> {
        val storagePath = sampleReceiptStoragePath()
        val keys = mutableListOf<String>()
        var callCount = 0
        coEvery { settlementRepository.requestSettlement(any(), any()) } coAnswers {
            keys += secondArg<String>()
            callCount += 1
            if (callCount == 1) {
                SettlementResult.Failure(SettlementError.NetworkUnavailable)
            } else {
                SettlementResult.Success(samplePendingSettlement(settlementId))
            }
        }
        coEvery {
            settlementRepository.uploadSettlementReceipt("house-1", settlementId, pdfBytes)
        } returns SettlementResult.Success(storagePath)
        coEvery {
            settlementRepository.attachSettlementReceipt(
                "house-1",
                settlementId,
                storagePath,
                "havale.pdf"
            )
        } returns SettlementResult.Success(Unit)
        return keys
    }

    private fun sampleReceiptStoragePath(): String = "11111111-1111-4111-8111-111111111111/" +
        "22222222-2222-4222-8222-222222222222/" +
        "33333333-3333-4333-8333-333333333333.pdf"

    private fun createStartedViewModel(
        savedStateHandle: SavedStateHandle = SavedStateHandle()
    ): DashboardViewModel = DashboardViewModel(
        householdRepository,
        balanceRepository,
        expenseRepository,
        settlementRepository,
        invitationTokenGenerator,
        savedStateHandle = savedStateHandle
    ).also {
        it.start("user-1", "student@example.invalid")
    }
}
