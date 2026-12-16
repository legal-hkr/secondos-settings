package sh.hnet.watch.settings.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import sh.hnet.watch.settings.SettingsApplication
import sh.hnet.watch.settings.system.ZenControl

/**
 * Settings' own Do not disturb schedules (owner's D19 A, 16 Dec 2026): Android 11 leaves an app's rules to the app (`ZenControl`), so Settings switches them at their hours. A run sets every schedule's state now and one exact alarm for the next start or end, as Android's own schedule provider does for "Sen". Runs after every change of a schedule, at the alarm, after a restart and when the time or the time zone changes ([ZenScheduleReceiver]).
 */
class ZenScheduler(private val context: Context, private val control: ZenControl) {
    private val alarms: AlarmManager = context.getSystemService(AlarmManager::class.java)

    /** Binder calls: off the main thread, except in the receiver (a few rules, short). One run at a time: the receiver and a change in the app may meet, and the later run must set the alarm (review). */
    @Synchronized
    fun run() {
        val now = System.currentTimeMillis()
        val next = control.runOwn(now)
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(ACTION_RUN).setClass(context, ZenScheduleReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarms.cancel(alarm)
        if (next <= now) return
        // While idle too: a schedule starts on time with the screen off. Exact alarms ask for a grant from API 31 (none on Android 11); without it, as close as Android allows
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        }
    }

    companion object {
        /** The alarm's own action (the receiver isn't exported: only this app's alarm sends it). */
        const val ACTION_RUN = "sh.hnet.watch.settings.action.RUN_ZEN_SCHEDULES"
    }
}

/** A schedule's start or end, a restart, a new time or time zone: the schedules run again. */
class ZenScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ZenScheduler.ACTION_RUN, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED ->
                (context.applicationContext as SettingsApplication).zenScheduler.run()
        }
    }
}
