package com.unisplit.presentation.auth

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists whether a password-recovery session is pending completion so that killing
 * or cancelling the app mid-reset never grants Dashboard access via a recovery JWT.
 */
interface PasswordRecoverySessionStore {
    fun isRecoveryPending(): Boolean

    fun setRecoveryPending(pending: Boolean)
}

@Singleton
class SharedPreferencesPasswordRecoverySessionStore @Inject constructor(
    @ApplicationContext context: Context
) : PasswordRecoverySessionStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isRecoveryPending(): Boolean = prefs.getBoolean(KEY_RECOVERY_PENDING, false)

    override fun setRecoveryPending(pending: Boolean) {
        prefs.edit().putBoolean(KEY_RECOVERY_PENDING, pending).commit()
    }

    private companion object {
        const val PREFS_NAME = "unisplit_password_recovery_guard"
        const val KEY_RECOVERY_PENDING = "recovery_session_pending"
    }
}

class InMemoryPasswordRecoverySessionStore(initialPending: Boolean = false) :
    PasswordRecoverySessionStore {
    @Volatile
    private var pending: Boolean = initialPending

    override fun isRecoveryPending(): Boolean = pending

    override fun setRecoveryPending(pending: Boolean) {
        this.pending = pending
    }
}
