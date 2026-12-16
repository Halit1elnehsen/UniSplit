package com.unisplit.data.balance

import com.unisplit.domain.balance.BalanceError
import com.unisplit.domain.balance.BalancePeriod
import com.unisplit.domain.balance.BalanceResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteHouseholdBalanceRepositoryTest {
    private class Gateway(private val response: String) : BalanceGateway {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun call(name: String, params: JsonObject): JsonObject {
            calls += name to params
            return Json.parseToJsonElement(response).jsonObject
        }
    }

    @Test
    fun `live balances preserve signed longs`() = runBlocking {
        val gateway = Gateway(
            """{"ok":true,"data":{"household_id":"h","pairs":[{"debtor_member_id":"a",
            |"creditor_member_id":"b","amount_minor":4000}],"members":[
            |{"member_id":"a","net_receivable_minor":-4000},{"member_id":"b","net_receivable_minor":4000}]}}"""
                .trimMargin()
        )
        val result = RemoteHouseholdBalanceRepository(
            gateway
        ).getBalances("h") as BalanceResult.Success
        assertEquals(-4000L, result.value.members[0].netReceivableMinor)
        assertEquals(4000L, result.value.pairs[0].amount.value)
        assertEquals("get_household_balances", gateway.calls.single().first)
    }

    @Test
    fun `period rejects inconsistent server totals`() = runBlocking {
        val gateway = Gateway(
            """{"ok":true,"data":{"household_id":"h","year":2025,"month":2,"pairs":[],
            |"members":[{"member_id":"a","opening_net_minor":4000,"movement_net_minor":-1500,
            |"closing_net_minor":2501}]}}
            """.trimMargin()
        )
        assertEquals(
            BalanceResult.Failure(BalanceError.Unknown),
            RemoteHouseholdBalanceRepository(gateway).getPeriodBalances("h", BalancePeriod(2025, 2))
        )
        assertEquals("get_household_period_balances", gateway.calls.single().first)
    }

    @Test
    fun `permission denial maps to forbidden`() = runBlocking {
        val gateway = Gateway("""{"ok":false,"code":"FORBIDDEN"}""")
        assertEquals(
            BalanceResult.Failure(BalanceError.Forbidden),
            RemoteHouseholdBalanceRepository(gateway).getBalances("h")
        )
    }
}
