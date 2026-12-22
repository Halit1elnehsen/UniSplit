package com.unisplit.data.notification

import com.unisplit.domain.notification.NotificationError
import com.unisplit.domain.notification.NotificationFeed
import com.unisplit.domain.notification.NotificationRepository
import com.unisplit.domain.notification.NotificationResult

class UnconfiguredNotificationRepository : NotificationRepository {
    override suspend fun listNotifications(
        householdId: String,
        limit: Int,
        offset: Int
    ): NotificationResult<NotificationFeed> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun markRead(notificationId: String): NotificationResult<Boolean> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun markAllRead(householdId: String): NotificationResult<Int> =
        NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun registerPushToken(
        token: String,
        platform: String,
        locale: String
    ): NotificationResult<Unit> = NotificationResult.Failure(NotificationError.NotConfigured)

    override suspend fun unregisterPushToken(token: String): NotificationResult<Boolean> =
        NotificationResult.Failure(NotificationError.NotConfigured)
}
