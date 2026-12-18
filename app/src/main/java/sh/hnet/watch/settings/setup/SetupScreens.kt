package sh.hnet.watch.settings.setup

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.os.LANGUAGES
import sh.hnet.watch.settings.os.now
import sh.hnet.watch.settings.os.zoneText
import sh.hnet.watch.settings.phone.PairingScreen
import sh.hnet.watch.settings.security.PinFlowMessages
import sh.hnet.watch.settings.security.PinTask
import sh.hnet.watch.settings.security.pinFlow
import sh.hnet.watch.settings.security.rememberPinFlow
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StaticLine

/** The step's button (SPEC §4: one question per screen): "Dalej", or [label] in the tonal style (a step that can be left out). */
@Composable
private fun NextButton(onNext: () -> Unit, label: Int = R.string.button_next, tonal: Boolean = false) {
    EdgeButton(onClick = onNext, colors = if (tonal) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors()) {
        Text(stringResource(label))
    }
}

/**
 * The first step (S24): the language – its header in English until one is chosen, then in it; a choice applies at once (the activity is made again, on this step).
 * Leaving it sets the zone the language suggests (D38 A), so the time zone step shows it from its first frame.
 */
@Composable
fun SetupLanguageScreen(app: SettingsApplication, onNext: () -> Unit) {
    val current = LocalConfiguration.current.locales[0]
    var chosen by rememberSaveable { mutableStateOf(false) }
    val next = {
        suggestZone(app, current.language)
        onNext()
    }
    SettingsList(stringResource(if (chosen) R.string.title_language else R.string.title_language_setup), edgeButton = { NextButton(next) }) { spec ->
        items(LANGUAGES) { (locale, name) ->
            RadioRow(name, locale.language == current.language, {
                chosen = true
                app.platform.setLanguage(locale)
            }, spec)
        }
    }
}

/**
 * The phone (watch SPEC §3.5, owner 17–18 Dec 2026), right after the language: the pairing screen, with "Bez telefonu" for the path without one. Paired, the phone sets the time and the zone and the Wi-Fi, time zone and date steps aren't shown ([SetupActivity] follows the bridge for it).
 *
 * What it shows is the bridge's state when the step opens, kept while it stays: a phone paired already (come back to with Back, or paired just before a restart) – its name and "Dalej"; otherwise the pairing screen, through to its "Połączono z …".
 */
@Composable
fun SetupPhoneScreen(app: SettingsApplication, onNext: () -> Unit) {
    val phone by app.phone.state.collectAsStateWithLifecycle()
    var paired by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        // No bridge in the image: the path without a phone
        paired = withTimeoutOrNull(BRIDGE_WAIT_MS) { app.phone.state.first { it.available } }?.paired ?: false
    }
    when (paired) {
        true -> SettingsList(stringResource(R.string.title_phone), edgeButton = { NextButton(onNext) }) { spec ->
            phone.name?.let { name -> item { StaticLine(stringResource(R.string.phone_connected_to, name), spec) } }
        }
        false -> PairingScreen(app, onDone = onNext, onWithout = onNext)
        null -> Unit
    }
}

/** Without a phone (D38 A): the time zone – the one the language suggested, or the factory one; the row opens the regions and cities as in Settings. */
@Composable
fun SetupTimeZoneScreen(go: (Route) -> Unit, onNext: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val time = now()
    val zone = remember(time) { TimeZone.getDefault() }
    val zoneFormat = stringResource(R.string.value_zone)
    SettingsList(stringResource(R.string.title_time_zone), edgeButton = { NextButton(onNext) }) { spec ->
        item {
            NavRow(
                zoneText(zone, locale, time) { city, offset -> zoneFormat.format(city, offset) },
                spec,
                onClick = { go(Route.TimeZoneRegions) },
                icon = R.drawable.ic_schedule,
                labelLines = 2,
            )
        }
    }
}

/**
 * Without a phone (owner, 17 Dec 2026): the date and time, only without a network – nothing else can set them before the phone link exists. Automatic time stays on, so the network corrects them later.
 */
@Composable
fun SetupDateTimeScreen(go: (Route) -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val time = now()
    SettingsList(stringResource(R.string.title_date_time), edgeButton = { NextButton(onNext) }) { spec ->
        item { StaticLine(stringResource(R.string.msg_setup_no_network), spec) }
        item { NavRow(stringResource(R.string.label_date), spec, onClick = { go(Route.Date) }, value = DateFormat.getMediumDateFormat(context).format(time)) }
        item { NavRow(stringResource(R.string.label_time), spec, onClick = { go(Route.Time) }, value = DateFormat.getTimeFormat(context).format(time)) }
    }
}

/** The PIN (D37 A) – set now (twice, as in Security) or left for later. */
@Composable
fun SetupPinScreen(app: SettingsApplication, onNext: () -> Unit) {
    val lock by app.security.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { app.security.refresh() }
    val flow = rememberPinFlow(app)
    val hint = stringResource(flow.step.hint)
    SettingsList(
        stringResource(R.string.label_screen_lock),
        edgeButton = {
            if (lock.secure) NextButton(onNext) else NextButton(onNext, R.string.button_skip, tonal = true)
        },
    ) { spec ->
        item { StaticLine(stringResource(R.string.msg_setup_pin), spec) }
        item {
            NavRow(
                stringResource(if (lock.secure) R.string.value_pin_set else R.string.label_set_pin),
                spec,
                onClick = { if (!lock.secure) flow.start(PinTask.SET, onNext) },
                modifier = Modifier.pinFlow(flow, hint),
                icon = R.drawable.ic_pin,
                enabled = !flow.busy,
            )
        }
    }
    PinFlowMessages(flow)
}

/**
 * The end (S24, watch SPEC §3.5–§3.6): "Gotowe" and the watch's name for [DONE_SHOWN_MS], or until a tap; then it fades to black and hands over to the launcher, which greets on black over its face.
 */
@Composable
fun SetupDoneScreen(app: SettingsApplication, onFinish: () -> Unit) {
    val switches by app.system.switches.collectAsStateWithLifecycle()
    var leaving by remember { mutableStateOf(false) }
    val black by animateFloatAsState(if (leaving) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "black") { if (leaving) onFinish() }
    LaunchedEffect(Unit) {
        delay(DONE_SHOWN_MS)
        leaving = true
    }
    // The time at the top is the scaffold's, drawn over the screen: gone as the screen leaves, or it would stay on the black
    ScreenScaffold(timeText = if (leaving) ({}) else null) {
        Box(Modifier.fillMaxSize().clickable { leaving = true }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 24.dp)) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.title_done), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(
                    switches.deviceName.ifEmpty { Build.MODEL },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = black }.background(Color.Black))
        }
    }
}

/** The zone [language] suggests (Polish: Warsaw), in place of the factory one only: a zone chosen by hand stays. */
private fun suggestZone(app: SettingsApplication, language: String) {
    val suggested = SetupSteps.suggestedZone(language) ?: return
    if (TimeZone.getDefault().id in FACTORY_ZONES) app.platform.setManualZone(suggested)
}

/** Android's zone on new data (no `persist.sys.timezone`): GMT, which a suggested zone may replace. */
private val FACTORY_ZONES = setOf("GMT", "UTC", "Etc/UTC", "Etc/GMT")

private const val DONE_SHOWN_MS = 1500L

/** How long the phone step waits for the bridge's first answer. */
private const val BRIDGE_WAIT_MS = 2000L
