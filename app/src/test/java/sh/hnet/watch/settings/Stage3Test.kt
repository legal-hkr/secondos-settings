package sh.hnet.watch.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.watch.settings.system.OpAccess
import sh.hnet.watch.settings.system.PermissionControl

class Stage3Test {
    private fun screen(action: String, packageName: String? = null, group: String? = null) = destinationFor(action, false, packageName, group = group)

    @Test
    fun `apps, storage and an app's page, with or without the app`() {
        assertEquals(Destination.Screen(Route.Apps), screen("android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS"))
        assertEquals(Destination.Screen(Route.AppInfo("org.example")), screen("android.settings.APPLICATION_DETAILS_SETTINGS", "org.example"))
        assertEquals(Destination.Screen(Route.Apps), screen("android.settings.APPLICATION_DETAILS_SETTINGS"))
        assertEquals(Destination.Screen(Route.Storage), screen("android.settings.INTERNAL_STORAGE_SETTINGS"))
        assertEquals(Destination.Screen(Route.Storage), screen("android.intent.action.MANAGE_PACKAGE_STORAGE"))
    }

    @Test
    fun `special access lists, and one app's switch when an app names itself`() {
        assertEquals(Destination.Screen(Route.Listeners), screen("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        assertEquals(Destination.Screen(Route.DndAccess), screen("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", "org.example"))
        assertEquals(Destination.Screen(Route.OpAccessApps(OpAccess.OVERLAY)), screen("android.settings.action.MANAGE_OVERLAY_PERMISSION", "org.example"))
        assertEquals(Destination.Screen(Route.OpAccessApp(OpAccess.INSTALL, "org.example")), screen("android.settings.MANAGE_UNKNOWN_APP_SOURCES", "org.example"))
        assertEquals(Destination.Screen(Route.OpAccessApps(OpAccess.USAGE)), screen("android.settings.USAGE_ACCESS_SETTINGS"))
        assertEquals(Destination.Screen(Route.OpAccessApp(OpAccess.ALL_FILES, "org.example")), screen("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", "org.example"))
        assertEquals(Destination.Screen(Route.BatterySaver), screen(BATTERY_SAVER_SCHEDULE_ACTION))
    }

    @Test
    fun `permission pages from a permission request and its notifications`() {
        val location = PermissionControl.LOCATION
        assertEquals(Destination.Screen(Route.AppPermission("org.example", location)), screen("android.intent.action.MANAGE_APP_PERMISSION", "org.example", location))
        assertEquals(Destination.Screen(Route.AppPermissions("org.example")), screen("android.intent.action.MANAGE_APP_PERMISSION", "org.example"))
        assertEquals(Destination.Screen(Route.PermissionApps(location)), screen("android.intent.action.MANAGE_PERMISSION_APPS", group = location))
        assertEquals(Destination.Screen(Route.Permissions), screen("android.intent.action.MANAGE_PERMISSION_APPS"))
        assertEquals(Destination.Screen(Route.AppPermissions("org.example")), screen("android.intent.action.AUTO_REVOKE_PERMISSIONS", "org.example"))
    }

    @Test
    fun `the manifest answers the app pages' actions, never the permission manager's`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        APP_ACCESS_ACTIONS.forEach { assertTrue(it, "<action android:name=\"$it\" />" in manifest) }
        // Android allows exactly one permission manager: declaring it would stop the system from starting
        assertTrue("android.intent.action.MANAGE_PERMISSIONS\"" !in manifest)
    }

    @Test
    fun `permissions grouped as PermissionController groups them`() {
        val table = PermissionControl.PLATFORM_PERMISSIONS
        assertEquals(PermissionControl.LOCATION, table["android.permission.ACCESS_BACKGROUND_LOCATION"])
        assertEquals("android.permission-group.CALL_LOG", table["android.permission.PROCESS_OUTGOING_CALLS"])
        assertEquals(PermissionControl.MICROPHONE, table["android.permission.RECORD_AUDIO"])
        assertEquals(11, PermissionControl.GROUPS.size)
        assertEquals("android.permission-group.CONTACTS", PermissionControl.GROUPS.first())
    }
}
