package io.github.sirionero.mycar.car

import androidx.car.app.model.CarIcon
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.sirionero.mycar.R
import io.github.sirionero.mycar.call.CallUiState
import io.github.sirionero.mycar.call.CarCalls
import io.github.sirionero.mycar.car.design.AppIcon
import io.github.sirionero.mycar.car.design.AppIconShape
import io.github.sirionero.mycar.car.design.GlassTile
import io.github.sirionero.mycar.car.design.MyCarMotion
import io.github.sirionero.mycar.car.design.MyCarPalette
import io.github.sirionero.mycar.car.design.MyCarRadius
import io.github.sirionero.mycar.car.design.MyCarSize
import io.github.sirionero.mycar.car.design.MyCarSpace
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import io.github.sirionero.mycar.car.design.wallpaperBackground
import io.github.sirionero.mycar.car.design.rememberWallpaper
import io.github.sirionero.mycar.host.CarAppConnection
import io.github.sirionero.mycar.host.display
import io.github.sirionero.mycar.host.text
import io.github.sirionero.mycar.media.CarMedia
import io.github.sirionero.mycar.media.MediaArt
import io.github.sirionero.mycar.notify.CarNotifications
import java.text.DateFormat
import java.util.Date

/**
 * The dock: a fixed column down the left edge, beside every screen. The clock sits on top - tap it
 * for the dashboard, with the calendar, the weather and the notifications - then the apps that
 * matter right now, and at the bottom the Jolly key, the voice assistant and the app grid button.
 *
 * The middle shows, most useful first: the next turn while the map is out of sight, the map, the
 * song playing, the pinned apps and whatever else is open. What doesn't fit on a short screen
 * waits on the app grid. The assistant isn't one of them: it stays put just above the grid button,
 * however many apps there are, so it never moves or drops out; the Jolly key (see [Jolly]) the same
 * just above it, unless the dock is too short to keep the map too. Every slot is a
 * [MyCarSize.TouchTarget] square.
 */
