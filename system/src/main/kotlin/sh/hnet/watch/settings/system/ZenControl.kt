package sh.hnet.watch.settings.system

import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.Condition
import android.service.notification.ZenModeConfig

/** A Do not disturb schedule (SPEC §3.4.2): its rule's id, name, on/off, start and end (minutes of the day), days (`Calendar.SUNDAY` …). */
data class Schedule(val id: String, val name: String, val enabled: Boolean, val start: Int, val end: Int, val days: Set<Int>)

/**
 * Do not disturb (LOGIKA-2 §3): the switch, the schedules, alarms always through.
 *
 * - Access: `MANAGE_NOTIFICATIONS` (signature, the platform key) passes `NotificationManagerService.enforcePolicyAccess` on every watch, not only on one whose first boot granted `config_defaultDndAccessPackages`; it also lets Settings manage Android's own rules.
 * - Schedules are `AutomaticZenRule`s with a schedule condition id (`ZenModeConfig`, hidden): Android's own "Sleeping"/"Sen" (`EVERY_NIGHT_DEFAULT_RULE`, named by Android in the system's language), which Android's schedule provider runs, and those Settings adds. Android 11 takes an app's rule only with a [configActivity] of the app's own (`ZenModeHelper.addAutomaticZenRule`) and then leaves it to the app: the schedule provider skips rules with a configuration activity (`ZenModeConditions.evaluateRule`; owner's test, 16 Dec 2026: "Harmonogram 2" never started). AOSP's Settings escaped this only by running as the system uid. Settings runs its own ([runOwn], owner's D19 A: least privilege): it sets each rule's state with `setAutomaticZenRuleState`, from the hours Android's own provider computes with (`ScheduleCalendar`).
 * - Every call is guarded: a refusal is logged and gives null or nothing.
 */
class ZenControl(private val context: Context, private val configActivity: ComponentName) {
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

    /** The schedules: Android's own and Settings', the ones with a schedule condition (not the calendar's "Event"). */
    fun schedules(): List<Schedule> = allowed("getAutomaticZenRules") {
        notifications.automaticZenRules.orEmpty().mapNotNull { (id, rule) ->
            if (rule.packageName != context.packageName && rule.packageName != ZenModeConfig.SYSTEM_AUTHORITY) return@mapNotNull null
            val info = ZenModeConfig.tryParseScheduleConditionId(rule.conditionId) ?: return@mapNotNull null
            Schedule(id, rule.name.orEmpty(), rule.isEnabled, info.startHour * 60 + info.startMinute, info.endHour * 60 + info.endMinute, info.days?.toSet().orEmpty())
        }
    }.orEmpty()

    /** A new schedule of Settings'; its id, or null when Android refused it. */
    fun add(schedule: Schedule): String? = allowed("addAutomaticZenRule") {
        notifications.addAutomaticZenRule(
            AutomaticZenRule(
                schedule.name,
                ZenModeConfig.getScheduleConditionProvider(),
                configActivity,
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

    /**
     * Runs Settings' own schedules at [now]: each enabled one on or off by its hours (a rule changed or just enabled has no state until set: `ZenModeHelper.populateZenRule` clears it). Gives the next time one of them changes, 0 for none.
     */
    fun runOwn(now: Long): Long = allowed("setAutomaticZenRuleState") {
        var next = 0L
        notifications.automaticZenRules.orEmpty().forEach { (id, rule) ->
            if (rule.packageName != context.packageName || !rule.isEnabled) return@forEach
            // The process's time zone: Android updates it on every change, and a calendar is made for each run
            val calendar = ZenModeConfig.toScheduleCalendar(rule.conditionId) ?: return@forEach
            val active = calendar.isInSchedule(now)
            notifications.setAutomaticZenRuleState(id, Condition(rule.conditionId, rule.name.orEmpty(), if (active) Condition.STATE_TRUE else Condition.STATE_FALSE))
            val change = calendar.getNextChangeTime(now)
            if (change > now && (next == 0L || change < next)) next = change
        }
        next
    } ?: 0L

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
