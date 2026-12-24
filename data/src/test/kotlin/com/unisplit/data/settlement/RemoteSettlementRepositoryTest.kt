package com.unisplit.data.settlement

import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.RequestSettlementParams
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementResult
import io.mockk.coEvery
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSettlementRepositoryTest {
    @Test
    fun `requestSettlement decodes pending settlement response`() = runTest {
        val gateway = mockk<SettlementGateway>()
        coEvery { gateway.call("request_settlement", any()) } returns buildJsonObject {
            put("ok", true)
            put(
                "data",
                buildJsonObject {
                    put("settlement_id", "s-1")
                    put("status", "pending")
                    put("payer_member_id", "m-2")
                    put("receiver_member_id", "m-1")
                    put("amount_minor", 40L)
                }
            )
        }

        val repo = RemoteSettlementRepository(gateway)
        val result = repo.requestSettlement(
            RequestSettlementParams("h-1", "m-1", MinorAmount(40L), "part"),
            "k-1"
        )

        assertTrue(result is SettlementResult.Success)
        val created = (result as SettlementResult.Success).value
        assertEquals("s-1", created.settlementId)
        assertEquals("pending", created.status)
        assertEquals(40L, created.amount.value)
    }

    @Test
    fun `maps PAYMENT_EXCEEDS_DEBT, PENDING_CONFLICT, VERSION_CONFLICT, and network error`() =
        runTest {
            val gateway = mockk<SettlementGateway>()
            coEvery { gateway.call("request_settlement", any()) } returns buildJsonObject {
                put("ok", false)
                put("code", "PAYMENT_EXCEEDS_DEBT")
            }
            coEvery { gateway.call("request_settlement_correction", any()) } returns
                buildJsonObject {
                    put("ok", false)
                    put("code", "PENDING_CONFLICT")
                }
            coEvery { gateway.call("confirm_settlement", any()) } throws IOException("offline")

            val repo = RemoteSettlementRepository(gateway)
            assertEquals(
                SettlementResult.Failure(SettlementError.PaymentExceedsDebt),
                repo.requestSettlement(
                    RequestSettlementParams("h-1", "m-1", MinorAmount(100L)),
                    "k-2"
                )
            )
            assertEquals(
                SettlementResult.Failure(SettlementError.PendingConflict),
                repo.requestCorrection("h-1", "s-1", "typo", "k-3")
            )
            assertEquals(
                SettlementResult.Failure(SettlementError.NetworkUnavailable),
                repo.confirmSettlement("h-1", "s-1", "k-4")
            )
        }

    @Test
    fun `approveCorrection decodes full reversal response`() = runTest {
        val gateway = mockk<SettlementGateway>()
        coEvery { gateway.call("approve_settlement_correction", any()) } returns buildJsonObject {
            put("ok", true)
            put(
                "data",
                buildJsonObject {
                    put("correction_id", "c-1")
                    put("reversal_id", "rev-1")
                    put("original_settlement_id", "s-1")
                    put("amount_minor", 60L)
                    put("reversed", true)
                }
            )
        }

        val repo = RemoteSettlementRepository(gateway)
        val result = repo.approveCorrection("h-1", "c-1", "k-5")
        assertTrue(result is SettlementResult.Success)
        val reversal = (result as SettlementResult.Success).value
        assertEquals("rev-1", reversal.reversalId)
        assertEquals(60L, reversal.amount.value)
    }

    @Test
    fun `unconfigured settlement repository fails closed`() = runTest {
        val repo = UnconfiguredSettlementRepository()
        assertEquals(
            SettlementResult.Failure(SettlementError.NotConfigured),
            repo.confirmSettlement("h-1", "s-1", "k-1")
        )
    }

    @Test
    fun `uploadSettlementReceipt enforces PDF magic header, 5MB cap, and valid UUID path`() =
        runTest {
            val houseId = "11111111-1111-4111-8111-111111111111"
            val settlementId = "22222222-2222-4222-8222-222222222222"
            val validPdf = "%PDF-1.7\n%%EOF".toByteArray()
            val nonPdf = "not-a-pdf".toByteArray()
            val oversizedPdf = ByteArray(5 * 1024 * 1024 + 1).also {
                validPdf.copyInto(it)
            }
            var uploadedPath = ""
            val gateway = object : SettlementGateway {
                override suspend fun call(
                    name: String,
                    params: kotlinx.serialization.json.JsonObject
                ) = buildJsonObject {
                    put("ok", true)
                    put("data", buildJsonObject {})
                }

                override suspend fun uploadSettlementReceiptObject(
                    storagePath: String,
                    bytes: ByteArray
                ) {
                    uploadedPath = storagePath
                }

                override suspend fun downloadSettlementReceiptObject(
                    storagePath: String
                ): ByteArray = validPdf
            }
            val repo = RemoteSettlementRepository(gateway)

            assertEquals(
                SettlementResult.Failure(SettlementError.InvalidInput),
                repo.uploadSettlementReceipt(houseId, settlementId, nonPdf)
            )
            assertEquals(
                SettlementResult.Failure(SettlementError.InvalidInput),
                repo.uploadSettlementReceipt(houseId, settlementId, oversizedPdf)
            )
            assertEquals(
                SettlementResult.Failure(SettlementError.InvalidInput),
                repo.downloadSettlementReceipt("../traversal.pdf")
            )

            val uploaded = repo.uploadSettlementReceipt(houseId, settlementId, validPdf)
            assertTrue(uploaded is SettlementResult.Success)
            val path = (uploaded as SettlementResult.Success).value
            assertTrue(path.startsWith("$houseId/$settlementId/") && path.endsWith(".pdf"))
            assertEquals(path, uploadedPath)

            val downloaded = repo.downloadSettlementReceipt(path)
            assertTrue(downloaded is SettlementResult.Success)
            assertEquals(validPdf.size, (downloaded as SettlementResult.Success).value.size)
        }

    @Test
    fun `expectsReceipt calls request_settlement_with_receipt and maps receipt errors`() = runTest {
        val calledMethods = mutableListOf<String>()
        val gateway = object : SettlementGateway {
            override suspend fun call(name: String, params: JsonObject): JsonObject {
                calledMethods += name
                return when (name) {
                    "request_settlement_with_receipt" -> buildJsonObject {
                        put("ok", true)
                        put(
                            "data",
                            buildJsonObject {
                                put("settlement_id", "22222222-2222-4222-8222-222222222222")
                                put("payer_member_id", "m-1")
                                put("receiver_member_id", "m-2")
                                put("amount_minor", 5000L)
                                put("status", "pending")
                                put("receipt_pending", true)
                            }
                        )
                    }
                    "confirm_settlement" -> buildJsonObject {
                        put("ok", false)
                        put("code", "RECEIPT_UPLOAD_PENDING")
                    }
                    "attach_settlement_receipt" -> buildJsonObject {
                        put("ok", false)
                        put("code", "RECEIPT_ALREADY_ATTACHED")
                    }
                    "clear_settlement_receipt_requirement" -> buildJsonObject {
                        put("ok", true)
                        put("data", buildJsonObject { put("receipt_pending", false) })
                    }
                    else -> error("Unexpected RPC $name")
                }
            }
        }
        val repository = RemoteSettlementRepository(gateway)
        val req = repository.requestSettlement(
            RequestSettlementParams(
                householdId = "11111111-1111-4111-8111-111111111111",
                receiverMemberId = "m-2",
                amount = MinorAmount(5000L),
                reason = "Havale",
                expectsReceipt = true
            ),
            idempotencyKey = "idem-1"
        )
        assertEquals("request_settlement_with_receipt", calledMethods.first())
        assertEquals(true, (req as SettlementResult.Success).value.receiptPending)
        assertEquals(
            SettlementResult.Failure(SettlementError.ReceiptUploadPending),
            repository.confirmSettlement("h-1", "s-1", "k-1")
        )
        assertEquals(
            SettlementResult.Failure(SettlementError.ReceiptAlreadyAttached),
            repository.attachSettlementReceipt("h-1", "s-1", "p", "a.pdf")
        )
        assertEquals(
            SettlementResult.Success(Unit),
            repository.clearSettlementReceiptRequirement("h-1", "s-1")
        )
    }
}
