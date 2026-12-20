package sh.hnet.watch.settings.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import sh.hnet.watch.settings.state.settingState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.sqrt
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ConfirmationDialog
import androidx.wear.compose.material3.ConfirmationDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ListSubHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.ScreenScaffoldDefaults
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.compose.ui.res.stringResource
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.state.SwitchState

/**
 * A screen of Settings (SPEC §2): black, `TimeText`, the header (two lines at most, centred), then the rows; [edgeButton] at the bottom when the screen has one.
 */
@Composable
fun SettingsList(
    title: String,
    edgeButton: (@Composable BoxScope.() -> Unit)? = null,
    content: TransformingLazyColumnScope.(TransformationSpec) -> Unit,
) {
    val state = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val body: @Composable BoxScope.(PaddingValues) -> Unit = { padding ->
        TransformingLazyColumn(state = state, contentPadding = padding) {
            item {
                ListHeader(modifier = Modifier.fillMaxWidth().transformedHeight(this, spec), transformation = SurfaceTransformation(spec)) {
                    Text(title, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            content(spec)
        }
    }
    val padding = listPadding()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (edgeButton != null) {
            ScreenScaffold(scrollState = state, timeText = { SettingsTimeText() }, edgeButton = edgeButton, content = body)
        } else {
            ScreenScaffold(scrollState = state, contentPadding = padding, timeText = { SettingsTimeText() }, content = body)
        }
    }
}

/**
 * The time at the top, in the format chosen in System (owner's test, 16 Dec 2026: after a 12/24-hour change Settings kept the old one). Wear's `TimeText` takes the format once, so it starts again whenever the setting changes.
 */
@Composable
private fun SettingsTimeText() {
    val resolver = LocalContext.current.contentResolver
    val format by settingState(Settings.System.getUriFor(Settings.System.TIME_12_24)) { Settings.System.getString(resolver, Settings.System.TIME_12_24) }
    key(format) { TimeText() }
}

/**
 * A list's padding: Wear M3's, with the bottom raised on a round screen until a full row (52 dp, the list's width) fits inside the circle where the list ends (owner's test: the last row rested at the default 10% with its corners cut off).
 */
@Composable
private fun listPadding(): PaddingValues {
    val configuration = LocalConfiguration.current
    val default = ScreenScaffoldDefaults.contentPadding
    val side = default.calculateLeftPadding(LayoutDirection.Ltr)
    val top = default.calculateTopPadding()
    val bottom = if (configuration.isScreenRound) {
        maxOf(default.calculateBottomPadding(), fullRowBottomPadding(configuration.screenHeightDp.toFloat(), side.value, ButtonDefaults.Height.value).dp)
    } else {
        default.calculateBottomPadding()
    }
    return PaddingValues(start = side, top = top, end = side, bottom = bottom)
}

/**
 * The bottom padding (dp) at which a row of [rowHeight] with fully rounded ends, as wide as the [screen] less [side] on each side, rests inside the circle: its ends' arcs, centred [rowHeight]/2 in from its sides, stay within the screen's radius.
 */
internal fun fullRowBottomPadding(screen: Float, side: Float, rowHeight: Float): Float {
    val radius = rowHeight / 2
    val halfWidth = screen / 2 - side
    val reach = screen / 2 - radius
    val below = sqrt((reach * reach - (halfWidth - radius) * (halfWidth - radius)).coerceAtLeast(0f))
    return screen / 2 - radius - below
}

/**
 * A swipe-to-reveal row's place in a list (Wear M3 1.7's `SwipeToRevealWithTransformingLazyColumnSample`): the list gives it its transformed height and the whole of it, actions included, is scaled, moved and faded into that height, as a transformed row is; the row inside takes no transformation of its own. Owner's test: given only the height, the rows overlapped at the list's top.
 */
fun Modifier.swipeRow(scope: TransformingLazyColumnItemScope, spec: TransformationSpec): Modifier = with(scope) {
    fillMaxWidth().transformedHeight(scope, spec).graphicsLayer {
        with(spec) { applyContainerTransformation(scrollProgress) }
        // The revealed actions are not clipped
        compositingStrategy = CompositingStrategy.ModulateAlpha
        clip = false
    }
}

/** A row that opens something or acts (SPEC §2.2): `FilledTonalButton`, the icon in `primary`, the value as the secondary label. */
@Composable
fun TransformingLazyColumnItemScope.NavRow(
    label: String,
    spec: TransformationSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    @DrawableRes icon: Int? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    valueColor: Color? = null,
    labelLines: Int = 1,
    enabled: Boolean = true,
    transformed: Boolean = true,
    label2: (@Composable () -> Unit)? = null,
    iconContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    Button(
        onClick = onClick,
        // Inside SwipeToReveal the whole row is transformed by its container ([swipeRow]), not by itself
        modifier = if (transformed) modifier.fillMaxWidth().transformedHeight(this, spec) else modifier.fillMaxWidth(),
        transformation = if (transformed) SurfaceTransformation(spec) else null,
        enabled = enabled,
        colors = ButtonDefaults.filledTonalButtonColors(),
        icon = iconContent ?: icon?.let { { Icon(painterResource(it), contentDescription = null, tint = iconTint) } },
        secondaryLabel = value?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, color = valueColor ?: Color.Unspecified) } },
        label = {
            Text(label, modifier = Modifier.weight(1f, fill = false), maxLines = labelLines, overflow = TextOverflow.Ellipsis)
            label2?.invoke()
        },
    )
}

