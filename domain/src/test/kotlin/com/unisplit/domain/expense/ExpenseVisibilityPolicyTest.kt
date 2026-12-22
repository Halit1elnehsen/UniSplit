package com.unisplit.domain.expense

import com.unisplit.domain.model.MinorAmount
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseVisibilityPolicyTest {
    private val now = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()

    @Test
    fun removesPaidExpensesFromActiveImmediatelyAndHidesFromPaidAfterSevenDays() {
        val unsettledOld = sampleExpense(
            id = "e-unsettled",
            isSettled = false,
            settledAt = null
        )
        val settledSixDaysAgo = sampleExpense(
            id = "e-paid-recent",
            isSettled = true,
            settledAt = "2026-12-16T12:00:00Z"
        )
        val settledSevenDaysAgo = sampleExpense(
            id = "e-paid-hidden",
            isSettled = true,
            settledAt = "2026-12-15T12:00:00Z"
        )
        val cancelled = sampleExpense(
            id = "e-cancelled",
            status = "cancelled",
            isSettled = false,
            settledAt = null
        )

        val all = listOf(unsettledOld, settledSixDaysAgo, settledSevenDaysAgo, cancelled)
        val activeList = ExpenseVisibilityPolicy.filterActiveList(all)
        val paidList = ExpenseVisibilityPolicy.filterPaidExpenses(all, now)

        // Paid expenses removed from Active Expenses IMMEDIATELY (even if settled < 7 days ago)
        assertEquals(
            listOf("e-unsettled", "e-cancelled"),
            activeList.map { it.expenseId }
        )
        // Paid Expenses shows settled items for 7 days, then hides them (>= 7 days)
        assertEquals(
            listOf("e-paid-recent"),
            paidList.map { it.expenseId }
        )
        assertFalse(ExpenseVisibilityPolicy.isHiddenFromPaidList(settledSixDaysAgo, now))
        assertTrue(ExpenseVisibilityPolicy.isHiddenFromPaidList(settledSevenDaysAgo, now))
    }

    private fun sampleExpense(
        id: String,
        status: String = "active",
        isSettled: Boolean,
        settledAt: String?
    ): ExpenseSummary = ExpenseSummary(
        expenseId = id,
        createdByMemberId = "m-1",
        createdAt = "2026-12-01T10:00:00Z",
        revisionCount = 1,
        currentRevision = ExpenseRevision(
            revisionId = "r-$id",
            version = 1,
            payerMemberId = "m-1",
            amount = MinorAmount(10_000L),
            categoryId = "cat-1",
            expenseDateIso = "2026-12-01",
            description = "Market",
            reason = "",
            changedByMemberId = "m-1",
            status = status,
            createdAt = "2026-12-01T10:00:00Z",
            splits = listOf(
                ExpenseSplit("m-1", MinorAmount(5_000L)),
                ExpenseSplit("m-2", MinorAmount(5_000L))
            )
        ),
        isSettled = isSettled,
        settledAt = settledAt
    )
}
