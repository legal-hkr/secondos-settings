package sh.hnet.watch.settings

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import sh.hnet.watch.settings.system.Grant
import sh.hnet.watch.settings.system.PermissionControl
import sh.hnet.watch.settings.ui.SettingsTheme

/**
 * One app's page opened by another app that waits for the answer (LOGIKA-3 §9): its special access, its permissions, its details – `package:` data or, for the permission pages, the package as an extra. Not single-task, unlike [SettingsActivity], so the caller gets a result ([finish]); for a permission page opened from a permission request the group and the user's choice, which the request counts as the answer (PermissionController's `ManagePermissionsActivity` extras).
 */
class AppAccessActivity : ComponentActivity() {
    private val backStack get() = viewModels<Navigation>().value.backStack

    // The page an app opened: its result depends on what the user left there
    private var root: Route? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SettingsApplication
        // PermissionController's page actions only through the alias, which only GRANT_RUNTIME_PERMISSIONS holders may start (review: by the activity's own name anyone could)
        if (intent.action in PERMISSION_ACTIONS && intent.component?.className != PERMISSIONS_ALIAS) {
            finish()
            return
        }
        val packageName = (intent.data?.takeIf { it.scheme == "package" }?.schemeSpecificPart ?: intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME) ?: intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
            ?.takeIf { app.apps.find(it) != null }
        val group = intent.getStringExtra(EXTRA_PERMISSION_GROUP_NAME)
            ?: intent.getStringExtra(EXTRA_PERMISSION_NAME)?.let { PermissionControl.PLATFORM_PERMISSIONS[it] }
        if (backStack.isEmpty()) {
            val developer = Settings.Global.getInt(contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
            val route = (destinationFor(intent.action, developer, packageName, group = group) as? Destination.Screen)?.route ?: Route.Apps
            backStack.add(route)
        }
        root = backStack.firstOrNull()
        app.platform.hideOverlays(window)
        setContent {
            SettingsTheme {
                SettingsNav(backStack = backStack, app = app, onFinish = ::finish, onPermissionChanged = { grant -> group?.let { answer(it, grant) } })
            }
        }
    }

    /**
     * A special access page answers `RESULT_OK` only when the app ends up allowed (as AOSP's `ExternalSourcesDetails`): Android's installer goes on with an install on `RESULT_OK` alone (review). Other pages answer nothing but a permission request's choice ([answer]).
     */
    override fun finish() {
        (root as? Route.OpAccessApp)?.let { page ->
            val allowed = (application as SettingsApplication).access.allowed(page.access, page.packageName)
            setResult(if (allowed) RESULT_OK else RESULT_CANCELED)
        }
        super.finish()
    }

    /** The answer a permission request reads back (`GrantPermissionsViewHandler` results): Android's page reports "don't allow" as don't-ask-again and "ask" as denied. */
    private fun answer(group: String, grant: Grant) {
        val result = when (grant) {
            Grant.ALWAYS, Grant.ALLOWED -> GRANTED_ALWAYS
            Grant.WHILE_IN_USE, Grant.ONCE -> GRANTED_FOREGROUND_ONLY
            Grant.ASK -> DENIED
            Grant.DENIED -> DENIED_DO_NOT_ASK_AGAIN
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT_PERMISSION_INTERACTED, group).putExtra(EXTRA_RESULT_PERMISSION_RESULT, result))
    }

    private companion object {
        const val PERMISSIONS_ALIAS = "sh.hnet.watch.settings.AppPermissionsActivity"
        val PERMISSION_ACTIONS = setOf("android.intent.action.MANAGE_APP_PERMISSIONS", "android.intent.action.MANAGE_APP_PERMISSION", "android.intent.action.MANAGE_PERMISSION_APPS")

        /** `Intent.EXTRA_PERMISSION_GROUP_NAME` and `EXTRA_PERMISSION_NAME` (system API on Android 11): the page shows a group; a request may name a permission of it. */
        const val EXTRA_PERMISSION_GROUP_NAME = "android.intent.extra.PERMISSION_GROUP_NAME"
        const val EXTRA_PERMISSION_NAME = "android.intent.extra.PERMISSION_NAME"
        const val EXTRA_RESULT_PERMISSION_INTERACTED = "com.android.permissioncontroller.extra.RESULT_PERMISSION_INTERACTED"
        const val EXTRA_RESULT_PERMISSION_RESULT = "com.android.permissioncontroller.extra.PERMISSION_RESULT"
        const val GRANTED_ALWAYS = 0
        const val GRANTED_FOREGROUND_ONLY = 1
        const val DENIED = 2
        const val DENIED_DO_NOT_ASK_AGAIN = 3
    }
}
