package com.unisplit.data.expense

import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.SplitMode
import com.unisplit.domain.expense.UpdateExpenseRequest
import com.unisplit.domain.model.MinorAmount
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseReceiptAndEditDataTest {
    @Test
    fun receiptUploadAndDownloadRejectUnsafeInputsBeforeGatewayCall() = runTest {
        var gatewayTouched = false
        val gateway = object : ExpenseGateway {
            override suspend fun call(name: String, params: JsonObject): JsonObject {
                gatewayTouched = true
                return buildJsonObject { put("ok", true) }
            }

            override suspend fun uploadReceiptObject(
                storagePath: String,
                bytes: ByteArray,
                contentType: String
            ) {
                gatewayTouched = true
            }

            override suspend fun downloadReceiptObject(storagePath: String): ByteArray {
                gatewayTouched = true
                return byteArrayOf(1)
            }
        }
        val repo = RemoteExpenseRepository(gateway)

        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            repo.uploadReceipt("not-a-uuid", byteArrayOf(1, 2), "image/jpeg")
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            repo.uploadReceipt(
                "11111111-1111-4111-8111-111111111111",
                byteArrayOf(1, 2),
                "application/pdf"
            )
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            repo.uploadReceipt(
                "11111111-1111-4111-8111-111111111111",
                ByteArray(0),
                "image/jpeg"
            )
        )
        assertEquals(
            ExpenseResult.Failure(ExpenseError.InvalidInput),
            repo.downloadReceipt("../etc/passwd.jpg")
        )
        assertTrue(!gatewayTouched)
    }

    @Test
    fun updateExpenseMapsVersionConflictError() = runTest {
        val gateway = object : ExpenseGateway {
            override suspend fun call(name: String, params: JsonObject): JsonObject =
                buildJsonObject {
                    put("ok", false)
                    put("code", "VERSION_CONFLICT")
                }
        }
        val repo = RemoteExpenseRepository(gateway)
        val result = repo.updateExpense(
            request = UpdateExpenseRequest(
                householdId = "11111111-1111-4111-8111-111111111111",
                expenseId = "22222222-2222-4222-8222-222222222222",
                expectedVersion = 1,
                payerMemberId = "m-1",
                categoryId = "cat-1",
                amount = MinorAmount(10_000L),
                expenseDateIso = "2026-12-22",
                splitMode = SplitMode.EQUAL,
                participantMemberIds = listOf("m-1", "m-2"),
                description = "Updated Market"
            ),
            idempotencyKey = "upd-key-1"
        )
        assertEquals(ExpenseResult.Failure(ExpenseError.VersionConflict), result)
    }
}
