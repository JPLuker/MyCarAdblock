package io.github.sirionero.mycar.notify

import android.content.Context

/** Controls what notification information is permitted to enter the car UI. */
enum class NotificationPrivacy { FULL, PRIVATE, OFF }

object NotificationPrivacySettings {
    private const val PREFS = "notification_privacy"
    private const val KEY = "mode"

    fun get(context: Context): NotificationPrivacy {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, NotificationPrivacy.PRIVATE.name)
        return NotificationPrivacy.entries.firstOrNull { it.name == raw } ?: NotificationPrivacy.PRIVATE
    }

    fun set(context: Context, mode: NotificationPrivacy) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, mode.name).apply()
        // Purge any previously collected sensitive content when leaving Full.
        if (mode != NotificationPrivacy.FULL) CarNotifications.clear()
    }
}