@Composable
internal fun CarDock(navigator: CarNavigator, modifier: Modifier = Modifier) {
    val entries = rememberAllEntries()
    val running = rememberRunningApps()
    val pinnedIds by CarSettings.pinnedApps.collectAsState()
    // pinShown reads the music services' "hide the phone's app" ticks: read here, so a tick on the
    // phone moves a pin at once.
    io.github.sirionero.mycar.webmusic.WebMusic.hideApp.collectAsState().value
    val frame by CarEnvironment.frame.collectAsState()
    // A call's card covers the map while it rings, and its pill (CallPill) can sit over the next turn's
    // arrow and distance for the whole call once answered: the next turn is here meanwhile.
    val onCall = CarCalls.state.collectAsState().value !is CallUiState.None
    // Read only when it shows: during a route the map app sends its screen about once a second, and
    // reading it anyway made the whole dock compose again each time, with the map in view.
    val turn = if (onCall || navigator.current != CarScreen.Home || !navigator.onMapPage) rememberNextTurn() else null
    val media = CarServices.media
    val mediaPhase by media.phase.collectAsState()
    val now by media.now.collectAsState()
    val mediaShown = mediaPhase == CarMedia.Phase.READY && now.isActive
    // The phone's own player (Spotify over Bluetooth...) when the car's music isn't on: its song in the
    // same place, so the driver can bring its column back after closing it (see PhoneMediaMirror).
    val phoneNow by io.github.sirionero.mycar.media.PhoneMediaMirror.current.collectAsState()
    val phoneShown = !mediaShown && phoneNow != null
    val jollyOn by JollySetting.shown.collectAsState()

    // A pinned app that's also open keeps its pinned place, marked with a dot. The map has its own
    // slot, and the media app's is the song playing, so neither shows twice. A pin saved as the
    // Plancia or Xonos app shows as the one inside myCar, and back (see pinShown).
    val pinned = pinnedIds.mapNotNull { id -> entries.find { it.componentId == pinShown(id, entries) } }
        .distinctBy { it.componentId }
        .filter { running[it.componentId] != RunningSlot.NAV }
    val pinnedShown = pinned.mapNotNullTo(HashSet()) { it.componentId }
    val open = running.keys
        .filter { it !in pinnedIds && it !in pinnedShown && running[it] != RunningSlot.NAV && running[it] != RunningSlot.MEDIA }
        .mapNotNull { id -> entries.find { it.componentId == id } }

    // Over a wallpaper the dock is glass: the wallpaper behind it, darkened, and a hairline of
    // light down its edge. Without one, it's a plain dark column.
    val wallpaper = rememberWallpaper()
    Column(
        modifier
            .fillMaxHeight()
            .width(MyCarSize.DockWidth)
            .then(
                if (wallpaper == null) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)
                else Modifier.wallpaperBackground(wallpaper, dim = DOCK_GLASS_DIM).drawBehind {
                    drawLine(Color.White.copy(alpha = 0.10f), Offset(size.width - 0.5f, 0f), Offset(size.width - 0.5f, size.height))
                },
            )
            .padding(vertical = MyCarSpace.M),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DockClock(navigator)
        Spacer(Modifier.height(MyCarSpace.S))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            val slots = buildList {
                // An off-screen route instruction remains the highest-priority dock slot.
                turn?.let { t -> add(DockSlot("turn") { DockTurn(t) { navigator.home() } }) }
                add(DockSlot("map") { DockMap(navigator, entries, running) })
                // Cinema is a built-in screen, not an external RunningSlot. After switching
                // to Maps its icon used to vanish altogether, leaving no direct return.
                // Put it ahead of media/pinned apps: on an 800x480 map view the two
                // available middle slots are enough for Map and return-to-Cinema.
                if (navigator.cinemaOpened && navigator.current != CarScreen.App("cinema")) {
                    add(DockSlot("cinema_resume") { DockCinema(navigator) })
                }
                if (mediaShown) add(DockSlot("media") { DockNowPlaying(navigator) })
                else phoneNow?.let { phone -> add(DockSlot("phone_media") { DockPhoneMedia(navigator, phone) }) }
                (pinned + open).forEach { entry ->
                    entry.componentId?.let { id -> add(DockSlot(id) { DockApp(entry, running, navigator, frame) }) }
                }
            }
            // The Jolly key at the foot of this room, just above the microphone, with the gap the slots
            // had above the microphone: one slot fewer for the apps. Not where that would leave no slot
            // at all (800x480 at Extra large): the map keeps its place. Hidden, the room is as it was.
            val jolly = jollyOn && maxHeight - JollyRoom >= MyCarSize.TouchTarget
            val room = maxHeight - (if (jolly) JollyRoom else MyCarSpace.S - DockGap)
            val fit = ((room + DockGap) / (MyCarSize.TouchTarget + DockGap)).toInt().coerceAtLeast(0)
            val songShown = (mediaShown || phoneShown) && slots.take(fit).any { it.key == "media" || it.key == "phone_media" }
            SideEffect { navigator.dockShowsSong = songShown }
            Column(
                verticalArrangement = Arrangement.spacedBy(DockGap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                slots.take(fit).forEach { slot -> key(slot.key) { slot.content() } }
            }
            if (jolly) {
                Box(Modifier.align(Alignment.BottomCenter)) { DockJolly(navigator, entries, running, frame) }
            }
        }
        Spacer(Modifier.height(DockGap))
        DockAssistant()
        Spacer(Modifier.height(DockGap))
        // The dock's foot: the app grid, and from the grid back to the map beside the music.
        val onGrid = navigator.current == CarScreen.Apps
        DockItem(
            selected = false,
            onClick = { if (onGrid) navigator.homeWithPlayer() else navigator.apps() },
            description = stringResource(if (onGrid) R.string.car_dock_map_and_music else R.string.car_dock_all_apps),
        ) {
            Icon(
                painterResource(if (onGrid) R.drawable.sym_space_dashboard else R.drawable.sym_grid_view),
                contentDescription = null,
                modifier = Modifier.size(DockGlyph),
            )
        }
    }
}

/**
 * The app a pin shows as: one saved with the Plancia or Xonos app is the one inside myCar once
 * that's set up, and the app again while it stands in for it (see InsideOrApp); one saved with a
 * music service's app is its web player while that takes the app's place (see [withWebMusicInside]).
 * Read as saved, the pin vanished from the dock and still took one of its places.
 */
internal fun pinShown(id: String, entries: List<Entry>): String =
    withWebMusicInside(withXonosInside(withPlanciaInside(id, entries), entries), entries) ?: id

