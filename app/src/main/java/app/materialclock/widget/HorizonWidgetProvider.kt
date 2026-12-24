package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.ui.screens.collectHorizonPins
import app.materialclock.ui.screens.formatHorizonTag
import app.materialclock.ui.screens.formatRunway
import app.materialclock.ui.screens.layoutHorizonCallouts
import app.materialclock.ui.screens.solarHeight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Date
import kotlin.math.roundToInt

/**
 * 24-Hour Solar Alarm Horizon home-screen widget.
 *
 * Brings Samay's signature solar day/night timeline directly to the home screen: plots the next
 * 24 hours of daylight and night, traces a glowing sleep-runway ribbon from Now to your next
 * alarm, and labels active alarms with non-overlapping ring-time pills (`6:40a`, `7:15a`).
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
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
            if (!ClockStore.isUserUnlocked(context)) return
            val manager = AppWidgetManager.getInstance(context)
            val provider = component(context)
            val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
            if (!force && manager.getWidgetPreview(provider, android.os.Process.myUserHandle(), category) != null) return
            val store = ClockStore(context)
            val views = previewViews(context, store.settingsNow(), store.alarmsSafe())
            runCatching { manager.setWidgetPreview(provider, category, views) }
        }

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val alarms = store.alarmsSafe()
            val now = ZonedDateTime.now()
            val density = context.resources.displayMetrics.density
            ids.forEach { id ->
                val options = manager.getAppWidgetOptions(id)
                val views = buildForOptions(context, settings, alarms, now, options, density)
                manager.updateAppWidget(id, views)
            }
        }

        private fun buildForOptions(
            context: Context,
            settings: ClockSettings,
            alarms: List<Alarm>,
            now: ZonedDateTime,
            options: Bundle,
            density: Float,
        ): RemoteViews {
            fun px(dp: Int) = (dp * density).roundToInt().coerceAtLeast(140)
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
                    renderOne(context, settings, alarms, now, px(sz.width.roundToInt()), px(sz.height.roundToInt()), density)
                }
                return RemoteViews(map)
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 150)
            return renderOne(context, settings, alarms, now, px(minW), px(maxH), density)
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            alarms: List<Alarm>,
            now: ZonedDateTime,
            rawW: Int,
            rawH: Int,
            density: Float,
        ): RemoteViews {
            val scale = minOf(1f, 960f / maxOf(rawW, rawH).coerceAtLeast(1))
            val w = (rawW * scale).roundToInt().coerceAtLeast(180)
            val h = (rawH * scale).roundToInt().coerceAtLeast(110)
            val dp = density * scale

            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawHorizonBitmap(context, canvas, settings, alarms, now, w.toFloat(), h.toFloat(), dp)

            val views = RemoteViews(context.packageName, R.layout.widget_horizon)
            views.setImageViewIcon(R.id.horizon_image, bitmap.toLosslessIcon())
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))
            return views
        }

        private fun drawHorizonBitmap(
            context: Context,
            canvas: Canvas,
            settings: ClockSettings,
            alarms: List<Alarm>,
            now: ZonedDateTime,
            w: Float,
            h: Float,
            dp: Float,
        ) {
            val scheme = WidgetColours.resolveAppScheme(context, settings)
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

            val baseFont = runCatching { ResourcesCompat.getFont(context, R.font.google_sans_flex) }
                .getOrNull() ?: Typeface.DEFAULT
            val boldFont = Typeface.create(baseFont, Typeface.BOLD)

            val corner = 26f * dp
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
            canvas.drawRoundRect(RectF(0f, 0f, w, h), corner, corner, cardPaint)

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
                val pillW = tw + 20f * dp
                val pillL = w - padH - pillW
                val pillT = padTop + 4f * dp
                textMaxW = (pillL - padH - 8f * dp).coerceAtLeast(40f * dp)
                val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tertiaryContainer }
                canvas.drawRoundRect(RectF(pillL, pillT, pillL + pillW, pillT + pillH), pillH / 2f, pillH / 2f, pillBgPaint)
                val textY = pillT + pillH / 2f - (pillTextPaint.ascent() + pillTextPaint.descent()) / 2f
                canvas.drawText(timeStr, pillL + (pillW - tw) / 2f, textY, pillTextPaint)
            }

            fun fitLine(text: String, paint: Paint): String {
                if (paint.measureText(text) <= textMaxW) return text
                val ell = "…"
                var cut = text.length - 1
                while (cut > 1 && paint.measureText(text.substring(0, cut).trimEnd() + ell) > textMaxW) {
                    cut--
                }
                return text.substring(0, cut.coerceAtLeast(1)).trimEnd() + ell
            }

            val eyebrowY = padTop - eyebrowPaint.ascent()
            canvas.drawText(fitLine(eyebrow, eyebrowPaint), padH, eyebrowY, eyebrowPaint)
            val heroY = eyebrowY + 3f * dp - heroPaint.ascent()
            canvas.drawText(fitLine(heroText, heroPaint), padH, heroY, heroPaint)

            // Solar wave geometry below header.
            val chartTop = heroY + 10f * dp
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
                    withAlpha(primaryContainer, 0.45f), 0,
                    Shader.TileMode.CLAMP,
                )
            }
            val nightFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, midY, 0f, midY + amp,
                    0, withAlpha(secondaryContainer, 0.28f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(dayPath, dayFill)
            canvas.drawPath(nightPath, nightFill)

            // Dashed dawn/dusk horizon line.
            val horizonLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1f * dp
                color = withAlpha(outlineVariant, 0.50f)
                pathEffect = DashPathEffect(floatArrayOf(5f * dp, 5f * dp), 0f)
            }
            canvas.drawLine(padH, midY, endX, midY, horizonLinePaint)

            // Base curve.
            val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f * dp
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = withAlpha(onVariant, 0.30f)
            }
            canvas.drawPath(baseCurve, curvePaint)

            // Active runway ribbon from Now to soonest alarm.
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
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 9f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = withAlpha(tertiary, 0.24f)
                }
                val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3.8f * dp
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    color = tertiary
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
            val pillPadH = 5f * dp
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
                val stem = if (isSoonest) withAlpha(tertiary, 0.55f) else withAlpha(primary, 0.45f)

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
            canvas.drawCircle(ox, oy, 4.5f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
            canvas.drawCircle(ox, oy, 2.8f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = onSurface })

            // Alarm pins.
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
                        canvas.drawCircle(px, py, 10f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(tertiary, 0.22f) })
                        canvas.drawCircle(px, py, 7f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
                        canvas.drawCircle(px, py, 5f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tertiary })
                    }
                    else -> {
                        canvas.drawCircle(px, py, 5.5f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor })
                        canvas.drawCircle(px, py, 3.6f * dp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary })
                    }
                }
            }

            // Bottom cardinal axis labels ("Now", 12a, 6a, 12p, 6p).
            val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = baseFont
                textSize = 10f * dp
                color = withAlpha(onVariant, 0.72f)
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
                }
            }
        }

        private fun withAlpha(argb: Int, alpha: Float): Int {
            val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
            return (argb and 0x00FFFFFF) or (a shl 24)
        }

        private fun Bitmap.toLosslessIcon(): Icon {
            val out = ByteArrayOutputStream(48 * 1024)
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
