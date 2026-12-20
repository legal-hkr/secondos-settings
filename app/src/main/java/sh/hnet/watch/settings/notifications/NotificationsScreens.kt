package sh.hnet.watch.settings.notifications

import android.os.Vibrator
import android.provider.Settings
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SwipeToReveal
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimePicker
import androidx.wear.compose.material3.rememberRevealState
import java.time.LocalTime
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.apps.App
import sh.hnet.watch.settings.state.settingState
import sh.hnet.watch.settings.system.Channel
import sh.hnet.watch.settings.system.Schedule
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.AskDialog
import sh.hnet.watch.settings.ui.CheckRow
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SectionHeader
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SplitSwitchRow
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow
import sh.hnet.watch.settings.ui.swipeRow

/** Which vibration a strength screen sets (SPEC §3.4.1). */
enum class VibrationKind(val key: String, @StringRes val title: Int) {
    NOTIFICATIONS(SettingKeys.NOTIFICATION_VIBRATION, R.string.label_notification_vibration),
    TOUCH(SettingKeys.TOUCH_VIBRATION, R.string.label_touch_vibration),
}

internal val STRENGTHS = listOf(SettingKeys.INTENSITY_OFF, SettingKeys.INTENSITY_LOW, SettingKeys.INTENSITY_MEDIUM, SettingKeys.INTENSITY_HIGH)

@StringRes
private fun strengthName(intensity: Int): Int = when (intensity) {
    SettingKeys.INTENSITY_OFF -> R.string.vib_off
    SettingKeys.INTENSITY_LOW -> R.string.vib_low
    SettingKeys.INTENSITY_HIGH -> R.string.vib_high
    else -> R.string.vib_medium
}

@Composable
private fun intensityState(kind: VibrationKind): Int {
    val resolver = LocalContext.current.contentResolver
    val value by settingState(Settings.System.getUriFor(kind.key)) { Settings.System.getInt(resolver, kind.key, SettingKeys.INTENSITY_MEDIUM) }
    return value
}

/** Writes a strength; touch off also clears haptic feedback, and on sets it again (SPEC §3.4.1). */
internal fun setIntensity(app: SettingsApplication, kind: VibrationKind, intensity: Int) {
    val resolver = app.contentResolver
    Settings.System.putInt(resolver, kind.key, intensity)
    if (kind == VibrationKind.TOUCH) Settings.System.putInt(resolver, SettingKeys.TOUCH_FEEDBACK_ENABLED, if (intensity == SettingKeys.INTENSITY_OFF) 0 else 1)
}

/** Vibration and notifications (SPEC §3.4, S11): no sound settings (no speaker). */
@Composable
fun VibrationScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val amplitude = remember { app.getSystemService(Vibrator::class.java)?.hasAmplitudeControl() == true }
    val dndOn by app.zenState.on.collectAsStateWithLifecycle()
    val schedules by app.zenState.schedules.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { app.zenState.refresh() }
    val timeFormat = DateFormat.getTimeFormat(LocalContext.current)
    SettingsList(stringResource(R.string.title_vibration_notifications)) { spec ->
        VibrationKind.entries.forEach { kind ->
            item {
                val intensity = intensityState(kind)
                val icon = if (kind == VibrationKind.NOTIFICATIONS) R.drawable.ic_notifications else R.drawable.ic_touch_app
                if (amplitude) {
                    NavRow(stringResource(kind.title), spec, onClick = { go(Route.VibrationStrength(kind)) }, value = stringResource(strengthName(intensity)), icon = icon, labelLines = 2)
                } else {
                    SwitchRow(stringResource(kind.title), intensity != SettingKeys.INTENSITY_OFF, { on -> setIntensity(app, kind, if (on) SettingKeys.INTENSITY_MEDIUM else SettingKeys.INTENSITY_OFF) }, spec, icon = icon, labelLines = 2)
                }
            }
        }
        item {
            val state = stringResource(if (dndOn) R.string.state_on_n else R.string.state_off_n)
            val next = schedules.firstOrNull { it.enabled }
            val value = next?.let { stringResource(R.string.value_dnd_summary, state, it.name, timeFormat.format(minutesDate(it.start))) } ?: state
            NavRow(stringResource(R.string.label_dnd), spec, onClick = { go(Route.Dnd) }, value = value, icon = R.drawable.ic_do_not_disturb_on)
        }
        item { NavRow(stringResource(R.string.title_app_notifications), spec, onClick = { go(Route.AppNotifications) }, icon = R.drawable.ic_apps, labelLines = 2) }
    }
}

