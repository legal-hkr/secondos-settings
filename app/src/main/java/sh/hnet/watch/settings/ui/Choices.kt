package sh.hnet.watch.settings.ui

import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.graphics.drawable.toBitmap
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CheckboxButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.RadioButton
import androidx.wear.compose.material3.SplitSwitchButton
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One choice of several (SPEC §2.2): `RadioButton`, the value as its secondary label. */
@Composable
fun TransformingLazyColumnItemScope.RadioRow(label: String, selected: Boolean, onSelect: () -> Unit, spec: TransformationSpec, modifier: Modifier = Modifier, value: String? = null) {
    RadioButton(
        selected = selected,
        onSelect = onSelect,
        modifier = modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
        secondaryLabel = value?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** A checked/unchecked row (SPEC §2.2): `CheckboxButton`, with an app's icon or a symbol. */
@Composable
fun TransformingLazyColumnItemScope.CheckRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    spec: TransformationSpec,
    value: String? = null,
    enabled: Boolean = true,
    @DrawableRes symbol: Int? = null,
    appIcon: (suspend () -> Drawable?)? = null,
    iconKey: Any? = null,
) {
    CheckboxButton(
        checked = checked,
        onCheckedChange = onChange,
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
        enabled = enabled,
        icon = when {
            appIcon != null -> { { AppIcon(iconKey, appIcon) } }
            symbol != null -> { { Icon(painterResource(symbol), contentDescription = null) } }
            else -> null
        },
        secondaryLabel = value?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** On/off with a page of its own (SPEC §2.2): `SplitSwitchButton`; the label part opens, the switch acts. */
@Composable
fun TransformingLazyColumnItemScope.SplitSwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    spec: TransformationSpec,
    value: String? = null,
) {
    SplitSwitchButton(
        checked = checked,
        onCheckedChange = onChange,
        toggleContentDescription = label,
        onContainerClick = onOpen,
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
        secondaryLabel = value?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        label = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}

/** An app's icon at a row's icon size, loaded off the main thread (as the launcher's app list). */
@Composable
fun AppIcon(key: Any?, load: suspend () -> Drawable?) {
    val icon by produceState<ImageBitmap?>(null, key) {
        value = withContext(Dispatchers.IO) { load()?.toBitmap()?.asImageBitmap() }
    }
    icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize)) }
}

/**
 * A question before something that can't be undone (owner, 16 Dec 2026: on the watch every removal or such change asks, no Undo): the symbol in `error`, the title, what it costs, the confirm in the error colors. The title is kept while the dialog fades out.
 */
@Composable
fun AskDialog(visible: Boolean, title: String, text: String?, @DrawableRes icon: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var shown by remember { mutableStateOf(title to text) }
    if (visible) shown = title to text
    AlertDialog(
        visible = visible,
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(shown.first, textAlign = TextAlign.Center) },
        text = shown.second?.let { { Text(it, textAlign = TextAlign.Center) } },
        confirmButton = {
            AlertDialogDefaults.ConfirmButton(
                onClick = onConfirm,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
            )
        },
        dismissButton = { AlertDialogDefaults.DismissButton(onClick = onDismiss) },
    )
}
