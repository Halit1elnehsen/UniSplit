package com.unisplit.presentation.uifidelity.integration

import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.presentation.dashboard.DashboardUiState
import com.unisplit.presentation.uifidelity.model.FidelitySettlementStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FidelityUiMapperTest {
    @Test
    fun dashboardUsesOnlyCurrentMembersPairwiseDebtAndReceivable() {
        val state = stateWithHousehold()

        val summary = FidelityUiMapper.dashboardSummary(state)

        assertEquals(-200L, summary.netBalanceMinor)
        assertEquals(500L, summary.totalDebtMinor)
        assertEquals(300L, summary.totalReceivableMinor)
        assertEquals("Ada", summary.currentUserDisplayName)
        assertEquals(null, summary.monthlyHouseTotalMinor)
        assertEquals(null, summary.myShareMinor)
    }

    @Test
    fun dashboardDoesNotInventZeroBalancesWhenHouseholdDataIsUnavailable() {
        val summary = FidelityUiMapper.dashboardSummary(DashboardUiState())

        assertEquals(null, summary.netBalanceMinor)
        assertEquals(null, summary.totalDebtMinor)
        assertEquals(null, summary.totalReceivableMinor)
        assertEquals(null, summary.monthlyHouseTotalMinor)
        assertEquals(null, summary.myShareMinor)
    }

    @Test
    fun dashboardMapsRealMonthlyTotalsAndZeroForCurrentPeriodAndIgnoresStalePeriod() {
        val period = BalancePeriod(2026, 12)
        val withExpenses = stateWithHousehold().copy(
            periodBalance = HouseholdPeriodBalance(
                householdId = "house-1",
                period = period,
                pairs = emptyList(),
                members = emptyList(),
                monthlyHouseTotalMinor = 42_000L,
                myShareMinor = 14_000L
            )
        )
        val summary = FidelityUiMapper.dashboardSummary(withExpenses, period)
        assertEquals(42_000L, summary.monthlyHouseTotalMinor)
        assertEquals(14_000L, summary.myShareMinor)

        val emptyMonth = stateWithHousehold().copy(
            periodBalance = HouseholdPeriodBalance(
                householdId = "house-1",
                period = period,
                pairs = emptyList(),
                members = emptyList(),
                monthlyHouseTotalMinor = 0L,
                myShareMinor = 0L
            )
        )
        val emptySummary = FidelityUiMapper.dashboardSummary(emptyMonth, period)
        assertEquals(0L, emptySummary.monthlyHouseTotalMinor)
        assertEquals(0L, emptySummary.myShareMinor)

        val staleSummary = FidelityUiMapper.dashboardSummary(
            withExpenses,
            BalancePeriod(2027, 1)
        )
        assertEquals(null, staleSummary.monthlyHouseTotalMinor)
        assertEquals(null, staleSummary.myShareMinor)
    }

    @Test
    fun debtMappingSubtractsOnlyPendingReservationsAndKeepsDirection() {
        val state = stateWithHousehold(
            settlements = listOf(
                SettlementRecord("pending", "member-a", "member-b", MinorAmount(125), "pending"),
                SettlementRecord("confirmed", "member-a", "member-b", MinorAmount(50), "confirmed")
            )
        )

        val debts = FidelityUiMapper.debts(state)

        val toB = debts.single { it.otherMemberId == "member-b" }
        val fromC = debts.single { it.otherMemberId == "member-c" }
        assertTrue(toB.iOwe)
        assertEquals(500L, toB.totalAmountMinor)
        assertEquals(125L, toB.pendingReservedMinor)
        assertEquals(375L, toB.payableMinor)
        assertFalse(fromC.iOwe)
        assertEquals(300L, fromC.totalAmountMinor)
        assertEquals(0L, fromC.pendingReservedMinor)
    }

    @Test
    fun expenseMappingUsesCurrentRevisionAndRealRevisionHistory() {
        val state = stateWithHousehold().copy(
            categories = listOf(ExpenseCategory("cat-1", "food", "Food")),
            expenses = listOf(
                ExpenseSummary(
                    expenseId = "expense-1",
                    createdByMemberId = "member-a",
                    createdAt = "2026-12-18T12:00:00Z",
                    revisionCount = 2,
                    currentRevision = ExpenseRevision(
                        revisionId = "revision-2",
                        version = 2,
                        payerMemberId = "member-b",
                        amount = MinorAmount(101),
                        categoryId = "cat-1",
                        expenseDateIso = "2026-12-18",
                        description = "Groceries",
                        reason = "corrected",
                        changedByMemberId = "member-a",
                        status = "active",
                        createdAt = "2026-12-18T12:00:00Z",
                        splits = listOf(
                            ExpenseSplit("member-a", MinorAmount(51)),
                            ExpenseSplit("member-b", MinorAmount(50))
                        )
                    )
                )
            )
        )

        val currentRevision = state.expenses.single().currentRevision
        val mapped = FidelityUiMapper.expenses(
            state,
            mapOf(
                "expense-1" to listOf(
                    currentRevision.copy(version = 1, reason = "created"),
                    currentRevision
                )
            )
        ).single()

        assertEquals("Groceries", mapped.title)
        assertEquals("Food", mapped.categoryLabel)
        assertEquals("member-b", mapped.payerMemberId)
        assertEquals("Ben", mapped.payerName)
        assertEquals(101L, mapped.amountMinor)
        assertTrue(mapped.isCreator)
        assertFalse(mapped.isCancelled)
        assertEquals(listOf(51L, 50L), mapped.shares.map { it.amountMinor })
        assertEquals(2, mapped.revisions.size)
        assertTrue(mapped.revisions.any { it.reason == "corrected" })
    }

    @Test
    fun settlementMappingPreservesStatusesAndPartyCapabilities() {
        val state = stateWithHousehold(
            settlements = listOf(
                SettlementRecord(
                    "pending",
                    "member-a",
                    "member-b",
                    MinorAmount(25),
                    "pending"
                ),
                SettlementRecord(
                    "paid",
                    "member-c",
                    "member-a",
                    MinorAmount(75),
                    "confirmed",
                    reversed = true
                )
            )
        )

        val mapped = FidelityUiMapper.settlements(state)

        assertEquals(FidelitySettlementStatus.PENDING, mapped[0].status)
        assertTrue(mapped[0].isCurrentUserPayer)
        assertFalse(mapped[0].isCurrentUserReceiver)
        assertEquals("Ben", mapped[0].receiverName)
        assertEquals(FidelitySettlementStatus.CONFIRMED, mapped[1].status)
        assertTrue(mapped[1].isReversed)
    }

    @Test
    fun referenceDebtAndPendingPaymentScenarioComputesExactPayableRemaining() {
        val state = DashboardUiState(
            userId = "user-a",
            household = HouseholdSnapshot(
                householdId = "house-1",
                currentMemberId = "member-a",
                name = "Kampüs 4B Daire",
                members = listOf(
                    HouseholdMember("member-a", "Emre Kaya", "owner"),
                    HouseholdMember("member-b", "Selin Demir", "member")
                )
            ),
            balance = HouseholdBalance(
                householdId = "house-1",
                pairs = listOf(BalancePair("member-a", "member-b", MinorAmount(32_000L))),
                members = listOf(
                    MemberBalance("member-a", -32_000L),
                    MemberBalance("member-b", 32_000L)
                )
            ),
            settlements = listOf(
                SettlementRecord(
                    settlementId = "set-pending",
                    payerMemberId = "member-a",
                    receiverMemberId = "member-b",
                    amount = MinorAmount(20_000L),
                    status = "pending"
                )
            )
        )

        val summary = FidelityUiMapper.dashboardSummary(state)
        val debt = FidelityUiMapper.debts(state).single()

        assertEquals(-32_000L, summary.netBalanceMinor)
        assertEquals(32_000L, summary.totalDebtMinor)
        assertEquals(0L, summary.totalReceivableMinor)
        assertEquals(1, summary.pendingPaymentsCount)
        assertEquals(32_000L, debt.totalAmountMinor)
        assertEquals(20_000L, debt.pendingReservedMinor)
        assertEquals(12_000L, debt.payableMinor)
    }

    private fun stateWithHousehold(
        settlements: List<SettlementRecord> = emptyList()
    ): DashboardUiState {
        val household = HouseholdSnapshot(
            householdId = "house-1",
            currentMemberId = "member-a",
            name = "House 1",
            members = listOf(
                HouseholdMember("member-a", "Ada", "owner"),
                HouseholdMember("member-b", "Ben", "member"),
                HouseholdMember("member-c", "Cem", "member")
            )
        )
        val balance = HouseholdBalance(
            householdId = "house-1",
            pairs = listOf(
                BalancePair("member-a", "member-b", MinorAmount(500)),
                BalancePair("member-c", "member-a", MinorAmount(300))
            ),
            members = listOf(
                MemberBalance("member-a", -200),
                MemberBalance("member-b", 500),
                MemberBalance("member-c", -300)
            )
        )
        return DashboardUiState(
            userId = "user-a",
            household = household,
            balance = balance,
            settlements = settlements
        )
    }
}
