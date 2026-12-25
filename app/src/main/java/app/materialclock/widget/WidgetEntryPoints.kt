package app.materialclock.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import app.materialclock.data.ClockSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Filter categories in Samay's in-app Widgets Studio. */
enum class WidgetCategory(val label: String) {
    CLOCKS("Clocks"),
    EXPRESSIVE("Expressive"),
    UTILITY("Utility"),
}

/** All eleven crafted home-screen widgets shipped by Samay. */
enum class WidgetKind(
    val title: String,
    val vibeTag: String,
    val sizeLabel: String,
    val category: WidgetCategory,
) {
    ANALOG("Analog clock", "11 presets · 34 shapes", "3 × 3", WidgetCategory.CLOCKS),
    FLIP("Split-flap board", "Retro mechanical", "4 × 2", WidgetCategory.CLOCKS),
    EDITORIAL("Swiss editorial", "Transparent floating", "4 × 2", WidgetCategory.CLOCKS),
    STACKED("Stacked digital", "12-scallop medallion", "2 × 2", WidgetCategory.EXPRESSIVE),
    PILL_DUO("Shape duo", "Clock pill + date cookie", "4 × 2", WidgetCategory.EXPRESSIVE),
    HORIZON("Alarm horizon", "24h starry solar curve", "4 × 2", WidgetCategory.EXPRESSIVE),
    DAY_PROGRESS("Day progress", "Wavy bar · compact ring", "4 × 2", WidgetCategory.EXPRESSIVE),
    NEXT_ALARM("Next alarm", "7-day strip · one-tap Skip", "3 × 2", WidgetCategory.UTILITY),
    WORLD("World clocks", "Day & night city strip", "4 × 2", WidgetCategory.UTILITY),
    TIMER("Quick timer", "Live countdown · adaptive", "3 × 2", WidgetCategory.UTILITY),
    STOPWATCH("Live stopwatch", "Start · Lap · Reset", "3 × 2", WidgetCategory.UTILITY),
}

/**
 * Ways to reach and pin Samay's widgets from inside the app.
 *
 * Every pin request passes a live rendered [RemoteViews] in [AppWidgetManager.EXTRA_APPWIDGET_PREVIEW]
 * so the launcher's "Add to home screen" sheet displays the real widget instead of an empty grid
 * with an app icon.
 */
object WidgetEntryPoints {

    fun reconfigure(context: Context, appWidgetId: Int) {
        context.startActivity(
            Intent(context, ClockWidgetConfigActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
        )
    }

    /** Whether the current launcher will honour a pin request at all. */
    fun canPin(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported

    /** Pins [kind] with a live rendered preview in the launcher's confirmation sheet. */
    fun requestPin(context: Context, kind: WidgetKind = WidgetKind.ANALOG, settings: ClockSettings = ClockSettings()) {
        if (!canPin(context)) return
        val provider: ComponentName = when (kind) {
            WidgetKind.ANALOG -> ClockWidgetProvider.component(context)
            WidgetKind.FLIP -> FlipClockWidgetProvider.component(context)
            WidgetKind.EDITORIAL -> EditorialClockWidgetProvider.component(context)
            WidgetKind.STACKED -> StackedClockWidgetProvider.component(context)
            WidgetKind.PILL_DUO -> PillDuoWidgetProvider.component(context)
            WidgetKind.HORIZON -> HorizonWidgetProvider.component(context)
            WidgetKind.DAY_PROGRESS -> DayProgressWidgetProvider.component(context)
            WidgetKind.NEXT_ALARM -> NextAlarmWidgetProvider.component(context)
            WidgetKind.WORLD -> WorldClockWidgetProvider.component(context)
            WidgetKind.TIMER -> TimerWidgetProvider.component(context)
            WidgetKind.STOPWATCH -> StopwatchWidgetProvider.component(context)
        }
        val preview: RemoteViews = when (kind) {
            WidgetKind.ANALOG -> ClockWidgetRenderer.previewViews(context, settings)
            WidgetKind.FLIP -> FlipClockWidgetProvider.previewViews(context, settings)
            WidgetKind.EDITORIAL -> EditorialClockWidgetProvider.previewViews(context, settings)
            WidgetKind.STACKED -> StackedClockWidgetProvider.previewViews(context, settings)
            WidgetKind.PILL_DUO -> PillDuoWidgetProvider.previewViews(context, settings)
            WidgetKind.HORIZON -> HorizonWidgetProvider.previewViews(context, settings)
            WidgetKind.DAY_PROGRESS -> DayProgressWidgetProvider.previewViews(context, settings)
            WidgetKind.NEXT_ALARM -> NextAlarmWidgetProvider.previewViews(context, settings)
            WidgetKind.WORLD -> WorldClockWidgetProvider.previewViews(context, settings)
            WidgetKind.TIMER -> TimerWidgetProvider.previewViews(context, settings)
            WidgetKind.STOPWATCH -> StopwatchWidgetProvider.previewViews(context, settings)
        }
        val extras = Bundle().apply {
            putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview)
        }
        val callback = if (kind == WidgetKind.ANALOG) {
            PendingIntent.getBroadcast(
                context,
                kind.ordinal,
                Intent(context, WidgetPinnedReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        } else {
            null
        }
        AppWidgetManager.getInstance(context).requestPinAppWidget(provider, extras, callback)
    }

    /** Refreshes Android 15+ launcher picker previews across all eleven widget providers. */
    fun refreshAllPreviews(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            ClockWidgetRenderer.publishPreview(app, force)
            FlipClockWidgetProvider.publishPreview(app, force)
            EditorialClockWidgetProvider.publishPreview(app, force)
            StackedClockWidgetProvider.publishPreview(app, force)
            PillDuoWidgetProvider.publishPreview(app, force)
            HorizonWidgetProvider.publishPreview(app, force)
            DayProgressWidgetProvider.publishPreview(app, force)
            NextAlarmWidgetProvider.publishPreview(app, force)
            WorldClockWidgetProvider.publishPreview(app, force)
            TimerWidgetProvider.publishPreview(app, force)
            StopwatchWidgetProvider.publishPreview(app, force)
        }
    }
}

/** Receives the pin callback for the configurable analog clock and opens its customizer. */
class WidgetPinnedReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetEntryPoints.reconfigure(context.applicationContext, id)
        }
    }
}
