package com.unisplit.presentation.notifications

import android.content.Context
import com.unisplit.domain.auth.AuthState
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class NotificationAuthAction {
    PRESERVE_PENDING,
    ACTIVATE_SESSION,
    CLEAR_SESSION
}

interface NotificationSessionStore {
    fun getActiveUserId(): String?
    fun setActiveUserId(userId: String?)
    fun getActiveLocale(): String
    fun setActiveLocale(locale: String)
    fun getPendingUnregisterToken(): String?
    fun setPendingUnregisterToken(token: String?)
}

object NotificationDeliveryPolicy {
    fun shouldAcceptRemoteMessage(activeUserId: String?, recipientUserId: String?): Boolean {
        val active = activeUserId?.trim().orEmpty()
        val recipient = recipientUserId?.trim().orEmpty()
        return active.isNotEmpty() && recipient.isNotEmpty() && active == recipient
    }

    fun shouldRegisterRefreshedToken(activeUserId: String?): Boolean = !activeUserId.isNullOrBlank()

    fun authTransitionAction(authState: AuthState): NotificationAuthAction = when (authState) {
        is AuthState.Loading -> NotificationAuthAction.PRESERVE_PENDING
        is AuthState.Authenticated -> NotificationAuthAction.ACTIVATE_SESSION
        else -> NotificationAuthAction.CLEAR_SESSION
    }
}

@Singleton
class SharedPrefsNotificationSessionStore @Inject constructor(
    @ApplicationContext context: Context
) : NotificationSessionStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getActiveUserId(): String? =
        prefs.getString(KEY_ACTIVE_USER_ID, null)?.trim()?.takeIf(String::isNotBlank)

    override fun setActiveUserId(userId: String?) {
        val clean = userId?.trim()?.takeIf(String::isNotBlank)
        prefs.edit().apply {
            if (clean == null) remove(KEY_ACTIVE_USER_ID) else putString(KEY_ACTIVE_USER_ID, clean)
        }.apply()
    }

    override fun getActiveLocale(): String = prefs.getString(KEY_ACTIVE_LOCALE, DEFAULT_LOCALE)
        ?.trim()
        ?.lowercase()
        ?.takeIf { it in SUPPORTED_LOCALES }
        ?: DEFAULT_LOCALE

    override fun setActiveLocale(locale: String) {
        val normalized = locale.trim().lowercase().takeIf { it in SUPPORTED_LOCALES } ?: return
        prefs.edit().putString(KEY_ACTIVE_LOCALE, normalized).apply()
    }

    override fun getPendingUnregisterToken(): String? =
        prefs.getString(KEY_PENDING_UNREGISTER_TOKEN, null)?.trim()?.takeIf(String::isNotBlank)

    override fun setPendingUnregisterToken(token: String?) {
        val clean = token?.trim()?.takeIf(String::isNotBlank)
        prefs.edit().apply {
            if (clean == null) {
                remove(KEY_PENDING_UNREGISTER_TOKEN)
            } else {
                putString(KEY_PENDING_UNREGISTER_TOKEN, clean)
            }
        }.apply()
    }

    private companion object {
        const val PREFS_NAME = "unisplit_notification_session"
        const val KEY_ACTIVE_USER_ID = "active_user_id"
        const val KEY_ACTIVE_LOCALE = "active_locale"
        const val KEY_PENDING_UNREGISTER_TOKEN = "pending_unregister_token"
        const val DEFAULT_LOCALE = "tr"
        val SUPPORTED_LOCALES = setOf("tr", "en", "ar")
    }
}
