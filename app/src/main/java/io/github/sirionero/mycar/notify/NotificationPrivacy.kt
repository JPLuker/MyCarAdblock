package io.github.sirionero.mycar.notify

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Controls what notification information is permitted to enter the car UI. */
enum class NotificationPrivacy { FULL, PRIVATE, OFF }

object NotificationPrivacySettings {
    private const val PREFS = "notification_privacy"
    private const val KEY = "mode"

    private val _mode = MutableStateFlow<NotificationPrivacy?>(null)
    /** The mode as last read or set; null until [get] or [set] has run once in this process. */
    val mode: StateFlow<NotificationPrivacy?> = _mode.asStateFlow()

    fun get(context: Context): NotificationPrivacy {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, NotificationPrivacy.PRIVATE.name)
        val mode = NotificationPrivacy.entries.firstOrNull { it.name == raw } ?: NotificationPrivacy.PRIVATE
        _mode.value = mode
        return mode
    }

    fun set(context: Context, mode: NotificationPrivacy) {
        // Committed before anything is cleared, so a notification arriving meanwhile is already judged by
        // the new mode (the listener reads it for every post).
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, mode.name).commit()
        val before = _mode.value
        _mode.value = mode
        if (NotificationRedaction.mustPurge(before, mode)) {
            // Whatever was collected under a more open mode goes at once: history, popup, unread dot, and a
            // message being read aloud or answered.
            CarNotifications.clear()
            runCatching { io.github.sirionero.mycar.car.VoiceReply.cancel() }
        }
    }
}

/**
 * What of a phone notification may reach the car, by [NotificationPrivacy] mode. Pure: the listener builds
 * the full notification, and only what this returns is posted.
 *
 * - FULL: everything (sender, text, icon, reply and mark-read actions, app).
 * - PRIVATE: a bare "New notification": no app (its package is blanked, so it lands in no app's messages
 *   screen and no icon is looked up for it), no sender, text, icon, conversation lines or actions, never a
 *   missed call. The key stays, unseen, only so the phone taking it away removes it from the car too.
 * - OFF: nothing.
 */
object NotificationRedaction {
    /** The package a private notification carries: no app's. */
    const val NO_APP = ""
    const val PRIVATE_LABEL = "Notification"
    const val PRIVATE_TITLE = "New notification"

    /** [label] and [title] in the language myCar is in, from the listener; these English defaults are for tests. */
    fun apply(
        mode: NotificationPrivacy,
        full: CarNotification,
        label: String = PRIVATE_LABEL,
        title: String = PRIVATE_TITLE,
    ): CarNotification? = when (mode) {
        NotificationPrivacy.FULL -> full
        NotificationPrivacy.OFF -> null
        NotificationPrivacy.PRIVATE -> CarNotification(
            key = full.key,
            id = full.id,
            packageName = NO_APP,
            appLabel = label,
            title = title,
            text = "",
            postedAt = full.postedAt,
            icon = null,
            reply = null,
        )
    }

    /**
     * Whether changing mode must clear what the car already holds: any move away from FULL (and the first
     * set of a process, whose earlier mode isn't known). Opening up to FULL keeps the placeholders.
     */
    fun mustPurge(before: NotificationPrivacy?, after: NotificationPrivacy): Boolean =
        after != NotificationPrivacy.FULL && before != after
}
