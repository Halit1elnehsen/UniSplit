package com.unisplit.domain.expense

import com.unisplit.domain.model.MinorAmount

data class ExpenseCategory(val id: String, val code: String, val label: String)

enum class SplitMode(val wireValue: String) {
    EQUAL("equal"),
    CUSTOM("custom")
}

data class ExpenseSplit(val memberId: String, val amount: MinorAmount)

data class CreateExpenseRequest(
    val householdId: String,
    val payerMemberId: String,
    val categoryId: String,
    val amount: MinorAmount,
    val expenseDateIso: String,
    val splitMode: SplitMode,
    val participantMemberIds: List<String> = emptyList(),
    val customSplits: List<ExpenseSplit> = emptyList(),
    val description: String = ""
)

data class CreatedExpense(
    val expenseId: String,
    val revisionId: String,
    val version: Int,
    val periodId: String,
    val amount: MinorAmount,
    val splits: List<ExpenseSplit>
)

data class ExpenseRevision(
    val revisionId: String,
    val version: Int,
    val payerMemberId: String,
    val amount: MinorAmount,
    val categoryId: String,
    val expenseDateIso: String,
    val description: String,
    val reason: String,
    val changedByMemberId: String,
    val status: String,
    val createdAt: String,
    val splits: List<ExpenseSplit>
)

data class ExpenseSummary(
    val expenseId: String,
    val createdByMemberId: String,
    val createdAt: String,
    val revisionCount: Int,
    val currentRevision: ExpenseRevision
)

enum class ExpenseError {
    AuthRequired,
    Forbidden,
    InvalidInput,
    PeriodClosed,
    PendingConflict,
    IdempotencyConflict,
    NotFound,
    NetworkUnavailable,
    NotConfigured,
    Unknown
}

sealed interface ExpenseResult<out T> {
    data class Success<T>(val value: T) : ExpenseResult<T>

    data class Failure(val error: ExpenseError) : ExpenseResult<Nothing>
}
