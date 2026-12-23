package app.materialclock.alarm

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.materialclock.MainActivity
import kotlinx.coroutines.launch

/**
 * Translucent entry point for standard [android.provider.AlarmClock] intents.
 *
 * Keeping voice and third-party actions off [MainActivity] lets `EXTRA_SKIP_UI=true` requests
 * ("Hey Google, set a timer for 5 minutes") complete silently without flashing the main window,
 * while interactive requests forward straight to the right tab in [MainActivity].
 */
class AlarmClockActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incoming = intent ?: run {
            finish()
            return
        }
        lifecycleScope.launch {
            val outcome = runCatching {
                AlarmClockIntentHandler.handle(applicationContext, incoming)
            }.getOrDefault(AlarmClockIntentHandler.Outcome(openUi = true))

            if (outcome.openUi) {
                startActivity(
                    Intent(this@AlarmClockActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(Notifications.EXTRA_TAB, outcome.tab)
                        .putExtra(MainActivity.EXTRA_OPEN_ADD_ALARM, outcome.openAddAlarm)
                )
            }
            finish()
        }
    }
}
