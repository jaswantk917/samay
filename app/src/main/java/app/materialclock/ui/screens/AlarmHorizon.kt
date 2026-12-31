package app.materialclock.ui.screens

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialclock.core.Alarm
import app.materialclock.core.HorizonSuggestion
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.holdsTabSwipes
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** One alarm occurrence plotted along the next 24-hour horizon. */
data class HorizonPin(
    val alarm: Alarm,
    val fireAt: ZonedDateTime,
    val minutesFromNow: Int,
    val skipped: Boolean,
)

/** Computed screen placement for one active alarm's time tag on the horizon. */
data class PlacedCallout(
    val pin: HorizonPin,
    val label: String,
    val left: Float,
    val right: Float,
    val above: Boolean,
)

/**
 * Collects every armed alarm (and any skipped occurrence) falling inside the next 24 hours,
 * ordered chronologically from [now].
 */
fun collectHorizonPins(alarms: List<Alarm>, now: ZonedDateTime): List<HorizonPin> {
    val pins = mutableListOf<HorizonPin>()
    alarms.forEach { alarm ->
        if (!alarm.enabled) return@forEach
        alarm.nextFire(now)?.let { at ->
            val mins = Duration.between(now, at).toMinutes().toInt()
            if (mins in 1..HORIZON_MINUTES) {
                pins += HorizonPin(alarm, at, mins, skipped = false)
            }
        }
        alarm.skipping(now)?.let { skippedAt ->
            val mins = Duration.between(now, skippedAt).toMinutes().toInt()
            if (mins in 1..HORIZON_MINUTES) {
                pins += HorizonPin(alarm, skippedAt, mins, skipped = true)
            }
        }
    }
    return pins.sortedBy { it.minutesFromNow }
}

/**
 * Normalized solar altitude in `[-1, +1]` for an hour of day in `[0, 24)`:
 * `-1` at midnight (calm night trough), `0` at 6 AM / 6 PM (dawn & dusk), `+1` at noon.
 */
fun solarHeight(hourOfDay: Float): Float =
    -cos(hourOfDay * 2f * PI.toFloat() / 24f)

/** Compact human runway: `"7h 42m"`, `"8h 00m"`, `"45m"`. */
fun formatRunway(minutes: Int): String {
    val clamped = minutes.coerceAtLeast(0)
    val h = clamped / 60
    val m = clamped % 60
    return when {
        h > 0 -> "${h}h %02dm".format(m)
        m > 0 -> "${m}m"
        else -> "<1m"
    }
}

/** Compact clock label for horizon callout pills: `"6:40a"` / `"7:15p"` (12h) or `"06:40"` (24h). */
fun formatHorizonTag(time: LocalTime, use24h: Boolean): String = if (use24h) {
    "%02d:%02d".format(time.hour, time.minute)
} else {
    val h12 = (time.hour % 12).takeIf { it != 0 } ?: 12
    val suffix = if (time.hour < 12) "a" else "p"
    "%d:%02d%s".format(h12, time.minute, suffix)
}

/**
 * Places non-overlapping time tags for active alarm pins along `[minX, maxX]`.
 *
 * Each pin prefers the open side of the solar wave (above night troughs, below daytime crests).
 * If a neighbouring alarm collides on that lane (e.g. `6:40a` and `7:15a`), the second pin flips
 * cleanly to the opposite lane. If both lanes are packed by dense snooze-style alarms, the soonest
 * pins keep their callouts while dense extras stay cleanly plotted as dots (and reveal on tap/scrub).
 */
