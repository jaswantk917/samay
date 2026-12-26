package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.text.format.DateFormat
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.screens.collectHorizonPins
import app.materialclock.ui.screens.formatHorizonTag
import app.materialclock.ui.screens.formatRunway
import app.materialclock.ui.screens.layoutHorizonCallouts
import app.materialclock.ui.screens.solarHeight
import app.materialclock.widget.WidgetRenderUtils.blendArgb
import app.materialclock.widget.WidgetRenderUtils.capBitmapSize
import app.materialclock.widget.WidgetRenderUtils.fitEllipsized
import app.materialclock.widget.WidgetRenderUtils.loadTypeface
import app.materialclock.widget.WidgetRenderUtils.toLosslessIcon
import app.materialclock.widget.WidgetRenderUtils.withAlpha
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 24-Hour Solar Alarm Horizon home-screen widget.
 *
 * Brings Samay's signature solar day/night timeline directly to the home screen: plots the next
 * 24 hours of daylight and starry night, traces a glowing sleep-runway ribbon from Now to your
 * next alarm, places sun/moon sky markers at zenith and nadir, and labels active alarms with
 * non-overlapping ring-time pills (`6:40a`, `7:15a`).
 */
class HorizonWidgetProvider : AppWidgetProvider() {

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
        private const val HORIZON_MINUTES = 24 * 60

        fun component(context: Context) = ComponentName(context, HorizonWidgetProvider::class.java)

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

