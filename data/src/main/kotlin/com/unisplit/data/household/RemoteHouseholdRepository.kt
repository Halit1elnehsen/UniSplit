package com.unisplit.data.household

import com.unisplit.domain.household.HouseholdError
import com.unisplit.domain.household.HouseholdInvitation
import com.unisplit.domain.household.HouseholdMember
import com.unisplit.domain.household.HouseholdMembership
import com.unisplit.domain.household.HouseholdRepository
import com.unisplit.domain.household.HouseholdResult
import com.unisplit.domain.household.HouseholdSnapshot
import com.unisplit.domain.household.InvitationToken
import com.unisplit.domain.household.OwnershipTransfer
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

interface HouseholdGateway {
    suspend fun call(name: String, params: JsonObject): JsonObject
}

@Suppress("TooManyFunctions")
class RemoteHouseholdRepository(private val gateway: HouseholdGateway) : HouseholdRepository {

    override suspend fun getMyHousehold(): HouseholdResult<HouseholdSnapshot> =
        execute("get_my_household", buildJsonObject {}) { data ->
            HouseholdSnapshot(
                data.required("household_id"),
                data.required("current_member_id"),
                data.required("name"),
                data.getValue("members").jsonArray.map { entry ->
                    val member = entry.jsonObject
                    HouseholdMember(
                        member.required("member_id"),
                        member.required("display_name"),
                        member.required("role")
                    )
                }
            )
        }
    override suspend fun createHousehold(
        name: String,
        key: String
    ): HouseholdResult<HouseholdMembership> = execute(
        "create_household",
        buildJsonObject {
            put("p_name", name)
            put("p_idempotency_key", key)
        },
        ::membership
    )

    override suspend fun createInvitation(
        householdId: String,
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdInvitation> {
        if (token.isLegacy) return HouseholdResult.Failure(HouseholdError.InvalidInput)
        return execute(
            "create_invitation",
            buildJsonObject {
                put("p_household_id", householdId)
                put("p_token_hash", tokenHash(token))
                put("p_idempotency_key", key)
            }
        ) { data ->
            HouseholdInvitation(data.required("invitation_id"), data.required("expires_at"))
        }
    }

    override suspend fun joinHousehold(
        token: InvitationToken,
        key: String
    ): HouseholdResult<HouseholdMembership> = execute(
        "join_household",
        buildJsonObject {
            put("p_token", token.value)
            put("p_idempotency_key", key)
        },
        ::membership
    )

    override suspend fun transferOwnership(
        householdId: String,
        memberId: String,
        key: String
    ): HouseholdResult<OwnershipTransfer> = execute(
        "transfer_ownership",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_target_member_id", memberId)
            put("p_idempotency_key", key)
        }
    ) { data ->
        OwnershipTransfer(data.required("household_id"), data.required("new_owner_member_id"))
    }

    override suspend fun leaveHousehold(householdId: String, key: String): HouseholdResult<Unit> =
        execute(
            "leave_household",
            buildJsonObject {
                put("p_household_id", householdId)
                put("p_idempotency_key", key)
            }
        ) { Unit }

    private suspend fun <T> execute(
        method: String,
        params: JsonObject,
        decode: (JsonObject) -> T
    ): HouseholdResult<T> = try {
        val response = gateway.call(method, params)
        if (response["ok"]?.jsonPrimitive?.contentOrNull == "true") {
            HouseholdResult.Success(decode(response.getValue("data").jsonObject))
        } else {
            HouseholdResult.Failure(
                mapError(
                    code = response["code"]?.jsonPrimitive?.contentOrNull,
                    reason = response["reason"]?.jsonPrimitive?.contentOrNull
                )
            )
        }
    } catch (_: HttpRequestException) {
        HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
    } catch (_: IOException) {
        HouseholdResult.Failure(HouseholdError.NetworkUnavailable)
    } catch (_: RestException) {
        HouseholdResult.Failure(HouseholdError.Unknown)
    } catch (_: SerializationException) {
        HouseholdResult.Failure(HouseholdError.Unknown)
    } catch (_: IllegalArgumentException) {
        HouseholdResult.Failure(HouseholdError.Unknown)
    } catch (_: NoSuchElementException) {
        HouseholdResult.Failure(HouseholdError.Unknown)
    }

    private fun membership(data: JsonObject) = HouseholdMembership(
        data.required("household_id"),
        data.required("member_id"),
        data.required("role")
    )

    private fun JsonObject.required(key: String): String =
        requireNotNull(this[key]?.jsonPrimitive?.contentOrNull).also { require(it.isNotBlank()) }

    private fun mapError(code: String?, reason: String? = null): HouseholdError = when (code) {
        "NOT_FOUND" -> HouseholdError.NotFound
        "AUTH_REQUIRED" -> HouseholdError.AuthRequired
        "FORBIDDEN" -> HouseholdError.Forbidden
        "INVALID_INPUT" -> HouseholdError.InvalidInput
        "INVALID_INVITATION" -> HouseholdError.InvalidInvitation
        "RATE_LIMITED" -> HouseholdError.RateLimited
        "MEMBERSHIP_CONFLICT" -> when (reason) {
            "OWNER_MUST_TRANSFER" -> HouseholdError.LeaveBlockedOwnerMustTransfer
            "OPEN_BALANCE" -> HouseholdError.LeaveBlockedOpenBalance
            "PENDING_SETTLEMENT" -> HouseholdError.LeaveBlockedPendingSettlement
            else -> HouseholdError.MembershipConflict
        }
        "IDEMPOTENCY_CONFLICT" -> HouseholdError.IdempotencyConflict
        else -> HouseholdError.Unknown
    }

    private fun tokenHash(token: InvitationToken): String {
        val bytes = if (token.isLegacy) {
            token.value.chunked(2).map { it.toInt(HEX_RADIX).toByte() }.toByteArray()
        } else {
            "$INVITE_V2_DOMAIN_PREFIX${token.value}".toByteArray(Charsets.UTF_8)
        }
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it.toInt() and BYTE_MASK)
        }
    }

    private companion object {
        const val BYTE_MASK = 0xff
        const val HEX_RADIX = 16
        const val INVITE_V2_DOMAIN_PREFIX = "unisplit:invite:v2:"
    }
}
