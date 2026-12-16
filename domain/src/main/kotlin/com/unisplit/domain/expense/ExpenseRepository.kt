package com.unisplit.domain.expense

interface ExpenseRepository {
    suspend fun listCategories(locale: String = "tr"): ExpenseResult<List<ExpenseCategory>>

    suspend fun createExpense(
        request: CreateExpenseRequest,
        idempotencyKey: String
    ): ExpenseResult<CreatedExpense>

    suspend fun listHouseholdExpenses(
        householdId: String,
        limit: Int = DEFAULT_PAGE_LIMIT,
        offset: Int = 0
    ): ExpenseResult<List<ExpenseSummary>>

    suspend fun getExpenseRevisions(
        householdId: String,
        expenseId: String
    ): ExpenseResult<List<ExpenseRevision>>

    companion object {
        const val DEFAULT_PAGE_LIMIT = 50
    }
}
