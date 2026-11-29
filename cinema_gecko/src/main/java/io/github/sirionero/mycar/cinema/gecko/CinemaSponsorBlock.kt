package io.github.sirionero.mycar.cinema.gecko

import android.content.Context
import io.github.sirionero.mycar.MyCarLog
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Optional Mozilla-signed SponsorBlock from AMO. It is NOT an ad blocker:
 * it skips community-identified sponsor segments in YouTube videos.
 *
 * Never bundle or re-sign an extension, and never claim an install succeeded until
 * GeckoView confirms the expected signed extension ID and requested enabled state.
 */
internal object CinemaSponsorBlock {
    private const val ID = "sponsorBlocker@ajay.app"
    private const val XPI = "https://addons.mozilla.org/firefox/downloads/latest/sponsorblock/latest.xpi"
    private const val KEY_LAST_UPDATE = "sponsorblock_update_checked"
    private const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000L

    fun ensure(
        context: Context,
        runtime: GeckoRuntime,
        enabled: Boolean,
        onReady: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val controller = runtime.webExtensionController
        CinemaExtensionPrompts.allowOfficial(runtime, ID, enabled)
        controller.list().accept({ extensions ->
            val existing = extensions?.firstOrNull { it.id == ID }
            when {
                existing != null && existing.metaData.enabled == enabled -> {
                    MyCarLog.i("gecko: SponsorBlock already ${if (enabled) "enabled" else "disabled"}", "CINEMA")
                    if (enabled) checkForUpdate(context, controller, existing)
                    onReady()
                }
                existing != null -> {
                    val action = if (enabled) {
                        controller.enable(existing, WebExtensionController.EnableSource.USER)
                    } else {
                        controller.disable(existing, WebExtensionController.EnableSource.USER)
                    }
                    action.accept({ updated ->
                        if (updated != null && updated.metaData.enabled == enabled) {
                            MyCarLog.i("gecko: SponsorBlock ${if (enabled) "enabled" else "disabled"}", "CINEMA")
                            if (enabled) checkForUpdate(context, controller, updated)
                            onReady()
                        } else {
                            onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_unconfirmed))
                        }
                    }, { failure ->
                        onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_switch, failure))
                    })
                }
                !enabled -> {
                    MyCarLog.i("gecko: SponsorBlock not installed; OFF confirmed", "CINEMA")
                    onReady()
                }
                else -> {
                    MyCarLog.i("gecko: requesting official Mozilla-signed SponsorBlock XPI", "CINEMA")
                    controller.install(XPI, WebExtensionController.INSTALLATION_METHOD_MANAGER)
                        .accept({ extension ->
                            if (extension?.id != ID) {
                                if (extension != null) controller.uninstall(extension)
                                onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_wrong))
                            } else if (extension.metaData.enabled) {
                                MyCarLog.i("gecko: signed SponsorBlock installed and enabled", "CINEMA")
                                onReady()
                            } else {
                                controller.enable(extension, WebExtensionController.EnableSource.USER)
                                    .accept({ updated ->
                                        if (updated != null && updated.metaData.enabled) {
                                            MyCarLog.i("gecko: signed SponsorBlock enabled after install", "CINEMA")
                                            onReady()
                                        } else {
                                            onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_enable))
                                        }
                                    }, { failure ->
                                        onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_enable, failure))
                                    })
                            }
                        }, { failure ->
                            onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_install, failure))
                        })
                }
            }
        }, { failure ->
            onError(said(io.github.sirionero.mycar.R.string.cinema_firefox_sb_check, failure))
        })
    }

    private fun checkForUpdate(
        context: Context,
        controller: WebExtensionController,
        extension: WebExtension,
    ) {
        val prefs = context.applicationContext.getSharedPreferences("cinema_firefox", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previous = prefs.getLong(KEY_LAST_UPDATE, 0)
        if (now - previous in 0 until UPDATE_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_UPDATE, now).apply()
        controller.update(extension).accept(
            { /* Existing SponsorBlock settings are retained by GeckoView. */ },
            { MyCarLog.w("cinema: SponsorBlock update failed (" + (it?.message ?: "unknown error") + ")") },
        )
    }
}
