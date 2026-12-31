package app.materialclock.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import app.materialclock.core.ClockTimer
import app.materialclock.core.TimerHistory
import app.materialclock.core.TimerState
import app.materialclock.core.TimerSuggestion
import app.materialclock.ui.theme.ClockFace
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.onLongPress
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import java.time.Duration

/**
 * The timers tab, supporting both a serene single-timer hero and multiple concurrent timers.
 *
 * - **0 timers (or adding another)**: rolling readout, adaptive learned quick-fill chips (only once
 *   a duration has been used ≥ 3 times recently), 10-digit keypad, and the logarithmic 3D [Winder]
 *   drum with momentum haptics.
 * - **1 timer (or one focused from the list)**: the 300 dp `CircularWavyProgressIndicator` hero
 *   with an inline renameable label pill.
 * - **2+ timers**: a spring-animated list of expressive timer cards, each with its own live wavy
 *   ring, morphing play/pause toggle, `+10s`, and tap-to-focus.
 */
private val WIND_STOPS: List<Int> =
    listOf(0, 5, 10, 15, 20, 30, 45) +
        (60..300 step 30) +
        (360..600 step 60) +
        (720..1200 step 120) + (1500..3600 step 300) +
        (4500..7200 step 900) + (9000..10800 step 1800)

/** The long graduations: the round numbers people actually set. */
private val WIND_MAJORS = setOf(15, 30, 60, 120, 300, 600, 900, 1800, 2700, 3600, 5400, 7200, 10800)
private const val RING_SIZE_DP = 290

private enum class TimerViewMode { SET, HERO, LIST }

@Composable
fun TimersScreen(
    timers: List<ClockTimer>,
    adding: Boolean,
    draft: Duration,
    suggestions: List<TimerSuggestion> = emptyList(),
    showSwipeHint: Boolean = false,
    nowElapsedMillis: Long,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onWind: (Int) -> Unit,
    onTimerSwiped: () -> Unit = {},
    onForgetSuggestion: (Int) -> Unit = {},
    onStart: () -> Unit,
    onCancelAdd: () -> Unit,
    onPauseResume: (Long) -> Unit,
    onAddTen: (Long) -> Unit,
    onRename: (Long, String) -> Unit,
    onCancel: (Long) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    var focusedId by remember { mutableStateOf<Long?>(null) }
    var renaming by remember { mutableStateOf<ClockTimer?>(null) }

    // Clear focus if the focused timer expired or was cancelled.
    if (focusedId != null && timers.none { it.id == focusedId }) {
        focusedId = null
    }

    val mode = when {
        timers.isEmpty() || adding -> TimerViewMode.SET
        timers.size == 1 || focusedId != null -> TimerViewMode.HERO
        else -> TimerViewMode.LIST
    }

    AnimatedContent(
        targetState = mode,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "timer-mode",
        modifier = modifier.fillMaxSize().padding(contentPadding),
    ) { state ->
        when (state) {
            TimerViewMode.SET -> SetTimer(
                draft = draft,
                suggestions = suggestions,
                showSwipeHint = showSwipeHint,
                canCancel = timers.isNotEmpty(),
                onCancelAdd = onCancelAdd,
                onDigit = onDigit,
                onBackspace = onBackspace,
                onClear = onClear,
                onWind = onWind,
                onTimerSwiped = onTimerSwiped,
                onForgetSuggestion = onForgetSuggestion,
                onStart = onStart,
            )

            TimerViewMode.HERO -> {
                val hero = timers.firstOrNull { it.id == focusedId } ?: timers.firstOrNull()
                if (hero != null) {
                    RunningTimerHero(
                        timer = hero,
                        totalTimers = timers.size,
                        nowElapsedMillis = nowElapsedMillis,
                        onBackToList = if (timers.size > 1) ({ focusedId = null }) else null,
                        onRenameClick = { renaming = hero },
                        onPauseResume = { onPauseResume(hero.id) },
                        onAddTen = { onAddTen(hero.id) },
                        onCancel = { onCancel(hero.id) },
                    )
                }
            }

            TimerViewMode.LIST -> MultiTimerList(
                timers = timers,
                nowElapsedMillis = nowElapsedMillis,
                onFocus = { focusedId = it.id },
                onRenameClick = { renaming = it },
                onPauseResume = onPauseResume,
                onAddTen = onAddTen,
                onCancel = onCancel,
            )
        }
    }

    renaming?.let { target ->
        RenameTimerDialog(
            initial = target.label,
            onDismiss = { renaming = null },
            onSave = { newLabel ->
                onRename(target.id, newLabel)
                renaming = null
            },
        )
    }
}

