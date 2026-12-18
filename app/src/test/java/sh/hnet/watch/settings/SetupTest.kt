package sh.hnet.watch.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sh.hnet.watch.settings.setup.SetupSteps

class SetupTest {
    @Test
    fun `with a phone the steps it answers are left out`() {
        assertEquals(Route.SetupPhone, SetupSteps.next(Route.SetupLanguage, phone = false, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupPhone, phone = true, online = false))
        assertEquals(Route.SetupDone, SetupSteps.next(Route.SetupPin, phone = true, online = false))
        assertEquals(listOf(Route.SetupLanguage, Route.SetupPhone, Route.SetupPin), SetupSteps.path(Route.SetupPin, phone = true, online = false))
    }

    @Test
    fun `without a phone the date and time come only without a network`() {
        assertEquals(Route.SetupWifi, SetupSteps.next(Route.SetupPhone, phone = false, online = true))
        assertEquals(Route.SetupTimeZone, SetupSteps.next(Route.SetupWifi, phone = false, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupTimeZone, phone = false, online = true))
        assertEquals(Route.SetupDateTime, SetupSteps.next(Route.SetupTimeZone, phone = false, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupDateTime, phone = false, online = false))
        assertEquals(Route.SetupDone, SetupSteps.next(Route.SetupPin, phone = false, online = true))
    }

    @Test
    fun `a restart rebuilds the steps up to the one reached`() {
        assertEquals(listOf(Route.SetupLanguage), SetupSteps.path(Route.SetupLanguage, phone = false, online = true))
        assertEquals(
            listOf(Route.SetupLanguage, Route.SetupPhone, Route.SetupWifi, Route.SetupTimeZone, Route.SetupDateTime),
            SetupSteps.path(Route.SetupDateTime, phone = false, online = false),
        )
        assertEquals(
            listOf(Route.SetupLanguage, Route.SetupPhone, Route.SetupWifi, Route.SetupTimeZone, Route.SetupPin),
            SetupSteps.path(Route.SetupPin, phone = false, online = true),
        )
    }

    @Test
    fun `a phone paired while a later step shows leaves the rest out, and a restart never skips a step`() {
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupWifi, phone = true, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupTimeZone, phone = true, online = false))
        // Kept on a step the phone's path doesn't have: back to the phone step, not on to the end
        assertEquals(listOf(Route.SetupLanguage, Route.SetupPhone), SetupSteps.path(Route.SetupWifi, phone = true, online = true))
        assertEquals(listOf(Route.SetupLanguage, Route.SetupPhone), SetupSteps.path(Route.SetupPhone, phone = true, online = true))
        assertEquals(listOf(Route.SetupLanguage, Route.SetupPhone, Route.SetupPin, Route.SetupDone), SetupSteps.path(Route.SetupDone, phone = true, online = true))
    }

    @Test
    fun `steps are kept by name`() {
        assertEquals(Route.SetupPin, SetupSteps.stepNamed(SetupSteps.nameOf(Route.SetupPin)))
        assertEquals(Route.SetupPhone, SetupSteps.stepNamed(SetupSteps.nameOf(Route.SetupPhone)))
        assertNull(SetupSteps.nameOf(Route.Main))
    }

    @Test
    fun `Polish suggests Warsaw, English nothing`() {
        assertEquals("Europe/Warsaw", SetupSteps.suggestedZone("pl"))
        assertNull(SetupSteps.suggestedZone("en"))
    }
}
