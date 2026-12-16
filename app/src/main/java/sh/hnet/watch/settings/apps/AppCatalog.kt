package sh.hnet.watch.settings.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Process
import java.text.Collator
import java.util.Locale

/** An app as Settings lists it: its package, uid and name. */
data class App(val packageName: String, val uid: Int, val label: String)

/**
 * The apps Settings lists (SPEC §3.4, §3.5, §3.6), by name in the language's order (Polish collation for Polish): for notifications the ones the user sees in the launcher's list (system components without a launcher entry aren't the user's to switch off), for the apps list also those the user installed ([listed]). Call off the main thread.
 */
class AppCatalog(private val context: Context) {
    private val packages: PackageManager get() = context.packageManager

    fun launchable(locale: Locale): List<App> = sorted(launcherApps().filter { it.packageName != context.packageName }.map(::app), locale)

    /**
     * The apps list (SPEC §3.5; owner's D25 A, as AOSP's "All apps", `ApplicationsState.FILTER_DOWNLOADED_AND_LAUNCHER`): apps with a launcher entry, the home app, and every app the user installed or updated; with [showSystem] every package. Never resource overlays, mainline modules Android hides ([hidden]), or apps someone other than the user disabled.
     */
    fun listed(locale: Locale, showSystem: Boolean, hidden: Set<String>): List<App> {
        val launcher = launcherApps().map { it.packageName }.toSet() + listOfNotNull(home())
        return sorted(
            packages.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS).filter { info ->
                val userApp = info.flags and ApplicationInfo.FLAG_SYSTEM == 0 || info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                !info.isResourceOverlay && info.packageName !in hidden && disabledOnlyByUser(info) && (showSystem || userApp || info.packageName in launcher)
            }.map(::app),
            locale,
        )
    }

    // Disabled apps too (MATCH_DISABLED_COMPONENTS): a disabled app stays in the list, to be enabled again
    private fun launcherApps(): List<ApplicationInfo> = packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_DISABLED_COMPONENTS)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }

    private fun home(): String? = packages.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName

    private fun disabledOnlyByUser(info: ApplicationInfo): Boolean =
        info.enabled || packages.getApplicationEnabledSetting(info.packageName) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER

    private fun sorted(apps: List<App>, locale: Locale): List<App> {
        val collator = Collator.getInstance(locale)
        return apps.sortedWith { a, b -> collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.packageName.compareTo(b.packageName) }
    }

    /** The app of [uid] (battery usage): its first package's name, or null for no app. */
    fun byUid(uid: Int): App? {
        if (uid < Process.FIRST_APPLICATION_UID) return null
        val name = packages.getPackagesForUid(uid)?.firstOrNull() ?: return null
        return find(name)
    }

    fun find(packageName: String): App? = try {
        app(packages.getApplicationInfo(packageName, PackageManager.MATCH_DISABLED_COMPONENTS))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun icon(packageName: String): Drawable? = try {
        packages.getApplicationIcon(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun app(info: ApplicationInfo) = App(info.packageName, info.uid, packages.getApplicationLabel(info).toString())
}
