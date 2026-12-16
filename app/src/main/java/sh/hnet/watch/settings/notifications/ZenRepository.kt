package sh.hnet.watch.settings.notifications

import android.app.NotificationManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.hnet.watch.settings.R
import sh.hnet.watch.settings.state.broadcasts
import sh.hnet.watch.settings.system.Schedule
import sh.hnet.watch.settings.system.ZenControl

/**
 * Do not disturb's state (SPEC §3.4.2): on or off (Android's broadcast, read again whenever a screen starts following it, so the launcher's quick setting or a schedule shows at once), and the schedules. The rules change only through here (and Android's own schedule turning on), so they are read again after each change and when a screen asks; after each change Settings' own schedules run again ([ZenScheduler]). Writes run one at a time, in order (a quick second tap is never overtaken by the first).
 */
class ZenRepository(private val context: Context, private val control: ZenControl, private val scheduler: ZenScheduler, private val scope: CoroutineScope) {
    val on: StateFlow<Boolean> = context.broadcasts(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        .map { }
        .onStart { emit(Unit) }
        .map { control.on }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), control.on)

    private val _schedules = MutableStateFlow<List<Schedule>>(emptyList())
    val schedules: StateFlow<List<Schedule>> = _schedules.asStateFlow()

    // One writer: the rules' calls in the order they were made
    private val io = Dispatchers.IO.limitedParallelism(1)

    fun setOn(on: Boolean) {
        scope.launch(io) { control.setOn(on) }
    }

    /** Reads the schedules (alarms stay allowed: "Alarmy – Zawsze"). */
    suspend fun refresh() {
        _schedules.value = withContext(io) {
            control.allowAlarms()
            control.schedules().sortedBy { it.start }
        }
    }

    /** A new "Harmonogram N" (22:00–7:00, every day, on); its id. */
    suspend fun add(): String? {
        val names = _schedules.value.map { it.name }
        val number = newScheduleNumber(names) { context.getString(R.string.value_schedule_name, it) }
        val id = withContext(io) {
            control.add(Schedule("", context.getString(R.string.value_schedule_name, number), true, NEW_START, SCHEDULE_END, EVERY_DAY)).also { scheduler.run() }
        }
        refresh()
        return id
    }

    fun update(schedule: Schedule) {
        _schedules.value = _schedules.value.map { if (it.id == schedule.id) schedule else it }
        scope.launch {
            withContext(io) {
                control.update(schedule)
                scheduler.run()
            }
            refresh()
        }
    }

    fun remove(id: String) {
        _schedules.value = _schedules.value.filterNot { it.id == id }
        scope.launch {
            withContext(io) {
                control.remove(id)
                scheduler.run()
            }
            refresh()
        }
    }
}