/** A radio switch's value: "Włączanie…"/"Wyłączanie…" while Android carries a change out ([SwitchState]), else on or off. */
@Composable
fun switchValue(switch: SwitchState, @StringRes on: Int, @StringRes off: Int): String = stringResource(
    when {
        switch.busy -> if (switch.on) R.string.label_turning_on else R.string.label_turning_off
        switch.on -> on
        else -> off
    },
)

/** An on/off row (SPEC §2.2): `SwitchButton`. */
@Composable
fun TransformingLazyColumnItemScope.SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    spec: TransformationSpec,
    value: String? = null,
    @DrawableRes icon: Int? = null,
    labelLines: Int = 1,
    enabled: Boolean = true,
    iconContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    SwitchButton(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
        enabled = enabled,
        icon = iconContent ?: icon?.let { { Icon(painterResource(it), contentDescription = null) } },
        secondaryLabel = value?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = { Text(label, maxLines = labelLines, overflow = TextOverflow.Ellipsis) },
    )
}

/**
 * A section's title within a list ("Ostatnio", "Dostęp", "Kategorie"): Wear M3's `ListSubHeader` – at the start of
 * the line, in a title's type. Owner, 20 Dec 2026: written as static lines, "Ostatnio", "Brak" and "Dostęp" stood
 * under each other looking alike, and nobody could tell the titles from what they said.
 */
@Composable
fun TransformingLazyColumnItemScope.SectionHeader(text: String, spec: TransformationSpec) {
    ListSubHeader(modifier = Modifier.fillMaxWidth().transformedHeight(this, spec), transformation = SurfaceTransformation(spec)) { Text(text) }
}

/** A static line in a list ("Wyszukiwanie…", a state): `bodySmall` in `onSurfaceVariant` (SPEC §2.1). */
@Composable
fun TransformingLazyColumnItemScope.StaticLine(text: String, spec: TransformationSpec, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        style = MaterialTheme.typography.bodySmall,
        color = color,
        textAlign = TextAlign.Center,
    )
}

/**
 * A value typed with the keyboard (SPEC §2.3): the row shows the label and the value; a tap opens the keyboard full screen with [initial] in it and the cursor at its end; the keyboard's action gives [onAction] the text, and Back leaves the value as it was.
 */
@Composable
fun TransformingLazyColumnItemScope.EditableRow(
    label: String,
    value: String?,
    entry: TextEntryState,
    entrySpec: TextEntrySpec,
    initial: String,
    onAction: (String) -> Unit,
    spec: TransformationSpec,
    valueColor: Color? = null,
    enabled: Boolean = true,
) {
    NavRow(
        label = label,
        spec = spec,
        onClick = { entry.open(initial) },
        value = value,
        valueColor = valueColor,
        enabled = enabled,
        modifier = Modifier.textEntry(entry, entrySpec, onAction),
    )
}

/**
 * A momentary error (SPEC §2, 12): the failure pop-up of Wear M3 – its colors, icon and Reject haptic – with the text in lines under the icon (owner, 16 Dec 2026: as "Opcje programisty włączone", nothing cut off by the arc). [generic]: the generic failure icon, else the connection's.
 */
@Composable
fun FailurePopup(visible: Boolean, text: String, generic: Boolean = false, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(visible) { if (visible) haptics.performHapticFeedback(HapticFeedbackType.Reject) }
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        colors = ConfirmationDialogDefaults.failureColors(),
    ) {
        if (generic) ConfirmationDialogDefaults.GenericFailureIcon() else ConfirmationDialogDefaults.ConnectionFailureIcon()
    }
}

/** A success ("Połączono", "Sparowano"): Wear M3's success pop-up – colors, icon, Confirm haptic – with the text in lines, as [FailurePopup]. */
@Composable
fun SuccessPopup(visible: Boolean, text: String, onDismiss: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(visible) { if (visible) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        colors = ConfirmationDialogDefaults.successColors(),
    ) {
        ConfirmationDialogDefaults.SuccessIcon()
    }
}

/**
 * A confirmation with its own icon ("Opcje programisty włączone" with `code`, SPEC §3.9): the text in lines under the icon (Wear M3's text variant), not on the arc – longer than the arc's 120° (owner's test: "Opcje programisty…").
 */
@Composable
fun IconPopup(visible: Boolean, text: String, @DrawableRes icon: Int, onDismiss: () -> Unit) {
    ConfirmationDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        text = { Text(text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
    ) {
        Icon(painterResource(icon), contentDescription = null)
    }
}
