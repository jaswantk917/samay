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
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import app.materialclock.R
import app.materialclock.alarm.Notifications
import app.materialclock.core.WorldCity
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
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Jetsetter World Clocks capsule strip widget (`4 × 2`).
 *
 * Renders up to 3 side-by-side sculpted vertical city capsules pulled from the user's saved
 * World Clock cities (defaulting to London · Tokyo · San Francisco). Each capsule automatically
 * switches between a luminous daytime tonal card (with drawn sun emblem) and a nocturnal starry
 * card (with drawn crescent moon) while Android's native zero-wakeup `TextClock` keeps every
 * timezone ticking accurately via `setTimeZone`.
 */
class WorldClockWidgetProvider : AppWidgetProvider() {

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
        internal val DEFAULT_CITIES = listOf(
            WorldCity(ZoneId.of("Europe/London"), "London", "United Kingdom"),
            WorldCity(ZoneId.of("Asia/Tokyo"), "Tokyo", "Japan"),
            WorldCity(ZoneId.of("America/Los_Angeles"), "San Francisco", "United States"),
        )

        fun component(context: Context) = ComponentName(context, WorldClockWidgetProvider::class.java)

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

        /** Picks up to [limit] cities from [saved], falling back to curated global defaults. */
        internal fun resolveWidgetCities(saved: List<WorldCity>, limit: Int = 3): List<WorldCity> =
            (if (saved.isNotEmpty()) saved else DEFAULT_CITIES).take(limit.coerceIn(1, 3))

        fun previewViews(context: Context, settings: ClockSettings, saved: List<WorldCity> = emptyList()): RemoteViews {
            val d = context.resources.displayMetrics.density
            return renderOne(
                context = context,
                settings = settings,
                cities = resolveWidgetCities(saved, 3),
                nowUtcMillis = System.currentTimeMillis(),
                rawW = (310 * d).roundToInt(),
                rawH = (146 * d).roundToInt(),
                wDp = 310f,
                hDp = 146f,
            )
        }

        suspend fun publishPreview(context: Context, force: Boolean = false) {
            val store = ClockStore(context)
            WidgetRenderUtils.publishDynamicPreview(context, component(context), force) {
                previewViews(context, store.settingsSafe(), store.citiesSafe())
            }
        }

        private val BREAKPOINTS = listOf(
            ResponsiveBreakpoint(180f, 96f, renderWidthDp = 196f, renderHeightDp = 140f),
            ResponsiveBreakpoint(240f, 110f, renderWidthDp = 300f, renderHeightDp = 146f),
        )

        private suspend fun updateIds(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val store = ClockStore(context)
            val settings = store.settingsSafe()
            val saved = store.citiesSafe()
            val nowMs = System.currentTimeMillis()
            ids.forEach { id ->
                val theme = store.widgetThemeSafe(id)
                val options = manager.getAppWidgetOptions(id)
                val views = WidgetRenderUtils.buildResponsive(
                    context = context,
                    options = options,
                    defaultWidthDp = 300,
                    defaultHeightDp = 144,
                    breakpoints = BREAKPOINTS,
                ) { wPx, hPx, wDp, hDp ->
                    val maxSlots = if (wDp < 215f) 2 else 3
                    renderOne(context, settings, resolveWidgetCities(saved, maxSlots), nowMs, wPx, hPx, wDp, hDp, theme)
                }
                manager.updateAppWidget(id, views)
            }
        }