/** One slot in the dock's middle, keyed so a slot keeps its state as others come and go above it. */
private class DockSlot(val key: String, val content: @Composable () -> Unit)

private val DockGap = 6.dp
private val DockGlyph = 30.dp

/** The Jolly key and the gap above it, at the foot of the dock's middle. */
private val JollyRoom = MyCarSize.TouchTarget + MyCarSpace.S

/**
 * One dock slot, a [MyCarSize.TouchTarget] square (wider for the clock): lit while its screen is
 * up, with a dot on its left while its app runs, and shrinking a touch under the finger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockItem(
    selected: Boolean,
    onClick: () -> Unit,
    description: String?,
    running: Boolean = false,
    width: Dp = MyCarSize.TouchTarget,
    container: Color = Color.Unspecified,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) MyCarMotion.PressedScale else 1f,
        tween(MyCarMotion.PressMs, easing = MyCarMotion.Decelerate),
        label = "dockPress",
    )
    val scheme = MaterialTheme.colorScheme
    val background = when {
        container != Color.Unspecified -> container
        selected -> scheme.surfaceContainerHighest
        else -> Color.Transparent
    }
    Box(
        Modifier
            .size(width = width, height = MyCarSize.TouchTarget)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(MyCarRadius.Card))
            .background(background)
            .combinedClickable(
                interactionSource = source,
                indication = LocalIndication.current,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { description?.let { contentDescription = it } },
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (running) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 2.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(scheme.onSurface),
            )
        }
    }
}

/**
 * The time, with the phone's battery and the temperature under it. Also the way to the dashboard,
 * so a dot marks unread notifications.
 */
