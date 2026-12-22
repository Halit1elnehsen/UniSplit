package com.unisplit.data.notification

import kotlinx.serialization.json.JsonObject

fun interface NotificationGateway {
    suspend fun call(name: String, params: JsonObject): JsonObject
}
