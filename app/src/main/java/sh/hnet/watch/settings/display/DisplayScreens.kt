package sh.hnet.watch.settings.display

import android.annotation.SuppressLint
import android.content.res.Resources
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.transformedHeight
import java.text.NumberFormat
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.Route
import sh.hnet.watch.settings.state.settingState
import sh.hnet.watch.settings.system.SettingKeys
import sh.hnet.watch.settings.ui.NavRow
import sh.hnet.watch.settings.ui.SettingsList
import sh.hnet.watch.settings.ui.StepperScreen
import sh.hnet.watch.settings.ui.SwitchRow

/** The framework's brightness range (`config_screenBrightnessSetting*`, no public resource id: looked up by name, as the launcher). */
@SuppressLint("DiscouragedApi")
fun brightnessCurve(): BrightnessCurve {
    val res = Resources.getSystem()
    fun integer(name: String, default: Int) = res.getIdentifier(name, "integer", "android").let { if (it != 0) res.getInteger(it) else default }
    return BrightnessCurve(integer("config_screenBrightnessSettingMinimum", 10), integer("config_screenBrightnessSettingMaximum", 255))
}

/** The display's brightness setting as the main list and Display show it: automatic, or the percentage of the steps. */
data class BrightnessState(val automatic: Boolean, val step: Int, val adjustmentStep: Int)

@Composable
fun brightnessState(): BrightnessState {
    val context = LocalContext.current
    val curve = remember { brightnessCurve() }
    val resolver = context.contentResolver
    val state by settingState(
        Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
        Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
        Settings.System.getUriFor(SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT),
    ) {
        BrightnessState(
            automatic = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
            step = curve.step(Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 255)),
            adjustmentStep = BrightnessCurve.adjustmentStep(Settings.System.getFloat(resolver, SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT, 0f)),
        )
    }
    return state
}

/** "60%" or "automatyczna" (SPEC §3.1, §3.3). */
@Composable
fun brightnessValue(state: BrightnessState): String =
    if (state.automatic) stringResource(R.string.value_brightness_auto) else percent(state.step / BRIGHTNESS_STEPS.toDouble())

@Composable
private fun percent(fraction: Double): String = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).format(fraction)

/**
 * Display (SPEC §3.3, S10): brightness, screen timeout, font size, and "Zawsze włączony ekran" – the launcher's ambient mode.
 */
@Composable
fun DisplayScreen(go: (Route) -> Unit) {
    val context = LocalContext.current
    val brightness = brightnessState()
    val timeout by settingState(Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT)) {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_TIMEOUT)
    }
    val fontScale by settingState(Settings.System.getUriFor(Settings.System.FONT_SCALE)) {
        Settings.System.getFloat(context.contentResolver, Settings.System.FONT_SCALE, 1f)
    }
    val alwaysOn by settingState(Settings.Secure.getUriFor(SettingKeys.ALWAYS_ON)) {
        Settings.Secure.getInt(context.contentResolver, SettingKeys.ALWAYS_ON, 0) == 1
    }
    SettingsList(stringResource(R.string.title_display)) { spec ->
        // The face stays on the screen of a sleeping watch: the launcher's doze dream shows it (its LOGIKA §28–§29). First
        // on the page, above the brightness (owner)
        item {
            SwitchRow(
                stringResource(R.string.label_always_on),
                alwaysOn,
                { Settings.Secure.putInt(context.contentResolver, SettingKeys.ALWAYS_ON, if (it) 1 else 0) },
                spec,
                icon = R.drawable.ic_visibility,
                labelLines = 2,
            )
        }
        item { NavRow(stringResource(R.string.title_brightness), spec, onClick = { go(Route.Brightness) }, value = brightnessValueCapital(brightness), icon = R.drawable.ic_brightness_medium) }
        item { NavRow(stringResource(R.string.title_timeout), spec, onClick = { go(Route.Timeout) }, value = timeoutText(timeout), labelLines = 2) }
        item { NavRow(stringResource(R.string.title_font_size), spec, onClick = { go(Route.FontSize) }, value = stringResource(FONT_NAMES[fontStep(fontScale)])) }
    }
}

/** "Automatyczna" with a capital as a row's value (the main list's "Jasność: automatyczna" uses the lower case). */
@Composable
private fun brightnessValueCapital(state: BrightnessState): String =
    if (state.automatic) stringResource(R.string.label_automatic_f) else percent(state.step / BRIGHTNESS_STEPS.toDouble())

