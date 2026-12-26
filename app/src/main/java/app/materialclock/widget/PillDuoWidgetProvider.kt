package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.screens.formatHorizonTag
import app.materialclock.widget.WidgetRenderUtils.blendArgb
import app.materialclock.widget.WidgetRenderUtils.capBitmapSize
import app.materialclock.widget.WidgetRenderUtils.toLosslessIcon
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Playful M3 Expressive Shape Duo widget (`4 × 2`).
 *
 * Two sculpted interlocking shapes floating side by side — a chunky stadium clock pill on the
 * left (`primaryContainer`, taps into Alarms) and a vibrant coral 8-sided scalloped date cookie on
 * the right (`tertiaryContainer`, taps into Timers). Zero periodic wakeups.
 */
class PillDuoWidgetProvider : AppWidgetProvider() {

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
        fun component(context: Context) = ComponentName(context, PillDuoWidgetProvider::class.java)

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
            val d = context.resources.displayMetrics.density
            return renderOne(
                context = context,
                settings = settings,
                next = sample,
                rawW = (300 * d).roundToInt(),
                rawH = (146 * d).roundToInt(),
                wDp = 300f,
                hDp = 146f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.alarmsSafe().nextAlarm(ZonedDateTime.now()))
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(180f, 92f, renderWidthDp = 212f, renderHeightDp = 124f),
            ResponsiveBreakpoint(280f, 130f, renderWidthDp = 300f, renderHeightDp = 146f),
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
                    defaultHeightDp = 144,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    renderOne(context, settings, next, wPx, hPx, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 720)
            val backdrop = renderDuoBackdrop(scheme, w, h, dp)

            val views = RemoteViews(context.packageName, R.layout.widget_pill_duo)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setImageViewIcon(R.id.duo_bg, backdrop.toLosslessIcon())
            views.setOnClickPendingIntent(R.id.duo_left_hit, Notifications.openApp(context, Notifications.TAB_ALARMS))
            views.setOnClickPendingIntent(R.id.duo_right_hit, Notifications.openApp(context, Notifications.TAB_TIMERS))

            val use24h = DateFormat.is24HourFormat(context)
            val leftW = wDp * 0.62f
            val rightDim = minOf(wDp * 0.35f, hDp)
            val timeDp = minOf(leftW * 0.275f, hDp * 0.38f).coerceIn(26f, 54f)
            val subDp = (hDp * 0.088f).coerceIn(9.5f, 12.5f)
            val weekdayDp = (rightDim * 0.115f).coerceIn(9f, 13f)
            val dayNumDp = (rightDim * 0.32f).coerceIn(22f, 40f)

            views.setTextViewTextSize(R.id.duo_time, TypedValue.COMPLEX_UNIT_DIP, timeDp)
            views.setTextViewTextSize(R.id.duo_ampm, TypedValue.COMPLEX_UNIT_DIP, subDp)
            views.setTextViewTextSize(R.id.duo_alarm, TypedValue.COMPLEX_UNIT_DIP, subDp)
            views.setTextViewTextSize(R.id.duo_weekday, TypedValue.COMPLEX_UNIT_DIP, weekdayDp)
            views.setTextViewTextSize(R.id.duo_day, TypedValue.COMPLEX_UNIT_DIP, dayNumDp)

            val pillBg = scheme.primaryContainer.toArgb()
            val pillInk = scheme.onPrimaryContainer.toArgb()
            val alarmInk = WidgetRenderUtils.ensureContrastOn(scheme.tertiary.toArgb(), pillBg, pillInk, minRatio = 4.2f)
            views.setTextColor(R.id.duo_time, pillInk)
            views.setTextColor(R.id.duo_ampm, withAlpha(pillInk, 0.72f))
            views.setTextColor(R.id.duo_alarm, alarmInk)
            views.setTextColor(R.id.duo_weekday, withAlpha(scheme.onTertiaryContainer.toArgb(), 0.78f))
            views.setTextColor(R.id.duo_day, scheme.onTertiaryContainer.toArgb())

            views.setViewVisibility(R.id.duo_ampm, if (use24h) View.GONE else View.VISIBLE)
            if (next != null) {
                val tag = formatHorizonTag(next.second.toLocalTime(), use24h)
                views.setViewVisibility(R.id.duo_alarm, View.VISIBLE)
                views.setTextViewText(R.id.duo_alarm, if (use24h) tag else "· $tag")
            } else {
                views.setViewVisibility(R.id.duo_alarm, View.GONE)
            }

            return views
        }

        internal fun renderDuoBackdrop(scheme: ColorScheme, w: Int, h: Int, dp: Float): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()
            val pad = 3f * dp
            val gap = 8f * dp
            val splitX = wf * 0.62f

            // Left stadium pill (primaryContainer ceramic sheen).
            val pillRect = RectF(pad, pad, splitX - gap / 2f, hf - pad)
            val pillRadius = minOf(pillRect.width(), pillRect.height()) * 0.48f
            val pBase = scheme.primaryContainer.toArgb()
            val pTop = blendArgb(pBase, scheme.surface.toArgb(), 0.14f)
            val pBot = blendArgb(pBase, scheme.primary.toArgb(), 0.11f)
            canvas.drawRoundRect(
                pillRect, pillRadius, pillRadius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, pillRect.top, 0f, pillRect.bottom, pTop, pBot, Shader.TileMode.CLAMP)
                },
            )
            canvas.drawRoundRect(
                pillRect, pillRadius, pillRadius,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * dp
                    color = withAlpha(scheme.primary.toArgb(), 0.25f)
                },
            )
            // Subtle inner dashed/hairline accent arc inside top of pill.
            val dotR = 3.2f * dp
            canvas.drawCircle(
                pillRect.centerX(),
                pillRect.top + 11f * dp,
                dotR,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(scheme.tertiary.toArgb(), 0.65f) },
            )

            // Right coral Cookie9Sided date medallion (tertiaryContainer sheen).
            val cookieL = splitX + gap / 2f
            val cookieR = wf - pad
            val cookiePath = MaterialShapes.Cookie9Sided.fillRect(
                l = cookieL,
                t = pad,
                r = cookieR,
                b = hf - pad,
                uniform = true,
            )
            val tBase = scheme.tertiaryContainer.toArgb()
            val tTop = blendArgb(tBase, scheme.surface.toArgb(), 0.12f)
            val tBot = blendArgb(tBase, scheme.tertiary.toArgb(), 0.14f)
            canvas.drawPath(
                cookiePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, pad, 0f, hf - pad, tTop, tBot, Shader.TileMode.CLAMP)
                },
            )
            canvas.drawPath(
                cookiePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * dp
                    color = withAlpha(scheme.tertiary.toArgb(), 0.28f)
                },
            )

            return bitmap
        }
    }
}