/* ── Setting ───────────────────────────────────────────────────────────────────────────────── */

@Composable
private fun SetTimer(
    draft: Duration,
    suggestions: List<TimerSuggestion>,
    showSwipeHint: Boolean,
    canCancel: Boolean,
    onCancelAdd: () -> Unit,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onWind: (Int) -> Unit,
    onTimerSwiped: () -> Unit,
    onForgetSuggestion: (Int) -> Unit,
    onStart: () -> Unit,
) {
    val total = draft.seconds
    val hh = "%02d".format(total / 3600)
    val mm = "%02d".format((total % 3600) / 60)
    val ss = "%02d".format(total % 60)
    val armed = total > 0

    // A tiny celebratory pop the moment a zero draft becomes runnable.
    val armPop = remember { Animatable(1f) }
    var wasArmed by remember { mutableStateOf(armed) }
    LaunchedEffect(armed) {
        if (armed && !wasArmed) {
            armPop.animateTo(1.03f, spring(stiffness = Spring.StiffnessHigh))
            armPop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
        }
        wasArmed = armed
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp
        val startContainer = if (armed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
        val startContent = if (armed) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

        if (isLandscape) {
            val keyHeight = ((maxHeight - 24.dp) / 4f).coerceIn(38.dp, 52.dp)
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(0.48f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    if (canCancel) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            Surface(
                                onClick = onCancelAdd,
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp))
                                    Text("Timers", style = MaterialTheme.typography.labelLargeEmphasized)
                                }
                            }
                        }
                    }
                    DraftReadout(
                        hh = hh,
                        mm = mm,
                        ss = ss,
                        totalSeconds = total,
                        showSwipeHint = showSwipeHint,
                        onWind = onWind,
                        onUserDrag = onTimerSwiped,
                        cap = 42.dp,
                    )
                    AnimatedVisibility(
                        visible = suggestions.isNotEmpty(),
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        LearnedTimerRow(
                            suggestions = suggestions,
                            selectedSeconds = total.toInt(),
                            onSelect = onWind,
                            onForget = onForgetSuggestion,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Winder(
                        value = WIND_STOPS.indexOfLast { it <= total }.coerceAtLeast(0),
                        range = WIND_STOPS.indices,
                        onValueChange = { onWind(WIND_STOPS[it]) },
                        isMajor = { WIND_STOPS.getOrNull(it) in WIND_MAJORS },
                        showSwipeHint = showSwipeHint,
                        onUserDrag = onTimerSwiped,
                    )
                    Spacer(Modifier.height(8.dp))
                    WidePill(
                        text = "Start",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = onStart,
                        height = 54.dp,
                        container = startContainer,
                        content = startContent,
                        modifier = Modifier.graphicsLayer { scaleX = armPop.value; scaleY = armPop.value },
                    )
                }

                Box(
                    modifier = Modifier.weight(0.52f).fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Keypad(
                        onDigit = onDigit,
                        onBackspace = onBackspace,
                        onClear = onClear,
                        keyHeight = keyHeight,
                        rowGap = 6.dp,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (canCancel) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Surface(
                            onClick = onCancelAdd,
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(18.dp))
                                Text("Timers", style = MaterialTheme.typography.labelLargeEmphasized)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                DraftReadout(
                    hh = hh,
                    mm = mm,
                    ss = ss,
                    totalSeconds = total,
                    showSwipeHint = showSwipeHint,
                    onWind = onWind,
                    onUserDrag = onTimerSwiped,
                )
                AnimatedVisibility(
                    visible = suggestions.isNotEmpty(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    LearnedTimerRow(
                        suggestions = suggestions,
                        selectedSeconds = total.toInt(),
                        onSelect = onWind,
                        onForget = onForgetSuggestion,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                    )
                }
                if (suggestions.isEmpty()) {
                    Spacer(Modifier.height((if (canCancel) 12.dp else 22.dp) - READOUT_OVERSHOOT))
                }
                Keypad(onDigit = onDigit, onBackspace = onBackspace, onClear = onClear)
                Spacer(Modifier.height(10.dp))
                Winder(
                    value = WIND_STOPS.indexOfLast { it <= total }.coerceAtLeast(0),
                    range = WIND_STOPS.indices,
                    onValueChange = { onWind(WIND_STOPS[it]) },
                    isMajor = { WIND_STOPS.getOrNull(it) in WIND_MAJORS },
                    showSwipeHint = showSwipeHint,
                    onUserDrag = onTimerSwiped,
                )
                Spacer(Modifier.height(10.dp))
                WidePill(
                    text = "Start",
                    icon = Icons.Rounded.PlayArrow,
                    onClick = onStart,
                    height = 76.dp,
                    container = startContainer,
                    content = startContent,
                    modifier = Modifier.graphicsLayer { scaleX = armPop.value; scaleY = armPop.value },
                )
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LearnedTimerRow(
    suggestions: List<TimerSuggestion>,
    selectedSeconds: Int,
    onSelect: (Int) -> Unit,
    onForget: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(suggestions, key = { it.durationSeconds }) { suggestion ->
            val selected = selectedSeconds == suggestion.durationSeconds
            val press = remember { MutableInteractionSource() }
            val fill by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "chipFill",
            )
            val ink by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                MaterialTheme.motionScheme.fastEffectsSpec(),
                label = "chipInk",
            )
            Surface(
                color = fill,
                contentColor = ink,
                shape = CircleShape,
                modifier = Modifier
                    .pressScale(press)
                    .clip(CircleShape)
                    .combinedClickable(
                        interactionSource = press,
                        indication = LocalIndication.current,
                        hapticFeedbackEnabled = false,
                        onClick = {
                            haptics.play(Haptic.Tap)
                            onSelect(suggestion.durationSeconds)
                        },
                        onLongClick = {
                            haptics.play(Haptic.Delete)
                            onForget(suggestion.durationSeconds)
                        },
                    ),
            ) {
                Text(
                    text = TimerHistory.formatChip(suggestion.durationSeconds),
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

private val READOUT_OVERSHOOT = 14.dp
private const val MAX_TIMER_SECONDS = 99 * 3600 + 59 * 60 + 59

/**
 * Mechanical-odometer timer draft (`00:25:00`):
 * - Every one of the six digit slots animates independently, so unchanged digits and both colons
 *   stay rock-solid still.
 * - Dragging vertically over `HH`, `MM`, or `SS` directly rolls hours, minutes, or seconds up/down
 *   with tight mechanical ticks. Hairline vertical micro-chevrons and a one-time kinetic roll on
 *   `MM` show the affordance with zero text.
 */
@Composable
private fun DraftReadout(
    hh: String,
    mm: String,
    ss: String,
    totalSeconds: Long,
    showSwipeHint: Boolean,
    onWind: (Int) -> Unit,
    onUserDrag: () -> Unit,
    cap: Dp = 56.dp,
) {
    val six = "$hh$mm$ss"
    val firstReal = six.indexOfFirst { it in '1'..'9' }.let { if (it < 0) six.lastIndex else it }
    val prevTotal = remember { mutableStateOf(totalSeconds) }
    val increasing = totalSeconds >= prevTotal.value
    LaunchedEffect(totalSeconds) { prevTotal.value = totalSeconds }

    val haptics = rememberHaptics()
    val density = LocalDensity.current
    val currentTotal by androidx.compose.runtime.rememberUpdatedState(totalSeconds)
    val onWindState by androidx.compose.runtime.rememberUpdatedState(onWind)
    val onUserDragState by androidx.compose.runtime.rememberUpdatedState(onUserDrag)

    val litColor = MaterialTheme.colorScheme.onSurface
    val dimColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f)
    val chevBaseColor = MaterialTheme.colorScheme.onSurfaceVariant

    // One-time subtle kinetic nudge on the minutes pair when the user hasn't dragged yet.
    val mmNudgeY = remember { Animatable(0f) }
    var hintedThisSession by remember { mutableStateOf(false) }
    LaunchedEffect(showSwipeHint) {
        if (showSwipeHint && !hintedThisSession && currentTotal == 0L) {
            hintedThisSession = true
            kotlinx.coroutines.delay(450L)
            if (currentTotal == 0L) {
                val upPx = with(density) { -7.dp.toPx() }
                val downPx = with(density) { 4.dp.toPx() }
                mmNudgeY.animateTo(upPx, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
                mmNudgeY.animateTo(downPx, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
                mmNudgeY.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
            }
        }
    }

    @Composable
    fun DigitPair(startIdx: Int, stepSeconds: Int, stepDp: Float, nudgeOffsetPx: Float = 0f) {
        var draggingPair by remember { mutableStateOf(false) }
        val chevAlpha by androidx.compose.animation.core.animateFloatAsState(
            if (draggingPair) 0.68f else 0.22f,
            MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "pairChev$startIdx",
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .drawWithContent {
                    drawContent()
                    val cx = size.width / 2f
                    val hw = 4.5.dp.toPx()
                    val hhPx = 2.6.dp.toPx()
                    val stroke = 1.4.dp.toPx()
                    val topY = 5.dp.toPx()
                    val botY = size.height - 5.dp.toPx()
                    val c = chevBaseColor.copy(alpha = chevAlpha)
                    drawLine(c, Offset(cx - hw, topY + hhPx), Offset(cx, topY), stroke, StrokeCap.Round)
                    drawLine(c, Offset(cx, topY), Offset(cx + hw, topY + hhPx), stroke, StrokeCap.Round)
                    drawLine(c, Offset(cx - hw, botY - hhPx), Offset(cx, botY), stroke, StrokeCap.Round)
                    drawLine(c, Offset(cx, botY), Offset(cx + hw, botY - hhPx), stroke, StrokeCap.Round)
                }
                .pointerInput(stepSeconds) {
                    val stepPx = stepDp.dp.toPx()
                    var accum = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            accum = 0f
                            draggingPair = true
                            onUserDragState()
                        },
                        onDragEnd = {
                            accum = 0f
                            draggingPair = false
                        },
                        onDragCancel = {
                            accum = 0f
                            draggingPair = false
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        accum -= dragAmount
                        while (accum >= stepPx) {
                            accum -= stepPx
                            val next = (currentTotal.toInt() + stepSeconds).coerceIn(0, MAX_TIMER_SECONDS)
                            if (next != currentTotal.toInt()) {
                                haptics.play(if (next % (stepSeconds * 5) == 0) Haptic.Tap else Haptic.Segment)
                                onWindState(next)
                            }
                        }
                        while (accum <= -stepPx) {
                            accum += stepPx
                            val next = (currentTotal.toInt() - stepSeconds).coerceIn(0, MAX_TIMER_SECONDS)
                            if (next != currentTotal.toInt()) {
                                haptics.play(if (next % (stepSeconds * 5) == 0) Haptic.Tap else Haptic.Segment)
                                onWindState(next)
                            }
                        }
                    }
                },
        ) {
            for (offset in 0..1) {
                val idx = startIdx + offset
                val ch = six[idx]
                val digitColor by animateColorAsState(
                    if (idx >= firstReal) litColor else dimColor,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "digitColor$idx",
                )
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val dir = if (increasing) 1 else -1
                        (slideInVertically(spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)) { dir * it / 2 } + fadeIn(
                            androidx.compose.animation.core.tween(90),
                        ))
                            .togetherWith(
                                slideOutVertically(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)) { -dir * it / 2 } + fadeOut(
                                    androidx.compose.animation.core.tween(70),
                                ),
                            )
                            .using(SizeTransform(clip = false))
                    },
                    label = "digitSlot$idx",
                ) { digit ->
                    Box(
                        Modifier
                            .padding(vertical = READOUT_OVERSHOOT)
                            .graphicsLayer { translationY = nudgeOffsetPx },
                    ) {
                        Numerals(
                            text = digit.toString(),
                            capHeight = cap,
                            color = digitColor,
                            width = ClockFace.TIMER_WIDTH,
                            weight = ClockFace.TIMER_WEIGHT,
                            slashedZero = true,
                        )
                    }
                }
            }
        }
    }

    @Composable
    fun ColonSlot(afterIdx: Int) {
        val sepColor by animateColorAsState(
            if (afterIdx > firstReal) litColor else dimColor,
            MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "sepColor$afterIdx",
        )
        Box(Modifier.padding(vertical = READOUT_OVERSHOOT)) {
            Numerals(
                text = ":",
                capHeight = cap,
                color = sepColor,
                width = ClockFace.TIMER_WIDTH,
                weight = ClockFace.TIMER_WEIGHT,
                slashedZero = true,
            )
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = "$hh hours, $mm minutes, $ss seconds"
        },
    ) {
        DigitPair(startIdx = 0, stepSeconds = 3600, stepDp = 24f)
        ColonSlot(afterIdx = 2)
        DigitPair(startIdx = 2, stepSeconds = 60, stepDp = 16f, nudgeOffsetPx = mmNudgeY.value)
        ColonSlot(afterIdx = 4)
        DigitPair(startIdx = 4, stepSeconds = 1, stepDp = 14f)
    }
}

/** Ten digits and a backspace on a 3 × 4 grid. */
@Composable
private fun Keypad(
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    keyHeight: Dp = 58.dp,
    rowGap: Dp = 8.dp,
) {
    val rows = listOf("123", "456", "789")
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(rowGap),
    ) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(rowGap)) {
                row.forEach { c -> DigitKey(c, onDigit, Modifier.weight(1f), keyHeight = keyHeight) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(rowGap)) {
            Spacer(Modifier.weight(1f))
            DigitKey('0', onDigit, Modifier.weight(1f), keyHeight = keyHeight)
            KeyBox(
                modifier = Modifier.weight(1f).onLongPress(onClear),
                onClick = onBackspace,
                container = Color.Transparent,
                keyHeight = keyHeight,
                label = "Delete",
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(if (keyHeight < 48.dp) 22.dp else 26.dp),
                )
            }
        }
    }
}

