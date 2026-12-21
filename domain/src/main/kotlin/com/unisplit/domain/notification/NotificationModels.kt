package com.unisplit.domain.notification

enum class NotificationEventType(val wireName: String) {
    EXPENSE_CREATED("expense_created"),
    MEMBER_JOINED("member_joined"),
    SETTLEMENT_REQUESTED("settlement_requested"),
    SETTLEMENT_CONFIRMED("settlement_confirmed"),
    SETTLEMENT_REJECTED("settlement_rejected"),
    SETTLEMENT_CANCELLED("settlement_cancelled"),
    UNKNOWN("unknown");

    companion object {
        fun fromWire(raw: String): NotificationEventType =
            entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

data class NotificationItem(
    val id: String,
    val householdId: String,
    val eventType: NotificationEventType,
    val entityId: String?,
    val eventKey: String,
    val createdAt: String,
    val readAt: String?,
    val actorName: String? = null,
    val summary: String? = null,
    val amountMinor: Long? = null
) {
    val isRead: Boolean
        get() = !readAt.isNullOrBlank()
}

data class NotificationFeed(val unreadCount: Int, val items: List<NotificationItem>)

sealed interface NotificationError {
    data object AuthRequired : NotificationError
    data object Forbidden : NotificationError
    data object NotFound : NotificationError
    data object InvalidInput : NotificationError
    data object NetworkUnavailable : NotificationError
    data object NotConfigured : NotificationError
    data object Unknown : NotificationError
}

sealed interface NotificationResult<out T> {
    data class Success<T>(val value: T) : NotificationResult<T>
    data class Failure(val error: NotificationError) : NotificationResult<Nothing>
}