@Composable
private fun DockClock(navigator: CarNavigator) {
    val now by rememberNow()
    val battery by CarEnvironment.battery.collectAsState()
    val weather by Weather.state.collectAsState()
    val temp = (weather as? WeatherState.Ready)?.data?.temp
    val unread by CarNotifications.unread.collectAsState()
    val scheme = MaterialTheme.colorScheme
    DockItem(
        selected = navigator.current == CarScreen.Dashboard || navigator.current is CarScreen.Notifications,
        onClick = { navigator.dashboard() },
        description = stringResource(R.string.car_dock_dashboard),
        width = MyCarSize.DockWidth - MyCarSpace.S,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (battery.percent >= 0) {
                    Text(stringResource(R.string.car_dock_battery, battery.percent), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    if (battery.charging) ChargingGlyph(Modifier.size(11.dp))
                }
                temp?.let {
                    Text(
                        (if (battery.percent >= 0) " · " else "") + "$it°",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        if (unread > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
            )
        }
    }
}

/**
 * The map: the running map app's own icon, or a navigation arrow while none runs. Long press
 * offers to close the map app.
 */
@Composable
private fun DockMap(navigator: CarNavigator, entries: List<Entry>, running: Map<String, RunningSlot>) {
    val navId = running.entries.firstOrNull { it.value == RunningSlot.NAV }?.key
    val navEntry = navId?.let { id -> entries.find { it.componentId == id } }
    DockItem(
        selected = navigator.current == CarScreen.Home && navigator.onMapPage,
        onClick = { navigator.home() },
        description = navEntry?.shownLabel ?: stringResource(R.string.car_dock_map),
        running = navEntry != null,
        onLongClick = navId?.let { id -> { navigator.showAppMenu(id) } },
    ) {
        val navIcon = navEntry?.icon
        if (navIcon != null) {
            AppIcon(navIcon, null, MyCarSize.DockIcon)
        } else {
            GlassTile(MyCarPalette.Accent, R.drawable.sym_navigation, MyCarSize.DockIcon, glyphSize = DockGlyph)
        }
    }
}

/**
 * A persistent return-to-Cinema shortcut once Cinema has been opened in this connection.
 * Going to Maps must not strand a retained GeckoView/WebView session with no dock button.
 */
@Composable
private fun DockCinema(navigator: CarNavigator) {
    DockItem(
        selected = navigator.current == CarScreen.App("cinema"),
        onClick = { navigator.open("cinema") },
        description = "Cinema",
        running = true,
    ) {
        GlassTile(
            MyCarPalette.Warning,
            R.drawable.sym_movie,
            MyCarSize.DockIcon,
            glyphSize = DockGlyph,
        )
    }
}

/**
 * The song playing: its cover (or its app's icon), with a small badge saying whether it plays.
 * Tap to put the player beside the map, or take it away again; long press for the full player.
 */
@Composable
private fun DockNowPlaying(navigator: CarNavigator) {
    val now by CarServices.media.now.collectAsState()
    val mediaApp by CarServices.mediaApp.collectAsState()
    val context = LocalContext.current
    val art by produceState(now.art, now.art, now.artUri) { value = now.art ?: MediaArt.load(context, now.artUri) }
    val appIcon = remember(mediaApp) { mediaApp?.let { findEntry(it.component.flattenToString())?.icon } }
    // With an app chosen to sit beside the map instead, the player isn't there to show or hide:
    // the song opens the full player. Plancia inside myCar is one of them, though not a template:
    // the song used to hide it and leave the map alone.
    val sideApp = rememberSidePaneApp()
    val appBesideMap = sideApp?.template != null || sideApp?.builtIn == BuiltInApps.Plancia
    val nowPlaying = stringResource(R.string.car_dock_now_playing)
    DockItem(
        selected = navigator.current == CarScreen.Media ||
            (!appBesideMap && navigator.current == CarScreen.Home && navigator.onMapPage && navigator.sidePanel == SidePanel.CONTROLS),
        onClick = { if (appBesideMap) navigator.media() else navigator.togglePlayerDock() },
        description = listOf(now.title, now.artist).filter { it.isNotBlank() }.joinToString(" - ").ifEmpty { nowPlaying },
        onLongClick = { navigator.media() },
    ) {
        Box(Modifier.size(MyCarSize.DockIcon)) {
            val cover = art
            if (cover != null) {
                Image(
                    cover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(MyCarSize.DockIcon).clip(AppIconShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                AppIcon(appIcon, null, MyCarSize.DockIcon)
            }
            // How it is, not a button: bars while it plays, faded in pause. A pause glyph here read
            // as the pause button, and a tap only showed or hid the player.
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(if (now.playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    MediaIcons.Equalizer,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (now.playing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The phone's own player's song (see PhoneMediaMirror): its cover or its app's icon, the same badge.
 * Tap to show or hide its column beside the map.
 */
@Composable
private fun DockPhoneMedia(navigator: CarNavigator, phone: io.github.sirionero.mycar.media.PhoneNow) {
    val context = LocalContext.current
    val appIcon = remember(phone.packageName) {
        runCatching {
            io.github.sirionero.mycar.car.design.squareAppIcon(context.packageManager.getApplicationIcon(phone.packageName), PHONE_ICON_PX).asImageBitmap()
        }.getOrNull()
    }
    val nowPlaying = stringResource(R.string.car_dock_now_playing)
    DockItem(
        selected = navigator.current == CarScreen.Home && navigator.onMapPage && navigator.sidePanel == SidePanel.CONTROLS,
        onClick = { navigator.togglePlayerDock() },
        description = listOf(phone.title, phone.artist).filter { it.isNotBlank() }.joinToString(" - ").ifEmpty { nowPlaying },
        onLongClick = { navigator.togglePlayerDock() },
    ) {
        Box(Modifier.size(MyCarSize.DockIcon)) {
            val cover = phone.art
            if (cover != null) {
                Image(
                    cover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(MyCarSize.DockIcon).clip(AppIconShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                AppIcon(appIcon, null, MyCarSize.DockIcon)
            }
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(if (phone.playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    MediaIcons.Equalizer,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (phone.playing) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val PHONE_ICON_PX = 128

/** A pinned or open app. Tapping brings it back without reconnecting if it's open; long press opens its menu. */
@Composable
private fun DockApp(entry: Entry, running: Map<String, RunningSlot>, navigator: CarNavigator, frame: CarEnvironment.Frame) {
    val id = entry.componentId ?: return
    val slot = running[id]
    DockItem(
        selected = slot != null && slot.isShowing(navigator.current),
        onClick = { openApp(entry, slot, navigator, frame) },
        description = entry.shownLabel,
        running = slot != null,
        onLongClick = { navigator.showAppMenu(id) },
    ) {
        AppIcon(entry.icon, entry.builtIn?.id, MyCarSize.DockIcon)
    }
}

/** The voice assistant, lit while it listens or speaks. */
@Composable
private fun DockAssistant() {
    val state by CarAssistant.state.collectAsState()
    val active = state.phase != CarAssistant.Phase.IDLE
    DockItem(selected = active, onClick = { CarAssistant.start() }, description = stringResource(R.string.car_dock_assistant)) {
        Icon(painterResource(R.drawable.sym_mic), contentDescription = null, modifier = Modifier.size(DockGlyph))
    }
}

/**
 * The Jolly key: the one command the driver picked for it (see [Jolly]), a tap away; held, the chooser,
 * which a tap opens too while nothing is picked, and closes while it's up. Lit while the chooser is up,
 * while a lock waits for its second tap, and while a Home Assistant command runs.
 */
@Composable
private fun DockJolly(navigator: CarNavigator, entries: List<Entry>, running: Map<String, RunningSlot>, frame: CarEnvironment.Frame) {
    val action by JollySetting.action.collectAsState()
    val lit by Jolly.lit.collectAsState()
    val context = LocalContext.current
    val name = stringResource(R.string.jolly_name)
    DockItem(
        selected = lit || navigator.current == CarScreen.Jolly,
        // With the chooser up, the lit key closes it: run, it would do what it did before the choice.
        onClick = { if (navigator.current == CarScreen.Jolly) navigator.close() else Jolly.tap(context, navigator, entries, running, frame) },
        description = action?.let { stringResource(R.string.jolly_does, name, Jolly.title(context, it)) } ?: name,
        onLongClick = {
            Jolly.disarm()
            navigator.jolly()
        },
    ) {
        GlassTile(MyCarPalette.Violet, R.drawable.sym_auto_awesome, MyCarSize.DockIcon, glyphSize = DockGlyph)
    }
}

/** The next turn while the map is out of sight: the arrow and how far. Tapping goes back to the map. */
@Composable
private fun DockTurn(turn: NextTurn, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val nextTurn = stringResource(R.string.car_dock_next_turn)
    DockItem(
        selected = false,
        onClick = onClick,
        description = listOf(turn.distance, turn.road).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { nextTurn },
        width = MyCarSize.DockWidth - MyCarSpace.S,
        container = scheme.primary,
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onPrimary) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CarGlyph(turn.icon, Modifier.size(28.dp))
            if (turn.distance.isNotEmpty()) {
                Text(
                    turn.distance,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
          }
        }
    }
}

/** The next manoeuvre, as the running nav app last described it. */
internal class NextTurn(val icon: CarIcon?, val distance: String, val road: String)

/**
 * Read straight off the nav app's own template: a navigation app keeps sending its routing card
 * while it's running, whether or not the map is the screen being shown.
 */
@Composable
internal fun rememberNextTurn(): NextTurn? {
    val status by CarServices.nav.status.collectAsState()
    val template by CarServices.nav.template.collectAsState()
    // Read so a change of units redraws the distance straight away, not at the next update.
    CarSettings.units.collectAsState().value
    if (status.phase != CarAppConnection.Phase.RUNNING) return null
    val routing = (template as? NavigationTemplate)?.navigationInfo as? RoutingInfo ?: return null
    if (routing.isLoading) return null
    val step = routing.currentStep ?: return null
    return NextTurn(
        icon = step.maneuver?.icon,
        distance = routing.currentDistance.display(),
        road = step.road.text().ifEmpty { step.cue.text() },
    )
}

/**
 * A filled lightning bolt, next to the battery percentage instead of the word "charging" - drawn
 * rather than an icon, as it has to sit inside a line of small text.
 */
@Composable
internal fun ChargingGlyph(modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bolt = Path().apply {
            moveTo(w * 0.58f, 0f)
            lineTo(w * 0.12f, h * 0.58f)
            lineTo(w * 0.46f, h * 0.58f)
            lineTo(w * 0.42f, h)
            lineTo(w * 0.88f, h * 0.40f)
            lineTo(w * 0.54f, h * 0.40f)
            close()
        }
        drawPath(bolt, tint)
    }
}

/** Wall-clock time, ticking on the minute: no reason to redraw (and re-encode) more often. */
@Composable
internal fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        kotlinx.coroutines.delay(60_000 - value % 60_000)
    }
}

/** How much darker the wallpaper is behind the dock's glass than on the screen beside it. */
private const val DOCK_GLASS_DIM = 0.55f