/** A vibration's strength (SPEC §3.4.1): off, low, medium, high; a choice goes back. */
@Composable
fun VibrationStrengthScreen(app: SettingsApplication, kind: VibrationKind, onDone: () -> Unit) {
    val intensity = intensityState(kind)
    SettingsList(stringResource(kind.title)) { spec ->
        items(STRENGTHS) { strength ->
            RadioRow(stringResource(strengthName(strength)), strength == intensity, {
                setIntensity(app, kind, strength)
                onDone()
            }, spec)
        }
    }
}

/** A time of day as a `Date` today, for the system's time format. */
private fun minutesDate(minutes: Int): Date = java.util.Calendar.getInstance().apply {
    set(java.util.Calendar.HOUR_OF_DAY, minutes / 60)
    set(java.util.Calendar.MINUTE, minutes % 60)
}.time

@Composable
private fun daysValue(days: Set<Int>, capital: Boolean): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (val text = daysText(days, locale)) {
        DaysText.EveryDay -> stringResource(R.string.value_every_day).let { if (capital) it else it.replaceFirstChar { c -> c.lowercase(locale) } }
        DaysText.Weekdays -> stringResource(R.string.value_weekdays).let { if (capital) it else it.replaceFirstChar { c -> c.lowercase(locale) } }
        is DaysText.Listed -> text.days.joinToString(", ") { dayName(it, locale, short = true) }
    }
}

/** "23:00, 7:00, codziennie" (SPEC §3.4.2). */
@Composable
private fun scheduleSummary(schedule: Schedule): String {
    val format = DateFormat.getTimeFormat(LocalContext.current)
    return stringResource(R.string.value_schedule_summary, format.format(minutesDate(schedule.start)), format.format(minutesDate(schedule.end)), daysValue(schedule.days, capital = false))
}

/**
 * Do not disturb (SPEC §3.4.2): the switch, the schedules (a swipe asks to delete: no Undo on the watch, owner 16 Dec 2026), a new schedule, the exceptions.
 */
@Composable
fun DndScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val on by app.zenState.on.collectAsStateWithLifecycle()
    val schedules by app.zenState.schedules.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { app.zenState.refresh() }
    val scope = rememberCoroutineScope()
    var asked by remember { mutableStateOf<Schedule?>(null) }
    val exceptions = exceptionCount(app)
    SettingsList(stringResource(R.string.label_dnd)) { spec ->
        item { SwitchRow(stringResource(R.string.label_dnd), on, app.zenState::setOn, spec) }
        items(schedules, key = { it.id }) { schedule ->
            val reveal = rememberRevealState()
            LaunchedEffect(asked) { if (asked == null) reveal.animateTo(androidx.wear.compose.material3.RevealValue.Covered) }
            SwipeToReveal(
                revealState = reveal,
                modifier = Modifier.swipeRow(this, spec),
                primaryAction = {
                    PrimaryActionButton(
                        onClick = { asked = schedule },
                        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                        text = { Text(stringResource(R.string.button_delete)) },
                    )
                },
                onSwipePrimaryAction = { asked = schedule },
            ) {
                NavRow(
                    label = schedule.name,
                    spec = spec,
                    onClick = { go(Route.DndSchedule(schedule.id)) },
                    value = if (schedule.enabled) scheduleSummary(schedule) else stringResource(R.string.state_off_m),
                    icon = R.drawable.ic_bedtime,
                    transformed = false,
                )
            }
        }
        item {
            NavRow(stringResource(R.string.button_add_schedule), spec, onClick = {
                scope.launch { app.zenState.add()?.let { go(Route.DndSchedule(it)) } }
            }, icon = R.drawable.ic_add, labelLines = 2)
        }
        item {
            val value = if (exceptions > 0) pluralStringResource(R.plurals.value_exceptions, exceptions, exceptions) else stringResource(R.string.label_alarms)
            NavRow(stringResource(R.string.title_exceptions), spec, onClick = { go(Route.DndExceptions) }, value = value, icon = R.drawable.ic_alarm)
        }
    }
    DeleteScheduleDialog(asked, onDismiss = { asked = null }) {
        app.zenState.remove(it.id)
        asked = null
    }
}

