package io.github.sirionero.mycar.media

/**
 * How a tap on the phone player's buttons reaches the app, kept free of Android so it can be tested.
 *
 * The Nov 30 car test (debug-421) had ▶ and ⏸ do nothing while the column showed the song. Two field
 * rounds failed, so instead of a third guess (CODING.md 1.9) every tap now:
 * - picks the play or pause from the session's real state, not from what the button shows;
 * - goes to a fresh controller for the shown app, never a session that went away;
 * - is checked after a moment, and if the app didn't move, tried the next [Way];
 * - writes each step to the live log, so the next car test says which way the app answers.
 */
object MediaTap {

    /** The ways a tap can reach an app, tried in this order. */
    enum class Way(val logName: String) {
        /** MediaController.transportControls: what every well-behaved player answers. */
        CONTROLS("transport controls"),
        /** A media key sent to that app's own session: players that only listen for headset buttons. */
        SESSION_KEY("media key to its session"),
        /** A media key through Android's audio service: only when that app is Android's top media app. */
        SYSTEM_KEY("media key through Android"),
    }

    enum class Ask(val logName: String) { PLAY("play"), PAUSE("pause"), NEXT("next"), PREVIOUS("previous") }

    /** How long a play or pause may take to show before the next way is tried. */
    const val PLAY_PAUSE_CHECK_MS = 1_500L
    /** Skips change the song, which some players load slowly: wait longer before skipping again. */
    const val SKIP_CHECK_MS = 4_000L

    fun checkAfter(ask: Ask): Long = if (ask == Ask.PLAY || ask == Ask.PAUSE) PLAY_PAUSE_CHECK_MS else SKIP_CHECK_MS

    /** Whether a session state counts as playing when deciding between play and pause. */
    fun playing(state: Int): Boolean =
        state == PhoneMediaPick.STATE_PLAYING ||
            state == PhoneMediaPick.STATE_BUFFERING ||
            state == PhoneMediaPick.STATE_CONNECTING ||
            state == STATE_FAST_FORWARDING ||
            state == STATE_REWINDING ||
            state == STATE_SKIPPING_TO_PREVIOUS ||
            state == STATE_SKIPPING_TO_NEXT ||
            state == STATE_SKIPPING_TO_QUEUE_ITEM

    /**
     * Play or pause for a tap on the play/pause button. A second tap while the first is still being
     * worked on ([pendingWantsPlaying]) reverses the first, whatever the slow app says yet.
     */
    fun playPauseAsk(sessionState: Int, pendingWantsPlaying: Boolean?): Ask {
        val wantPlaying = if (pendingWantsPlaying != null) !pendingWantsPlaying else !playing(sessionState)
        return if (wantPlaying) Ask.PLAY else Ask.PAUSE
    }

    /** Whether the app now shows what was asked. */
    fun answered(ask: Ask, nowState: Int, songBefore: String, songNow: String): Boolean = when (ask) {
        Ask.PLAY -> playing(nowState)
        Ask.PAUSE -> !playing(nowState)
        Ask.NEXT, Ask.PREVIOUS -> songNow != songBefore
    }

    /**
     * The way to try after [tried] didn't show, or null when every way has been tried. [systemKeyReachesIt]
     * says whether Android's audio service would hand a media key to this app (it is Android's top session):
     * otherwise that way could pause someone else's music, so it is skipped.
     */
    fun nextWay(tried: Way, systemKeyReachesIt: Boolean): Way? = when (tried) {
        Way.CONTROLS -> Way.SESSION_KEY
        Way.SESSION_KEY -> if (systemKeyReachesIt) Way.SYSTEM_KEY else null
        Way.SYSTEM_KEY -> null
    }

    /** Android's KeyEvent codes for an ask: explicit play and pause, never the toggle, so a retry is safe. */
    fun keyCode(ask: Ask): Int = when (ask) {
        Ask.PLAY -> KEYCODE_MEDIA_PLAY
        Ask.PAUSE -> KEYCODE_MEDIA_PAUSE
        Ask.NEXT -> KEYCODE_MEDIA_NEXT
        Ask.PREVIOUS -> KEYCODE_MEDIA_PREVIOUS
    }

    // Android's values (PlaybackState and KeyEvent), copied so unit tests don't need the framework.
    const val STATE_FAST_FORWARDING = 4
    const val STATE_REWINDING = 5
    const val STATE_SKIPPING_TO_PREVIOUS = 9
    const val STATE_SKIPPING_TO_NEXT = 10
    const val STATE_SKIPPING_TO_QUEUE_ITEM = 11
    const val KEYCODE_MEDIA_NEXT = 87
    const val KEYCODE_MEDIA_PREVIOUS = 88
    const val KEYCODE_MEDIA_PLAY = 126
    const val KEYCODE_MEDIA_PAUSE = 127
}