fun layoutHorizonCallouts(
    items: List<Triple<HorizonPin, Float, Float>>, // (pin, anchorX, pillWidth)
    minX: Float,
    maxX: Float,
    minGap: Float,
    preferAbove: (HorizonPin) -> Boolean,
): List<PlacedCallout> {
    val topOccupied = mutableListOf<Pair<Float, Float>>()
    val bottomOccupied = mutableListOf<Pair<Float, Float>>()
    val placed = mutableListOf<PlacedCallout>()

    fun fits(lanes: List<Pair<Float, Float>>, l: Float, r: Float): Boolean =
        lanes.none { (ol, or) -> l < or + minGap && r > ol - minGap }

    fun clampSpan(centerX: Float, width: Float): Pair<Float, Float> {
        val half = width / 2f
        val l = (centerX - half).coerceIn(minX, (maxX - width).coerceAtLeast(minX))
        return l to (l + width)
    }

    items.forEach { (pin, anchorX, pillW) ->
        val (left, right) = clampSpan(anchorX, pillW)
        val wantsTop = preferAbove(pin)
        val first = if (wantsTop) topOccupied else bottomOccupied
        val second = if (wantsTop) bottomOccupied else topOccupied

        val chosenTop: Boolean? = when {
            fits(first, left, right) -> wantsTop
            fits(second, left, right) -> !wantsTop
            else -> null
        }

        if (chosenTop != null) {
            val bucket = if (chosenTop) topOccupied else bottomOccupied
            bucket += left to right
            placed += PlacedCallout(
                pin = pin,
                label = "",
                left = left,
                right = right,
                above = chosenTop,
            )
        }
    }
    return placed
}

/**
 * A living 24-hour day-night horizon showing your sleep runway and every upcoming alarm across
 * night, dawn, day, and dusk — with crisp non-overlapping ring-time pills right on the curve.
 *
 * - **At rest**: traces a glowing ribbon from **Now** along the solar curve to your next alarm,
 *   labels active alarms with their ring times (`6:40a`, `7:15a`), and draws skipped alarms as
 *   quiet hollow rings.
 * - **Interactive**: tap any alarm pin/pill or drag along the curve to explore wake-up times with
 *   tight haptics, magnetic alarm snapping, synced grid highlight, and a one-tap `+ HH:MM` pill.
 */
