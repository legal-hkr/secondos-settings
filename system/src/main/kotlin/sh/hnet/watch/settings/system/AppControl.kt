package sh.hnet.watch.settings.system

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.usage.StorageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.IPackageDataObserver
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.VersionedPackage
import android.net.Uri
import android.os.UserHandle
import android.os.storage.StorageManager
import android.webkit.WebView
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** An app's sizes in bytes (`StorageStats`): the app itself, its data (the cache within it) and the cache. */
data class AppSizes(val app: Long, val data: Long, val cache: Long) {
    val total: Long get() = app + data
}

/** The watch's storage in bytes: its size (`/data` with `/system`, rounded as Android shows it), what is used and free. */
data class Storage(val total: Long, val free: Long) {
    val used: Long get() = total - free
}

/** What may be done to an app (SPEC §3.5, LOGIKA-3 §2), by AOSP's Settings' rules (`AppButtonsPreferenceController`). */
data class AppActions(val uninstall: Boolean, val uninstallUpdates: Boolean, val disable: Boolean, val enable: Boolean)

/**
 * Apps as Settings' app pages handle them (LOGIKA-3 §2): sizes, storage, force stop, uninstall, disable, clearing. Settings is the system uid (as AOSP's Settings): an uninstall needs no second confirmation and the restart query is its to send. Call off the main thread; Android's answers come to the callbacks on the main thread.
 */
class AppControl(private val context: Context) {
    private val packages: PackageManager get() = context.packageManager
    private val stats = context.getSystemService(StorageStatsManager::class.java)
    private val storage = context.getSystemService(StorageManager::class.java)
    private val activities = context.getSystemService(ActivityManager::class.java)