@Composable
private fun DigitKey(
    digit: Char,
    onDigit: (Char) -> Unit,
    modifier: Modifier = Modifier,
    keyHeight: Dp = 58.dp,
) {
    KeyBox(modifier = modifier, onClick = { onDigit(digit) }, keyHeight = keyHeight, label = digit.toString()) {
        Text(
            digit.toString(),
            style = (if (keyHeight < 48.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).copy(
                fontFamily = ClockFace.family(opticalSize = 28f, width = 100f, weight = 500),
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun KeyBox(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    keyHeight: Dp = 58.dp,
    label: String,
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val held by press.collectIsPressedAsState()
    val corner by animateIntAsState(
        if (held) 26 else 50,
        if (held) spring(stiffness = Spring.StiffnessHigh) else spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
        label = "keyCorner",
    )
    Surface(
        onClick = onClick,
        color = container,
        shape = RoundedCornerShape(percent = corner),
        interactionSource = press,
        modifier = modifier
            .height(keyHeight)
            .pressScale(press, pressed = 0.94f)
            .clearAndSetSemantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/* ── Hero running timer ────────────────────────────────────────────────────────────────────── */

@Composable
private fun RunningTimerHero(
    timer: ClockTimer,
    totalTimers: Int,
    nowElapsedMillis: Long,
    onBackToList: (() -> Unit)?,
    onRenameClick: () -> Unit,
    onPauseResume: () -> Unit,
    onAddTen: () -> Unit,
    onCancel: () -> Unit,
) {
    val haptics = rememberHaptics()
    val remaining = timer.remaining(nowElapsedMillis)
    val text = formatTimerText(remaining)
    val running = timer.state == TimerState.RUNNING

    val ringColor by animateColorAsState(
        if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "ringColor",
    )

    // the ring swells for a beat when +10s lands, so the added time is felt as well as read
    val pop = remember(timer.id) { Animatable(1f) }
    var seenTotal by remember(timer.id) { mutableStateOf(timer.total) }
    LaunchedEffect(timer.total) {
        if (timer.total > seenTotal) {
            pop.animateTo(1.06f, spring(stiffness = Spring.StiffnessHigh))
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow))
        }
        seenTotal = timer.total
    }

    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp
        val ringSize = if (isLandscape) {
            minOf(maxHeight - 8.dp, 224.dp).coerceAtLeast(150.dp)
        } else {
            RING_SIZE_DP.dp
        }
        val strokeDp = if (isLandscape) 14.dp else 18.dp
        val maxTextWidth = ringSize * 0.62f
        val capHeight = with(density) {
            val ref = if (isLandscape) 48.dp else 60.dp
            val refStyle = ClockFace.numerals(
                capHeight = ref,
                width = ClockFace.TIMER_WIDTH,
                weight = ClockFace.TIMER_WEIGHT,
                slashedZero = true,
            )
            val measured = measurer.measure(text, refStyle).size.width.toDp()
            if (measured <= maxTextWidth) ref else ref * (maxTextWidth / measured)
        }

        @Composable
        fun HeaderChips() {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (onBackToList != null) Arrangement.SpaceBetween else Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBackToList != null) {
                    Surface(
                        onClick = { haptics.play(Haptic.Tap); onBackToList() },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(18.dp))
                            Text("All ($totalTimers)", style = MaterialTheme.typography.labelLargeEmphasized)
                        }
                    }
                }
                Surface(
                    onClick = { haptics.play(Haptic.Tap); onRenameClick() },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            timer.label.ifBlank { "Timer" },
                            style = MaterialTheme.typography.labelLargeEmphasized,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "Rename timer",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        @Composable
        fun ProgressRing() {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
                CircularWavyProgressIndicator(
                    progress = { timer.fractionLeft(nowElapsedMillis) },
                    modifier = Modifier.size(ringSize),
                    color = ringColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    stroke = Stroke(width = with(density) { strokeDp.toPx() }, cap = StrokeCap.Round),
                    trackStroke = Stroke(width = with(density) { strokeDp.toPx() }, cap = StrokeCap.Round),
                    gapSize = 10.dp,
                    wavelength = if (isLandscape) 60.dp else 76.dp,
                    amplitude = { if (running) 1f else 0f },
                    waveSpeed = if (running) 28.dp else 0.dp,
                )
                Numerals(
                    text = text,
                    capHeight = capHeight,
                    color = MaterialTheme.colorScheme.onSurface,
                    width = ClockFace.TIMER_WIDTH,
                    weight = ClockFace.TIMER_WEIGHT,
                    slashedZero = true,
                )
            }
        }

        @Composable
        fun ActionPills(pillHeight: Dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    WidePill(
                        text = if (running) "Pause" else "Resume",
                        icon = if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        onClick = onPauseResume,
                        height = pillHeight,
                    )
                }
                Box(Modifier.weight(1f)) {
                    WidePill(
                        text = "+10s",
                        icon = Icons.Rounded.Add,
                        onClick = onAddTen,
                        height = pillHeight,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            WidePill(
                text = "Cancel",
                icon = Icons.Rounded.Close,
                onClick = onCancel,
                outlined = true,
                content = MaterialTheme.colorScheme.onSurfaceVariant,
                height = pillHeight,
            )
        }

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(0.46f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    ProgressRing()
                }
                Column(
                    modifier = Modifier.weight(0.54f).fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HeaderChips()
                    Spacer(Modifier.height(14.dp))
                    ActionPills(pillHeight = 58.dp)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HeaderChips()
                Spacer(Modifier.weight(1f))
                ProgressRing()
                Spacer(Modifier.weight(1f))
                ActionPills(pillHeight = 78.dp)
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

/* ── Multiple timers list ──────────────────────────────────────────────────────────────────── */

@Composable
private fun MultiTimerList(
    timers: List<ClockTimer>,
    nowElapsedMillis: Long,
    onFocus: (ClockTimer) -> Unit,
    onRenameClick: (ClockTimer) -> Unit,
    onPauseResume: (Long) -> Unit,
    onAddTen: (Long) -> Unit,
    onCancel: (Long) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(timers, key = { it.id }) { timer ->
            TimerCard(
                timer = timer,
                nowElapsedMillis = nowElapsedMillis,
                onFocus = { onFocus(timer) },
                onRenameClick = { onRenameClick(timer) },
                onPauseResume = { onPauseResume(timer.id) },
                onAddTen = { onAddTen(timer.id) },
                onCancel = { onCancel(timer.id) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun TimerCard(
    timer: ClockTimer,
    nowElapsedMillis: Long,
    onFocus: () -> Unit,
    onRenameClick: () -> Unit,
    onPauseResume: () -> Unit,
    onAddTen: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val running = timer.state == TimerState.RUNNING
    val remaining = timer.remaining(nowElapsedMillis)
    val press = remember { MutableInteractionSource() }

    val container by animateColorAsState(
        if (running) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "timerCardFill",
    )
    val ringColor by animateColorAsState(
        if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "timerCardRing",
    )

    val pop = remember(timer.id) { Animatable(1f) }
    var seenTotal by remember(timer.id) { mutableStateOf(timer.total) }
    LaunchedEffect(timer.total) {
        if (timer.total > seenTotal) {
            pop.animateTo(1.03f, spring(stiffness = Spring.StiffnessHigh))
            pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
        }
        seenTotal = timer.total
    }

    Surface(
        onClick = { haptics.play(Haptic.Tap); onFocus() },
        color = container,
        shape = RoundedCornerShape(28.dp),
        interactionSource = press,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
            .pressScale(press),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularWavyProgressIndicator(
                    progress = { timer.fractionLeft(nowElapsedMillis) },
                    modifier = Modifier.size(64.dp),
                    color = ringColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    stroke = Stroke(width = with(LocalDensity.current) { 7.dp.toPx() }, cap = StrokeCap.Round),
                    trackStroke = Stroke(width = with(LocalDensity.current) { 7.dp.toPx() }, cap = StrokeCap.Round),
                    gapSize = 5.dp,
                    wavelength = 24.dp,
                    amplitude = { if (running) 0.9f else 0f },
                    waveSpeed = if (running) 16.dp else 0.dp,
                )

                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { haptics.play(Haptic.Tap); onRenameClick() }
                            .padding(vertical = 2.dp),
                    ) {
                        Text(
                            text = timer.label.ifBlank { "Timer" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = "Rename",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Numerals(
                        text = formatTimerText(remaining),
                        capHeight = 34.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                        width = ClockFace.TIMER_WIDTH,
                        weight = ClockFace.TIMER_WEIGHT,
                        slashedZero = true,
                    )
                }

                IconButton(onClick = onCancel) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Cancel timer",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledIconToggleButton(
                    checked = running,
                    onCheckedChange = { onPauseResume() },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    modifier = Modifier.size(width = 76.dp, height = 48.dp),
                ) {
                    Icon(
                        if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (running) "Pause" else "Resume",
                    )
                }
                FilledTonalButton(
                    onClick = onAddTen,
                    modifier = Modifier.weight(1f).height(48.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("10 s", style = MaterialTheme.typography.labelLargeEmphasized)
                }
            }
        }
    }
}

@Composable
private fun RenameTimerDialog(
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(if (initial == "Timer") "" else initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Timer name") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Timer") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Save") } },
    )
}

private fun formatTimerText(remaining: Duration): String {
    val secs = remaining.seconds.coerceAtLeast(0L)
    return if (secs >= 3600) {
        "%d:%02d:%02d".format(secs / 3600, (secs % 3600) / 60, secs % 60)
    } else {
        "%02d:%02d".format((secs % 3600) / 60, secs % 60)
    }
}
