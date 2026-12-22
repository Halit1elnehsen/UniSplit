package com.unisplit.data.notification

import com.unisplit.domain.notification.NotificationError
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.domain.notification.NotificationFeed
import com.unisplit.domain.notification.NotificationItem
import com.unisplit.domain.notification.NotificationRepository
import com.unisplit.domain.notification.NotificationResult
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

class RemoteNotificationRepository(private val gateway: NotificationGateway) :
    NotificationRepository {

    override suspend fun listNotifications(
        householdId: String,
        limit: Int,
        offset: Int
    ): NotificationResult<NotificationFeed> = callRpc(
        name = RPC_LIST_NOTIFICATIONS,
        params = buildJsonObject {
            put("p_household_id", householdId.trim())
            put("p_limit", limit)
            put("p_offset", offset)
        }
    ) { data ->
        val unread = data["unread_count"]?.jsonPrimitive?.intOrNull ?: 0
        val rawList = data["notifications"]?.jsonArray.orEmpty()
        val items = rawList.mapNotNull { element ->
            parseNotificationItem(element.jsonObject)
        }
        NotificationFeed(unreadCount = unread.coerceAtLeast(0), items = items)
    }

    override suspend fun markRead(notificationId: String): NotificationResult<Boolean> = callRpc(
        name = RPC_MARK_READ,
        params = buildJsonObject {
            put("p_notification_id", notificationId.trim())
        }
    ) { data ->
        data["newly_marked"]?.jsonPrimitive?.booleanOrNull ?: true
    }

    override suspend fun markAllRead(householdId: String): NotificationResult<Int> = callRpc(
        name = RPC_MARK_ALL_READ,
        params = buildJsonObject {
            put("p_household_id", householdId.trim())
        }
    ) { data ->
        (data["marked_count"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
    }

    override suspend fun registerPushToken(
        token: String,
        platform: String,
        locale: String
    ): NotificationResult<Unit> = callRpc(
        name = RPC_REGISTER_PUSH_TOKEN,
        params = buildJsonObject {
            put("p_token", token.trim())
            put("p_platform", platform.trim().lowercase())
            put("p_locale", normalizeNotificationLocale(locale))
        }
    ) { Unit }

    override suspend fun unregisterPushToken(token: String): NotificationResult<Boolean> = callRpc(
        name = RPC_UNREGISTER_PUSH_TOKEN,
        params = buildJsonObject {
            put("p_token", token.trim())
        }
    ) { data ->
        data["removed"]?.jsonPrimitive?.booleanOrNull == true
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> callRpc(
        name: String,
        params: JsonObject,
        parse: (JsonObject) -> T
    ): NotificationResult<T> = try {
        val response = gateway.call(name, params)
        val ok = response["ok"]?.jsonPrimitive?.booleanOrNull == true
        if (ok) {
            val data = response["data"]?.jsonObject ?: JsonObject(emptyMap())
            NotificationResult.Success(parse(data))
        } else {
            val code = response["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
            NotificationResult.Failure(mapNotificationErrorCode(code))
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        NotificationResult.Failure(NotificationError.NetworkUnavailable)
    } catch (_: Exception) {
        NotificationResult.Failure(NotificationError.Unknown)
    }

    private companion object {
        const val RPC_LIST_NOTIFICATIONS = "list_my_notifications"
        const val RPC_MARK_READ = "mark_notification_read"
        const val RPC_MARK_ALL_READ = "mark_all_notifications_read"
        const val RPC_REGISTER_PUSH_TOKEN = "register_push_token"
        const val RPC_UNREGISTER_PUSH_TOKEN = "unregister_push_token"
    }
}

private val SUPPORTED_NOTIFICATION_LOCALES = setOf("tr", "en", "ar")

private fun parseNotificationItem(obj: JsonObject): NotificationItem? {
    val id = obj.stringOrNull("id")
    val householdId = obj.stringOrNull("household_id")
    return if (id == null || householdId == null) {
        null
    } else {
        NotificationItem(
            id = id,
            householdId = householdId,
            eventType = NotificationEventType.fromWire(obj.stringOrNull("event_type").orEmpty()),
            entityId = obj.stringOrNull("entity_id"),
            eventKey = obj.stringOrNull("event_key").orEmpty(),
            createdAt = obj.stringOrNull("created_at").orEmpty(),
            readAt = obj.stringOrNull("read_at"),
            actorName = obj.stringOrNull("actor_name"),
            summary = obj.stringOrNull("summary"),
            amountMinor = obj.longOrNull("amount_minor")
        )
    }
}

private fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key]
    return if (element == null || element is JsonNull) {
        null
    } else {
        (element as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
    }
}

private fun JsonObject.longOrNull(key: String): Long? {
    val element = this[key]
    return if (element == null || element is JsonNull) {
        null
    } else {
        (element as? JsonPrimitive)?.longOrNull
    }
}

private fun mapNotificationErrorCode(code: String): NotificationError = when (code) {
    "AUTH_REQUIRED" -> NotificationError.AuthRequired
    "FORBIDDEN" -> NotificationError.Forbidden
    "NOT_FOUND" -> NotificationError.NotFound
    "INVALID_INPUT" -> NotificationError.InvalidInput
    else -> NotificationError.Unknown
}

private fun normalizeNotificationLocale(raw: String): String =
    raw.trim().lowercase().takeIf { it in SUPPORTED_NOTIFICATION_LOCALES } ?: "tr"
