package com.unisplit.domain.notification

interface NotificationRepository {
    suspend fun listNotifications(
        householdId: String,
        limit: Int = DEFAULT_PAGE_LIMIT,
        offset: Int = 0
    ): NotificationResult<NotificationFeed>

    suspend fun markRead(notificationId: String): NotificationResult<Boolean>

    suspend fun markAllRead(householdId: String): NotificationResult<Int>

    suspend fun registerPushToken(
        token: String,
        platform: String = PLATFORM_ANDROID,
        locale: String = DEFAULT_LOCALE
    ): NotificationResult<Unit>

    suspend fun unregisterPushToken(token: String): NotificationResult<Boolean>

    companion object {
        const val DEFAULT_PAGE_LIMIT = 50
        const val PLATFORM_ANDROID = "android"
        const val DEFAULT_LOCALE = "tr"
    }
}
