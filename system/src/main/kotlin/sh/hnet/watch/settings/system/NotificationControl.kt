package sh.hnet.watch.settings.system

import android.app.INotificationManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.ServiceManager

/** One of an app's notification channels (SPEC §3.4.3): on while its importance isn't "none"; [bypassDnd]: it comes through Do not disturb. */
data class Channel(val id: String, val name: String, val on: Boolean, val bypassDnd: Boolean)

/**
 * Other apps' notifications (LOGIKA-2 §3): their channels, switching an app or a channel, letting an app through Do not disturb. `INotificationManager` (hidden), whose "for package" methods ask for `STATUS_BAR_SERVICE` (signature: the platform key).
 */
class NotificationControl {
    private val service: INotificationManager? by lazy { ServiceManager.getService(Context.NOTIFICATION_SERVICE)?.let(INotificationManager.Stub::asInterface) }

    /** An app's channels (not the deleted ones). */
    fun channels(packageName: String, uid: Int): List<Channel> = raw(packageName, uid).map { Channel(it.id, it.name?.toString() ?: it.id, it.importance != NotificationManager.IMPORTANCE_NONE, it.canBypassDnd()) }

    fun appOn(packageName: String, uid: Int): Boolean = remote("areNotificationsEnabledForPackage") { service?.areNotificationsEnabledForPackage(packageName, uid) } ?: true

    fun setAppOn(packageName: String, uid: Int, on: Boolean) {
        remote("setNotificationsEnabledForPackage") { service?.setNotificationsEnabledForPackage(packageName, uid, on) }
    }

    /** A channel on (its importance as the app created it) or off (none), as the user's choice (locked, as AOSP's Settings). */
    fun setChannelOn(packageName: String, uid: Int, id: String, on: Boolean) {
        val channel = raw(packageName, uid).firstOrNull { it.id == id } ?: return
        channel.importance = if (on) channel.originalImportance.takeIf { it > NotificationManager.IMPORTANCE_NONE } ?: NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_NONE
        channel.lockFields(NotificationChannel.USER_LOCKED_IMPORTANCE)
        update(packageName, uid, channel)
    }

    /** Whether every channel of the app comes through Do not disturb (the exceptions, SPEC §3.4.2: as AOSP's Settings, by channel). */
    fun setBypassDnd(packageName: String, uid: Int, on: Boolean) {
        raw(packageName, uid).forEach { channel ->
            channel.setBypassDnd(on)
            channel.lockFields(NotificationChannel.USER_LOCKED_PRIORITY)
            update(packageName, uid, channel)
        }
    }

    private fun raw(packageName: String, uid: Int): List<NotificationChannel> =
        remote("getNotificationChannelsForPackage") { service?.getNotificationChannelsForPackage(packageName, uid, false) }?.list?.filterIsInstance<NotificationChannel>().orEmpty()

    /** The app may have deleted the channel since it was read: then Android refuses it, and nothing changes. */
    private fun update(packageName: String, uid: Int, channel: NotificationChannel) {
        try {
            remote("updateNotificationChannelForPackage") { service?.updateNotificationChannelForPackage(packageName, uid, channel) }
        } catch (e: IllegalArgumentException) {
            logFailure("updateNotificationChannelForPackage", e)
        }
    }
}
