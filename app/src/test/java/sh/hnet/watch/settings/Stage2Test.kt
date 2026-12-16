package sh.hnet.watch.settings

import java.util.Calendar
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.watch.settings.battery.Remaining
import sh.hnet.watch.settings.battery.levelBars
import sh.hnet.watch.settings.battery.listed
import sh.hnet.watch.settings.battery.remaining
import sh.hnet.watch.settings.display.BRIGHTNESS_STEPS
import sh.hnet.watch.settings.display.BrightnessCurve
import sh.hnet.watch.settings.display.FONT_SCALES
import sh.hnet.watch.settings.display.fontStep
import sh.hnet.watch.settings.notifications.DaysText
import sh.hnet.watch.settings.notifications.daysText
import sh.hnet.watch.settings.notifications.newScheduleNumber
import sh.hnet.watch.settings.notifications.weekDays
import sh.hnet.watch.settings.os.Region
import sh.hnet.watch.settings.os.fallbackCity
import sh.hnet.watch.settings.os.offsetText

class Stage2Test {
    private val polish = Locale.forLanguageTag("pl-PL")
    private val american = Locale.forLanguageTag("en-US")

    @Test
    fun `brightness steps round-trip on the curve, within the framework's range`() {
        val curve = BrightnessCurve(10, 255)
        (1..BRIGHTNESS_STEPS).forEach { assertEquals(it, curve.step(curve.value(it))) }
        assertEquals(255, curve.value(BRIGHTNESS_STEPS))
        assertTrue(curve.value(1) >= 10)
        assertTrue((1 until BRIGHTNESS_STEPS).all { curve.value(it) < curve.value(it + 1) })
    }

    @Test
    fun `automatic brightness's adjustment by step, and its offset`() {
        assertEquals(-0.8f, BrightnessCurve.adjustment(1), 1e-6f)
        assertEquals(0f, BrightnessCurve.adjustment(5), 1e-6f)
        assertEquals(1f, BrightnessCurve.adjustment(10), 1e-6f)
        assertEquals(5, BrightnessCurve.adjustmentStep(0f))
        assertEquals(1, BrightnessCurve.adjustmentStep(-1f))
        assertEquals(10, BrightnessCurve.adjustmentStep(1f))
        assertEquals("−4", BrightnessCurve.offsetText(1))
        assertEquals("0", BrightnessCurve.offsetText(5))
        assertEquals("+5", BrightnessCurve.offsetText(10))
    }

    @Test
    fun `font scales, the nearest step`() {
        assertEquals(1, fontStep(1.0f))
        assertEquals(5, fontStep(1.3f))
        assertEquals(0, fontStep(0.85f))
        assertEquals(6, FONT_SCALES.size)
    }

    @Test
    fun `the battery's time left rounds as SPEC §3_6`() {
        val hour = 3_600_000L
        assertEquals(Remaining.Days(3), remaining(70 * hour))
        assertEquals(Remaining.Days(2), remaining(48 * hour))
        assertEquals(Remaining.AboutDay, remaining(30 * hour))
        assertEquals(Remaining.Hours(5), remaining(5 * hour))
        assertEquals(Remaining.Hours(23), remaining(24 * hour - 1))
        assertEquals(Remaining.UnderHour, remaining(40 * 60_000L))
    }

    @Test
    fun `the battery's bars follow the launcher's thresholds`() {
        assertEquals(7, levelBars(100))
        assertEquals(6, levelBars(82))
        assertEquals(5, levelBars(65))
        assertEquals(1, levelBars(5))
        assertEquals(0, levelBars(4))
    }

    @Test
    fun `usage lists shares of 1 percent and more, largest first`() {
        assertEquals(listOf(40.0, 12.5, 1.0), listed(listOf(1.0, 0.9, 40.0, 12.5, 0.2)) { it })
    }

    @Test
    fun `time zones by region, offsets as UTC`() {
        assertEquals(Region.EUROPE, Region.of("Europe/Warsaw"))
        assertEquals(Region.INDIAN, Region.of("Indian/Maldives"))
        assertEquals(Region.AMERICA, Region.of("America/Argentina/Buenos_Aires"))
        assertNull(Region.of("Etc/GMT+1"))
        assertNull(Region.of("US/Eastern"))
        assertEquals("UTC", offsetText(0))
        assertEquals("UTC+1", offsetText(3_600_000))
        assertEquals("UTC+5:30", offsetText(19_800_000))
        assertEquals("UTC−3:30", offsetText(-12_600_000))
        assertEquals("Buenos Aires", fallbackCity("America/Argentina/Buenos_Aires"))
    }

    @Test
    fun `the week in the language's order, schedules' days`() {
        assertEquals(Calendar.MONDAY, weekDays(polish).first())
        assertEquals(Calendar.SUNDAY, weekDays(polish).last())
        assertEquals(Calendar.SUNDAY, weekDays(american).first())
        assertEquals(DaysText.EveryDay, daysText((1..7).toSet(), polish))
        assertEquals(DaysText.Weekdays, daysText((Calendar.MONDAY..Calendar.FRIDAY).toSet(), polish))
        assertEquals(DaysText.Listed(listOf(Calendar.SATURDAY, Calendar.SUNDAY)), daysText(setOf(Calendar.SUNDAY, Calendar.SATURDAY), polish))
        assertEquals(DaysText.Listed(listOf(Calendar.SUNDAY, Calendar.SATURDAY)), daysText(setOf(Calendar.SUNDAY, Calendar.SATURDAY), american))
    }

    @Test
    fun `a new schedule takes the first free number from 2`() {
        val name = { n: Int -> "Harmonogram $n" }
        assertEquals(2, newScheduleNumber(listOf("Sen"), name))
        assertEquals(3, newScheduleNumber(listOf("Sen", "Harmonogram 2"), name))
        assertEquals(2, newScheduleNumber(listOf("Harmonogram 3"), name))
    }
}
