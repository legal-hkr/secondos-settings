package sh.hnet.watch.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sh.hnet.watch.settings.state.PendingSwitch
import sh.hnet.watch.settings.state.SwitchState

class PendingSwitchTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val pending = PendingSwitch(scope, 60_000L)

    @After
    fun stop() = scope.cancel()

    @Test
    fun `the position asked for holds while Android still reports the old one`() {
        pending.ask(true)
        // Bluetooth's BLE layer starting: still "off" to apps
        pending.report(false)
        assertEquals(true, pending.target.value)
    }

    @Test
    fun `the position reached ends the change`() {
        pending.ask(true)
        pending.report(null)
        assertEquals(true, pending.target.value)
        pending.report(true)
        assertNull(pending.target.value)
    }

    @Test
    fun `settling back after a change began ends it (it failed)`() {
        pending.ask(true)
        pending.report(null)
        pending.report(false)
        assertNull(pending.target.value)
    }

    @Test
    fun `a refusal ends it at once`() {
        pending.ask(false)
        pending.drop()
        assertNull(pending.target.value)
    }

    @Test
    fun `a switch shows the position asked for, inactive, until Android has it`() {
        assertEquals(SwitchState(on = true, busy = true), SwitchState.of(on = false, changingTo = null, target = true))
        assertEquals(SwitchState(on = true, busy = false), SwitchState.of(on = true, changingTo = null, target = null))
    }

    @Test
    fun `a change from elsewhere shows its own way (Android still reads off while turning on)`() {
        assertEquals(SwitchState(on = true, busy = true), SwitchState.of(on = false, changingTo = true, target = null))
        assertEquals(SwitchState(on = false, busy = true), SwitchState.of(on = true, changingTo = false, target = null))
    }
}
