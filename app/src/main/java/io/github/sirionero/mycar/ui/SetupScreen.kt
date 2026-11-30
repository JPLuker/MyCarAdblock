package io.github.sirionero.mycar.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.sirionero.mycar.AppSettings
import io.github.sirionero.mycar.CertCatalog
import io.github.sirionero.mycar.CertProvider
import io.github.sirionero.mycar.KEY_MIC_ASKED
import io.github.sirionero.mycar.R
import io.github.sirionero.mycar.speech.VoiceLanguages
import io.github.sirionero.mycar.speech.VoiceLanguage
import io.github.sirionero.mycar.car.CarSettings
import android.speech.SpeechRecognizer
import androidx.compose.runtime.collectAsState
import io.github.sirionero.mycar.speech.SpeechModels
import io.github.sirionero.mycar.Words
import io.github.sirionero.mycar.call.CarCalls
import io.github.sirionero.mycar.notify.NotificationAccess
import io.github.sirionero.mycar.car.Prefetch
import io.github.sirionero.mycar.host.AndroidAuto
import io.github.sirionero.mycar.setup.FirstSetup
import io.github.sirionero.mycar.setup.SetupSignals
import io.github.sirionero.mycar.setup.SetupSteps
import io.github.sirionero.mycar.setup.SetupSteps.Id
import io.github.sirionero.mycar.setup.SetupSteps.Status
import io.github.sirionero.mycar.stats.UsageStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the setup list was opened from: the first run, or "Take me back to the initial setup". */
enum class SetupEntry { FIRST_RUN, RETURN }

/**
 * Setting up myCar as one list: what's needed to connect, what the drive needs, and the rest,
 * with a tick on everything done. The first run starts here, and "Take me back to the initial
 * setup" comes back to the same list later, with nothing reset or deleted. One big button always
 * does the next thing left; nothing asks by itself.
 */
