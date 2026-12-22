package com.unisplit.presentation.theme

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the user's explicit light/dark theme choice across full app restarts.
 * Returns null when no explicit choice has been stored yet (falls back to system theme).
 */
@Singleton
class ThemePreferenceStore private constructor(private val preferences: SharedPreferences) {
    @Inject
    constructor(
        @ApplicationContext context: Context
    ) : this(context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))

    fun getDarkThemeOverride(): Boolean? = when (preferences.getString(KEY_THEME_MODE, null)) {
        MODE_DARK -> true
        MODE_LIGHT -> false
        else -> null
    }

    fun setDarkThemeOverride(isDark: Boolean) {
        preferences.edit()
            .putString(KEY_THEME_MODE, if (isDark) MODE_DARK else MODE_LIGHT)
            .apply()
    }

    fun clear() {
        preferences.edit().remove(KEY_THEME_MODE).apply()
    }

    companion object {
        const val PREFS_NAME = "unisplit_ui_preferences"
        const val KEY_THEME_MODE = "theme_mode"
        const val MODE_DARK = "dark"
        const val MODE_LIGHT = "light"

        fun forTesting(preferences: SharedPreferences): ThemePreferenceStore =
            ThemePreferenceStore(preferences)
    }
}
