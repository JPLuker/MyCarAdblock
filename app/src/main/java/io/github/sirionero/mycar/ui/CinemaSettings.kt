package io.github.sirionero.mycar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.sirionero.mycar.BuildConfig
import io.github.sirionero.mycar.R
import io.github.sirionero.mycar.cinema.Cinema
import io.github.sirionero.mycar.cinema.CinemaSite
import io.github.sirionero.mycar.cinema.CinemaBrowserEngine
import io.github.sirionero.mycar.cinema.CinemaGeckoBridge
import io.github.sirionero.mycar.cinema.CinemaGeckoInstaller
import io.github.sirionero.mycar.cinema.CinemaSignedXpi
import io.github.sirionero.mycar.cinema.CinemaExtensionConsent

/**
 * Cinema, set up here on the phone: the video sites that show as tiles in the car, each one as on
 * a phone or as on a computer, and whether video shows only with the car parked - on unless the
 * driver turns it off, after a warning.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CinemaSection() {
    val context = LocalContext.current
    val geckoStatus by CinemaGeckoInstaller.status.collectAsState()
    // Android's unknown-app-source permission is changed on an external Settings screen.
    // Snapshotting it only when status changes leaves the old "Allow install" label visible
    // after the user returns. Refresh on each foreground resume instead.
    var canInstallPackages by remember(context) {
        mutableStateOf(context.packageManager.canRequestPackageInstalls())
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstallPackages = context.packageManager.canRequestPackageInstalls()
        CinemaGeckoInstaller.refresh(context)
    }
    // Also restore any verified download if this screen is first composed while its
    // Activity is already resumed and no new ON_RESUME event will be dispatched.
    LaunchedEffect(Unit) { CinemaGeckoInstaller.refresh(context) }
    // Signed debug APKs need the optional split ZIP from the exact same CI run.
    val testGeckoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) CinemaGeckoInstaller.importDebugSplit(context, uri)
    }
    val geckoInstalled = CinemaGeckoInstaller.ready(context)
    val signedXpiStatus by CinemaSignedXpi.status.collectAsState()
    val userExtensions by CinemaSignedXpi.installed.collectAsState()
    val manageExtensionMessage by CinemaSignedXpi.managementMessage.collectAsState()
    val extensionManagementBusy by CinemaSignedXpi.managementBusy.collectAsState()
    val extensionPermissionRequest by CinemaExtensionConsent.pending.collectAsState()
    var removeExtensionAsk by remember { mutableStateOf<io.github.sirionero.mycar.cinema.CinemaInstalledExtension?>(null) }
    // Do not initialize native Gecko merely because the phone Settings page is open.
    // The user can explicitly refresh the add-on list or complete an XPI import.
    LaunchedEffect(signedXpiStatus) {
        if (geckoInstalled && signedXpiStatus is CinemaSignedXpi.Status.Installed)
            CinemaSignedXpi.refresh(context)
    }
    val xpiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) CinemaSignedXpi.importDocument(context, uri)
    }
    val sites by Cinema.sites.collectAsState()
    val parkedOnly by Cinema.parkedOnly.collectAsState()
    val adBlockEnabled by Cinema.adBlockEnabled.collectAsState()
    val sponsorBlockEnabled by Cinema.sponsorBlockEnabled.collectAsState()
    val sponsorBlockError by Cinema.sponsorBlockError.collectAsState()
    val browserEngine by Cinema.browserEngine.collectAsState()
    val backgroundAudio by Cinema.backgroundAudio.collectAsState()
    var warning by remember { mutableStateOf(false) }
    var browserSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var resetAsk by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    // Not for the suggested sites (YouTube, RaiPlay, Twitch and "More sites"), which had the warning
    // and the question too: the driver's own sites may be at home whatever their names look like.
    val askLocalNetwork = rememberLocalNetworkAsk(::ownSitesMayBlock)

    SettingsSection(
        "Cinema",
        footer = stringResource(R.string.settings_cinema_footer),
    ) {
        // A site at home (Jellyfin, the router) needs the home network, which Android 17 keeps
        // myCar off until it's allowed.
        LocalNetworkRow(sites.map { it.url }, ::ownSitesMayBlock)
        SettingsRow(
            stringResource(R.string.settings_cinema_parked_only),
            Modifier.toggleable(parkedOnly, role = Role.Switch) { on ->
                if (on) Cinema.setParkedOnly(true) else warning = true
            },
            subtitle = if (parkedOnly) {
                stringResource(R.string.settings_cinema_parked_only_on)
            } else {
                stringResource(R.string.settings_cinema_parked_only_off)
            },
            icon = if (parkedOnly) Icons.Filled.PlayArrow else Icons.Filled.Warning,
            tint = if (parkedOnly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            trailing = { Switch(checked = parkedOnly, onCheckedChange = null) },
        )
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.settings_cinema_background_audio),
            Modifier.toggleable(backgroundAudio, role = Role.Switch) {
                Cinema.setBackgroundAudio(it)
            },
            subtitle = stringResource(R.string.settings_cinema_background_audio_detail),
            trailing = { Switch(checked = backgroundAudio, onCheckedChange = null) },
        )
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.cinema_browser_settings),
            Modifier.clickable { browserSettingsOpen = !browserSettingsOpen },
            subtitle = stringResource(
                if (browserEngine == CinemaBrowserEngine.FIREFOX_GECKOVIEW) R.string.cinema_browser_settings_gecko
                else R.string.cinema_browser_settings_webview,
            ),
            trailing = {
                Text(stringResource(if (browserSettingsOpen) R.string.cinema_browser_hide else R.string.common_open),
                    color = MaterialTheme.colorScheme.primary)
            },
        )
        if (browserSettingsOpen) {
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.settings_cinema_ad_block),
            Modifier.toggleable(adBlockEnabled, role = Role.Switch) { Cinema.setAdBlockEnabled(it) },
            subtitle = stringResource(
                if (browserEngine == CinemaBrowserEngine.FIREFOX_GECKOVIEW)
                    R.string.settings_cinema_ad_block_detail_gecko
                else R.string.settings_cinema_ad_block_detail,
            ),
            trailing = { Switch(checked = adBlockEnabled, onCheckedChange = null) },
        )
        SettingsDivider()
        Text(
            stringResource(R.string.settings_cinema_browser_engine),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        SettingsRow(
            stringResource(R.string.settings_cinema_engine_webview),
            Modifier.selectable(
                selected = browserEngine == CinemaBrowserEngine.ANDROID_WEBVIEW,
                role = Role.RadioButton,
                onClick = { Cinema.setBrowserEngine(CinemaBrowserEngine.ANDROID_WEBVIEW) },
            ),
            subtitle = stringResource(R.string.settings_cinema_engine_webview_detail),
            trailing = {
                RadioButton(selected = browserEngine == CinemaBrowserEngine.ANDROID_WEBVIEW, onClick = null)
            },
        )
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.settings_cinema_engine_gecko),
            Modifier.selectable(
                selected = browserEngine == CinemaBrowserEngine.FIREFOX_GECKOVIEW,
                enabled = geckoInstalled,
                role = Role.RadioButton,
                onClick = { Cinema.setBrowserEngine(CinemaBrowserEngine.FIREFOX_GECKOVIEW) },
            ),
            subtitle = stringResource(
                when {
                    geckoInstalled -> R.string.settings_cinema_engine_gecko_ready
                    geckoStatus is CinemaGeckoInstaller.Status.Downloaded ->
                        R.string.settings_cinema_engine_gecko_downloaded
                    geckoStatus is CinemaGeckoInstaller.Status.Installing ->
                        R.string.settings_cinema_engine_installing
                    geckoStatus is CinemaGeckoInstaller.Status.RestartRequired ->
                        R.string.settings_cinema_engine_restart_short
                    else -> R.string.settings_cinema_engine_gecko_pending
                },
            ),
            trailing = {
                RadioButton(
                    selected = browserEngine == CinemaBrowserEngine.FIREFOX_GECKOVIEW,
                    onClick = null,
                    enabled = geckoInstalled,
                )
            },
        )
        if (!geckoInstalled) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val status = geckoStatus) {
                    is CinemaGeckoInstaller.Status.Downloading -> {
                        Text(stringResource(R.string.settings_cinema_engine_downloading, (status.fraction * 100).toInt()))
                        LinearProgressIndicator(progress = { status.fraction }, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { CinemaGeckoInstaller.cancel(context) }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                    CinemaGeckoInstaller.Status.Checking -> {
                        Text(stringResource(
                            if (CinemaGeckoInstaller.importing) R.string.settings_cinema_engine_importing
                            else R.string.settings_cinema_engine_checking,
                        ))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { CinemaGeckoInstaller.cancel(context) }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                    is CinemaGeckoInstaller.Status.Downloaded -> {
                        Button(onClick = {
                            if (canInstallPackages) {
                                CinemaGeckoInstaller.install(context)
                            } else {
                                CinemaGeckoInstaller.askInstallPermission(context)
                            }
                        }) {
                            Text(stringResource(
                                if (canInstallPackages) R.string.settings_cinema_engine_install
                                else R.string.settings_cinema_engine_allow_install,
                            ))
                        }
                    }
                    // The Firefox radio row already shows the installation state.
                    // Do not repeat the same message immediately underneath.
                    CinemaGeckoInstaller.Status.Installing -> Unit
                    // Android loads an app's code only when it starts: myCar restarts itself and comes back
                    // here, unless a car is connected (that would end the drive), when it's a button for later.
                    CinemaGeckoInstaller.Status.RestartRequired -> {
                        val session by io.github.sirionero.mycar.SessionStatus.state.collectAsState()
                        val mayRestart = remember(session) { io.github.sirionero.mycar.AppRestart.mayRestart() }
                        val activity = context as? android.app.Activity
                        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                        if (mayRestart && activity != null) {
                            // Only with this screen in view: from the background Android wouldn't let the new
                            // process open, and myCar would just close. A moment first, to read what happens.
                            LaunchedEffect(Unit) {
                                lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                                    kotlinx.coroutines.delay(1_500)
                                    io.github.sirionero.mycar.AppRestart.restart(activity, io.github.sirionero.mycar.AppRestart.REOPEN_CINEMA_SETTINGS)
                                }
                            }
                        }
                        Text(
                            stringResource(
                                if (mayRestart) R.string.settings_cinema_engine_restart_required
                                else R.string.cinema_engine_restart_during_drive,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (mayRestart && activity != null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                    is CinemaGeckoInstaller.Status.Failed -> {
                        Text(
                            if (status.signingMismatch) {
                                stringResource(R.string.settings_cinema_engine_signing_error)
                            } else {
                                status.reason
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (status.signingMismatch) {
                            Text(
                                stringResource(R.string.settings_cinema_engine_signing_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // Every build downloads its own matching engine (a debug build from the pre-release its
                        // Build run published); importing the ZIP by hand stays as a debug build's offline way.
                        Button(onClick = { CinemaGeckoInstaller.download(context) }) {
                            Text(stringResource(R.string.settings_cinema_engine_retry))
                        }
                        if (BuildConfig.DEBUG) {
                            TextButton(onClick = { testGeckoPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                                Text(stringResource(R.string.settings_cinema_engine_choose_matching_zip))
                            }
                        }
                    }
                    else -> {
                        Button(onClick = { CinemaGeckoInstaller.download(context) }) {
                            Text(stringResource(R.string.settings_cinema_engine_download))
                        }
                        if (BuildConfig.DEBUG) {
                            TextButton(onClick = { testGeckoPicker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                                Text(stringResource(R.string.settings_cinema_engine_import_zip))
                            }
                            Text(
                                stringResource(R.string.settings_cinema_engine_import_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        if (browserEngine == CinemaBrowserEngine.FIREFOX_GECKOVIEW) {
        SettingsDivider()
        SettingsRow(
            stringResource(R.string.settings_cinema_sponsorblock),
            Modifier.toggleable(sponsorBlockEnabled, role = Role.Switch) { Cinema.setSponsorBlockEnabled(it) },
            subtitle = sponsorBlockError ?: stringResource(R.string.settings_cinema_sponsorblock_detail),
            trailing = { Switch(checked = sponsorBlockEnabled, onCheckedChange = null) },
        )
        }
        if (geckoInstalled) {
            SettingsDivider()
            Text(
                stringResource(R.string.settings_cinema_extensions_header),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.settings_cinema_extension_import_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    enabled = signedXpiStatus !is CinemaSignedXpi.Status.Reading &&
                        signedXpiStatus !is CinemaSignedXpi.Status.Installing,
                    onClick = { xpiPicker.launch(arrayOf("*/*")) },
                ) { Text(stringResource(R.string.settings_cinema_extension_import)) }
                when (val state = signedXpiStatus) {
                    CinemaSignedXpi.Status.Reading -> Text(stringResource(R.string.settings_cinema_extension_reading))
                    CinemaSignedXpi.Status.Installing -> Text(stringResource(R.string.settings_cinema_extension_installing))
                    is CinemaSignedXpi.Status.Installed -> Text(
                        stringResource(R.string.settings_cinema_extension_installed, state.id),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    is CinemaSignedXpi.Status.Failed -> Text(
                        state.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    else -> Unit
                }
                if (manageExtensionMessage != null) {
                    Text(
                        manageExtensionMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.settings_cinema_extension_list_header),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { CinemaSignedXpi.refresh(context) },
                        enabled = !extensionManagementBusy &&
                            signedXpiStatus !is CinemaSignedXpi.Status.Installing &&
                            signedXpiStatus !is CinemaSignedXpi.Status.Reading,
                    ) { Text(stringResource(R.string.settings_cinema_extension_refresh)) }
                }
                if (userExtensions.isEmpty()) {
                    Text(
                        stringResource(R.string.settings_cinema_extension_list_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                userExtensions.forEach { extension ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(extension.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                "${extension.version} · ${extension.id}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = extension.enabled,
                            enabled = !extensionManagementBusy &&
                                signedXpiStatus !is CinemaSignedXpi.Status.Installing &&
                                signedXpiStatus !is CinemaSignedXpi.Status.Reading,
                            onCheckedChange = { CinemaSignedXpi.setEnabled(context, extension.id, it) },
                        )
                        IconButton(
                            enabled = !extensionManagementBusy &&
                                signedXpiStatus !is CinemaSignedXpi.Status.Installing &&
                                signedXpiStatus !is CinemaSignedXpi.Status.Reading,
                            onClick = { removeExtensionAsk = extension },
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.settings_cinema_extension_remove),
                            )
                        }
                    }
                }
            }
        }
        }
        SettingsDivider()
        PhoneVideosRow()
        sites.forEach { site ->
            SettingsDivider()
            SiteRow(site)
        }
        SettingsDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                name,
                { name = it },
                label = { Text(stringResource(R.string.settings_cinema_name)) },
                placeholder = { Text("Jellyfin") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                address,
                { address = it },
                label = { Text(stringResource(R.string.settings_cinema_address)) },
                placeholder = { Text("https://example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            // Reset goes under on a narrow phone or with large text, instead of three lines of it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        val url = Cinema.normalizeUrl(address)
                        Cinema.add(CinemaSite(name.trim().ifEmpty { CinemaSite("", url).host }, url))
                        name = ""
                        address = ""
                        askLocalNetwork(listOf(url)) {}
                    },
                    // Only an address with a host: "my site" made a tile with no name that opened nothing.
                    enabled = CinemaSite("", Cinema.normalizeUrl(address)).host.isNotEmpty(),
                ) { Text(stringResource(R.string.settings_cinema_add_site)) }
                // The chips below add back a suggested site that's missing; this only ever takes
                // the driver's own sites away, so it asks first.
                if (sites != Cinema.SUGGESTED) {
                    TextButton(onClick = { resetAsk = true }) { Text(stringResource(R.string.settings_cinema_reset)) }
                }
            }
        }
        MoreSitesRow()
    }

    val deletingExtension = removeExtensionAsk
    if (deletingExtension != null) {
        AlertDialog(
            onDismissRequest = { removeExtensionAsk = null },
            title = { Text(stringResource(R.string.settings_cinema_extension_remove_title)) },
            text = {
                Text(stringResource(R.string.settings_cinema_extension_remove_detail, deletingExtension.name))
            },
            confirmButton = {
                Button(onClick = {
                    CinemaSignedXpi.uninstall(context, deletingExtension.id)
                    removeExtensionAsk = null
                }) { Text(stringResource(R.string.settings_cinema_extension_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removeExtensionAsk = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    val pendingExtension = extensionPermissionRequest
    if (pendingExtension != null) {
        AlertDialog(
            onDismissRequest = { CinemaExtensionConsent.decide(false) },
            title = { Text(stringResource(R.string.settings_cinema_extension_consent_title)) },
            text = {
                Column(
                    Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(pendingExtension.id, style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.settings_cinema_extension_consent_detail))
                    val requested = pendingExtension.permissions +
                        pendingExtension.origins + pendingExtension.dataCollectionPermissions
                    requested.distinct().forEach { permission -> Text("• $permission") }
                    Text(
                        stringResource(R.string.settings_cinema_extension_import_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { CinemaExtensionConsent.decide(true) }) {
                    Text(stringResource(R.string.settings_cinema_extension_consent_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = { CinemaExtensionConsent.decide(false) }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    if (resetAsk) {
        val own = sites.filter { site -> Cinema.SUGGESTED.none { it.url == site.url } }
        val sep = stringResource(R.string.common_list_separator)
        AlertDialog(
            onDismissRequest = { resetAsk = false },
            title = { Text(stringResource(R.string.settings_cinema_reset_title)) },
            text = {
                Text(
                    if (own.isEmpty()) {
                        stringResource(R.string.settings_cinema_reset_text, Cinema.SUGGESTED.joinToString(sep) { it.name })
                    } else {
                        stringResource(R.string.settings_cinema_reset_text_own, Cinema.SUGGESTED.joinToString(sep) { it.name }, own.joinToString(sep) { it.name })
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Cinema.backToSuggested()
                    resetAsk = false
                }) { Text(stringResource(R.string.settings_cinema_reset_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { resetAsk = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (warning) {
        AlertDialog(
            onDismissRequest = { warning = false },
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.settings_cinema_warning_title)) },
            text = {
                Text(
                    stringResource(R.string.settings_cinema_warning_text),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Cinema.setParkedOnly(false)
                    warning = false
                }) { Text(stringResource(R.string.settings_cinema_warning_off), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                Button(onClick = { warning = false }) { Text(stringResource(R.string.settings_cinema_warning_keep)) }
            },
        )
    }
}

/** A site: its name and address; the switch asks for its computer layout; the bin takes it off the list. */
@Composable
private fun SiteRow(site: CinemaSite) {
    // A suggested site comes back from "More sites"; one of the driver's own (Jellyfin at home)
    // would have to be typed in again: asked first.
    var removeAsk by remember { mutableStateOf(false) }
    val own = (Cinema.SUGGESTED + Cinema.MORE).none { it.url == site.url }
    if (removeAsk) {
        ConfirmDialog(
            title = stringResource(R.string.settings_cinema_remove_title, site.name),
            text = stringResource(R.string.settings_cinema_remove_site_text),
            confirm = stringResource(R.string.common_remove),
            onConfirm = { Cinema.remove(site) },
            onDismiss = { removeAsk = false },
        )
    }
    SettingsRow(
        site.name,
        Modifier.toggleable(site.desktop, role = Role.Switch) { Cinema.setDesktop(site, it) },
        subtitle = site.host + " · " +
            stringResource(if (site.desktop) R.string.settings_cinema_layout_computer else R.string.settings_cinema_layout_phone) +
            (if (Cinema.isProtected(site)) " · " + stringResource(R.string.settings_cinema_protected) else ""),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = site.desktop, onCheckedChange = null)
                IconButton(onClick = { if (own) removeAsk = true else Cinema.remove(site) }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.settings_cinema_remove, site.name))
                }
            }
        },
    )
}

/** The home network rule (LocalNetwork.mayBlock) for the sites the driver added, not the suggested ones. */
private fun ownSitesMayBlock(context: android.content.Context, urls: List<String>): Boolean =
    io.github.sirionero.mycar.LocalNetwork.mayBlock(
        context,
        urls.filter { url -> (io.github.sirionero.mycar.cinema.Cinema.SUGGESTED + io.github.sirionero.mycar.cinema.Cinema.MORE).none { it.url == url } },
    )