@Composable
fun SetupScreen(entry: SetupEntry, onDone: () -> Unit, onRequestCallScreening: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signals by remember { mutableStateOf(SetupSignals.read(context)) }
    fun refresh() {
        signals = SetupSignals.read(context)
    }
    // Back from Android's screens (Android Auto, notification access, app info): read it again.
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    val steps = SetupSteps.compute(signals)
    fun status(id: Id) = steps.first { it.id == id }.status
    val next = SetupSteps.next(steps)

    /** [passOver]: "Done" with calls, map and music still off, which then aren't offered first again. */
    fun finish(passOver: Boolean = false) {
        if (passOver && status(Id.PERMISSIONS) == Status.TODO) FirstSetup.skip(context, Id.PERMISSIONS)
        if (passOver && status(Id.MESSAGES) == Status.TODO) FirstSetup.skip(context, Id.MESSAGES)
        FirstSetup.finish(context)
        onDone()
    }
    BackHandler { finish() }

    // --- The certificate ---------------------------------------------------------------------
    var certBusy by remember { mutableStateOf(false) }
    var certNote by remember { mutableStateOf<String?>(null) }
    fun getCertificates() {
        if (certBusy) return
        certBusy = true
        certNote = null
        scope.launch {
            val downloads = withContext(Dispatchers.IO) {
                runCatching {
                    CertCatalog.downloadAll(context).also { result ->
                        result.ready.firstOrNull()?.let { CertCatalog.activate(context, it) }
                    }
                }.getOrNull()
            }
            certBusy = false
            val ready = downloads?.ready.orEmpty()
            certNote = when {
                ready.isEmpty() && downloads?.failed?.values?.any { "not the expected certificate" in it } == true ->
                    Words.get(R.string.setup_cert_wrong_file)
                ready.isEmpty() -> Words.get(R.string.setup_cert_no_download)
                ready.size < CertCatalog.entries.size ->
                    Words.get(R.string.setup_cert_some_ready, ready.size, CertCatalog.entries.size, label(ready.first()))
                else -> null
            }
            refresh()
        }
    }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingUri = uri
    }

    // --- Android Auto and myCar's own switch ---------------------------------------------------
    // Shown as soon as Android Auto's page has been opened: where it can't be turned off (on many
    // phones it's part of Android), coming back finds the way to keep it already in sight.
    var showKeep by rememberSaveable { mutableStateOf(false) }
    fun openAndroidAuto() {
        val pkg = AndroidAuto.installedPackage(context) ?: return
        showKeep = true
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null)))
        }
    }
    fun turnOn() {
        AppSettings.setMyCarEnabled(context, true)
        AppSettings.applyMyCarEnabled(context)
        refresh()
    }

    // --- Calls, map and music: one request for all of it ------------------------------------
    // What Android said of each permission before the request, and when it went: refused again
    // after an explanation, or answered quicker than a person can tap (no dialog), it's blocked.
    var explainedBefore by remember { mutableStateOf(emptyMap<String, Boolean>()) }
    var askedAt by remember { mutableLongStateOf(0L) }
    val driveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val activity = context as? Activity
        val noDialog = SystemClock.uptimeMillis() - askedAt < NO_DIALOG_MS
        val blocked = if (activity == null) emptyList() else result.filterValues { !it }.keys.filter { permission ->
            !activity.shouldShowRequestPermissionRationale(permission) && (explainedBefore[permission] == true || noDialog)
        }
        FirstSetup.markAsked(context, result.keys)
        FirstSetup.answered(context, blocked, result.filterValues { it }.keys)
        // Refused here, the microphone counts as asked: refused again in the car, the phone says why.
        if (result[Manifest.permission.RECORD_AUDIO] == false) AppSettings.putString(context, KEY_MIC_ASKED, "1")
        if (result.values.any { it }) {
            Prefetch.warm(context, force = true)
            CarCalls.start(context)
        }
        refresh()
    }
    fun allowDrive() {
        val missing = SetupSignals.missingDrivePermissions(context)
        if (missing.isEmpty()) {
            refresh()
        } else {
            explainedBefore = (context as? Activity)?.let { activity ->
                missing.associateWith { activity.shouldShowRequestPermissionRationale(it) }
            }.orEmpty()
            askedAt = SystemClock.uptimeMillis()
            driveLauncher.launch(missing)
        }
    }
    fun openAppSettings() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }
    // Phones without that screen: the app's own settings instead of a crash.
    fun openNotificationAccess() {
        if (!NotificationAccess.open(context)) openAppSettings()
    }
    fun openNotificationSettings() {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }.onFailure { openAppSettings() }
    }
    // Calendar and notifications, one at a time. Refused before a person could tap, Android didn't
    // ask (it stops after two refusals): its settings page instead of a button that does nothing.
    var oneAsking by remember { mutableStateOf("") }
    var oneAskedAt by remember { mutableLongStateOf(0L) }
    val oneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val noDialog = SystemClock.uptimeMillis() - oneAskedAt < NO_DIALOG_MS
        if (!granted && noDialog && (context as? Activity)?.shouldShowRequestPermissionRationale(oneAsking) == false) {
            if (oneAsking == Manifest.permission.POST_NOTIFICATIONS) openNotificationSettings() else openAppSettings()
        }
        refresh()
    }
    fun askOne(permission: String) {
        oneAsking = permission
        oneAskedAt = SystemClock.uptimeMillis()
        oneLauncher.launch(permission)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            BottomBar(
                steps = steps,
                next = next,
                entry = entry,
                busy = certBusy,
                onNext = {
                    when (next?.id) {
                        Id.CERTIFICATE -> getCertificates()
                        Id.MYCAR_ON -> turnOn()
                        Id.ANDROID_AUTO -> openAndroidAuto()
                        Id.PERMISSIONS -> allowDrive()
                        Id.MESSAGES -> openNotificationAccess()
                        else -> finish()
                    }
                },
                onFinish = { finish(passOver = SetupSteps.leftToConnect(steps).isEmpty()) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                if (entry == SetupEntry.FIRST_RUN) stringResource(R.string.setup_subtitle_first_run)
                else stringResource(R.string.setup_subtitle_return),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.setup_unofficial),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionLabel(stringResource(R.string.setup_section_connect))
            StepCard(
                stringResource(R.string.setup_cert_title),
                status(Id.CERTIFICATE),
                emphasized = next?.id == Id.CERTIFICATE,
                body = if (status(Id.CERTIFICATE) == Status.DONE) certificateSummary(context)
                else stringResource(R.string.setup_cert_body),
            ) {
                certNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                // One under the other: side by side, a narrow phone squeezed the second to nothing.
                if (status(Id.CERTIFICATE) != Status.DONE) {
                    Button(onClick = ::getCertificates, enabled = !certBusy) {
                        Text(
                            if (certBusy) stringResource(R.string.setup_cert_getting)
                            else if (certNote != null) stringResource(R.string.common_retry)
                            else stringResource(R.string.setup_cert_get),
                        )
                    }
                    TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, enabled = !certBusy) {
                        Text(stringResource(R.string.setup_cert_own_file))
                    }
                }
            }
            if (status(Id.MYCAR_ON) != Status.HIDDEN) {
                StepCard(
                    stringResource(R.string.setup_mycar_on_title),
                    status(Id.MYCAR_ON),
                    emphasized = next?.id == Id.MYCAR_ON,
                    body = stringResource(R.string.setup_mycar_on_body),
                ) {
                    Button(onClick = ::turnOn) { Text(stringResource(R.string.setup_mycar_on_button)) }
                }
            }
            if (status(Id.ANDROID_AUTO) != Status.HIDDEN) AndroidAutoStep(
                status = status(Id.ANDROID_AUTO),
                emphasized = next?.id == Id.ANDROID_AUTO,
                off = signals.androidAuto == SetupSteps.AndroidAuto.OFF,
                showKeep = showKeep,
                onShowKeep = { showKeep = !showKeep },
                onOpen = ::openAndroidAuto,
                onKeep = {
                    FirstSetup.setKeepAndroidAuto(context, true)
                    refresh()
                },
            )

            SectionLabel(stringResource(R.string.setup_section_drive))
            val permissions = status(Id.PERMISSIONS)
            StepCard(
                stringResource(R.string.setup_drive_title),
                permissions,
                emphasized = next?.id == Id.PERMISSIONS,
                body = when (permissions) {
                    Status.DONE -> stringResource(R.string.setup_drive_allowed)
                    Status.BLOCKED -> stringResource(R.string.setup_drive_blocked, signals.driveBlocked.joinToString(stringResource(R.string.common_list_separator)))
                    Status.SKIPPED -> stringResource(R.string.setup_drive_skipped)
                    else -> if (signals.driveMissing.size < SetupSignals.driveGroups().size && FirstSetup.asked(context).isNotEmpty()) {
                        stringResource(R.string.setup_drive_still_off, signals.driveMissing.joinToString(stringResource(R.string.common_list_separator)))
                    } else {
                        stringResource(R.string.setup_drive_body)
                    }
                },
            ) {
                when (permissions) {
                    Status.BLOCKED -> Button(onClick = ::openAppSettings) { Text(stringResource(R.string.common_open_settings)) }
                    Status.DONE -> Unit
                    else -> Button(onClick = ::allowDrive) { Text(stringResource(R.string.common_allow)) }
                }
            }
            val apps = status(Id.MESSAGES)
            StepCard(
                stringResource(R.string.setup_messages_title),
                apps,
                emphasized = next?.id == Id.MESSAGES,
                body = stringResource(R.string.setup_messages_body),
            ) {
                if (apps != Status.DONE) {
                    // Apps not from a store hit Android's "Restricted setting" block: the way through, step by step.
                    Text(
                        stringResource(R.string.notification_access_steps),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = ::openNotificationAccess) { Text(stringResource(R.string.setup_messages_open)) }
                    // Android 13+ blocks this for apps not from a store until "Allow restricted settings".
                    TextButton(onClick = ::openAppSettings) { Text(stringResource(R.string.common_open_settings)) }
                }
            }
            // With the drive, not folded away in More: it decides Android's question at each drive and
            // whether the car's radio stays. A choice is always made (Automatic), so it never holds up Done.
            StepCard(stringResource(R.string.setup_audio_title), Status.DONE, body = stringResource(R.string.setup_audio_body)) {
                SetupAudioChoice()
            }

            MoreSection(
                steps = steps,
                expandedAtStart = entry == SetupEntry.RETURN,
                onCalendar = { askOne(Manifest.permission.READ_CALENDAR) },
                onNotifications = { askOne(Manifest.permission.POST_NOTIFICATIONS) },
                onScreening = onRequestCallScreening,
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    pendingUri?.let { uri ->
        CertificatePasswordDialog(
            onDismiss = { pendingUri = null },
            onConfirm = { password, reportError ->
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { CertProvider.importFrom(context, uri, password) } }
                    result.onSuccess {
                        pendingUri = null
                        certNote = null
                        refresh()
                    }.onFailure {
                        reportError(Words.get(R.string.setup_cert_password_wrong))
                    }
                }
            },
        )
    }
}

