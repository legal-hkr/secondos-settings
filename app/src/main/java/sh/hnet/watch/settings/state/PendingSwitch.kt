package sh.hnet.watch.settings.state

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A switch Android carries out over seconds (owner's test, 16 Dec 2026: Bluetooth and Wi-Fi took seconds with nothing on screen, "the user doesn't know whether the tap failed or the system is working"). From the tap it holds the position asked for, until Android reports that position, settles back after it began changing (the change failed), or [timeoutMs] pass with nothing (it never began). Bluetooth reports nothing for its first second: it starts its BLE layer first, still "off" to apps. Main thread only.
 */
class PendingSwitch(private val scope: CoroutineScope, private val timeoutMs: Long) {
    private val _target = MutableStateFlow<Boolean?>(null)

    /** The position asked for while Android carries it out, else null. */
    val target: StateFlow<Boolean?> = _target.asStateFlow()

    private var began = false
    private var timeout: Job? = null

    fun ask(on: Boolean) {
        began = false
        _target.value = on
        timeout?.cancel()
        timeout = scope.launch {
            delay(timeoutMs)
            _target.value = null
        }
    }

    /** Android's broadcast told of a change under way (its state or the previous one turning): the change began, even if the live state read later is settled again. */
    fun began() {
        if (_target.value != null) began = true
    }

    /** Android refused the change at once. */
    fun drop() {
        timeout?.cancel()
        _target.value = null
    }

    /** Android's state: [on] once settled, null while it changes. */
    fun report(on: Boolean?) {
        val target = _target.value ?: return
        when {
            on == null -> began = true
            on == target || began -> {
                timeout?.cancel()
                _target.value = null
            }
        }
    }
}

/** A switch as a row shows it: its position, and whether Android is still carrying a change out (the row inactive, "Włączanie…"). */
data class SwitchState(val on: Boolean, val busy: Boolean) {
    companion object {
        /** From Android's state ([on] when settled; [changingTo] the way it is changing, also when the change came from elsewhere) and the position asked for here. */
        fun of(on: Boolean, changingTo: Boolean?, target: Boolean?) = SwitchState(target ?: changingTo ?: on, target != null || changingTo != null)
    }
}
