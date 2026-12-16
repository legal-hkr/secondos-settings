package sh.hnet.watch.settings.os

import androidx.annotation.StringRes
import kotlin.math.abs
import sh.hnet.watch.settings.R

/** The time zone regions (SPEC §3.8): the zone id's prefix and its name, in this order. */
enum class Region(val prefix: String, @StringRes val label: Int) {
    AFRICA("Africa", R.string.region_africa),
    AMERICA("America", R.string.region_america),
    ANTARCTICA("Antarctica", R.string.region_antarctica),
    ARCTIC("Arctic", R.string.region_arctic),
    ATLANTIC("Atlantic", R.string.region_atlantic),
    AUSTRALIA("Australia", R.string.region_australia),
    ASIA("Asia", R.string.region_asia),
    EUROPE("Europe", R.string.region_europe),
    INDIAN("Indian", R.string.region_indian),
    PACIFIC("Pacific", R.string.region_pacific),
    ;

    companion object {
        fun of(zoneId: String): Region? = entries.firstOrNull { zoneId.startsWith(it.prefix + "/") }
    }
}

/** "UTC", "UTC+1", "UTC+5:30", "UTC−3" (a typographic minus) for an offset in ms. */
fun offsetText(offsetMs: Int): String {
    if (offsetMs == 0) return "UTC"
    val minutes = abs(offsetMs) / 60_000
    val sign = if (offsetMs > 0) "+" else "−"
    val rest = minutes % 60
    return "UTC$sign${minutes / 60}" + if (rest != 0) ":%02d".format(rest) else ""
}

/** A zone's last part as a fallback name: "America/Argentina/Buenos_Aires" gives "Buenos Aires". */
fun fallbackCity(zoneId: String): String = zoneId.substringAfterLast('/').replace('_', ' ')