/** Brightness (SPEC §3.3): automatic on or off, and its level. */
@Composable
fun BrightnessScreen(go: (Route) -> Unit) {
    val context = LocalContext.current
    val state = brightnessState()
    SettingsList(stringResource(R.string.title_brightness)) { spec ->
        item {
            SwitchRow(stringResource(R.string.label_automatic_f), state.automatic, { on ->
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            }, spec)
        }
        item {
            NavRow(
                stringResource(R.string.label_level),
                spec,
                onClick = { go(Route.BrightnessLevel) },
                value = if (state.automatic) BrightnessCurve.offsetText(state.adjustmentStep) else percent(state.step / BRIGHTNESS_STEPS.toDouble()),
            )
        }
    }
}

/**
 * The level (SPEC §3.3): the launcher's stepper. Manual: the percentage on the brightness curve. Automatic: the same steps move Android's adjustment, shown as "−4" … "+5" (the launcher's quick setting follows the same rule).
 */
@Composable
fun BrightnessLevelScreen() {
    val context = LocalContext.current
    val curve = remember { brightnessCurve() }
    val state = brightnessState()
    val resolver = context.contentResolver
    // The step is the screen's own while it is open (the crown is faster than the setting's observer, as the launcher)
    var step by remember(state.automatic) { mutableIntStateOf(if (state.automatic) state.adjustmentStep else state.step) }
    StepperScreen(
        title = stringResource(R.string.title_brightness),
        step = step,
        steps = 1..BRIGHTNESS_STEPS,
        value = if (state.automatic) BrightnessCurve.offsetText(step) else percent(step / BRIGHTNESS_STEPS.toDouble()),
        onStep = { next ->
            step = next
            if (state.automatic) {
                Settings.System.putFloat(resolver, SettingKeys.AUTO_BRIGHTNESS_ADJUSTMENT, BrightnessCurve.adjustment(next))
            } else {
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, curve.value(next))
            }
        },
    )
}

/** "15 s", "1 min". */
@Composable
private fun timeoutText(ms: Int): String =
    if (ms >= 60_000) stringResource(R.string.duration_minutes, ms / 60_000) else stringResource(R.string.duration_seconds, ms / 1000)

/** Screen timeout (SPEC §3.3): 10 s, 15 s (default), 30 s, 1 min, written to `System.SCREEN_OFF_TIMEOUT`. */
@Composable
fun TimeoutScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val timeout by settingState(Settings.System.getUriFor(Settings.System.SCREEN_OFF_TIMEOUT)) {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_TIMEOUT)
    }
    SettingsList(stringResource(R.string.title_timeout)) { spec ->
        items(TIMEOUTS) { ms ->
            RadioButton(
                selected = ms == timeout,
                onSelect = {
                    Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, ms)
                    onDone()
                },
                modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                transformation = SurfaceTransformation(spec),
                label = { Text(timeoutText(ms)) },
            )
        }
    }
}

/**
 * Font size (SPEC §3.3): the stepper over Wear's six scales, with "Przykładowy tekst" drawn at the chosen scale whatever the current one; `System.FONT_SCALE` is written on leaving the screen or the app, so the screen isn't recreated while stepping.
 */
@Composable
fun FontSizeScreen() {
    val context = LocalContext.current
    val resolver = context.contentResolver
    var step by remember { mutableIntStateOf(fontStep(Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f))) }
    val currentStep by rememberUpdatedState(step)
    fun write() {
        val chosen = FONT_SCALES[currentStep]
        if (chosen != Settings.System.getFloat(resolver, Settings.System.FONT_SCALE, 1f)) Settings.System.putFloat(resolver, Settings.System.FONT_SCALE, chosen)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { write() }
    DisposableEffect(Unit) { onDispose { write() } }
    val density = LocalDensity.current
    StepperScreen(
        title = stringResource(R.string.title_font_size),
        step = step,
        steps = FONT_SCALES.indices,
        value = stringResource(FONT_NAMES[step]),
        onStep = { step = it },
        below = {
            // The sample at the chosen scale: the system's scale undone, the chosen one applied
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density.density, FONT_SCALES[step])) {
                Text(stringResource(R.string.label_font_sample), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        },
    )
}

@StringRes
private val FONT_NAMES = listOf(R.string.font_small, R.string.font_default, R.string.font_medium, R.string.font_large, R.string.font_larger, R.string.font_largest)

internal const val DEFAULT_TIMEOUT = 15_000
