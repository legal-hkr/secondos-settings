package sh.hnet.watch.settings.system

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IDeviceIdleController
import android.os.ServiceManager
import android.service.notification.NotificationListenerService

/** Special access managed by an app op (SPEC §3.5, LOGIKA-3 §3): the permission an app declares to appear, and its op. */
enum class OpAccess(val permission: String, val op: String) {
    WRITE_SETTINGS(Manifest.permission.WRITE_SETTINGS, AppOpsManager.OPSTR_WRITE_SETTINGS),
    OVERLAY(Manifest.permission.SYSTEM_ALERT_WINDOW, AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW),
    USAGE(Manifest.permission.PACKAGE_USAGE_STATS, AppOpsManager.OPSTR_GET_USAGE_STATS),
    INSTALL(Manifest.permission.REQUEST_INSTALL_PACKAGES, AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES),
    ALL_FILES(Manifest.permission.MANAGE_EXTERNAL_STORAGE, AppOpsManager.OPSTR_MANAGE_EXTERNAL_STORAGE),
}

/** A notification listener: its component, whether it may read notifications, and whether Settings may change that. */
data class Listener(val component: ComponentName, val granted: Boolean, val fixed: Boolean)

/**
 * Special access (LOGIKA-3 §3), as AOSP's Settings grant it: notification listeners and Do not disturb access (only the system uid may grant them, `NotificationManagerService.checkCallerIsSystemOrShell`), the battery optimization whitelist (hidden `IDeviceIdleController`, `DEVICE_POWER`), and the app-op rows (`AppStateAppOpsBridge`). Call off the main thread.
 */
class AccessControl(private val context: Context) {
    private val packages: PackageManager get() = context.packageManager
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val ops = context.getSystemService(AppOpsManager::class.java)
    private val deviceIdle: IDeviceIdleController? get() = IDeviceIdleController.Stub.asInterface(ServiceManager.getService(Context.DEVICE_IDLE_CONTROLLER))

    /** Every notification listener service; the launcher's own is fixed on: it is the watch's notification UI (SPEC §3.5). */
    fun listeners(): List<Listener> = packages.queryIntentServices(Intent(NotificationListenerService.SERVICE_INTERFACE), PackageManager.MATCH_DISABLED_COMPONENTS)
        .map { it.serviceInfo }
        .filter { it.permission == Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE }
        .map { service ->
            val component = ComponentName(service.packageName, service.name)
            Listener(component, notifications.isNotificationListenerAccessGranted(component), service.packageName == LAUNCHER)
        }

    /** Grants or takes notification access; taking it also removes the app's Do not disturb rules unless it has Do not disturb access of its own (AOSP's `NotificationAccessDetails`). */
    fun setListener(component: ComponentName, granted: Boolean) {
        notifications.setNotificationListenerAccessGranted(component, granted)
        if (!granted && !notifications.isNotificationPolicyAccessGrantedForPackage(component.packageName)) notifications.removeAutomaticZenRules(component.packageName)
    }

    /** Apps that declare `ACCESS_NOTIFICATION_POLICY` (without Android and Settings). */
    fun dndApps(): List<String> = declaring(Manifest.permission.ACCESS_NOTIFICATION_POLICY)

    fun dndGranted(packageName: String): Boolean = notifications.isNotificationPolicyAccessGrantedForPackage(packageName)

    /** An app with notification access has Do not disturb access through it (`ConditionProviders`): shown on and fixed, as AOSP. */
    fun dndFixed(packageName: String): Boolean = listeners().any { it.granted && it.component.packageName == packageName }

    /** Grants or takes Do not disturb access; taking it removes the app's rules (AOSP's `ZenAccessController.deleteRules`). */
    fun setDnd(packageName: String, granted: Boolean) {
        if (!granted) notifications.removeAutomaticZenRules(packageName)
        notifications.setNotificationPolicyAccessGranted(packageName, granted)
    }

    /** Apps the battery optimization never limits: the user's choice and the system's (the latter fixed, `platform.xml`). */
    fun unoptimized(): Set<String> = remote("getFullPowerWhitelist") { deviceIdle?.fullPowerWhitelist?.toSet() }.orEmpty()

    fun unoptimizedBySystem(): Set<String> = remote("getSystemPowerWhitelist") { deviceIdle?.systemPowerWhitelist?.toSet() }.orEmpty()

    /** Exempts an app from battery optimization or limits it again; exempting also lets it run in the background, as AOSP's `HighPowerDetail` (`BatteryUtils.setForceAppStandby`). */
    fun setUnoptimized(packageName: String, unoptimized: Boolean) {
        val idle = deviceIdle ?: return
        if (unoptimized) {
            val info = try {
                packages.getApplicationInfo(packageName, 0)
            } catch (_: PackageManager.NameNotFoundException) {
                return
            }
            if (info.targetSdkVersion < Build.VERSION_CODES.O) ops.setMode(AppOpsManager.OPSTR_RUN_IN_BACKGROUND, info.uid, packageName, AppOpsManager.MODE_ALLOWED)
            ops.setMode(AppOpsManager.OPSTR_RUN_ANY_IN_BACKGROUND, info.uid, packageName, AppOpsManager.MODE_ALLOWED)
            remote("addPowerSaveWhitelistApp") { idle.addPowerSaveWhitelistApp(packageName) }
        } else {
            remote("removePowerSaveWhitelistApp") { idle.removePowerSaveWhitelistApp(packageName) }
        }
    }

    /** Apps that declare [access]'s permission (without Android and Settings). */
    fun apps(access: OpAccess): List<String> = declaring(access.permission)

    /** Allowed as AOSP counts it: the op allowed, or at its default with the permission granted (the image's apps get some at install). */
    fun allowed(access: OpAccess, packageName: String): Boolean {
        val uid = uid(packageName) ?: return false
        return when (ops.unsafeCheckOpRaw(access.op, uid, packageName)) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> packages.checkPermission(access.permission, packageName) == PackageManager.PERMISSION_GRANTED
            else -> false
        }
    }

    /** Allows or denies [access]: the op allowed, or errored (usage access: ignored), as AOSP; an app no longer allowed to install is stopped (AOSP's `ExternalSourcesDetails`). */
    fun setAllowed(access: OpAccess, packageName: String, allowed: Boolean) {
        val uid = uid(packageName) ?: return
        val denied = if (access == OpAccess.USAGE) AppOpsManager.MODE_IGNORED else AppOpsManager.MODE_ERRORED
        ops.setMode(access.op, uid, packageName, if (allowed) AppOpsManager.MODE_ALLOWED else denied)
        if (!allowed && access == OpAccess.INSTALL) context.getSystemService(android.app.ActivityManager::class.java).killUid(uid, "Install unknown apps disallowed")
    }

    private fun declaring(permission: String): List<String> = packages.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        .filter { it.requestedPermissions?.contains(permission) == true }
        .map { it.packageName }
        .filter { it != "android" && it != context.packageName }

    private fun uid(packageName: String): Int? = try {
        packages.getApplicationInfo(packageName, 0).uid
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private companion object {
        const val LAUNCHER = "sh.hnet.watch.launcher"
    }
}
