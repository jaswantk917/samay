package app.materialclock.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import app.materialclock.core.ClockTimer
import app.materialclock.core.Lap
import app.materialclock.core.Stopwatch
import app.materialclock.core.TimerState
import app.materialclock.data.ClockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration

/**
 * The buttons on notifications and widgets, and nothing else.
 *
 * Every one of these does exactly what the equivalent button in the app does, by writing the same
 * store, which is the reason the app needs no code to hear about it. `ClockStore` exposes flows,
 * the view model collects them, so pausing a timer from the shade or a home-screen widget updates
 * the running screen behind it with no broadcast, no binder and no event bus.
 */
class ClockActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getLongExtra(AlarmReceiver.EXTRA_ID, -1L)
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            val store = ClockStore(app)
            try {
                when (intent.action) {
                    ACTION_SNOOZE -> snooze(app, store, id)
                    ACTION_SKIP -> {
                        val now = java.time.ZonedDateTime.now()
                        val updated = store.alarmsSafe().map { if (it.id == id) it.withSkip(true, now) else it }
                        store.putAlarmsSafe(updated)
                        updated.firstOrNull { it.id == id }?.let { AlarmScheduler.schedule(app, it) }
                        Notifications.hideUpcoming(app, id)
                        ClockSurfaces.onAlarmsChanged(app)
                    }
                    ACTION_DISMISS -> AlarmService.stop(app)
                    ACTION_TIMER_TOGGLE -> timerToggle(app, store, id)
                    ACTION_TIMER_ADD -> timerAdd(app, store, id)
                    ACTION_TIMER_CANCEL -> timerCancel(app, store, id)
                    ACTION_TIMER_RESTART_PLUS_ONE -> timerRestartPlusOne(
                        app,
                        store,
                        intent.getStringExtra(AlarmRingActivity.EXTRA_LABEL).orEmpty(),
                    )
                    ACTION_TIMER_QUICK_START -> {
                        val seconds = intent.getIntExtra(EXTRA_SECONDS, 0)
                        if (seconds > 0) timerQuickStart(app, store, seconds)
                    }
                    ACTION_SW_TOGGLE -> stopwatchToggle(app, store)
                    ACTION_SW_LAP -> stopwatchLap(app, store)
                    ACTION_SW_RESET -> {
                        store.putStopwatch(Stopwatch())
                        Notifications.hideStopwatch(app)
                        ClockSurfaces.onStopwatchChanged(app)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun snooze(context: Context, store: ClockStore, id: Long) {
        AlarmService.stop(context)
        val minutes = store.settingsSafe().alarms.snoozeMinutes
        val due = System.currentTimeMillis() + minutes * 60_000L
        val updated = store.alarmsSafe().map {
            // Re-arming matters for a one-shot: firing disabled it, and a snooze has to bring it
            // back or the second ring never happens.
            if (it.id == id) it.copy(snoozedUntilMillis = due, enabled = true) else it
        }
        store.putAlarmsSafe(updated)
        updated.firstOrNull { it.id == id }?.let { AlarmScheduler.schedule(context, it) }
        ClockSurfaces.onAlarmsChanged(context)
    }

    private suspend fun timerToggle(context: Context, store: ClockStore, id: Long) {
        if (!ClockStore.isUserUnlocked(context)) return
        val list = store.timersNow()
        val target = list.firstOrNull { it.id == id } ?: list.firstOrNull() ?: return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val updatedTimer = when (target.state) {
            TimerState.RUNNING -> {
                TimerScheduler.cancel(context, target.id)
                target.copy(
                    state = TimerState.PAUSED,
                    pausedRemaining = target.remaining(nowElapsed),
                    deadlineWallMillis = 0L,
                )
            }
            else -> {
                val leftMs = target.pausedRemaining.toMillis()
                target.copy(
                    state = TimerState.RUNNING,
                    deadlineElapsedMillis = nowElapsed + leftMs,
                    deadlineWallMillis = nowWall + leftMs,
                )
            }
        }
        val next = list.map { if (it.id == target.id) updatedTimer else it }
        store.putTimers(next)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
    }

    private suspend fun timerAdd(context: Context, store: ClockStore, id: Long) {
        if (!ClockStore.isUserUnlocked(context)) return
        val list = store.timersNow()
        val target = list.firstOrNull { it.id == id } ?: list.firstOrNull() ?: return
        val updatedTimer: ClockTimer = when (target.state) {
            TimerState.RUNNING -> target.copy(
                total = target.total.plusMinutes(1),
                deadlineElapsedMillis = target.deadlineElapsedMillis + 60_000L,
                deadlineWallMillis = if (target.deadlineWallMillis > 0L) target.deadlineWallMillis + 60_000L else 0L,
            )
            else -> target.copy(
                total = target.total.plusMinutes(1),
                pausedRemaining = target.pausedRemaining.plusMinutes(1),
            )
        }
        val next = list.map { if (it.id == target.id) updatedTimer else it }
        store.putTimers(next)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
    }

    private suspend fun timerCancel(context: Context, store: ClockStore, id: Long) {
        AlarmService.stop(context)
        if (!ClockStore.isUserUnlocked(context)) return
        val list = store.timersNow()
        val target = list.firstOrNull { it.id == id } ?: list.firstOrNull() ?: return
        TimerScheduler.cancel(context, target.id)
        val next = list.filterNot { it.id == target.id }
        store.putTimers(next)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
    }

    private suspend fun timerRestartPlusOne(context: Context, store: ClockStore, label: String) {
        AlarmService.stop(context)
        if (!ClockStore.isUserUnlocked(context)) return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val total = Duration.ofMinutes(1)
        val t = ClockTimer(
            id = store.nextId(),
            label = label.ifBlank { "Timer" },
            total = total,
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowElapsed + total.toMillis(),
            deadlineWallMillis = nowWall + total.toMillis(),
        )
        val next = store.timersNow() + t
        store.putTimers(next)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
    }

    private suspend fun timerQuickStart(context: Context, store: ClockStore, seconds: Int) {
        if (!ClockStore.isUserUnlocked(context)) return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val total = Duration.ofSeconds(seconds.toLong())
        val t = ClockTimer(
            id = store.nextId(),
            label = "Timer",
            total = total,
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowElapsed + total.toMillis(),
            deadlineWallMillis = nowWall + total.toMillis(),
        )
        val next = store.timersNow() + t
        store.putTimers(next)
        store.recordTimerRun(seconds, nowWall)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
    }

    private suspend fun stopwatchToggle(context: Context, store: ClockStore) {
        val sw = store.stopwatch.first()
        val now = SystemClock.elapsedRealtime()
        val next = if (sw.running) {
            sw.copy(running = false, accumulated = sw.elapsed(now))
        } else {
            sw.copy(running = true, startedAtElapsed = now)
        }
        store.putStopwatch(next)
        Notifications.showStopwatch(context, next)
        ClockSurfaces.onStopwatchChanged(context)
    }

    private suspend fun stopwatchLap(context: Context, store: ClockStore) {
        val sw = store.stopwatch.first()
        if (!sw.running) return
        val total = sw.elapsed(SystemClock.elapsedRealtime())
        val previous = sw.laps.firstOrNull()?.total ?: Duration.ZERO
        val next = sw.copy(laps = listOf(Lap(sw.laps.size + 1, total.minus(previous), total)) + sw.laps)
        store.putStopwatch(next)
        Notifications.showStopwatch(context, next)
        ClockSurfaces.onStopwatchChanged(context)
    }

    companion object {
        const val ACTION_SNOOZE = "app.materialclock.SNOOZE"
        const val ACTION_SKIP = "app.materialclock.SKIP"
        const val ACTION_DISMISS = "app.materialclock.DISMISS"
        const val ACTION_TIMER_TOGGLE = "app.materialclock.TIMER_TOGGLE"
        const val ACTION_TIMER_ADD = "app.materialclock.TIMER_ADD"
        const val ACTION_TIMER_CANCEL = "app.materialclock.TIMER_CANCEL"
        const val ACTION_TIMER_RESTART_PLUS_ONE = "app.materialclock.TIMER_RESTART_PLUS_ONE"
        const val ACTION_TIMER_QUICK_START = "app.materialclock.TIMER_QUICK_START"
        const val EXTRA_SECONDS = "seconds"
        const val ACTION_SW_TOGGLE = "app.materialclock.SW_TOGGLE"
        const val ACTION_SW_LAP = "app.materialclock.SW_LAP"
        const val ACTION_SW_RESET = "app.materialclock.SW_RESET"
    }
}
