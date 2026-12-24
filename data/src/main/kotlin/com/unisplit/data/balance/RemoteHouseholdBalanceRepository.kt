package com.unisplit.data.balance

import com.unisplit.domain.balance.BalanceError
import com.unisplit.domain.balance.BalancePair
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import com.unisplit.domain.balance.HouseholdBalance
import com.unisplit.domain.balance.HouseholdBalanceRepository
import com.unisplit.domain.balance.HouseholdPeriodBalance
import com.unisplit.domain.balance.MemberBalance
import com.unisplit.domain.balance.PeriodBalancePair
import com.unisplit.domain.balance.PeriodMemberBalance
import com.unisplit.domain.model.MinorAmount
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

interface BalanceGateway {
    suspend fun call(name: String, params: JsonObject): JsonObject
}

class RemoteHouseholdBalanceRepository(private val gateway: BalanceGateway) :
    HouseholdBalanceRepository {
    override suspend fun getBalances(householdId: String): BalanceResult<HouseholdBalance> =
        execute(
            "get_household_balances",
            buildJsonObject {
                put("p_household_id", householdId)
            }
        ) { data ->
            require(data.string("household_id") == householdId)
            HouseholdBalance(
                householdId,
                data.objects("pairs").map {
                    BalancePair(
                        it.string("debtor_member_id"),
                        it.string("creditor_member_id"),
                        MinorAmount(it.long("amount_minor"))
                    )
                },
                data.objects("members").map {
                    MemberBalance(it.string("member_id"), it.long("net_receivable_minor"))
                }
            )
        }

    override suspend fun getPeriodBalances(
        householdId: String,
        period: BalancePeriod
    ): BalanceResult<HouseholdPeriodBalance> = execute(
        "get_household_period_balances",
        buildJsonObject {
            put("p_household_id", householdId)
            put("p_year", period.year)
            put("p_month", period.month)
        }
    ) { data ->
        require(data.string("household_id") == householdId)
        require(
            data.getValue("year").jsonPrimitive.int == period.year &&
                data.getValue("month").jsonPrimitive.int == period.month
        )
        HouseholdPeriodBalance(
            householdId,
            period,
            data.objects("pairs").map {
                PeriodBalancePair(
                    it.string("low_member_id"),
                    it.string("high_member_id"),
                    it.long("opening_minor"),
                    it.long("movement_minor"),
                    it.long("closing_minor")
                )
            },
            data.objects("members").map {
                PeriodMemberBalance(
                    it.string("member_id"),
                    it.long("opening_net_minor"),
                    it.long("movement_net_minor"),
                    it.long("closing_net_minor")
                )
            },
            monthlyHouseTotalMinor = data.optionalLong("monthly_house_total_minor"),
            myShareMinor = data.optionalLong("my_share_minor")
        )
    }

    private suspend fun <T> execute(
        method: String,
        params: JsonObject,
        decode: (JsonObject) -> T
    ): BalanceResult<T> = try {
        val response = gateway.call(method, params)
        if (response["ok"]?.jsonPrimitive?.contentOrNull == "true") {
            BalanceResult.Success(decode(response.getValue("data").jsonObject))
        } else {
            BalanceResult.Failure(
                when (response["code"]?.jsonPrimitive?.contentOrNull) {
                    "AUTH_REQUIRED" -> BalanceError.AuthRequired
                    "FORBIDDEN" -> BalanceError.Forbidden
                    "INVALID_INPUT" -> BalanceError.InvalidInput
                    else -> BalanceError.Unknown
                }
            )
        }
    } catch (_: HttpRequestException) {
        BalanceResult.Failure(BalanceError.NetworkUnavailable)
    } catch (_: IOException) {
        BalanceResult.Failure(BalanceError.NetworkUnavailable)
    } catch (_: RestException) {
        BalanceResult.Failure(BalanceError.Unknown)
    } catch (_: SerializationException) {
        BalanceResult.Failure(BalanceError.Unknown)
    } catch (_: IllegalArgumentException) {
        BalanceResult.Failure(BalanceError.Unknown)
    } catch (_: NoSuchElementException) {
        BalanceResult.Failure(BalanceError.Unknown)
    } catch (_: ArithmeticException) {
        BalanceResult.Failure(BalanceError.Unknown)
    }

    private fun JsonObject.string(key: String): String =
        requireNotNull(this[key]?.jsonPrimitive?.contentOrNull).also { require(it.isNotBlank()) }

    private fun JsonObject.long(key: String): Long = getValue(key).jsonPrimitive.long
    private fun JsonObject.optionalLong(key: String): Long? =
        this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.long
    private fun JsonObject.objects(key: String): List<JsonObject> =
        getValue(key).jsonArray.map { it.jsonObject }
}
