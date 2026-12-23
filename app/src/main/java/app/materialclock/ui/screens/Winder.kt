package app.materialclock.ui.screens

import androidx.compose.animation.core.FloatExponentialDecaySpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.holdsTabSwipes
import app.materialclock.ui.util.rememberHaptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A spring-wound timer's dial: the disc seen **edge-on**, wearing M3 Expressive's slider anatomy.
 *
 * ## Momentum & tactile detents
 *
 * Dragging turns the drum 1:1 with the thumb; flicking lets it coast on exponential friction while
 * ticking softly over every graduation (`Haptic.Segment` on minor ridges, `Haptic.Tap` on major
 * round marks), thumping once (`Haptic.Threshold`) if it hits either end stop, and then settling
 * onto the nearest integer detent on the expressive fast-spatial spring.
 */
@Composable
fun Winder(
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 76.dp,
    /**
     * Angle between adjacent graduations. At ~4.6° roughly forty are visible across the face,
     * which is what makes it read as knurling rather than as a ruler.
     */
    stepRadians: Float = 0.080f,
    isMajor: (Int) -> Boolean = { it % 5 == 0 },
    showSwipeHint: Boolean = false,
    onUserDrag: () -> Unit = {},
) {
    val snapSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val scope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary
    val ridge = MaterialTheme.colorScheme.onSurfaceVariant
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val onChange by rememberUpdatedState(onValueChange)
    val onDragReport by rememberUpdatedState(onUserDrag)
    val majorCheck by rememberUpdatedState(isMajor)
    val haptics = rememberHaptics()

    var pos by remember { mutableFloatStateOf(value.toFloat()) }
    // What this control last reported. An incoming `value` equal to it is our own echo.
    var emitted by remember { mutableIntStateOf(value) }
    if (value != emitted && abs(pos - value) > 0.5f) {
        pos = value.toFloat()
        emitted = value
    }

    var settleJob by remember { mutableStateOf<Job?>(null) }
    var hintedThisSession by remember { mutableStateOf(false) }

    // One-time visual-only drum wobble when untouched, teaching horizontal winding without text.
    androidx.compose.runtime.LaunchedEffect(showSwipeHint) {
        if (showSwipeHint && !hintedThisSession && value == range.first) {
            hintedThisSession = true
            kotlinx.coroutines.delay(950L)
            if (settleJob == null && value == range.first && pos == range.first.toFloat()) {
                val base = range.first.toFloat()
                animate(
                    initialValue = base,
                    targetValue = base + 2.4f,
                    animationSpec = androidx.compose.animation.core.tween(320),
                ) { v, _ -> pos = v }
                animate(
                    initialValue = pos,
                    targetValue = base,
                    animationSpec = snapSpec,
                ) { v, _ -> pos = v }
            }
        }
    }

    fun stepTo(newPos: Float, playEdgeThump: Boolean = true) {
        val minF = range.first.toFloat()
        val maxF = range.last.toFloat()
        val clamped = newPos.coerceIn(minF, maxF)
        val hitEdge = playEdgeThump && ((newPos < minF && pos > minF) || (newPos > maxF && pos < maxF))
        pos = clamped
        val rounded = clamped.roundToInt()
        if (hitEdge) {
            haptics.play(Haptic.Threshold)
        } else if (rounded != emitted) {
            // the drum's texture: a low tick per graduation, a firmer one on the long marks
            haptics.play(if (majorCheck(rounded)) Haptic.Tap else Haptic.Segment)
        }
        if (rounded != emitted) {
            emitted = rounded
            onChange(rounded)
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics {
                contentDescription = "Winder"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.toFloat(),
                    range = range.first.toFloat()..range.last.toFloat(),
                    steps = range.last - range.first,
                )
            }
            .holdsTabSwipes()
            .pointerInput(range) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        settleJob?.cancel()
                        tracker.resetTracking()
                        onDragReport()
                    },
                    onDragEnd = {
                        val pxPerSec = tracker.calculateVelocity().x
                        val radius = (size.width / 2f).coerceAtLeast(1f)
                        val unitsPerSec = -(pxPerSec / radius) / stepRadians
                        settleJob?.cancel()
                        settleJob = scope.launch {
                            if (abs(unitsPerSec) > MIN_FLING_UNITS_PER_SEC) {
                                var hitBound = false
                                animateDecay(
                                    initialValue = pos,
                                    initialVelocity = unitsPerSec.coerceIn(-MAX_FLING_UNITS_PER_SEC, MAX_FLING_UNITS_PER_SEC),
                                    animationSpec = FloatExponentialDecaySpec(frictionMultiplier = 2.4f),
                                ) { v, _ ->
                                    if (!hitBound) {
                                        if (v <= range.first.toFloat() || v >= range.last.toFloat()) {
                                            hitBound = true
                                        }
                                        stepTo(v, playEdgeThump = true)
                                    }
                                }
                            }
                            val target = pos.roundToInt()
                                .coerceIn(range.first, range.last)
                                .toFloat()
                            animate(initialValue = pos, targetValue = target, animationSpec = snapSpec) { v, _ ->
                                pos = v
                            }
                            val finalUnit = target.roundToInt()
                            if (finalUnit != emitted) {
                                emitted = finalUnit
                                onChange(finalUnit)
                            }
                        }
                    },
                    onDragCancel = {
                        settleJob?.cancel()
                        settleJob = scope.launch {
                            val target = pos.roundToInt().coerceIn(range.first, range.last).toFloat()
                            animate(initialValue = pos, targetValue = target, animationSpec = snapSpec) { v, _ ->
                                pos = v
                            }
                        }
                    },
                ) { change, dx ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    val delta = -(dx / (size.width / 2f)) / stepRadians
                    stepTo(pos + delta, playEdgeThump = true)
                }
            },
    ) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.width / 2f
        val trackH = size.height
        val corner = 18.dp.toPx()
        val ridgeLen = trackH * 0.68f

        // Squarer than a stock slider: a fully-rounded capsule reads as a pill, and this is a
        // drum. 18 dp keeps it in the M3 shape scale without pretending to be a capsule.
        drawRoundRect(
            color = track,
            topLeft = Offset(0f, cy - trackH / 2f),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(corner),
        )
        val halfTurn = (PI / 2 / stepRadians).toInt()
        val selectRange = stepRadians * 1.6f

        for (i in -halfTurn..halfTurn) {
            val unit = pos.roundToInt() + i
            val theta = (unit - pos) * stepRadians
            val depth = cos(theta)
            if (depth <= 0.02f) continue

            val x = cx + r * sin(theta)
            val inRange = unit >= range.first && unit <= range.last
            val major = inRange && isMajor(unit)

            val t = (1f - (abs(theta) / selectRange)).coerceIn(0f, 1f)
            val sel = t * t * (3f - 2f * t)

            val baseAlpha = ((if (major) 0.34f else 0.14f) + 0.66f * depth * depth) *
                (if (inRange) 1f else 0.22f)
            val h = ridgeLen * (1f + 0.22f * sel)
            val w = (6.4f * (0.26f + 0.74f * depth)) * (1f + 1.05f * sel)
            val color = lerp(
                (if (major) accent else ridge).copy(alpha = baseAlpha.coerceIn(0f, 1f)),
                accent,
                sel,
            )

            drawLine(
                color = color,
                start = Offset(x, cy - h / 2f),
                end = Offset(x, cy + h / 2f),
                strokeWidth = w,
                cap = StrokeCap.Round,
            )
        }

        // Whisper-quiet edge micro-chevrons showing the drum turns horizontally.
        val chevColor = ridge.copy(alpha = 0.28f)
        val chevW = 4.dp.toPx()
        val chevH = 5.5.dp.toPx()
        val chevStroke = 1.6.dp.toPx()
        val leftX = 11.dp.toPx()
        val rightX = size.width - 11.dp.toPx()
        drawLine(chevColor, Offset(leftX + chevW, cy - chevH), Offset(leftX, cy), chevStroke, StrokeCap.Round)
        drawLine(chevColor, Offset(leftX, cy), Offset(leftX + chevW, cy + chevH), chevStroke, StrokeCap.Round)
        drawLine(chevColor, Offset(rightX - chevW, cy - chevH), Offset(rightX, cy), chevStroke, StrokeCap.Round)
        drawLine(chevColor, Offset(rightX, cy), Offset(rightX - chevW, cy + chevH), chevStroke, StrokeCap.Round)
    }
}

private const val MIN_FLING_UNITS_PER_SEC = 4.5f
private const val MAX_FLING_UNITS_PER_SEC = 42f
