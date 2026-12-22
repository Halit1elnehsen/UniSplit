package com.unisplit.data.notification

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.json.JsonObject

class SupabaseKtNotificationGateway(private val client: SupabaseClient) : NotificationGateway {
    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()
}