        private fun renderOne(
            context: Context,
            settings: ClockSettings,
            cities: List<WorldCity>,
            nowUtcMillis: Long,
            rawW: Int,
            rawH: Int,
            wDp: Float,
            hDp: Float,
            theme: WidgetThemeConfig? = null,
        ): RemoteViews {
            val scheme = WidgetColours.resolveScheme(context, settings, theme)
            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val (w, h, dp) = capBitmapSize(rawW, rawH, density, maxEdgePx = 720)
            val nightFlags = cities.map { it.isNight(nowUtcMillis) }
            val backdrop = renderCapsulesBackdrop(scheme, nightFlags, w, h, dp)

            val views = RemoteViews(context.packageName, R.layout.widget_world_clock)
            WidgetRenderUtils.applyLaunchMorphOutline(views, 24f)
            views.setImageViewIcon(R.id.world_bg, backdrop.toLosslessIcon(40 * 1024))
            views.setOnClickPendingIntent(R.id.widget_root, Notifications.openApp(context, Notifications.TAB_WORLD))

            val home = ZoneId.systemDefault()
            val perSlotW = wDp / cities.size.coerceAtLeast(1)
            val timeDp = minOf(perSlotW * 0.245f, hDp * 0.21f).coerceIn(16f, 28f)
            val cityDp = minOf(perSlotW * 0.125f, hDp * 0.095f).coerceIn(10f, 13f)
            val offDp = (hDp * 0.075f).coerceIn(8.5f, 11f)

            val slots = listOf(
                Triple(R.id.city_slot_0, R.id.city_time_0, R.id.city_name_0 to R.id.city_offset_0),
                Triple(R.id.city_slot_1, R.id.city_time_1, R.id.city_name_1 to R.id.city_offset_1),
                Triple(R.id.city_slot_2, R.id.city_time_2, R.id.city_name_2 to R.id.city_offset_2),
            )
            val gaps = listOf(R.id.city_gap_1, R.id.city_gap_2)

            slots.forEachIndexed { idx, (slotId, clockId, textIds) ->
                val (nameId, offId) = textIds
                if (idx < cities.size) {
                    val city = cities[idx]
                    val night = nightFlags[idx]
                    val dayBg = scheme.primaryContainer.toArgb()
                    val dayInk = scheme.onPrimaryContainer.toArgb()
                    val primaryInk = if (night) NIGHT_TEXT_INK else dayInk
                    val accentInk = if (night) {
                        blendArgb(NIGHT_MOON_ACCENT, scheme.primary.toArgb(), 0.25f)
                    } else {
                        WidgetRenderUtils.ensureContrastOn(scheme.tertiary.toArgb(), dayBg, dayInk, minRatio = 4.2f)
                    }

                    views.setViewVisibility(slotId, View.VISIBLE)
                    views.setString(clockId, "setTimeZone", city.zone.id)
                    views.setTextViewTextSize(clockId, TypedValue.COMPLEX_UNIT_DIP, timeDp)
                    views.setTextViewTextSize(nameId, TypedValue.COMPLEX_UNIT_DIP, cityDp)
                    views.setTextViewTextSize(offId, TypedValue.COMPLEX_UNIT_DIP, offDp)

                    views.setTextColor(clockId, primaryInk)
                    views.setTextColor(nameId, primaryInk)
                    views.setTextColor(offId, accentInk)
                    views.setTextViewText(nameId, shortCityName(city.city))
                    views.setTextViewText(offId, city.offsetLabel(home, nowUtcMillis))
                } else {
                    views.setViewVisibility(slotId, View.GONE)
                }
            }
            views.setViewVisibility(gaps[0], if (cities.size >= 2) View.VISIBLE else View.GONE)
            views.setViewVisibility(gaps[1], if (cities.size >= 3) View.VISIBLE else View.GONE)

            return views
        }

        private const val NIGHT_BG_DEEP = 0xFF141020.toInt()
        private const val NIGHT_BG_LIFT = 0xFF211A34.toInt()
        private const val NIGHT_TEXT_INK = 0xFFF5EFFA.toInt()
        private const val NIGHT_MOON_ACCENT = 0xFFCDB9FF.toInt()

        private fun shortCityName(city: String): String = when (city) {
            "San Francisco" -> "S.F."
            "Los Angeles" -> "L.A."
            "New York" -> "NYC"
            else -> city
        }

