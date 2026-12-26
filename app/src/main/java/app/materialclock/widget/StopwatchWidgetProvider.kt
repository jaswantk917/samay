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
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.ClockActionReceiver
import app.materialclock.alarm.Notifications
import app.materialclock.core.Lap
import app.materialclock.core.Stopwatch
import app.materialclock.core.clockFormat
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.widget.WidgetRenderUtils.blendArgb
import app.materialclock.widget.WidgetRenderUtils.capBitmapSize
import app.materialclock.widget.WidgetRenderUtils.toLosslessIcon
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Interactive Precision Stopwatch widget (`3 × 2`).
 *
 * Delegates live counting-up to Android's zero-wakeup `Chronometer` when running, shows frozen
 * elapsed time when paused/idle, surfaces the latest lap badge, and provides one-tap Start/Pause,
 * Lap, and Reset pills synced two-way with Samay's Stopwatch tab and Live Update notification.
 */
class StopwatchWidgetProvider : AppWidgetProvider() {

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
        fun component(context: Context) = ComponentName(context, StopwatchWidgetProvider::class.java)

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

        fun previewViews(context: Context, settings: ClockSettings): RemoteViews {
            val sample = Stopwatch(
                running = false,
                accumulated = Duration.ofSeconds(84),
                laps = listOf(
                    Lap(2, Duration.ofSeconds(36), Duration.ofSeconds(84)),
                    Lap(1, Duration.ofSeconds(48), Duration.ofSeconds(48)),
                ),
            )
            val d = context.resources.displayMetrics.density
            return renderOne(
                context = context,
                settings = settings,
                sw = sample,
                rawW = (240 * d).roundToInt(),
                rawH = (142 * d).roundToInt(),
                wDp = 240f,
                hDp = 142f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe())
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(160f, 94f, renderWidthDp = 186f, renderHeightDp = 114f),
            ResponsiveBreakpoint(220f, 125f, renderWidthDp = 246f, renderHeightDp = 142f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val sw = store.stopwatchSafe()
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 224,
                    defaultHeightDp = 140,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    renderOne(context, settings, sw, wPx, hPx, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            sw: Stopwatch,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 680)
            val backdrop = renderChronoBackdrop(scheme, sw.running, w, h, dp)

            val views = RemoteViews(context.packageName, R.layout.widget_stopwatch)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_STOPWATCH))

            val nowElapsed = SystemClock.elapsedRealtime()
            val elapsed = sw.elapsed(nowElapsed)
            val hasProgress = elapsed > Duration.ZERO || sw.laps.isNotEmpty()
            val heroDp = minOf(wDp * 0.175f, hDp * 0.26f).coerceIn(22f, 36f)
            val titleDp = (hDp * 0.088f).coerceIn(10.5f, 13f)
            val latestLap = sw.laps.firstOrNull()

