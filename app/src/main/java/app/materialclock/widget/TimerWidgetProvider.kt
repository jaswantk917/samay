package app.materialclock.widget

import android.app.PendingIntent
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
import app.materialclock.core.ClockTimer
import app.materialclock.core.TimerHistory
import app.materialclock.core.TimerRun
import app.materialclock.core.TimerState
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tactile Quick Timer Deck home-screen widget.
 *
 * - Idle: sculpted card with a Samay Winder dial motif in the corner and a tri-tone M3 Expressive
 *   chord of 3 one-tap quick-start buttons that automatically promote your most-used recent
 *   durations (falling back to 1m / 5m / 10m).
 * - Running: luminous `primaryContainer` card with radar rings, progress bar, zero-wakeup live
 *   `Chronometer`, and 1-tap `Pause` + `+1m` pills.
 * - Paused: crisp remaining readout with `Resume` + `Cancel` pills.
 */
class TimerWidgetProvider : AppWidgetProvider() {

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
        private val DEFAULT_PRESETS = listOf(60, 300, 600)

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

        suspend fun refreshId(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            updateIds(app, AppWidgetManager.getInstance(app), intArrayOf(appWidgetId))
        }

        /** Returns 3 quick-start durations (seconds), promoting frequent recent runs first. */
        internal fun resolveQuickPresets(runs: List<TimerRun>, nowMillis: Long): Pair<List<Int>, Boolean> {
            val learned = TimerHistory.suggestions(runs, nowMillis, maxCount = 3).map { it.durationSeconds }
            val out = mutableListOf<Int>()
            learned.forEach { if (it !in out) out += it }
            DEFAULT_PRESETS.forEach { if (out.size < 3 && it !in out) out += it }
            return out.take(3) to learned.isNotEmpty()
        }

