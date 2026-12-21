package com.unisplit.presentation.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.unisplit.MainActivity
import com.unisplit.R
import com.unisplit.domain.notification.NotificationEventType
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@Singleton
class PushNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val deduplicator = NotificationDeduplicator()

    fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_household_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_household_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun showRemoteNotification(
        data: Map<String, String>,
        remoteTitle: String?,
        remoteBody: String?
    ) {
        val notificationId = data[NotificationDeepLink.EXTRA_NOTIFICATION_ID]?.trim()
        if (!deduplicator.shouldDisplay(notificationId)) return
        if (!hasNotificationPermission()) return

        ensureChannel()
        val eventType = NotificationEventType.fromWire(
            data[NotificationDeepLink.EXTRA_EVENT_TYPE].orEmpty()
        )
        val title = remoteTitle?.takeIf(String::isNotBlank) ?: fallbackTitle(eventType)
        val body = remoteBody?.takeIf(String::isNotBlank) ?: fallbackBody(eventType)
        val pendingIntent = buildContentIntent(data, notificationId)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_unisplit)
            .setColor(ContextCompat.getColor(context, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val tag = notificationId?.takeIf(String::isNotBlank)
        val stableId = (tag ?: "${eventType.wireName}:${System.currentTimeMillis()}").hashCode()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(context).notify(tag, stableId, notification)
            } catch (_: SecurityException) {
                // Permission was revoked concurrently; fail safely without crashing.
            }
        }
    }

    fun clearDisplayedNotifications() {
        NotificationManagerCompat.from(context).cancelAll()
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun fetchFcmToken(): String? {
        if (!isFirebaseInitialized()) return null
        return try {
            suspendCancellableCoroutine { continuation ->
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (continuation.isActive) {
                            continuation.resume(token?.takeIf(String::isNotBlank))
                        }
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(null)
                    }
            }
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun deleteFcmToken(): Boolean {
        if (!isFirebaseInitialized()) return false
        return try {
            suspendCancellableCoroutine { continuation ->
                FirebaseMessaging.getInstance().deleteToken()
                    .addOnSuccessListener {
                        if (continuation.isActive) continuation.resume(true)
                    }
                    .addOnFailureListener {
                        if (continuation.isActive) continuation.resume(false)
                    }
            }
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun isFirebaseInitialized(): Boolean = try {
        FirebaseApp.getApps(context).isNotEmpty()
    } catch (_: Exception) {
        false
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun buildContentIntent(
        data: Map<String, String>,
        notificationId: String?
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = NotificationDeepLink.ACTION_OPEN_NOTIFICATION
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data.forEach { (key, value) -> putExtra(key, value) }
        }
        val requestCode = (notificationId ?: System.currentTimeMillis().toString()).hashCode()
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun fallbackTitle(eventType: NotificationEventType): String = when (eventType) {
        NotificationEventType.EXPENSE_CREATED ->
            context.getString(R.string.notif_title_expense_created)
        NotificationEventType.MEMBER_JOINED ->
            context.getString(R.string.notif_title_member_joined)
        NotificationEventType.SETTLEMENT_REQUESTED ->
            context.getString(R.string.notif_title_settlement_requested)
        NotificationEventType.SETTLEMENT_CONFIRMED ->
            context.getString(R.string.notif_title_settlement_confirmed)
        NotificationEventType.SETTLEMENT_REJECTED ->
            context.getString(R.string.notif_title_settlement_rejected)
        NotificationEventType.SETTLEMENT_CANCELLED ->
            context.getString(R.string.notif_title_settlement_cancelled)
        NotificationEventType.UNKNOWN -> context.getString(R.string.notif_title_generic)
    }

    private fun fallbackBody(eventType: NotificationEventType): String = when (eventType) {
        NotificationEventType.EXPENSE_CREATED ->
            context.getString(R.string.notif_body_expense_created_generic)
        NotificationEventType.MEMBER_JOINED ->
            context.getString(R.string.notif_body_member_joined_generic)
        NotificationEventType.SETTLEMENT_REQUESTED ->
            context.getString(R.string.notif_body_settlement_requested_generic)
        NotificationEventType.SETTLEMENT_CONFIRMED ->
            context.getString(R.string.notif_body_settlement_confirmed_generic)
        NotificationEventType.SETTLEMENT_REJECTED ->
            context.getString(R.string.notif_body_settlement_rejected_generic)
        NotificationEventType.SETTLEMENT_CANCELLED ->
            context.getString(R.string.notif_body_settlement_cancelled_generic)
        NotificationEventType.UNKNOWN -> context.getString(R.string.notif_body_generic)
    }

    companion object {
        const val CHANNEL_ID = "unisplit_household_updates"
    }
}
