package app.materialclock

import android.app.Application
import app.materialclock.alarm.ClockShortcuts
import app.materialclock.alarm.ClockSurfaces
import app.materialclock.widget.HorizonWidgetProvider
import app.materialclock.widget.NextAlarmWidgetProvider
import app.materialclock.widget.StackedClockWidgetProvider
import app.materialclock.widget.TimerWidgetProvider
import app.materialclock.widget.WidgetEntryPoints

class ClockApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ClockSurfaces.onNextAlarmWidgetsRefresh = { NextAlarmWidgetProvider.refreshAll(it) }
        ClockSurfaces.onTimerWidgetsRefresh = { TimerWidgetProvider.refreshAll(it) }
        ClockSurfaces.onStackedWidgetsRefresh = { StackedClockWidgetProvider.refreshAll(it) }
        ClockSurfaces.onHorizonWidgetsRefresh = { HorizonWidgetProvider.refreshAll(it) }
        ClockSurfaces.onPreviewsRefresh = { WidgetEntryPoints.refreshAllPreviews(it, force = true) }
        ClockShortcuts.publish(this)
        WidgetEntryPoints.refreshAllPreviews(this, force = false)
    }
}