private fun label(id: String) = CertCatalog.entry(id)?.label ?: id

/** What the phone holds, without unlocking it (that takes a second). */
private fun certificateSummary(context: android.content.Context): String {
    if (CertProvider.hasImported(context)) return Words.get(R.string.setup_cert_ready_own)
    val present = CertCatalog.present(context)
    return when {
        present.size >= 2 -> Words.plural(
            R.plurals.setup_cert_ready_spares, present.size - 1, label(present[0]), present.drop(1).joinToString(Words.get(R.string.common_list_separator)) { label(it) },
        )
        present.size == 1 -> Words.get(R.string.setup_cert_ready_one, label(present[0]))
        else -> Words.get(R.string.setup_cert_ready)
    }
}

@Composable
private fun AndroidAutoStep(
    status: Status,
    emphasized: Boolean,
    off: Boolean,
    showKeep: Boolean,
    onShowKeep: () -> Unit,
    onOpen: () -> Unit,
    onKeep: () -> Unit,
) {
    StepCard(
        stringResource(R.string.setup_aa_title),
        status,
        emphasized = emphasized,
        body = when {
            off -> stringResource(R.string.setup_aa_off)
            status == Status.DONE -> stringResource(R.string.setup_aa_kept)
            else -> stringResource(R.string.setup_aa_body)
        },
    ) {
        if (status != Status.DONE) {
            Button(onClick = onOpen) { Text(stringResource(R.string.setup_aa_open)) }
            TextButton(onClick = onShowKeep) { Text(stringResource(R.string.setup_aa_no_disable)) }
            if (showKeep) {
                Text(
                    stringResource(R.string.setup_aa_keep_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onKeep) { Text(stringResource(R.string.setup_aa_keep)) }
            }
        }
    }
}

@Composable
private fun MoreSection(
    steps: List<SetupSteps.Step>,
    expandedAtStart: Boolean,
    onCalendar: () -> Unit,
    onNotifications: () -> Unit,
    onScreening: () -> Unit,
) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(expandedAtStart) }
    fun status(id: Id) = steps.first { it.id == id }.status
    val left = SetupSteps.moreLeft(steps)
    Row(
        Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (left > 0) stringResource(R.string.setup_more_count, left) else stringResource(R.string.common_more),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = if (expanded) stringResource(R.string.setup_more_show_less) else stringResource(R.string.setup_more_show_more),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
    Text(
        stringResource(R.string.setup_more_later),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (!expanded) return
    StepCard(stringResource(R.string.setup_calendar_title), status(Id.CALENDAR), body = stringResource(R.string.setup_calendar_body)) {
        if (status(Id.CALENDAR) != Status.DONE) Button(onClick = onCalendar) { Text(stringResource(R.string.common_allow)) }
    }
    StepCard(stringResource(R.string.setup_notifications_title), status(Id.NOTIFICATIONS), body = stringResource(R.string.setup_notifications_body)) {
        if (status(Id.NOTIFICATIONS) != Status.DONE) Button(onClick = onNotifications) { Text(stringResource(R.string.common_allow)) }
    }
    StepCard(
        stringResource(R.string.setup_screening_title),
        status(Id.SCREENING),
        body = stringResource(R.string.setup_screening_body),
    ) {
        if (status(Id.SCREENING) != Status.DONE) Button(onClick = onScreening) { Text(stringResource(R.string.setup_screening_button)) }
    }
    VoiceStep()
    if (UsageStats.sends) {
        StepCard(stringResource(R.string.setup_usage_title), if (UsageStats.asked(context)) Status.DONE else Status.TODO, body = USAGE_STATS_INTRO.text) {
            UsageStatsChoices()
        }
    }
}

/**
 * The voice models, as the old guide offered them: myCar's assistant is the default one, and
 * without them its first answer in the car was "download a voice model first". Read from the
 * downloads as they go, so the card ticks itself when they finish.
 */
@Composable
private fun VoiceStep() {
    val context = LocalContext.current
    remember { SpeechModels.init(context) }
    val phone = VoiceLanguages.phone()
    val models = SpeechModels.recommended(phone)
    // Every model's state, so a download or a delete anywhere recounts what's ready.
    val states = SpeechModels.Model.entries.map { SpeechModels.state(it).collectAsState().value }
    val live by SpeechModels.selected.collectAsState()
    val chosen by SpeechModels.final.collectAsState()
    val systemSpeech by CarSettings.systemSpeech.collectAsState()
    val final = remember(states, chosen) { SpeechModels.finalFor(context, phone) }
    val liveReady = states[live.ordinal] == SpeechModels.State.Ready
    // English with no final model chosen listens with the live one alone.
    val finalReady = if (final == null) phone == VoiceLanguage.EN && chosen == null else states[final.ordinal] == SpeechModels.State.Ready
    // Ready as the assistant is: the phone's own recognizer, or the models it listens with (the
    // driver's own choice counts, not only the recommended pair).
    val recognizer = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val ready = (systemSpeech && recognizer) || (liveReady && finalReady)
    StepCard(
        stringResource(R.string.settings_group_voice),
        if (ready) Status.DONE else Status.TODO,
        body = stringResource(R.string.setup_guide_voice_body, models.sumOf { it.downloadMb }),
    ) {
        if (!ready && states.none { it is SpeechModels.State.Downloading }) {
            Button(onClick = {
                // Only what's missing; a final model the driver chose that knows the language stays chosen.
                if (!liveReady) SpeechModels.download(context, live)
                if (!finalReady) {
                    SpeechModels.download(context, models.last())
                    if (final == null) SpeechModels.selectFinal(context, models.last())
                }
            }) { Text(stringResource(R.string.setup_guide_voice_download)) }
        }
        VoiceDownloadStatus()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

/** One step: a tick or what's left, its words, and what to tap. The next one has a frame. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StepCard(
    title: String,
    status: Status,
    body: String,
    emphasized: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val scheme = MaterialTheme.colorScheme
    val requester = remember { BringIntoViewRequester() }
    // The step the big button does next comes into sight, so its words are read before it's done:
    // when it becomes the next one, not on opening the list, which starts at its title.
    val emphasizedAtStart = remember { emphasized }
    if (emphasized && !emphasizedAtStart) LaunchedEffect(Unit) { requester.bringIntoView() }
    Surface(
        color = scheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        border = if (emphasized) BorderStroke(2.dp, scheme.primary) else null,
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StepMark(status)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                content()
            }
        }
    }
}

@Composable
private fun StepMark(status: Status) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        Status.DONE -> Surface(color = scheme.primary, shape = CircleShape, modifier = Modifier.size(28.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.setup_status_done), tint = scheme.onPrimary, modifier = Modifier.size(18.dp))
            }
        }
        Status.BLOCKED -> Icon(Icons.Filled.Warning, contentDescription = stringResource(R.string.setup_status_blocked), tint = scheme.error, modifier = Modifier.size(28.dp))
        else -> Surface(
            color = scheme.surfaceContainerHigh,
            shape = CircleShape,
            border = BorderStroke(2.dp, if (status == Status.SKIPPED) scheme.outlineVariant else scheme.outline),
            modifier = Modifier.size(28.dp),
        ) {}
    }
}

@Composable
private fun BottomBar(
    steps: List<SetupSteps.Step>,
    next: SetupSteps.Step?,
    entry: SetupEntry,
    busy: Boolean,
    onNext: () -> Unit,
    onFinish: () -> Unit,
) {
    val leftToConnect = SetupSteps.leftToConnect(steps).size
    val (line, action) = when {
        leftToConnect > 0 -> pluralStringResource(R.plurals.setup_bar_steps_left, leftToConnect, leftToConnect) to
            when (next?.id) {
                Id.CERTIFICATE -> if (busy) stringResource(R.string.setup_cert_getting) else stringResource(R.string.setup_cert_get)
                Id.MYCAR_ON -> stringResource(R.string.setup_bar_turn_on)
                else -> stringResource(R.string.setup_aa_open)
            }
        next?.id == Id.PERMISSIONS -> stringResource(R.string.setup_bar_ready_to_connect) to stringResource(R.string.setup_bar_allow_drive)
        next?.id == Id.MESSAGES -> stringResource(R.string.setup_bar_ready_to_connect) to stringResource(R.string.setup_messages_open)
        else -> stringResource(R.string.setup_bar_ready) to stringResource(R.string.common_done)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        // Above the three-button navigation bar: drawn to the edge, its buttons were under it.
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(line, style = MaterialTheme.typography.bodyMedium)
            // At least 56 dp: larger text grows it rather than being cut.
            Button(onClick = onNext, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(action) }
            // Without the big button's step done: leave it for later, it stays on Home.
            if (next != null) {
                TextButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (leftToConnect > 0) {
                            if (entry == SetupEntry.FIRST_RUN) stringResource(R.string.setup_bar_finish_later) else stringResource(R.string.common_close)
                        } else {
                            stringResource(R.string.common_done)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CertificatePasswordDialog(onDismiss: () -> Unit, onConfirm: (String, (String) -> Unit) -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.setup_cert_password_title)) },
        text = {
            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    error = null
                },
                singleLine = true,
                label = { Text(stringResource(R.string.setup_cert_password_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                isError = error != null,
                supportingText = { Text(error ?: stringResource(R.string.setup_cert_password_hint)) },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(password) { error = it } }) { Text(stringResource(R.string.setup_cert_password_use)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** An answer quicker than this came with no dialog: nobody can tap that fast (as in PermissionActivity). */
private const val NO_DIALOG_MS = 400L