        fun previewViews(context: Context, settings: ClockSettings): RemoteViews {
            val d = context.resources.displayMetrics.density
            return render(
                context = context,
                settings = settings,
                timers = emptyList(),
                presets = DEFAULT_PRESETS,
                personalized = false,
                rawW = (240 * d).roundToInt(),
                rawH = (140 * d).roundToInt(),
                wDp = 240f,
                hDp = 140f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe())
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(160f, 90f, renderWidthDp = 186f, renderHeightDp = 114f),
            ResponsiveBreakpoint(220f, 125f, renderWidthDp = 246f, renderHeightDp = 140f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val timers = if (ClockStore.isUserUnlocked(context)) store.timersNow() else emptyList()
            val (presets, personalized) = resolveQuickPresets(store.timerHistorySafe(), System.currentTimeMillis())
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 220,
                    defaultHeightDp = 136,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    render(context, settings, timers, presets, personalized, wPx, hPx, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun render(
            context: Context,
            settings: ClockSettings,
            timers: List<ClockTimer>,
            presets: List<Int>,
            personalized: Boolean,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 680)
            val views = RemoteViews(context.packageName, R.layout.widget_timer)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_TIMERS))

            val primary = timers
                .filter { it.state == TimerState.RUNNING }
                .minByOrNull { it.deadlineElapsedMillis }
                ?: timers.firstOrNull()

            val nowElapsed = SystemClock.elapsedRealtime()
            val progressFraction = primary?.fractionLeft(nowElapsed)
            val backdrop = renderCardBackdrop(
                scheme = scheme,
                running = primary?.state == TimerState.RUNNING,
                active = primary != null,
                progressFraction = progressFraction ?: 0f,
                w = w,
                h = h,
                dp = dp,
            )

            if (primary != null) {
                val running = primary.state == TimerState.RUNNING
                val inkColor = if (running) scheme.onPrimaryContainer.toArgb() else scheme.onSurface.toArgb()
                val subInk = if (running) {
                    scheme.onPrimaryContainer.copy(alpha = 0.80f).toArgb()
                } else {
                    scheme.onSurfaceVariant.toArgb()
                }
                val btnFill = if (running) scheme.onPrimaryContainer.toArgb() else scheme.primaryContainer.toArgb()
                val btnInk = if (running) scheme.primaryContainer.toArgb() else scheme.onPrimaryContainer.toArgb()
                val secFill = if (running) scheme.tertiaryContainer.toArgb() else scheme.secondaryContainer.toArgb()
                val secInk = if (running) scheme.onTertiaryContainer.toArgb() else scheme.onSecondaryContainer.toArgb()

                val chronoDp = (minOf(wDp * 0.17f, hDp * 0.25f)).coerceIn(20f, 34f)
                val titleDp = (hDp * 0.09f).coerceIn(10.5f, 13f)

                views.setImageViewIcon(R.id.timer_active_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.timer_state_flipper, 1)
                if (running) {
                    views.setViewVisibility(R.id.timer_live_pulse, View.VISIBLE)
                    views.setViewVisibility(R.id.timer_icon, View.GONE)
                    WidgetRenderUtils.tintLivePulse(views, R.id.timer_live_pulse, inkColor)
                } else {
                    views.setViewVisibility(R.id.timer_live_pulse, View.GONE)
                    views.setViewVisibility(R.id.timer_icon, View.VISIBLE)
                    views.setInt(R.id.timer_icon, "setColorFilter", inkColor)
                }
                views.setTextColor(R.id.timer_title, subInk)
                views.setTextViewTextSize(R.id.timer_title, TypedValue.COMPLEX_UNIT_DIP, titleDp)
                views.setTextViewTextSize(R.id.timer_chrono, TypedValue.COMPLEX_UNIT_DIP, chronoDp)
                views.setTextViewTextSize(R.id.timer_paused_text, TypedValue.COMPLEX_UNIT_DIP, chronoDp)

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
                    views.setChronometer(R.id.timer_chrono, nowElapsed, null, false)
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
                val inkColor = scheme.onSurface.toArgb()
                val subInk = scheme.onSurfaceVariant.toArgb()
                val titleDp = (hDp * 0.10f).coerceIn(12f, 15f)
                val chipDp = (minOf(wDp * 0.068f, hDp * 0.125f)).coerceIn(11.5f, 15.5f)

                views.setImageViewIcon(R.id.timer_idle_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.timer_state_flipper, 0)
                views.setChronometer(R.id.timer_chrono, nowElapsed, null, false)
                views.setInt(R.id.idle_icon, "setColorFilter", scheme.primary.toArgb())
                views.setTextColor(R.id.idle_title, inkColor)
                views.setTextColor(R.id.idle_sub, subInk)
                views.setTextViewTextSize(R.id.idle_title, TypedValue.COMPLEX_UNIT_DIP, titleDp)
                views.setTextViewText(R.id.idle_title, if (personalized) "Your timers" else "Quick timer")
                views.setTextViewText(R.id.idle_sub, "Tap to start")

                val p0 = presets.getOrElse(0) { 60 }
                val p1 = presets.getOrElse(1) { 300 }
                val p2 = presets.getOrElse(2) { 600 }

                // Tri-tone M3 Expressive chord: primary · tertiary coral · secondary.
                bindQuickStart(
                    context, views, R.id.quick_1m, R.id.quick_1m_bg, R.id.quick_1m_label,
                    p0, 721, chipDp, scheme.primaryContainer.toArgb(), scheme.onPrimaryContainer.toArgb(),
                )
                bindQuickStart(
                    context, views, R.id.quick_5m, R.id.quick_5m_bg, R.id.quick_5m_label,
                    p1, 722, chipDp, scheme.tertiaryContainer.toArgb(), scheme.onTertiaryContainer.toArgb(),
                )
                bindQuickStart(
                    context, views, R.id.quick_10m, R.id.quick_10m_bg, R.id.quick_10m_label,
                    p2, 723, chipDp, scheme.secondaryContainer.toArgb(), scheme.onSecondaryContainer.toArgb(),
                )
            }
            return views
        }

