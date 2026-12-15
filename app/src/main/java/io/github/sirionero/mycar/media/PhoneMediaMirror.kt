package io.github.sirionero.mycar.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import io.github.sirionero.mycar.car.MediaIcons
import io.github.sirionero.mycar.car.theme.GsIconButton
import io.github.sirionero.mycar.car.theme.GsTone
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.sirionero.mycar.MyCarLog
import io.github.sirionero.mycar.R
import androidx.compose.ui.res.stringResource
import io.github.sirionero.mycar.notify.MyCarNotificationListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the phone's chosen media session shows: plain values, so the car redraws only on a change. */
data class PhoneNow(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val state: Int,
    val actions: Long,
) {
    val playing get() = state == PlaybackState.STATE_PLAYING
    fun can(action: Long) = actions and action != 0L
}

/**
 * The phone's active playback sessions (Spotify, NPR, any player), independent of the car's selected
 * media app: one observable state for the whole car screen.
 *
 * Listener driven: Android tells us when sessions come and go ([MediaSessionManager.OnActiveSessionsChangedListener])
 * and each session when its state or song changes ([MediaController.Callback]). Reading sessions needs myCar's
 * notification access; without it a slow check retries, so granting it mid-drive works without a restart.
 * Held by whoever shows it ([acquire]/[release]): nothing runs when no car screen is up.
 */
object PhoneMediaMirror {
    private const val PREF = "phone_media_mirror"
    private const val BLOCKED = "blocked_packages"
    /** Safety net and access retry: Android's callbacks carry the real changes. */
    private const val CHECK_MS = 5_000L

    fun blocked(context: Context): Set<String> =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getStringSet(BLOCKED, emptySet()).orEmpty().toSet()

    fun setBlocked(context: Context, packageName: String, blocked: Boolean) {
        val updated = blocked(context).toMutableSet()
        if (blocked) updated.add(packageName) else updated.remove(packageName)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putStringSet(BLOCKED, updated).apply()
        MyCarLog.i("phone media: ${if (blocked) "blocked" else "unblocked"} $packageName")
        main.post { refresh() }
    }

    fun hasNotificationAccess(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        return enabled.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }

    private fun listener(context: Context) = ComponentName(context, MyCarNotificationListener::class.java)