            if (sw.running) {
                val primaryInk = scheme.onPrimaryContainer.toArgb()
                val subInk = withAlpha(primaryInk, 0.78f)
                views.setImageViewIcon(R.id.sw_running_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.sw_state_flipper, 1)

                WidgetRenderUtils.tintLivePulse(views, R.id.sw_live_pulse, primaryInk)
                views.setTextColor(R.id.sw_run_title, subInk)
                views.setTextViewTextSize(R.id.sw_run_title, TypedValue.COMPLEX_UNIT_DIP, titleDp)
                views.setTextViewText(R.id.sw_run_title, "Running")

                views.setTextViewTextSize(R.id.sw_chrono, TypedValue.COMPLEX_UNIT_DIP, heroDp)
                views.setTextColor(R.id.sw_chrono, primaryInk)
                val base = nowElapsed - elapsed.toMillis().coerceAtLeast(0L)
                views.setChronometerCountDown(R.id.sw_chrono, false)
                views.setChronometer(R.id.sw_chrono, base, null, true)

                if (latestLap != null) {
                    views.setViewVisibility(R.id.sw_run_lap_pill, View.VISIBLE)
                    views.setInt(R.id.sw_run_lap_pill_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())
                    views.setTextColor(R.id.sw_run_lap_pill_text, scheme.onTertiaryContainer.toArgb())
                    views.setTextViewText(R.id.sw_run_lap_pill_text, "L${latestLap.index} · ${latestLap.split.clockFormat()}")
                } else {
                    views.setViewVisibility(R.id.sw_run_lap_pill, View.GONE)
                }

                views.setInt(R.id.sw_run_btn_pause_bg, "setColorFilter", primaryInk)
                views.setTextColor(R.id.sw_run_btn_pause_label, scheme.primaryContainer.toArgb())
                views.setOnClickPendingIntent(
                    R.id.sw_run_btn_pause,
                    Notifications.broadcast(context, ClockActionReceiver.ACTION_SW_TOGGLE, 801),
                )
                views.setInt(R.id.sw_run_btn_lap_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())
                views.setTextColor(R.id.sw_run_btn_lap_label, scheme.onTertiaryContainer.toArgb())
                views.setOnClickPendingIntent(
                    R.id.sw_run_btn_lap,
                    Notifications.broadcast(context, ClockActionReceiver.ACTION_SW_LAP, 802),
                )
            } else {
                val primaryInk = scheme.onSurface.toArgb()
                val subInk = scheme.onSurfaceVariant.toArgb()
                views.setImageViewIcon(R.id.sw_idle_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.sw_state_flipper, 0)
                views.setChronometer(R.id.sw_chrono, nowElapsed, null, false)

                views.setInt(R.id.sw_idle_icon, "setColorFilter", subInk)
                views.setTextColor(R.id.sw_idle_title, subInk)
                views.setTextViewTextSize(R.id.sw_idle_title, TypedValue.COMPLEX_UNIT_DIP, titleDp)
                views.setTextViewText(R.id.sw_idle_title, if (hasProgress) "Paused" else "Stopwatch")

                views.setTextViewTextSize(R.id.sw_static, TypedValue.COMPLEX_UNIT_DIP, heroDp)
                views.setTextColor(R.id.sw_static, primaryInk)
                views.setTextViewText(R.id.sw_static, elapsed.clockFormat())

                if (latestLap != null) {
                    views.setViewVisibility(R.id.sw_idle_lap_pill, View.VISIBLE)
                    views.setInt(R.id.sw_idle_lap_pill_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())
                    views.setTextColor(R.id.sw_idle_lap_pill_text, scheme.onTertiaryContainer.toArgb())
                    views.setTextViewText(R.id.sw_idle_lap_pill_text, "L${latestLap.index} · ${latestLap.split.clockFormat()}")
                } else {
                    views.setViewVisibility(R.id.sw_idle_lap_pill, View.GONE)
                }

                views.setInt(R.id.sw_idle_btn_toggle_bg, "setColorFilter", scheme.primaryContainer.toArgb())
                views.setTextColor(R.id.sw_idle_btn_toggle_label, scheme.onPrimaryContainer.toArgb())
                views.setTextViewText(R.id.sw_idle_btn_toggle_label, if (hasProgress) "Resume" else "Start")
                views.setOnClickPendingIntent(
                    R.id.sw_idle_btn_toggle,
                    Notifications.broadcast(context, ClockActionReceiver.ACTION_SW_TOGGLE, 801),
                )

                if (hasProgress) {
                    views.setViewVisibility(R.id.sw_idle_btn_reset, View.VISIBLE)
                    views.setInt(R.id.sw_idle_btn_reset_bg, "setColorFilter", scheme.secondaryContainer.toArgb())
                    views.setTextColor(R.id.sw_idle_btn_reset_label, scheme.onSecondaryContainer.toArgb())
                    views.setOnClickPendingIntent(
                        R.id.sw_idle_btn_reset,
                        Notifications.broadcast(context, ClockActionReceiver.ACTION_SW_RESET, 803),
                    )
                } else {
                    views.setViewVisibility(R.id.sw_idle_btn_reset, View.GONE)
                }
            }

            return views
        }

        internal fun renderChronoBackdrop(
            scheme: ColorScheme,
            running: Boolean,
            w: Int,
            h: Int,
            dp: Float,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()
            val corner = 26f * dp
            val cardRect = RectF(0f, 0f, wf, hf)
            val clip = Path().apply { addRoundRect(cardRect, corner, corner, Path.Direction.CW) }

            canvas.save()
            canvas.clipPath(clip)

            val base = if (running) scheme.primaryContainer.toArgb() else scheme.surfaceContainerHigh.toArgb()
            val sheen = blendArgb(base, scheme.surface.toArgb(), 0.12f)
            val depth = blendArgb(base, if (running) scheme.primary.toArgb() else scheme.secondaryContainer.toArgb(), 0.10f)
            canvas.drawRect(
                cardRect,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, wf, hf, sheen, depth, Shader.TileMode.CLAMP)
                },
            )

            // Precision motorsport chronograph tick dial arc etched in the right corner.
            val dialCx = wf - 14f * dp
            val dialCy = hf * 0.44f
            val rOuter = minOf(wf, hf) * 0.44f
            val rInner = rOuter - 7f * dp
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeCap = Paint.Cap.ROUND
            }
            for (i in 0 until 24) {
                val rad = (i * 15.0) * PI / 180.0
                val major = i % 6 == 0
                tickPaint.strokeWidth = (if (major) 2.0f else 1.2f) * dp
                tickPaint.color = withAlpha(
                    if (major && running) scheme.tertiary.toArgb() else scheme.primary.toArgb(),
                    if (major) 0.34f else 0.16f,
                )
                val ri = if (major) rInner - 3.5f * dp else rInner
                canvas.drawLine(
                    dialCx + (ri * cos(rad)).toFloat(),
                    dialCy + (ri * sin(rad)).toFloat(),
                    dialCx + (rOuter * cos(rad)).toFloat(),
                    dialCy + (rOuter * sin(rad)).toFloat(),
                    tickPaint,
                )
            }

            canvas.restore()

            val inset = 0.75f * dp
            canvas.drawRoundRect(
                RectF(inset, inset, wf - inset, hf - inset),
                corner - inset, corner - inset,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * dp
                    color = withAlpha(
                        if (running) scheme.primary.toArgb() else scheme.outlineVariant.toArgb(),
                        if (running) 0.28f else 0.34f,
                    )
                },
            )
            return bitmap
        }
    }
}
