package com.unisplit.presentation.dashboard

import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdInvitation
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdMembership
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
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
                    com.unisplit.domain.balance.BalancePeriod(2026, 12),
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
    fun `household create retry keeps key for same payload and changes key for edited payload`() =
        runTest(dispatcher) {
            val keys = mutableListOf<String>()
            coEvery { householdRepository.createHousehold(any(), any()) } coAnswers {
                keys += secondArg<String>()
                HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
            }
            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.onHouseholdNameChanged("Home A")
            viewModel.createHousehold()
            advanceUntilIdle()
            viewModel.createHousehold()
            advanceUntilIdle()
            viewModel.onHouseholdNameChanged("Home B")
            viewModel.createHousehold()
            advanceUntilIdle()

            assertEquals(3, keys.size)
            assertEquals(keys[0], keys[1])
            assertNotEquals(keys[1], keys[2])
        }

    @Test
    fun `join retry retains key for same token but changes it for edited token`() =
        runTest(dispatcher) {
            val keys = mutableListOf<String>()
            coEvery { householdRepository.joinHousehold(any(), any()) } coAnswers {
                keys += secondArg<String>()
                HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
            }
            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            val tokenA = "a".repeat(64)
            val tokenB = "b".repeat(64)

            viewModel.onInvitationTokenChanged(tokenA)
            viewModel.joinHousehold()
            advanceUntilIdle()
            viewModel.joinHousehold()
            advanceUntilIdle()
            viewModel.onInvitationTokenChanged(tokenB)
            viewModel.joinHousehold()
            advanceUntilIdle()

            assertEquals(keys[0], keys[1])
            assertNotEquals(keys[1], keys[2])
        }

    @Test
    fun `expense retry keeps key until payload changes`() = runTest(dispatcher) {
        val keys = mutableListOf<String>()
        coEvery { expenseRepository.createExpense(any(), any()) } coAnswers {
            keys += secondArg<String>()
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
        }
        val viewModel = createStartedViewModel()
        advanceUntilIdle()

        viewModel.onExpenseAmountChanged("10.00")
        viewModel.onExpenseDescriptionChanged("Groceries")
        viewModel.createExpense()
        advanceUntilIdle()
        viewModel.createExpense()
        advanceUntilIdle()
        viewModel.onExpenseDescriptionChanged("Books")
        viewModel.createExpense()
        advanceUntilIdle()

        assertEquals(keys[0], keys[1])
        assertNotEquals(keys[1], keys[2])
    }

    @Test
    fun `payment retry verifies ambiguous attempt before rotating key on definitive error`() =
        runTest(dispatcher) {
            coEvery { balanceRepository.getBalances("house-1") } returns BalanceResult.Success(
                HouseholdBalance(
                    "house-1",
                    listOf(BalancePair("member-a", "member-b", MinorAmount(5_000))),
                    listOf(MemberBalance("member-a", -5_000), MemberBalance("member-b", 5_000))
                )
            )
            val keys = mutableListOf<String>()
            var calls = 0
            coEvery { settlementRepository.requestSettlement(any(), any()) } coAnswers {
                keys += secondArg<String>()
                calls += 1
                if (calls <= 2) {
                    SettlementResult.Failure(SettlementError.NetworkUnavailable)
                } else {
                    SettlementResult.Failure(SettlementError.InvalidInput)
                }
            }
            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.preparePayment("member-b")

            viewModel.requestPayment()
            advanceUntilIdle()
            viewModel.onPaymentReasonChanged("Cash transfer")
            viewModel.requestPayment()
            advanceUntilIdle()
            viewModel.requestPayment()
            advanceUntilIdle()
            viewModel.onPaymentReasonChanged("Updated reason")
            viewModel.requestPayment()
            advanceUntilIdle()

            assertEquals(keys[0], keys[1])
            assertEquals(keys[1], keys[2])
            assertNotEquals(keys[2], keys[3])
            coVerify(exactly = 4) { settlementRepository.requestSettlement(any(), any()) }
        }

    @Test
    fun `ownership transfer preserves network failure instead of reporting forbidden`() =
        runTest(dispatcher) {
            coEvery {
                householdRepository.transferOwnership("house-1", "member-b", any())
            } returns HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.transferOwnership("member-b")
            advanceUntilIdle()

            assertEquals(DashboardLoadError.NETWORK, viewModel.state.value.actionError)
            assertEquals(DashboardFeedback.ACTION_FAILED, viewModel.state.value.feedback)
        }

    @Test
    fun `household action failure stays separate from household load error`() =
        runTest(dispatcher) {
            coEvery {
                householdRepository.createHousehold("Home", any())
            } returns HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.navigate(DashboardRoute.CREATE_HOUSEHOLD)
            viewModel.onHouseholdNameChanged("Home")

            viewModel.createHousehold()
            advanceUntilIdle()

            assertEquals(DashboardRoute.CREATE_HOUSEHOLD, viewModel.state.value.route)
            assertEquals(DashboardLoadError.NETWORK, viewModel.state.value.actionError)
            assertEquals(null, viewModel.state.value.error)
        }

    @Test
    fun `ownership transfer preserves forbidden response as authorization error`() =
        runTest(dispatcher) {
            coEvery {
                householdRepository.transferOwnership("house-1", "member-b", any())
            } returns HouseholdResult.Failure(HouseholdError.Forbidden)
            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.transferOwnership("member-b")
            advanceUntilIdle()

            assertEquals(DashboardLoadError.FORBIDDEN, viewModel.state.value.actionError)
            assertEquals(DashboardFeedback.ACTION_FAILED, viewModel.state.value.feedback)
        }

    @Test
    fun `createInvitation generates 8-char code and join normalizes 8-char input`() =
        runTest(dispatcher) {
            val shortToken = requireNotNull(InvitationToken.parseShort("K7M9P2X4"))
            io.mockk.every { invitationTokenGenerator.generate() } returns shortToken
            coEvery {
                householdRepository.createInvitation("house-1", shortToken, any())
            } returns HouseholdResult.Success(
                HouseholdInvitation("inv-1", "2026-12-21T18:30:00Z")
            )
            var joinedToken: InvitationToken? = null
            coEvery { householdRepository.joinHousehold(any(), any()) } coAnswers {
                joinedToken = firstArg()
                HouseholdResult.Success(HouseholdMembership("house-1", "member-b", "member"))
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals("K7M9P2X4", viewModel.state.value.activeInvitationCode)

            viewModel.onInvitationTokenChanged(" k7m9p2x4 ")
            viewModel.joinHousehold()
            advanceUntilIdle()

            assertEquals("K7M9P2X4", joinedToken?.value)
            assertEquals(false, joinedToken?.isLegacy)
        }

    @Test
    fun `createInvitation regenerates 8-char code and idempotency key on collision`() =
        runTest(dispatcher) {
            val token1 = requireNotNull(InvitationToken.parseShort("AAAA1111"))
            val token2 = requireNotNull(InvitationToken.parseShort("BBBB2222"))
            io.mockk.every {
                invitationTokenGenerator.generate()
            } returnsMany listOf(token1, token2)
            val tokens = mutableListOf<InvitationToken>()
            val keys = mutableListOf<String>()
            coEvery { householdRepository.createInvitation("house-1", any(), any()) } coAnswers {
                tokens += secondArg<InvitationToken>()
                keys += thirdArg<String>()
                if (tokens.size == 1) {
                    HouseholdResult.Failure(HouseholdError.InvalidInput)
                } else {
                    HouseholdResult.Success(HouseholdInvitation("inv-2", "2026-12-21T18:30:00Z"))
                }
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(listOf(token1, token2), tokens)
            assertEquals(2, keys.size)
            assertNotEquals(keys[0], keys[1])
            assertEquals("BBBB2222", viewModel.state.value.activeInvitationCode)
            assertEquals(null, viewModel.state.value.invitationTokenCandidate)
            assertEquals(null, viewModel.state.value.actionError)
        }

    @Test
    fun `createInvitation keeps same 8-char code and idempotency key on network error`() =
        runTest(dispatcher) {
            val token1 = requireNotNull(InvitationToken.parseShort("CCCC3333"))
            io.mockk.every { invitationTokenGenerator.generate() } returns token1
            val tokens = mutableListOf<InvitationToken>()
            val keys = mutableListOf<String>()
            coEvery { householdRepository.createInvitation("house-1", any(), any()) } coAnswers {
                tokens += secondArg<InvitationToken>()
                keys += thirdArg<String>()
                if (tokens.size == 1) {
                    HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
                } else {
                    HouseholdResult.Success(HouseholdInvitation("inv-3", "2026-12-21T18:30:00Z"))
                }
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(DashboardLoadError.NETWORK, viewModel.state.value.actionError)
            assertEquals("CCCC3333", viewModel.state.value.invitationTokenCandidate)

            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(listOf(token1, token1), tokens)
            assertEquals(keys[0], keys[1])
            assertEquals("CCCC3333", viewModel.state.value.activeInvitationCode)
            assertEquals(null, viewModel.state.value.invitationTokenCandidate)
            io.mockk.verify(exactly = 1) { invitationTokenGenerator.generate() }
        }

    @Test
    fun `createInvitation keeps regenerated code across network error after collision`() =
        runTest(dispatcher) {
            val token1 = requireNotNull(InvitationToken.parseShort("DDDD4444"))
            val token2 = requireNotNull(InvitationToken.parseShort("EEEE5555"))
            io.mockk.every {
                invitationTokenGenerator.generate()
            } returnsMany listOf(token1, token2)
            val tokens = mutableListOf<InvitationToken>()
            val keys = mutableListOf<String>()
            coEvery { householdRepository.createInvitation("house-1", any(), any()) } coAnswers {
                tokens += secondArg<InvitationToken>()
                keys += thirdArg<String>()
                when (tokens.size) {
                    1 -> HouseholdResult.Failure(HouseholdError.InvalidInput)
                    2 -> HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
                    else -> HouseholdResult.Success(
                        HouseholdInvitation("inv-4", "2026-12-21T18:30:00Z")
                    )
                }
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(DashboardLoadError.NETWORK, viewModel.state.value.actionError)
            assertEquals("EEEE5555", viewModel.state.value.invitationTokenCandidate)

            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(listOf(token1, token2, token2), tokens)
            assertNotEquals(keys[0], keys[1])
            assertEquals(keys[1], keys[2])
            assertEquals("EEEE5555", viewModel.state.value.activeInvitationCode)
        }

    @Test
    fun `createInvitation clears candidate and key after exhausted collision retries`() =
        runTest(dispatcher) {
            val generated = listOf("FFFF6666", "GGGG7777", "HHHH8888", "JJJJ9999")
                .map { requireNotNull(InvitationToken.parseShort(it)) }
            io.mockk.every { invitationTokenGenerator.generate() } returnsMany generated
            val tokens = mutableListOf<InvitationToken>()
            val keys = mutableListOf<String>()
            coEvery { householdRepository.createInvitation("house-1", any(), any()) } coAnswers {
                tokens += secondArg<InvitationToken>()
                keys += thirdArg<String>()
                if (tokens.size <= 3) {
                    HouseholdResult.Failure(HouseholdError.InvalidInput)
                } else {
                    HouseholdResult.Success(HouseholdInvitation("inv-5", "2026-12-21T18:30:00Z"))
                }
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(3, tokens.size)
            assertEquals(3, keys.toSet().size)
            assertEquals(DashboardLoadError.GENERAL, viewModel.state.value.actionError)
            assertEquals(null, viewModel.state.value.invitationTokenCandidate)

            viewModel.createInvitation()
            advanceUntilIdle()

            assertEquals(4, tokens.size)
            assertEquals(4, keys.toSet().size)
            assertEquals("JJJJ9999", viewModel.state.value.activeInvitationCode)
        }

    @Test
    fun `leaveHousehold surfaces exact block reasons and issues fresh key after conflict`() =
        runTest(dispatcher) {
            val keys = mutableListOf<String>()
            val responses = ArrayDeque(
                listOf(
                    HouseholdResult.Failure(HouseholdError.LeaveBlockedOwnerMustTransfer),
                    HouseholdResult.Failure(HouseholdError.LeaveBlockedOpenBalance),
                    HouseholdResult.Failure(HouseholdError.LeaveBlockedPendingSettlement),
                    HouseholdResult.Success(Unit)
                )
            )
            coEvery { householdRepository.leaveHousehold("house-1", any()) } coAnswers {
                keys += secondArg<String>()
                responses.removeFirst()
            }

            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.leaveHousehold()
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER,
                viewModel.state.value.feedback
            )
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_OWNER_TRANSFER,
                viewModel.state.value.leaveErrorFeedback
            )

            viewModel.leaveHousehold()
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE,
                viewModel.state.value.feedback
            )
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_OPEN_BALANCE,
                viewModel.state.value.leaveErrorFeedback
            )

            viewModel.leaveHousehold()
            advanceUntilIdle()
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT,
                viewModel.state.value.feedback
            )
            assertEquals(
                DashboardFeedback.LEAVE_BLOCKED_PENDING_SETTLEMENT,
                viewModel.state.value.leaveErrorFeedback
            )

            viewModel.leaveHousehold()
            advanceUntilIdle()
            assertEquals(DashboardFeedback.HOUSEHOLD_LEFT, viewModel.state.value.feedback)
            assertEquals(null, viewModel.state.value.household)
            assertEquals(null, viewModel.state.value.leaveErrorFeedback)
            assertEquals(4, keys.toSet().size)
        }

    @Test
    fun `non-owner member creates expense cleanly with default payer and category fallback`() =
        runTest(dispatcher) {
            val memberHousehold = HouseholdSnapshot(
                householdId = "house-1",
                currentMemberId = "member-b",
                name = "Test home",
                members = listOf(
                    HouseholdMember("member-a", "Owner A", "owner"),
                    HouseholdMember("member-b", "Member B", "member")
                )
            )
            coEvery { householdRepository.getMyHousehold() } returns
                HouseholdResult.Success(memberHousehold)
            val requestSlot = slot<com.unisplit.domain.expense.CreateExpenseRequest>()
            coEvery { expenseRepository.createExpense(capture(requestSlot), any()) } returns
                ExpenseResult.Success(
                    com.unisplit.domain.expense.CreatedExpense(
                        expenseId = "exp-1",
                        revisionId = "rev-1",
                        version = 1,
                        periodId = "period-1",
                        amount = MinorAmount(25_000L),
                        splits = emptyList()
                    )
                )

            val viewModel = createStartedViewModel()
            advanceUntilIdle()
            viewModel.onExpensePayerChanged("")
            viewModel.onExpenseCategoryChanged("")
            viewModel.onExpenseAmountChanged("250")
            viewModel.onExpenseDescriptionChanged("Groceries")
            viewModel.createExpense()
            advanceUntilIdle()

            assertEquals("member-b", requestSlot.captured.payerMemberId)
            assertEquals("category-1", requestSlot.captured.categoryId)
            assertEquals(DashboardFeedback.EXPENSE_CREATED, viewModel.state.value.feedback)
        }

    @Test
    fun `leaveHousehold clears drafts caches and blocks stale requests`() = runTest(dispatcher) {
        val receiptGate = kotlinx.coroutines.CompletableDeferred<ExpenseResult<ByteArray>>()
        val revisionGate =
            kotlinx.coroutines.CompletableDeferred<
                ExpenseResult<List<com.unisplit.domain.expense.ExpenseRevision>>
                >()
        val existingExpense = sampleOldExpense()
        coEvery { expenseRepository.listHouseholdExpenses("house-1", any(), any()) } returns
            ExpenseResult.Success(listOf(existingExpense))
        coEvery { balanceRepository.getBalances("house-1") } returns BalanceResult.Success(
            HouseholdBalance(
                "house-1",
                listOf(BalancePair("member-a", "member-b", MinorAmount(5_000L))),
                listOf(MemberBalance("member-a", -5_000L))
            )
        )
        coEvery { expenseRepository.downloadReceipt("house-1/old.jpg") } coAnswers {
            receiptGate.await()
        }
        coEvery { expenseRepository.getExpenseRevisions("house-1", "exp-old") } coAnswers {
            revisionGate.await()
        }
        coEvery { householdRepository.leaveHousehold("house-1", any()) } returns
            HouseholdResult.Success(Unit)

        val tempReceiptFile = java.io.File.createTempFile("t17-r01-draft", ".jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        val viewModel = createStartedViewModel()
        advanceUntilIdle()

        viewModel.onExpenseAmountChanged("123.45")
        viewModel.onExpenseDescriptionChanged("Old house groceries")
        viewModel.onReceiptSelected(byteArrayOf(9, 8, 7), "image/jpeg", tempReceiptFile.path)
        viewModel.beginReceiptPick(cameraUri = "content://old/camera.jpg")
        viewModel.preparePayment("member-b")
        viewModel.onPaymentReasonChanged("Old payment note")
        viewModel.loadReceiptImage("house-1/old.jpg")
        viewModel.loadExpenseRevisions("exp-old")

        viewModel.leaveHousehold()
        advanceUntilIdle()

        receiptGate.complete(ExpenseResult.Success(byteArrayOf(42, 43)))
        revisionGate.complete(ExpenseResult.Success(listOf(existingExpense.currentRevision)))
        advanceUntilIdle()

        val afterLeave = viewModel.state.value
        assertEquals(DashboardFeedback.HOUSEHOLD_LEFT, afterLeave.feedback)
        assertEquals(null, afterLeave.household)
        assertEquals("", afterLeave.expenseAmount)
        assertEquals("", afterLeave.expenseDescription)
        assertEquals(null, afterLeave.pendingReceipt)
        assertEquals(emptyMap<String, ByteArray>(), afterLeave.loadedReceipts)
        assertEquals(0, afterLeave.expenseRevisionHistory.size)
        assertEquals("", afterLeave.selectedCreditorMemberId)
        assertEquals("", afterLeave.paymentAmount)
        assertEquals("", afterLeave.paymentReason)
        assertEquals(0L, afterLeave.availablePaymentMinor)
        assertEquals(null, viewModel.consumePendingPickSession())
        org.junit.Assert.assertFalse(tempReceiptFile.exists())
    }

    @Test
    fun `prepareEditExpense blocks settled expenses and allows unsettled expenses`() =
        runTest(dispatcher) {
            val settled = sampleOldExpense().copy(expenseId = "exp-paid", isSettled = true)
            val open = sampleOldExpense().copy(expenseId = "exp-open", isSettled = false)
            coEvery { expenseRepository.listHouseholdExpenses("house-1", any(), any()) } returns
                ExpenseResult.Success(listOf(settled, open))

            val viewModel = createStartedViewModel()
            advanceUntilIdle()

            viewModel.prepareEditExpense("exp-paid")
            assertEquals(null, viewModel.state.value.editingExpenseId)

            viewModel.prepareEditExpense("exp-open")
            assertEquals("exp-open", viewModel.state.value.editingExpenseId)
        }

    private fun sampleOldExpense() = com.unisplit.domain.expense.ExpenseSummary(
        expenseId = "exp-old",
        createdByMemberId = "member-a",
        createdAt = "2026-12-20T10:00:00Z",
        revisionCount = 1,
        currentRevision = com.unisplit.domain.expense.ExpenseRevision(
            revisionId = "rev-old",
            version = 1,
            payerMemberId = "member-a",
            amount = MinorAmount(10_000L),
            categoryId = "category-1",
            expenseDateIso = "2026-12-20",
            description = "Old Expense",
            reason = "",
            changedByMemberId = "member-a",
            status = "active",
            createdAt = "2026-12-20T10:00:00Z",
            splits = emptyList(),
            receiptPath = "house-1/old.jpg"
        )
    )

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
