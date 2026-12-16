package sh.hnet.watch.settings.system

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Process

/** An app that used location lately (SPEC §3.7): its package and when its last request ended (wall time, ms). */
data class RecentLocation(val packageName: String, val time: Long)

/**
 * Location (LOGIKA-3 §5): the switch (`setLocationEnabledForUser`, system API, `WRITE_SECURE_SETTINGS`) and the apps that asked for it in the last 24 h, as AOSP's `RecentLocationApps`: the location request ops, without Android itself and without apps whose location permission isn't the user's concern (`USER_SENSITIVE_*` flags clear, e.g. the location provider). Call off the main thread.
 */
class LocationControl(private val context: Context) {
    private val location = context.getSystemService(LocationManager::class.java)
    private val ops = context.getSystemService(AppOpsManager::class.java)
    private val packages: PackageManager get() = context.packageManager

    val enabled: Boolean get() = location.isLocationEnabled

    fun setEnabled(enabled: Boolean) {
        location.setLocationEnabledForUser(enabled, context.user)
    }

    /** Apps with a location request running or ended within the last 24 h, the latest first. */
    fun recent(now: Long): List<RecentLocation> {
        val cutoff = now - DAY_MS
        return ops.getPackagesForOps(REQUEST_OPS).orEmpty().mapNotNull { pkg ->
            if (pkg.uid == Process.SYSTEM_UID && pkg.packageName == "android") return@mapNotNull null
            if (!userSensitive(pkg.packageName)) return@mapNotNull null
            val latest = pkg.ops.mapNotNull { entry ->
                val last = entry.getLastAccessTime(AppOpsManager.OP_FLAGS_ALL_TRUSTED)
                when {
                    entry.isRunning -> now
                    last >= cutoff -> last + entry.getLastDuration(AppOpsManager.OP_FLAGS_ALL_TRUSTED).coerceAtLeast(0)
                    else -> null
                }
            }.maxOrNull() ?: return@mapNotNull null
            RecentLocation(pkg.packageName, latest)
        }.sortedByDescending { it.time }
    }

    /** AOSP's filter: every location permission, granted or not, marked user-sensitive in that state. */
    private fun userSensitive(packageName: String): Boolean = LOCATION_PERMISSIONS.all { permission ->
        val flags = try {
            packages.getPermissionFlags(permission, packageName, context.user)
        } catch (_: IllegalArgumentException) {
            return@all true
        }
        val granted = packages.checkPermission(permission, packageName) == PackageManager.PERMISSION_GRANTED
        val sensitive = if (granted) PackageManager.FLAG_PERMISSION_USER_SENSITIVE_WHEN_GRANTED else PackageManager.FLAG_PERMISSION_USER_SENSITIVE_WHEN_DENIED
        flags and sensitive != 0
    }

    private companion object {
        const val DAY_MS = 24 * 60 * 60 * 1000L
        val REQUEST_OPS = intArrayOf(AppOpsManager.OP_MONITOR_LOCATION, AppOpsManager.OP_MONITOR_HIGH_POWER_LOCATION)
        val LOCATION_PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}
