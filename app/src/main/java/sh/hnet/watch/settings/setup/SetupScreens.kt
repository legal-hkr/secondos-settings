package sh.hnet.watch.settings.setup

import android.app.AlarmManager
import android.os.Build
import android.text.format.DateFormat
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
import androidx.wear.compose.material3.Text
import java.util.TimeZone
import kotlinx.coroutines.delay
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.os.LANGUAGES
import sh.hnet.watch.settings.os.now
import sh.hnet.watch.settings.os.zoneText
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
 * Step 1 (S24): the language – its header in English until one is chosen, then in it; a choice applies at once (the activity is made again, on this step).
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

/** Step 3 (D38 A): the time zone – the one the language suggested, or the factory one; the row opens the regions and cities as in Settings. */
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
 * Step 3a (owner, 17 Dec 2026): the date and time, only without a network – nothing else can set them before the phone link exists. Automatic time stays on, so the network corrects them later.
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

/** Step 4 (D37 A): the PIN – set now (twice, as in Security) or left for later. */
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

/** The end (S24): "Gotowe" and the watch's name; then the face, by itself or at a tap. */
@Composable
fun SetupDoneScreen(app: SettingsApplication, onFinish: () -> Unit) {
    val switches by app.system.switches.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        delay(DONE_SHOWN_MS)
        onFinish()
    }
    Box(Modifier.fillMaxSize().clickable(onClick = onFinish), contentAlignment = Alignment.Center) {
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
    }
}

/** The zone [language] suggests (Polish: Warsaw), in place of the factory one only: a zone chosen by hand stays. */
private fun suggestZone(app: SettingsApplication, language: String) {
    val suggested = SetupSteps.suggestedZone(language) ?: return
    if (TimeZone.getDefault().id in FACTORY_ZONES) app.getSystemService(AlarmManager::class.java).setTimeZone(suggested)
}

/** Android's zone on new data (no `persist.sys.timezone`): GMT, which a suggested zone may replace. */
private val FACTORY_ZONES = setOf("GMT", "UTC", "Etc/UTC", "Etc/GMT")

private const val DONE_SHOWN_MS = 2500L
