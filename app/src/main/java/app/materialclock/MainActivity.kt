package app.materialclock

import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.materialclock.alarm.Notifications
import app.materialclock.ui.ClockApp

class MainActivity : ComponentActivity() {

    /**
     * Which tab to open on, plus an optional one-shot request to open the Add Alarm sheet (from
     * the launcher shortcut or an incomplete `ACTION_SET_ALARM` intent). A monotonic nonce lets
     * repeated taps of the same shortcut or notification re-trigger reliably on this `singleTask`
     * activity.
     */
    private var startTab by mutableStateOf<String?>(null)
    private var openAddAlarm by mutableStateOf(false)
    private var launchNonce by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyIntent(intent)
        // Edge-to-edge is enabled inside ClockTheme, where the effective dark/light state is known
        // and the system-bar icon contrast can be set to match it.
        setContent {
            ClockApp(
                startTab = startTab,
                openAddAlarm = openAddAlarm,
                launchNonce = launchNonce,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(intent: Intent?) {
        val tab = when (intent?.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> Notifications.TAB_ALARMS
            AlarmClock.ACTION_SHOW_TIMERS -> Notifications.TAB_TIMERS
            else -> intent?.getStringExtra(Notifications.EXTRA_TAB)
        }
        startTab = tab
        openAddAlarm = intent?.getBooleanExtra(EXTRA_OPEN_ADD_ALARM, false) == true
        launchNonce += 1
    }

    companion object {
        const val EXTRA_OPEN_ADD_ALARM = "open_add_alarm"
    }
}
