package com.unisplit.data.settlement

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject

class SupabaseKtSettlementGateway(private val client: SupabaseClient) : SettlementGateway {
    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()
}
