package app.materialclock.alarm

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.text.format.DateFormat
import app.materialclock.MainActivity
import app.materialclock.R
import app.materialclock.core.TimerState
import app.materialclock.core.clockFormat
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.util.Date

/**
 * Quick Settings tile showing what Samay is counting toward right now: a running timer first, else
 * the next armed alarm, else a quiet inactive state. Tapping opens straight to the relevant tab.
 */
class SamayTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch { refreshTile() }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        scope.launch {
            val tab = if (hasActiveTimer()) Notifications.TAB_TIMERS else Notifications.TAB_ALARMS
            val launchIntent = Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(Notifications.EXTRA_TAB, tab)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    applicationContext,
                    tab.hashCode() + 400,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun hasActiveTimer(): Boolean {
        if (!ClockStore.isUserUnlocked(applicationContext)) return false
        return runCatching {
            ClockStore(applicationContext).timersNow().any { it.state == TimerState.RUNNING }
        }.getOrDefault(false)
    }

    private suspend fun refreshTile() {
        val tile = qsTile ?: return
        val store = ClockStore(applicationContext)
        val runningTimer = if (ClockStore.isUserUnlocked(applicationContext)) {
            runCatching {
                store.timersNow()
                    .filter { it.state == TimerState.RUNNING }
                    .minByOrNull { it.deadlineElapsedMillis }
            }.getOrNull()
        } else {
            null
        }

        if (runningTimer != null) {
            val left = runningTimer.remaining(SystemClock.elapsedRealtime()).clockFormat()
            tile.state = Tile.STATE_ACTIVE
            tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_stat_timer)
            tile.label = runningTimer.label.ifBlank { "Timer" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "$left left"
            }
            tile.updateTile()
            return
        }

        val now = ZonedDateTime.now()
        val next = runCatching { store.alarmsSafe().nextAlarm(now) }.getOrNull()
        tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_stat_alarm)
        if (next != null) {
            val (alarm, at) = next
            val timeStr = DateFormat.getTimeFormat(applicationContext)
                .format(Date(at.toInstant().toEpochMilli()))
            tile.state = Tile.STATE_ACTIVE
            tile.label = timeStr
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = alarm.label.ifBlank { "Next alarm" }
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = getString(R.string.app_name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "No alarms"
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, SamayTileService::class.java),
                )
            }
        }
    }
}
