package com.unisplit.domain.expense

import com.unisplit.domain.model.MinorAmount

object ExpenseSplitCalculator {
    const val MIN_EXPENSE_KURUS = 1L
    const val MAX_EXPENSE_KURUS = 10_000_000L
    const val MAX_PARTICIPANTS = 20

    fun calculateEqualSplits(
        total: MinorAmount,
        participantMemberIds: List<String>
    ): ExpenseResult<List<ExpenseSplit>> {
        val normalizedIds = participantMemberIds.map { it.trim() }
        val isValid = total.value in MIN_EXPENSE_KURUS..MAX_EXPENSE_KURUS &&
            normalizedIds.size in 1..MAX_PARTICIPANTS &&
            normalizedIds.all { it.isNotEmpty() } &&
            normalizedIds.toSet().size == normalizedIds.size

        return if (!isValid) {
            ExpenseResult.Failure(ExpenseError.InvalidInput)
        } else {
            val sorted = normalizedIds.sorted()
            val count = sorted.size.toLong()
            val base = total.value / count
            val remainder = total.value % count
            val splits = sorted.mapIndexed { index, memberId ->
                val share = base + if (index.toLong() < remainder) 1L else 0L
                ExpenseSplit(memberId = memberId, amount = MinorAmount(share))
            }
            ExpenseResult.Success(splits)
        }
    }

    fun validateCustomSplits(
        total: MinorAmount,
        splits: List<ExpenseSplit>
    ): ExpenseResult<List<ExpenseSplit>> {
        val normalized = splits.map { it.copy(memberId = it.memberId.trim()) }
        val ids = normalized.map { it.memberId }
        val basicValid = total.value in MIN_EXPENSE_KURUS..MAX_EXPENSE_KURUS &&
            normalized.size in 1..MAX_PARTICIPANTS &&
            ids.all { it.isNotEmpty() } &&
            ids.toSet().size == ids.size &&
            normalized.all { it.amount.value in 0L..MAX_EXPENSE_KURUS }

        return if (!basicValid) {
            ExpenseResult.Failure(ExpenseError.InvalidInput)
        } else {
            val sorted = normalized.sortedBy { it.memberId }
            val sum = runCatching {
                sorted.fold(0L) { acc, item -> Math.addExact(acc, item.amount.value) }
            }.getOrNull()
            if (sum == total.value) {
                ExpenseResult.Success(sorted)
            } else {
                ExpenseResult.Failure(ExpenseError.InvalidInput)
            }
        }
    }
}
