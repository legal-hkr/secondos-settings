package sh.hnet.watch.settings.battery

import android.content.Intent
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CardDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.state.settingState
import sh.hnet.watch.settings.system.LevelPoint
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.system.Usage
import sh.hnet.watch.settings.ui.AppIcon
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.RadioRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.SplitSwitchRow
import sh.hnet.watch.settings.ui.StaticLine
import sh.hnet.watch.settings.ui.SwitchRow

/** The battery's level and charging, from the sticky `ACTION_BATTERY_CHANGED` while shown. */
@Composable
fun batteryLevel(): BatteryLevel? {
    val context = LocalContext.current.applicationContext
    val level by remember { context.broadcasts(Intent.ACTION_BATTERY_CHANGED) }.collectAsStateWithLifecycle(null)
    return level?.let {
        val scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { s -> s > 0 } ?: 100
        BatteryLevel(it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale, it.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }
}

@DrawableRes
fun batteryIcon(level: BatteryLevel): Int = if (level.charging) {
    R.drawable.ic_battery_charging_full
} else {
    when (levelBars(level.percent)) {
        7 -> R.drawable.ic_battery_full
        6 -> R.drawable.ic_battery_6_bar
        5 -> R.drawable.ic_battery_5_bar
        4 -> R.drawable.ic_battery_4_bar
        3 -> R.drawable.ic_battery_3_bar
        2 -> R.drawable.ic_battery_2_bar
        1 -> R.drawable.ic_battery_1_bar
        else -> R.drawable.ic_battery_0_bar
    }
}

/** Battery saver on or off, from Android's broadcast. */
@Composable
private fun saverOn(): Boolean {
    val context = LocalContext.current.applicationContext
    val power = remember { context.getSystemService(PowerManager::class.java) }
    val on by remember { context.broadcasts(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) }.collectAsStateWithLifecycle(null)
    return on.let { power.isPowerSaveMode }
}

/** "40 min", "1 godz. 20 min". */
@Composable
private fun durationText(ms: Long): String {
    val minutes = ((ms + 59_999) / 60_000).toInt()
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        hours == 0 -> stringResource(R.string.duration_minutes, rest)
        rest == 0 -> stringResource(R.string.duration_hours, hours)
        else -> stringResource(R.string.value_duration, stringResource(R.string.duration_hours, hours), stringResource(R.string.duration_minutes, rest))
    }
}

@Composable
private fun remainingText(ms: Long): String = when (val left = remaining(ms)) {
    is Remaining.Days -> stringResource(R.string.value_left_about, pluralStringResource(R.plurals.duration_days, left.days, left.days))
    Remaining.AboutDay -> stringResource(R.string.value_left_about_day)
    is Remaining.Hours -> stringResource(R.string.value_left_about, stringResource(R.string.duration_hours, left.hours))
    Remaining.UnderHour -> stringResource(R.string.value_under_hour)
}

/** What Battery reads once per opening (SPEC §3.6): the estimate, the history for the graph up to [now]. */
private data class BatteryFacts(val remaining: Long?, val charge: Long?, val history: List<LevelPoint>, val now: Long)

/**
 * Battery (SPEC §3.6, S13; owner's D17: the system's statistics): the level, the time left or to full, the last 24 hours, battery saver, usage since the last charge.
 */
@Composable
fun BatteryScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val level = batteryLevel()
    val saver = saverOn()
    val locale = LocalConfiguration.current.locales[0]
    // Read once the battery's state is known, and again when charging starts or stops
    val charging = level?.charging
    val facts by produceState<BatteryFacts?>(null, charging) {
        if (charging == null) return@produceState
        value = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val charge = app.getSystemService(BatteryManager::class.java).computeChargeTimeRemaining().takeIf { it > 0 }
            BatteryFacts(app.battery.remaining(), charge, app.battery.history(now - GRAPH_WINDOW_MS), now)
        }
    }
    SettingsList(stringResource(R.string.title_battery)) { spec ->
        if (level != null) {
            item {
                Column(Modifier.fillMaxWidth().transformedHeight(this, spec), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(painterResource(batteryIcon(level)), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                        Text(NumberFormat.getPercentInstance(locale).format(level.percent / 100.0), style = MaterialTheme.typography.numeralMedium)
                    }
                    val line = if (level.charging) {
                        facts?.charge?.let { stringResource(R.string.value_charging_full_in, durationText(it)) } ?: stringResource(R.string.label_charging)
                    } else {
                        facts?.remaining?.let { remainingText(it) }
                    }
                    line?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
                }
            }
        }
        facts?.takeIf { it.history.isNotEmpty() && it.now - it.history.first().time >= GRAPH_MIN_MS }?.let { facts ->
            item {
                Card(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                    transformation = SurfaceTransformation(spec),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Text(stringResource(R.string.label_last_24h), style = MaterialTheme.typography.labelSmall)
                    LevelGraph(facts.history, level?.percent, facts.now, Modifier.fillMaxWidth().height(48.dp).padding(top = 6.dp))
                }
            }
        }
        item { SplitSwitchRow(stringResource(R.string.label_battery_saver), saver, app.platform::setBatterySaver, onOpen = { go(Route.BatterySaver) }, spec) }
        item { NavRow(stringResource(R.string.title_since_charge), spec, onClick = { go(Route.BatteryUsage) }, labelLines = 2) }
    }
}

/**
 * The level over the last 24 hours (SPEC §3.6, custom): one polyline, 2.5 dp `primary`, round joins, over a 1 dp `outlineVariant` baseline; time across up to [now] (its right edge, at the [current] level), 0–100% up; the line breaks where the watch was off. Drawn once, nothing animates.
 */
