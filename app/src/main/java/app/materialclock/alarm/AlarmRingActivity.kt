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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.ui.rememberWallTicker
import app.materialclock.ui.theme.ClockFace
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.ui.util.stateMorph
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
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
 * screen uses a slide-across pill with live 1:1 visual coupling to the breathing halo, threshold
 * haptics, and a calm confirmation transition before closing so audio stops immediately with zero
 * harsh cut.
 */
class AlarmRingActivity : ComponentActivity() {

    private var alarmId: Long = -1L
    private var isTimerMode: Boolean = false
    private var ringLabel: String = ""
    private var isPreviewMode: Boolean = false

    private val hardwareKeyTrigger = mutableIntStateOf(0)
    private var localActionDispatched: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readIntent(intent)

        if (!isPreviewMode) {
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
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, android.R.anim.fade_in, android.R.anim.fade_out)
        }

        val store = ClockStore(applicationContext)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isPreviewMode) finishSmoothly()
            }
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
                if (isPreviewMode) return@LaunchedEffect
                if (session != null) {
                    sawSession = true
                } else if (sawSession && !localActionDispatched) {
                    // Ringer was dismissed from the notification shade or auto-silenced.
                    finishSmoothly()
                }
            }

            ClockTheme(settings.theme) {
                Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
                    RingingScreen(
                        isTimer = isTimerMode,
                        isPreview = isPreviewMode,
                        label = ringLabel,
                        snoozeMinutes = settings.alarms.snoozeMinutes,
                        hardwareTrigger = hardwareKeyTrigger.intValue,
                        onDispatchSecondary = {
                            localActionDispatched = true
                            if (!isPreviewMode) {
                                if (isTimerMode) dispatchRestartTimerPlusOne() else dispatchSnoozeAlarm()
                            }
                        },
                        onDispatchDismiss = {
                            localActionDispatched = true
                            if (!isPreviewMode) {
                                dispatchDismissRinging()
                            }
                        },
                        onFinished = { finishSmoothly() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        localActionDispatched = false
        readIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_CAMERA,
            KeyEvent.KEYCODE_FOCUS,
            -> {
                hardwareKeyTrigger.intValue += 1
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun readIntent(intent: Intent) {
        alarmId = intent.getLongExtra(AlarmReceiver.EXTRA_ID, -1L)
        ringLabel = intent.getStringExtra(EXTRA_LABEL).orEmpty()
        isTimerMode = intent.getStringExtra(EXTRA_MODE) == MODE_TIMER
        isPreviewMode = intent.getBooleanExtra(EXTRA_PREVIEW, false)
    }

    private fun dispatchSnoozeAlarm() {
        sendBroadcast(action(ClockActionReceiver.ACTION_SNOOZE, alarmId))
    }

    private fun dispatchRestartTimerPlusOne() {
        sendBroadcast(
            action(ClockActionReceiver.ACTION_TIMER_RESTART_PLUS_ONE, alarmId)
                .putExtra(EXTRA_LABEL, ringLabel)
        )
    }

    private fun dispatchDismissRinging() {
        sendBroadcast(action(ClockActionReceiver.ACTION_DISMISS, alarmId))
    }

    private fun finishSmoothly() {
        finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
    }

    private fun action(name: String, id: Long) =
        Intent(this, ClockActionReceiver::class.java)
            .setPackage(packageName)
            .setAction(name)
            .putExtra(AlarmReceiver.EXTRA_ID, id)

    companion object {
        const val EXTRA_LABEL = "label"
        const val EXTRA_MODE = "mode"
        const val EXTRA_PREVIEW = "preview"
        const val MODE_ALARM = "alarm"
        const val MODE_TIMER = "timer"

        /** Opens a safe interactive preview of the ringing, snooze, and slide-to-stop transitions. */
        fun previewIntent(context: Context, label: String = "Morning alarm"): Intent =
            Intent(context, AlarmRingActivity::class.java)
                .putExtra(AlarmReceiver.EXTRA_ID, -1L)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_MODE, MODE_ALARM)
                .putExtra(EXTRA_PREVIEW, true)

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

private sealed interface RingOutcome {
    data object Dismissed : RingOutcome
    data class Snoozed(val untilLabel: String) : RingOutcome
    data object PlusOne : RingOutcome
}

@Composable
private fun RingingScreen(
    isTimer: Boolean,
    isPreview: Boolean,
    label: String,
    snoozeMinutes: Int,
    hardwareTrigger: Int,
    onDispatchSecondary: () -> Unit,
    onDispatchDismiss: () -> Unit,
    onFinished: () -> Unit,
) {
    val nowMillis by rememberWallTicker()
    val context = LocalContext.current
    val use24h = remember(context) { DateFormat.is24HourFormat(context) }
    val localTime = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalTime()
    val snoozeUntilTime = remember(localTime, snoozeMinutes) { localTime.plusMinutes(snoozeMinutes.toLong()) }
    val snoozeUntilLabel = remember(snoozeUntilTime, use24h) { formatClockTime(snoozeUntilTime, use24h) }
    val haptics = rememberHaptics()
    val density = LocalDensity.current

    var dragProgress by remember { mutableFloatStateOf(0f) }
    var outcome by remember { mutableStateOf<RingOutcome?>(null) }

    // Staggered Material 3 Expressive entrance & silky outcome exit.
    val enterHalo = remember { Animatable(0f) }
    val enterControls = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        launch {
            enterHalo.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 320f))
        }
        delay(55L)
        enterControls.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 360f))
    }

    fun commitDismiss() {
        if (outcome != null) return
        haptics.play(Haptic.Success)
        onDispatchDismiss()
        outcome = RingOutcome.Dismissed
    }

    fun commitSecondary() {
        if (outcome != null) return
        haptics.play(Haptic.Confirm)
        onDispatchSecondary()
        outcome = if (isTimer) RingOutcome.PlusOne else RingOutcome.Snoozed(snoozeUntilLabel)
    }

    // Volume/camera hardware key mirrors the same confirmation transition cleanly.
    LaunchedEffect(hardwareTrigger) {
        if (hardwareTrigger > 0) {
            if (isTimer) commitDismiss() else commitSecondary()
        }
    }

    // Calm confirmation hold followed by a soft scale-down fade out before finishing the activity.
    LaunchedEffect(outcome) {
        if (outcome != null) {
            delay(480L)
            launch { exitScale.animateTo(0.92f, tween(durationMillis = 190)) }
            exitAlpha.animateTo(0f, tween(durationMillis = 190))
            onFinished()
        }
    }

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

    val controlsAlpha by animateFloatAsState(
        targetValue = if (outcome == null) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "controlsFade",
    )
    val controlsShiftDp by animateFloatAsState(
        targetValue = if (outcome == null) 0f else 28f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "controlsShift",
    )
    val haloColor by animateColorAsState(
        targetValue = when (outcome) {
            null -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            RingOutcome.Dismissed -> MaterialTheme.colorScheme.tertiaryContainer
            is RingOutcome.Snoozed, RingOutcome.PlusOne -> MaterialTheme.colorScheme.primaryContainer
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "haloColor",
    )
    val settledHaloScale by animateFloatAsState(
        targetValue = if (outcome == null) 1f else 0.86f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "haloSettleScale",
    )

    val displayHour = if (use24h) localTime.hour else ((localTime.hour % 12).takeIf { it != 0 } ?: 12)
    val meridiem = if (use24h) null else if (localTime.hour < 12) "AM" else "PM"

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp
        val fastEffectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val defaultSpatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
        val fastSpatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

        @Composable
        fun HaloAndTime(haloSizeDp: androidx.compose.ui.unit.Dp, numeralCapDp: androidx.compose.ui.unit.Dp) {
            Box(contentAlignment = Alignment.Center) {
                val liveBreathe = lerp(breathe, 0.90f, dragProgress)
                val haloScale = lerp(0.72f, 1f, enterHalo.value) * (if (outcome == null) liveBreathe else settledHaloScale)
                Box(
                    modifier = Modifier
                        .size(haloSizeDp)
                        .graphicsLayer {
                            rotationZ = if (outcome == null) rotation else 0f
                            scaleX = haloScale
                            scaleY = haloScale
                            alpha = enterHalo.value
                        }
                        .clip(
                            when {
                                outcome != null -> MaterialShapes.Cookie9Sided.toShape()
                                isTimer -> MaterialShapes.Cookie12Sided.toShape()
                                else -> MaterialShapes.SoftBurst.toShape()
                            }
                        )
                        .background(haloColor),
                )

                AnimatedContent(
                    targetState = outcome,
                    transitionSpec = {
                        (fadeIn(fastEffectsSpec) +
                            scaleIn(defaultSpatialSpec, initialScale = 0.84f)) togetherWith
                            (fadeOut(fastEffectsSpec) +
                                scaleOut(fastSpatialSpec, targetScale = 0.9f))
                    },
                    label = "ringCenterState",
                ) { resolved ->
                    if (resolved == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.graphicsLayer {
                                val e = enterHalo.value
                                alpha = e * (1f - dragProgress * 0.34f)
                                val s = lerp(0.92f, 1f, e) * lerp(1f, 0.94f, dragProgress)
                                scaleX = s
                                scaleY = s
                                translationY = (1f - e) * with(density) { 20.dp.toPx() }
                            },
                        ) {
                            Numerals(
                                text = if (isTimer) "00:00" else "%02d:%02d".format(displayHour, localTime.minute),
                                capHeight = numeralCapDp,
                                color = MaterialTheme.colorScheme.primary,
                                width = if (isTimer) ClockFace.TIMER_WIDTH else ClockFace.CONDENSED,
                                weight = if (isTimer) ClockFace.TIMER_WEIGHT else ClockFace.WEIGHT_ON,
                                tracking = if (isTimer) 0f else ClockFace.CONDENSED_TRACKING,
                                slashedZero = isTimer,
                            )
                            if (!isTimer && meridiem != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = meridiem,
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val icon = when (resolved) {
                            RingOutcome.Dismissed -> Icons.Rounded.Check
                            is RingOutcome.Snoozed -> Icons.Rounded.Snooze
                            RingOutcome.PlusOne -> Icons.Rounded.Check
                        }
                        val headline = when (resolved) {
                            RingOutcome.Dismissed -> if (isTimer) "Timer stopped" else "Alarm dismissed"
                            is RingOutcome.Snoozed -> "Snoozed"
                            RingOutcome.PlusOne -> "+1 min added"
                        }
                        val subline = when (resolved) {
                            is RingOutcome.Snoozed -> "Rings again at ${resolved.untilLabel}"
                            else -> null
                        }
                        val tint = when (resolved) {
                            RingOutcome.Dismissed -> MaterialTheme.colorScheme.onTertiaryContainer
                            is RingOutcome.Snoozed, RingOutcome.PlusOne -> MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(52.dp),
                            )
                            Text(
                                text = headline,
                                style = MaterialTheme.typography.headlineSmallEmphasized,
                                color = tint,
                            )
                            if (subline != null) {
                                Text(
                                    text = subline,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = tint.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }
            }
        }

        @Composable
        fun ActionControls(modifier: Modifier = Modifier) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val e = enterControls.value
                        alpha = e * controlsAlpha
                        translationY = ((1f - e) * 28f + controlsShiftDp) * density.density
                    },
            ) {
                SlideActionPill(
                    text = if (isTimer) "Slide to stop" else "Slide to dismiss",
                    accessibilityLabel = if (isTimer) "Stop timer" else "Dismiss alarm",
                    icon = if (isTimer) Icons.Rounded.TimerOff else Icons.Rounded.AlarmOff,
                    onProgressChange = { dragProgress = it },
                    onCommit = { commitDismiss() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                SnoozeMorphPill(
                    title = if (isTimer) "+1 min" else "Snooze $snoozeMinutes min",
                    subtitle = if (isTimer) null else "Until $snoozeUntilLabel",
                    icon = if (isTimer) null else Icons.Rounded.Snooze,
                    enabled = outcome == null,
                    onClick = { commitSecondary() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (isLandscape) {
            val haloSize = minOf(maxHeight - 88.dp, 224.dp).coerceAtLeast(156.dp)
            Column(Modifier.fillMaxSize()) {
                if (isPreview) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Interactive preview",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                haptics.play(Haptic.Tap)
                                onFinished()
                            },
                            shapes = IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(14.dp),
                            ),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close preview")
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Row(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(0.46f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        HaloAndTime(
                            haloSizeDp = haloSize,
                            numeralCapDp = if (isTimer) 76.dp else 94.dp,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(0.54f).fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label.ifBlank { if (isTimer) "Timer" else "Alarm" },
                            style = MaterialTheme.typography.headlineSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.graphicsLayer {
                                val e = enterHalo.value
                                alpha = e * (1f - dragProgress * 0.35f) * controlsAlpha
                            },
                        )
                        if (isTimer) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Time's up",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.alpha(controlsAlpha),
                            )
                        }
                        Spacer(Modifier.height(18.dp))
                        ActionControls()
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (isPreview) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Interactive preview",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                haptics.play(Haptic.Tap)
                                onFinished()
                            },
                            shapes = IconButtonDefaults.shapes(
                                shape = CircleShape,
                                pressedShape = RoundedCornerShape(14.dp),
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close preview")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                } else {
                    Spacer(Modifier.height(16.dp))
                }

                Text(
                    text = label.ifBlank { if (isTimer) "Timer" else "Alarm" },
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer {
                        val e = enterHalo.value
                        alpha = e * (1f - dragProgress * 0.35f) * controlsAlpha
                        translationY = (1f - e) * with(density) { 14.dp.toPx() }
                    },
                )
                if (isTimer) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Time's up",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.alpha(controlsAlpha),
                    )
                }

                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    HaloAndTime(
                        haloSizeDp = 296.dp,
                        numeralCapDp = if (isTimer) 104.dp else 132.dp,
                    )
                }

                ActionControls()
            }
        }
    }
}

