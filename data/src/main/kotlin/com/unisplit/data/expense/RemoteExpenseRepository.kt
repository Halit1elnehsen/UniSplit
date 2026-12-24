package com.unisplit.data.expense

import com.unisplit.domain.expense.CreateExpenseRequest
import com.unisplit.domain.expense.CreatedExpense
import com.unisplit.domain.expense.ExpenseCategory
import com.unisplit.domain.expense.ExpenseError
import com.unisplit.domain.expense.ExpenseRepository
import com.unisplit.domain.expense.ExpenseResult
import com.unisplit.domain.expense.ExpenseRevision
import com.unisplit.domain.expense.ExpenseSplit
import com.unisplit.domain.expense.ExpenseSplitCalculator
import com.unisplit.domain.expense.ExpenseSummary
import com.unisplit.domain.expense.SplitMode
import com.unisplit.domain.expense.UpdateExpenseRequest
import com.unisplit.domain.model.MinorAmount
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

interface ExpenseGateway {
    suspend fun call(name: String, params: JsonObject): JsonObject

    suspend fun uploadReceiptObject(
        storagePath: String,
        bytes: ByteArray,
        contentType: String
    ): Unit = error("NOT_CONFIGURED")

    suspend fun downloadReceiptObject(storagePath: String): ByteArray = error("NOT_CONFIGURED")
}

@Suppress("TooManyFunctions")
class RemoteExpenseRepository(private val gateway: ExpenseGateway) : ExpenseRepository {
    override suspend fun listCategories(locale: String): ExpenseResult<List<ExpenseCategory>> =
        execute(
            "list_categories",
            buildJsonObject { put("p_locale", locale.trim().lowercase()) }
        ) { data ->
            data.getValue("categories").jsonArray.map { entry ->
                val obj = entry.jsonObject
                ExpenseCategory(
                    id = obj.required("category_id"),
                    code = obj.required("code"),
                    label = obj.required("label")
                )
            }
        }

    override suspend fun createExpense(
        request: CreateExpenseRequest,
        idempotencyKey: String
    ): ExpenseResult<CreatedExpense> {
        val splitsPayload = buildSplitsPayload(request)
            ?: return ExpenseResult.Failure(ExpenseError.InvalidInput)

        return execute(
            "create_expense",
            buildJsonObject {
                put("p_household_id", request.householdId)
                put("p_payer_member_id", request.payerMemberId)
                put("p_category_id", request.categoryId)
                put("p_amount_minor", request.amount.value)
                put("p_expense_date", request.expenseDateIso)
                put("p_split_mode", request.splitMode.wireValue)
                put("p_splits", splitsPayload)
                put("p_description", request.description.trim())
                put("p_idempotency_key", idempotencyKey)
            }
        ) { data ->
            CreatedExpense(
                expenseId = data.required("expense_id"),
                revisionId = data.required("revision_id"),
                version = data.getValue("version").jsonPrimitive.int,
                periodId = data.required("period_id"),
                amount = MinorAmount(data.getValue("amount_minor").jsonPrimitive.long),
                splits = decodeSplits(data.getValue("splits").jsonArray)
            )
        }
    }

