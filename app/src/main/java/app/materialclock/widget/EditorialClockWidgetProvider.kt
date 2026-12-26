package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.screens.formatHorizonTag
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Swiss Editorial Transparent Clock widget (`4 × 2`).
 *
 * Floating duotone poster typography directly over the user's wallpaper — zero heavy container,
 * high-contrast `primary` hours and `tertiary` coral minutes with ambient drop shadow, anchored
 * by a sleek translucent date & next-alarm pill underneath. Zero periodic wakeups.
 */
class EditorialClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        background(context) { updateIds(context.applicationContext, manager, ids) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        background(context) { updateIds(context.applicationContext, manager, intArrayOf(appWidgetId)) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        background(context) { ClockStore(context.applicationContext).deleteWidgetThemes(appWidgetIds) }
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        background(context) { ClockStore(context.applicationContext).remapWidgetThemes(oldWidgetIds, newWidgetIds) }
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
        fun component(context: Context) = ComponentName(context, EditorialClockWidgetProvider::class.java)

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(component(app))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch {
                updateIds(app, manager, ids)
            }
        }

        suspend fun refreshId(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            updateIds(app, AppWidgetManager.getInstance(app), intArrayOf(appWidgetId))
        }

        fun previewViews(context: Context, settings: ClockSettings, next: Pair<Alarm, ZonedDateTime>? = null): RemoteViews {
            val now = ZonedDateTime.now()
            val sample = next ?: (Alarm(1L, LocalTime.of(6, 45), "Run", Alarm.WEEKDAYS) to now.plusHours(7))
            return renderOne(context, settings, sample, 300f, 150f)
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.alarmsSafe().nextAlarm(ZonedDateTime.now()))
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(170f, 84f, renderWidthDp = 204f, renderHeightDp = 120f),
            ResponsiveBreakpoint(280f, 130f, renderWidthDp = 300f, renderHeightDp = 150f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val next = store.alarmsSafe().nextAlarm(ZonedDateTime.now())
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 290,
                    defaultHeightDp = 148,
                    breakpoints = BREAKPOINTS,
                ) { _, _, wDp, hDp ->
                    renderOne(context, settings, next, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val views = RemoteViews(context.packageName, R.layout.widget_editorial_clock)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 24f)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            val use24h = DateFormat.is24HourFormat(context)
            val digitDp = minOf(wDp * 0.255f, hDp * 0.56f).coerceIn(34f, 84f)
            val colonDp = (digitDp * 0.84f).coerceIn(28f, 70f)
            val pillDp = (hDp * 0.085f).coerceIn(10f, 13f)

            views.setTextViewTextSize(R.id.ed_hour, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.ed_colon, TypedValue.COMPLEX_UNIT_DIP, colonDp)
            views.setTextViewTextSize(R.id.ed_minute, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.ed_date, TypedValue.COMPLEX_UNIT_DIP, pillDp)
            views.setTextViewTextSize(R.id.ed_ampm, TypedValue.COMPLEX_UNIT_DIP, pillDp)
            views.setTextViewTextSize(R.id.ed_alarm, TypedValue.COMPLEX_UNIT_DIP, pillDp)

            views.setTextColor(R.id.ed_hour, scheme.primary.toArgb())
            views.setTextColor(R.id.ed_colon, withAlpha(scheme.onSurface.toArgb(), 0.42f))
            views.setTextColor(R.id.ed_minute, scheme.tertiary.toArgb())

            // Frosted-tonal glass pill anchors metadata legibly over busy wallpapers.
            views.setInt(R.id.ed_pill_bg, "setColorFilter", withAlpha(scheme.surfaceContainerHigh.toArgb(), 0.86f))
            views.setTextColor(R.id.ed_date, scheme.onSurface.toArgb())
            views.setTextColor(R.id.ed_ampm, scheme.onSurfaceVariant.toArgb())
            views.setViewVisibility(R.id.ed_ampm, if (use24h) View.GONE else View.VISIBLE)

            if (next != null) {
                val tag = formatHorizonTag(next.second.toLocalTime(), use24h)
                views.setViewVisibility(R.id.ed_alarm, View.VISIBLE)
                views.setTextViewText(R.id.ed_alarm, "· $tag")
                views.setTextColor(R.id.ed_alarm, scheme.tertiary.toArgb())
            } else {
                views.setViewVisibility(R.id.ed_alarm, View.GONE)
            }

            return views
        }
    }
}
