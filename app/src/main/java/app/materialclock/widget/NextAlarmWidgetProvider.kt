package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.ClockActionReceiver
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/**
 * Home-screen widget showing the next armed alarm with a one-tap Skip pill for repeating alarms.
 * Zero periodic wakeups: refreshed only when alarms, time/timezone, or the app theme change.
 */
class NextAlarmWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        background(context) { updateIds(context.applicationContext, manager, ids) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> refreshAll(context)
        }
    }

    private fun background(context: Context, work: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                work()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        fun component(context: Context) = ComponentName(context, NextAlarmWidgetProvider::class.java)

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(component(app))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch {
                updateIds(app, manager, ids)
            }
        }

        fun previewViews(context: Context, settings: ClockSettings): RemoteViews {
            val sample = Alarm(
                id = 1L,
                time = LocalTime.of(7, 15),
                label = "Work",
                days = Alarm.WEEKDAYS,
            )
            val now = ZonedDateTime.now()
            val at = sample.nextFire(now) ?: now.plusHours(8)
            return render(context, settings, sample to at, now)
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
            if (!ClockStore.isUserUnlocked(context)) return
            val manager = AppWidgetManager.getInstance(context)
            val provider = component(context)
            val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            if (!force && manager.getWidgetPreview(provider, android.os.Process.myUserHandle(), category) != null) return
            val views = previewViews(context, ClockStore(context).settingsNow())
            runCatching { manager.setWidgetPreview(provider, category, views) }
        }

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val now = ZonedDateTime.now()
            val next = store.alarmsSafe().nextAlarm(now)
            val views = render(context, settings, next, now)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun render(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            now: ZonedDateTime,
        ): RemoteViews {
            val scheme = WidgetColours.resolveAppScheme(context, settings)
            val views = RemoteViews(context.packageName, R.layout.widget_next_alarm)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            if (next != null) {
                val (alarm, at) = next
                val cardColor = scheme.tertiaryContainer.toArgb()
                val inkColor = scheme.onTertiaryContainer.toArgb()
                val subInk = scheme.onTertiaryContainer.copy(alpha = 0.80f).toArgb()
                val pillColor = scheme.tertiary.toArgb()
                val onPillColor = scheme.onTertiary.toArgb()

                views.setInt(R.id.card_bg, "setColorFilter", cardColor)
                views.setInt(R.id.alarm_icon, "setColorFilter", inkColor)
                views.setTextColor(R.id.alarm_meta, subInk)
                views.setTextColor(R.id.alarm_time, inkColor)
                views.setTextColor(R.id.alarm_sub, subInk)

                val dayStr = relativeDay(at.toLocalDate(), now.toLocalDate())
                val meta = listOfNotNull(dayStr, alarm.label.takeIf { it.isNotBlank() }).joinToString(" · ")
                val timeStr = DateFormat.getTimeFormat(context).format(Date(at.toInstant().toEpochMilli()))

                views.setTextViewText(R.id.alarm_meta, meta)
                views.setTextViewText(R.id.alarm_time, timeStr)
                views.setTextViewText(R.id.alarm_sub, "Rings in ${humanUntil(now, at)}")

                if (!alarm.isOneShot) {
                    views.setViewVisibility(R.id.skip_btn, View.VISIBLE)
                    views.setInt(R.id.skip_bg, "setColorFilter", pillColor)
                    views.setTextColor(R.id.skip_label, onPillColor)
                    views.setOnClickPendingIntent(
                        R.id.skip_btn,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_SKIP, 600 + alarm.id.toInt(), alarm.id),
                    )
                } else {
                    views.setViewVisibility(R.id.skip_btn, View.GONE)
                }
            } else {
                val cardColor = scheme.surfaceContainerHigh.toArgb()
                val inkColor = scheme.onSurface.toArgb()
                val subInk = scheme.onSurfaceVariant.toArgb()

                views.setInt(R.id.card_bg, "setColorFilter", cardColor)
                views.setInt(R.id.alarm_icon, "setColorFilter", subInk)
                views.setTextColor(R.id.alarm_meta, subInk)
                views.setTextColor(R.id.alarm_time, inkColor)
                views.setTextColor(R.id.alarm_sub, subInk)

                views.setTextViewText(R.id.alarm_meta, "Alarms")
                views.setTextViewText(R.id.alarm_time, "None")
                views.setTextViewText(R.id.alarm_sub, "Tap to add an alarm")
                views.setViewVisibility(R.id.skip_btn, View.GONE)
            }
            return views
        }

        private fun relativeDay(day: LocalDate, today: LocalDate): String = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        }
    }
}
