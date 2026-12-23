package app.materialclock.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.materialclock.data.ClockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The alarm going off, and everything that can invalidate a schedule.
 *
 * ## Why one receiver for four unrelated broadcasts
 *
 * Boot, "user changed the clock", "user changed time zone" and "we just updated the app" all mean
 * the same thing to this app. Every `AlarmManager` entry it owns is now either gone or wrong, so
 * re-derive them from the stored alarms. `AlarmManager` keeps nothing across a reboot, and an
 * alarm set for 07:00 in Montréal must still be 07:00 after landing in Paris, which means the
 * absolute instant has to be recomputed rather than preserved.
 *
 * ## Direct Boot safety
 *
 * `alarmsSafe()` reads from the device-protected mirror when `LOCKED_BOOT_COMPLETED` arrives
 * before the user has unlocked the phone, so an overnight reboot never drops the morning alarm.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    ACTION_FIRE -> fire(app, intent.getLongExtra(EXTRA_ID, -1L))
                    ACTION_UPCOMING -> upcoming(app, intent.getLongExtra(EXTRA_ID, -1L))
                    ACTION_TIMER_EXPIRED -> timerExpired(app, intent.getLongExtra(EXTRA_ID, -1L))
                    else -> reschedule(app)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun upcoming(context: Context, id: Long) {
        val alarm = ClockStore(context).alarmsSafe().firstOrNull { it.id == id } ?: return
        val next = alarm.nextFire(java.time.ZonedDateTime.now()) ?: return
        Notifications.showUpcoming(context, alarm, next)
    }

    private suspend fun fire(context: Context, id: Long) {
        val store = ClockStore(context)
        val alarms = store.alarmsSafe()
        val alarm = alarms.firstOrNull { it.id == id } ?: return
        Notifications.hideUpcoming(context, id)

        // Clearing the snooze first matters: if the ring is what a snooze produced, leaving the
        // stamp in place would make `nextFire` keep returning a moment in the past forever.
        val cleared = alarms.map { a ->
            when {
                a.id != id -> a
                a.isOneShot -> a.copy(enabled = false, snoozedUntilMillis = null)
                else -> a.copy(snoozedUntilMillis = null)
            }
        }
        store.putAlarmsSafe(cleared)
        cleared.firstOrNull { it.id == id }?.let { AlarmScheduler.schedule(context, it) }
        ClockSurfaces.onAlarmsChanged(context)

        ContextCompat.startForegroundService(
            context,
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START)
                .putExtra(EXTRA_ID, alarm.id),
        )
    }

    private suspend fun timerExpired(context: Context, id: Long) {
        if (!ClockStore.isUserUnlocked(context)) return
        val store = ClockStore(context)
        val current = store.timersNow()
        val expired = current.firstOrNull { it.id == id }
            ?: current.firstOrNull { it.state == app.materialclock.core.TimerState.RUNNING }
            ?: return
        val remaining = current.filterNot { it.id == expired.id }
        store.putTimers(remaining)
        TimerScheduler.cancel(context, expired.id)
        TimerScheduler.syncAll(context, remaining)
        ClockSurfaces.onTimersChanged(context)
        ContextCompat.startForegroundService(
            context,
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START_TIMER)
                .putExtra(EXTRA_ID, expired.id)
                .putExtra(AlarmRingActivity.EXTRA_LABEL, expired.label),
        )
    }

    private suspend fun reschedule(context: Context) {
        val store = ClockStore(context)
        Notifications.ensureChannels(context)
        AlarmScheduler.scheduleAll(context, store.alarmsSafe())
        ClockSurfaces.onAlarmsChanged(context)
        if (ClockStore.isUserUnlocked(context)) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowWall = System.currentTimeMillis()
            val rebased = store.timersNow().mapNotNull { it.rebaseAfterBoot(nowElapsed, nowWall) }
            store.putTimers(rebased)
            TimerScheduler.syncAll(context, rebased)
            ClockSurfaces.onTimersChanged(context)
        }
    }

    companion object {
        const val ACTION_FIRE = "app.materialclock.FIRE"
        const val ACTION_UPCOMING = "app.materialclock.UPCOMING"
        const val ACTION_TIMER_EXPIRED = "app.materialclock.TIMER_EXPIRED"
        const val EXTRA_ID = "id"
    }
}
