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
 * Retro Mechanical Split-Flap Board widget (`4 × 2`).
 *
 * Twin sculpted mechanical flip cards with distinct upper/lower lighting, machined side hinge
 * pins, and a razor-crisp center split seam slicing right across the live zero-wakeup `TextClock`
 * hours and minutes — paired with live date and next-alarm status above.
 */
class FlipClockWidgetProvider : AppWidgetProvider() {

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
        fun component(context: Context) = ComponentName(context, FlipClockWidgetProvider::class.java)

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
                rawH = (156 * d).roundToInt(),
                wDp = 300f,
                hDp = 156f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.alarmsSafe().nextAlarm(ZonedDateTime.now()))
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(180f, 96f, renderWidthDp = 212f, renderHeightDp = 128f),
            ResponsiveBreakpoint(280f, 130f, renderWidthDp = 300f, renderHeightDp = 154f),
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
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 720)
            val backdrop = renderChassisBackdrop(scheme, w, h, dp)

            val views = RemoteViews(context.packageName, R.layout.widget_flip_clock)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 26f)
            views.setImageViewIcon(R.id.chassis_bg, backdrop.toLosslessIcon())
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_ALARMS))

            val use24h = DateFormat.is24HourFormat(context)
            val tileAvailH = (hDp - 44f).coerceAtLeast(52f)
            val tileAvailW = ((wDp - 34f) / 2f).coerceAtLeast(64f)
            val digitDp = minOf(tileAvailH * 0.64f, tileAvailW * 0.56f).coerceIn(30f, 76f)
            val metaDp = (hDp * 0.082f).coerceIn(9.5f, 12.5f)
            val ampmDp = (digitDp * 0.19f).coerceIn(8.5f, 12f)

            val chassisInk = scheme.onSurface.toArgb()
            val chassisSub = scheme.onSurfaceVariant.toArgb()
            val seamColor = blendArgb(scheme.surfaceContainerLowest.toArgb(), scheme.scrim.toArgb(), 0.45f)

            views.setTextViewTextSize(R.id.flip_date, TypedValue.COMPLEX_UNIT_DIP, metaDp)
            views.setTextViewTextSize(R.id.flip_alarm, TypedValue.COMPLEX_UNIT_DIP, metaDp)
            views.setTextViewTextSize(R.id.flip_hour, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.flip_minute, TypedValue.COMPLEX_UNIT_DIP, digitDp)
            views.setTextViewTextSize(R.id.flip_ampm, TypedValue.COMPLEX_UNIT_DIP, ampmDp)

            views.setTextColor(R.id.flip_date, chassisSub)
            views.setTextColor(R.id.flip_hour, chassisInk)
            views.setTextColor(R.id.flip_minute, scheme.tertiary.toArgb())
            views.setTextColor(R.id.flip_ampm, withAlpha(chassisInk, 0.58f))
            views.setInt(R.id.seam_hour, "setColorFilter", seamColor)
            views.setInt(R.id.seam_minute, "setColorFilter", seamColor)

            if (use24h) {
                views.setViewVisibility(R.id.flip_ampm, View.GONE)
            } else {
                views.setViewVisibility(R.id.flip_ampm, View.VISIBLE)
            }

            if (next != null) {
                val tag = formatHorizonTag(next.second.toLocalTime(), use24h)
                views.setViewVisibility(R.id.flip_alarm_pill, View.VISIBLE)
                views.setInt(R.id.flip_alarm_bg, "setColorFilter", scheme.tertiaryContainer.toArgb())
                views.setTextColor(R.id.flip_alarm, scheme.onTertiaryContainer.toArgb())
                views.setTextViewText(R.id.flip_alarm, tag)
            } else {
                views.setViewVisibility(R.id.flip_alarm_pill, View.GONE)
            }

            return views
        }

        internal fun renderChassisBackdrop(scheme: ColorScheme, w: Int, h: Int, dp: Float): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()

            val outerCorner = 26f * dp
            val outerRect = RectF(0f, 0f, wf, hf)
            val chassisBase = scheme.surfaceContainerHigh.toArgb()
            val chassisDeep = blendArgb(chassisBase, scheme.surfaceContainerLowest.toArgb(), 0.25f)

            canvas.drawRoundRect(
                outerRect, outerCorner, outerCorner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, 0f, hf, chassisBase, chassisDeep, Shader.TileMode.CLAMP)
                },
            )

            // Subtle outer rim.
            val inset = 0.75f * dp
            canvas.drawRoundRect(
                RectF(inset, inset, wf - inset, hf - inset),
                outerCorner - inset, outerCorner - inset,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.1f * dp
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.36f)
                },
            )

            // Twin split-flap cards aligned cleanly below the top 28dp header bar.
            val padH = 12f * dp
            val padBottom = 12f * dp
            val topHeader = 32f * dp
            val gap = 10f * dp
            val tileW = ((wf - padH * 2f - gap) / 2f).coerceAtLeast(24f * dp)
            val tileTop = topHeader
            val tileBottom = (hf - padBottom).coerceAtLeast(tileTop + 28f * dp)
            val tileCorner = 16f * dp

            val leftRect = RectF(padH, tileTop, padH + tileW, tileBottom)
            val rightRect = RectF(padH + tileW + gap, tileTop, wf - padH, tileBottom)

            drawFlapTile(canvas, leftRect, tileCorner, scheme, dp)
            drawFlapTile(canvas, rightRect, tileCorner, scheme, dp)

            return bitmap
        }

        private fun drawFlapTile(
            canvas: Canvas,
            rect: RectF,
            corner: Float,
            scheme: ColorScheme,
            dp: Float,
        ) {
            val midY = rect.centerY()
            val cardPath = Path().apply { addRoundRect(rect, corner, corner, Path.Direction.CW) }

            // Soft recessed bed shadow under bottom edge.
            val shadowRect = RectF(rect.left, rect.top + 2f * dp, rect.right, rect.bottom + 2f * dp)
            canvas.drawRoundRect(
                shadowRect, corner, corner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(scheme.scrim.toArgb(), 0.16f)
                },
            )

            canvas.save()
            canvas.clipPath(cardPath)

            // Top flap half (slightly brighter catch-light).
            val topColor = blendArgb(scheme.surfaceContainerHighest.toArgb(), scheme.surface.toArgb(), 0.14f)
            val topMid = scheme.surfaceContainerHighest.toArgb()
            canvas.drawRect(
                RectF(rect.left, rect.top, rect.right, midY),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, rect.top, 0f, midY, topColor, topMid, Shader.TileMode.CLAMP)
                },
            )

            // Bottom flap half (slightly richer shadow gradient below the split).
            val botTop = blendArgb(scheme.surfaceContainerHighest.toArgb(), scheme.scrim.toArgb(), 0.08f)
            val botEnd = blendArgb(scheme.surfaceContainerHighest.toArgb(), scheme.primaryContainer.toArgb(), 0.12f)
            canvas.drawRect(
                RectF(rect.left, midY, rect.right, rect.bottom),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, midY, 0f, rect.bottom, botTop, botEnd, Shader.TileMode.CLAMP)
                },
            )

            // Recessed horizontal split groove.
            val seamH = 2.2f * dp
            canvas.drawRect(
                RectF(rect.left, midY - seamH / 2f, rect.right, midY + seamH / 2f),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = withAlpha(scheme.scrim.toArgb(), 0.30f)
                },
            )

            // Machined left and right hinge pins.
            val pinW = 4.5f * dp
            val pinH = 11f * dp
            val pinColor = blendArgb(scheme.outline.toArgb(), scheme.surfaceContainerLowest.toArgb(), 0.45f)
            val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pinColor }
            canvas.drawRoundRect(
                RectF(rect.left + 2.5f * dp, midY - pinH / 2f, rect.left + 2.5f * dp + pinW, midY + pinH / 2f),
                2f * dp, 2f * dp, pinPaint,
            )
            canvas.drawRoundRect(
                RectF(rect.right - 2.5f * dp - pinW, midY - pinH / 2f, rect.right - 2.5f * dp, midY + pinH / 2f),
                2f * dp, 2f * dp, pinPaint,
            )

            canvas.restore()

            // Crisp tile bevel border.
            canvas.drawRoundRect(
                rect, corner, corner,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1f * dp
                    color = withAlpha(scheme.outlineVariant.toArgb(), 0.40f)
                },
            )
        }
    }
}
