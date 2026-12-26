package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import app.materialclock.R
import app.materialclock.data.ClockStore
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A canonical responsive breakpoint passed into Android 12+'s `RemoteViews(Map<SizeF, RemoteViews>)`
 * so Pixel Launcher swaps widget layouts **live mid-drag** while resizing instead of stretching a
 * bitmap until finger-up.
 */
internal data class ResponsiveBreakpoint(
    val minWidthDp: Float,
    val minHeightDp: Float,
    val renderWidthDp: Float = minWidthDp,
    val renderHeightDp: Float = minHeightDp,
)

/**
 * Shared rendering & RemoteViews plumbing used across Samay's home-screen widget suite.
 *
 * Keeps every widget provider crisp, allocation-lean, responsive to launcher resize cells
 * (`OPTION_APPWIDGET_SIZES` + live breakpoints), immune to system `fontScale`, equipped with
 * Android 12+ open/close card morph outlines (`@android:id/background`), and compliant with
 * Android's RemoteViews bitmap memory ceiling (lossless WEBP wrapped in `Icon.createWithData`).
 */
internal object WidgetRenderUtils {

    /** Lossless WEBP `Icon`, staying outside `RemoteViews`'s raw-bitmap memory quota. */
    fun Bitmap.toLosslessIcon(initialCapacity: Int = 36 * 1024): Icon {
        val out = ByteArrayOutputStream(initialCapacity)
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

    /**
     * Enables Android 12+ Pixel Launcher smooth app-open & swipe-home card morphing anchored to
     * `@android:id/background` with a rounded corner radius matching the widget's drawn surface.
     */
    fun applyLaunchMorphOutline(views: RemoteViews, cornerDp: Float = 26f) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewOutlinePreferredRadius(
                android.R.id.background,
                cornerDp,
                TypedValue.COMPLEX_UNIT_DIP,
            )
        }
    }

    /** Tints a launcher-driven indeterminate live-pulse `ProgressBar` to match the widget's theme. */
    fun tintLivePulse(views: RemoteViews, viewId: Int, argb: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setColorStateList(viewId, "setIndeterminateTintList", ColorStateList.valueOf(argb))
        }
    }

    /** Replaces the alpha channel of an ARGB color without mutating RGB. */
    fun withAlpha(argb: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    /** Linear RGB blend between [from] and [to] by [t] in `0..1`. */
    fun blendArgb(from: Int, to: Int, t: Float): Int {
        val f = t.coerceIn(0f, 1f)
        val a = (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * f).roundToInt()
        val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * f).roundToInt()
        val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * f).roundToInt()
        val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * f).roundToInt()
        return Color.argb(a, r, g, b)
    }

    /**
     * Guarantees [fgArgb] meets at least [minRatio] WCAG contrast against [bgArgb] across every
     * palette, Dark mode, and Material You wallpaper, blending progressively toward [fallbackInk]
     * only when needed.
     */
    fun ensureContrastOn(
        fgArgb: Int,
        bgArgb: Int,
        fallbackInk: Int,
        minRatio: Float = 4.2f,
    ): Int {
        if (contrastRatio(fgArgb, bgArgb) >= minRatio) return fgArgb
        for (step in 1..10) {
            val candidate = blendArgb(fgArgb, fallbackInk, step / 10f)
            if (contrastRatio(candidate, bgArgb) >= minRatio) return candidate
        }
        return fallbackInk
    }

    private fun contrastRatio(a: Int, b: Int): Float {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return ((hi + 0.05) / (lo + 0.05)).toFloat()
    }

    private fun relativeLuminance(argb: Int): Double {
        fun lin(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin(Color.red(argb)) + 0.7152 * lin(Color.green(argb)) + 0.0722 * lin(Color.blue(argb))
    }

    /**
     * Pure JVM-testable merge of exact launcher sizes with canonical resize breakpoints.
     * Returns `(keyWidthDp, keyHeightDp, renderWidthDp, renderHeightDp)` capped at [maxEntries]
     * so Binder IPC stays compact while enabling live mid-drag layout switching.
     */
    internal fun mergeResponsiveSizes(
        hostSizes: List<Pair<Float, Float>>,
        breakpoints: List<ResponsiveBreakpoint>,
        maxEntries: Int = 4,
    ): List<ResponsiveBreakpoint> {
        val out = mutableListOf<ResponsiveBreakpoint>()
        hostSizes.forEach { (rawW, rawH) ->
            val w = rawW.coerceAtLeast(60f)
            val h = rawH.coerceAtLeast(56f)
            if (out.none { abs(it.minWidthDp - w) < 12f && abs(it.minHeightDp - h) < 12f }) {
                out += ResponsiveBreakpoint(w, h, w, h)
            }
        }
        breakpoints.forEach { bp ->
            if (out.size >= maxEntries) return@forEach
            val covered = out.any {
                abs(it.minWidthDp - bp.minWidthDp) < 26f && abs(it.minHeightDp - bp.minHeightDp) < 26f
            }
            if (!covered) out += bp
        }
        return out.take(maxEntries)
    }

    /**
     * Builds size-responsive [RemoteViews] for every candidate size the launcher supplies on
     * API 31+ PLUS optional [breakpoints] so dragging resize handles morphs layouts live with
     * zero IPC delay, falling back to min-width × max-height on older hosts.
     */
    fun buildResponsive(
        context: Context,
        options: Bundle,
        defaultWidthDp: Int,
        defaultHeightDp: Int,
        minPx: Int = 120,
        breakpoints: List<ResponsiveBreakpoint> = emptyList(),
        render: (wPx: Int, hPx: Int, wDp: Float, hDp: Float) -> RemoteViews,
    ): RemoteViews {
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        fun toPx(dp: Float) = (dp * density).roundToInt().coerceAtLeast(minPx)

        val hostSizes: List<Pair<Float, Float>> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                ?.map { it.width to it.height }
                ?.takeIf { it.isNotEmpty() }
                ?: emptyList()
        } else {
            emptyList()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (hostSizes.isNotEmpty() || breakpoints.isNotEmpty())) {
            val targets = mergeResponsiveSizes(hostSizes, breakpoints)
            if (targets.isNotEmpty()) {
                val map = targets.associate { bp ->
                    val rw = bp.renderWidthDp.coerceAtLeast(60f)
                    val rh = bp.renderHeightDp.coerceAtLeast(56f)
                    SizeF(bp.minWidthDp, bp.minHeightDp) to render(toPx(rw), toPx(rh), rw, rh)
                }
                return RemoteViews(map)
            }
        }

        val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, defaultWidthDp).coerceAtLeast(60)
        val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, defaultHeightDp).coerceAtLeast(56)
        return render(toPx(minW.toFloat()), toPx(maxH.toFloat()), minW.toFloat(), maxH.toFloat())
    }

    /** Caps bitmap dimensions to keep Binder IPC fast while preserving crisp vector edges. */
    fun capBitmapSize(rawW: Int, rawH: Int, density: Float, maxEdgePx: Int = 780): Triple<Int, Int, Float> {
        val scale = minOf(1f, maxEdgePx.toFloat() / maxOf(rawW, rawH).coerceAtLeast(1))
        val w = (rawW * scale).roundToInt().coerceAtLeast(140)
        val h = (rawH * scale).roundToInt().coerceAtLeast(100)
        return Triple(w, h, density * scale)
    }

    /** Loads Samay's variable `google_sans_flex.ttf` with optional bold fallback. */
    fun loadTypeface(context: Context, bold: Boolean = false): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, R.font.google_sans_flex) }
            .getOrNull() ?: Typeface.DEFAULT
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }

    /** Truncates [text] cleanly with an ellipsis so it never overflows [maxWidthPx]. */
    fun fitEllipsized(text: String, paint: Paint, maxWidthPx: Float): String {
        if (paint.measureText(text) <= maxWidthPx) return text
        val ell = "…"
        var cut = text.length - 1
        while (cut > 1 && paint.measureText(text.substring(0, cut).trimEnd() + ell) > maxWidthPx) {
            cut--
        }
        return text.substring(0, cut.coerceAtLeast(1)).trimEnd() + ell
    }

    /** Publishes an Android 15+ dynamic widget picker preview safely. */
    suspend fun publishDynamicPreview(
        context: Context,
        provider: ComponentName,
        force: Boolean,
        buildPreview: suspend () -> RemoteViews,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        if (!ClockStore.isUserUnlocked(context)) return
        val manager = AppWidgetManager.getInstance(context)
        val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        if (!force && manager.getWidgetPreview(provider, android.os.Process.myUserHandle(), category) != null) return
        val views = buildPreview()
        runCatching { manager.setWidgetPreview(provider, category, views) }
    }
}
