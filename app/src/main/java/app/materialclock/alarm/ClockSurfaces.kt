package app.materialclock.alarm

import android.content.Context
import app.materialclock.widget.ClockWidgetProvider

/**
 * Single fan-out point when alarms, timers, or theme settings change, so home-screen widgets and
 * the Quick Settings tile stay in sync whether the change came from the app, a notification button,
 * a widget tap, or a voice command.
 */
object ClockSurfaces {

    var onNextAlarmWidgetsRefresh: ((Context) -> Unit)? = null
    var onTimerWidgetsRefresh: ((Context) -> Unit)? = null
    var onStackedWidgetsRefresh: ((Context) -> Unit)? = null
    var onHorizonWidgetsRefresh: ((Context) -> Unit)? = null
    var onAlarmMetaClockWidgetsRefresh: ((Context) -> Unit)? = null
    var onWorldWidgetsRefresh: ((Context) -> Unit)? = null
    var onStopwatchWidgetsRefresh: ((Context) -> Unit)? = null
    var onAllThemedWidgetsRefresh: ((Context) -> Unit)? = null
    var onPreviewsRefresh: ((Context) -> Unit)? = null

    fun onAlarmsChanged(context: Context) {
        SamayTileService.requestUpdate(context)
        onNextAlarmWidgetsRefresh?.invoke(context)
        onStackedWidgetsRefresh?.invoke(context)
        onHorizonWidgetsRefresh?.invoke(context)
        onAlarmMetaClockWidgetsRefresh?.invoke(context)
    }

    fun onTimersChanged(context: Context) {
        SamayTileService.requestUpdate(context)
        onTimerWidgetsRefresh?.invoke(context)
    }

    fun onCitiesChanged(context: Context) {
        onWorldWidgetsRefresh?.invoke(context)
    }

    fun onStopwatchChanged(context: Context) {
        onStopwatchWidgetsRefresh?.invoke(context)
    }

    fun onThemeChanged(context: Context) {
        ClockWidgetProvider.refreshAll(context)
        onStackedWidgetsRefresh?.invoke(context)
        onHorizonWidgetsRefresh?.invoke(context)
        onNextAlarmWidgetsRefresh?.invoke(context)
        onTimerWidgetsRefresh?.invoke(context)
        onAllThemedWidgetsRefresh?.invoke(context)
        onPreviewsRefresh?.invoke(context)
    }
}
