package app.materialclock.ui.screens

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.core.nextAlarm
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.holdsTabSwipes
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Date
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/** One alarm occurrence plotted along the next 24-hour horizon. */
data class HorizonPin(
    val alarm: Alarm,
    val fireAt: ZonedDateTime,
    val minutesFromNow: Int,
    val skipped: Boolean,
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

/**
 * A living 24-hour day-night horizon showing your sleep runway and every upcoming alarm across
 * night, dawn, day, and dusk.
 *
 * - **At rest**: traces a glowing ribbon from **Now** along the solar curve to your next alarm,
 *   plotting later alarms as jewels and skipped alarms as hollow rings.
 * - **Interactive**: drag or tap along the curve to explore "if I wake up in 8 hours, what time is
 *   that?" with tight quarter-hour / whole-hour haptic detents, magnetic snapping to existing
 *   alarms, and a one-tap `+ Set HH:MM` pill to create an alarm right at that wake time.
 */
@Composable
fun AlarmHorizon(
    alarms: List<Alarm>,
    now: ZonedDateTime,
    onEditAlarm: (Alarm) -> Unit,
    onCreateAt: (LocalTime) -> Unit,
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

    val scrubTargetTime = remember(scrubMinutes, snappedPin, now) {
        val m = scrubMinutes ?: return@remember null
        if (snappedPin != null) {
            snappedPin.fireAt
        } else {
            // Round to nearest 5-min boundary so "+ Set 06:45" lands on clean clock times.
            val raw = now.plusMinutes(m.toLong()).withSecond(0).withNano(0)
            val roundedMin = ((raw.minute + 2) / 5) * 5
            if (roundedMin >= 60) raw.plusHours(1).withMinute(0) else raw.withMinute(roundedMin)
        }
    }

    fun formatClock(zdt: ZonedDateTime): String =
        DateFormat.getTimeFormat(context).format(Date(zdt.toInstant().toEpochMilli()))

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
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val secondaryContainer = MaterialTheme.colorScheme.secondaryContainer
    val tertiary = MaterialTheme.colorScheme.tertiary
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
        Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp)) {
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

                // Contextual action pill: Set time while scrubbing, Edit alarm on snap/rest, empty when quiet.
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
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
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
                                color = MaterialTheme.colorScheme.tertiaryContainer,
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
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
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
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        formatClock(scrubTargetTime),
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = MaterialTheme.colorScheme.onPrimary,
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
                                color = MaterialTheme.colorScheme.tertiaryContainer,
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
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        formatClock(nextPair.second),
                                        style = MaterialTheme.typography.labelLargeEmphasized,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            HorizonCanvas(
                now = now,
                pins = pins,
                soonestPin = soonestPin,
                snappedPin = snappedPin,
                scrubMinutes = scrubMinutes,
                spanFraction = drawnFraction,
                ribbonColor = ribbonColor,
                use24h = use24h,
                pulse = pulse,
                cardFill = cardFill,
                onSurface = onSurface,
                onVariant = onVariant,
                primary = primary,
                primaryContainer = primaryContainer,
                secondaryContainer = secondaryContainer,
                tertiary = tertiary,
                outlineVariant = outlineVariant,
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
        }
    }
}

@Composable
private fun HorizonCanvas(
    now: ZonedDateTime,
    pins: List<HorizonPin>,
    soonestPin: HorizonPin?,
    snappedPin: HorizonPin?,
    scrubMinutes: Int?,
    spanFraction: Float,
    ribbonColor: Color,
    use24h: Boolean,
    pulse: Float,
    cardFill: Color,
    onSurface: Color,
    onVariant: Color,
    primary: Color,
    primaryContainer: Color,
    secondaryContainer: Color,
    tertiary: Color,
    outlineVariant: Color,
    onScrub: (minutes: Int, dragging: Boolean) -> Unit,
    onDragFinish: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(color = onVariant.copy(alpha = 0.72f))
    val onScrubState by rememberUpdatedState(onScrub)
    val onDragEndState by rememberUpdatedState(onDragFinish)

    val nowHourFloat = remember(now) { now.hour + now.minute / 60f }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(106.dp)
            .holdsTabSwipes()
            .pointerInput(Unit) {
                val padPx = HORIZON_PAD_H.toPx()
                fun xToMinutes(x: Float): Int {
                    val span = (size.width - padPx * 2f).coerceAtLeast(1f)
                    val f = ((x - padPx) / span).coerceIn(0f, 1f)
                    val raw = (f * HORIZON_MINUTES).roundToInt()
                    return ((raw + 7) / SCRUB_STEP_MINUTES * SCRUB_STEP_MINUTES)
                        .coerceIn(SCRUB_STEP_MINUTES, HORIZON_MINUTES)
                }
                detectTapGestures { offset ->
                    onScrubState(xToMinutes(offset.x), false)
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
        val labelBand = 22.dp.toPx()
        val topPad = 12.dp.toPx()
        val waveH = (size.height - labelBand - topPad).coerceAtLeast(24f)
        val midY = topPad + waveH / 2f
        val amp = waveH * 0.42f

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
        val endX = padH + usableW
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
            // Soft tonal glow under the ribbon.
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
            // Leave room near "Now" and the right edge so labels never crowd.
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

        // Plot every alarm in the next 24h.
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
                    // Calm breathing halo on the soonest armed alarm.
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
                start = Offset(pt.x, topPad * 0.5f),
                end = Offset(pt.x, size.height - labelBand),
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
