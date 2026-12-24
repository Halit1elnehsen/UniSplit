package com.unisplit.data.settlement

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

class SupabaseKtSettlementGateway(
    private val client: SupabaseClient,
    private val supabaseUrl: String = "",
    private val supabaseAnonKey: String = ""
) : SettlementGateway {
    private val storageHttpClient by lazy { HttpClient(OkHttp) }

    override suspend fun call(name: String, params: JsonObject): JsonObject =
        client.postgrest.rpc(name, params).decodeAs()

    override suspend fun uploadSettlementReceiptObject(storagePath: String, bytes: ByteArray) {
        val baseUrl = supabaseUrl.trim().trimEnd('/')
        val accessToken = client.auth.currentAccessTokenOrNull() ?: error("AUTH_REQUIRED")
        check(baseUrl.isNotEmpty() && supabaseAnonKey.isNotBlank()) { "NOT_CONFIGURED" }
        val response = storageHttpClient.post(
            "$baseUrl/storage/v1/object/settlement-receipts/$storagePath"
        ) {
            header("apikey", supabaseAnonKey.trim())
            header(HttpHeaders.Authorization, "Bearer $accessToken")
            header("x-upsert", "false")
            contentType(ContentType.Application.Pdf)
            setBody(bytes)
        }
        if (!response.status.isSuccess()) {
            throw IOException("Payment receipt upload failed with HTTP ${response.status.value}")
        }
    }

    override suspend fun downloadSettlementReceiptObject(storagePath: String): ByteArray {
        val baseUrl = supabaseUrl.trim().trimEnd('/')
        val accessToken = client.auth.currentAccessTokenOrNull() ?: error("AUTH_REQUIRED")
        check(baseUrl.isNotEmpty() && supabaseAnonKey.isNotBlank()) { "NOT_CONFIGURED" }
        val response = storageHttpClient.get(
            "$baseUrl/storage/v1/object/settlement-receipts/$storagePath"
        ) {
            header("apikey", supabaseAnonKey.trim())
            header(HttpHeaders.Authorization, "Bearer $accessToken")
        }
        if (!response.status.isSuccess()) {
            throw IOException("Payment receipt download failed with HTTP ${response.status.value}")
        }
        return response.readRawBytes()
    }
}