    /** The app's sizes, or null when Android can't tell (an app being installed, a volume gone). */
    fun sizes(packageName: String): AppSizes? = try {
        val s = stats.queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, context.user)
        AppSizes(s.appBytes, s.dataBytes, s.cacheBytes)
    } catch (e: PackageManager.NameNotFoundException) {
        logFailure("queryStatsForPackage", e)
        null
    } catch (e: IOException) {
        logFailure("queryStatsForPackage", e)
        null
    }

    /** Size and free space as AOSP's Settings show them (`PrivateStorageInfo`: the primary storage's size, `StorageManager.getPrimaryStorageSize`, rounded). */
    fun storage(): Storage? = try {
        Storage(storage.primaryStorageSize, stats.getFreeBytes(StorageManager.UUID_DEFAULT))
    } catch (e: IOException) {
        logFailure("getFreeBytes", e)
        null
    }

    /** Files in shared storage (pictures, downloads): AOSP counts them apart from apps and the system. */
    fun sharedBytes(): Long = try {
        stats.queryExternalStatsForUser(StorageManager.UUID_DEFAULT, context.user).totalBytes
    } catch (e: IOException) {
        logFailure("queryExternalStatsForUser", e)
        0L
    }

    /** Every installed package's info, disabled ones too. */
    fun installed(): List<ApplicationInfo> = packages.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)

    fun info(packageName: String): ApplicationInfo? = try {
        packages.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun version(packageName: String): String? = try {
        packages.getPackageInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS).versionName
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** The app's own start (its launcher activity), or null. */
    fun launchIntent(packageName: String): Intent? = packages.getLaunchIntentForPackage(packageName)

    /** Mainline modules Android hides from the user (`ModuleInfo.isHidden`): AOSP shows them nowhere. */
    fun hiddenModules(): Set<String> = packages.getInstalledModules(0).filter { it.isHidden }.mapNotNull { it.packageName }.toSet()

    /**
     * What the app page offers (AOSP's `AppButtonsPreferenceController`): uninstall for apps not in the image; for apps in it, disable or enable – never for one signed with the platform key, the home app, Android's essential components ([ESSENTIAL] and the permission controller, the installer, the WebView) or SecondOS's own apps; an updated app in the image can have its updates uninstalled.
     */
    fun actions(packageName: String): AppActions {
        val info = info(packageName) ?: return AppActions(uninstall = false, uninstallUpdates = false, disable = false, enable = false)
        val system = info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        if (!system) return AppActions(uninstall = true, uninstallUpdates = false, disable = false, enable = false)
        val updated = info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
        val protected = packageName in ESSENTIAL || packageName in requiredPackages() || platformSigned(packageName) || packageName == homePackage()
        return AppActions(uninstall = false, uninstallUpdates = updated && !protected, disable = !protected && info.enabled, enable = !protected && !info.enabled)
    }

    /**
     * Whether "Wymuś zatrzymanie" acts (AOSP's `checkForceStop`): an app not stopped can be; a stopped one is asked about with Android's ordered `QUERY_PACKAGE_RESTART`, which a component keeping it alive answers (a protected broadcast: the system uid sends it).
     */
    fun canForceStop(packageName: String, done: (Boolean) -> Unit) {
        val info = info(packageName) ?: return done(false)
        if (info.flags and ApplicationInfo.FLAG_STOPPED == 0) return done(true)
        run {
            val intent = Intent(Intent.ACTION_QUERY_PACKAGE_RESTART, Uri.fromParts("package", packageName, null))
                .putExtra(Intent.EXTRA_PACKAGES, arrayOf(packageName))
                .putExtra(Intent.EXTRA_UID, info.uid)
                .putExtra(Intent.EXTRA_USER_HANDLE, context.user.identifier)
            val result = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    done(resultCode != Activity.RESULT_CANCELED)
                }
            }
            context.sendOrderedBroadcastAsUser(intent, UserHandle.CURRENT, null, result, null, Activity.RESULT_CANCELED, null, null)
        }
    }

    /** Stops every part of the app (system API, `FORCE_STOP_PACKAGES`). */
    fun forceStop(packageName: String) {
        activities.forceStopPackage(packageName)
    }

    /**
     * Uninstalls the app, or the updates of an app in the image (it goes back to the image's version), with no confirmation of Android's (the system uid uninstalls silently, `isCallerAllowedToSilentlyUninstall`): Settings asked already. True when done.
     */
    fun uninstall(packageName: String, done: (Boolean) -> Unit) {
        val action = "$ACTION_UNINSTALLED.${requests.incrementAndGet()}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                context.unregisterReceiver(this)
                done(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE) == PackageInstaller.STATUS_SUCCESS)
            }
        }
        // Our own pending intent, sent as Settings: only a sender holding DELETE_PACKAGES (signature|privileged) gets through
        context.registerReceiver(receiver, IntentFilter(action), Manifest.permission.DELETE_PACKAGES, null)
        // Mutable (Android 11's default): the installer fills in the result
        val result = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT)
        packages.packageInstaller.uninstall(VersionedPackage(packageName, PackageManager.VERSION_CODE_HIGHEST), result.intentSender)
    }

    /** Whether the app's data may be cleared: an app (most of the image's system parts) can forbid it (`android:allowClearUserData`); Android doesn't check, AOSP's Settings does (review). */
    fun canClearData(packageName: String): Boolean = info(packageName)?.let { it.flags and ApplicationInfo.FLAG_ALLOW_CLEAR_USER_DATA != 0 } == true

    /** The app's own storage screen (`android:manageSpaceActivity`): AOSP's Settings opens it instead of clearing everything. */
    fun manageSpaceIntent(packageName: String): Intent? = info(packageName)?.manageSpaceActivityName?.let { Intent(Intent.ACTION_DEFAULT).setClassName(packageName, it) }

    /** Disables or enables an app of the image: `DISABLED_USER` and back to its default, as AOSP's Settings. */
    fun setEnabled(packageName: String, enabled: Boolean) {
        packages.setApplicationEnabledSetting(packageName, if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0)
    }

    /** Deletes the app's cache (hidden, `INTERNAL_DELETE_CACHE_FILES`: without it Android ignores the call). True when done. */
    fun clearCache(packageName: String, done: (Boolean) -> Unit) {
        packages.deleteApplicationCacheFiles(packageName, DataObserver(done))
    }

    /** Deletes all of the app's data, as after installing it (hidden, `CLEAR_APP_USER_DATA`). True when done. */
    fun clearData(packageName: String, done: (Boolean) -> Unit) {
        if (!activities.clearApplicationUserData(packageName, DataObserver(done))) done(false)
    }

    private fun platformSigned(packageName: String): Boolean = packages.checkSignatures("android", packageName) == PackageManager.SIGNATURE_MATCH

    /** The packages Android itself requires (the permission controller, the WebView), which AOSP's Settings never offer to disable. */
    private fun requiredPackages(): Set<String> = setOfNotNull(
        packages.permissionControllerPackageName,
        WebView.getCurrentWebViewPackage()?.packageName,
    )

    private fun homePackage(): String? = packages.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private companion object {
        const val ACTION_UNINSTALLED = "sh.hnet.watch.settings.action.UNINSTALLED"
        val requests = AtomicInteger()

        /** SecondOS's own apps and Android's essentials no one should switch off from a watch. */
        val ESSENTIAL = setOf(
            "sh.hnet.watch.settings",
            "sh.hnet.watch.launcher",
            "sh.hnet.watch.keyboard",
            "sh.hnet.watch.portal",
            "android",
            "com.android.systemui",
            "com.android.providers.settings",
            "com.android.shell",
            // Android's installer and uninstaller
            "com.android.packageinstaller",
        )
    }
}

/** Android's answer to clearing an app's cache or data (a hidden interface: a named class, kept by name for R8), on a binder thread. */
class DataObserver(private val onDone: (Boolean) -> Unit) : IPackageDataObserver.Stub() {
    override fun onRemoveCompleted(packageName: String?, succeeded: Boolean) {
        onDone(succeeded)
    }
}
