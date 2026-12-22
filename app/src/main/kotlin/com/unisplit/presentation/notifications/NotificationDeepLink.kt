package com.unisplit.presentation.notifications

import android.content.Intent
import com.unisplit.domain.notification.NotificationEventType
import com.unisplit.domain.notification.NotificationItem
import com.unisplit.presentation.uifidelity.model.FidelityRoute

data class NotificationNavigationTarget(
    val notificationId: String?,
    val route: FidelityRoute,
    val entityId: String?,
    val householdId: String?
)

object NotificationDeepLink {
    const val ACTION_OPEN_NOTIFICATION = "UNISPLIT_OPEN_NOTIFICATION"
    const val EXTRA_NOTIFICATION_ID = "notification_id"
    const val EXTRA_EVENT_TYPE = "event_type"
    const val EXTRA_ENTITY_ID = "entity_id"
    const val EXTRA_HOUSEHOLD_ID = "household_id"
    const val EXTRA_RECIPIENT_USER_ID = "recipient_user_id"
    const val EXTRA_LOCALE = "locale"
    const val EXTRA_ROUTE = "route"

    fun fromItem(item: NotificationItem): NotificationNavigationTarget = fromEvent(
        notificationId = item.id,
        eventType = item.eventType,
        entityId = item.entityId,
        householdId = item.householdId
    )

    fun fromEvent(
        notificationId: String?,
        eventType: NotificationEventType,
        entityId: String?,
        householdId: String?
    ): NotificationNavigationTarget {
        val cleanEntityId = entityId?.trim()?.takeIf(String::isNotBlank)
        val route = when (eventType) {
            NotificationEventType.EXPENSE_CREATED ->
                if (cleanEntityId != null) FidelityRoute.EXPENSE_DETAIL else FidelityRoute.EXPENSES
            NotificationEventType.MEMBER_JOINED -> FidelityRoute.HOUSE_MANAGE
            NotificationEventType.SETTLEMENT_REQUESTED,
            NotificationEventType.SETTLEMENT_CONFIRMED,
            NotificationEventType.SETTLEMENT_REJECTED,
            NotificationEventType.SETTLEMENT_CANCELLED -> FidelityRoute.PAYMENTS
            NotificationEventType.UNKNOWN -> FidelityRoute.NOTIFICATIONS
        }
        return NotificationNavigationTarget(
            notificationId = notificationId?.trim()?.takeIf(String::isNotBlank),
            route = route,
            entityId = cleanEntityId,
            householdId = householdId?.trim()?.takeIf(String::isNotBlank)
        )
    }

    fun fromPayload(data: Map<String, String>): NotificationNavigationTarget? {
        val eventRaw = data[EXTRA_EVENT_TYPE]?.trim().orEmpty()
        val routeRaw = data[EXTRA_ROUTE]?.trim().orEmpty()
        val notificationId = data[EXTRA_NOTIFICATION_ID]?.trim()?.takeIf(String::isNotBlank)
        val entityId = data[EXTRA_ENTITY_ID]?.trim()?.takeIf(String::isNotBlank)
        val householdId = data[EXTRA_HOUSEHOLD_ID]?.trim()?.takeIf(String::isNotBlank)
        if (eventRaw.isBlank() && routeRaw.isBlank() && notificationId == null) {
            return null
        }
        val eventType = NotificationEventType.fromWire(eventRaw)
        return if (eventType != NotificationEventType.UNKNOWN) {
            fromEvent(notificationId, eventType, entityId, householdId)
        } else {
            val route = FidelityRoute.entries.firstOrNull {
                it.name.equals(routeRaw, ignoreCase = true)
            } ?: FidelityRoute.NOTIFICATIONS
            NotificationNavigationTarget(
                notificationId = notificationId,
                route = route,
                entityId = entityId,
                householdId = householdId
            )
        }
    }

    fun fromIntent(intent: Intent?): NotificationNavigationTarget? {
        val extras = intent?.extras ?: return null
        val keys = listOf(
            EXTRA_NOTIFICATION_ID,
            EXTRA_EVENT_TYPE,
            EXTRA_ENTITY_ID,
            EXTRA_HOUSEHOLD_ID,
            EXTRA_ROUTE
        )
        val map = buildMap {
            keys.forEach { key ->
                extras.getString(key)?.let { value -> put(key, value) }
            }
        }
        return fromPayload(map)
    }
}

class NotificationDeduplicator(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun shouldDisplay(notificationId: String?): Boolean {
        val key = notificationId?.trim().orEmpty()
        if (key.isEmpty()) return true
        val added = seen.add(key)
        if (added) {
            while (seen.size > maxEntries) {
                val oldest = seen.iterator().next()
                seen.remove(oldest)
            }
        }
        return added
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 128
    }
}
