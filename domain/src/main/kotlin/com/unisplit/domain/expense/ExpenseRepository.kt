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

    suspend fun updateExpense(
        request: UpdateExpenseRequest,
        idempotencyKey: String
    ): ExpenseResult<CreatedExpense> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    suspend fun cancelExpense(
        householdId: String,
        expenseId: String,
        expectedVersion: Int,
        reason: String,
        idempotencyKey: String
    ): ExpenseResult<Unit> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    suspend fun uploadReceipt(
        householdId: String,
        bytes: ByteArray,
        contentType: String = "image/jpeg"
    ): ExpenseResult<String> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    suspend fun attachReceipt(
        householdId: String,
        expenseId: String,
        revisionId: String,
        storagePath: String
    ): ExpenseResult<Unit> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    suspend fun downloadReceipt(storagePath: String): ExpenseResult<ByteArray> =
        ExpenseResult.Failure(ExpenseError.NotConfigured)

    companion object {
        const val DEFAULT_PAGE_LIMIT = 50
    }
}
