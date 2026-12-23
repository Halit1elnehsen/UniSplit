package com.unisplit.presentation.expense

import androidx.lifecycle.SavedStateHandle
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import com.unisplit.presentation.dashboard.DashboardFeedback
import com.unisplit.presentation.dashboard.DashboardViewModel
import com.unisplit.presentation.dashboard.ExpenseEntryMode
import io.mockk.coEvery
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExpenseReceiptLifecycleTest {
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
            HouseholdMember("member-a", "Ali", "owner"),
            HouseholdMember("member-b", "Veli", "member")
        )
    )

    private val existingExpense = ExpenseSummary(
        expenseId = "exp-edit-1",
        createdByMemberId = "member-a",
        createdAt = "2026-12-20T10:00:00Z",
        revisionCount = 2,
        currentRevision = ExpenseRevision(
            revisionId = "rev-2",
            version = 2,
            payerMemberId = "member-a",
            amount = MinorAmount(12_000L),
            categoryId = "cat-1",
            expenseDateIso = "2026-12-20",
            description = "Eski Market",
            reason = "",
            changedByMemberId = "member-a",
            status = "active",
            createdAt = "2026-12-20T10:00:00Z",
            splits = listOf(
                ExpenseSplit("member-a", MinorAmount(6_000L)),
                ExpenseSplit("member-b", MinorAmount(6_000L))
            ),
            receiptPath = "house-1/old-receipt.jpg"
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
            ExpenseResult.Success(listOf(existingExpense))
        coEvery { expenseRepository.listCategories(any()) } returns ExpenseResult.Success(
            listOf(ExpenseCategory("cat-1", "food", "Market"))
        )
        coEvery { settlementRepository.listHouseholdSettlements("house-1", any(), any()) } returns
            SettlementResult.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `new expense form fields, camera URI, receipt file, and back stack survive recreation`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val receiptBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22, 0xFF.toByte())
            val tempFile = File.createTempFile("t15_draft_", ".jpg").apply {
                writeBytes(receiptBytes)
                deleteOnExit()
            }

            val firstVm = newViewModel(savedState)
            firstVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            firstVm.prepareAddExpense()
            firstVm.saveBackStackNames(listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"))
            firstVm.onExpenseAmountChanged("245.50")
            firstVm.onExpenseDescriptionChanged("Haftalik Market")
            firstVm.onExpenseDateChanged("2026-12-20")
            firstVm.onExpenseModeChanged(ExpenseEntryMode.CUSTOM)
            firstVm.onCustomAmountChanged("member-a", "100")
            firstVm.onCustomAmountChanged("member-b", "145.50")
            firstVm.savePendingCameraUri("content://com.unisplit.fileprovider/receipts/cap1.jpg")
            firstVm.onReceiptSelected(receiptBytes, "image/jpeg", tempFile.absolutePath)

            // Simulate Activity / process recreation with the same SavedStateHandle
            val recreatedVm = newViewModel(savedState)
            recreatedVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            assertEquals(
                listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"),
                recreatedVm.getSavedBackStackNames()
            )
            assertEquals(
                "content://com.unisplit.fileprovider/receipts/cap1.jpg",
                recreatedVm.consumePendingCameraUri()
            )
            assertNull(recreatedVm.consumePendingCameraUri())
            assertEquals("245.50", recreatedVm.state.value.expenseAmount)
            assertEquals("Haftalik Market", recreatedVm.state.value.expenseDescription)
            assertEquals("2026-12-20", recreatedVm.state.value.expenseDateIso)
            assertEquals(ExpenseEntryMode.CUSTOM, recreatedVm.state.value.expenseMode)
            assertEquals("145.50", recreatedVm.state.value.customAmounts["member-b"])
            assertArrayEquals(receiptBytes, recreatedVm.state.value.pendingReceipt?.bytes)
        }

    @Test
    fun `editing expense preserves editing metadata, updated fields, and receipt on recreation`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val newBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x42, 0xFF.toByte())
            val tempFile = File.createTempFile("t15_edit_draft_", ".jpg").apply {
                writeBytes(newBytes)
                deleteOnExit()
            }

            val firstVm = newViewModel(savedState)
            firstVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            firstVm.prepareEditExpense("exp-edit-1")
            firstVm.saveBackStackNames(listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"))
            firstVm.onExpenseAmountChanged("150")
            firstVm.onExpenseDescriptionChanged("Guncel Market")
            firstVm.onReceiptSelected(newBytes, "image/jpeg", tempFile.absolutePath)

            val recreatedVm = newViewModel(savedState)
            recreatedVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            assertEquals("exp-edit-1", recreatedVm.state.value.editingExpenseId)
            assertEquals(2, recreatedVm.state.value.editingExpectedVersion)
            assertEquals("150", recreatedVm.state.value.expenseAmount)
            assertEquals("Guncel Market", recreatedVm.state.value.expenseDescription)
            assertEquals("house-1/old-receipt.jpg", recreatedVm.state.value.existingReceiptPath)
            assertArrayEquals(newBytes, recreatedVm.state.value.pendingReceipt?.bytes)
        }

    @Test
    fun `receipt load failure keeps form fields and emits RECEIPT_LOAD_FAILED`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val vm = newViewModel(savedState)
            vm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            vm.prepareAddExpense()
            vm.onExpenseAmountChanged("99.90")
            vm.onExpenseDescriptionChanged("Fatura")
            vm.onReceiptLoadFailed()

            assertEquals(DashboardFeedback.RECEIPT_LOAD_FAILED, vm.state.value.feedback)
            assertEquals("99.90", vm.state.value.expenseAmount)
            assertEquals("Fatura", vm.state.value.expenseDescription)
        }

    @Test
    fun `different user does not inherit previous user draft`() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val firstVm = newViewModel(savedState)
        firstVm.start("user-1", "ali@example.edu")
        advanceUntilIdle()
        firstVm.prepareAddExpense()
        firstVm.onExpenseAmountChanged("500")
        firstVm.onExpenseDescriptionChanged("Gizli")

        val otherUserVm = newViewModel(savedState)
        otherUserVm.start("user-2", "veli@example.edu")
        advanceUntilIdle()

        assertEquals("", otherUserVm.state.value.expenseAmount)
        assertEquals("", otherUserVm.state.value.expenseDescription)
    }

    private fun newViewModel(savedStateHandle: SavedStateHandle): DashboardViewModel =
        DashboardViewModel(
            householdRepository = householdRepository,
            balanceRepository = balanceRepository,
            expenseRepository = expenseRepository,
            settlementRepository = settlementRepository,
            invitationTokenGenerator = invitationTokenGenerator,
            savedStateHandle = savedStateHandle
        )
}