        internal fun renderCapsulesBackdrop(
            scheme: ColorScheme,
            nightFlags: List<Boolean>,
            w: Int,
            h: Int,
            dp: Float,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()
            val count = nightFlags.size.coerceIn(1, 3)
            val pad = 2f * dp
            val gap = 8f * dp
            val cardW = ((wf - pad * 2f - gap * (count - 1)) / count).coerceAtLeast(24f * dp)
            val corner = 24f * dp

            for (i in 0 until count) {
                val left = pad + i * (cardW + gap)
                val rect = RectF(left, pad, left + cardW, hf - pad)
                val night = nightFlags[i]

                if (night) {
                    // Always genuinely deep nocturnal indigo-slate tinted gently toward the active
                    // theme's primary — never flips bright white in Dark theme.
                    val top = blendArgb(NIGHT_BG_DEEP, scheme.primary.toArgb(), 0.12f)
                    val bot = blendArgb(NIGHT_BG_LIFT, scheme.primary.toArgb(), 0.18f)
                    val moonColor = blendArgb(NIGHT_MOON_ACCENT, scheme.primary.toArgb(), 0.25f)
                    canvas.drawRoundRect(
                        rect, corner, corner,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(0f, rect.top, 0f, rect.bottom, top, bot, Shader.TileMode.CLAMP)
                        },
                    )
                    // Crescent moon + pinpoint stars at top-center.
                    val cx = rect.centerX()
                    val cy = rect.top + 22f * dp
                    val r = 7.5f * dp
                    val moon = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                    val cut = Path().apply { addCircle(cx + r * 0.45f, cy - r * 0.25f, r * 0.85f, Path.Direction.CW) }
                    moon.op(cut, Path.Op.DIFFERENCE)
                    canvas.drawPath(moon, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = moonColor })

                    val starP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = withAlpha(NIGHT_TEXT_INK, 0.50f)
                    }
                    canvas.drawCircle(cx - 15f * dp, cy - 4f * dp, 1.3f * dp, starP)
                    canvas.drawCircle(cx + 14f * dp, cy + 3f * dp, 1.0f * dp, starP)
                    canvas.drawCircle(cx + 17f * dp, cy - 6f * dp, 1.4f * dp, starP)

                    canvas.drawRoundRect(
                        rect, corner, corner,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 1f * dp
                            color = withAlpha(NIGHT_TEXT_INK, 0.16f)
                        },
                    )
                } else {
                    val base = scheme.primaryContainer.toArgb()
                    val top = blendArgb(base, scheme.surface.toArgb(), 0.14f)
                    val bot = blendArgb(base, scheme.primary.toArgb(), 0.10f)
                    canvas.drawRoundRect(
                        rect, corner, corner,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(0f, rect.top, 0f, rect.bottom, top, bot, Shader.TileMode.CLAMP)
                        },
                    )
                    // Radiant sun badge at top-center (contrast-checked against primaryContainer).
                    val cx = rect.centerX()
                    val cy = rect.top + 22f * dp
                    val sunR = 5.2f * dp
                    val sunColor = WidgetRenderUtils.ensureContrastOn(
                        scheme.tertiary.toArgb(), base, scheme.onPrimaryContainer.toArgb(), minRatio = 3.8f,
                    )
                    val sunP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = sunColor
                        strokeWidth = 1.5f * dp
                        strokeCap = Paint.Cap.ROUND
                    }
                    canvas.drawCircle(cx, cy, sunR, sunP)
                    for (k in 0 until 8) {
                        val rad = k * PI / 4.0
                        canvas.drawLine(
                            cx + (sunR * 1.45f * cos(rad)).toFloat(),
                            cy + (sunR * 1.45f * sin(rad)).toFloat(),
                            cx + (sunR * 1.95f * cos(rad)).toFloat(),
                            cy + (sunR * 1.95f * sin(rad)).toFloat(),
                            sunP,
                        )
                    }

                    canvas.drawRoundRect(
                        rect, corner, corner,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            strokeWidth = 1f * dp
                            color = withAlpha(scheme.onPrimaryContainer.toArgb(), 0.16f)
                        },
                    )
                }
            }
            return bitmap
        }
    }
}
