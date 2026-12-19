package com.unisplit.data.settlement

import com.unisplit.domain.model.MinorAmount
import com.unisplit.domain.settlement.RequestSettlementParams
import com.unisplit.domain.settlement.SettlementCorrectionRecord
import com.unisplit.domain.settlement.SettlementError
import com.unisplit.domain.settlement.SettlementRecord
import com.unisplit.domain.settlement.SettlementRepository
import com.unisplit.domain.settlement.SettlementResult
import com.unisplit.domain.settlement.SettlementReversalRecord
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

interface SettlementGateway {
    suspend fun call(name: String, params: JsonObject): JsonObject
}

class RemoteSettlementRepository(private val gateway: SettlementGateway) : SettlementRepository {
    override suspend fun requestSettlement(
        params: RequestSettlementParams,
        idempotencyKey: String
    ): SettlementResult<SettlementRecord> = execute(
        "request_settlement",
        buildJsonObject {
            put("p_household_id", params.householdId)
            put("p_receiver_member_id", params.receiverMemberId)
            put("p_amount_minor", params.amount.value)
            put("p_reason", params.reason.trim())
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data ->
        SettlementRecord(
            settlementId = data.required("settlement_id"),
            payerMemberId = data.required("payer_member_id"),
            receiverMemberId = data.required("receiver_member_id"),
            amount = MinorAmount(data.getValue("amount_minor").jsonPrimitive.long),
            status = data.required("status")
        )
    }

    override suspend fun confirmSettlement(
        householdId: String,
        settlementId: String,
        idempotencyKey: String
    ): SettlementResult<String> = execute(
        "confirm_settlement",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_settlement_id", settlementId)
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data -> data.required("status") }

    override suspend fun rejectSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String> = execute(
        "reject_settlement",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_settlement_id", settlementId)
            put("p_reason", reason.trim())
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data -> data.required("status") }

    override suspend fun cancelSettlement(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<String> = execute(
        "cancel_settlement",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_settlement_id", settlementId)
            put("p_reason", reason.trim())
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data -> data.required("status") }

    override suspend fun requestCorrection(
        householdId: String,
        settlementId: String,
        reason: String,
        idempotencyKey: String
    ): SettlementResult<SettlementCorrectionRecord> = execute(
        "request_settlement_correction",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_settlement_id", settlementId)
            put("p_reason", reason.trim())
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data ->
        SettlementCorrectionRecord(
            correctionId = data.required("correction_id"),
            originalSettlementId = data.required("original_settlement_id"),
            approvalsCount = data.getValue("approvals_count").jsonPrimitive.int,
            reversed = data.getValue("reversed").jsonPrimitive.boolean
        )
    }

    override suspend fun approveCorrection(
        householdId: String,
        correctionId: String,
        idempotencyKey: String
    ): SettlementResult<SettlementReversalRecord> = execute(
        "approve_settlement_correction",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_correction_id", correctionId)
            put("p_idempotency_key", idempotencyKey)
        }
    ) { data ->
        SettlementReversalRecord(
            correctionId = data.required("correction_id"),
            reversalId = data.required("reversal_id"),
            originalSettlementId = data.required("original_settlement_id"),
            amount = MinorAmount(data.getValue("amount_minor").jsonPrimitive.long)
        )
    }

    override suspend fun listHouseholdSettlements(
        householdId: String,
        limit: Int,
        offset: Int
    ): SettlementResult<List<SettlementRecord>> = execute(
        "list_household_settlements",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_limit", limit)
            put("p_offset", offset)
        }
    ) { data ->
        data.getValue("settlements").jsonArray.map { entry ->
            val obj = entry.jsonObject
            SettlementRecord(
                settlementId = obj.required("settlement_id"),
                payerMemberId = obj.required("payer_member_id"),
                receiverMemberId = obj.required("receiver_member_id"),
                amount = MinorAmount(obj.getValue("amount_minor").jsonPrimitive.long),
                status = obj.required("status"),
                reason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                reversed = obj["reversed"]?.jsonPrimitive?.boolean ?: false,
                createdAt = obj["created_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
    }

    private suspend fun <T> execute(
        method: String,
        params: JsonObject,
        decode: (JsonObject) -> T
    ): SettlementResult<T> = try {
        val response = gateway.call(method, params)
        if (response["ok"]?.jsonPrimitive?.contentOrNull == "true") {
            SettlementResult.Success(decode(response.getValue("data").jsonObject))
        } else {
            SettlementResult.Failure(
                mapSettlementError(response["code"]?.jsonPrimitive?.contentOrNull)
            )
        }
    } catch (_: HttpRequestException) {
        SettlementResult.Failure(SettlementError.NetworkUnavailable)
    } catch (_: IOException) {
        SettlementResult.Failure(SettlementError.NetworkUnavailable)
    } catch (_: RestException) {
        SettlementResult.Failure(SettlementError.Unknown)
    } catch (_: SerializationException) {
        SettlementResult.Failure(SettlementError.Unknown)
    } catch (_: IllegalArgumentException) {
        SettlementResult.Failure(SettlementError.Unknown)
    } catch (_: NoSuchElementException) {
        SettlementResult.Failure(SettlementError.Unknown)
    }
}

private fun JsonObject.required(key: String): String =
    requireNotNull(this[key]?.jsonPrimitive?.contentOrNull).also { require(it.isNotBlank()) }

private fun mapSettlementError(code: String?): SettlementError = when (code) {
    "AUTH_REQUIRED" -> SettlementError.AuthRequired
    "FORBIDDEN" -> SettlementError.Forbidden
    "INVALID_INPUT" -> SettlementError.InvalidInput
    "PAYMENT_EXCEEDS_DEBT" -> SettlementError.PaymentExceedsDebt
    "PENDING_CONFLICT" -> SettlementError.PendingConflict
    "VERSION_CONFLICT" -> SettlementError.VersionConflict
    "MEMBERSHIP_CONFLICT" -> SettlementError.MembershipConflict
    "IDEMPOTENCY_CONFLICT" -> SettlementError.IdempotencyConflict
    "NOT_FOUND" -> SettlementError.NotFound
    else -> SettlementError.Unknown
}
