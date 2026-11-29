package io.github.sirionero.mycar.cinema.gecko

import android.content.Context
import android.net.Uri
import io.github.sirionero.mycar.MyCarLog
import io.github.sirionero.mycar.cinema.CinemaSignedXpiInstaller
import io.github.sirionero.mycar.cinema.CinemaInstalledExtension
import io.github.sirionero.mycar.cinema.CinemaExtensionManagementPolicy
import java.io.File
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension

/**
 * Optional-feature handler for user-selected, Mozilla-signed Firefox XPI files.
 * Never installBuiltIn() and never silently approve requested host permissions.
 */
class CinemaSignedXpiInstallerImpl : CinemaSignedXpiInstaller {
    private var installation: GeckoResult<WebExtension>? = null
    private var finished = false

    override fun install(
        context: Context,
        xpiFile: File,
        finished: (id: String?, error: String?) -> Unit,
    ) {
        check(!this.finished && installation == null) { "This XPI importer is already used." }
        val runtime = CinemaGeckoRuntime.get(context.applicationContext)
        check(CinemaExtensionPrompts.beginUserXpi(runtime)) {
            said(io.github.sirionero.mycar.R.string.cinema_xpi_pending)
        }
        val uri = Uri.fromFile(xpiFile).toString()
        try {
            val request = runtime.webExtensionController.install(
                uri,
                org.mozilla.geckoview.WebExtensionController.INSTALLATION_METHOD_MANAGER,
            )
            installation = request
            request.accept({ extension ->
                done()
                if (extension == null || extension.id.isBlank()) {
                    finished(null, said(io.github.sirionero.mycar.R.string.cinema_xpi_unconfirmed))
                } else {
                    MyCarLog.i("cinema: signed user XPI installed (id=${extension.id})", "CINEMA")
                    finished(extension.id, null)
                }
            }, { error ->
                done()
                finished(null, said(io.github.sirionero.mycar.R.string.cinema_xpi_rejected, error))
            })
        } catch (failure: Exception) {
            done()
            finished(null, said(io.github.sirionero.mycar.R.string.cinema_xpi_install_failed, failure))
        }
    }

    override fun list(
        context: Context,
        finished: (List<CinemaInstalledExtension>?, String?) -> Unit,
    ) {
        try {
            val runtime = CinemaGeckoRuntime.get(context.applicationContext)
            CinemaExtensionPrompts.ensureAttached(runtime)
            runtime.webExtensionController.list().accept({ extensions ->
                val entries = extensions.orEmpty().filter { !it.isBuiltIn }.map { extension ->
                    CinemaInstalledExtension(
                        id = extension.id,
                        name = extension.metaData.name ?: extension.id,
                        version = extension.metaData.version,
                        enabled = extension.metaData.enabled,
                    )
                }
                finished(entries, null)
            }, { failure ->
                finished(null, said(io.github.sirionero.mycar.R.string.cinema_xpi_list, failure))
            })
        } catch (failure: Exception) {
            finished(null, said(io.github.sirionero.mycar.R.string.cinema_xpi_list, failure))
        }
    }

    override fun setEnabled(
        context: Context,
        id: String,
        enabled: Boolean,
        finished: (String?) -> Unit,
    ) {
        if (!CinemaExtensionManagementPolicy.userManaged(id)) {
            finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_builtin))
            return
        }
        try {
            val controller = CinemaGeckoRuntime.get(context.applicationContext).webExtensionController
            controller.list().accept({ extensions ->
                val extension = extensions?.firstOrNull { it.id == id && !it.isBuiltIn }
                if (extension == null) {
                    finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_not_found))
                } else if (extension.metaData.enabled == enabled) {
                    finished(null)
                } else {
                    val operation = if (enabled) {
                        controller.enable(extension, org.mozilla.geckoview.WebExtensionController.EnableSource.USER)
                    } else {
                        controller.disable(extension, org.mozilla.geckoview.WebExtensionController.EnableSource.USER)
                    }
                    operation.accept({ result ->
                        finished(if (result != null && result.metaData.enabled == enabled) null
                            else said(io.github.sirionero.mycar.R.string.cinema_xpi_state_unconfirmed))
                    }, { error -> finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_setting_failed, error)) })
                }
            }, { failure -> finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_inspect, failure)) })
        } catch (failure: Exception) {
            finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_setting_failed, failure))
        }
    }

    override fun uninstall(
        context: Context,
        id: String,
        finished: (String?) -> Unit,
    ) {
        if (!CinemaExtensionManagementPolicy.userManaged(id)) {
            finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_builtin))
            return
        }
        try {
            val controller = CinemaGeckoRuntime.get(context.applicationContext).webExtensionController
            controller.list().accept({ extensions ->
                val extension = extensions?.firstOrNull { it.id == id && !it.isBuiltIn }
                if (extension == null) {
                    finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_not_found))
                } else {
                    controller.uninstall(extension).accept(
                        { finished(null) },
                        { failure -> finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_uninstall, failure)) },
                    )
                }
            }, { failure -> finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_inspect, failure)) })
        } catch (failure: Exception) {
            finished(said(io.github.sirionero.mycar.R.string.cinema_xpi_uninstall, failure))
        }
    }

    override fun cancel() {
        if (finished) return
        installation?.cancel()
        done()
    }

    private fun done() {
        if (finished) return
        finished = true
        installation = null
        CinemaExtensionPrompts.endUserXpi()
    }
}
