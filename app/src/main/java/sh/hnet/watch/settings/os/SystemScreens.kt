package sh.hnet.watch.settings.os

import sh.hnet.watch.settings.phone.LinkContract
import android.content.ActivityNotFoundException
import android.content.Intent
import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone.SystemTimeZoneType
import android.icu.util.ULocale
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.wear.compose.material3.DatePicker
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.lazy.transformedHeight
import java.text.Collator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.LAUNCHER_PACKAGE
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.security.PinFlowMessages
import sh.hnet.watch.settings.security.PinTask
import sh.hnet.watch.settings.security.pinFlow
import sh.hnet.watch.settings.security.rememberPinFlow
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.state.settingState
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SwitchRow

/** The languages SecondOS has (SPEC §3.8), each named in itself. */
internal val LANGUAGES = listOf(Locale.forLanguageTag("en-US") to "English", Locale.forLanguageTag("pl-PL") to "Polski")

/** The launcher's power menu (SPEC §9, change #7): exported under a signature permission Settings holds. */
private const val POWER_MENU_ACTION = "sh.hnet.watch.launcher.action.POWER_MENU"

@Composable
private fun languageName(locale: Locale): String = LANGUAGES.firstOrNull { it.first.language == locale.language }?.second ?: locale.getDisplayName(locale)

/**
 * System (SPEC §3.8, S14): language, date and time, power, the update, factory reset. "Klawiatura" is only in the main list (owner's Q1).
 */
@Composable
fun SystemScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val auto by autoTime()
    val version = remember { app.platform.property("ro.secondos.version") }
    var cantOpen by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val lock by app.security.state.collectAsStateWithLifecycle()
    val pin = rememberPinFlow(app)
    val pinHint = stringResource(pin.step.hint)
    SettingsList(stringResource(R.string.title_system)) { spec ->
        item { NavRow(stringResource(R.string.title_language), spec, onClick = { go(Route.Language) }, value = languageName(locale), icon = R.drawable.ic_language) }
        item {
            NavRow(stringResource(R.string.title_date_time), spec, onClick = { go(Route.DateTime) }, value = stringResource(if (auto) R.string.label_automatic_n else R.string.value_manual), icon = R.drawable.ic_schedule)
        }
        item {
            NavRow(stringResource(R.string.label_power), spec, onClick = {
                try {
                    context.startActivity(Intent(POWER_MENU_ACTION).setPackage(LAUNCHER_PACKAGE))
                } catch (_: ActivityNotFoundException) {
                    cantOpen = true
                } catch (_: SecurityException) {
                    cantOpen = true
                }
            }, icon = R.drawable.ic_power_settings_new)
        }
        item {
            NavRow(stringResource(R.string.label_update), spec, onClick = { go(Route.Update) }, value = version.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.value_secondos, it) }, icon = R.drawable.ic_update, labelLines = 2)
        }
        item {
            // With a PIN, the PIN first (SPEC §3.8, §3.11): the row hosts its keyboard
            NavRow(
                stringResource(R.string.label_factory_reset),
                spec,
                onClick = { if (lock.secure) pin.start(PinTask.CONFIRM) { asking = true } else asking = true },
                modifier = Modifier.pinFlow(pin, pinHint),
                icon = R.drawable.ic_reset_settings,
                iconTint = MaterialTheme.colorScheme.error,
                labelLines = 2,
                enabled = !pin.busy,
            )
        }
    }
    FailurePopup(cantOpen, stringResource(R.string.msg_cant_open), generic = true) { cantOpen = false }
    PinFlowMessages(pin)
    AskDialog(
        visible = asking,
        title = stringResource(R.string.dialog_reset_title),
        text = stringResource(R.string.dialog_reset_text),
        icon = R.drawable.ic_reset_settings,
        onDismiss = { asking = false },
    ) {
        asking = false
        app.platform.factoryReset()
    }
}

