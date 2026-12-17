package sh.hnet.watch.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sh.hnet.watch.settings.setup.SetupSteps

class SetupTest {
    @Test
    fun `the date and time come only without a network`() {
        assertEquals(Route.SetupWifi, SetupSteps.next(Route.SetupLanguage, online = true))
        assertEquals(Route.SetupTimeZone, SetupSteps.next(Route.SetupWifi, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupTimeZone, online = true))
        assertEquals(Route.SetupDateTime, SetupSteps.next(Route.SetupTimeZone, online = false))
        assertEquals(Route.SetupPin, SetupSteps.next(Route.SetupDateTime, online = false))
        assertEquals(Route.SetupDone, SetupSteps.next(Route.SetupPin, online = true))
    }

    @Test
    fun `a restart rebuilds the steps up to the one reached`() {
        assertEquals(listOf(Route.SetupLanguage), SetupSteps.path(Route.SetupLanguage, online = true))
        assertEquals(
            listOf(Route.SetupLanguage, Route.SetupWifi, Route.SetupTimeZone, Route.SetupDateTime),
            SetupSteps.path(Route.SetupDateTime, online = false),
        )
        assertEquals(
            listOf(Route.SetupLanguage, Route.SetupWifi, Route.SetupTimeZone, Route.SetupPin),
            SetupSteps.path(Route.SetupPin, online = true),
        )
    }

    @Test
    fun `steps are kept by name`() {
        assertEquals(Route.SetupPin, SetupSteps.stepNamed(SetupSteps.nameOf(Route.SetupPin)))
        assertNull(SetupSteps.nameOf(Route.Main))
    }

    @Test
    fun `Polish suggests Warsaw, English nothing`() {
        assertEquals("Europe/Warsaw", SetupSteps.suggestedZone("pl"))
        assertNull(SetupSteps.suggestedZone("en"))
    }
}
