package sh.hnet.watch.settings.system

import android.content.Context
import android.os.BatteryStats
import android.os.Bundle
import android.os.Process
import android.os.ServiceManager
import android.os.UserManager
import com.android.internal.app.IBatteryStats
import com.android.internal.os.BatterySipper
import com.android.internal.os.BatteryStatsHelper

/** A point of the battery's history: when (wall clock, ms), the level (%); [joined]: false where the line starts anew (after the watch was off). */
data class LevelPoint(val time: Long, val level: Int, val joined: Boolean = true)

/** A share of the battery since the last charge (SPEC §3.6): the screen, an app (its uid and packages) or the system. */
sealed interface Usage {
    val percent: Double

    data class Screen(override val percent: Double) : Usage
    data class App(val uid: Int, val packages: List<String>, override val percent: Double) : Usage
    data class System(override val percent: Double) : Usage
}

/**
 * The system's battery statistics (LOGIKA-2 §4, owner's D17), as AOSP's Settings 11 reads them: the estimate from `IBatteryStats`, the history and the usage from `BatteryStatsHelper` (hidden, `BATTERY_STATS`). Heavy: call off the main thread.
 */
class BatteryControl(private val context: Context) {
    private val service: IBatteryStats? by lazy { ServiceManager.getService(BatteryStats.SERVICE_NAME)?.let(IBatteryStats.Stub::asInterface) }

    /** Time left on the battery (ms) by the recent discharge, or null without an estimate. */
    fun remaining(): Long? = remote("computeBatteryTimeRemaining") { service?.computeBatteryTimeRemaining() }?.takeIf { it > 0 }

    /**
     * The level's history since [since] (wall clock), oldest first: a point at each change of level. History times are the stats' own clock, which restarts with each boot; as AOSP's Settings (`BatteryInfo.parse`), they become wall clock from the history's time marks (`CMD_CURRENT_TIME`, `CMD_RESET`), and a boot (`CMD_START`) starts the line anew.
     */
    fun history(since: Long): List<LevelPoint> {
        val stats = helper().stats
        val points = ArrayList<LevelPoint>()
        val item = BatteryStats.HistoryItem()
        if (stats.startIteratingHistoryLocked()) {
            try {
                var wallAnchor = -1L
                var timeAnchor = 0L
                var last = -1
                var joined = false
                while (stats.getNextHistoryLocked(item)) {
                    when {
                        item.cmd == BatteryStats.HistoryItem.CMD_CURRENT_TIME || item.cmd == BatteryStats.HistoryItem.CMD_RESET -> {
                            wallAnchor = item.currentTime
                            timeAnchor = item.time
                        }
                        item.cmd == BatteryStats.HistoryItem.CMD_START -> {
                            // A boot: no time until its mark, and a new line
                            wallAnchor = -1L
                            joined = false
                            last = -1
                        }
                        item.isDeltaData && wallAnchor >= 0 -> {
                            val level = item.batteryLevel.toInt()
                            val time = wallAnchor + (item.time - timeAnchor)
                            if (time >= since && level != last) {
                                points += LevelPoint(time, level, joined)
                                last = level
                                joined = true
                            }
                        }
                    }
                }
            } finally {
                stats.finishIteratingHistoryLocked()
            }
        }
        return points
    }

    /** The shares since the last charge: the screen, each app, the rest as the system. */
    fun usage(): List<Usage> {
        val helper = helper()
        helper.refreshStats(BatteryStats.STATS_SINCE_CHARGED, context.getSystemService(UserManager::class.java).userProfiles)
        // Over- and unaccounted are corrections (computed against drained), not use: out of the total, as AOSP's Settings (BatteryUtils)
        val sippers = helper.usageList.orEmpty().filter { it.drainType != BatterySipper.DrainType.OVERCOUNTED && it.drainType != BatterySipper.DrainType.UNACCOUNTED }
        val total = sippers.sumOf { it.totalPowerMah }.takeIf { it > 0 } ?: return emptyList()
        var system = 0.0
        val result = ArrayList<Usage>()
        for (sipper in sippers) {
            val percent = sipper.totalPowerMah / total * 100
            when {
                sipper.drainType == BatterySipper.DrainType.SCREEN -> result += Usage.Screen(percent)
                sipper.drainType == BatterySipper.DrainType.APP && sipper.uid >= Process.FIRST_APPLICATION_UID -> result += Usage.App(sipper.uid, sipper.packages?.toList().orEmpty(), percent)
                else -> system += percent
            }
        }
        result += Usage.System(system)
        return result
    }

    private fun helper() = BatteryStatsHelper(context, true).apply { create(null as Bundle?) }
}
