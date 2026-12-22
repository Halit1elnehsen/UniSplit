package com.unisplit.data.expense

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.io.IOException
import kotlinx.serialization.json.JsonObject

class SupabaseKtExpenseGateway(
    private val client: SupabaseClient,
    private val supabaseUrl: String = "",
    private val supabaseAnonKey: String = ""
) : ExpenseGateway {
    private val storageHttpClient by lazy { HttpClient(OkHttp) }

    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()

    override suspend fun uploadReceiptObject(
        storagePath: String,
        bytes: ByteArray,
        contentType: String
    ) {
        val baseUrl = supabaseUrl.trim().trimEnd('/')
        val accessToken = client.auth.currentAccessTokenOrNull() ?: error("AUTH_REQUIRED")
        check(baseUrl.isNotEmpty() && supabaseAnonKey.isNotBlank()) { "NOT_CONFIGURED" }
        val response = storageHttpClient.post("$baseUrl/storage/v1/object/receipts/$storagePath") {
            header("apikey", supabaseAnonKey.trim())
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header("x-upsert", "false")
            contentType(ContentType.parse(contentType))
            setBody(bytes)
        }
        if (!response.status.isSuccess()) {
            throw IOException("Receipt upload failed with HTTP ${response.status.value}")
        }
    }

    override suspend fun downloadReceiptObject(storagePath: String): ByteArray {
        val baseUrl = supabaseUrl.trim().trimEnd('/')
        val accessToken = client.auth.currentAccessTokenOrNull() ?: error("AUTH_REQUIRED")
        check(baseUrl.isNotEmpty() && supabaseAnonKey.isNotBlank()) { "NOT_CONFIGURED" }
        val response = storageHttpClient.get("$baseUrl/storage/v1/object/receipts/$storagePath") {
            header("apikey", supabaseAnonKey.trim())
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) {
            throw IOException("Receipt download failed with HTTP ${response.status.value}")
        }
        return response.readRawBytes()
    }
}
