package sh.hnet.watch.settings.system

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.Context
import android.service.notification.ZenModeConfig

/** A Do not disturb schedule (SPEC §3.4.2): its rule's id, name, on/off, start and end (minutes of the day), days (`Calendar.SUNDAY` …). */
data class Schedule(val id: String, val name: String, val enabled: Boolean, val start: Int, val end: Int, val days: Set<Int>)

/**
 * Do not disturb (LOGIKA-2 §3): the switch, the schedules, alarms always through.
 *
 * - Access: `MANAGE_NOTIFICATIONS` (signature, the platform key) passes `NotificationManagerService.enforcePolicyAccess`; it also lets Settings manage Android's own rules.
 * - Schedules are `AutomaticZenRule`s owned by Android's schedule provider (`ZenModeConfig.getScheduleConditionProvider()`, hidden), as AOSP's Settings make them (`ZenRuleSelectionDialog.defaultNewSchedule`): made by the system uid, a rule takes its owner's package, `android` (`NotificationManagerService.addAutomaticZenRule`), and with no configuration activity Android's provider runs it (`ZenModeConditions.evaluateRule`). Android's own "Sleeping"/"Sen" (`EVERY_NIGHT_DEFAULT_RULE`, named by Android in the system's language) is one of them. (Settings as its own uid ran its rules itself until the owner chose the system uid, 16 Dec 2026: Android leaves an app's rule, which must have a configuration activity, to the app.)
 * - Every call is guarded: a refusal is logged and gives null or nothing.
 */
class ZenControl(context: Context) {
    private val notifications: NotificationManager = context.getSystemService(NotificationManager::class.java)

    val on: Boolean get() = notifications.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    /** Priority only: what the exceptions let through (the launcher's quick setting does the same). */
    fun setOn(on: Boolean) {
        allowed("setInterruptionFilter") { notifications.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL) }
    }

    /** Alarms always come through (Android's default; kept so); the apps chosen come through by their channels (SPEC §3.4.2). */
    fun allowAlarms() {
        allowed("setNotificationPolicy") {
            val policy = notifications.notificationPolicy
            if (policy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0) {
                notifications.notificationPolicy = NotificationManager.Policy(
                    policy.priorityCategories or NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
                    policy.priorityCallSenders,
                    policy.priorityMessageSenders,
                    policy.suppressedVisualEffects,
                )
            }
        }
    }

    /** The schedules: Android's own and those Settings made (all of package `android`), the ones with a schedule condition (not the calendar's "Event"). */
    fun schedules(): List<Schedule> = allowed("getAutomaticZenRules") {
        notifications.automaticZenRules.orEmpty().mapNotNull { (id, rule) ->
            if (rule.packageName != ZenModeConfig.SYSTEM_AUTHORITY) return@mapNotNull null
            val info = ZenModeConfig.tryParseScheduleConditionId(rule.conditionId) ?: return@mapNotNull null
            Schedule(id, rule.name.orEmpty(), rule.isEnabled, info.startHour * 60 + info.startMinute, info.endHour * 60 + info.endMinute, info.days?.toSet().orEmpty())
        }
    }.orEmpty()

    /** A new schedule, run by Android; its id, or null when Android refused it. */
    fun add(schedule: Schedule): String? = allowed("addAutomaticZenRule") {
        notifications.addAutomaticZenRule(
            AutomaticZenRule(
                schedule.name,
                ZenModeConfig.getScheduleConditionProvider(),
                null,
                ZenModeConfig.toScheduleConditionId(scheduleInfo(ZenModeConfig.ScheduleInfo(), schedule)),
                null,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                schedule.enabled,
            ),
        )
    }

    /** Changes a schedule's switch, hours and days; the rule keeps the rest (Android's "Sen" ends at the next alarm). */
    fun update(schedule: Schedule) {
        allowed("updateAutomaticZenRule") {
            val rule = notifications.getAutomaticZenRule(schedule.id) ?: return@allowed
            val info = ZenModeConfig.tryParseScheduleConditionId(rule.conditionId) ?: ZenModeConfig.ScheduleInfo()
            rule.conditionId = ZenModeConfig.toScheduleConditionId(scheduleInfo(info, schedule))
            rule.isEnabled = schedule.enabled
            notifications.updateAutomaticZenRule(schedule.id, rule)
        }
    }

    fun remove(id: String) {
        allowed("removeAutomaticZenRule") { notifications.removeAutomaticZenRule(id) }
    }

    private fun scheduleInfo(info: ZenModeConfig.ScheduleInfo, schedule: Schedule) = info.apply {
        days = schedule.days.sorted().toIntArray()
        startHour = schedule.start / 60
        startMinute = schedule.start % 60
        endHour = schedule.end / 60
        endMinute = schedule.end % 60
    }

    private inline fun <T> allowed(what: String, call: () -> T): T? = try {
        call()
    } catch (e: SecurityException) {
        logFailure(what, e)
        null
    } catch (e: IllegalArgumentException) {
        logFailure(what, e)
        null
    }
}
