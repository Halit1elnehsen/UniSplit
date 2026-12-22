package com.unisplit.presentation.dashboard

import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.expense.CreatedExpense
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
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
class ExpenseReceiptRetryTest {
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
            HouseholdBalance("house-1", emptyList(), emptyList())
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
    fun `receipt upload failure shows error and retry does not duplicate expense`() =
        runTest(dispatcher) {
            coEvery { expenseRepository.createExpense(any(), any()) } returns ExpenseResult.Success(
                CreatedExpense("exp-1", "rev-1", 1, "per-1", MinorAmount(10_000L), emptyList())
            )
            coEvery { expenseRepository.uploadReceipt("house-1", any(), any()) } returnsMany listOf(
                ExpenseResult.Failure(ExpenseError.NetworkUnavailable),
                ExpenseResult.Success("house-1/abc.jpg")
            )
            coEvery {
                expenseRepository.attachReceipt("house-1", "exp-1", "rev-1", "house-1/abc.jpg")
            } returns ExpenseResult.Success(Unit)

            val vm = startedViewModel()
            advanceUntilIdle()
            vm.prepareAddExpense()
            vm.onExpenseAmountChanged("100")
            vm.onExpenseDescriptionChanged("Market")
            vm.onReceiptSelected(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))

            vm.createExpense()
            advanceUntilIdle()

            assertEquals(DashboardFeedback.RECEIPT_UPLOAD_FAILED, vm.state.value.feedback)
            assertEquals(DashboardLoadError.NETWORK, vm.state.value.actionError)

            vm.createExpense()
            advanceUntilIdle()

            assertEquals(DashboardFeedback.EXPENSE_CREATED, vm.state.value.feedback)
            assertEquals(DashboardRoute.EXPENSES, vm.state.value.route)
            coVerify(exactly = 1) { expenseRepository.createExpense(any(), any()) }
            coVerify(exactly = 2) { expenseRepository.uploadReceipt("house-1", any(), any()) }
            coVerify(exactly = 1) {
                expenseRepository.attachReceipt("house-1", "exp-1", "rev-1", "house-1/abc.jpg")
            }
        }

    @Test
    fun `attach failure after upload succeeds retries only attach without re-uploading`() =
        runTest(dispatcher) {
            coEvery { expenseRepository.createExpense(any(), any()) } returns ExpenseResult.Success(
                CreatedExpense("exp-2", "rev-2", 1, "per-1", MinorAmount(5_000L), emptyList())
            )
            coEvery { expenseRepository.uploadReceipt("house-1", any(), any()) } returns
                ExpenseResult.Success("house-1/def.jpg")
            coEvery {
                expenseRepository.attachReceipt("house-1", "exp-2", "rev-2", "house-1/def.jpg")
            } returnsMany listOf(
                ExpenseResult.Failure(ExpenseError.NetworkUnavailable),
                ExpenseResult.Success(Unit)
            )

            val vm = startedViewModel()
            advanceUntilIdle()
            vm.prepareAddExpense()
            vm.onExpenseAmountChanged("50")
            vm.onExpenseDescriptionChanged("Fatura")
            vm.onReceiptSelected(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))

            vm.createExpense()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.RECEIPT_UPLOAD_FAILED, vm.state.value.feedback)

            vm.createExpense()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.EXPENSE_CREATED, vm.state.value.feedback)
            coVerify(exactly = 1) { expenseRepository.createExpense(any(), any()) }
            coVerify(exactly = 1) { expenseRepository.uploadReceipt("house-1", any(), any()) }
            coVerify(exactly = 2) {
                expenseRepository.attachReceipt("house-1", "exp-2", "rev-2", "house-1/def.jpg")
            }
        }

    @Test
    fun `clearing receipt after upload failure completes without duplicating expense`() =
        runTest(dispatcher) {
            coEvery { expenseRepository.createExpense(any(), any()) } returns ExpenseResult.Success(
                CreatedExpense("exp-3", "rev-3", 1, "per-1", MinorAmount(7_500L), emptyList())
            )
            coEvery { expenseRepository.uploadReceipt("house-1", any(), any()) } returns
                ExpenseResult.Failure(ExpenseError.NetworkUnavailable)

            val vm = startedViewModel()
            advanceUntilIdle()
            vm.prepareAddExpense()
            vm.onExpenseAmountChanged("75")
            vm.onExpenseDescriptionChanged("Su")
            vm.onReceiptSelected(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))

            vm.createExpense()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.RECEIPT_UPLOAD_FAILED, vm.state.value.feedback)

            vm.onReceiptCleared()
            vm.createExpense()
            advanceUntilIdle()

            assertEquals(DashboardFeedback.EXPENSE_CREATED, vm.state.value.feedback)
            coVerify(exactly = 1) { expenseRepository.createExpense(any(), any()) }
        }

    private fun startedViewModel(): DashboardViewModel = DashboardViewModel(
        householdRepository = householdRepository,
        balanceRepository = balanceRepository,
        expenseRepository = expenseRepository,
        settlementRepository = settlementRepository,
        invitationTokenGenerator = invitationTokenGenerator
    ).apply { start("user-1", "a@example.edu") }
}
