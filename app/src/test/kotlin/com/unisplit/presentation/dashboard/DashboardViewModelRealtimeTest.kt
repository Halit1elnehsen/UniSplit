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
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationTokenGenerator
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.realtime.HouseholdRealtimeEvent
import com.unisplit.domain.realtime.HouseholdRealtimeRepository
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelRealtimeTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `two-user realtime sync updates member B and isolates house-2`() = runTest(dispatcher) {
        val hub = FakeRealtimeHub()
        var house1Snapshot = sampleHouse1Snapshot()
        var house1Balances = HouseholdBalance("house-1", emptyList(), emptyList())
        var house1Expenses = emptyList<ExpenseSummary>()
        var house1Settlements = emptyList<SettlementRecord>()

        val userB = createSession(
            hub = hub,
            householdProvider = { HouseholdResult.Success(house1Snapshot) },
            balanceProvider = { BalanceResult.Success(house1Balances) },
            expensesProvider = { ExpenseResult.Success(house1Expenses) },
            settlementsProvider = { SettlementResult.Success(house1Settlements) }
        )
        val userC = createSession(
            hub = hub,
            householdProvider = { HouseholdResult.Success(sampleHouse2Snapshot()) },
            balanceProvider = {
                BalanceResult.Success(HouseholdBalance("house-2", emptyList(), emptyList()))
            },
            expensesProvider = { ExpenseResult.Success(emptyList()) },
            settlementsProvider = { SettlementResult.Success(emptyList()) }
        )

        userB.viewModel.start("user-b", "b@example.invalid")
        userC.viewModel.start("user-c", "c@example.invalid")
        advanceUntilIdle()

        assertEquals(1, hub.subscriptionStarts["house-1"])
        assertEquals(1, hub.subscriptionStarts["house-2"])

        house1Snapshot = house1Snapshot.copy(
            members = house1Snapshot.members + HouseholdMember("member-d", "Member D", "member")
        )
        house1Balances = sampleHouse1Balance()
        house1Expenses = listOf(sampleExpense())
        house1Settlements = listOf(sampleSettlement())

        // Burst of 3 realtime events on house-1 coalesces into one sync.
        repeat(3) { hub.emit("house-1", HouseholdRealtimeEvent.DATA_CHANGED) }
        advanceTimeBy(300L)
        advanceUntilIdle()

        assertEquals(1, userB.viewModel.state.value.expenses.size)
        assertEquals(
            30_000L,
            userB.viewModel.state.value.expenses.first().currentRevision.amount.value
        )
        assertEquals(
            15_000L,
            userB.viewModel.state.value.balance?.pairs?.first()?.amount?.value
        )
        assertEquals(3, userB.viewModel.state.value.household?.members?.size)
        assertEquals(1, userB.viewModel.state.value.settlements.size)
        coVerify(exactly = 2) { userB.householdRepo.getMyHousehold() }
        coVerify(exactly = 1) { userC.householdRepo.getMyHousehold() }

        userB.viewModel.clear()
        userC.viewModel.clear()
        advanceUntilIdle()
    }

    @Test
    fun `reconnect triggers immediate resync and clear cancels subscription`() =
        runTest(dispatcher) {
            val hub = FakeRealtimeHub()
            val house = HouseholdSnapshot(
                householdId = "house-1",
                currentMemberId = "member-a",
                name = "Home",
                members = listOf(HouseholdMember("member-a", "Member A", "owner"))
            )
            val session = createSession(
                hub = hub,
                householdProvider = { HouseholdResult.Success(house) },
                balanceProvider = {
                    BalanceResult.Success(HouseholdBalance("house-1", emptyList(), emptyList()))
                },
                expensesProvider = { ExpenseResult.Success(emptyList()) },
                settlementsProvider = { SettlementResult.Success(emptyList()) }
            )

            session.viewModel.start("user-a", "a@example.invalid")
            advanceUntilIdle()
            coVerify(exactly = 1) { session.householdRepo.getMyHousehold() }

            // Reconnect triggers resync immediately without duplicate subscription.
            hub.emit("house-1", HouseholdRealtimeEvent.RECONNECTED)
            advanceUntilIdle()
            coVerify(exactly = 2) { session.householdRepo.getMyHousehold() }
            assertEquals(1, hub.subscriptionStarts["house-1"])

            // Clear unsubscribes; subsequent events do not trigger RPCs.
            session.viewModel.clear()
            advanceUntilIdle()
            assertEquals(0, hub.activeSubscriptions["house-1"] ?: 0)
            hub.emit("house-1", HouseholdRealtimeEvent.DATA_CHANGED)
            advanceTimeBy(400L)
            advanceUntilIdle()
            coVerify(exactly = 2) { session.householdRepo.getMyHousehold() }
        }

    @Test
    fun `pullToRefresh preserves existing data and unsaved forms even on network failure`() =
        runTest(dispatcher) {
            val hub = FakeRealtimeHub()
            val house = HouseholdSnapshot(
                householdId = "house-1",
                currentMemberId = "member-a",
                name = "Home",
                members = listOf(
                    HouseholdMember("member-a", "Member A", "owner"),
                    HouseholdMember("member-b", "Member B", "member")
                )
            )
            val initialBalance = HouseholdBalance(
                "house-1",
                listOf(BalancePair("member-a", "member-b", MinorAmount(8_000))),
                listOf(MemberBalance("member-a", -8_000), MemberBalance("member-b", 8_000))
            )
            var failNext = false
            val session = createSession(
                hub = hub,
                householdProvider = {
                    if (failNext) {
                        HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
                    } else {
                        HouseholdResult.Success(house)
                    }
                },
                balanceProvider = { BalanceResult.Success(initialBalance) },
                expensesProvider = { ExpenseResult.Success(emptyList()) },
                settlementsProvider = { SettlementResult.Success(emptyList()) }
            )

            session.viewModel.start("user-a", "a@example.invalid")
            advanceUntilIdle()

            // Enter unsaved form data.
            session.viewModel.onExpenseDescriptionChanged("Electricity")
            session.viewModel.onExpenseAmountChanged("420.50")
            session.viewModel.onExpensePayerChanged("member-b")
            session.viewModel.onPaymentReasonChanged("Transfer note")

            // Pull to refresh succeeds: preserves unsaved form inputs and keeps isLoading false.
            session.viewModel.pullToRefresh()
            advanceUntilIdle()
            assertFalse(session.viewModel.state.value.isLoading)
            assertFalse(session.viewModel.state.value.isRefreshing)
            assertEquals("Electricity", session.viewModel.state.value.expenseDescription)
            assertEquals("420.50", session.viewModel.state.value.expenseAmount)
            assertEquals("member-b", session.viewModel.state.value.expensePayerMemberId)
            assertEquals("Transfer note", session.viewModel.state.value.paymentReason)
            assertEquals(initialBalance, session.viewModel.state.value.balance)

            // Pull to refresh encounters network error: preserves data & notifies user.
            failNext = true
            session.viewModel.pullToRefresh()
            advanceUntilIdle()
            assertFalse(session.viewModel.state.value.isLoading)
            assertFalse(session.viewModel.state.value.isRefreshing)
            assertEquals(house, session.viewModel.state.value.household)
            assertEquals(initialBalance, session.viewModel.state.value.balance)
            assertEquals("Electricity", session.viewModel.state.value.expenseDescription)
            assertTrue(session.viewModel.state.value.error == null)
            assertEquals(DashboardLoadError.NETWORK, session.viewModel.state.value.actionError)
            assertEquals(DashboardFeedback.REFRESH_FAILED, session.viewModel.state.value.feedback)

            session.viewModel.clear()
            advanceUntilIdle()
        }

    @Test
    fun `pendingResync queued during active sync executes immediately after completion`() =
        runTest(dispatcher) {
            val hub = FakeRealtimeHub()
            val house = sampleHouse1Snapshot()
            val gate = CompletableDeferred<Unit>()
            var callCount = 0
            var currentExpenses = emptyList<ExpenseSummary>()
            val householdRepo = mockk<HouseholdRepository>()
            val balanceRepo = mockk<HouseholdBalanceRepository>()
            val expenseRepo = mockk<ExpenseRepository>()
            val settlementRepo = mockk<SettlementRepository>()
            val tokenGenerator = mockk<InvitationTokenGenerator>()
            coEvery { householdRepo.getMyHousehold() } coAnswers {
                callCount += 1
                if (callCount == 2) gate.await()
                HouseholdResult.Success(house)
            }
            coEvery { balanceRepo.getBalances(any()) } returns BalanceResult.Success(
                HouseholdBalance("house-1", emptyList(), emptyList())
            )
            coEvery { balanceRepo.getPeriodBalances(any(), any()) } returns BalanceResult.Success(
                HouseholdPeriodBalance("house-1", BalancePeriod(2026, 12), emptyList(), emptyList())
            )
            coEvery { expenseRepo.listHouseholdExpenses(any(), any(), any()) } coAnswers {
                ExpenseResult.Success(currentExpenses)
            }
            coEvery { expenseRepo.listCategories(any()) } returns ExpenseResult.Success(
                listOf(ExpenseCategory("cat-1", "food", "Food"))
            )
            coEvery { settlementRepo.listHouseholdSettlements(any(), any(), any()) } returns
                SettlementResult.Success(emptyList())

            val vm = DashboardViewModel(
                householdRepo,
                balanceRepo,
                expenseRepo,
                settlementRepo,
                tokenGenerator,
                hub
            )
            vm.start("user-b", "b@example.invalid")
            advanceUntilIdle()
            assertEquals(1, callCount)

            // Start sync #2 (suspended on gate) and queue pendingResync while it is active.
            vm.pullToRefresh()
            advanceTimeBy(10L)
            assertEquals(2, callCount)
            currentExpenses = listOf(sampleExpense())
            hub.emit("house-1", HouseholdRealtimeEvent.RECONNECTED)
            advanceTimeBy(10L)

            // Release sync #2; queued sync #3 must execute instead of being dropped.
            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(3, callCount)
            assertEquals(1, vm.state.value.expenses.size)
            assertEquals(30_000L, vm.state.value.expenses.first().currentRevision.amount.value)
            vm.clear()
            advanceUntilIdle()
        }

    @Test
    fun `manual pullToRefresh during automatic sync keeps indicator and reports failure`() =
        runTest(dispatcher) {
            val hub = FakeRealtimeHub()
            val house = sampleHouse1Snapshot()
            val autoSyncGate = CompletableDeferred<Unit>()
            val manualSyncGate = CompletableDeferred<Unit>()
            var callCount = 0
            val session = createSession(
                hub = hub,
                householdProvider = { HouseholdResult.Success(house) },
                balanceProvider = { BalanceResult.Success(sampleHouse1Balance()) },
                expensesProvider = { ExpenseResult.Success(listOf(sampleExpense())) },
                settlementsProvider = { SettlementResult.Success(emptyList()) }
            )
            coEvery { session.householdRepo.getMyHousehold() } coAnswers {
                callCount += 1
                when (callCount) {
                    2 -> {
                        autoSyncGate.await()
                        HouseholdResult.Success(house)
                    }
                    3 -> {
                        manualSyncGate.await()
                        HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
                    }
                    else -> HouseholdResult.Success(house)
                }
            }

            session.viewModel.start("user-b", "b@example.invalid")
            advanceUntilIdle()
            assertEquals(1, callCount)

            // Trigger automatic background sync #2 and pause it mid-flight.
            hub.emit("house-1", HouseholdRealtimeEvent.RECONNECTED)
            advanceTimeBy(10L)
            assertEquals(2, callCount)
            assertFalse(session.viewModel.state.value.isRefreshing)

            // User pulls to refresh while automatic sync #2 is still active.
            session.viewModel.pullToRefresh()
            assertTrue(session.viewModel.state.value.isRefreshing)

            // Automatic sync #2 finishes -> indicator stays true while queued manual sync #3 runs.
            autoSyncGate.complete(Unit)
            advanceTimeBy(10L)
            assertEquals(3, callCount)
            assertTrue(session.viewModel.state.value.isRefreshing)

            // Manual sync #3 fails -> existing data preserved, indicator cleared, error toast shown.
            manualSyncGate.complete(Unit)
            advanceUntilIdle()
            assertFalse(session.viewModel.state.value.isRefreshing)
            assertEquals(house, session.viewModel.state.value.household)
            assertEquals(1, session.viewModel.state.value.expenses.size)
            assertEquals(DashboardLoadError.NETWORK, session.viewModel.state.value.actionError)
            assertEquals(DashboardFeedback.REFRESH_FAILED, session.viewModel.state.value.feedback)
            session.viewModel.clear()
            advanceUntilIdle()
        }

    private data class TestSession(
        val viewModel: DashboardViewModel,
        val householdRepo: HouseholdRepository
    )

    private fun sampleHouse1Snapshot() = HouseholdSnapshot(
        householdId = "house-1",
        currentMemberId = "member-b",
        name = "Campus 4B",
        members = listOf(
            HouseholdMember("member-a", "Member A", "owner"),
            HouseholdMember("member-b", "Member B", "member")
        )
    )

    private fun sampleHouse2Snapshot() = HouseholdSnapshot(
        householdId = "house-2",
        currentMemberId = "member-c",
        name = "Other House",
        members = listOf(HouseholdMember("member-c", "Member C", "owner"))
    )

    private fun sampleHouse1Balance() = HouseholdBalance(
        householdId = "house-1",
        pairs = listOf(BalancePair("member-b", "member-a", MinorAmount(15_000))),
        members = listOf(
            MemberBalance("member-a", 15_000),
            MemberBalance("member-b", -15_000)
        )
    )

    private fun sampleExpense() = ExpenseSummary(
        expenseId = "exp-1",
        createdByMemberId = "member-a",
        createdAt = "2026-12-21T00:00:00Z",
        revisionCount = 1,
        currentRevision = ExpenseRevision(
            revisionId = "rev-1",
            version = 1,
            payerMemberId = "member-a",
            amount = MinorAmount(30_000),
            categoryId = "cat-1",
            expenseDateIso = "2026-12-21",
            description = "Groceries",
            reason = "",
            changedByMemberId = "member-a",
            status = "active",
            createdAt = "2026-12-21T00:00:00Z",
            splits = emptyList()
        )
    )

    private fun sampleSettlement() = SettlementRecord(
        settlementId = "set-1",
        payerMemberId = "member-b",
        receiverMemberId = "member-a",
        amount = MinorAmount(5_000),
        status = "pending",
        reason = "Partial",
        reversed = false,
        createdAt = "2026-12-21T00:00:00Z"
    )

    private fun createSession(
        hub: FakeRealtimeHub,
        householdProvider: () -> HouseholdResult<HouseholdSnapshot>,
        balanceProvider: () -> BalanceResult<HouseholdBalance>,
        expensesProvider: () -> ExpenseResult<List<ExpenseSummary>>,
        settlementsProvider: () -> SettlementResult<List<SettlementRecord>>
    ): TestSession {
        val householdRepo = mockk<HouseholdRepository>()
        val balanceRepo = mockk<HouseholdBalanceRepository>()
        val expenseRepo = mockk<ExpenseRepository>()
        val settlementRepo = mockk<SettlementRepository>()
        val tokenGenerator = mockk<InvitationTokenGenerator>()
        coEvery { householdRepo.getMyHousehold() } coAnswers { householdProvider() }
        coEvery { balanceRepo.getBalances(any()) } coAnswers { balanceProvider() }
        coEvery { balanceRepo.getPeriodBalances(any(), any()) } coAnswers {
            BalanceResult.Success(
                HouseholdPeriodBalance(
                    firstArg(),
                    BalancePeriod(2026, 12),
                    emptyList(),
                    emptyList()
                )
            )
        }
        coEvery { expenseRepo.listHouseholdExpenses(any(), any(), any()) } coAnswers {
            expensesProvider()
        }
        coEvery { expenseRepo.listCategories(any()) } returns ExpenseResult.Success(
            listOf(ExpenseCategory("cat-1", "food", "Food"))
        )
        coEvery { settlementRepo.listHouseholdSettlements(any(), any(), any()) } coAnswers {
            settlementsProvider()
        }
        val vm = DashboardViewModel(
            householdRepo,
            balanceRepo,
            expenseRepo,
            settlementRepo,
            tokenGenerator,
            hub
        )
        return TestSession(vm, householdRepo)
    }

    private class FakeRealtimeHub : HouseholdRealtimeRepository {
        private val flows = mutableMapOf<String, MutableSharedFlow<HouseholdRealtimeEvent>>()
        val subscriptionStarts = mutableMapOf<String, Int>()
        val activeSubscriptions = mutableMapOf<String, Int>()

        override fun observeHousehold(householdId: String): Flow<HouseholdRealtimeEvent> {
            val shared = flows.getOrPut(householdId) {
                MutableSharedFlow(extraBufferCapacity = 16)
            }
            return shared
                .onStart {
                    subscriptionStarts[householdId] = (subscriptionStarts[householdId] ?: 0) + 1
                    activeSubscriptions[householdId] = (activeSubscriptions[householdId] ?: 0) + 1
                }
                .onCompletion {
                    activeSubscriptions[householdId] =
                        ((activeSubscriptions[householdId] ?: 1) - 1).coerceAtLeast(0)
                }
        }

        suspend fun emit(householdId: String, event: HouseholdRealtimeEvent) {
            flows.getOrPut(householdId) { MutableSharedFlow(extraBufferCapacity = 16) }.emit(event)
        }
    }
}
