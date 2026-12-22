package com.unisplit.presentation.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.unisplit.domain.notification.NotificationRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@AndroidEntryPoint
class UniSplitFirebaseMessagingService : FirebaseMessagingService() {
    @Inject
    lateinit var notificationRepository: NotificationRepository

    @Inject
    lateinit var pushNotificationManager: PushNotificationManager

    @Inject
    lateinit var sessionStore: NotificationSessionStore

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return
        if (!NotificationDeliveryPolicy.shouldRegisterRefreshedToken(
                sessionStore.getActiveUserId()
            )
        ) {
            return
        }
        val locale = sessionStore.getActiveLocale()
        serviceScope.launch {
            notificationRepository.registerPushToken(
                token = trimmed,
                platform = NotificationRepository.PLATFORM_ANDROID,
                locale = locale
            )
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        pushNotificationManager.showRemoteNotification(
            data = message.data,
            remoteTitle = message.notification?.title,
            remoteBody = message.notification?.body
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