/**
 * Tactile Material 3 Expressive Snooze pill that shape-morphs from pill to squircle on hold and
 * clearly previews the exact next ring time beneath the snooze duration.
 */
@Composable
private fun SnoozeMorphPill(
    title: String,
    subtitle: String?,
    icon: ImageVector?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val press = remember { MutableInteractionSource() }
    val isPressed by press.collectIsPressedAsState()
    // True stadium pill (39.dp on 78.dp height) that springs into an expressive squircle on press.
    // Avoids MaterialShapes.Pill polygon stretching on wide rectangular buttons.
    val cornerRadius by animateDpAsState(
        targetValue = if (isPressed) 20.dp else 39.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "snoozeCornerMorph",
    )
    val shape = RoundedCornerShape(cornerRadius)
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = press,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = shape,
        modifier = modifier
            .height(78.dp)
            .pressScale(press, pressed = 0.96f),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun formatClockTime(time: LocalTime, use24h: Boolean): String = if (use24h) {
    "%02d:%02d".format(time.hour, time.minute)
} else {
    val h12 = (time.hour % 12).takeIf { it != 0 } ?: 12
    val suffix = if (time.hour < 12) "AM" else "PM"
    "%d:%02d %s".format(h12, time.minute, suffix)
}

/**
 * Tactile slide-to-dismiss pill:
 * - A traveling triple-chevron shimmer and gentle idle knob breath show the slide direction cleanly.
 * - Tapping the track or knob hops the knob forward 28 dp with a crisp tick and springs it back,
 *   teaching "slide me" purely through physics if a sleepy user pokes instead of dragging.
 * - Dragging grows a smooth fill wake behind the knob, couples live [onProgressChange] to the clock
 *   above, morphs the knob into a cookie at the commit threshold, and springs back cleanly if let go.
 */
@Composable
private fun SlideActionPill(
    text: String,
    accessibilityLabel: String,
    icon: ImageVector,
    onProgressChange: (Float) -> Unit,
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

        LaunchedEffect(progress) {
            onProgressChange(progress)
        }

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
                    spring(
                        dampingRatio = 0.7f,
                        stiffness = Spring.StiffnessHigh,
                    ),
                )
                offsetX.animateTo(0f, springSpec)
            }
        }

        // Smooth tonal wake expanding behind the knob as you slide rightward.
        if (progress > 0.01f) {
            val wakeWidth = knobSize + knobInset * 2 + with(density) { offsetX.value.toDp() }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(wakeWidth.coerceAtMost(maxWidth))
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f)),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(nudgePx) {
                    detectTapGestures { tapNudge() }
                },
        )

        // Centered cleanly in the free track between the resting knob and trailing chevrons.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = knobInset + knobSize + 8.dp, end = 64.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleLargeEmphasized.copy(fontSize = 19.sp),
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha((1f - progress * 1.4f).coerceIn(0f, 1f)),
            )
        }

        // Traveling triple-chevron shimmer showing rightward drag affordance.
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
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
                            if (offsetX.value > 4f) haptics.play(Haptic.Segment)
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
