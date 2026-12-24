package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.ui.screens.formatHorizonTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Expressive Stacked Digital Clock widget.
 *
 * Draws a Material 3 Expressive scalloped 12-sided cookie face to a lossless WEBP `Icon` and
 * overlays two synchronized zero-wakeup `TextClock`s (giant stacked hours & minutes in two-tone
 * palette contrast) plus live date and next alarm time.
 */
class StackedClockWidgetProvider : AppWidgetProvider() {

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
        fun component(context: Context) = ComponentName(context, StackedClockWidgetProvider::class.java)

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(component(app))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch {
                updateIds(app, manager, ids)
            }
        }

        fun previewViews(context: Context, settings: ClockSettings, next: Pair<Alarm, ZonedDateTime>? = null): RemoteViews {
            val density = context.resources.displayMetrics.density
            val px = (172 * density).roundToInt().coerceAtLeast(172)
            return renderOne(context, settings, next, px, px)
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
            if (!ClockStore.isUserUnlocked(context)) return
            val manager = AppWidgetManager.getInstance(context)
            val provider = component(context)
            val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            if (!force && manager.getWidgetPreview(provider, android.os.Process.myUserHandle(), category) != null) return
            val store = ClockStore(context)
            val views = previewViews(context, store.settingsNow(), store.alarmsSafe().nextAlarm(ZonedDateTime.now()))
            runCatching { manager.setWidgetPreview(provider, category, views) }
        }

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val next = store.alarmsSafe().nextAlarm(ZonedDateTime.now())
            val density = context.resources.displayMetrics.density
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                val views = buildForOptions(context, settings, next, options, density)
                manager.updateAppWidget(id, views)
            }
        }

        private fun buildForOptions(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            options: Bundle,
            density: Float,
        ): RemoteViews {
            fun px(dp: Int) = (dp * density).roundToInt().coerceAtLeast(120)
            val sizes: List<SizeF> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    ?.takeIf { it.isNotEmpty() }
                    ?: emptyList()
            } else {
                emptyList()
            }
            if (sizes.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val map = sizes.associateWith { sz ->
                    renderOne(context, settings, next, px(sz.width.roundToInt()), px(sz.height.roundToInt()))
                }
                return RemoteViews(map)
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 150)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 150)
            return renderOne(context, settings, next, px(minW), px(maxH))
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            w: Int,
            h: Int,
        ): RemoteViews {
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val minDimDp = minOf(w, h) / density
            // Scale numerals & metadata in dp (immune to system fontScale) so the bottom line stays
            // well inside the inscribed circle of Cookie12Sided with zero scallop edge clipping.
            val digitDp = (minDimDp * 0.27f).coerceIn(30f, 62f)
            val metaDp = (minDimDp * 0.066f).coerceIn(9f, 13f)

            val scheme = WidgetColours.resolveAppScheme(context, settings)
            val bgIcon = renderCookieBackdrop(
                w = w.coerceAtMost(540),
                h = h.coerceAtMost(540),
                fillColor = scheme.primaryContainer.toArgb(),
                rimColor = scheme.primary.copy(alpha = 0.22f).toArgb(),
            )
            val views = RemoteViews(context.packageName, R.layout.widget_stacked_clock)
            views.setImageViewIcon(R.id.shape_bg, bgIcon)
            views.setTextViewTextSize(R.id.clock_hour, android.util.TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.clock_minute, android.util.TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.clock_date, android.util.TypedValue.COMPLEX_UNIT_DIP, metaDp)
            views.setTextViewTextSize(R.id.clock_alarm, android.util.TypedValue.COMPLEX_UNIT_DIP, metaDp)
            views.setTextColor(R.id.clock_hour, scheme.onPrimaryContainer.toArgb())
            views.setTextColor(R.id.clock_minute, scheme.tertiary.toArgb())
            views.setTextColor(R.id.clock_date, scheme.onPrimaryContainer.copy(alpha = 0.78f).toArgb())

            if (next != null) {
                val use24h = DateFormat.is24HourFormat(context)
                val tag = formatHorizonTag(next.second.toLocalTime(), use24h)
                views.setViewVisibility(R.id.clock_alarm, View.VISIBLE)
                views.setTextViewText(R.id.clock_alarm, "· $tag")
                views.setTextColor(R.id.clock_alarm, scheme.tertiary.toArgb())
            } else {
                views.setViewVisibility(R.id.clock_alarm, View.GONE)
            }

            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))
            return views
        }

        private fun renderCookieBackdrop(w: Int, h: Int, fillColor: Int, rimColor: Int): Icon {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val pad = minOf(w, h) * 0.03f
            val path = MaterialShapes.Cookie12Sided.fillRect(
                l = pad,
                t = pad,
                r = w - pad,
                b = h - pad,
                uniform = true,
            )
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fillColor
            }
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = minOf(w, h) * 0.018f
                color = rimColor
            }
            canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, rimPaint)
            return bitmap.toLosslessIcon()
        }

        private fun Bitmap.toLosslessIcon(): Icon {
            val out = ByteArrayOutputStream(32 * 1024)
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            compress(format, 100, out)
            val bytes = out.toByteArray()
            return Icon.createWithData(bytes, 0, bytes.size)
        }
    }
}
