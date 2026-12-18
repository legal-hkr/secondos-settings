package sh.hnet.watch.settings.security

import android.text.Editable
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material3.AlertDialog
import androidx.wear.compose.material3.AlertDialogDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.PinRange
import sh.hnet.watch.settings.system.Pin
import sh.hnet.watch.settings.system.PinCheck
import sh.hnet.watch.settings.ui.FailurePopup
import sh.hnet.watch.settings.ui.TextEntrySpec
import sh.hnet.watch.settings.ui.TextEntryState
import sh.hnet.watch.settings.ui.pinEntry
import kotlin.math.ceil

/** What a PIN flow does (SPEC §3.11): set the first PIN, change it, remove it, or confirm the set one (before a reset, developer options, an app's request). */
enum class PinTask { SET, CHANGE, REMOVE, CONFIRM }

/** The field the keyboard shows, by its hint. */
enum class PinStep(@param:StringRes val hint: Int) {
    CURRENT(R.string.hint_current_pin),
    NEW(R.string.hint_new_pin),
    REPEAT(R.string.hint_repeat_pin),
}

/** A momentary error (SPEC §3.11): a pop-up, then the field again, empty. */
sealed interface PinError {
    /** "Od 4 do 6 cyfr". */
    data object Length : PinError

    /** "PIN-y się różnią". */
    data object Mismatch : PinError

    /** "Nieprawidłowy PIN". */
    data object Wrong : PinError

    /** Android's attempt throttling: "Spróbuj ponownie za 30 s". */
    data class Wait(val millis: Long) : PinError

    /** Android refused the change. */
    data object Failed : PinError
}

/** The flow's rules that don't touch Android (SPEC §3.11), for tests. */
object PinRules {
    /** Typed text the keyguard's pad could type: one or more digits 0–9 (another keyboard may send others). */
    fun digitsOnly(text: CharSequence): Boolean = text.isNotEmpty() && text.all { it in '0'..'9' }

    /** A new PIN's length is accepted. */
    fun lengthOk(length: Int): Boolean = length in PinRange.LENGTHS

    /**
     * The typing ends by itself at [typed] digits: "Obecny PIN" at the stored length (none known: only with Done), "Powtórz PIN" at the new PIN's length; "Nowy PIN" only with Done (its length is the user's choice).
     */
    fun complete(step: PinStep, typed: Int, newLength: Int, storedLength: Int): Boolean = when (step) {
        PinStep.CURRENT -> storedLength > 0 && typed >= storedLength
        PinStep.NEW -> false
        PinStep.REPEAT -> newLength > 0 && typed >= newLength
    }

    /** A throttling wait as the pop-up says it: whole seconds under a minute, else whole minutes, both rounded up. */
    fun waitTime(millis: Long): WaitTime {
        val s = ceil(millis / 1000.0).toInt().coerceAtLeast(1)
        return if (s < 60) WaitTime(minutes = false, s) else WaitTime(minutes = true, ceil(s / 60.0).toInt())
    }
}

/** A wait in the pop-up's unit. */
data class WaitTime(val minutes: Boolean, val value: Int)

/**
 * One PIN flow on one row (SPEC §3.11, S21): the row hosts the keyboard's number pad and the flow moves its field through "Obecny PIN", "Nowy PIN" and "Powtórz PIN"; each error hides the keyboard, shows its pop-up and opens the field again, empty. The PINs typed are held as credentials only while the flow needs them, zeroed after. Checks and writes run in the app's scope, so leaving the screen doesn't cut a change half-way.
 */
@Stable
class PinFlow(private val security: SecurityRepository, private val scope: CoroutineScope) {
    val entry = TextEntryState()
    var step by mutableStateOf(PinStep.NEW)
        private set
    var error by mutableStateOf<PinError?>(null)
        private set

    /** A first PIN was just set: the note that the watch asks for it every 4 hours, on the wrist too, is up (owner, 18 Dec 2026); the flow ends when it is read ([noticeRead]). */
    var notice by mutableStateOf(false)
        private set

    /** A check or a change is under way: typing waits for it. */
    var busy by mutableStateOf(false)
        private set

    private var task = PinTask.CONFIRM

    // The credentials the flow holds between steps; a check or a write takes them over (review: never zeroed under a binder call)
    private var current: Pin? = null
    private var new: Pin? = null
    private var stored = 0
    private var next: PinStep? = null
    private var onDone: () -> Unit = {}

    // The screen is gone: what is under way finishes Android's side, but touches neither the screen nor its navigation
    private var disposed = false

    /** Starts [task]; [onDone] runs once it has succeeded, while the screen is still there. */
    fun start(task: PinTask, onDone: () -> Unit) {
        if (busy || notice) return
        reset()
        this.task = task
        this.onDone = onDone
        stored = security.state.value.pinLength
        open(if (task == PinTask.SET) PinStep.NEW else PinStep.CURRENT)
    }

    /** Whether the field's digits are all there (the field ends the typing then). */
    fun complete(text: CharSequence): Boolean = PinRules.complete(step, text.length, new?.length ?: 0, stored)

