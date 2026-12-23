package com.unisplit.presentation.expense

import androidx.lifecycle.SavedStateHandle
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
import io.mockk.coVerify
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `early picker result before start is stashed and applied once session restores`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val receiptBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22, 0xFF.toByte())
            val tempFile = File.createTempFile("t15_early_", ".jpg").apply {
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
            assertTrue(
                firstVm.beginReceiptPick("content://com.unisplit.fileprovider/receipts/cap1.jpg")
            )

            // Process death / Activity recreation: ActivityResult fires BEFORE start()!
            val recreatedVm = newViewModel(savedState)
            val session = recreatedVm.consumePendingPickSession()
            assertNotNull(session)
            assertEquals(
                "content://com.unisplit.fileprovider/receipts/cap1.jpg",
                session!!.cameraUri
            )
            recreatedVm.deliverPickedReceipt(
                expectedUserId = session.userId,
                expectedFormToken = session.formToken,
                bytes = receiptBytes,
                contentType = "image/jpeg",
                persistedFilePath = tempFile.absolutePath
            )

            // Now Auth resolves and start() runs -> early result MUST be applied, not dropped!
            recreatedVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            assertEquals(
                listOf("DASHBOARD", "EXPENSES", "EXPENSE_FORM"),
                recreatedVm.getSavedBackStackNames()
            )
            assertEquals("245.50", recreatedVm.state.value.expenseAmount)
            assertEquals("Haftalik Market", recreatedVm.state.value.expenseDescription)
            assertEquals("2026-12-20", recreatedVm.state.value.expenseDateIso)
            assertEquals(ExpenseEntryMode.CUSTOM, recreatedVm.state.value.expenseMode)
            assertEquals("145.50", recreatedVm.state.value.customAmounts["member-b"])
            assertArrayEquals(receiptBytes, recreatedVm.state.value.pendingReceipt?.bytes)
        }

    @Test
    fun `process death during receipt upload preserves retry target and avoids duplicate`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val receiptBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x33, 0xFF.toByte())
            val tempFile = File.createTempFile("t15_retry_", ".jpg").apply {
                writeBytes(receiptBytes)
                deleteOnExit()
            }
            coEvery { expenseRepository.createExpense(any(), any()) } returns ExpenseResult.Success(
                CreatedExpense(
                    "exp-new-1",
                    "rev-new-1",
                    1,
                    "per-1",
                    MinorAmount(10_000L),
                    emptyList()
                )
            )
            coEvery { expenseRepository.uploadReceipt("house-1", any(), any()) } returnsMany listOf(
                ExpenseResult.Failure(ExpenseError.NetworkUnavailable),
                ExpenseResult.Success("house-1/uploaded.jpg")
            )
            coEvery {
                expenseRepository.attachReceipt(
                    "house-1",
                    "exp-new-1",
                    "rev-new-1",
                    "house-1/uploaded.jpg"
                )
            } returns ExpenseResult.Success(Unit)

            val firstVm = newViewModel(savedState)
            firstVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            firstVm.prepareAddExpense()
            firstVm.onExpenseAmountChanged("100")
            firstVm.onExpenseDescriptionChanged("Market")
            firstVm.onReceiptSelected(receiptBytes, "image/jpeg", tempFile.absolutePath)
            firstVm.createExpense()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.RECEIPT_UPLOAD_FAILED, firstVm.state.value.feedback)

            // Process death occurs before user taps Save to retry
            val recreatedVm = newViewModel(savedState)
            recreatedVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            recreatedVm.createExpense()
            advanceUntilIdle()

            assertEquals(DashboardFeedback.EXPENSE_CREATED, recreatedVm.state.value.feedback)
            coVerify(exactly = 1) { expenseRepository.createExpense(any(), any()) }
            coVerify(exactly = 2) { expenseRepository.uploadReceipt("house-1", any(), any()) }
            coVerify(exactly = 1) {
                expenseRepository.attachReceipt(
                    "house-1",
                    "exp-new-1",
                    "rev-new-1",
                    "house-1/uploaded.jpg"
                )
            }
            assertFalse(tempFile.exists())
        }

    @Test
    fun `process death after network failure on createExpense reuses persisted idempotency key`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val keys = mutableListOf<String>()
            coEvery { expenseRepository.createExpense(any(), any()) } coAnswers {
                keys += secondArg<String>()
                if (keys.size == 1) {
                    ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
                } else {
                    ExpenseResult.Success(
                        CreatedExpense(
                            "exp-idem-1",
                            "rev-idem-1",
                            1,
                            "per-1",
                            MinorAmount(8_000L),
                            emptyList()
                        )
                    )
                }
            }

            val firstVm = newViewModel(savedState)
            firstVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()
            firstVm.prepareAddExpense()
            firstVm.onExpenseAmountChanged("80")
            firstVm.onExpenseDescriptionChanged("Su")
            firstVm.createExpense()
            advanceUntilIdle()

            val recreatedVm = newViewModel(savedState)
            recreatedVm.start("user-1", "ali@example.edu")
            advanceUntilIdle()
            recreatedVm.createExpense()
            advanceUntilIdle()

            assertEquals(2, keys.size)
            assertEquals(keys[0], keys[1])
            assertEquals(DashboardFeedback.EXPENSE_CREATED, recreatedVm.state.value.feedback)
        }

    @Test
    fun `stale picker result from old form or old user is rejected and temp file is deleted`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val staleBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x55, 0xFF.toByte())
            val staleFormFile = File.createTempFile("t15_stale_form_", ".jpg").apply {
                writeBytes(staleBytes)
            }

            val vm = newViewModel(savedState)
            vm.start("user-1", "ali@example.edu")
            advanceUntilIdle()

            // Form 1 initiates pick
            vm.prepareAddExpense()
            assertTrue(vm.beginReceiptPick(null))
            val form1Session = vm.consumePendingPickSession()!!

            // User opens a brand new Form 2 before Form 1's picker finishes
            vm.prepareAddExpense()
            vm.deliverPickedReceipt(
                expectedUserId = form1Session.userId,
                expectedFormToken = form1Session.formToken,
                bytes = staleBytes,
                contentType = "image/jpeg",
                persistedFilePath = staleFormFile.absolutePath
            )
            assertNull(vm.state.value.pendingReceipt)
            assertFalse(staleFormFile.exists())

            // Early result for user-1 followed by login as user-2 is rejected and deleted
            val staleUserFile = File.createTempFile("t15_stale_user_", ".jpg").apply {
                writeBytes(staleBytes)
            }
            val recreatedVm = newViewModel(savedState)
            recreatedVm.deliverPickedReceipt(
                expectedUserId = "user-1",
                expectedFormToken = form1Session.formToken,
                bytes = staleBytes,
                contentType = "image/jpeg",
                persistedFilePath = staleUserFile.absolutePath
            )
            recreatedVm.start("user-2", "veli@example.edu")
            advanceUntilIdle()

            assertNull(recreatedVm.state.value.pendingReceipt)
            assertFalse(staleUserFile.exists())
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