    override suspend fun listHouseholdExpenses(
        householdId: String,
        limit: Int,
        offset: Int
    ): ExpenseResult<List<ExpenseSummary>> = execute(
        "list_household_expenses",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_limit", limit)
            put("p_offset", offset)
        }
    ) { data ->
        data.getValue("expenses").jsonArray.map { entry ->
            val obj = entry.jsonObject
            ExpenseSummary(
                expenseId = obj.required("expense_id"),
                createdByMemberId = obj.required("created_by_member_id"),
                createdAt = obj.required("created_at"),
                revisionCount = obj.getValue("revision_count").jsonPrimitive.int,
                currentRevision = decodeRevision(obj.getValue("current_revision").jsonObject),
                isSettled = obj["is_settled"]?.jsonPrimitive?.booleanOrNull == true,
                settledAt = obj["settled_at"]?.jsonPrimitive?.contentOrNull
            )
        }
    }

    override suspend fun getExpenseRevisions(
        householdId: String,
        expenseId: String
    ): ExpenseResult<List<ExpenseRevision>> = execute(
        "get_expense_revisions",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_expense_id", expenseId)
        }
    ) { data ->
        data.getValue("revisions").jsonArray.map { entry -> decodeRevision(entry.jsonObject) }
    }

    override suspend fun updateExpense(
        request: UpdateExpenseRequest,
        idempotencyKey: String
    ): ExpenseResult<CreatedExpense> {
        val splitsPayload = buildSplitsPayload(
            amount = request.amount,
            splitMode = request.splitMode,
            participantMemberIds = request.participantMemberIds,
            customSplits = request.customSplits
        ) ?: return ExpenseResult.Failure(ExpenseError.InvalidInput)

        return execute(
            "update_expense",
            buildJsonObject {
                put("p_household_id", request.householdId)
                put("p_expense_id", request.expenseId)
                put("p_expected_version", request.expectedVersion)
                put("p_payer_member_id", request.payerMemberId)
                put("p_category_id", request.categoryId)
                put("p_amount_minor", request.amount.value)
                put("p_expense_date", request.expenseDateIso)
                put("p_split_mode", request.splitMode.wireValue)
                put("p_splits", splitsPayload)
                put("p_description", request.description.trim())
                put("p_reason", request.reason.trim())
                put("p_idempotency_key", idempotencyKey)
            }
        ) { data ->
            CreatedExpense(
                expenseId = data.required("expense_id"),
                revisionId = data.required("revision_id"),
                version = data.getValue("version").jsonPrimitive.int,
                periodId = data.required("period_id"),
                amount = MinorAmount(data.getValue("amount_minor").jsonPrimitive.long),
                splits = decodeSplits(data.getValue("splits").jsonArray)
            )
        }
    }

    override suspend fun cancelExpense(
        householdId: String,
        expenseId: String,
        expectedVersion: Int,
        reason: String,
        idempotencyKey: String
    ): ExpenseResult<Unit> = execute(
        "cancel_expense",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_expense_id", expenseId)
            put("p_expected_version", expectedVersion)
            put("p_reason", reason.trim())
            put("p_idempotency_key", idempotencyKey)
        }
    ) { Unit }

    @Suppress("ReturnCount")
    override suspend fun uploadReceipt(
        householdId: String,
        bytes: ByteArray,
        contentType: String
    ): ExpenseResult<String> {
        val normalizedHousehold = householdId.trim().lowercase()
        val ext = when (contentType.trim().lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> return ExpenseResult.Failure(ExpenseError.InvalidInput)
        }
        if (bytes.isEmpty() || bytes.size > MAX_RECEIPT_BYTES ||
            !UUID_REGEX.matches(normalizedHousehold)
        ) {
            return ExpenseResult.Failure(ExpenseError.InvalidInput)
        }
        val storagePath = "$normalizedHousehold/${UUID.randomUUID()}.$ext"
        return try {
            gateway.uploadReceiptObject(storagePath, bytes, contentType)
            ExpenseResult.Success(storagePath)
        } catch (_: HttpRequestException) {
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
        } catch (_: IOException) {
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
        } catch (state: IllegalStateException) {
            ExpenseResult.Failure(mapError(state.message))
        }
    }

    override suspend fun attachReceipt(
        householdId: String,
        expenseId: String,
        revisionId: String,
        storagePath: String
    ): ExpenseResult<Unit> = execute(
        "attach_expense_receipt",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_expense_id", expenseId)
            put("p_revision_id", revisionId)
            put("p_storage_path", storagePath.trim().lowercase())
        }
    ) { Unit }

    override suspend fun downloadReceipt(storagePath: String): ExpenseResult<ByteArray> {
        val normalized = storagePath.trim().lowercase()
        if (!RECEIPT_PATH_REGEX.matches(normalized)) {
            return ExpenseResult.Failure(ExpenseError.InvalidInput)
        }
        return try {
            ExpenseResult.Success(gateway.downloadReceiptObject(normalized))
        } catch (_: HttpRequestException) {
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
        } catch (_: IOException) {
            ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
        } catch (state: IllegalStateException) {
            ExpenseResult.Failure(mapError(state.message))
        }
    }

    private fun buildSplitsPayload(request: CreateExpenseRequest): JsonArray? = buildSplitsPayload(
        amount = request.amount,
        splitMode = request.splitMode,
        participantMemberIds = request.participantMemberIds,
        customSplits = request.customSplits
    )

    private fun buildSplitsPayload(
        amount: MinorAmount,
        splitMode: SplitMode,
        participantMemberIds: List<String>,
        customSplits: List<ExpenseSplit>
    ): JsonArray? = when (splitMode) {
        SplitMode.EQUAL -> {
            val validated = ExpenseSplitCalculator.calculateEqualSplits(
                total = amount,
                participantMemberIds = participantMemberIds
            )
            if (validated is ExpenseResult.Success) {
                buildJsonArray {
                    validated.value.forEach { add(JsonPrimitive(it.memberId)) }
                }
            } else {
                null
            }
        }
        SplitMode.CUSTOM -> {
            val validated = ExpenseSplitCalculator.validateCustomSplits(
                total = amount,
                splits = customSplits
            )
            if (validated is ExpenseResult.Success) {
                buildJsonArray {
                    validated.value.forEach { split ->
                        add(
                            buildJsonObject {
                                put("member_id", split.memberId)
                                put("amount_minor", split.amount.value)
                            }
                        )
                    }
                }
            } else {
                null
            }
        }
    }

    private fun decodeRevision(obj: JsonObject): ExpenseRevision = ExpenseRevision(
        revisionId = obj.required("revision_id"),
        version = obj.getValue("version").jsonPrimitive.int,
        payerMemberId = obj.required("payer_member_id"),
        amount = MinorAmount(obj.getValue("amount_minor").jsonPrimitive.long),
        categoryId = obj.required("category_id"),
        expenseDateIso = obj.required("expense_date"),
        description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        reason = obj["reason"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        changedByMemberId = obj.required("changed_by_member_id"),
        status = obj.required("status"),
        createdAt = obj.required("created_at"),
        splits = decodeSplits(obj.getValue("splits").jsonArray),
        receiptPath = obj["receipt_path"]?.jsonPrimitive?.contentOrNull
    )

    private fun decodeSplits(array: JsonArray): List<ExpenseSplit> = array.map { entry ->
        val obj = entry.jsonObject
        ExpenseSplit(
            memberId = obj.required("member_id"),
            amount = MinorAmount(obj.getValue("amount_minor").jsonPrimitive.long)
        )
    }

    private suspend fun <T> execute(
        method: String,
        params: JsonObject,
        decode: (JsonObject) -> T
    ): ExpenseResult<T> = try {
        val response = gateway.call(method, params)
        if (response["ok"]?.jsonPrimitive?.contentOrNull == "true") {
            ExpenseResult.Success(decode(response.getValue("data").jsonObject))
        } else {
            ExpenseResult.Failure(mapError(response["code"]?.jsonPrimitive?.contentOrNull))
        }
    } catch (_: HttpRequestException) {
        ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
    } catch (_: IOException) {
        ExpenseResult.Failure(ExpenseError.NetworkUnavailable)
    } catch (_: RestException) {
        ExpenseResult.Failure(ExpenseError.Unknown)
    } catch (_: SerializationException) {
        ExpenseResult.Failure(ExpenseError.Unknown)
    } catch (_: IllegalArgumentException) {
        ExpenseResult.Failure(ExpenseError.Unknown)
    } catch (_: NoSuchElementException) {
        ExpenseResult.Failure(ExpenseError.Unknown)
    }

    private fun JsonObject.required(key: String): String =
        requireNotNull(this[key]?.jsonPrimitive?.contentOrNull).also { require(it.isNotBlank()) }

    private fun mapError(code: String?): ExpenseError = when (code) {
        "AUTH_REQUIRED" -> ExpenseError.AuthRequired
        "FORBIDDEN" -> ExpenseError.Forbidden
        "INVALID_INPUT" -> ExpenseError.InvalidInput
        "PERIOD_CLOSED" -> ExpenseError.PeriodClosed
        "PENDING_CONFLICT" -> ExpenseError.PendingConflict
        "VERSION_CONFLICT" -> ExpenseError.VersionConflict
        "EXPENSE_ALREADY_SETTLED" -> ExpenseError.ExpenseAlreadySettled
        "IDEMPOTENCY_CONFLICT" -> ExpenseError.IdempotencyConflict
        "NOT_FOUND" -> ExpenseError.NotFound
        "NOT_CONFIGURED" -> ExpenseError.NotConfigured
        else -> ExpenseError.Unknown
    }

    private companion object {
        const val MAX_RECEIPT_BYTES = 5 * 1024 * 1024
        val UUID_REGEX = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        val RECEIPT_PATH_REGEX =
            Regex("^[0-9a-f-]{36}/[0-9a-f-]{36}\\.(jpg|jpeg|png|webp)$")
    }
}
