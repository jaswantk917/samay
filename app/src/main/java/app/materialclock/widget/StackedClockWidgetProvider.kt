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
import app.materialclock.widget.WidgetRenderUtils.toLosslessIcon
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Expressive Stacked Digital Clock widget.
 *
 * Draws a sculpted Material 3 Expressive 12-sided cookie medallion — subtle ceramic sheen,
 * 12 inner bezel constellation dots, crisp double-rim finish, and a subtle aperture pill — to a
 * lossless WEBP `Icon`, then overlays synchronized zero-wakeup `TextClock`s in duotone contrast.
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

        suspend fun refreshId(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            updateIds(app, AppWidgetManager.getInstance(app), intArrayOf(appWidgetId))
        }

        fun previewViews(context: Context, settings: ClockSettings, next: Pair<Alarm, ZonedDateTime>? = null): RemoteViews {
            val density = context.resources.displayMetrics.density
            val px = (176 * density).roundToInt().coerceAtLeast(176)
            return renderOne(context, settings, next, px, px, 176f, 176f)
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.alarmsSafe().nextAlarm(ZonedDateTime.now()))
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(110f, 110f, renderWidthDp = 144f, renderHeightDp = 144f),
            ResponsiveBreakpoint(176f, 176f, renderWidthDp = 188f, renderHeightDp = 188f),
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
                    defaultWidthDp = 150,
                    defaultHeightDp = 150,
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
            w: Int,
            h: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val minDimDp = minOf(wDp, hDp)
            // Scale numerals & metadata in dp (immune to system fontScale) so the bottom aperture
            // stays comfortably inside the inscribed circle of Cookie12Sided with zero edge clipping.
            val digitDp = (minDimDp * 0.275f).coerceIn(28f, 62f)
            val metaDp = (minDimDp * 0.064f).coerceIn(8.5f, 12.5f)

            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (cw, ch, _) = WidgetRenderUtils.capBitmapSize(w, h, density, maxEdgePx = 520)
            val bitmap = renderCookieMedallion(
                w = cw,
                h = ch,
                scheme = scheme,
            )
            val views = RemoteViews(context.packageName, R.layout.widget_stacked_clock)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 28f)
            views.setImageViewIcon(R.id.shape_bg, bitmap.toLosslessIcon())
            views.setTextViewTextSize(R.id.clock_hour, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.clock_minute, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.clock_date, TypedValue.COMPLEX_UNIT_DIP, metaDp)
            views.setTextViewTextSize(R.id.clock_alarm, TypedValue.COMPLEX_UNIT_DIP, metaDp)
            val containerBg = scheme.primaryContainer.toArgb()
            val primaryInk = scheme.onPrimaryContainer.toArgb()
            val minuteInk = WidgetRenderUtils.ensureContrastOn(
                scheme.tertiary.toArgb(), containerBg, primaryInk, minRatio = 4.3f,
            )

            views.setTextColor(R.id.clock_hour, primaryInk)
            views.setTextColor(R.id.clock_minute, minuteInk)
            views.setTextColor(R.id.clock_date, withAlpha(primaryInk, 0.80f))

            if (next != null) {
                val use24h = DateFormat.is24HourFormat(context)
                val tag = formatHorizonTag(next.second.toLocalTime(), use24h)
                views.setViewVisibility(R.id.clock_alarm, View.VISIBLE)
                views.setTextViewText(R.id.clock_alarm, "· $tag")
                views.setTextColor(R.id.clock_alarm, minuteInk)
            } else {
                views.setViewVisibility(R.id.clock_alarm, View.GONE)
            }

            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))
            return views
        }

        internal fun renderCookieMedallion(w: Int, h: Int, scheme: ColorScheme): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val minDim = minOf(w, h).toFloat()
            val pad = minDim * 0.03f
            val path = MaterialShapes.Cookie12Sided.fillRect(
                l = pad,
                t = pad,
                r = w - pad,
                b = h - pad,
                uniform = true,
            )

            val baseFill = scheme.primaryContainer.toArgb()
            val topHighlight = blendArgb(baseFill, scheme.surface.toArgb(), 0.14f)
            val bottomDepth = blendArgb(baseFill, scheme.primary.toArgb(), 0.12f)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, pad, 0f, h - pad,
                    topHighlight, bottomDepth,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(path, fillPaint)

            // Subtle inner concentric hairline ring + scallop constellation pips (skip 6 o'clock
            // so the bottom date/alarm aperture sits in pure clean breathing room).
            val cx = w / 2f
            val cy = h / 2f
            val ringR = minDim * 0.395f
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            val dotR = (minDim * 0.0115f).coerceAtLeast(1.8f)
            val accentDot = WidgetRenderUtils.ensureContrastOn(
                scheme.tertiary.toArgb(), baseFill, scheme.onPrimaryContainer.toArgb(), minRatio = 3.2f,
            )
            for (i in 0 until 12) {
                if (i == 6) continue
                val angle = (i * 30.0 - 90.0) * PI / 180.0
                val dx = cx + (ringR * cos(angle)).toFloat()
                val dy = cy + (ringR * sin(angle)).toFloat()
                val r = if (i % 3 == 0) dotR * 1.45f else dotR
                dotPaint.color = withAlpha(
                    if (i % 3 == 0) accentDot else scheme.onPrimaryContainer.toArgb(),
                    if (i % 3 == 0) 0.45f else 0.22f,
                )
                canvas.drawCircle(dx, dy, r, dotPaint)
            }

            // Crisp outer bezel rim + subtle inner specular edge.
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = minDim * 0.016f
                color = withAlpha(scheme.primary.toArgb(), 0.28f)
            }
            canvas.drawPath(path, rimPaint)

            // Subtle tonal pill anchor behind the bottom date/alarm line.
            val pillW = minDim * 0.48f
            val pillH = minDim * 0.105f
            val pillTop = cy + minDim * 0.22f
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = withAlpha(scheme.onPrimaryContainer.toArgb(), 0.08f)
            }
            canvas.drawRoundRect(
                RectF(cx - pillW / 2f, pillTop, cx + pillW / 2f, pillTop + pillH),
                pillH / 2f,
                pillH / 2f,
                pillPaint,
            )

            return bitmap
        }
    }
}
