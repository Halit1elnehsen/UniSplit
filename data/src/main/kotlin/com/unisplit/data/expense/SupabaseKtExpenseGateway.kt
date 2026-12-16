package com.unisplit.data.expense

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject

class SupabaseKtExpenseGateway(private val client: SupabaseClient) : ExpenseGateway {
    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()
}
