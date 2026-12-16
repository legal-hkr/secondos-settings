package sh.hnet.watch.settings

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import sh.hnet.watch.settings.apps.AppCatalog
import sh.hnet.watch.settings.bluetooth.BluetoothRepository
import sh.hnet.watch.settings.location.LocationState
import sh.hnet.watch.settings.notifications.ZenRepository
import sh.hnet.watch.settings.state.SystemState
import sh.hnet.watch.settings.system.AccessControl
import sh.hnet.watch.settings.system.AdbControl
import sh.hnet.watch.settings.system.AppControl
import sh.hnet.watch.settings.system.BatteryControl
import sh.hnet.watch.settings.system.BluetoothControl
import sh.hnet.watch.settings.system.LocationControl
import sh.hnet.watch.settings.system.NotificationControl
import sh.hnet.watch.settings.system.PermissionControl
import sh.hnet.watch.settings.system.PlatformControl
import sh.hnet.watch.settings.system.WifiControl
import sh.hnet.watch.settings.system.ZenControl
import sh.hnet.watch.settings.wifi.WifiRepository

/** One state per system area for every screen and dialog of the process (LOGIKA §2): followed only while something collects it. */
class SettingsApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val wifi by lazy { WifiRepository(this, WifiControl(this), scope) }
    val bluetooth by lazy { BluetoothRepository(this, BluetoothControl(this), scope) }
    val system by lazy { SystemState(this, scope) }
    val adb by lazy { AdbControl(this) }
    val platform by lazy { PlatformControl(this) }
    val apps by lazy { AppCatalog(this) }
    val notifications by lazy { NotificationControl() }
    val zen by lazy { ZenControl(this) }
    val battery by lazy { BatteryControl(this) }
    val zenState by lazy { ZenRepository(this, zen, scope) }
    val appControl by lazy { AppControl(this) }
    val permissions by lazy { PermissionControl(this) }
    val access by lazy { AccessControl(this) }
    val location by lazy { LocationControl(this) }
    val locationState by lazy { LocationState(this, location, scope) }
}