        internal fun renderCardBackdrop(
            scheme: ColorScheme,
            running: Boolean,
            active: Boolean,
            progressFraction: Float,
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
            val clipPath = Path().apply { addRoundRect(cardRect, corner, corner, Path.Direction.CW) }

            canvas.save()
            canvas.clipPath(clipPath)

            if (active && running) {
                val base = scheme.primaryContainer.toArgb()
                val sheen = blendArgb(base, scheme.surface.toArgb(), 0.12f)
                val depth = blendArgb(base, scheme.primary.toArgb(), 0.10f)
                canvas.drawRect(
                    cardRect,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, 0f, wf, hf, sheen, depth, Shader.TileMode.CLAMP)
                    },
                )
                // Concentric precision radar arcs radiating from top-right.
                val ringCx = wf - 18f * dp
                val ringCy = 18f * dp
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.4f * dp
                    color = withAlpha(scheme.primary.toArgb(), 0.16f)
                }
                canvas.drawCircle(ringCx, ringCy, 28f * dp, ringPaint)
                canvas.drawCircle(ringCx, ringCy, 46f * dp, ringPaint)
                canvas.drawCircle(ringCx, ringCy, 64f * dp, ringPaint)

                // Top progress hairline ribbon showing time remaining.
                val padH = 16f * dp
                val barW = (wf - padH * 2f).coerceAtLeast(24f * dp)
                val barH = 4f * dp
                val barY = 7f * dp
                canvas.drawRoundRect(
                    RectF(padH, barY, padH + barW, barY + barH),
                    barH / 2f, barH / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(scheme.onPrimaryContainer.toArgb(), 0.14f)
                    },
                )
                canvas.drawRoundRect(
                    RectF(padH, barY, padH + barW * progressFraction.coerceIn(0.05f, 1f), barY + barH),
                    barH / 2f, barH / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scheme.primary.toArgb() },
                )
            } else {
                val base = scheme.surfaceContainerHigh.toArgb()
                val sheen = blendArgb(base, scheme.primaryContainer.toArgb(), 0.09f)
                canvas.drawRect(
                    cardRect,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, 0f, wf, hf, sheen, base, Shader.TileMode.CLAMP)
                    },
                )

                // Subtle Samay Winder dial tick arc tucked cleanly in the top-right corner.
                val dialCx = wf - 10f * dp
                val dialCy = 12f * dp
                val rOuter = 44f * dp
                val rInner = 37f * dp
                val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    strokeWidth = 1.6f * dp
                    strokeCap = Paint.Cap.ROUND
                    color = withAlpha(scheme.primary.toArgb(), 0.22f)
                }
                for (i in 0..10) {
                    val deg = 95.0 + i * 9.0
                    val rad = deg * PI / 180.0
                    val isMajor = i % 5 == 0
                    val rIn = if (isMajor) rInner - 3.5f * dp else rInner
                    tickPaint.color = withAlpha(
                        if (isMajor) scheme.tertiary.toArgb() else scheme.primary.toArgb(),
                        if (isMajor) 0.45f else 0.20f,
                    )
                    canvas.drawLine(
                        dialCx + (rIn * cos(rad)).toFloat(),
                        dialCy + (rIn * sin(rad)).toFloat(),
                        dialCx + (rOuter * cos(rad)).toFloat(),
                        dialCy + (rOuter * sin(rad)).toFloat(),
                        tickPaint,
                    )
                }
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
                        if (active && running) scheme.primary.toArgb() else scheme.outlineVariant.toArgb(),
                        if (active && running) 0.28f else 0.34f,
                    )
                },
            )
            return bitmap
        }

        private fun bindQuickStart(
            context: Context,
            views: RemoteViews,
            containerId: Int,
            bgId: Int,
            labelId: Int,
            seconds: Int,
            requestCode: Int,
            textDp: Float,
            fill: Int,
            ink: Int,
        ) {
            views.setInt(bgId, "setColorFilter", fill)
            views.setTextColor(labelId, ink)
            views.setTextViewText(labelId, TimerHistory.formatChip(seconds))
            views.setTextViewTextSize(labelId, TypedValue.COMPLEX_UNIT_DIP, textDp)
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
