package app.materialclock.alarm

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.ui.rememberWallTicker
import app.materialclock.ui.screens.WidePill
import app.materialclock.ui.theme.ClockFace
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.ui.util.stateMorph
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The screen a ringing alarm or finished timer puts in front of you.
 *
 * ## Getting onto a locked phone
 *
 * `setShowWhenLocked` and `setTurnScreenOn` put this over the keyguard with the display off. They
 * are set before `setContent` so the window attributes are right before the first frame.
 *
 * ## Safe in the dark
 *
 * Pressing either volume key snoozes a ringing alarm (or stops a finished timer). Dismissing on
 * screen uses a slide-across pill with threshold haptics so a sleepy accidental tap never cancels
 * an alarm you meant to snooze.
 */
class AlarmRingActivity : ComponentActivity() {

    private var alarmId: Long = -1L
    private var isTimerMode: Boolean = false
    private var ringLabel: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        getSystemService<KeyguardManager>()?.requestDismissKeyguard(this, null)

        readIntent(intent)
        val store = ClockStore(applicationContext)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        setContent {
            val settings by if (ClockStore.isUserUnlocked(applicationContext)) {
                store.settings.collectAsStateWithLifecycle(initialValue = ClockSettings())
            } else {
                remember { mutableStateOf(ClockSettings()) }
            }
            val session by AlarmService.session.collectAsStateWithLifecycle()
            var sawSession by remember { mutableStateOf(session != null) }
            LaunchedEffect(session) {
                if (session != null) {
                    sawSession = true
                } else if (sawSession) {
                    // Ringer was dismissed from the notification shade or auto-silenced.
                    finish()
                }
            }

            ClockTheme(settings.theme) {
                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
                    RingingScreen(
                        isTimer = isTimerMode,
                        label = ringLabel,
                        snoozeMinutes = settings.alarms.snoozeMinutes,
                        onSecondary = {
                            if (isTimerMode) restartTimerPlusOne() else snoozeAlarm()
                        },
                        onDismiss = { dismissRinging() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_FOCUS,
            -> {
                if (isTimerMode) dismissRinging() else snoozeAlarm()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun readIntent(intent: Intent) {
        alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ID, -1L)
        ringLabel = intent.getStringExtra(EXTRA_LABEL).orEmpty()
        isTimerMode = intent.getStringExtra(EXTRA_MODE) == MODE_TIMER
    }

    private fun snoozeAlarm() {
        sendBroadcast(action(ClockActionReceiver.ACTION_SNOOZE, alarmId))
        finish()
    }

    private fun restartTimerPlusOne() {
        sendBroadcast(
            action(ClockActionReceiver.ACTION_TIMER_RESTART_PLUS_ONE, alarmId)
                .putExtra(EXTRA_LABEL, ringLabel)
        )
        finish()
    }

    private fun dismissRinging() {
        sendBroadcast(action(ClockActionReceiver.ACTION_DISMISS, alarmId))
        finish()
    }

    private fun action(name: String, id: Long) =
        Intent(this, ClockActionReceiver::class.java)
            .setPackage(packageName)
            .setAction(name)
            .putExtra(AlarmReceiver.EXTRA_ID, id)

    companion object {
        const val EXTRA_LABEL = "label"
        const val EXTRA_MODE = "mode"
        const val MODE_ALARM = "alarm"
        const val MODE_TIMER = "timer"

        fun intent(context: Context, id: Long, label: String): PendingIntent =
            PendingIntent.getActivity(
                context,
                id.toInt(),
                Intent(context, AlarmRingActivity::class.java)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(AlarmReceiver.EXTRA_ID, id)
                    .putExtra(EXTRA_LABEL, label)
                    .putExtra(EXTRA_MODE, MODE_ALARM),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        fun timerIntent(context: Context, id: Long, label: String): PendingIntent =
            PendingIntent.getActivity(
                context,
                TIMER_INTENT_BASE + id.toInt(),
                Intent(context, AlarmRingActivity::class.java)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(AlarmReceiver.EXTRA_ID, id)
                    .putExtra(EXTRA_LABEL, label)
                    .putExtra(EXTRA_MODE, MODE_TIMER),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        private const val TIMER_INTENT_BASE = 20_000
    }
}

@Composable
private fun RingingScreen(
    isTimer: Boolean,
    label: String,
    snoozeMinutes: Int,
    onSecondary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val nowMillis by rememberWallTicker()
    val context = LocalContext.current
    val use24h = remember(context) { DateFormat.is24HourFormat(context) }
    val localTime = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalTime()
    val haptics = rememberHaptics()

    val infinite = rememberInfiniteTransition(label = "ringHalo")
    val rotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 28_000, easing = LinearEasing)),
        label = "haloRotate",
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_600),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "haloBreathe",
    )

    val displayHour = if (use24h) localTime.hour else ((localTime.hour % 12).takeIf { it != 0 } ?: 12)
    val meridiem = if (use24h) null else if (localTime.hour < 12) "AM" else "PM"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = label.ifBlank { if (isTimer) "Timer" else "Alarm" },
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (isTimer) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Time's up",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            // A calm breathing expressive shape behind the numerals gives the screen life without flashing.
            Box(
                modifier = Modifier
                    .size(290.dp)
                    .graphicsLayer {
                        rotationZ = rotation
                        scaleX = breathe
                        scaleY = breathe
                    }
                    .clip(
                        if (isTimer) {
                            MaterialShapes.Cookie12Sided.toShape()
                        } else {
                            MaterialShapes.SoftBurst.toShape()
                        }
                    )
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Numerals(
                    text = if (isTimer) "00:00" else "%02d:%02d".format(displayHour, localTime.minute),
                    capHeight = if (isTimer) 104.dp else 132.dp,
                    color = MaterialTheme.colorScheme.primary,
                    width = if (isTimer) ClockFace.TIMER_WIDTH else ClockFace.CONDENSED,
                    weight = if (isTimer) ClockFace.TIMER_WEIGHT else ClockFace.WEIGHT_ON,
                    tracking = if (isTimer) 0f else ClockFace.CONDENSED_TRACKING,
                    slashedZero = isTimer,
                )
                if (!isTimer && meridiem != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = meridiem,
                        style = MaterialTheme.typography.titleLargeEmphasized,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SlideActionPill(
            text = if (isTimer) "Slide to stop" else "Slide to dismiss",
            accessibilityLabel = if (isTimer) "Stop timer" else "Dismiss alarm",
            icon = if (isTimer) Icons.Rounded.TimerOff else Icons.Rounded.AlarmOff,
            onCommit = {
                haptics.play(Haptic.Success)
                onDismiss()
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        WidePill(
            text = if (isTimer) "+1 min" else "Snooze $snoozeMinutes min",
            onClick = {
                haptics.play(Haptic.Tap)
                onSecondary()
            },
            outlined = true,
            content = MaterialTheme.colorScheme.onSurface,
            height = 72.dp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Tactile slide-to-dismiss pill:
 * - A traveling triple-chevron shimmer and gentle idle knob breath show the slide direction cleanly.
 * - Tapping the track or knob hops the knob forward 28 dp with a crisp tick and springs it back,
 *   teaching "slide me" purely through physics if a sleepy user pokes instead of dragging.
 * - Dragging morphs the knob into a cookie, ticks once across the commit threshold, springs back
 *   if released early, and fires [onCommit] cleanly at the far end.
 */
@Composable
private fun SlideActionPill(
    text: String,
    accessibilityLabel: String,
    icon: ImageVector,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val springSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

    val trackHeight = 88.dp
    val knobInset = 8.dp
    val knobSize = trackHeight - knobInset * 2

    val shimmerTransition = rememberInfiniteTransition(label = "slideShimmer")
    val shimmerPhase by shimmerTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_650, easing = LinearEasing)),
        label = "shimmerPhase",
    )

    BoxWithConstraints(
        modifier = modifier
            .height(trackHeight)
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .semantics(mergeDescendants = true) {
                contentDescription = accessibilityLabel
                role = Role.Button
                onClick(label = accessibilityLabel) {
                    onCommit()
                    true
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val maxDragPx = with(density) { (maxWidth - knobSize - knobInset * 2).toPx().coerceAtLeast(1f) }
        val nudgePx = with(density) { 28.dp.toPx() }.coerceAtMost(maxDragPx * 0.35f)
        val idleHopPx = with(density) { 5.dp.toPx() }
        val offsetX = remember { Animatable(0f) }
        var dragging by remember { mutableStateOf(false) }
        var crossed by remember { mutableStateOf(false) }
        var committed by remember { mutableStateOf(false) }
        val progress = (offsetX.value / maxDragPx).coerceIn(0f, 1f)
        val knobShape = stateMorph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided, crossed)

        // Subtle periodic knob invitation synced with the first pulse of the chevron shimmer.
        val idleBreath = if (!dragging && !committed && offsetX.value < 0.5f) {
            val t = (shimmerPhase / 0.34f).coerceIn(0f, 1f)
            kotlin.math.sin(t * kotlin.math.PI).toFloat() * idleHopPx
        } else {
            0f
        }

        fun tapNudge() {
            if (committed || dragging) return
            haptics.play(Haptic.Segment)
            scope.launch {
                offsetX.animateTo(
                    nudgePx,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.7f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessHigh,
                    ),
                )
                offsetX.animateTo(0f, springSpec)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(nudgePx) {
                    detectTapGestures { tapNudge() }
                },
        )

        Text(
            text = text,
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier
                .align(Alignment.Center)
                .alpha((1f - progress * 1.4f).coerceIn(0f, 1f)),
        )

        // Traveling triple-chevron shimmer showing rightward drag affordance.
        androidx.compose.foundation.layout.Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 18.dp)
                .alpha((1f - progress * 1.4f).coerceIn(0f, 1f)),
            horizontalArrangement = Arrangement.spacedBy((-12).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0..2) {
                val center = 0.2f + i * 0.22f
                val dist = kotlin.math.abs(shimmerPhase - center)
                val glow = (1f - (dist / 0.28f)).coerceIn(0f, 1f)
                val chevAlpha = 0.18f + 0.58f * glow
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = chevAlpha),
                    modifier = Modifier.size(26.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .padding(start = knobInset)
                .offset { IntOffset((offsetX.value + idleBreath).roundToInt(), 0) }
                .size(knobSize)
                .clip(knobShape)
                .background(MaterialTheme.colorScheme.tertiary)
                .pointerInput(nudgePx) {
                    detectTapGestures { tapNudge() }
                }
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        if (committed) return@rememberDraggableState
                        dragging = true
                        val next = (offsetX.value + delta).coerceIn(0f, maxDragPx)
                        scope.launch { offsetX.snapTo(next) }
                        val nowCrossed = next >= maxDragPx * COMMIT_THRESHOLD
                        if (nowCrossed != crossed) {
                            crossed = nowCrossed
                            if (nowCrossed) haptics.play(Haptic.Threshold)
                        }
                    },
                    onDragStarted = { dragging = true },
                    onDragStopped = {
                        dragging = false
                        if (committed) return@draggable
                        if (offsetX.value >= maxDragPx * COMMIT_THRESHOLD) {
                            committed = true
                            scope.launch {
                                offsetX.animateTo(maxDragPx, springSpec)
                                onCommit()
                            }
                        } else {
                            crossed = false
                            scope.launch { offsetX.animateTo(0f, springSpec) }
                        }
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

private const val COMMIT_THRESHOLD = 0.78f
