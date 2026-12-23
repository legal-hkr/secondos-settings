package sh.hnet.watch.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LevelIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Stepper
import androidx.wear.compose.material3.Text
import kotlin.math.abs
import sh.hnet.watch.settings.R

/**
 * A full-screen `Stepper` (SPEC §3.3, as the launcher's brightness): the title, the value in `numeralSmall`, a [LevelIndicator]; the crown steps it too, one step per 48 px (Wear M3's `Stepper` has none, as the launcher). [below]: something under the value (the font size's sample).
 */
@Composable
fun StepperScreen(
    title: String,
    step: Int,
    steps: IntRange,
    value: String,
    onStep: (Int) -> Unit,
    below: (@Composable () -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    var turned by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun set(next: Int) {
        val clamped = next.coerceIn(steps.first, steps.last)
        if (clamped != step) onStep(clamped)
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onRotaryScrollEvent { event ->
                turned += event.verticalScrollPixels
                if (abs(turned) >= ROTARY_STEP_PX) {
                    set(step + if (turned > 0) 1 else -1)
                    turned = 0f
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        // As the launcher's: the first step shows a sliver, the last a full bar
        LevelIndicator(value = { (step - steps.first + 1).toFloat() / (steps.last - steps.first + 1) }, modifier = Modifier.align(Alignment.CenterStart))
        Stepper(
            value = step,
            onValueChange = ::set,
            valueProgression = steps,
            decreaseIcon = { Icon(painterResource(R.drawable.ic_remove), contentDescription = null) },
            increaseIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(value, style = MaterialTheme.typography.numeralSmall)
                below?.invoke()
            }
        }
    }
}

/** The crown's rotation per step: about a notch (the launcher's value). */
private const val ROTARY_STEP_PX = 48f
