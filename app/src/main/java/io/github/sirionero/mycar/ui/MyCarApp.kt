package io.github.sirionero.mycar.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.sirionero.mycar.AppSettings
import io.github.sirionero.mycar.BuildConfig
import io.github.sirionero.mycar.CertCatalog
import io.github.sirionero.mycar.LocalNetwork
import io.github.sirionero.mycar.MyCarLog
import io.github.sirionero.mycar.home.HomeAssistant
import io.github.sirionero.mycar.stats.UsageStats
import io.github.sirionero.mycar.xonos.Xonos
import io.github.sirionero.mycar.xonos.XonosAccount

private enum class Screen { INTRO, HOME, LOGS, SETTINGS, CAR_PREVIEW, CERT_SETUP, SETUP_GUIDE, USAGE_NOTES, HELP, WHATS_NEW, RECOMMENDED_APPS, SETUP }

/** Three screens and a back stack of depth one: no navigation library needed. */
@Composable
fun MyCarApp(onDisconnect: () -> Unit, onRequestCallScreening: () -> Unit) {
    val context = LocalContext.current
    // The first run starts on the setup list; anything left for later stays on Home (SetupLeftCard).
    val needsSetupGuide = remember { !AppSettings.hasSeenPermissionsSetup(context) }
    // Where launch goes once the intro (if any) is done.
    val afterIntro = remember {
        when {
            needsSetupGuide -> Screen.SETUP
            // Set up before usage notes existed: ask once, on the setup guide's own page.
            UsageStats.sends && !UsageStats.asked(context) -> Screen.USAGE_NOTES
            else -> Screen.HOME
        }
    }
    val introDue = remember { Intro.due(context) }
    // The debug build's CI shots open one screen straight away (car-preview.sh: --es screen settings).
    val asked = remember {
        if (!BuildConfig.DEBUG) null
        else (context as? android.app.Activity)?.intent?.getStringExtra("screen")
            ?.let { name -> Screen.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    }
    // Back after myCar restarted itself to load Cinema's Firefox engine (AppRestart): its settings again.
    val reopenCinema = remember {
        (context as? android.app.Activity)?.intent?.getStringExtra(io.github.sirionero.mycar.AppRestart.EXTRA_REOPEN) ==
            io.github.sirionero.mycar.AppRestart.REOPEN_CINEMA_SETTINGS
    }
    var screen by rememberSaveable { mutableStateOf(asked ?: if (reopenCinema) Screen.SETTINGS else if (introDue) Screen.INTRO else afterIntro) }
    // After an update too small for an intro: the flag run up, once, before anything else.
    var updateFlag by rememberSaveable { mutableStateOf(UpdateFlag.due(context, introDue)) }
    // A replay from About goes back to Settings; the launch one carries on into setup.
    var introReturn by rememberSaveable { mutableStateOf(afterIntro) }
    // Home's cards open Settings at their section rather than at the top.
    var settingsAt by rememberSaveable { mutableStateOf(if (reopenCinema) SettingsAt.CINEMA else SettingsAt.TOP) }
    // What's new and Connection help open from Home and from Settings; back returns to whichever.
    var backTo by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    // The setup list: from the first run, or back to it later; it returns where it came from.
    var setupEntry by rememberSaveable { mutableStateOf(if (needsSetupGuide) SetupEntry.FIRST_RUN else SetupEntry.RETURN) }
    var setupReturn by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME && screen != Screen.INTRO) {
        screen = when (screen) {
            Screen.RECOMMENDED_APPS, Screen.LOGS, Screen.CAR_PREVIEW -> Screen.SETTINGS
            Screen.HELP, Screen.WHATS_NEW -> backTo
            else -> Screen.HOME
        }
    }
    // The intro replayed from Settings goes back there from its first page (the intro's own handler
    // takes the later pages); otherwise Back left myCar.
    BackHandler(enabled = screen == Screen.INTRO && introReturn == Screen.SETTINGS) { screen = Screen.SETTINGS }

    // Home and the intro stay upright (the intro is drawn to the width of a phone held upright,
    // and it often shows on the first start after an update, opened by the car with the phone
    // in its holder); every other screen turns with the phone.
    LaunchedEffect(screen) {
        (context as? Activity)?.requestedOrientation = if (screen == Screen.HOME || screen == Screen.INTRO) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Reads the certificate once in the background, so Settings has it ready when opened.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { CertSummary.read(context) } }
    }
    // CarService lasts a few months: the new one is fetched before the one on the phone runs out.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { CertCatalog.refreshIfDue(context) } }
    }

    // Android 17 keeps myCar off the home network until it's allowed (see LocalNetwork), and
    // Plancia's and Xonos's servers are usually there, whatever their addresses look like: asked
    // once a run, on Home, when either is set up. With Bluetooth allowed, Android allows it
    // without a word.
    val localNetworkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        MyCarLog.i("local network: ${if (granted) "allowed" else "refused"}")
    }
    val plancia by HomeAssistant.config.collectAsState()
    val xonos by Xonos.setUp.collectAsState()
    LaunchedEffect(Unit) { XonosAccount.adoptIfUnset(context) }
    LaunchedEffect(plancia, xonos, screen) {
        if (screen != Screen.HOME || LocalNetwork.askedAtStart || LocalNetwork.allowed(context)) return@LaunchedEffect
        val urls = plancia.urls + if (xonos) Xonos.settings.load().urls else emptyList()
        // A car that connects by itself needs it as much: its Wi-Fi is a local network, and the
        // automatic start asks nothing on the way - set up before Android 17, every TCP try to
        // the car timed out.
        val carsByThemselves = io.github.sirionero.mycar.wireless.WirelessAuto.isOn(context) &&
            io.github.sirionero.mycar.wireless.WirelessAuto.allowedCars(context).isNotEmpty()
        if (LocalNetwork.mayBlock(context, urls) || (!LocalNetwork.allowed(context) && carsByThemselves)) {
            LocalNetwork.askedAtStart = true
            localNetworkPermission.launch(LocalNetwork.PERMISSION)
        }
    }

    if (updateFlag) {
        UpdateSplash(onDone = { updateFlag = false })
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            // The band under the status bar in the theme's colour, not the window's.
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .consumeWindowInsets(WindowInsets.statusBars),
    ) {
        if (BuildConfig.DEBUG && screen != Screen.CAR_PREVIEW && screen != Screen.INTRO) DebugBuildBanner()

        Column(Modifier.weight(1f)) {
            when (screen) {
                Screen.INTRO -> IntroScreen(onDone = { screen = introReturn })
                Screen.HOME -> HomeScreen(
                    onOpenSettings = { settingsAt = SettingsAt.TOP; screen = Screen.SETTINGS },
                    onOpenWhatsNew = { backTo = Screen.HOME; screen = Screen.WHATS_NEW },
                    onOpenHelp = { backTo = Screen.HOME; screen = Screen.HELP },
                    onOpenUsageNotes = { settingsAt = SettingsAt.USAGE_NOTES; screen = Screen.SETTINGS },
                    onOpenCertificate = { settingsAt = SettingsAt.CERTIFICATE; screen = Screen.SETTINGS },
                    onOpenSetup = {
                        setupEntry = SetupEntry.RETURN
                        setupReturn = Screen.HOME
                        screen = Screen.SETUP
                    },
                    onDisconnect = onDisconnect,
                )
                Screen.WHATS_NEW -> WhatsNewScreen(onBack = { screen = backTo })
                Screen.LOGS -> LogsScreen(onBack = { screen = Screen.SETTINGS })
                Screen.SETTINGS -> SettingsScreen(
                    onBack = { screen = Screen.HOME },
                    onOpenRecommendedApps = { settingsAt = SettingsAt.HELP; screen = Screen.RECOMMENDED_APPS },
                    onOpenWhatsNew = { settingsAt = SettingsAt.ABOUT; backTo = Screen.SETTINGS; screen = Screen.WHATS_NEW },
                    onOpenHelp = { settingsAt = SettingsAt.HELP; backTo = Screen.SETTINGS; screen = Screen.HELP },
                    onOpenCarPreview = { settingsAt = SettingsAt.TOP; screen = Screen.CAR_PREVIEW },
                    onOpenLogs = { settingsAt = SettingsAt.HELP; screen = Screen.LOGS },
                    onReplayTutorial = {
                        settingsAt = SettingsAt.ABOUT
                        setupEntry = SetupEntry.RETURN
                        setupReturn = Screen.SETTINGS
                        screen = Screen.SETUP
                    },
                    onReplayIntro = { Intro.replay(context); introReturn = Screen.SETTINGS; screen = Screen.INTRO },
                    at = settingsAt,
                )
                Screen.RECOMMENDED_APPS -> RecommendedAppsScreen(onBack = { screen = Screen.SETTINGS })
                Screen.CAR_PREVIEW -> CarPreviewScreen(onBack = { screen = Screen.SETTINGS })
                Screen.HELP -> HelpScreen(
                    onBack = { screen = backTo },
                    onRequestCallScreening = onRequestCallScreening,
                    onOpenSetup = {
                        setupEntry = SetupEntry.RETURN
                        setupReturn = Screen.HELP
                        screen = Screen.SETUP
                    },
                )
                Screen.CERT_SETUP -> CertSetupScreen(
                    onDone = {
                        screen = if (AppSettings.hasSeenPermissionsSetup(context)) Screen.HOME else Screen.SETUP_GUIDE
                    },
                )
                Screen.SETUP_GUIDE -> SetupGuideScreen(
                    onRequestCallScreening = onRequestCallScreening,
                    onDone = { screen = Screen.HOME },
                )
                Screen.SETUP -> SetupScreen(
                    entry = setupEntry,
                    onDone = { screen = setupReturn },
                    onRequestCallScreening = onRequestCallScreening,
                )
                Screen.USAGE_NOTES -> SetupGuideScreen(
                    onRequestCallScreening = onRequestCallScreening,
                    onDone = { screen = Screen.HOME },
                    onlyUsageNotes = true,
                )
            }
        }
        // A car keyboard is open: offer the phone's own, for a passenger.
        if (screen != Screen.CAR_PREVIEW) PhoneTypingBar()
    }
}

/**
 * Debug builds only ([BuildConfig.DEBUG]); a release build never composes this. Sits above every
 * phone screen, below the status bar - not the car screen, which is a separate render target
 * ([io.github.sirionero.mycar.car.CarUi] carries its own corner badge) - so a debug install is
 * never mistaken for a release one.
 */
@Composable
private fun DebugBuildBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth().height(28.dp),
        color = Color(0xFFF5C518),
        contentColor = Color.Black,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "DEBUG BUILD",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