    /** The field's digits, typed: made a credential and cleared at once. */
    fun typed(text: Editable) {
        val digits = PinRules.digitsOnly(text)
        if (busy || disposed) {
            text.clear()
            return
        }
        if (!digits) {
            // Empty, or not the digits the keyguard's pad can type (another keyboard): refused before Android sees it
            text.clear()
            when (step) {
                PinStep.CURRENT -> fail(PinError.Wrong, PinStep.CURRENT)
                PinStep.NEW -> fail(PinError.Length, PinStep.NEW)
                PinStep.REPEAT -> mismatch()
            }
            return
        }
        val pin = Pin.of(text)
        text.clear()
        when (step) {
            PinStep.CURRENT -> checkCurrent(pin)
            PinStep.NEW -> if (PinRules.lengthOk(pin.length)) {
                new = pin
                open(PinStep.REPEAT)
            } else {
                pin.close()
                fail(PinError.Length, PinStep.NEW)
            }
            PinStep.REPEAT -> repeat(pin)
        }
    }

    /** The error's pop-up went: the field again. */
    fun errorShown() {
        error = null
        next?.let(::open)
        next = null
    }

    /** The note was read: the flow is done. */
    fun noticeRead() {
        if (!notice) return
        notice = false
        finish()
    }

    /** Drops what the flow holds and zeroes it (a new start). */
    fun reset() {
        current?.close()
        new?.close()
        current = null
        new = null
        next = null
    }

    /** The screen left: [reset], and nothing under way comes back to it. */
    fun dispose() {
        disposed = true
        reset()
    }

    private fun checkCurrent(pin: Pin) {
        busy = true
        scope.launch {
            val result = try {
                security.check(pin)
            } finally {
                busy = false
            }
            if (disposed) {
                pin.close()
                return@launch
            }
            when (result) {
                PinCheck.Match -> afterCurrent(pin)
                PinCheck.Mismatch -> {
                    pin.close()
                    fail(PinError.Wrong, PinStep.CURRENT)
                }
                is PinCheck.Wait -> {
                    pin.close()
                    fail(PinError.Wait(result.millis), PinStep.CURRENT)
                }
            }
        }
    }

    private fun afterCurrent(pin: Pin) {
        when (task) {
            PinTask.CHANGE -> {
                current = pin
                open(PinStep.NEW)
            }
            PinTask.REMOVE -> write(pin, null) { security.removePin(pin) }
            PinTask.SET, PinTask.CONFIRM -> {
                pin.close()
                finish()
            }
        }
    }

    private fun repeat(pin: Pin) {
        val first = new
        if (first == null) {
            pin.close()
            return
        }
        val same = pin.sameAs(first)
        pin.close()
        if (!same) {
            mismatch()
            return
        }
        val old = current
        new = null
        current = null
        write(first, old) { security.setPin(first, old) }
    }

    /** "PIN-y się różnią": the new PIN again. */
    private fun mismatch() {
        new?.close()
        new = null
        fail(PinError.Mismatch, PinStep.NEW)
    }

    /** Runs a change with credentials it now owns, zeroed after it whatever happens. */
    private fun write(a: Pin, b: Pin?, change: suspend () -> Boolean) {
        busy = true
        scope.launch {
            val ok = try {
                change()
            } finally {
                a.close()
                b?.close()
                busy = false
            }
            if (disposed) return@launch
            when {
                !ok -> fail(PinError.Failed, null)
                // A first PIN: what it means on a watch, before going on
                task == PinTask.SET -> notice = true
                else -> finish()
            }
        }
    }

    private fun open(step: PinStep) {
        if (disposed) return
        this.step = step
        entry.open("")
    }

    private fun fail(error: PinError, then: PinStep?) {
        if (disposed) return
        this.error = error
        next = then
    }

    private fun finish() {
        val done = onDone
        reset()
        done()
    }
}

/** A PIN flow for a screen: dropped (its credentials zeroed) when the screen goes. */
@Composable
fun rememberPinFlow(app: SettingsApplication): PinFlow {
    val flow = remember { PinFlow(app.security, app.scope) }
    DisposableEffect(flow) { onDispose { flow.dispose() } }
    return flow
}

/** The row the flow types on: the number pad (no trackpad bean), masked, with the step's [hint] (SPEC §2.3). */
fun Modifier.pinFlow(flow: PinFlow, hint: String): Modifier = pinEntry(
    flow.entry,
    TextEntrySpec(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE, hint),
    flow::complete,
    flow::typed,
)

/** The flow's pop-ups (SPEC §3.11: a momentary error is a pop-up), and the note after a first PIN. */
@Composable
fun PinFlowMessages(flow: PinFlow) {
    val error = flow.error
    val text = when (error) {
        PinError.Length -> stringResource(R.string.value_pin_length)
        PinError.Mismatch -> stringResource(R.string.error_pin_mismatch)
        PinError.Wrong -> stringResource(R.string.error_wrong_pin)
        is PinError.Wait -> {
            val wait = PinRules.waitTime(error.millis)
            stringResource(R.string.msg_try_again_in, stringResource(if (wait.minutes) R.string.duration_minutes else R.string.duration_seconds, wait.value))
        }
        PinError.Failed -> stringResource(R.string.error_lock_not_changed)
        null -> null
    }
    // The pop-up keeps its text while it fades out
    val shown = remember { mutableStateOf("") }
    if (text != null) shown.value = text
    FailurePopup(error != null, shown.value, generic = true) { flow.errorShown() }
    // Swiped away or confirmed: read either way
    AlertDialog(
        visible = flow.notice,
        onDismissRequest = flow::noticeRead,
        icon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
        title = { Text(stringResource(R.string.value_pin_set), textAlign = TextAlign.Center) },
        text = { Text(stringResource(R.string.msg_pin_every_4_hours), textAlign = TextAlign.Center) },
        edgeButton = { AlertDialogDefaults.EdgeButton(onClick = flow::noticeRead) },
    )
}
