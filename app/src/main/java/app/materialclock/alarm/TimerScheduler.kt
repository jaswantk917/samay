package app.materialclock.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.core.content.getSystemService
import app.materialclock.core.ClockTimer
import app.materialclock.core.TimerState

/**
 * Keeps every timer's expiry alarm and the ongoing Live Update notification in step with storage.
 *
 * Each timer owns its own `AlarmManager` entry keyed by its monotonic [ClockTimer.id], so multiple
 * timers can expire independently — even seconds apart — without colliding.
 *
 * Uses `setAlarmClock` rather than `setExactAndAllowWhileIdle` because the latter is quota-limited
 * to ~1 firing per 9 minutes per app, which silently breaks back-to-back kitchen timers.
 */
object TimerScheduler {

    fun syncAll(context: Context, timers: List<ClockTimer>) {
        val am = context.getSystemService<AlarmManager>() ?: return
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val show = Notifications.openApp(context, Notifications.TAB_TIMERS)

        timers.forEach { timer ->
            val pi = expiryIntent(context, timer.id)
            am.cancel(pi)
            if (timer.state == TimerState.RUNNING && timer.deadlineElapsedMillis > nowElapsed) {
                val inMillis = timer.deadlineElapsedMillis - nowElapsed
                am.setAlarmClock(
                    AlarmManager.AlarmClockInfo(nowWall + inMillis, show),
                    pi,
                )
            }
        }
        Notifications.showTimers(context, timers)
    }

    fun sync(context: Context, timer: ClockTimer?) {
        if (timer == null) {
            Notifications.hideTimer(context)
        } else {
            syncAll(context, listOf(timer))
        }
    }

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService<AlarmManager>() ?: return
        am.cancel(expiryIntent(context, id))
    }

    private fun expiryIntent(context: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        TIMER_REQUEST_BASE + id.toInt(),
        Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_TIMER_EXPIRED)
            .putExtra(AlarmReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private const val TIMER_REQUEST_BASE = 9000
}
