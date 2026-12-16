package com.unisplit.data.expense

import com.unisplit.domain.expense.CreateExpenseRequest
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.SplitMode
import com.unisplit.domain.model.MinorAmount
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteExpenseRepositoryTest {
    @Test
    fun `listCategories decodes localized categories`() = runTest {
        val gateway = mockk<ExpenseGateway>()
        coEvery { gateway.call("list_categories", any()) } returns buildJsonObject {
            put("ok", true)
            put(
                "data",
                buildJsonObject {
                    put(
                        "categories",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("category_id", "cat-1")
                                    put("code", "groceries")
                                    put("label", "Market")
                                }
                            )
                        }
                    )
                }
            )
        }

        val repo = RemoteExpenseRepository(gateway)
        val result = repo.listCategories("tr")

        assertTrue(result is ExpenseResult.Success)
        val cats = (result as ExpenseResult.Success).value
        assertEquals(1, cats.size)
        assertEquals("groceries", cats[0].code)
    }

    @Test
    fun `createExpense validates splits locally before calling gateway`() = runTest {
        val gateway = mockk<ExpenseGateway>(relaxed = true)
        val repo = RemoteExpenseRepository(gateway)

        val badCustom = CreateExpenseRequest(
            householdId = "h-1",
            payerMemberId = "m-1",
            categoryId = "cat-1",
            amount = MinorAmount(1000L),
            expenseDateIso = "2026-12-16",
            splitMode = SplitMode.CUSTOM,
            customSplits = listOf(ExpenseSplit("m-1", MinorAmount(999L)))
        )

        val result = repo.createExpense(badCustom, "key-1")

        assertEquals(ExpenseResult.Failure(ExpenseError.InvalidInput), result)
        coVerify(exactly = 0) { gateway.call(any(), any()) }
    }

    @Test
    fun `createExpense decodes equal split RPC response`() = runTest {
        val gateway = mockk<ExpenseGateway>()
        coEvery { gateway.call("create_expense", any()) } returns buildJsonObject {
            put("ok", true)
            put(
                "data",
                buildJsonObject {
                    put("expense_id", "exp-1")
                    put("revision_id", "rev-1")
                    put("version", 1)
                    put("period_id", "per-1")
                    put("amount_minor", 100L)
                    put(
                        "splits",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("member_id", "m-1")
                                    put("amount_minor", 50L)
                                }
                            )
                            add(
                                buildJsonObject {
                                    put("member_id", "m-2")
                                    put("amount_minor", 50L)
                                }
                            )
                        }
                    )
                }
            )
        }

        val repo = RemoteExpenseRepository(gateway)
        val request = CreateExpenseRequest(
            householdId = "h-1",
            payerMemberId = "m-1",
            categoryId = "cat-1",
            amount = MinorAmount(100L),
            expenseDateIso = "2026-12-16",
            splitMode = SplitMode.EQUAL,
            participantMemberIds = listOf("m-1", "m-2")
        )
        val result = repo.createExpense(request, "key-eq-1")

        assertTrue(result is ExpenseResult.Success)
        val created = (result as ExpenseResult.Success).value
        assertEquals("exp-1", created.expenseId)
        assertEquals(1, created.version)
        assertEquals(2, created.splits.size)
    }

    @Test
    fun `maps PERIOD_CLOSED and network exceptions safely`() = runTest {
        val gateway = mockk<ExpenseGateway>()
        coEvery { gateway.call("create_expense", any()) } returns buildJsonObject {
            put("ok", false)
            put("code", "PERIOD_CLOSED")
        }
        coEvery { gateway.call("list_categories", any()) } throws IOException("offline")

        val repo = RemoteExpenseRepository(gateway)
        val request = CreateExpenseRequest(
            householdId = "h-1",
            payerMemberId = "m-1",
            categoryId = "cat-1",
            amount = MinorAmount(100L),
            expenseDateIso = "2025-11-15",
            splitMode = SplitMode.EQUAL,
            participantMemberIds = listOf("m-1")
        )

        assertEquals(
            ExpenseResult.Failure(ExpenseError.PeriodClosed),
            repo.createExpense(request, "k-closed")
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable),
            repo.listCategories("tr")
        )
    }

    @Test
    fun `unconfigured repository fails closed`() = runTest {
        val repo = UnconfiguredExpenseRepository()
        assertEquals(
            ExpenseResult.Failure(ExpenseError.NotConfigured),
            repo.listCategories("tr")
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.NotConfigured),
            repo.listHouseholdExpenses("h-1")
        )
    }
}
