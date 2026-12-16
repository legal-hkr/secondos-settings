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
 * The apps Settings lists (SPEC §3.4, §3.6): the ones the user sees in the launcher's list, by name in the language's order (Polish collation for Polish). System components without a launcher entry (Android, SystemUI) are left out: their notifications aren't the user's to switch off. Call off the main thread.
 */
class AppCatalog(private val context: Context) {
    private val packages: PackageManager get() = context.packageManager

    fun launchable(locale: Locale): List<App> {
        val collator = Collator.getInstance(locale)
        return packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map(::app)
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /** The app of [uid] (battery usage): its first package's name, or null for no app. */
    fun byUid(uid: Int): App? {
        if (uid < Process.FIRST_APPLICATION_UID) return null
        val name = packages.getPackagesForUid(uid)?.firstOrNull() ?: return null
        return find(name)
    }

    fun find(packageName: String): App? = try {
        app(packages.getApplicationInfo(packageName, 0))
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
