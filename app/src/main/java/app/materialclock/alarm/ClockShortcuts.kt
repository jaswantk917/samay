package app.materialclock.alarm

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import androidx.core.content.getSystemService
import app.materialclock.MainActivity
import app.materialclock.R

/**
 * Publishes launcher long-press shortcuts using the live package name, so both debug (`.debug`)
 * and release builds resolve cleanly without hardcoding an application id in XML.
 */
object ClockShortcuts {

    fun publish(context: Context) {
        val sm = context.getSystemService<ShortcutManager>() ?: return
        val shortcuts = listOf(
            ShortcutInfo.Builder(context, "new_alarm")
                .setShortLabel(context.getString(R.string.shortcut_new_alarm))
                .setLongLabel(context.getString(R.string.shortcut_new_alarm_long))
                .setIcon(Icon.createWithResource(context, R.drawable.ic_stat_alarm))
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(Notifications.EXTRA_TAB, Notifications.TAB_ALARMS)
                        .putExtra(MainActivity.EXTRA_OPEN_ADD_ALARM, true)
                )
                .build(),
            ShortcutInfo.Builder(context, "timers")
                .setShortLabel(context.getString(R.string.shortcut_timer))
                .setLongLabel(context.getString(R.string.shortcut_timer_long))
                .setIcon(Icon.createWithResource(context, R.drawable.ic_stat_timer))
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(Notifications.EXTRA_TAB, Notifications.TAB_TIMERS)
                )
                .build(),
            ShortcutInfo.Builder(context, "stopwatch")
                .setShortLabel(context.getString(R.string.shortcut_stopwatch))
                .setLongLabel(context.getString(R.string.shortcut_stopwatch_long))
                .setIcon(Icon.createWithResource(context, R.drawable.ic_stat_stopwatch))
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(Notifications.EXTRA_TAB, Notifications.TAB_STOPWATCH)
                )
                .build(),
        )
        runCatching { sm.dynamicShortcuts = shortcuts }
    }
}
