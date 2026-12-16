package com.unisplit.data.household

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject

class SupabaseKtHouseholdGateway(private val client: SupabaseClient) : HouseholdGateway {
    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()
}
