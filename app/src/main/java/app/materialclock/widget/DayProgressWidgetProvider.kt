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
import app.materialclock.data.WidgetThemeConfig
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
    /** Coarse remaining hours so it never contradicts the live minute TextClock between 30m ticks. */
    val remainingLabel: String
        get() {
            val roundedHours = ((remainingHours * 60 + remainingMinutes + 30) / 60).coerceAtLeast(0)
            return when {
                roundedHours >= 1 -> "~${roundedHours}h left"
                else -> "<1h left"
            }
        }
}

/**
 * Mindful Solar Day Progress widget (`4 × 2` wide wavy ribbon, auto-morphs to `2 × 2` circular
 * solar ring when resized compact!).
 *
 * Plots how much of today has elapsed with an expressive M3 wavy progress ribbon (wide) or
 * glowing radial arc (compact), a live sun/moon beacon anchored dead-center on the track
 * centerline, poetic day phase, live date pill, and a live zero-wakeup `TextClock`.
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

        suspend fun refreshId(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            updateIds(app, AppWidgetManager.getInstance(app), intArrayOf(appWidgetId))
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

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(115f, 110f, renderWidthDp = 158f, renderHeightDp = 158f),
            ResponsiveBreakpoint(225f, 110f, renderWidthDp = 290f, renderHeightDp = 148f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val now = LocalTime.now()
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 290,
                    defaultHeightDp = 148,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    renderOne(context, settings, now, wPx, hPx, wDp, hDp, theme)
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
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 740)
            val snap = computeDaySnapshot(now)
            val compact = wDp < hDp * 1.25f
            val use24h = DateFormat.is24HourFormat(context)
            val pulseColor = if (snap.isDaylight) scheme.tertiary.toArgb() else scheme.primary.toArgb()

            val bitmap = if (compact) {
                renderCompactRingBackdrop(scheme, snap, w, h, dp)
            } else {
                renderWideWaveBackdrop(context, scheme, snap, use24h, w, h, dp)
            }

            val views = RemoteViews(context.packageName, R.layout.widget_day_progress)
            WidgetRenderUtils.applyLaunchMorphOutline(views, if (compact) 28f else 26f)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            if (compact) {
                views.setImageViewIcon(R.id.day_compact_bg, bitmap.toLosslessIcon(40 * 1024))
                views.setDisplayedChild(R.id.day_mode_flipper, 1)
                val minDim = minOf(wDp, hDp)
                val clockDp = (minDim * 0.19f).coerceIn(18f, 34f)
                val pctDp = (minDim * 0.088f).coerceIn(9.5f, 13f)
                views.setTextViewTextSize(R.id.compact_clock, TypedValue.COMPLEX_UNIT_DIP, clockDp)
                views.setTextViewTextSize(R.id.compact_pct, TypedValue.COMPLEX_UNIT_DIP, pctDp)
                views.setTextColor(R.id.compact_clock, scheme.onSurface.toArgb())
                views.setTextColor(R.id.compact_pct, scheme.tertiary.toArgb())
                views.setTextViewText(R.id.compact_pct, "${snap.percent}% · ${snap.phase}")
                WidgetRenderUtils.tintLivePulse(views, R.id.day_compact_pulse, pulseColor)
            } else {
                views.setImageViewIcon(R.id.day_wide_bg, bitmap.toLosslessIcon(44 * 1024))
                views.setDisplayedChild(R.id.day_mode_flipper, 0)
                val phaseDp = (hDp * 0.080f).coerceIn(10f, 12.5f)
                val heroDp = (minOf(wDp * 0.095f, hDp * 0.175f)).coerceIn(18f, 26f)
                val clockDp = (minOf(wDp * 0.088f, hDp * 0.165f)).coerceIn(16f, 24f)
                val pillDp = (hDp * 0.074f).coerceIn(9.5f, 11.5f)

                views.setTextViewTextSize(R.id.day_phase, TypedValue.COMPLEX_UNIT_DIP, phaseDp)
                views.setTextViewTextSize(R.id.day_percent, TypedValue.COMPLEX_UNIT_DIP, heroDp)
                views.setTextViewTextSize(R.id.day_clock, TypedValue.COMPLEX_UNIT_DIP, clockDp)
                views.setTextViewTextSize(R.id.day_date_pill, TypedValue.COMPLEX_UNIT_DIP, pillDp)

                views.setTextColor(R.id.day_phase, scheme.onSurfaceVariant.toArgb())
                views.setTextColor(R.id.day_percent, scheme.onSurface.toArgb())
                views.setTextColor(R.id.day_clock, scheme.primary.toArgb())
                views.setTextColor(R.id.day_date_pill, scheme.onTertiaryContainer.toArgb())
                views.setInt(R.id.day_remaining_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())
                WidgetRenderUtils.tintLivePulse(views, R.id.day_live_pulse, pulseColor)

                views.setTextViewText(R.id.day_phase, "${snap.phase} · ${snap.remainingLabel}")
                views.setTextViewText(R.id.day_percent, "${snap.percent}% of day")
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

            // Expressive M3 wavy solar ribbon anchored dead-center on waveY at both start & beacon.
            val padH = 18f * dp
            val startX = padH
            val endX = (wf - padH).coerceAtLeast(startX + 40f * dp)
            val trackW = endX - startX
            val waveY = hf * 0.63f
            val amp = (hf * 0.050f).coerceIn(3.5f * dp, 7.0f * dp)
            val frac = snap.fraction.coerceIn(0.02f, 0.98f)
            val splitX = startX + trackW * frac

            // Remaining muted straight track starts cleanly after an M3 Expressive stop-gap so it
            // never collides with or kinks against the glowing beacon.
            val beaconGap = 11.5f * dp
            val remainStart = splitX + beaconGap
            if (remainStart < endX - 2f * dp) {
                val remainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 4.2f * dp
                    strokeCap = Paint.Cap.ROUND
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.44f)
                }
                canvas.drawLine(remainStart, waveY, endX, waveY, remainPaint)
            }

            // Elapsed undulating sine wave phase-locked at splitX with smoothstep end tapering:
            // guaranteed to meet (splitX, waveY) horizontally with zero discontinuity at any %.
            val wavelength = (trackW / 5.5f).coerceAtLeast(28f * dp)
            val steps = 96
            val wavePath = Path()
            fun smoothstep(v: Float): Float {
                val c = v.coerceIn(0f, 1f)
                return c * c * (3f - 2f * c)
            }
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val x = startX + (splitX - startX) * t
                val distTip = splitX - x
                val distStart = x - startX
                val env = smoothstep(distTip / (14f * dp)) * smoothstep(distStart / (8f * dp))
                val y = waveY - sin(distTip / wavelength * 2.0 * PI).toFloat() * amp * env
                if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
            }

            // Soft ambient aura behind wavy ribbon.
            canvas.drawPath(
                wavePath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 11.5f * dp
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
                    strokeWidth = 4.8f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    shader = LinearGradient(
                        startX, 0f, splitX.coerceAtLeast(startX + 1f), 0f,
                        scheme.primary.toArgb(),
                        scheme.tertiary.toArgb(),
                        Shader.TileMode.CLAMP,
                    )
                },
            )

            // Glowing beacon locked dead-center on (splitX, waveY).
            drawBeacon(canvas, splitX, waveY, snap.isDaylight, scheme, dp)

            // Bottom cardinal timeline markers flush-aligned with startX and endX.
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = loadTypeface(context, bold = false)
                textSize = 9.5f * dp
                color = withAlpha(scheme.onSurfaceVariant.toArgb(), 0.72f)
            }
            val axisY = hf - 11f * dp
            val labels = if (use24h) {
                listOf(0f to "00", 0.25f to "06", 0.50f to "12", 0.75f to "18", 1f to "24")
            } else {
                listOf(0f to "12a", 0.25f to "6a", 0.50f to "12p", 0.75f to "6p", 1f to "12a")
            }
            labels.forEachIndexed { idx, (f, text) ->
                axisPaint.textAlign = when (idx) {
                    0 -> Paint.Align.LEFT
                    labels.lastIndex -> Paint.Align.RIGHT
                    else -> Paint.Align.CENTER
                }
                val x = startX + trackW * f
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
