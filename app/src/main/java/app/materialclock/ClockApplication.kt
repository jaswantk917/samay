package app.materialclock

import android.app.Application
import app.materialclock.alarm.ClockShortcuts
import app.materialclock.alarm.ClockSurfaces
import app.materialclock.widget.DayProgressWidgetProvider
import app.materialclock.widget.EditorialClockWidgetProvider
import app.materialclock.widget.FlipClockWidgetProvider
import app.materialclock.widget.HorizonWidgetProvider
import app.materialclock.widget.NextAlarmWidgetProvider
import app.materialclock.widget.PillDuoWidgetProvider
import app.materialclock.widget.StackedClockWidgetProvider
import app.materialclock.widget.StopwatchWidgetProvider
import app.materialclock.widget.TimerWidgetProvider
import app.materialclock.widget.WidgetEntryPoints
import app.materialclock.widget.WorldClockWidgetProvider

class ClockApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ClockSurfaces.onNextAlarmWidgetsRefresh = { NextAlarmWidgetProvider.refreshAll(it) }
        ClockSurfaces.onTimerWidgetsRefresh = { TimerWidgetProvider.refreshAll(it) }
        ClockSurfaces.onStackedWidgetsRefresh = { StackedClockWidgetProvider.refreshAll(it) }
        ClockSurfaces.onHorizonWidgetsRefresh = { HorizonWidgetProvider.refreshAll(it) }
        ClockSurfaces.onAlarmMetaClockWidgetsRefresh = {
            FlipClockWidgetProvider.refreshAll(it)
            EditorialClockWidgetProvider.refreshAll(it)
            PillDuoWidgetProvider.refreshAll(it)
        }
        ClockSurfaces.onWorldWidgetsRefresh = { WorldClockWidgetProvider.refreshAll(it) }
        ClockSurfaces.onStopwatchWidgetsRefresh = { StopwatchWidgetProvider.refreshAll(it) }
        ClockSurfaces.onAllThemedWidgetsRefresh = {
            FlipClockWidgetProvider.refreshAll(it)
            EditorialClockWidgetProvider.refreshAll(it)
            PillDuoWidgetProvider.refreshAll(it)
            DayProgressWidgetProvider.refreshAll(it)
            WorldClockWidgetProvider.refreshAll(it)
            StopwatchWidgetProvider.refreshAll(it)
        }
        ClockSurfaces.onPreviewsRefresh = { WidgetEntryPoints.refreshAllPreviews(it, force = true) }
        ClockShortcuts.publish(this)
        WidgetEntryPoints.refreshAllPreviews(this, force = false)
    }
}
