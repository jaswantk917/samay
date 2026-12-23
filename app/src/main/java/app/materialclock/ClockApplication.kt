package app.materialclock

import android.app.Application
import app.materialclock.alarm.ClockShortcuts
import app.materialclock.alarm.ClockSurfaces
import app.materialclock.widget.ClockWidgetRenderer
import app.materialclock.widget.NextAlarmWidgetProvider
import app.materialclock.widget.TimerWidgetProvider
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

class ClockApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ClockSurfaces.onNextAlarmWidgetsRefresh = { NextAlarmWidgetProvider.refreshAll(it) }
        ClockSurfaces.onTimerWidgetsRefresh = { TimerWidgetProvider.refreshAll(it) }
        ClockShortcuts.publish(this)

        @OptIn(DelicateCoroutinesApi::class)
        GlobalScope.launch(Dispatchers.Default) {
            ClockWidgetRenderer.publishPreview(this@ClockApplication)
            NextAlarmWidgetProvider.publishPreview(this@ClockApplication)
            TimerWidgetProvider.publishPreview(this@ClockApplication)
        }
    }
}
