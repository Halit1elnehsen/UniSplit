package com.unisplit.data.balance

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject

class SupabaseKtBalanceGateway(private val client: SupabaseClient) : BalanceGateway {
    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()
}
