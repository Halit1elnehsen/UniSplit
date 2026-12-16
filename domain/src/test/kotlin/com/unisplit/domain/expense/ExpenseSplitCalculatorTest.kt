package com.unisplit.domain.expense

import com.unisplit.domain.model.MinorAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseSplitCalculatorTest {
    @Test
    fun `equal split distributes remainder kurus in ascending memberId order`() {
        val result = ExpenseSplitCalculator.calculateEqualSplits(
            total = MinorAmount(100L),
            participantMemberIds = listOf("m-c", "m-a", "m-b")
        )

        assertTrue(result is ExpenseResult.Success)
        val splits = (result as ExpenseResult.Success).value
        assertEquals(
            listOf(
                ExpenseSplit("m-a", MinorAmount(34L)),
                ExpenseSplit("m-b", MinorAmount(33L)),
                ExpenseSplit("m-c", MinorAmount(33L))
            ),
            splits
        )
        assertEquals(100L, splits.sumOf { it.amount.value })
    }

    @Test
    fun `equal split handles minimum 1 kurus and maximum 10000000 kurus`() {
        val minResult = ExpenseSplitCalculator.calculateEqualSplits(
            total = MinorAmount(1L),
            participantMemberIds = listOf("m-b", "m-a")
        )
        assertEquals(
            ExpenseResult.Success(
                listOf(
                    ExpenseSplit("m-a", MinorAmount(1L)),
                    ExpenseSplit("m-b", MinorAmount(0L))
                )
            ),
            minResult
        )

        val maxResult = ExpenseSplitCalculator.calculateEqualSplits(
            total = MinorAmount(10_000_000L),
            participantMemberIds = listOf("m-1", "m-2", "m-3")
        )
        assertTrue(maxResult is ExpenseResult.Success)
        val maxSplits = (maxResult as ExpenseResult.Success).value
        assertEquals(10_000_000L, maxSplits.sumOf { it.amount.value })
    }

    @Test
    fun `equal split rejects zero over-max empty or duplicate participants`() {
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.calculateEqualSplits(MinorAmount(0L), listOf("m-1"))
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.calculateEqualSplits(MinorAmount(10_000_001L), listOf("m-1"))
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.calculateEqualSplits(MinorAmount(100L), emptyList())
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.calculateEqualSplits(MinorAmount(100L), listOf("m-1", "m-1"))
        )
    }

    @Test
    fun `custom split validates exact sum and deterministic sorting`() {
        val result = ExpenseSplitCalculator.validateCustomSplits(
            total = MinorAmount(1000L),
            splits = listOf(
                ExpenseSplit("m-b", MinorAmount(400L)),
                ExpenseSplit("m-a", MinorAmount(600L))
            )
        )

        assertEquals(
            ExpenseResult.Success(
                listOf(
                    ExpenseSplit("m-a", MinorAmount(600L)),
                    ExpenseSplit("m-b", MinorAmount(400L))
                )
            ),
            result
        )
    }

    @Test
    fun `custom split rejects mismatched sum duplicate members or overflow`() {
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.validateCustomSplits(
                total = MinorAmount(1000L),
                splits = listOf(ExpenseSplit("m-a", MinorAmount(999L)))
            )
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            ExpenseSplitCalculator.validateCustomSplits(
                total = MinorAmount(1000L),
                splits = listOf(
                    ExpenseSplit("m-a", MinorAmount(500L)),
                    ExpenseSplit("m-a", MinorAmount(500L))
                )
            )
        )
    }
}