        fun previewViews(context: Context, settings: ClockSettings, alarms: List<Alarm>? = null): RemoteViews {
            val now = ZonedDateTime.now()
            val sampleAlarms = alarms?.takeIf { it.any { a -> a.enabled } } ?: listOf(
                Alarm(1L, LocalTime.of(6, 40), "Gym", Alarm.WEEKDAYS),
                Alarm(2L, LocalTime.of(7, 15), "Work", Alarm.WEEKDAYS),
            )
            val d = context.resources.displayMetrics.density
            val w = (310 * d).roundToInt().coerceAtLeast(310)
            val h = (164 * d).roundToInt().coerceAtLeast(164)
            return renderOne(context, settings, sampleAlarms, now, w, h, d)
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.alarmsSafe())
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(180f, 100f, renderWidthDp = 216f, renderHeightDp = 138f),
            ResponsiveBreakpoint(280f, 130f, renderWidthDp = 310f, renderHeightDp = 158f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val alarms = store.alarmsSafe()
            val now = ZonedDateTime.now()
            val density = context.resources.displayMetrics.density
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 280,
                    defaultHeightDp = 150,
                    minPx = 140,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, _, _ ->
                    renderOne(context, settings, alarms, now, wPx, hPx, density, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            alarms: List<Alarm>,
            now: ZonedDateTime,
            rawW: Int,
            rawH: Int,
            density: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 760)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawHorizonBitmap(context, canvas, settings, alarms, now, w.toFloat(), h.toFloat(), dp, theme)

            val views = RemoteViews(context.packageName, R.layout.widget_horizon)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setImageViewIcon(R.id.horizon_image, bitmap.toLosslessIcon(48 * 1024))
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))
            return views
        }

        internal fun drawHorizonBitmap(
            context: Context,
            canvas: Canvas,
            settings: ClockSettings,
            alarms: List<Alarm>,
            now: ZonedDateTime,
            w: Float,
            h: Float,
            dp: Float,
            theme: WidgetThemeConfig? = null,
        ) {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val cardColor = scheme.surfaceContainerHigh.toArgb()
            val surfaceHighest = scheme.surfaceContainerHighest.toArgb()
            val onSurface = scheme.onSurface.toArgb()
            val onVariant = scheme.onSurfaceVariant.toArgb()
            val primary = scheme.primary.toArgb()
            val primaryContainer = scheme.primaryContainer.toArgb()
            val secondaryContainer = scheme.secondaryContainer.toArgb()
            val tertiary = scheme.tertiary.toArgb()
            val tertiaryContainer = scheme.tertiaryContainer.toArgb()
            val onTertiaryContainer = scheme.onTertiaryContainer.toArgb()
            val outlineVariant = scheme.outlineVariant.toArgb()

            val baseFont = loadTypeface(context, bold = false)
            val boldFont = loadTypeface(context, bold = true)

            val corner = 26f * dp
            val cardRect = RectF(0f, 0f, w, h)
            val cardPath = Path().apply { addRoundRect(cardRect, corner, corner, Path.Direction.CW) }

            // Atmospheric sky-tinted card sheen.
            val topTint = blendArgb(cardColor, primaryContainer, 0.10f)
            val bottomTint = blendArgb(cardColor, secondaryContainer, 0.08f)
            canvas.drawPath(
                cardPath,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, h, topTint, bottomTint, Shader.TileMode.CLAMP)
                },
            )

            // Crisp tactile hairline inner rim.
            val rimInset = 0.75f * dp
            canvas.drawRoundRect(
                RectF(rimInset, rimInset, w - rimInset, h - rimInset),
                corner - rimInset,
                corner - rimInset,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * dp
                    color = withAlpha(outlineVariant, 0.36f)
                },
            )

            val padH = 16f * dp
            val padTop = 13f * dp

            val nextPair = alarms.nextAlarm(now)
            val pins = collectHorizonPins(alarms, now)
            val activePins = pins.filterNot { it.skipped }
            val soonestPin = activePins.firstOrNull()
            val use24h = DateFormat.is24HourFormat(context)

            val eyebrow = when {
                nextPair != null && nextPair.first.label.isNotBlank() -> "Next · ${nextPair.first.label}"
                nextPair != null -> "Next alarm in"
                else -> "Next 24 hours"
            }
            val heroText = when {
                nextPair != null -> {
                    val mins = Duration.between(now, nextPair.second).toMinutes().toInt()
                    if (mins <= HORIZON_MINUTES) formatRunway(mins) else humanUntil(now, nextPair.second)
                }
                else -> "All quiet"
            }

            val eyebrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = baseFont
                textSize = 11.5f * dp
                color = onVariant
            }
            val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldFont
                textSize = 22f * dp
                color = onSurface
                fontFeatureSettings = "tnum"
            }

            // Compute top-right next alarm pill first so eyebrow/hero can never collide into it.
            var textMaxW = (w - padH * 2f).coerceAtLeast(40f * dp)
            if (nextPair != null) {
                val timeStr = DateFormat.getTimeFormat(context)
                    .format(Date(nextPair.second.toInstant().toEpochMilli()))
                val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = boldFont
                    textSize = 11.5f * dp
                    color = onTertiaryContainer
                    fontFeatureSettings = "tnum"
                }
                val tw = pillTextPaint.measureText(timeStr)
                val pillH = 26f * dp
                val pillW = tw + 22f * dp
                val pillL = w - padH - pillW
                val pillT = padTop + 3f * dp
                textMaxW = (pillL - padH - 8f * dp).coerceAtLeast(40f * dp)
                val pillRect = RectF(pillL, pillT, pillL + pillW, pillT + pillH)
                canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tertiaryContainer })
                canvas.drawRoundRect(
                    pillRect, pillH / 2f, pillH / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1f * dp
                        color = withAlpha(tertiary, 0.25f)
                    },
                )
                val textY = pillT + pillH / 2f - (pillTextPaint.ascent() + pillTextPaint.descent()) / 2f
                canvas.drawText(timeStr, pillL + (pillW - tw) / 2f, textY, pillTextPaint)
            }

            val eyebrowY = padTop - eyebrowPaint.ascent()
            canvas.drawText(fitEllipsized(eyebrow, eyebrowPaint, textMaxW), padH, eyebrowY, eyebrowPaint)
            val heroY = eyebrowY + 2.5f * dp - heroPaint.ascent()
            canvas.drawText(fitEllipsized(heroText, heroPaint, textMaxW), padH, heroY, heroPaint)

            // Solar wave geometry below header.
            val chartTop = heroY + 9f * dp
            val labelBand = 18f * dp
            val calloutBand = 16f * dp
            val chartBottom = h - 8f * dp - labelBand
            val waveTop = chartTop + calloutBand
            val waveBottom = (chartBottom - calloutBand).coerceAtLeast(waveTop + 16f * dp)
            val midY = (waveTop + waveBottom) / 2f
            val amp = ((waveBottom - waveTop) / 2f).coerceAtLeast(8f * dp)

            val usableW = (w - padH * 2f).coerceAtLeast(1f)
            val endX = padH + usableW
            val nowHourFloat = now.hour + now.minute / 60f

            fun pointX(f: Float) = padH + usableW * f
            fun pointY(f: Float) = midY - amp * solarHeight((nowHourFloat + f * 24f) % 24f)

            val steps = 84
            val baseCurve = Path()
            val dayPath = Path()
            val nightPath = Path()
            for (i in 0..steps) {
                val f = i.toFloat() / steps
                val x = pointX(f)
                val y = pointY(f)
                if (i == 0) {
                    baseCurve.moveTo(x, y)
                    dayPath.moveTo(x, midY)
                    dayPath.lineTo(x, minOf(y, midY))
                    nightPath.moveTo(x, midY)
                    nightPath.lineTo(x, maxOf(y, midY))
                } else {
                    baseCurve.lineTo(x, y)
                    dayPath.lineTo(x, minOf(y, midY))
                    nightPath.lineTo(x, maxOf(y, midY))
                }
            }
            dayPath.lineTo(endX, midY)
            dayPath.close()
            nightPath.lineTo(endX, midY)
            nightPath.close()

            val dayFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, midY - amp, 0f, midY,
                    withAlpha(primaryContainer, 0.56f), 0,
                    Shader.TileMode.CLAMP,
                )
            }
            val nightFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, midY, 0f, midY + amp,
                    0, withAlpha(secondaryContainer, 0.36f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(dayPath, dayFill)
            canvas.drawPath(nightPath, nightFill)

            // Delicate deterministic night stars tucked inside the night trough.
            canvas.save()
            canvas.clipPath(nightPath)
            val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(onVariant, 0.30f) }
            for (s in 0 until 14) {
                val fx = ((s * 0.6180339f + 0.07f) % 1f)
                val fy = ((s * 0.381966f + 0.22f) % 0.85f)
                val sx = padH + usableW * fx
                val sy = midY + amp * (0.18f + fy * 0.72f)
                val sr = if (s % 3 == 0) 1.35f * dp else 0.85f * dp
                canvas.drawCircle(sx, sy, sr, starPaint)
            }
            canvas.restore()

            // Soft radial sun warmth glow at solar noon peak when visible.
            val noonDelta = ((12f - nowHourFloat) + 24f) % 24f
            if (noonDelta in 1.2f..22.8f) {
                val nx = pointX(noonDelta / 24f)
                val ny = midY - amp
                canvas.drawCircle(
                    nx, ny, 22f * dp,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = RadialGradient(
                            nx, ny, 22f * dp,
                            withAlpha(primary, 0.18f), 0,
                            Shader.TileMode.CLAMP,
                        )
                    },
                )
            }

            // Dashed dawn/dusk horizon line.
            val horizonLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f * dp
                color = withAlpha(outlineVariant, 0.52f)
                pathEffect = DashPathEffect(floatArrayOf(5f * dp, 5f * dp), 0f)
            }
            canvas.drawLine(padH, midY, endX, midY, horizonLinePaint)

            // Base curve.
            val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f * dp
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = withAlpha(onVariant, 0.34f)
            }
            canvas.drawPath(baseCurve, curvePaint)

            // Active runway ribbon from Now to soonest alarm (gradient glow + crisp coral core).
            if (soonestPin != null) {
                val spanFrac = (soonestPin.minutesFromNow.toFloat() / HORIZON_MINUTES).coerceIn(0f, 1f)
                val spanSteps = (steps * spanFrac).roundToInt().coerceAtLeast(2)
                val spanPath = Path()
                for (i in 0..spanSteps) {
                    val f = spanFrac * (i.toFloat() / spanSteps)
                    val x = pointX(f)
                    val y = pointY(f)
                    if (i == 0) spanPath.moveTo(x, y) else spanPath.lineTo(x, y)
                }
                val endSpanX = pointX(spanFrac)
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 10f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = withAlpha(tertiary, 0.22f)
                }
                val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.8f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    shader = LinearGradient(
                        padH, 0f, endSpanX.coerceAtLeast(padH + 1f), 0f,
                        primary, tertiary,
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(spanPath, glowPaint)
                canvas.drawPath(spanPath, ribbonPaint)
            }

            // Callout time tags for active alarms (non-overlapping two-lane solver).
            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = boldFont
                textSize = 9.5f * dp
                fontFeatureSettings = "tnum"
            }
            val pillH = 15.5f * dp
            val pillPadH = 5.5f * dp
            val tagData = activePins.map { pin ->
                val txt = formatHorizonTag(pin.fireAt.toLocalTime(), use24h)
                val tw = tagPaint.measureText(txt)
                Triple(pin, txt, tw)
            }
            val placements = layoutHorizonCallouts(
                items = tagData.map { (pin, _, tw) ->
                    val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                    Triple(pin, pointX(f), tw + pillPadH * 2f)
                },
                minX = padH,
                maxX = endX,
                minGap = 4f * dp,
                preferAbove = { pin -> solarHeight(pin.fireAt.hour + pin.fireAt.minute / 60f) <= 0.25f },
            )
            val tagById = tagData.associate { (pin, txt, tw) -> pin.alarm.id to (txt to tw) }

            val topPillY = chartTop
            val bottomPillY = chartBottom - pillH
            placements.forEach { c ->
                val pin = c.pin
                val (txt, tw) = tagById[pin.alarm.id] ?: return@forEach
                val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                val px = pointX(f)
                val py = pointY(f)
                val isSoonest = soonestPin?.alarm?.id == pin.alarm.id
                val bg = if (isSoonest) tertiaryContainer else surfaceHighest
                val ink = if (isSoonest) onTertiaryContainer else onSurface
                val stem = if (isSoonest) withAlpha(tertiary, 0.58f) else withAlpha(primary, 0.45f)

                val pillY = if (c.above) topPillY else bottomPillY
                val pillW = c.right - c.left
                val stemY = if (c.above) pillY + pillH else pillY
                val stemX = px.coerceIn(c.left + pillH / 2f, c.right - pillH / 2f)

                canvas.drawLine(
                    stemX, stemY, px, py,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = stem
                        strokeWidth = 1.2f * dp
                        strokeCap = Paint.Cap.ROUND
                    },
                )
                canvas.drawRoundRect(
                    RectF(c.left, pillY, c.right, pillY + pillH),
                    pillH / 2f, pillH / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg },
                )
                tagPaint.color = ink
                val ty = pillY + pillH / 2f - (tagPaint.ascent() + tagPaint.descent()) / 2f
                canvas.drawText(txt, c.left + (pillW - tw) / 2f, ty, tagPaint)
            }

            // Now origin dot.
            val ox = pointX(0f)
            val oy = pointY(0f)
            canvas.drawCircle(ox, oy, 4.6f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
            canvas.drawCircle(ox, oy, 2.9f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = onSurface })

            // Alarm pins with soft bloom on soonest alarm.
            pins.forEach { pin ->
                val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                val px = pointX(f)
                val py = pointY(f)
                when {
                    pin.skipped -> {
                        canvas.drawCircle(px, py, 4.2f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
                        canvas.drawCircle(
                            px, py, 4.2f * dp,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                style = Paint.Style.STROKE
                                strokeWidth = 1.5f * dp
                                color = withAlpha(onVariant, 0.65f)
                            },
                        )
                    }
                    pin == soonestPin -> {
                        canvas.drawCircle(
                            px, py, 14f * dp,
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                shader = RadialGradient(
                                    px, py, 14f * dp,
                                    withAlpha(tertiary, 0.34f), 0,
                                    Shader.TileMode.CLAMP,
                                )
                            },
                        )
                        canvas.drawCircle(px, py, 6.8f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
                        canvas.drawCircle(px, py, 4.8f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tertiary })
                    }
                    else -> {
                        canvas.drawCircle(px, py, 5.5f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
                        canvas.drawCircle(px, py, 3.6f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary })
                    }
                }
            }

            // Bottom cardinal axis labels ("Now", 12a, 6a, 12p, 6p) + tiny noon sun emblem.
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = baseFont
                textSize = 10f * dp
                color = withAlpha(onVariant, 0.74f)
            }
            val axisY = h - 7f * dp
            canvas.drawText("Now", padH, axisY, axisPaint)
            listOf(0, 6, 12, 18).forEach { targetHour ->
                var deltaH = targetHour - nowHourFloat
                if (deltaH <= 0f) deltaH += 24f
                if (deltaH in 2.6f..22.2f) {
                    val x = pointX(deltaH / 24f)
                    val txt = when {
                        use24h -> "%02d".format(targetHour)
                        targetHour == 0 -> "12a"
                        targetHour == 6 -> "6a"
                        targetHour == 12 -> "12p"
                        else -> "6p"
                    }
                    val tw = axisPaint.measureText(txt)
                    canvas.drawText(txt, (x - tw / 2f).coerceIn(padH, endX - tw), axisY, axisPaint)
                    if (targetHour == 12) {
                        val sunR = 2.2f * dp
                        val sy = midY - amp - 0.5f * dp
                        val sunP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = withAlpha(primary, 0.45f)
                            strokeWidth = 1f * dp
                            strokeCap = Paint.Cap.ROUND
                        }
                        canvas.drawCircle(x, sy, sunR, sunP)
                        for (k in 0 until 6) {
                            val a = k * PI / 3.0
                            canvas.drawLine(
                                x + (sunR * 1.4f * cos(a)).toFloat(),
                                sy + (sunR * 1.4f * sin(a)).toFloat(),
                                x + (sunR * 2.1f * cos(a)).toFloat(),
                                sy + (sunR * 2.1f * sin(a)).toFloat(),
                                sunP,
                            )
                        }
                    }
                }
            }
        }
    }
}