@Composable
private fun DeleteScheduleDialog(schedule: Schedule?, onDismiss: () -> Unit, onDelete: (Schedule) -> Unit) {
    AskDialog(
        visible = schedule != null,
        title = stringResource(R.string.dialog_delete_schedule_title, schedule?.name.orEmpty()),
        text = null,
        icon = R.drawable.ic_delete,
        onDismiss = onDismiss,
        onConfirm = { schedule?.let(onDelete) },
    )
}

/** The apps that come through Do not disturb (any channel bypassing it), read once per screen. */
@Composable
private fun exceptionCount(app: SettingsApplication): Int {
    val locale = LocalConfiguration.current.locales[0]
    val count by produceState(0) {
        value = withContext(Dispatchers.IO) { app.apps.launchable(locale).count { a -> app.notifications.channels(a.packageName, a.uid).any(Channel::bypassDnd) } }
    }
    return count
}

/**
 * A schedule (SPEC §3.4.2): on/off, start and end (Wear M3 `TimePicker`), the days in the language's order; "Usuń" asks (as the list's swipe: the action visible on the page too).
 */
@Composable
fun ScheduleScreen(app: SettingsApplication, id: String, go: (Route) -> Unit, onGone: () -> Unit) {
    val schedules by app.zenState.schedules.collectAsStateWithLifecycle()
    val schedule = schedules.firstOrNull { it.id == id }
    var asking by remember { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val format = DateFormat.getTimeFormat(LocalContext.current)
    if (schedule == null) {
        LaunchedEffect(Unit) { app.zenState.refresh() }
        return
    }
    SettingsList(schedule.name) { spec ->
        item { SwitchRow(stringResource(R.string.label_schedule), schedule.enabled, { app.zenState.update(schedule.copy(enabled = it)) }, spec) }
        item { NavRow(stringResource(R.string.label_start), spec, onClick = { go(Route.DndScheduleTime(id, end = false)) }, value = format.format(minutesDate(schedule.start))) }
        item { NavRow(stringResource(R.string.label_end), spec, onClick = { go(Route.DndScheduleTime(id, end = true)) }, value = format.format(minutesDate(schedule.end))) }
        item { StaticLine(stringResource(R.string.label_days) + ": " + daysValue(schedule.days, capital = false), spec) }
        items(weekDays(locale)) { day ->
            CheckRow(dayName(day, locale, short = false), day in schedule.days, { checked ->
                val days = if (checked) schedule.days + day else schedule.days - day
                // A schedule without a day never runs: the last day stays
                if (days.isNotEmpty()) app.zenState.update(schedule.copy(days = days))
            }, spec)
        }
        item {
            NavRow(stringResource(R.string.button_delete), spec, onClick = { asking = true }, icon = R.drawable.ic_delete, iconTint = MaterialTheme.colorScheme.error)
        }
    }
    DeleteScheduleDialog(schedule.takeIf { asking }, onDismiss = { asking = false }) {
        asking = false
        app.zenState.remove(it.id)
        onGone()
    }
}

/** A schedule's start or end (SPEC §3.4.2): Wear M3's `TimePicker`, in the system's 12/24-hour format. */
@Composable
fun ScheduleTimeScreen(app: SettingsApplication, id: String, end: Boolean, onDone: () -> Unit) {
    val schedule = app.zenState.schedules.collectAsStateWithLifecycle().value.firstOrNull { it.id == id } ?: return
    val minutes = if (end) schedule.end else schedule.start
    TimePicker(
        initialTime = LocalTime.of(minutes / 60, minutes % 60),
        onTimePicked = { time ->
            val picked = time.hour * 60 + time.minute
            app.zenState.update(if (end) schedule.copy(end = picked) else schedule.copy(start = picked))
            onDone()
        },
    )
}

/** An app with channels and its state, for the lists of §3.4.2 and §3.4.3. */
private data class AppChannels(val app: App, val on: Boolean, val channels: List<Channel>)

@Composable
private fun appsWithChannels(app: SettingsApplication, version: Int): List<AppChannels>? {
    val locale = LocalConfiguration.current.locales[0]
    val apps by produceState<List<AppChannels>?>(null, version) {
        value = withContext(Dispatchers.IO) {
            app.apps.launchable(locale).mapNotNull { a ->
                val channels = app.notifications.channels(a.packageName, a.uid)
                if (channels.isEmpty()) null else AppChannels(a, app.notifications.appOn(a.packageName, a.uid), channels)
            }
        }
    }
    return apps
}

/** Exceptions (SPEC §3.4.2): alarms always; the apps whose notifications come through, by their channels. */
@Composable
fun ExceptionsScreen(app: SettingsApplication) {
    var version by remember { mutableIntStateOf(0) }
    val apps = appsWithChannels(app, version)
    val scope = rememberCoroutineScope()
    SettingsList(stringResource(R.string.title_exceptions)) { spec ->
        item { CheckRow(stringResource(R.string.label_alarms), true, {}, spec, value = stringResource(R.string.value_always), enabled = false, symbol = R.drawable.ic_alarm) }
        items(apps.orEmpty(), key = { it.app.packageName }) { entry ->
            CheckRow(
                entry.app.label,
                entry.channels.any(Channel::bypassDnd),
                { checked ->
                    scope.launch {
                        withContext(Dispatchers.IO) { app.notifications.setBypassDnd(entry.app.packageName, entry.app.uid, checked) }
                        version++
                    }
                },
                spec,
                appIcon = { app.apps.icon(entry.app.packageName) },
                iconKey = entry.app.packageName,
            )
        }
    }
}

/** Notifications by app (SPEC §3.4.3, S12): one channel – a switch with the icon; more – the switch and a page. */
@Composable
fun AppNotificationsScreen(app: SettingsApplication, go: (Route) -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val apps = appsWithChannels(app, version)
    val scope = rememberCoroutineScope()
    fun setOn(entry: AppChannels, on: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { app.notifications.setAppOn(entry.app.packageName, entry.app.uid, on) }
            version++
        }
    }
    SettingsList(stringResource(R.string.title_app_notifications)) { spec ->
        if (apps?.isEmpty() == true) item { StaticLine(stringResource(R.string.msg_no_apps), spec) }
        items(apps.orEmpty(), key = { it.app.packageName }) { entry ->
            if (entry.channels.size == 1) {
                SwitchRow(entry.app.label, entry.on, { setOn(entry, it) }, spec, labelLines = 2, iconContent = { AppIcon(entry.app.packageName) { app.apps.icon(entry.app.packageName) } })
            } else {
                SplitSwitchRow(entry.app.label, entry.on, { setOn(entry, it) }, onOpen = { go(Route.AppNotification(entry.app.packageName)) }, spec)
            }
        }
    }
}

/** An app's notifications (SPEC §3.4.3): the app on or off, then each channel while it is on. */
@Composable
fun AppNotificationScreen(app: SettingsApplication, packageName: String) {
    var version by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val entry by produceState<AppChannels?>(null, version) {
        value = withContext(Dispatchers.IO) {
            app.apps.find(packageName)?.let { a -> AppChannels(a, app.notifications.appOn(a.packageName, a.uid), app.notifications.channels(a.packageName, a.uid)) }
        }
    }
    val current = entry ?: return
    fun change(block: () -> Unit) {
        scope.launch {
            withContext(Dispatchers.IO) { block() }
            version++
        }
    }
    SettingsList(current.app.label) { spec ->
        item { SwitchRow(stringResource(R.string.label_notifications), current.on, { on -> change { app.notifications.setAppOn(packageName, current.app.uid, on) } }, spec) }
        if (current.on) {
            item { SectionHeader(stringResource(R.string.label_categories), spec) }
            items(current.channels, key = { it.id }) { channel ->
                SwitchRow(channel.name, channel.on, { on -> change { app.notifications.setChannelOn(packageName, current.app.uid, channel.id, on) } }, spec, labelLines = 2)
            }
        }
    }
}

