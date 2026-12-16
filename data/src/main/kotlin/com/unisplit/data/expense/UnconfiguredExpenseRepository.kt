package com.unisplit.data.expense

import com.unisplit.domain.expense.CreateExpenseRequest
import com.unisplit.domain.expense.CreatedExpense
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSummary

class UnconfiguredExpenseRepository : ExpenseRepository {
    override suspend fun listCategories(locale: String): ExpenseResult<List<ExpenseCategory>> =
        ExpenseResult.Failure(ExpenseError.NotConfigured)

    override suspend fun createExpense(
        request: CreateExpenseRequest,
        idempotencyKey: String
    ): ExpenseResult<CreatedExpense> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    override suspend fun listHouseholdExpenses(
        householdId: String,
        limit: Int,
        offset: Int
    ): ExpenseResult<List<ExpenseSummary>> = ExpenseResult.Failure(ExpenseError.NotConfigured)

    override suspend fun getExpenseRevisions(
        householdId: String,
        expenseId: String
    ): ExpenseResult<List<ExpenseRevision>> = ExpenseResult.Failure(ExpenseError.NotConfigured)
}