    /** Every active session, blocked or not (the phone's settings list them for blocking). */
    fun allSessions(context: Context): List<MediaController> = try {
        context.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener(context))
    } catch (e: SecurityException) {
        emptyList()
    }

    /**
     * Installed apps that can play media on the phone, whether or not they ever play in the car: browser
     * services (car-enabled or not), Media3 session services and media-button receivers. Lets the driver
     * hide a player before it has played. myCar itself is left out.
     */
    fun installedPlayers(context: Context): Set<String> {
        val pm = context.packageManager
        val services = listOf(
            "android.media.browse.MediaBrowserService",
            "androidx.media3.session.MediaSessionService",
            "androidx.media3.session.MediaLibraryService",
        ).flatMap { action -> runCatching { pm.queryIntentServices(android.content.Intent(action), 0) }.getOrDefault(emptyList()) }
            .map { it.serviceInfo.packageName }
        val receivers = runCatching { pm.queryBroadcastReceivers(android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON), 0) }
            .getOrDefault(emptyList()).map { it.activityInfo.packageName }
        return (services + receivers).filterTo(HashSet()) { it != context.packageName }
    }

    private val _current = MutableStateFlow<PhoneNow?>(null)
    /** The session the car mirrors, or null (see [PhoneMediaPick.choose]). */
    val current: StateFlow<PhoneNow?> = _current.asStateFlow()

    private val _access = MutableStateFlow(true)
    /** Whether Android lets myCar read the phone's sessions (notification access). */
    val access: StateFlow<Boolean> = _access.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var holders = 0
    private var registered = false
    /** The system's order: most recently active first. */
    private var sessions: List<MediaController> = emptyList()
    /** Each callback with the controller it was registered on: a later list brings new controller objects. */
    private val callbacks = HashMap<android.media.session.MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private var chosen: MediaController? = null
    private val labels = HashMap<String, String>()
    private var lastLog: String? = null
    private val press = PlayPress()
    /** When the driver last tapped a button, to log how long the player took to answer. */
    private var tappedAt = 0L
    private var tapped = ""
    private var lastSong: String? = null
    private val refreshNow = Runnable { refresh() }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> track(list.orEmpty()) }

    private val check = object : Runnable {
        override fun run() {
            if (holders == 0) return
            if (!registered) register() else app?.let { context ->
                try {
                    track(context.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener(context)))
                } catch (e: SecurityException) {
                    // Notification access taken away mid-drive: say so, and keep checking for its return.
                    runCatching { context.getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsChanged) }
                    registered = false
                    if (_access.value) MyCarLog.w("phone media: notification access revoked (${e.message})")
                    _access.value = false
                    track(emptyList())
                }
            }
            main.postDelayed(this, CHECK_MS)
        }
    }

    /** Start following the phone's sessions (main thread); every [acquire] needs its [release]. */
    fun acquire(context: Context) {
        if (holders++ > 0) return
        app = context.applicationContext
        register()
        main.postDelayed(check, CHECK_MS)
    }

    fun release() {
        if (holders == 0 || --holders > 0) return
        main.removeCallbacks(check)
        val context = app
        if (registered && context != null) {
            runCatching { context.getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessionsChanged) }
        }
        registered = false
        track(emptyList())
        main.removeCallbacks(refreshNow)
        main.removeCallbacks(checkTap)
        attempt = null
        app = null
        lastLog = null
        lastSong = null
        tappedAt = 0L
    }

    private fun register() {
        val context = app ?: return
        val manager = context.getSystemService(MediaSessionManager::class.java)
        try {
            manager.addOnActiveSessionsChangedListener(sessionsChanged, listener(context), main)
            registered = true
            if (!_access.value) MyCarLog.i("phone media: notification access granted, following sessions")
            _access.value = true
            track(manager.getActiveSessions(listener(context)))
        } catch (e: SecurityException) {
            if (_access.value) MyCarLog.w("phone media: no notification access, can't see Spotify or other phone players (${e.message})")
            _access.value = false
            track(emptyList())
        }
    }

    private fun track(list: List<MediaController>) {
        val tokens = list.map { it.sessionToken }.toSet()
        callbacks.keys.filter { it !in tokens }.forEach { token ->
            callbacks.remove(token)?.let { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        }
        list.forEach { controller ->
            if (controller.sessionToken !in callbacks) {
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
                    override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
                    override fun onSessionDestroyed() = refresh()
                }
                runCatching { controller.registerCallback(callback, main) }
                callbacks[controller.sessionToken] = controller to callback
            }
        }
        sessions = list
        refresh()
    }

    private fun refresh() {
        val context = app
        if (context == null) {
            chosen = null
            _current.value = null
            return
        }
        val blocked = blocked(context)
        val candidates = sessions.map { c ->
            PhoneMediaPick.Candidate(c.packageName, c.playbackState?.state ?: PlaybackState.STATE_NONE, !c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank())
        }
        val pick = PhoneMediaPick.choose(candidates, blocked, context.packageName)
        val controller = pick?.let { p -> sessions.getOrNull(candidates.indexOfFirst { it === p }) }
        chosen = controller
        val shown = controller?.let { now(context, it) }?.let { n ->
            val clock = SystemClock.elapsedRealtime()
            answered(n, clock)
            val playing = press.shown(n.packageName, n.playing, clock)
            if (playing == n.playing) n else n.copy(state = if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED)
        }
        _current.value = shown
        val line = "phone media: access=${_access.value} sessions=${sessions.size} " +
            "(${candidates.joinToString { "${it.packageName}:${it.state}" }}) blocked=${blocked.size} selected=${pick?.packageName ?: "none"}:${pick?.state}"
        if (line != lastLog) {
            MyCarLog.i(line)
            lastLog = line
        }
    }

    private fun now(context: Context, controller: MediaController): PhoneNow {
        val metadata = controller.metadata
        val state = controller.playbackState
        val pkg = controller.packageName
        val label = labels.getOrPut(pkg) {
            runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
        return PhoneNow(
            packageName = pkg,
            appLabel = label,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = (metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
            art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART),
            state = state?.state ?: PlaybackState.STATE_NONE,
            actions = state?.actions ?: 0L,
        )
    }

    /** Logs, once, how long the player took to show a tap: a slow player is the player, not the car. */
    private fun answered(n: PhoneNow, clock: Long) {
        val song = "${n.packageName}|${n.title}|${n.artist}"
        val songChanged = lastSong != null && song != lastSong
        lastSong = song
        if (tappedAt == 0L) return
        val after = clock - tappedAt
        val done = when (tapped) {
            "pause" -> !n.playing
            "play" -> n.playing
            else -> songChanged
        }
        if (done) {
            MyCarLog.i("phone media: ${n.packageName} showed $tapped after $after ms")
            tappedAt = 0L
        } else if (after > 10_000) {
            MyCarLog.w("phone media: ${n.packageName} didn't show $tapped within 10 s")
            tappedAt = 0L
        }
    }

    private fun tap(what: String) {
        tapped = what
        tappedAt = SystemClock.elapsedRealtime()
    }

    /** A tap being worked on: which way it went last, and what the app showed before it. */
    private class Attempt(val packageName: String, val ask: MediaTap.Ask, val songBefore: String, val startedAt: Long) {
        var way = MediaTap.Way.CONTROLS
    }
    private var attempt: Attempt? = null
    private val checkTap = Runnable { checkAttempt() }

    /**
     * A controller for [packageName] read from Android's list at the moment of the tap, so a tap never goes
     * to a session that went away: the chosen session itself if it's still there, else that app's playing
     * one, else its first.
     */
    private fun fresh(packageName: String): MediaController? {
        val context = app ?: return null
        val list = allSessions(context).filter { it.packageName == packageName }
        val token = chosen?.sessionToken
        return list.firstOrNull { it.sessionToken == token }
            ?: list.firstOrNull { MediaTap.playing(it.playbackState?.state ?: PlaybackState.STATE_NONE) }
            ?: list.firstOrNull()
    }

    private fun songOf(c: MediaController): String =
        "${c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)}|${c.metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)}"

    private fun stateOf(c: MediaController): Int = c.playbackState?.state ?: PlaybackState.STATE_NONE

    private fun actionsOf(c: MediaController): String = java.lang.Long.toHexString(c.playbackState?.actions ?: 0L)

    /** Sends [ask] one [way]; a failure is logged, not swallowed, so the log shows why nothing happened. */
    private fun send(c: MediaController, ask: MediaTap.Ask, way: MediaTap.Way) {
        try {
            when (way) {
                MediaTap.Way.CONTROLS -> {
                    val t = c.transportControls
                    when (ask) {
                        MediaTap.Ask.PLAY -> t.play()
                        MediaTap.Ask.PAUSE -> t.pause()
                        MediaTap.Ask.NEXT -> t.skipToNext()
                        MediaTap.Ask.PREVIOUS -> t.skipToPrevious()
                    }
                }
                MediaTap.Way.SESSION_KEY -> {
                    val code = MediaTap.keyCode(ask)
                    val down = c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    val up = c.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                    if (!down || !up) MyCarLog.w("phone media: ${c.packageName}'s session didn't take the ${ask.logName} key")
                }
                MediaTap.Way.SYSTEM_KEY -> {
                    val audio = app?.getSystemService(AudioManager::class.java) ?: return
                    val code = MediaTap.keyCode(ask)
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
            }
        } catch (e: Exception) {
            MyCarLog.w("phone media: ${ask.logName} to ${c.packageName} by ${way.logName} failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun start(ask: MediaTap.Ask, c: MediaController) {
        main.removeCallbacks(checkTap)
        attempt?.let { MyCarLog.i("phone media: ${it.ask.logName} to ${it.packageName} not shown yet when the next tap came") }
        val a = Attempt(c.packageName, ask, songOf(c), SystemClock.elapsedRealtime())
        attempt = a
        tap(ask.logName)
        MyCarLog.i(
            "phone media: tap ${ask.logName} -> ${c.packageName} (session state ${stateOf(c)}, shown ${_current.value?.state}, " +
                "actions 0x${actionsOf(c)}) by ${a.way.logName}"
        )
        send(c, ask, a.way)
        main.postDelayed(checkTap, MediaTap.checkAfter(ask))
    }

    /** Did the app show the tap? If not, the next way; after the last, one line that says it ignored them all. */
    private fun checkAttempt() {
        val a = attempt ?: return
        val context = app ?: return
        val c = fresh(a.packageName)
        val after = SystemClock.elapsedRealtime() - a.startedAt
        if (c == null) {
            MyCarLog.w("phone media: ${a.packageName} has no session any more; ${a.ask.logName} dropped after $after ms")
            attempt = null
            return
        }
        if (MediaTap.answered(a.ask, stateOf(c), a.songBefore, songOf(c))) {
            MyCarLog.i("phone media: ${a.packageName} answered ${a.ask.logName} after $after ms by ${a.way.logName}")
            attempt = null
            return
        }
        // Android's audio service hands a media key to its top media session: only use it when that's this app.
        val reaches = allSessions(context).firstOrNull()?.packageName == a.packageName
        val next = MediaTap.nextWay(a.way, reaches)
        if (next == null) {
            MyCarLog.w(
                "phone media: ${a.packageName} ignored ${a.ask.logName} every way it was sent (session state ${stateOf(c)}, " +
                    "actions 0x${actionsOf(c)}, Android's key reaches it: $reaches)"
            )
            attempt = null
            main.removeCallbacks(refreshNow)
            refresh()
            return
        }
        MyCarLog.i("phone media: ${a.packageName} didn't show ${a.ask.logName} after $after ms; trying ${next.logName}")
        a.way = next
        send(c, a.ask, next)
        main.postDelayed(checkTap, MediaTap.checkAfter(a.ask))
    }

    /**
     * The chosen session's buttons; a session that went away in between does nothing. Play or pause follows
     * the session's real state ([MediaTap.playPauseAsk]), not the button, and shows at once ([PlayPress]);
     * the session's own state takes over when it catches up.
     */
    fun playPause() {
        val packageName = chosen?.packageName ?: return
        val c = fresh(packageName) ?: chosen ?: return
        val pending = attempt
            ?.takeIf { it.packageName == packageName && (it.ask == MediaTap.Ask.PLAY || it.ask == MediaTap.Ask.PAUSE) }
            ?.let { it.ask == MediaTap.Ask.PLAY }
        val ask = MediaTap.playPauseAsk(stateOf(c), pending)
        start(ask, c)
        val wantPlaying = ask == MediaTap.Ask.PLAY
        press.pressed(packageName, wantPlaying = wantPlaying, nowMs = SystemClock.elapsedRealtime())
        _current.value?.let { _current.value = it.copy(state = if (wantPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED) }
        main.removeCallbacks(refreshNow)
        main.postDelayed(refreshNow, PlayPress.HOLD_MS)
    }

    fun next() {
        val packageName = chosen?.packageName ?: return
        (fresh(packageName) ?: chosen)?.let { start(MediaTap.Ask.NEXT, it) }
    }

    fun previous() {
        val packageName = chosen?.packageName ?: return
        (fresh(packageName) ?: chosen)?.let { start(MediaTap.Ask.PREVIOUS, it) }
    }
}

/**
 * The phone's own player beside the map: whatever [PhoneMediaMirror] picked, with its app, song, cover and
 * the buttons its session offers. No X (the driver asked): the dock's song closes and brings back the column,
 * and a new listening session reopens it (see PhonePanelReopen).
 */
@Composable
fun PhoneMediaMirrorPanel(modifier: Modifier = Modifier) {
    val now by PhoneMediaMirror.current.collectAsStateWithLifecycle()
    val current = now
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            if (current == null) {
                Text(stringResource(R.string.phone_media_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            val art = current.art
            if (art != null) {
                Image(
                    art.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.size(140.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.size(12.dp))
            }
            Text(current.appLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(
                current.title.ifBlank { current.appLabel }, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            if (current.artist.isNotBlank()) {
                Text(current.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                GsIconButton(
                    MediaIcons.Previous, stringResource(R.string.car_player_previous), PhoneMediaMirror::previous,
                    enabled = current.can(PlaybackState.ACTION_SKIP_TO_PREVIOUS), size = 56.dp, shape = CircleShape,
                )
                GsIconButton(
                    if (current.playing) MediaIcons.Pause else Icons.Filled.PlayArrow,
                    stringResource(if (current.playing) R.string.car_player_pause else R.string.car_player_play), PhoneMediaMirror::playPause,
                    tone = GsTone.Primary, size = 64.dp, iconSize = 32.dp, shape = CircleShape,
                )
                GsIconButton(
                    MediaIcons.Next, stringResource(R.string.car_player_next), PhoneMediaMirror::next,
                    enabled = current.can(PlaybackState.ACTION_SKIP_TO_NEXT), size = 56.dp, shape = CircleShape,
                )
            }
        }
    }
}