@Composable
fun AlarmHorizon(
    alarms: List<Alarm>,
    now: ZonedDateTime,
    suggestion: HorizonSuggestion? = null,
    onEditAlarm: (Alarm) -> Unit,
    onCreateAt: (LocalTime) -> Unit,
    onCreateSuggested: (LocalTime, String) -> Unit = { t, _ -> onCreateAt(t) },
    onSkipAlarm: (Long) -> Unit = {},
    onDismissSuggestion: (String) -> Unit = {},
    onHighlightChange: (Long?) -> Unit = {},
    compactHeight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val use24h = remember(context) { DateFormat.is24HourFormat(context) }

    val nextPair = remember(alarms, now) { alarms.nextAlarm(now) }
    val pins = remember(alarms, now) { collectHorizonPins(alarms, now) }
    val activePins = remember(pins) { pins.filterNot { it.skipped } }
    val soonestPin = activePins.firstOrNull()

    // Non-null when the user is scrubbing or inspecting a point along the next 24h.
    var scrubMinutes by remember { mutableStateOf<Int?>(null) }
    var dragging by remember { mutableStateOf(false) }

    val snappedPin = remember(scrubMinutes, activePins) {
        val m = scrubMinutes ?: return@remember null
        activePins.minByOrNull { abs(it.minutesFromNow - m) }
            ?.takeIf { abs(it.minutesFromNow - m) <= SNAP_TOLERANCE_MINUTES }
    }

    LaunchedEffect(snappedPin?.alarm?.id) {
        onHighlightChange(snappedPin?.alarm?.id)
    }

    val scrubTargetTime = remember(scrubMinutes, snappedPin, now) {
        val m = scrubMinutes ?: return@remember null
        if (snappedPin != null) {
            snappedPin.fireAt
        } else {
            val raw = now.plusMinutes(m.toLong()).withSecond(0).withNano(0)
            val roundedMin = ((raw.minute + 2) / 5) * 5
            if (roundedMin >= 60) raw.plusHours(1).withMinute(0) else raw.withMinute(roundedMin)
        }
    }

    fun formatClock(zdt: ZonedDateTime): String =
        DateFormat.getTimeFormat(context).format(Date(zdt.toInstant().toEpochMilli()))

    fun formatNextPill(zdt: ZonedDateTime): String {
        val mins = Duration.between(now, zdt).toMinutes().toInt()
        val t = formatClock(zdt)
        return if (mins > HORIZON_MINUTES) {
            "${zdt.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())} $t"
        } else {
            t
        }
    }

    val eyebrow: String
    val heroReadout: String
    when {
        scrubMinutes != null && snappedPin != null -> {
            val lbl = snappedPin.alarm.label.ifBlank { "Alarm" }
            eyebrow = "${formatClock(snappedPin.fireAt)} · $lbl"
            heroReadout = formatRunway(snappedPin.minutesFromNow)
        }
        scrubMinutes != null && scrubTargetTime != null -> {
            eyebrow = "Wake at ${formatClock(scrubTargetTime)}"
            val exactMins = Duration.between(now, scrubTargetTime).toMinutes().toInt().coerceAtLeast(1)
            heroReadout = formatRunway(exactMins)
        }
        nextPair != null -> {
            val (alarm, at) = nextPair
            val mins = Duration.between(now, at).toMinutes().toInt()
            eyebrow = if (alarm.label.isNotBlank()) "Next · ${alarm.label}" else "Next alarm in"
            heroReadout = if (mins <= HORIZON_MINUTES) {
                formatRunway(mins)
            } else {
                humanUntil(now, at)
            }
        }
        else -> {
            eyebrow = "Next 24 hours"
            heroReadout = "All quiet"
        }
    }

    val targetFraction = when {
        scrubMinutes != null -> (snappedPin?.minutesFromNow ?: scrubMinutes!!).toFloat() / HORIZON_MINUTES
        soonestPin != null -> soonestPin.minutesFromNow.toFloat() / HORIZON_MINUTES
        else -> 0f
    }.coerceIn(0f, 1f)

    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "horizonSpan",
    )
    val drawnFraction = if (dragging) targetFraction else animatedFraction

    val ribbonColor by animateColorAsState(
        if (scrubMinutes != null && snappedPin == null) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.tertiary
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "horizonRibbonColor",
    )

    val cardFill = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceHighest = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val tertiary = MaterialTheme.colorScheme.tertiary
    val onTertiary = MaterialTheme.colorScheme.onTertiary
    val tertiaryContainer = MaterialTheme.colorScheme.tertiaryContainer
    val onTertiaryContainer = MaterialTheme.colorScheme.onTertiaryContainer
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    val infinite = rememberInfiniteTransition(label = "pinPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_800), RepeatMode.Reverse),
        label = "pinPulseVal",
    )

    Surface(
        color = cardFill,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = false) {
                contentDescription = if (nextPair != null) {
                    "24-hour alarm horizon. Next alarm in $heroReadout at ${formatClock(nextPair.second)}"
                } else {
                    "24-hour alarm horizon. No upcoming alarms"
                }
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = eyebrow,
                        style = MaterialTheme.typography.labelMedium,
                        color = onVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = heroReadout,
                        style = MaterialTheme.typography.headlineMediumEmphasized.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = onSurface,
                        maxLines = 1,
                    )
                }

                Spacer(Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (scrubMinutes != null) {
                        val clearPress = remember { MutableInteractionSource() }
                        Surface(
                            onClick = {
                                haptics.play(Haptic.Tap)
                                scrubMinutes = null
                            },
                            shape = CircleShape,
                            color = surfaceHighest,
                            interactionSource = clearPress,
                            modifier = Modifier.size(38.dp).pressScale(clearPress),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Clear preview",
                                    tint = onVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    when {
                        scrubMinutes != null && snappedPin != null -> {
                            val pillPress = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    haptics.play(Haptic.Tap)
                                    val alarm = snappedPin.alarm
                                    scrubMinutes = null
                                    onEditAlarm(alarm)
                                },
                                shape = CircleShape,
                                color = tertiaryContainer,
                                interactionSource = pillPress,
                                modifier = Modifier.height(38.dp).pressScale(pillPress),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        "Edit",
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = onTertiaryContainer,
                                    )
                                }
                            }
                        }

                        scrubMinutes != null && scrubTargetTime != null -> {
                            val pillPress = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    haptics.play(Haptic.Confirm)
                                    val chosen = scrubTargetTime.toLocalTime()
                                    scrubMinutes = null
                                    onCreateAt(chosen)
                                },
                                shape = CircleShape,
                                color = primary,
                                interactionSource = pillPress,
                                modifier = Modifier.height(38.dp).pressScale(pillPress),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        formatClock(scrubTargetTime),
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = onPrimary,
                                    )
                                }
                            }
                        }

                        nextPair != null -> {
                            val pillPress = remember { MutableInteractionSource() }
                            Surface(
                                onClick = {
                                    haptics.play(Haptic.Tap)
                                    onEditAlarm(nextPair.first)
                                },
                                shape = CircleShape,
                                color = tertiaryContainer,
                                interactionSource = pillPress,
                                modifier = Modifier.height(38.dp).pressScale(pillPress),
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = onTertiaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        formatNextPill(nextPair.second),
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = onTertiaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (compactHeight) 2.dp else 6.dp))

            HorizonCanvas(
                now = now,
                pins = pins,
                activePins = activePins,
                soonestPin = soonestPin,
                snappedPin = snappedPin,
                scrubMinutes = scrubMinutes,
                spanFraction = drawnFraction,
                ribbonColor = ribbonColor,
                use24h = use24h,
                pulse = pulse,
                cardFill = cardFill,
                surfaceHighest = surfaceHighest,
                onSurface = onSurface,
                onVariant = onVariant,
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                secondaryContainer = secondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                outlineVariant = outlineVariant,
                canvasHeight = if (compactHeight) 102.dp else 132.dp,
                onTapPin = { pin ->
                    haptics.play(Haptic.Threshold)
                    dragging = false
                    scrubMinutes = if (scrubMinutes == pin.minutesFromNow) null else pin.minutesFromNow
                },
                onScrub = { newMins, isDrag ->
                    val prev = scrubMinutes
                    val prevSnap = prev?.let { m ->
                        activePins.minByOrNull { abs(it.minutesFromNow - m) }
                            ?.takeIf { abs(it.minutesFromNow - m) <= SNAP_TOLERANCE_MINUTES }
                    }
                    val nextSnap = activePins.minByOrNull { abs(it.minutesFromNow - newMins) }
                        ?.takeIf { abs(it.minutesFromNow - newMins) <= SNAP_TOLERANCE_MINUTES }

                    dragging = isDrag
                    if (newMins != prev) {
                        when {
                            nextSnap != null && nextSnap != prevSnap -> haptics.play(Haptic.Threshold)
                            newMins % 60 == 0 -> haptics.play(Haptic.Tap)
                            else -> haptics.play(Haptic.Segment)
                        }
                        scrubMinutes = newMins
                    }
                },
                onDragFinish = { dragging = false },
            )

            AnimatedVisibility(
                visible = suggestion != null && scrubMinutes == null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                suggestion?.let { item ->
                    HorizonSuggestionBar(
                        suggestion = item,
                        use24h = use24h,
                        onSkip = { id ->
                            haptics.play(Haptic.ToggleOff)
                            onSkipAlarm(id)
                        },
                        onCreateSuggested = { time, title ->
                            haptics.play(Haptic.Tap)
                            onCreateSuggested(time, title)
                        },
                        onDismiss = { key ->
                            haptics.play(Haptic.Tap)
                            onDismissSuggestion(key)
                        },
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HorizonSuggestionBar(
    suggestion: HorizonSuggestion,
    use24h: Boolean,
    onSkip: (Long) -> Unit,
    onCreateSuggested: (LocalTime, String) -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionPress = remember { MutableInteractionSource() }
    val dismissPress = remember { MutableInteractionSource() }

    val (icon, iconTint, headline, actionText, actionFill, actionInk) = when (suggestion) {
        is HorizonSuggestion.SkipAlarm -> SuggestionVisual(
            icon = Icons.Outlined.AlarmOff,
            iconTint = if (suggestion.fromCalendar) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            headline = "${suggestion.reason} · ${formatHorizonTag(suggestion.fireAt.toLocalTime(), use24h)}",
            actionText = "Skip",
            actionFill = MaterialTheme.colorScheme.tertiaryContainer,
            actionInk = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        is HorizonSuggestion.EarlyEvent -> SuggestionVisual(
            icon = Icons.AutoMirrored.Rounded.EventNote,
            iconTint = MaterialTheme.colorScheme.primary,
            headline = "${suggestion.eventTitle} · ${formatHorizonTag(suggestion.eventStart.toLocalTime(), use24h)}",
            actionText = "+ ${formatHorizonTag(suggestion.suggestedWake, use24h)}",
            actionFill = MaterialTheme.colorScheme.primaryContainer,
            actionInk = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Surface(
                onClick = {
                    when (suggestion) {
                        is HorizonSuggestion.SkipAlarm -> onSkip(suggestion.alarm.id)
                        is HorizonSuggestion.EarlyEvent -> onCreateSuggested(suggestion.suggestedWake, suggestion.eventTitle)
                    }
                },
                shape = CircleShape,
                color = actionFill,
                interactionSource = actionPress,
                modifier = Modifier.height(32.dp).pressScale(actionPress),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = actionText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = actionInk,
                        maxLines = 1,
                    )
                }
            }
            Surface(
                onClick = { onDismiss(suggestion.dismissKey) },
                shape = CircleShape,
                color = Color.Transparent,
                interactionSource = dismissPress,
                modifier = Modifier.size(30.dp).pressScale(dismissPress),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

private data class SuggestionVisual(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val iconTint: Color,
    val headline: String,
    val actionText: String,
    val actionFill: Color,
    val actionInk: Color,
)

@Composable
private fun HorizonCanvas(
    now: ZonedDateTime,
    pins: List<HorizonPin>,
    activePins: List<HorizonPin>,
    soonestPin: HorizonPin?,
    snappedPin: HorizonPin?,
    scrubMinutes: Int?,
    spanFraction: Float,
    ribbonColor: Color,
    use24h: Boolean,
    pulse: Float,
    cardFill: Color,
    surfaceHighest: Color,
    onSurface: Color,
    onVariant: Color,
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    secondaryContainer: Color,
    tertiary: Color,
    onTertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    outlineVariant: Color,
    canvasHeight: androidx.compose.ui.unit.Dp = 132.dp,
    onTapPin: (HorizonPin) -> Unit,
    onScrub: (minutes: Int, dragging: Boolean) -> Unit,
    onDragFinish: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(color = onVariant.copy(alpha = 0.72f))
    val tagBaseStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val onTapPinState by rememberUpdatedState(onTapPin)
    val onScrubState by rememberUpdatedState(onScrub)
    val onDragEndState by rememberUpdatedState(onDragFinish)
    val currentActivePins by rememberUpdatedState(activePins)

    val nowHourFloat = remember(now) { now.hour + now.minute / 60f }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(canvasHeight)
            .holdsTabSwipes()
            .pointerInput(nowHourFloat) {
                val padPx = HORIZON_PAD_H.toPx()
                val tapRadiusPx = 26.dp.toPx()
                val labelBand = 22.dp.toPx()
                val topBand = 24.dp.toPx()
                val bottomBand = 22.dp.toPx()

                fun xToMinutes(x: Float): Int {
                    val span = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val f = ((x - padPx) / span).coerceIn(0f, 1f)
                    val raw = (f * HORIZON_MINUTES).roundToInt()
                    return ((raw + 7) / SCRUB_STEP_MINUTES * SCRUB_STEP_MINUTES)
                        .coerceIn(SCRUB_STEP_MINUTES, HORIZON_MINUTES)
                }

                detectTapGestures { offset ->
                    val usableW = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val waveH = (size.height - labelBand - topBand - bottomBand).coerceAtLeast(24f)
                    val midY = topBand + waveH / 2f
                    val amp = waveH * 0.44f

                    // Direct hit-test against active alarm pins (and their above/below callouts).
                    val hitPin = currentActivePins.minByOrNull { pin ->
                        val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                        val px = padPx + usableW * f
                        val py = midY - amp * solarHeight((nowHourFloat + f * 24f) % 24f)
                        minOf(
                            hypot(offset.x - px, offset.y - py),
                            abs(offset.x - px) * 1.15f + abs(offset.y - (topBand * 0.5f)) * 0.7f,
                            abs(offset.x - px) * 1.15f + abs(offset.y - (size.height - labelBand - bottomBand * 0.5f)) * 0.7f,
                        )
                    }?.takeIf { pin ->
                        val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                        val px = padPx + usableW * f
                        abs(offset.x - px) <= tapRadiusPx
                    }

                    if (hitPin != null) {
                        onTapPinState(hitPin)
                    } else {
                        onScrubState(xToMinutes(offset.x), false)
                    }
                }
            }
            .pointerInput(Unit) {
                val padPx = HORIZON_PAD_H.toPx()
                fun xToMinutes(x: Float): Int {
                    val span = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val f = ((x - padPx) / span).coerceIn(0f, 1f)
                    val raw = (f * HORIZON_MINUTES).roundToInt()
                    return ((raw + 7) / SCRUB_STEP_MINUTES * SCRUB_STEP_MINUTES)
                        .coerceIn(SCRUB_STEP_MINUTES, HORIZON_MINUTES)
                }
                detectHorizontalDragGestures(
                    onDragStart = { start -> onScrubState(xToMinutes(start.x), true) },
                    onDragEnd = { onDragEndState() },
                    onDragCancel = { onDragEndState() },
                ) { change, _ ->
                    change.consume()
                    onScrubState(xToMinutes(change.position.x), true)
                }
            },
    ) {
        val padH = HORIZON_PAD_H.toPx()
        val usableW = (size.width - padH * 2f).coerceAtLeast(1f)
        val endX = padH + usableW

        // Dedicated vertical lanes: top callout band, central solar wave, bottom callout band, axis labels.
        val labelBand = 22.dp.toPx()
        val topBand = 24.dp.toPx()
        val bottomBand = 22.dp.toPx()
        val waveH = (size.height - labelBand - topBand - bottomBand).coerceAtLeast(24f)
        val midY = topBand + waveH / 2f
        val amp = waveH * 0.44f

        fun pointAt(fraction: Float): Offset {
            val x = padH + usableW * fraction
            val hour = (nowHourFloat + fraction * 24f) % 24f
            val y = midY - amp * solarHeight(hour)
            return Offset(x, y)
        }

        // Subtle day/night washes above and below the horizon line.
        val steps = 96
        val dayPath = Path()
        val nightPath = Path()
        val baseCurve = Path()
        for (i in 0..steps) {
            val f = i.toFloat() / steps
            val p = pointAt(f)
            if (i == 0) {
                baseCurve.moveTo(p.x, p.y)
                dayPath.moveTo(p.x, midY)
                dayPath.lineTo(p.x, minOf(p.y, midY))
                nightPath.moveTo(p.x, midY)
                nightPath.lineTo(p.x, maxOf(p.y, midY))
            } else {
                baseCurve.lineTo(p.x, p.y)
                dayPath.lineTo(p.x, minOf(p.y, midY))
                nightPath.lineTo(p.x, maxOf(p.y, midY))
            }
        }
        dayPath.lineTo(endX, midY)
        dayPath.close()
        nightPath.lineTo(endX, midY)
        nightPath.close()

        drawPath(
            path = dayPath,
            brush = Brush.verticalGradient(
                colors = listOf(primaryContainer.copy(alpha = 0.48f), Color.Transparent),
                startY = midY - amp,
                endY = midY,
            ),
        )
        drawPath(
            path = nightPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, secondaryContainer.copy(alpha = 0.30f)),
                startY = midY,
                endY = midY + amp,
            ),
        )

        // Calm dashed horizon line separating daylight (above) and night (below).
        drawLine(
            color = outlineVariant.copy(alpha = 0.50f),
            start = Offset(padH, midY),
            end = Offset(endX, midY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
        )

        // Base 24h solar curve.
        drawPath(
            path = baseCurve,
            color = onVariant.copy(alpha = 0.28f),
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Active runway ribbon tracing from Now along the solar curve to the target alarm/cursor.
        if (spanFraction > 0.002f) {
            val spanSteps = (steps * spanFraction).roundToInt().coerceAtLeast(2)
            val spanPath = Path()
            for (i in 0..spanSteps) {
                val f = spanFraction * (i.toFloat() / spanSteps)
                val p = pointAt(f)
                if (i == 0) spanPath.moveTo(p.x, p.y) else spanPath.lineTo(p.x, p.y)
            }
            drawPath(
                path = spanPath,
                color = ribbonColor.copy(alpha = 0.22f),
                style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = spanPath,
                color = ribbonColor,
                style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // Cardinal hour labels along the bottom ("Now", plus 0/6/12/18h ticks spaced cleanly).
        val labelY = size.height - labelBand + 5.dp.toPx()
        val nowMeasured = measurer.measure("Now", tickStyle)
        drawText(nowMeasured, topLeft = Offset(padH, labelY))

        val cardinalHours = listOf(0, 6, 12, 18)
        cardinalHours.forEach { targetHour ->
            var deltaH = targetHour - nowHourFloat
            if (deltaH <= 0f) deltaH += 24f
            if (deltaH in 2.6f..22.2f) {
                val f = deltaH / 24f
                val x = padH + usableW * f
                val txt = when {
                    use24h -> "%02d".format(targetHour)
                    targetHour == 0 -> "12a"
                    targetHour == 6 -> "6a"
                    targetHour == 12 -> "12p"
                    else -> "6p"
                }
                val measured = measurer.measure(txt, tickStyle)
                drawText(
                    measured,
                    topLeft = Offset(
                        (x - measured.size.width / 2f).coerceIn(padH, endX - measured.size.width),
                        labelY,
                    ),
                )
            }
        }

        // "Now" origin pin on the left end of the curve.
        val origin = pointAt(0f)
        drawCircle(cardFill, radius = 5.5.dp.toPx(), center = origin)
        drawCircle(onSurface, radius = 3.5.dp.toPx(), center = origin)

        // Compute non-overlapping time callout pills for active alarms within 24h.
        val pillPadH = 6.dp.toPx()
        val pillH = 18.dp.toPx()
        val measuredTags = activePins.map { pin ->
            val tag = formatHorizonTag(pin.fireAt.toLocalTime(), use24h)
            val laid = measurer.measure(tag, tagBaseStyle)
            Triple(pin, tag, laid)
        }
        val placements = layoutHorizonCallouts(
            items = measuredTags.map { (pin, _, laid) ->
                val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
                Triple(pin, padH + usableW * f, laid.size.width + pillPadH * 2f)
            },
            minX = padH,
            maxX = endX,
            minGap = 4.dp.toPx(),
            preferAbove = { pin ->
                val h = pin.fireAt.hour + pin.fireAt.minute / 60f
                solarHeight(h) <= 0.25f
            },
        )
        val measuredById = measuredTags.associate { (pin, _, laid) -> pin.alarm.id to laid }

        // Draw leader stems and time callout pills behind the pins so pins sit crisply on top.
        val topPillY = 2.dp.toPx()
        val bottomPillY = size.height - labelBand - pillH - 2.dp.toPx()
        placements.forEach { callout ->
            val pin = callout.pin
            val laid = measuredById[pin.alarm.id] ?: return@forEach
            val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
            val pt = pointAt(f)
            val isSnapped = snappedPin?.alarm?.id == pin.alarm.id
            val isSoonest = soonestPin?.alarm?.id == pin.alarm.id

            val pillBg = when {
                isSnapped -> tertiary
                isSoonest -> tertiaryContainer
                else -> surfaceHighest
            }
            val pillInk = when {
                isSnapped -> onTertiary
                isSoonest -> onTertiaryContainer
                else -> onSurface
            }
            val stemColor = when {
                isSnapped || isSoonest -> tertiary.copy(alpha = 0.55f)
                else -> primary.copy(alpha = 0.45f)
            }

            val pillY = if (callout.above) topPillY else bottomPillY
            val pillW = callout.right - callout.left
            val stemStartY = if (callout.above) pillY + pillH else pillY
            val stemX = pt.x.coerceIn(callout.left + pillH / 2f, callout.right - pillH / 2f)

            drawLine(
                color = stemColor,
                start = Offset(stemX, stemStartY),
                end = pt,
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = pillBg,
                topLeft = Offset(callout.left, pillY),
                size = Size(pillW, pillH),
                cornerRadius = CornerRadius(pillH / 2f),
            )
            drawText(
                textLayoutResult = laid,
                color = pillInk,
                topLeft = Offset(
                    callout.left + (pillW - laid.size.width) / 2f,
                    pillY + (pillH - laid.size.height) / 2f,
                ),
            )
        }

        // Plot every alarm pin on the curve.
        pins.forEach { pin ->
            val f = pin.minutesFromNow.toFloat() / HORIZON_MINUTES
            val pt = pointAt(f)
            when {
                pin.skipped -> {
                    drawCircle(cardFill, radius = 5.dp.toPx(), center = pt)
                    drawCircle(
                        color = onVariant.copy(alpha = 0.65f),
                        radius = 5.dp.toPx(),
                        center = pt,
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                }
                pin == soonestPin -> {
                    drawCircle(
                        color = tertiary.copy(alpha = 0.14f + 0.14f * pulse),
                        radius = (11f + 4f * pulse).dp.toPx(),
                        center = pt,
                    )
                    drawCircle(cardFill, radius = 8.5.dp.toPx(), center = pt)
                    drawCircle(tertiary, radius = 6.dp.toPx(), center = pt)
                }
                else -> {
                    drawCircle(cardFill, radius = 6.5.dp.toPx(), center = pt)
                    drawCircle(primary, radius = 4.2.dp.toPx(), center = pt)
                }
            }
        }

        // Scrubbing cursor overlay.
        if (scrubMinutes != null) {
            val activeMins = snappedPin?.minutesFromNow ?: scrubMinutes
            val f = activeMins.toFloat() / HORIZON_MINUTES
            val pt = pointAt(f)
            val cursorColor = if (snappedPin != null) tertiary else primary
            drawLine(
                color = cursorColor.copy(alpha = 0.35f),
                start = Offset(pt.x, topBand),
                end = Offset(pt.x, size.height - labelBand - bottomBand),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(cursorColor.copy(alpha = 0.22f), radius = 14.dp.toPx(), center = pt)
            drawCircle(cardFill, radius = 9.dp.toPx(), center = pt)
            drawCircle(cursorColor, radius = 6.5.dp.toPx(), center = pt)
        }
    }
}

private const val HORIZON_MINUTES = 24 * 60
private const val SCRUB_STEP_MINUTES = 15
private const val SNAP_TOLERANCE_MINUTES = 15
private val HORIZON_PAD_H = 18.dp
