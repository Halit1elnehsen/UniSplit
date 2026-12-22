package com.unisplit.data.notification

import com.unisplit.domain.notification.NotificationError
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.domain.notification.NotificationResult
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteNotificationRepositoryTest {

    @Test
    fun listNotificationsParsesFeedAndMetadata() = runTest {
        val repository = RemoteNotificationRepository { name, params ->
            assertEquals("list_my_notifications", name)
            assertEquals("h-1", params["p_household_id"]?.jsonPrimitive?.content)
            buildJsonObject {
                put("ok", true)
                put(
                    "data",
                    buildJsonObject {
                        put("unread_count", 2)
                        put(
                            "notifications",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("id", "n-1")
                                        put("household_id", "h-1")
                                        put("event_type", "expense_created")
                                        put("entity_id", "exp-1")
                                        put("event_key", "expense_created:exp-1")
                                        put("created_at", "2026-12-21T20:00:00Z")
                                        put("read_at", JsonNull)
                                        put("actor_name", "Ayşe")
                                        put("summary", "Market")
                                        put("amount_minor", 15000L)
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        put("id", "n-2")
                                        put("household_id", "h-1")
                                        put("event_type", "member_joined")
                                        put("entity_id", "m-2")
                                        put("event_key", "member_joined:m-2")
                                        put("created_at", "2026-12-21T19:00:00Z")
                                        put("read_at", "2026-12-21T19:05:00Z")
                                        put("actor_name", "Mehmet")
                                    }
                                )
                            }
                        )
                    }
                )
            }
        }

        val result = repository.listNotifications("h-1")
        assertTrue(result is NotificationResult.Success)
        val feed = (result as NotificationResult.Success).value
        assertEquals(2, feed.unreadCount)
        assertEquals(2, feed.items.size)
        assertEquals(NotificationEventType.EXPENSE_CREATED, feed.items[0].eventType)
        assertEquals(15000L, feed.items[0].amountMinor)
        assertFalse(feed.items[0].isRead)
        assertEquals(NotificationEventType.MEMBER_JOINED, feed.items[1].eventType)
        assertTrue(feed.items[1].isRead)
    }

    @Test
    fun listNotificationsMapsForbiddenAndNetworkErrors() = runTest {
        val forbiddenRepo = RemoteNotificationRepository { _, _ ->
            buildJsonObject {
                put("ok", false)
                put("code", "FORBIDDEN")
            }
        }
        assertEquals(
            NotificationResult.Failure(NotificationError.Forbidden),
            forbiddenRepo.listNotifications("h-other")
        )

        val offlineRepo = RemoteNotificationRepository { _, _ ->
            throw IOException("offline")
        }
        assertEquals(
            NotificationResult.Failure(NotificationError.NetworkUnavailable),
            offlineRepo.listNotifications("h-1")
        )
    }

    @Test
    fun registerAndUnregisterPushTokenNormalizesLocaleAndCallsRpc() = runTest {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var unregisterRemoved = true
        val repository = RemoteNotificationRepository { name, params ->
            calls += name to params
            when (name) {
                "unregister_push_token" -> buildJsonObject {
                    put("ok", true)
                    put("data", buildJsonObject { put("removed", unregisterRemoved) })
                }
                else -> buildJsonObject {
                    put("ok", true)
                    put("data", buildJsonObject { put("registered", true) })
                }
            }
        }

        val reg = repository.registerPushToken(
            token = "  fcm_token_abcdefghijklmnopqrstuvwxyz  ",
            platform = "Android",
            locale = "fr"
        )
        assertTrue(reg is NotificationResult.Success)
        assertEquals("register_push_token", calls[0].first)
        assertEquals(
            "fcm_token_abcdefghijklmnopqrstuvwxyz",
            calls[0].second["p_token"]?.jsonPrimitive?.content
        )
        assertEquals("android", calls[0].second["p_platform"]?.jsonPrimitive?.content)
        assertEquals("tr", calls[0].second["p_locale"]?.jsonPrimitive?.content)

        val unregRemoved = repository.unregisterPushToken("fcm_token_abcdefghijklmnopqrstuvwxyz")
        assertEquals(NotificationResult.Success(true), unregRemoved)
        assertEquals("unregister_push_token", calls[1].first)

        unregisterRemoved = false
        val unregNotOwned = repository.unregisterPushToken("fcm_token_owned_by_other_account")
        assertEquals(NotificationResult.Success(false), unregNotOwned)
    }

    @Test
    fun markReadAndMarkAllReadReturnExpectedResults() = runTest {
        var markReadCalls = 0
        val repository = RemoteNotificationRepository { name, _ ->
            when (name) {
                "mark_notification_read" -> {
                    markReadCalls += 1
                    buildJsonObject {
                        put("ok", true)
                        put(
                            "data",
                            buildJsonObject {
                                put("notification_id", "n-1")
                                put("newly_marked", markReadCalls == 1)
                            }
                        )
                    }
                }
                "mark_all_notifications_read" -> buildJsonObject {
                    put("ok", true)
                    put("data", buildJsonObject { put("marked_count", 4) })
                }
                else -> buildJsonObject { put("ok", false) }
            }
        }

        assertEquals(NotificationResult.Success(true), repository.markRead("n-1"))
        assertEquals(NotificationResult.Success(false), repository.markRead("n-1"))
        assertEquals(NotificationResult.Success(4), repository.markAllRead("h-1"))
    }
}
