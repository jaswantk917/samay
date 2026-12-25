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
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.widget.WidgetRenderUtils.blendArgb
import app.materialclock.widget.WidgetRenderUtils.capBitmapSize
import app.materialclock.widget.WidgetRenderUtils.loadTypeface
import app.materialclock.widget.WidgetRenderUtils.toLosslessIcon
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class DayProgressSnapshot(
    val fraction: Float,
    val percent: Int,
    val remainingHours: Int,
    val remainingMinutes: Int,
    val phase: String,
    val isDaylight: Boolean,
) {
    val remainingLabel: String
        get() = when {
            remainingHours > 0 && remainingMinutes > 0 -> "${remainingHours}h ${remainingMinutes}m left"
            remainingHours > 0 -> "${remainingHours}h left"
            else -> "${remainingMinutes}m left"
        }
}

/**
 * Mindful Solar Day Progress widget (`4 × 2` wide wavy ribbon, auto-morphs to `2 × 2` circular
 * solar ring when resized compact!).
 *
 * Plots how much of today has elapsed with an expressive M3 wavy progress ribbon (wide) or
 * glowing radial arc (compact), a live sun/moon beacon at the current minute, poetic day phase,
 * remaining daylight hours, and a live zero-wakeup `TextClock`.
 */
class DayProgressWidgetProvider : AppWidgetProvider() {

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
        fun component(context: Context) = ComponentName(context, DayProgressWidgetProvider::class.java)

        fun refreshAll(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(component(app))
            if (ids.isEmpty()) return
            CoroutineScope(Dispatchers.Default).launch {
                updateIds(app, manager, ids)
            }
        }

        internal fun computeDaySnapshot(now: LocalTime): DayProgressSnapshot {
            val sec = now.toSecondOfDay().coerceIn(0, 86_399)
            val fraction = (sec / 86_400f).coerceIn(0f, 1f)
            val percent = (fraction * 100f).roundToInt().coerceIn(0, 100)
            val remMinutesTotal = ((86_400 - sec) / 60).coerceAtLeast(1)
            val remH = remMinutesTotal / 60
            val remM = remMinutesTotal % 60
            val hour = now.hour
            val phase = when (hour) {
                in 0..4 -> "Late night"
                in 5..6 -> "Dawn"
                in 7..11 -> "Morning"
                in 12..14 -> "Midday"
                in 15..16 -> "Afternoon"
                in 17..18 -> "Golden hour"
                in 19..21 -> "Evening"
                else -> "Night"
            }
            return DayProgressSnapshot(
                fraction = fraction,
                percent = percent,
                remainingHours = remH,
                remainingMinutes = remM,
                phase = phase,
                isDaylight = hour in 6..18,
            )
        }

