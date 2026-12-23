package app.materialclock.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import app.materialclock.R
import app.materialclock.data.ClockStore
import app.materialclock.ui.sheets.SILENT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * The ringer.
 *
 * ## Why this one *is* a foreground service
 *
 * Unlike the timer and stopwatch notifications, which are a timestamp the platform renders, a
 * ringing alarm is genuine ongoing work: a looping `MediaPlayer` and a repeating vibration that
 * must keep running with the screen off and the app long since swapped out. That is what a
 * foreground service is for. It is started from an exact alarm's broadcast, which grants the
 * temporary allowlist that makes a background start legal.
 *
 * ## Audio & crescendo
 *
 * `USAGE_ALARM` routes to the alarm stream, survives Do Not Disturb, and requests transient
 * exclusive audio focus so music or podcasts pause cleanly while the alarm sounds and resume once
 * it stops. When gradual volume is enabled, the player ramps softly from quiet to full volume on a
 * smooth ease-in curve instead of jolting the room awake at millisecond zero.
 */
class AlarmService : Service() {

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var silenceJob: Job? = null
    private var crescendoJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notifications.ensureChannels(this)
        when (intent?.action) {
            ACTION_START -> startRinging(intent.getLongExtra(AlarmReceiver.EXTRA_ID, -1L))
            ACTION_START_TIMER -> startTimerChime(
                id = intent.getLongExtra(AlarmReceiver.EXTRA_ID, -1L),
                label = intent.getStringExtra(AlarmRingActivity.EXTRA_LABEL).orEmpty(),
            )
            else -> stopSelf()
        }
        // Not sticky: a restarted ringer with no intent has no idea which alarm it is, and an
        // alarm that resurrects itself after the user killed the app is a bug report.
        return START_NOT_STICKY
    }

    private fun startRinging(id: Long) {
        stopPlaybackOnly()
        scope.launch {
            val store = ClockStore(this@AlarmService)
            val alarm = store.alarmsSafe().firstOrNull { it.id == id }
            val settings = store.settingsSafe()
            val label = alarm?.label?.ifBlank { null } ?: "Alarm"

            _session.value = RingingSession.Alarm(id, label)
            foreground(ringingNotification(this@AlarmService, id, label))

            if (alarm?.soundUri != SILENT) {
                val uri = alarm?.soundUri?.let(Uri::parse) ?: defaultAlarmUri()
                play(uri, crescendoSeconds = settings.alarms.gradualVolumeSeconds)
            }
            if (alarm?.vibrate != false) vibrate(ALARM_PATTERN)

            scheduleAutoSilence(settings.alarms.silenceAfterMinutes)
        }
    }

    private fun startTimerChime(id: Long, label: String) {
        stopPlaybackOnly()
        scope.launch {
            val settings = ClockStore(this@AlarmService).settingsSafe()
            val cleanLabel = label.ifBlank { "Timer" }

            _session.value = RingingSession.Timer(id, cleanLabel)
            foreground(timerNotification(this@AlarmService, id, cleanLabel))

            if (settings.timers.soundUri != SILENT) {
                val uri = settings.timers.soundUri?.let(Uri::parse) ?: defaultAlarmUri()
                play(uri, crescendoSeconds = 0)
            }
            if (settings.timers.vibrate) vibrate(TIMER_PATTERN)

            scheduleAutoSilence(settings.alarms.silenceAfterMinutes)
        }
    }

    private fun scheduleAutoSilence(minutes: Int) {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            // 0 is "Never". Multiplying it out would `delay(0)` and stop the service on the
            // next dispatch, so the alarm would silence itself the instant it started ringing.
            if (minutes <= 0) return@launch
            delay(minutes * 60_000L)
            stopSelf()
        }
    }

    private fun foreground(n: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(Notifications.ID_RINGING, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(Notifications.ID_RINGING, n)
        }
    }

    private fun alarmAudioAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    private fun requestFocus() {
        val am = getSystemService<AudioManager>() ?: return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(alarmAudioAttributes())
            .setOnAudioFocusChangeListener {}
            .build()
        audioFocusRequest = req
        runCatching { am.requestAudioFocus(req) }
    }

    private fun abandonFocus() {
        val req = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching { getSystemService<AudioManager>()?.abandonAudioFocusRequest(req) }
    }

    private fun play(uri: Uri, crescendoSeconds: Int) {
        requestFocus()
        val initialVolume = if (crescendoSeconds > 0) CRESCENDO_START_VOLUME else 1f
        val attrs = alarmAudioAttributes()
        val started = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@AlarmService, uri)
                isLooping = true
                prepare()
                setVolume(initialVolume, initialVolume)
                start()
            }
        }.getOrElse {
            // A ringtone the user picked can be deleted, or live on an unmounted SD card. Silence
            // is not an acceptable alarm, so fall back rather than let the exception kill it.
            runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(this@AlarmService, defaultAlarmUri())
                    isLooping = true
                    prepare()
                    setVolume(initialVolume, initialVolume)
                    start()
                }
            }.getOrNull()
        }
        player = started
        if (started != null && crescendoSeconds > 0) {
            crescendoJob?.cancel()
            crescendoJob = scope.launch {
                val totalMs = crescendoSeconds * 1000L
                val startMs = System.currentTimeMillis()
                while (true) {
                    delay(150L)
                    val t = ((System.currentTimeMillis() - startMs).toFloat() / totalMs).coerceIn(0f, 1f)
                    val v = CRESCENDO_START_VOLUME + (1f - CRESCENDO_START_VOLUME) * t.pow(1.6f)
                    runCatching { started.setVolume(v, v) }.onFailure { return@launch }
                    if (t >= 1f) return@launch
                }
            }
        }
    }

    private fun vibrate(pattern: LongArray) {
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService<VibratorManager>()?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService<Vibrator>()
        }
        val effect = VibrationEffect.createWaveform(pattern, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_ALARM)
                .build()
            vibrator?.vibrate(effect, attrs)
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(effect, alarmAudioAttributes())
        }
    }

    private fun stopPlaybackOnly() {
        crescendoJob?.cancel()
        crescendoJob = null
        silenceJob?.cancel()
        silenceJob = null
        runCatching { player?.stop() }
        player?.release()
        player = null
        vibrator?.cancel()
        abandonFocus()
    }

    override fun onDestroy() {
        _session.value = null
        stopPlaybackOnly()
        scope.cancel()
        NotificationManagerCompat.from(this).cancel(Notifications.ID_RINGING)
        super.onDestroy()
    }

    private fun defaultAlarmUri(): Uri =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    sealed interface RingingSession {
        val id: Long
        val label: String

        data class Alarm(override val id: Long, override val label: String) : RingingSession
        data class Timer(override val id: Long, override val label: String) : RingingSession
    }

    companion object {
        const val ACTION_START = "app.materialclock.RING"
        const val ACTION_START_TIMER = "app.materialclock.RING_TIMER"

        private const val CRESCENDO_START_VOLUME = 0.08f

        /** Half a second on, half off: insistent without being a klaxon. */
        private val ALARM_PATTERN = longArrayOf(0, 500, 500)
        private val TIMER_PATTERN = longArrayOf(0, 300, 200, 300, 900)

        private val _session = MutableStateFlow<RingingSession?>(null)
        /** Live ringing session so [AlarmRingActivity] closes automatically when silenced remotely. */
        val session: StateFlow<RingingSession?> = _session.asStateFlow()

        fun stop(context: Context) {
            context.stopService(Intent(context, AlarmService::class.java))
        }

        private fun ringingNotification(context: Context, id: Long, label: String) =
            NotificationCompat.Builder(context, Notifications.CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_stat_alarm)
                .setContentTitle(label)
                .setContentText("Alarm")
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                // The full-screen intent is what wakes the device and puts the dismiss screen in
                // front of a locked phone. It degrades to a heads-up banner where the permission
                // is not held. That is still usable, since both actions are on the notification.
                .setFullScreenIntent(AlarmRingActivity.intent(context, id, label), true)
                .setContentIntent(AlarmRingActivity.intent(context, id, label))
                .addAction(0, "Snooze", Notifications.broadcast(context, ClockActionReceiver.ACTION_SNOOZE, 10, id))
                .addAction(0, "Dismiss", Notifications.broadcast(context, ClockActionReceiver.ACTION_DISMISS, 11, id))
                .build()

        private fun timerNotification(context: Context, id: Long, label: String) =
            NotificationCompat.Builder(context, Notifications.CHANNEL_ALARM)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle(label)
                .setContentText("Time's up")
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setFullScreenIntent(AlarmRingActivity.timerIntent(context, id, label), true)
                .setContentIntent(AlarmRingActivity.timerIntent(context, id, label))
                .addAction(0, "+1 min", Notifications.broadcast(context, ClockActionReceiver.ACTION_TIMER_RESTART_PLUS_ONE, 23, id))
                .addAction(0, "Stop", Notifications.broadcast(context, ClockActionReceiver.ACTION_DISMISS, 24, id))
                .build()
    }
}