/** Language (SPEC §3.8): applies at once; Settings stays here (its back stack survives the change). */
@Composable
fun LanguageScreen(app: SettingsApplication) {
    val current = LocalConfiguration.current.locales[0]
    SettingsList(stringResource(R.string.title_language)) { spec ->
        items(LANGUAGES) { (locale, name) ->
            RadioRow(name, locale.language == current.language, { if (locale.language != current.language) app.platform.setLanguage(locale) }, spec)
        }
    }
}

@Composable
private fun autoTime() = LocalContext.current.contentResolver.let { resolver ->
    settingState(Settings.Global.getUriFor(Settings.Global.AUTO_TIME)) { Settings.Global.getInt(resolver, Settings.Global.AUTO_TIME, 1) != 0 }
}

/** The clock while shown: a tick each minute, and at once when the time, the zone or the format changes. */
@Composable
internal fun now(): Long {
    val context = LocalContext.current.applicationContext
    val tick by remember { context.broadcasts(Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED) }.collectAsStateWithLifecycle(null)
    val format by settingState(Settings.System.getUriFor(Settings.System.TIME_12_24)) { Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24) }
    return remember(tick, format) { System.currentTimeMillis() }
}

/** "Warszawa (UTC+1)": the zone's city in the language, its current offset. */
internal fun zoneText(zone: TimeZone, locale: Locale, at: Long, format: (String, String) -> String): String = format(cityName(zone.id, locale), offsetText(zone.getOffset(at)))

private fun cityName(id: String, locale: Locale): String = TimeZoneNames.getInstance(ULocale.forLocale(locale)).getExemplarLocationName(id) ?: fallbackCity(id)

/** Date and time (SPEC §3.8): automatic from the network, or the date and time set by hand; the zone; the format. */
@Composable
fun DateTimeScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val context = LocalContext.current
    val phone by app.phone.state.collectAsStateWithLifecycle()
    // With a phone (watch SPEC §3.4): the time comes from it, and its zone while "Strefa czasowa z telefonu" is on
    val timeFromPhone = phone.paired && phone.timeFromPhone
    val zoneFromPhone = timeFromPhone && phone.zoneFromPhone
    val locale = LocalConfiguration.current.locales[0]
    val auto by autoTime()
    val time = now()
    val zone = remember(time) { TimeZone.getDefault() }
    val zoneFormat = stringResource(R.string.value_zone)
    val timeFormat by settingState(Settings.System.getUriFor(Settings.System.TIME_12_24)) { Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24) }
    SettingsList(stringResource(R.string.title_date_time)) { spec ->
        item {
            SwitchRow(
                stringResource(R.string.label_automatic_n),
                auto,
                { Settings.Global.putInt(context.contentResolver, Settings.Global.AUTO_TIME, if (it) 1 else 0) },
                spec,
                // The source only while it applies (review: "Z telefonu" showed with the switch off too)
                value = if (auto) stringResource(if (timeFromPhone) R.string.time_auto_from_phone else R.string.value_from_network) else null,
            )
        }
        if (timeFromPhone) {
            item { SwitchRow(stringResource(R.string.time_zone_from_phone), phone.zoneFromPhone, { app.phone.setFlag(LinkContract.FLAG_ZONE, it) }, spec, labelLines = 2) }
        }
        item { NavRow(stringResource(R.string.label_date), spec, onClick = { go(Route.Date) }, value = DateFormat.getMediumDateFormat(context).format(time), enabled = !auto) }
        item { NavRow(stringResource(R.string.label_time), spec, onClick = { go(Route.Time) }, value = DateFormat.getTimeFormat(context).format(time), enabled = !auto) }
        item {
            NavRow(stringResource(R.string.title_time_zone), spec, onClick = { go(Route.TimeZoneRegions) }, value = zoneText(zone, locale, time) { city, offset -> zoneFormat.format(city, offset) }, labelLines = 2, enabled = !zoneFromPhone)
        }
        item { NavRow(stringResource(R.string.title_time_format), spec, onClick = { go(Route.TimeFormat) }, value = stringResource(formatName(timeFormat)), labelLines = 2) }
    }
}

private fun formatName(value: String?) = when (value) {
    "24" -> R.string.value_24h
    "12" -> R.string.value_12h
    else -> R.string.label_automatic_n
}