@Composable
private fun LevelGraph(points: List<LevelPoint>, current: Int?, now: Long, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val base = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier) {
        val start = now - GRAPH_WINDOW_MS
        val stroke = 2.5.dp.toPx()
        val top = stroke / 2
        val height = size.height - stroke
        fun at(point: LevelPoint) = Offset(((point.time - start).toFloat() / GRAPH_WINDOW_MS).coerceIn(0f, 1f) * size.width, top + height * (1 - point.level / 100f))
        drawLine(base, Offset(0f, size.height - 0.5.dp.toPx()), Offset(size.width, size.height - 0.5.dp.toPx()), strokeWidth = 1.dp.toPx())
        val path = Path()
        // Each level holds until the next change: flat, then the step down or up
        val all = points + LevelPoint(now, current ?: points.last().level)
        all.forEachIndexed { i, point ->
            val here = at(point)
            when {
                i == 0 || !point.joined -> path.moveTo(here.x, here.y)
                else -> {
                    path.lineTo(here.x, at(all[i - 1]).y)
                    path.lineTo(here.x, here.y)
                }
            }
        }
        drawPath(path, line, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Battery saver's automatic levels (SPEC §3.6): never, at 5–20%. */
internal val TRIGGER_LEVELS = listOf(0, 5, 10, 15, 20)

/** Battery saver (SPEC §3.6): the switch, the automatic level, off once charged. */
@Composable
fun BatterySaverScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val saver = saverOn()
    val resolver = LocalContext.current.contentResolver
    val trigger by settingState(Settings.Global.getUriFor(SettingKeys.SAVER_TRIGGER_LEVEL)) { Settings.Global.getInt(resolver, SettingKeys.SAVER_TRIGGER_LEVEL, 0) }
    val sticky by settingState(Settings.Global.getUriFor(SettingKeys.SAVER_OFF_WHEN_CHARGED)) { Settings.Global.getInt(resolver, SettingKeys.SAVER_OFF_WHEN_CHARGED, 1) != 0 }
    SettingsList(stringResource(R.string.label_battery_saver)) { spec ->
        item { SwitchRow(stringResource(R.string.label_battery_saver), saver, app.platform::setBatterySaver, spec, labelLines = 2) }
        item { NavRow(stringResource(R.string.label_auto_on), spec, onClick = { go(Route.BatterySaverLevel) }, value = triggerText(trigger), labelLines = 2) }
        item { SwitchRow(stringResource(R.string.label_off_when_charged), sticky, { Settings.Global.putInt(resolver, SettingKeys.SAVER_OFF_WHEN_CHARGED, if (it) 1 else 0) }, spec, labelLines = 2) }
    }
}

@Composable
private fun triggerText(level: Int): String = if (level <= 0) stringResource(R.string.value_never) else stringResource(R.string.value_at, level)

/** "Włączaj automatycznie" (SPEC §3.6): never, at 5–20%. */
@Composable
fun BatterySaverLevelScreen(onDone: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val trigger by settingState(Settings.Global.getUriFor(SettingKeys.SAVER_TRIGGER_LEVEL)) { Settings.Global.getInt(resolver, SettingKeys.SAVER_TRIGGER_LEVEL, 0) }
    SettingsList(stringResource(R.string.label_auto_on)) { spec ->
        items(TRIGGER_LEVELS) { level ->
            RadioRow(triggerText(level), level == trigger, {
                Settings.Global.putInt(resolver, SettingKeys.SAVER_TRIGGER_LEVEL, level)
                onDone()
            }, spec)
        }
    }
}

/** A usage row: what, its icon, its share. */
private data class UsageRow(val key: String, val label: String, val packageName: String?, @DrawableRes val symbol: Int?, val percent: Double)

/** Since the last charge (SPEC §3.6): the screen, the apps, the system, by share; under 1% left out. */
@Composable
fun BatteryUsageScreen(app: SettingsApplication, go: (Route) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val screen = stringResource(R.string.label_screen)
    val system = stringResource(R.string.title_system)
    val rows by produceState<List<UsageRow>?>(null) {
        value = withContext(Dispatchers.IO) {
            val usage = app.battery.usage()
            // Apps of one uid (or shared uids) are one row; uids without an app count as the system
            var systemShare = 0.0
            val rows = ArrayList<UsageRow>()
            for (share in usage) {
                when (share) {
                    is Usage.Screen -> rows += UsageRow("screen", screen, null, R.drawable.ic_brightness_medium, share.percent)
                    is Usage.System -> systemShare += share.percent
                    is Usage.App -> {
                        val found = app.apps.byUid(share.uid)
                        if (found == null) systemShare += share.percent else rows += UsageRow(found.packageName, found.label, found.packageName, null, share.percent)
                    }
                }
            }
            rows += UsageRow("system", system, null, R.drawable.ic_settings, systemShare)
            listed(rows, UsageRow::percent)
        }
    }
    val percent = remember(locale) { NumberFormat.getPercentInstance(locale) }
    SettingsList(stringResource(R.string.title_since_charge)) { spec ->
        val list = rows
        if (list != null && list.isEmpty()) item { StaticLine(stringResource(R.string.msg_no_usage), spec) }
        items(list.orEmpty(), key = { it.key }) { row ->
            val value = percent.format(row.percent / 100)
            if (row.packageName != null) {
                NavRow(row.label, spec, onClick = { go(Route.AppInfo(row.packageName)) }, value = value, labelLines = 2, iconContent = { AppIcon(row.packageName) { app.apps.icon(row.packageName) } })
            } else {
                NavRow(row.label, spec, onClick = {}, value = value, icon = row.symbol)
            }
        }
    }
}
