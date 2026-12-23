package app.materialclock.alarm

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.AlarmClock
import app.materialclock.core.Alarm
import app.materialclock.core.ClockTimer
import app.materialclock.core.TimerState
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockStore
import app.materialclock.ui.sheets.SILENT
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Calendar

/**
 * Handles standard Android [AlarmClock] intents from Google Assistant, Gemini, launchers, and
 * other apps, so Samay behaves as a first-class system clock.
 */
object AlarmClockIntentHandler {

    data class Outcome(
        val openUi: Boolean,
        val tab: String = Notifications.TAB_ALARMS,
        val openAddAlarm: Boolean = false,
    )

    suspend fun handle(context: Context, intent: Intent): Outcome {
        val store = ClockStore(context)
        return when (intent.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> Outcome(openUi = true, tab = Notifications.TAB_ALARMS)
            AlarmClock.ACTION_SHOW_TIMERS -> Outcome(openUi = true, tab = Notifications.TAB_TIMERS)
            AlarmClock.ACTION_SET_ALARM -> handleSetAlarm(context, store, intent)
            AlarmClock.ACTION_SET_TIMER -> handleSetTimer(context, store, intent)
            AlarmClock.ACTION_DISMISS_ALARM -> handleDismissAlarm(context, store, intent)
            AlarmClock.ACTION_SNOOZE_ALARM -> handleSnoozeAlarm(context, store)
            AlarmClock.ACTION_DISMISS_TIMER -> handleDismissTimer(context, store)
            else -> Outcome(openUi = true, tab = Notifications.TAB_ALARMS)
        }
    }

    private suspend fun handleSetAlarm(context: Context, store: ClockStore, intent: Intent): Outcome {
        val skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1)
        val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, -1)
        if (hour !in 0..23 || minute !in 0..59) {
            return Outcome(openUi = true, tab = Notifications.TAB_ALARMS, openAddAlarm = true)
        }
        val label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim()
        val days = parseCalendarDays(intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS))
        val vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true)
        val ringtone = intent.getStringExtra(AlarmClock.EXTRA_RINGTONE)?.let { raw ->
            if (raw == AlarmClock.VALUE_RINGTONE_SILENT) SILENT else raw
        }

        val id = store.nextId()
        val alarm = Alarm(
            id = id,
            time = LocalTime.of(hour, minute),
            label = label,
            days = days,
            enabled = true,
            vibrate = vibrate,
            soundUri = ringtone,
        )
        val next = (store.alarmsNow() + alarm).sortedWith(compareBy({ it.time.hour }, { it.time.minute }))
        store.putAlarms(next)
        AlarmScheduler.schedule(context, alarm)
        ClockSurfaces.onAlarmsChanged(context)
        return Outcome(openUi = !skipUi, tab = Notifications.TAB_ALARMS)
    }

    private suspend fun handleSetTimer(context: Context, store: ClockStore, intent: Intent): Outcome {
        val skipUi = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val lengthSeconds = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, -1)
        if (lengthSeconds <= 0) {
            return Outcome(openUi = true, tab = Notifications.TAB_TIMERS)
        }
        val label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().trim().ifBlank { "Timer" }
        val total = Duration.ofSeconds(lengthSeconds.toLong())
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val timer = ClockTimer(
            id = store.nextId(),
            label = label,
            total = total,
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowElapsed + total.toMillis(),
            deadlineWallMillis = nowWall + total.toMillis(),
        )
        val next = store.timersNow() + timer
        store.putTimers(next)
        store.recordTimerRun(lengthSeconds, nowWall)
        TimerScheduler.syncAll(context, next)
        ClockSurfaces.onTimersChanged(context)
        return Outcome(openUi = !skipUi, tab = Notifications.TAB_TIMERS)
    }

    private suspend fun handleDismissAlarm(context: Context, store: ClockStore, intent: Intent): Outcome {
        val active = AlarmService.session.value
        if (active is AlarmService.RingingSession.Alarm) {
            AlarmService.stop(context)
            return Outcome(openUi = false)
        }
        val mode = intent.getStringExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE)
        if (mode == AlarmClock.ALARM_SEARCH_MODE_NEXT || mode == null) {
            val now = ZonedDateTime.now()
            val target = store.alarmsNow().nextAlarm(now)?.first
            if (target != null) {
                val updated = store.alarmsNow().map { a ->
                    if (a.id == target.id) a.withSkip(true, now) else a
                }
                store.putAlarms(updated)
                updated.firstOrNull { it.id == target.id }?.let { AlarmScheduler.schedule(context, it) }
                ClockSurfaces.onAlarmsChanged(context)
                return Outcome(openUi = false)
            }
        }
        return Outcome(openUi = true, tab = Notifications.TAB_ALARMS)
    }

    private suspend fun handleSnoozeAlarm(context: Context, store: ClockStore): Outcome {
        val active = AlarmService.session.value
        if (active is AlarmService.RingingSession.Alarm) {
            AlarmService.stop(context)
            val snoozeMins = intentSnoozeFallback(store.settingsNow().alarms.snoozeMinutes)
            val due = System.currentTimeMillis() + snoozeMins * 60_000L
            val updated = store.alarmsNow().map { a ->
                if (a.id == active.id) a.copy(snoozedUntilMillis = due, enabled = true) else a
            }
            store.putAlarms(updated)
            updated.firstOrNull { it.id == active.id }?.let { AlarmScheduler.schedule(context, it) }
            ClockSurfaces.onAlarmsChanged(context)
            return Outcome(openUi = false)
        }
        return Outcome(openUi = true, tab = Notifications.TAB_ALARMS)
    }

    private suspend fun handleDismissTimer(context: Context, store: ClockStore): Outcome {
        val active = AlarmService.session.value
        if (active is AlarmService.RingingSession.Timer) {
            AlarmService.stop(context)
            return Outcome(openUi = false)
        }
        val list = store.timersNow()
        val soonest = list.filter { it.state == TimerState.RUNNING }.minByOrNull { it.deadlineElapsedMillis }
            ?: list.firstOrNull()
        if (soonest != null) {
            TimerScheduler.cancel(context, soonest.id)
            val next = list.filterNot { it.id == soonest.id }
            store.putTimers(next)
            TimerScheduler.syncAll(context, next)
            ClockSurfaces.onTimersChanged(context)
            return Outcome(openUi = false)
        }
        return Outcome(openUi = true, tab = Notifications.TAB_TIMERS)
    }

    private fun intentSnoozeFallback(minutes: Int): Int = minutes.coerceAtLeast(1)

    /** Converts [java.util.Calendar] day constants (`Calendar.SUNDAY..SATURDAY`) to [DayOfWeek]. */
    fun parseCalendarDays(calendarDays: List<Int>?): Set<DayOfWeek> {
        if (calendarDays.isNullOrEmpty()) return emptySet()
        return calendarDays.mapNotNull { day ->
            when (day) {
                Calendar.MONDAY -> DayOfWeek.MONDAY
                Calendar.TUESDAY -> DayOfWeek.TUESDAY
                Calendar.WEDNESDAY -> DayOfWeek.WEDNESDAY
                Calendar.THURSDAY -> DayOfWeek.THURSDAY
                Calendar.FRIDAY -> DayOfWeek.FRIDAY
                Calendar.SATURDAY -> DayOfWeek.SATURDAY
                Calendar.SUNDAY -> DayOfWeek.SUNDAY
                else -> null
            }
        }.toSet()
    }
}