/** The date (Wear M3 `DatePicker`): the time of day stays. */
@Composable
fun DateScreen(app: SettingsApplication, onDone: () -> Unit) {
    val today = remember { LocalDate.now() }
    DatePicker(initialDate = today, onDatePicked = { date ->
        val at = LocalDateTime.of(date, LocalTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        app.platform.setManualTime(at)
        onDone()
    })
}

/** The time (Wear M3 `TimePicker`, in the system's format): to the minute. */
@Composable
fun TimeScreen(app: SettingsApplication, onDone: () -> Unit) {
    val now = remember { LocalTime.now() }
    TimePicker(initialTime = now, onTimePicked = { time ->
        val at = LocalDateTime.of(LocalDate.now(), time.withSecond(0).withNano(0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        app.platform.setManualTime(at)
        onDone()
    })
}

/** The zones Android knows by place (ICU's canonical locations: no aliases), by region. */
private fun zonesOf(region: Region): List<String> = android.icu.util.TimeZone.getAvailableIDs(SystemTimeZoneType.CANONICAL_LOCATION, null, null).filter { Region.of(it) == region }

/** Time zone, first the region (SPEC §3.8: no location or SIM to take it from). */
@Composable
fun TimeZoneRegionsScreen(go: (Route) -> Unit) {
    SettingsList(stringResource(R.string.title_time_zone)) { spec ->
        items(Region.entries) { region ->
            NavRow(stringResource(region.label), spec, onClick = { go(Route.TimeZoneCities(region.prefix)) })
        }
    }
}

/** A region's cities (SPEC §3.8): A–Z in the language, the current offset under each; a choice sets the zone and goes back to Date and time. */
@Composable
fun TimeZoneCitiesScreen(app: SettingsApplication, prefix: String, onDone: () -> Unit) {
    val region = Region.entries.firstOrNull { it.prefix == prefix } ?: return
    val locale = LocalConfiguration.current.locales[0]
    val current = remember { TimeZone.getDefault().id }
    val cities by produceState<List<Pair<String, String>>?>(null, region, locale) {
        value = withContext(Dispatchers.Default) {
            val names = TimeZoneNames.getInstance(ULocale.forLocale(locale))
            val collator = Collator.getInstance(locale)
            zonesOf(region).map { it to (names.getExemplarLocationName(it) ?: fallbackCity(it)) }.sortedWith { a, b -> collator.compare(a.second, b.second) }
        }
    }
    val now = remember { System.currentTimeMillis() }
    SettingsList(stringResource(region.label)) { spec ->
        items(cities.orEmpty(), key = { it.first }) { (id, city) ->
            RadioRow(city, id == current, {
                app.platform.setManualZone(id)
                onDone()
            }, spec, value = offsetText(TimeZone.getTimeZone(id).getOffset(now)))
        }
    }
}

/** Time format (SPEC §3.8): from the language, 24-hour, 12-hour, each with an example. */
@Composable
fun TimeFormatScreen(app: SettingsApplication, onDone: () -> Unit) {
    val context = LocalContext.current
    val value by settingState(Settings.System.getUriFor(Settings.System.TIME_12_24)) { Settings.System.getString(context.contentResolver, Settings.System.TIME_12_24) }
    val choices = listOf<Pair<String?, String>>(null to stringResource(R.string.value_from_language), "24" to "13:30", "12" to "1:30 PM")
    SettingsList(stringResource(R.string.title_time_format)) { spec ->
        items(choices) { (choice, example) ->
            RadioRow(stringResource(formatName(choice)), choice == value, {
                app.platform.setTimeFormat(choice)
                onDone()
            }, spec, value = example)
        }
    }
}

/** System update (SPEC §3.8, §4): the version only, until updates come with the phone app (stage 5). */
@Composable
fun UpdateScreen(app: SettingsApplication) {
    val version = remember { app.platform.property("ro.secondos.version") }
    SettingsList(stringResource(R.string.label_update)) { spec ->
        item {
            Column(Modifier.fillMaxWidth().transformedHeight(this, spec), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(R.drawable.ic_update), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                Text(stringResource(R.string.value_secondos, version), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
        }
    }
}
