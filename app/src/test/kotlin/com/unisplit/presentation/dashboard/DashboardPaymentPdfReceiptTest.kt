package com.unisplit.presentation.dashboard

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
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
            coEvery { settlementRepository.requestSettlement(any(), any()) } returns
                SettlementResult.Success(
                    SettlementRecord(
                        settlementId = settlementId,
                        payerMemberId = "member-a",
                        receiverMemberId = "member-b",
                        amount = MinorAmount(5_000L),
                        status = "pending"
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

    private fun sampleReceiptStoragePath(): String = "11111111-1111-4111-8111-111111111111/" +
        "22222222-2222-4222-8222-222222222222/" +
        "33333333-3333-4333-8333-333333333333.pdf"

    private fun createStartedViewModel(): DashboardViewModel = DashboardViewModel(
        householdRepository,
        balanceRepository,
        expenseRepository,
        settlementRepository,
        invitationTokenGenerator
    ).also {
        it.start("user-1", "student@example.invalid")
    }
}
