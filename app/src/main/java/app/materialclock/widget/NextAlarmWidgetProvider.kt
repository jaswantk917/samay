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
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.ClockActionReceiver
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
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
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Expressive Next Alarm beacon card widget.
 *
 * Renders a sculpted tonal backdrop with a soft `SoftBurst` corner emblem, a live 7-day tactile
 * repeat-day dot strip (or 24h countdown runway for one-shots), dp-scaled zero-clipping
 * typography, and a one-tap Skip pill for repeating alarms. Zero periodic wakeups.
 */
class NextAlarmWidgetProvider : AppWidgetProvider() {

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
        private val DAY_ORDER = listOf(
            DayOfWeek.MONDAY to "M",
            DayOfWeek.TUESDAY to "T",
            DayOfWeek.WEDNESDAY to "W",
            DayOfWeek.THURSDAY to "T",
            DayOfWeek.FRIDAY to "F",
            DayOfWeek.SATURDAY to "S",
            DayOfWeek.SUNDAY to "S",
        )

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

        suspend fun refreshId(context: Context, appWidgetId: Int) {
            val app = context.applicationContext
            updateIds(app, AppWidgetManager.getInstance(app), intArrayOf(appWidgetId))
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
            val d = context.resources.displayMetrics.density
            return render(
                context = context,
                settings = settings,
                next = sample to at,
                now = now,
                rawW = (240 * d).roundToInt(),
                rawH = (146 * d).roundToInt(),
                wDp = 240f,
                hDp = 146f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe())
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(140f, 80f, renderWidthDp = 176f, renderHeightDp = 112f),
            ResponsiveBreakpoint(215f, 125f, renderWidthDp = 240f, renderHeightDp = 146f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val now = ZonedDateTime.now()
            val next = store.alarmsSafe().nextAlarm(now)
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 220,
                    defaultHeightDp = 140,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    render(context, settings, next, now, wPx, hPx, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun render(
            context: Context,
            settings: ClockSettings,
            next: Pair<Alarm, ZonedDateTime>?,
            now: ZonedDateTime,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 680)
            val backdrop = renderCardBackdrop(context, scheme, next, now, w, h, dp)

            val views = RemoteViews(context.packageName, R.layout.widget_next_alarm)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            val timeDp = (minOf(wDp * 0.16f, hDp * 0.225f)).coerceIn(20f, 32f)
            val metaDp = (hDp * 0.084f).coerceIn(10f, 12.5f)

            if (next != null) {
                val (alarm, at) = next
                val inkColor = scheme.onTertiaryContainer.toArgb()
                val subInk = withAlpha(inkColor, 0.82f)
                // Inverted punch-out pill guarantees >= 7:1 contrast on tertiaryContainer in both Light & Dark.
                val pillColor = inkColor
                val onPillColor = scheme.tertiaryContainer.toArgb()

                views.setImageViewIcon(R.id.alarm_active_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.alarm_state_flipper, 0)
                views.setTextViewTextSize(R.id.alarm_meta, TypedValue.COMPLEX_UNIT_DIP, metaDp)
                views.setTextViewTextSize(R.id.alarm_time, TypedValue.COMPLEX_UNIT_DIP, timeDp)
                views.setTextViewTextSize(R.id.alarm_sub, TypedValue.COMPLEX_UNIT_DIP, metaDp)

                views.setInt(R.id.alarm_icon, "setColorFilter", inkColor)
                views.setTextColor(R.id.alarm_meta, subInk)
                views.setTextColor(R.id.alarm_time, inkColor)
                views.setTextColor(R.id.alarm_sub, subInk)

                val dayStr = relativeDay(at.toLocalDate(), now.toLocalDate())
                val meta = listOfNotNull(dayStr, alarm.label.takeIf { it.isNotBlank() }).joinToString(" · ")
                val timeStr = DateFormat.getTimeFormat(context).format(Date(at.toInstant().toEpochMilli()))

                views.setTextViewText(R.id.alarm_meta, meta)
                views.setTextViewText(R.id.alarm_time, timeStr)
                val sub = if (alarm.snoozedUntilMillis != null) {
                    "Snoozed · ${humanUntil(now, at)}"
                } else {
                    "Rings in ${humanUntil(now, at)}"
                }
                views.setTextViewText(R.id.alarm_sub, sub)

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
                val inkColor = scheme.onSurface.toArgb()
                val subInk = scheme.onSurfaceVariant.toArgb()

                views.setImageViewIcon(R.id.alarm_quiet_bg, backdrop.toLosslessIcon())
                views.setDisplayedChild(R.id.alarm_state_flipper, 1)
                views.setTextViewTextSize(R.id.quiet_meta, TypedValue.COMPLEX_UNIT_DIP, metaDp)
                views.setTextViewTextSize(R.id.quiet_title, TypedValue.COMPLEX_UNIT_DIP, timeDp)
                views.setTextViewTextSize(R.id.quiet_sub, TypedValue.COMPLEX_UNIT_DIP, metaDp)

                views.setInt(R.id.quiet_icon, "setColorFilter", subInk)
                views.setTextColor(R.id.quiet_meta, subInk)
                views.setTextColor(R.id.quiet_title, inkColor)
                views.setTextColor(R.id.quiet_sub, subInk)
            }
            return views
        }

        internal fun renderCardBackdrop(
            context: Context,
            scheme: ColorScheme,
            next: Pair<Alarm, ZonedDateTime>?,
            now: ZonedDateTime,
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

            if (next != null) {
                val (alarm, at) = next
                val base = scheme.tertiaryContainer.toArgb()
                val ink = scheme.onTertiaryContainer.toArgb()
                val topSheen = blendArgb(base, scheme.surface.toArgb(), 0.08f)
                val bottomWarm = blendArgb(base, scheme.primaryContainer.toArgb(), 0.12f)
                canvas.drawRect(
                    cardRect,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, 0f, wf, hf, topSheen, bottomWarm, Shader.TileMode.CLAMP)
                    },
                )

                // Sculpted SoftBurst decorative watermark tucked into the bottom-right corner.
                val burstSize = minOf(wf, hf) * 0.92f
                val burstPath = MaterialShapes.SoftBurst.fillRect(
                    l = wf - burstSize * 0.68f,
                    t = hf - burstSize * 0.64f,
                    r = wf + burstSize * 0.24f,
                    b = hf + burstSize * 0.28f,
                    uniform = true,
                )
                canvas.drawPath(
                    burstPath,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(ink, 0.08f)
                    },
                )

                val padH = 16f * dp
                val stripBottom = hf - 10.5f * dp
                if (!alarm.isOneShot) {
                    // 7-day tactile repeat dot strip along the bottom edge with guaranteed contrast.
                    val pipSize = (16.5f * dp).coerceAtMost((wf - padH * 2f - 26f * dp) / 7f)
                    val gap = 5f * dp
                    val boldFont = loadTypeface(context, bold = true)
                    val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = boldFont
                        textSize = (pipSize * 0.54f).coerceIn(7.5f * dp, 10f * dp)
                        textAlign = Paint.Align.CENTER
                    }
                    val activeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = ink
                    }
                    val idleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(ink, 0.13f)
                    }
                    val nextDay = at.dayOfWeek
                    DAY_ORDER.forEachIndexed { idx, (day, letter) ->
                        val cx = padH + idx * (pipSize + gap) + pipSize / 2f
                        val cy = stripBottom - pipSize / 2f
                        val active = day in alarm.days
                        canvas.drawCircle(cx, cy, pipSize / 2f, if (active) activeFill else idleFill)
                        if (day == nextDay) {
                            canvas.drawCircle(
                                cx, cy, pipSize / 2f + 1.5f * dp,
                                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    style = Paint.Style.STROKE
                                    strokeWidth = 1.2f * dp
                                    color = withAlpha(ink, 0.50f)
                                },
                            )
                        }
                        letterPaint.color = if (active) base else withAlpha(ink, 0.56f)
                        val ty = cy - (letterPaint.ascent() + letterPaint.descent()) / 2f
                        canvas.drawText(letter, cx, ty, letterPaint)
                    }
                } else {
                    // One-shot countdown runway track (fills as alarm approaches within 24h).
                    val mins = Duration.between(now, at).toMinutes().coerceIn(0L, 1440L)
                    val closeness = (1f - mins / 1440f).coerceIn(0.08f, 1f)
                    val trackW = (wf - padH * 2f).coerceAtLeast(32f * dp)
                    val trackH = 6f * dp
                    val trackT = stripBottom - trackH - 3f * dp
                    canvas.drawRoundRect(
                        RectF(padH, trackT, padH + trackW, trackT + trackH),
                        trackH / 2f, trackH / 2f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(ink, 0.16f) },
                    )
                    canvas.drawRoundRect(
                        RectF(padH, trackT, padH + trackW * closeness, trackT + trackH),
                        trackH / 2f, trackH / 2f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink },
                    )
                }

                // Crisp subtle border.
                canvas.restore()
                val inset = 0.75f * dp
                canvas.drawRoundRect(
                    RectF(inset, inset, wf - inset, hf - inset),
                    corner - inset, corner - inset,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.1f * dp
                        color = withAlpha(ink, 0.20f)
                    },
                )
            } else {
                val base = scheme.surfaceContainerHigh.toArgb()
                val tint = blendArgb(base, scheme.primaryContainer.toArgb(), 0.08f)
                canvas.drawRect(
                    cardRect,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(0f, 0f, wf, hf, tint, base, Shader.TileMode.CLAMP)
                    },
                )

                // Serene moon & concentric quiet rings on the right edge.
                val moonCx = wf - 28f * dp
                val moonCy = hf * 0.52f
                val moonR = (minOf(wf, hf) * 0.22f).coerceIn(18f * dp, 30f * dp)
                val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.3f * dp
                    color = withAlpha(scheme.primary.toArgb(), 0.14f)
                }
                canvas.drawCircle(moonCx, moonCy, moonR * 1.45f, ringPaint)
                canvas.drawCircle(moonCx, moonCy, moonR * 2.05f, ringPaint)
                val crescent = Path().apply {
                    addCircle(moonCx, moonCy, moonR, Path.Direction.CW)
                }
                val cutout = Path().apply {
                    addCircle(moonCx + moonR * 0.42f, moonCy - moonR * 0.28f, moonR * 0.85f, Path.Direction.CW)
                }
                crescent.op(cutout, Path.Op.DIFFERENCE)
                canvas.drawPath(
                    crescent,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(scheme.primary.toArgb(), 0.24f)
                    },
                )

                canvas.restore()
                val inset = 0.75f * dp
                canvas.drawRoundRect(
                    RectF(inset, inset, wf - inset, hf - inset),
                    corner - inset, corner - inset,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.1f * dp
                        color = withAlpha(scheme.outlineVariant.toArgb(), 0.34f)
                    },
                )
            }

            return bitmap
        }

        private fun relativeDay(day: LocalDate, today: LocalDate): String = when (day) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        }
    }
}
