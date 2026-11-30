package io.github.sirionero.mycar.media

/**
 * Pure rules for mirroring the phone's own media sessions (Spotify, NPR, a podcast app...) beside
 * the map. No Android here, so they run in JVM tests; [PhoneMedia] feeds them.
 *
 * The playback state ints are [android.media.session.PlaybackState]'s values, repeated so this file
 * needs no Android classes.
 */
object PhoneMediaPick {
    const val STATE_NONE = 0
    const val STATE_STOPPED = 1
    const val STATE_PAUSED = 2
    const val STATE_PLAYING = 3
    const val STATE_BUFFERING = 6
    const val STATE_ERROR = 7
    const val STATE_CONNECTING = 8

    /** One active session as the picker sees it, in the system's order (most recently active first). */
    data class Candidate(val packageName: String, val state: Int, val hasTitle: Boolean)

    /** Sessions that say nothing is or was just playing: never shown, even with a title left over. */
    private fun dead(state: Int) = state == STATE_NONE || state == STATE_STOPPED || state == STATE_ERROR

    /**
     * Which session the car mirrors: one that plays, then one buffering or connecting, then a paused one
     * that still has a song to show. myCar's own sessions (Xonos inside myCar, the web players) are left
     * out: the car's own player already shows them, with its full controls. Blocked apps never show.
     * Within a rank the system's order wins (most recently active first).
     */
    fun choose(sessions: List<Candidate>, blocked: Set<String>, ownPackage: String): Candidate? {
        val usable = sessions.filter { it.packageName != ownPackage && it.packageName !in blocked }
        return usable.firstOrNull { it.state == STATE_PLAYING }
            ?: usable.firstOrNull { it.state == STATE_BUFFERING || it.state == STATE_CONNECTING }
            ?: usable.firstOrNull { it.hasTitle && !dead(it.state) }
    }

    /**
     * Whether the phone's session takes the column instead of the car's own player. The car's player
     * keeps it while it plays, or while it is the same app (it has the richer controls, browse, lyrics).
     * A phone session takes over from a paused car player only by playing itself.
     */
    fun mirrorWins(
        phone: Candidate?,
        carPackage: String?,
        carActive: Boolean,
        carPlaying: Boolean,
    ): Boolean {
        if (phone == null) return false
        if (!carActive) return true
        if (carPlaying) return false
        if (carPackage != null && carPackage == phone.packageName) return false
        return phone.state == STATE_PLAYING
    }
}

/**
 * When a phone session should bring the music column back after the driver closed it.
 *
 * A new listening session reopens it: another app starting to play, or the same app playing again after
 * it was stopped or gone for [newSessionAfterMs]. A pause and resume, a track change or a short gap keep
 * the driver's close. Feed it every change ([update]); it answers true at most once per new session.
 */
class PhonePanelReopen(private val newSessionAfterMs: Long = NEW_SESSION_AFTER_MS) {
    private var lastPackage: String? = null
    private var notPlayingSince: Long? = null

    fun update(packageName: String?, playing: Boolean, nowMs: Long): Boolean {
        // Paused or gone entirely: the last app is kept, so its return within the grace is the same session.
        if (packageName == null || !playing) {
            if (notPlayingSince == null) notPlayingSince = nowMs
            return false
        }
        val quietFor = notPlayingSince?.let { nowMs - it }
        val fresh = packageName != lastPackage || (quietFor != null && quietFor >= newSessionAfterMs)
        lastPackage = packageName
        notPlayingSince = null
        return fresh
    }

    companion object {
        const val NEW_SESSION_AFTER_MS = 30_000L
    }
}

/**
 * A play/pause tap on the phone's player shown at once. Some players take a second or more to tell their
 * session (a web player that polls its service); the button shouldn't wait for them. The session's own state
 * wins as soon as it agrees, when another app is chosen, or after [holdMs].
 */
class PlayPress(private val holdMs: Long = HOLD_MS) {
    private var packageName: String? = null
    private var want = false
    private var until = 0L

    fun pressed(packageName: String, wantPlaying: Boolean, nowMs: Long) {
        this.packageName = packageName
        want = wantPlaying
        until = nowMs + holdMs
    }

    /** What to show for [packageName], whose session says [playing]. */
    fun shown(packageName: String, playing: Boolean, nowMs: Long): Boolean {
        if (this.packageName != packageName || nowMs >= until || playing == want) {
            this.packageName = null
            return playing
        }
        return want
    }

    companion object {
        const val HOLD_MS = 3_000L
    }
}