        fun previewViews(context: Context, settings: ClockSettings, now: LocalTime = LocalTime.of(15, 20)): RemoteViews {
            val d = context.resources.displayMetrics.density
            return renderOne(
                context = context,
                settings = settings,
                now = now,
                rawW = (300 * d).roundToInt(),
                rawH = (148 * d).roundToInt(),
                wDp = 300f,
                hDp = 148f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), LocalTime.now())
            }
        }

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val now = LocalTime.now()
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(context, options, 290, 148) { wPx, hPx, wDp, hDp ->
                    renderOne(context, settings, now, wPx, hPx, wDp, hDp)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            now: LocalTime,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
        ): RemoteViews {
            val scheme = WidgetColours.resolveAppScheme(context, settings)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 880)
            val snap = computeDaySnapshot(now)
            val compact = wDp < hDp * 1.25f
            val use24h = DateFormat.is24HourFormat(context)

            val bitmap = if (compact) {
                renderCompactRingBackdrop(scheme, snap, w, h, dp)
            } else {
                renderWideWaveBackdrop(context, scheme, snap, use24h, w, h, dp)
            }

            val views = RemoteViews(context.packageName, R.layout.widget_day_progress)
            views.setImageViewIcon(R.id.day_bg, bitmap.toLosslessIcon(44 * 1024))
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            if (compact) {
                views.setViewVisibility(R.id.wide_header, View.GONE)
                views.setViewVisibility(R.id.compact_center, View.VISIBLE)
                val minDim = minOf(wDp, hDp)
                val clockDp = (minDim * 0.19f).coerceIn(18f, 34f)
                val pctDp = (minDim * 0.088f).coerceIn(9.5f, 13f)
                views.setTextViewTextSize(R.id.compact_clock, TypedValue.COMPLEX_UNIT_DIP, clockDp)
                views.setTextViewTextSize(R.id.compact_pct, TypedValue.COMPLEX_UNIT_DIP, pctDp)
                views.setTextColor(R.id.compact_clock, scheme.onSurface.toArgb())
                views.setTextColor(R.id.compact_pct, scheme.tertiary.toArgb())
                views.setTextViewText(R.id.compact_pct, "${snap.percent}% · ${snap.phase}")
            } else {
                views.setViewVisibility(R.id.wide_header, View.VISIBLE)
                views.setViewVisibility(R.id.compact_center, View.GONE)
                val phaseDp = (hDp * 0.082f).coerceIn(10f, 12.5f)
                val heroDp = (minOf(wDp * 0.095f, hDp * 0.175f)).coerceIn(18f, 26f)
                val clockDp = (minOf(wDp * 0.088f, hDp * 0.165f)).coerceIn(16f, 24f)
                val remDp = (hDp * 0.076f).coerceIn(9.5f, 11.5f)

                views.setTextViewTextSize(R.id.day_phase, TypedValue.COMPLEX_UNIT_DIP, phaseDp)
                views.setTextViewTextSize(R.id.day_percent, TypedValue.COMPLEX_UNIT_DIP, heroDp)
                views.setTextViewTextSize(R.id.day_clock, TypedValue.COMPLEX_UNIT_DIP, clockDp)
                views.setTextViewTextSize(R.id.day_remaining, TypedValue.COMPLEX_UNIT_DIP, remDp)

                views.setTextColor(R.id.day_phase, scheme.onSurfaceVariant.toArgb())
                views.setTextColor(R.id.day_percent, scheme.onSurface.toArgb())
                views.setTextColor(R.id.day_clock, scheme.primary.toArgb())
                views.setTextColor(R.id.day_remaining, scheme.onTertiaryContainer.toArgb())
                views.setInt(R.id.day_remaining_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())

                views.setTextViewText(R.id.day_phase, snap.phase)
                views.setTextViewText(R.id.day_percent, "${snap.percent}% of day")
                views.setTextViewText(R.id.day_remaining, snap.remainingLabel)
            }
            return views
        }

        internal fun renderWideWaveBackdrop(
            context: Context,
            scheme: ColorScheme,
            snap: DayProgressSnapshot,
            use24h: Boolean,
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

            // Atmospheric tinted card background.
            val base = scheme.surfaceContainerHigh.toArgb()
            val glowColor = if (snap.isDaylight) scheme.primaryContainer.toArgb() else scheme.secondaryContainer.toArgb()
            canvas.drawRoundRect(
                cardRect, corner, corner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, wf, hf,
                        blendArgb(base, glowColor, 0.14f),
                        blendArgb(base, scheme.surfaceContainerHighest.toArgb(), 0.20f),
                        Shader.TileMode.CLAMP,
                    )
                },
            )
            val inset = 0.75f * dp
            canvas.drawRoundRect(
                RectF(inset, inset, wf - inset, hf - inset),
                corner - inset, corner - inset,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * dp
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.36f)
                },
            )

            // Wavy expressive solar ribbon along the lower band.
            val padH = 18f * dp
            val trackW = (wf - padH * 2f).coerceAtLeast(40f * dp)
            val waveY = hf * 0.67f
            val amp = (hf * 0.052f).coerceIn(3.5f * dp, 7.5f * dp)
            val cycles = 5.5f
            val frac = snap.fraction.coerceIn(0.02f, 0.98f)
            val splitX = padH + trackW * frac

            // Remaining muted smooth track.
            val remainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4.5f * dp
                strokeCap = Paint.Cap.ROUND
                color = withAlpha(scheme.outlineVariant.toArgb(), 0.44f)
            }
            canvas.drawLine(splitX, waveY, padH + trackW, waveY, remainPaint)

            // Elapsed undulating M3 wavy progress ribbon.
            val steps = 80
            val wavePath = Path()
            var endWaveY = waveY
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val x = padH + trackW * frac * t
                val y = waveY + sin(t * frac * cycles * 2.0 * PI).toFloat() * amp
                if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
                endWaveY = y
            }

            // Soft aura behind wavy ribbon.
            canvas.drawPath(
                wavePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 12f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = withAlpha(scheme.tertiary.toArgb(), 0.16f)
                },
            )
            // Crisp gradient wave core.
            canvas.drawPath(
                wavePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 5f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    shader = LinearGradient(
                        padH, 0f, splitX.coerceAtLeast(padH + 1f), 0f,
                        scheme.primary.toArgb(),
                        scheme.tertiary.toArgb(),
                        Shader.TileMode.CLAMP,
                    )
                },
            )

            // Glowing sun/moon beacon right at the tip of the wave.
            drawBeacon(canvas, splitX, endWaveY, snap.isDaylight, scheme, dp)

            // Bottom cardinal timeline markers: 12a · 6a · 12p · 6p · 12a.
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = loadTypeface(context, bold = false)
                textSize = 9.5f * dp
                color = withAlpha(scheme.onSurfaceVariant.toArgb(), 0.70f)
                textAlign = Paint.Align.CENTER
            }
            val axisY = hf - 10f * dp
            val labels = if (use24h) {
                listOf(0f to "00", 0.25f to "06", 0.50f to "12", 0.75f to "18", 1f to "24")
            } else {
                listOf(0f to "12a", 0.25f to "6a", 0.50f to "12p", 0.75f to "6p", 1f to "12a")
            }
            labels.forEach { (f, text) ->
                val x = (padH + trackW * f).coerceIn(padH + 8f * dp, padH + trackW - 8f * dp)
                canvas.drawText(text, x, axisY, axisPaint)
            }

            return bitmap
        }

        internal fun renderCompactRingBackdrop(
            scheme: ColorScheme,
            snap: DayProgressSnapshot,
            w: Int,
            h: Int,
            dp: Float,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()
            val minDim = minOf(wf, hf)
            val corner = 28f * dp
            val cardRect = RectF(0f, 0f, wf, hf)

            canvas.drawRoundRect(
                cardRect, corner, corner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, wf, hf,
                        blendArgb(scheme.surfaceContainerHigh.toArgb(), scheme.primaryContainer.toArgb(), 0.12f),
                        scheme.surfaceContainerHigh.toArgb(),
                        Shader.TileMode.CLAMP,
                    )
                },
            )
            val inset = 0.75f * dp
            canvas.drawRoundRect(
                RectF(inset, inset, wf - inset, hf - inset),
                corner - inset, corner - inset,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * dp
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.36f)
                },
            )

            val cx = wf / 2f
            val cy = hf / 2f
            val strokeW = (minDim * 0.062f).coerceIn(5.5f * dp, 10f * dp)
            val ringR = minDim * 0.39f
            val oval = RectF(cx - ringR, cy - ringR, cx + ringR, cy + ringR)

            // Muted background track ring.
            canvas.drawCircle(
                cx, cy, ringR,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.36f)
                },
            )

            // Sweep arc.
            val sweep = (snap.fraction * 360f).coerceIn(8f, 358f)
            canvas.drawArc(
                oval, -90f, sweep, false,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    strokeCap = Paint.Cap.ROUND
                    shader = LinearGradient(
                        cx - ringR, cy - ringR, cx + ringR, cy + ringR,
                        scheme.primary.toArgb(),
                        scheme.tertiary.toArgb(),
                        Shader.TileMode.CLAMP,
                    )
                },
            )

            // Orbiting beacon at tip of arc.
            val angleRad = (-90.0 + sweep) * PI / 180.0
            val bx = cx + (ringR * cos(angleRad)).toFloat()
            val by = cy + (ringR * sin(angleRad)).toFloat()
            drawBeacon(canvas, bx, by, snap.isDaylight, scheme, dp)

            return bitmap
        }

        private fun drawBeacon(
            canvas: Canvas,
            x: Float,
            y: Float,
            isDaylight: Boolean,
            scheme: ColorScheme,
            dp: Float,
        ) {
            val coreColor = if (isDaylight) scheme.tertiary.toArgb() else scheme.primary.toArgb()
            canvas.drawCircle(
                x, y, 14f * dp,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        x, y, 14f * dp,
                        withAlpha(coreColor, 0.38f), 0,
                        Shader.TileMode.CLAMP,
                    )
                },
            )
            canvas.drawCircle(
                x, y, 7.2f * dp,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = scheme.surfaceContainerHigh.toArgb() },
            )
            canvas.drawCircle(
                x, y, 5.2f * dp,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = coreColor },
            )
        }
    }
}
