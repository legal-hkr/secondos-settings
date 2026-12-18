package sh.hnet.watch.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.watch.settings.security.PinRules
import sh.hnet.watch.settings.security.PinStep
import sh.hnet.watch.settings.security.WaitTime
import sh.hnet.watch.settings.system.WristAction
import sh.hnet.watch.settings.system.WristState

class Stage4Test {
    @Test
    fun `security settings open Security`() {
        assertEquals(Destination.Screen(Route.Security), destinationFor("android.settings.SECURITY_SETTINGS", false))
    }

    @Test
    fun `a new PIN has 4 to 6 digits`() {
        assertFalse(PinRules.lengthOk(3))
        assertTrue(PinRules.lengthOk(4))
        assertTrue(PinRules.lengthOk(6))
        assertFalse(PinRules.lengthOk(7))
    }

    @Test
    fun `only digits the keyguard's pad can type make a PIN`() {
        assertTrue(PinRules.digitsOnly("0429"))
        assertFalse(PinRules.digitsOnly(""))
        assertFalse(PinRules.digitsOnly("12-4"))
        // Arabic-Indic digits: two bytes each, so three would pass a byte-length check
        assertFalse(PinRules.digitsOnly("\u0661\u0662\u0663"))
    }

    @Test
    fun `fields check themselves at their length, the new PIN only with Done`() {
        // The current PIN at the stored length; unknown length: only with Done
        assertFalse(PinRules.complete(PinStep.CURRENT, 3, 0, 4))
        assertTrue(PinRules.complete(PinStep.CURRENT, 4, 0, 4))
        assertFalse(PinRules.complete(PinStep.CURRENT, 6, 0, 0))
        // The repeat at the new PIN's length
        assertFalse(PinRules.complete(PinStep.REPEAT, 5, 6, 4))
        assertTrue(PinRules.complete(PinStep.REPEAT, 6, 6, 4))
        assertFalse(PinRules.complete(PinStep.NEW, 6, 0, 4))
    }

    @Test
    fun `throttling waits in seconds under a minute, then minutes, rounded up`() {
        assertEquals(WaitTime(minutes = false, 30), PinRules.waitTime(29_001))
        assertEquals(WaitTime(minutes = false, 1), PinRules.waitTime(10))
        assertEquals(WaitTime(minutes = true, 1), PinRules.waitTime(60_000))
        assertEquals(WaitTime(minutes = true, 2), PinRules.waitTime(61_000))
    }

    @Test
    fun `taking the watch off locks it only after it was trusted on the wrist`() {
        val wrist = WristState()
        // Off first (unlocked on a desk): nothing
        assertEquals(WristAction.NONE, wrist.reading(false, unlocked = true))
        assertEquals(WristAction.TRUST, wrist.reading(true, unlocked = true))
        assertEquals(WristAction.LOCK, wrist.reading(false, unlocked = true))
        // Off again: already locking
        assertEquals(WristAction.NONE, wrist.reading(false, unlocked = false))
        // Back within the delay, still unlocked: trusted again
        assertEquals(WristAction.TRUST, wrist.reading(true, unlocked = true))
    }

    @Test
    fun `a locked watch put on is trusted only after the PIN`() {
        val wrist = WristState()
        assertEquals(WristAction.NONE, wrist.reading(true, unlocked = false))
        // Never trusted: taking it off again locks nothing more
        assertEquals(WristAction.NONE, wrist.reading(false, unlocked = false))
        assertEquals(WristAction.NONE, wrist.unlocked())
        assertEquals(WristAction.NONE, wrist.reading(true, unlocked = false))
        assertEquals(WristAction.TRUST, wrist.unlocked())
        // Once: the keyguard going again changes nothing
        assertEquals(WristAction.NONE, wrist.unlocked())
        assertEquals(WristAction.LOCK, wrist.reading(false, unlocked = true))
    }

    @Test
    fun `trust refused because the watch locked meanwhile isn't counted`() {
        val wrist = WristState()
        assertEquals(WristAction.TRUST, wrist.reading(true, unlocked = true))
        wrist.refused()
        // Never trusted: taking it off locks nothing more, and the next PIN trusts it
        assertEquals(WristAction.NONE, wrist.reading(false, unlocked = false))
        assertEquals(WristAction.NONE, wrist.reading(true, unlocked = false))
        assertEquals(WristAction.TRUST, wrist.unlocked())
    }
}
