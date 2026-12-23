package app.materialclock.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.ClockActionReceiver
import app.materialclock.alarm.Notifications
import app.materialclock.core.ClockTimer
import app.materialclock.core.TimerState
import app.materialclock.core.clockFormat
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Home-screen widget for timers:
 * - When a timer is running, delegates the live countdown to Android's zero-wakeup `Chronometer`
 *   with interactive Pause and +1 min pills.
 * - When paused, displays remaining time with Resume and Cancel pills.
 * - When idle, offers three one-tap quick-start presets (1m / 5m / 10m).
 */
class TimerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        background(context) { updateIds(context.applicationContext, manager, ids) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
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
        fun component(context: Context) = ComponentName(context, TimerWidgetProvider::class.java)

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(component(app))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch {
                updateIds(app, manager, ids)
            }
        }

        fun previewViews(context: Context, settings: ClockSettings): RemoteViews =
            render(context, settings, emptyList())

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
            val timers = if (ClockStore.isUserUnlocked(context)) store.timersNow() else emptyList()
            val views = render(context, settings, timers)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun render(
            context: Context,
            settings: ClockSettings,
            timers: List<ClockTimer>,
        ): RemoteViews {
            val scheme = WidgetColours.resolveAppScheme(context, settings)
            val views = RemoteViews(context.packageName, R.layout.widget_timer)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_TIMERS))

            val primary = timers
                .filter { it.state == TimerState.RUNNING }
                .minByOrNull { it.deadlineElapsedMillis }
                ?: timers.firstOrNull()

            if (primary != null) {
                val running = primary.state == TimerState.RUNNING
                val cardColor = if (running) scheme.primaryContainer.toArgb() else scheme.surfaceContainerHigh.toArgb()
                val inkColor = if (running) scheme.onPrimaryContainer.toArgb() else scheme.onSurface.toArgb()
                val subInk = if (running) {
                    scheme.onPrimaryContainer.copy(alpha = 0.8f).toArgb()
                } else {
                    scheme.onSurfaceVariant.toArgb()
                }
                val btnFill = if (running) scheme.primary.toArgb() else scheme.primaryContainer.toArgb()
                val btnInk = if (running) scheme.onPrimary.toArgb() else scheme.onPrimaryContainer.toArgb()
                val secFill = scheme.secondaryContainer.toArgb()
                val secInk = scheme.onSecondaryContainer.toArgb()

                views.setViewVisibility(R.id.active_group, View.VISIBLE)
                views.setViewVisibility(R.id.idle_group, View.GONE)
                views.setInt(R.id.card_bg, "setColorFilter", cardColor)
                views.setInt(R.id.timer_icon, "setColorFilter", inkColor)
                views.setTextColor(R.id.timer_title, subInk)

                val extra = timers.size - 1
                val baseTitle = primary.label.ifBlank { "Timer" }
                val title = if (extra > 0) "$baseTitle · +$extra" else baseTitle
                views.setTextViewText(R.id.timer_title, title)

                if (running) {
                    views.setViewVisibility(R.id.timer_chrono, View.VISIBLE)
                    views.setViewVisibility(R.id.timer_paused_text, View.GONE)
                    views.setTextColor(R.id.timer_chrono, inkColor)
                    views.setChronometerCountDown(R.id.timer_chrono, true)
                    views.setChronometer(R.id.timer_chrono, primary.deadlineElapsedMillis, null, true)

                    views.setTextViewText(R.id.btn_primary_label, "Pause")
                    views.setTextViewText(R.id.btn_secondary_label, "+1m")
                    views.setOnClickPendingIntent(
                        R.id.btn_primary,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_TIMER_TOGGLE, 710, primary.id),
                    )
                    views.setOnClickPendingIntent(
                        R.id.btn_secondary,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_TIMER_ADD, 711, primary.id),
                    )
                } else {
                    views.setViewVisibility(R.id.timer_chrono, View.GONE)
                    views.setViewVisibility(R.id.timer_paused_text, View.VISIBLE)
                    views.setTextColor(R.id.timer_paused_text, inkColor)
                    views.setChronometer(R.id.timer_chrono, SystemClock.elapsedRealtime(), null, false)
                    views.setTextViewText(R.id.timer_paused_text, primary.pausedRemaining.clockFormat())

                    views.setTextViewText(R.id.btn_primary_label, "Resume")
                    views.setTextViewText(R.id.btn_secondary_label, "Cancel")
                    views.setOnClickPendingIntent(
                        R.id.btn_primary,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_TIMER_TOGGLE, 710, primary.id),
                    )
                    views.setOnClickPendingIntent(
                        R.id.btn_secondary,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_TIMER_CANCEL, 712, primary.id),
                    )
                }

                views.setInt(R.id.btn_primary_bg, "setColorFilter", btnFill)
                views.setTextColor(R.id.btn_primary_label, btnInk)
                views.setInt(R.id.btn_secondary_bg, "setColorFilter", secFill)
                views.setTextColor(R.id.btn_secondary_label, secInk)
            } else {
                val cardColor = scheme.surfaceContainerHigh.toArgb()
                val inkColor = scheme.onSurface.toArgb()
                val subInk = scheme.onSurfaceVariant.toArgb()
                val pillFill = scheme.primaryContainer.toArgb()
                val pillInk = scheme.onPrimaryContainer.toArgb()

                views.setViewVisibility(R.id.active_group, View.GONE)
                views.setViewVisibility(R.id.idle_group, View.VISIBLE)
                views.setInt(R.id.card_bg, "setColorFilter", cardColor)
                views.setInt(R.id.idle_icon, "setColorFilter", subInk)
                views.setTextColor(R.id.idle_title, inkColor)

                bindQuickStart(context, views, R.id.quick_1m, R.id.quick_1m_bg, R.id.quick_1m_label, 60, 721, pillFill, pillInk)
                bindQuickStart(context, views, R.id.quick_5m, R.id.quick_5m_bg, R.id.quick_5m_label, 300, 722, pillFill, pillInk)
                bindQuickStart(context, views, R.id.quick_10m, R.id.quick_10m_bg, R.id.quick_10m_label, 600, 723, pillFill, pillInk)
            }
            return views
        }

        private fun bindQuickStart(
            context: Context,
            views: RemoteViews,
            containerId: Int,
            bgId: Int,
            labelId: Int,
            seconds: Int,
            requestCode: Int,
            fill: Int,
            ink: Int,
        ) {
            views.setInt(bgId, "setColorFilter", fill)
            views.setTextColor(labelId, ink)
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode,
                Intent(context, ClockActionReceiver::class.java)
                    .setAction(ClockActionReceiver.ACTION_TIMER_QUICK_START)
                    .putExtra(ClockActionReceiver.EXTRA_SECONDS, seconds),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(containerId, pi)
        }
    }
}
