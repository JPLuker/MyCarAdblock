package io.github.sirionero.mycar

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process

/**
 * Restarts myCar's process and reopens it: Android loads an app's code only when its process starts, so
 * code installed meanwhile (Cinema's Firefox engine, an optional split) is usable only after a restart.
 *
 * The usual "process phoenix" way: [RestartActivity] runs in a process of its own (`:restart`), ends the
 * old process, starts myCar again and goes. Only from a screen in view (Android lets a foreground app
 * start its own screens), and never during a drive: the caller checks [mayRestart].
 */
object AppRestart {
    private const val EXTRA_PID = "io.github.sirionero.mycar.restart.PID"
    private const val EXTRA_THEN = "io.github.sirionero.mycar.restart.THEN"

    /** Set on the reopened MyCarActivity: which screen to show again (see MyCarApp). */
    const val EXTRA_REOPEN = "io.github.sirionero.mycar.restart.REOPEN"
    const val REOPEN_CINEMA_SETTINGS = "cinema_settings"

    /** No car connected or connecting: a restart would end the drive. */
    fun mayRestart(): Boolean = when (SessionStatus.state.value.phase) {
        SessionStatus.Phase.CONNECTING, SessionStatus.Phase.PROJECTING -> false
        else -> true
    }

    fun restart(activity: Activity, reopen: String?) {
        if (!mayRestart()) {
            MyCarLog.w("restart: not during a drive")
            return
        }
        // From the background Android wouldn't open the new process's screen, and myCar would only close.
        val resumed = (activity as? androidx.lifecycle.LifecycleOwner)?.lifecycle?.currentState
            ?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ?: false
        if (!resumed) {
            MyCarLog.w("restart: not with myCar out of view")
            return
        }
        val then = Intent(activity, MyCarActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .apply { if (reopen != null) putExtra(EXTRA_REOPEN, reopen) }
        MyCarLog.i("restart: restarting myCar to load newly installed code")
        val started = runCatching {
            activity.startActivity(
                Intent(activity, RestartActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_PID, Process.myPid())
                    .putExtra(EXTRA_THEN, then),
            )
        }
        if (started.isFailure) {
            MyCarLog.w("restart: couldn't start (${started.exceptionOrNull()?.javaClass?.simpleName})")
            return
        }
        activity.finishAffinity()
        Runtime.getRuntime().exit(0)
    }

    internal fun finish(context: Context, intent: Intent) {
        val pid = intent.getIntExtra(EXTRA_PID, -1)
        if (pid > 0 && pid != Process.myPid()) Process.killProcess(pid)
        @Suppress("DEPRECATION")
        val then = intent.getParcelableExtra<Intent>(EXTRA_THEN)
        if (then != null) context.startActivity(then)
    }
}

/** The `:restart` process's only screen: shows nothing, ends the old process, reopens myCar, goes. */
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppRestart.finish(this, intent)
        finish()
        Runtime.getRuntime().exit(0)
    }
}
