package app.materialclock.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialclock.core.WorldCity
import app.materialclock.core.WorldSolarData
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.holdsTabSwipes
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MAP_MAX_OFFSET_MINUTES = 12 * 60
private const val MAP_STEP_MINUTES = 15

/**
 * Material 3 Expressive offline solar terminator world map.
 *
 * - Renders a Natural Earth 110m dot-matrix continent grid (~1,078 precomputed dots, zero network).
 * - Computes real seasonal solar declination and subsolar longitude for [nowUtcMillis].
 * - Separates the living **Sunrise** (`primary`) and **Sunset** (`tertiary`) twilight curves with
 *   a soft atmospheric glow and smoothly illuminated coastline dots.
 * - Dragging horizontally drags the daylight wave **1:1 under your finger** (`360° = 24h`,
 *   dragging left advances time forward as sunlight naturally sweeps westward) synced with the
 *   World Clock list and rotary dial.
 */
@Composable
fun WorldSolarMapCard(
    cities: List<WorldCity>,
    home: ZoneId,
    nowUtcMillis: Long,
    offsetMinutes: Int,
    onOffsetMinutesChange: (Int) -> Unit,
    highlightedZoneId: String? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f

    val solar = remember(nowUtcMillis) { WorldSolarData.solarPosition(nowUtcMillis) }
    val dots = remember { WorldSolarData.landDots }
    val homeGeo = remember(home) { WorldSolarData.coordinatesFor(home, nowUtcMillis) }
    val cityPoints = remember(cities) {
        cities.map { city -> city to WorldSolarData.coordinatesFor(city.zone, nowUtcMillis) }
    }
    val homeAlreadyPinned = remember(cities, home) {
        cities.any { it.zone.id == home.id }
    }

    val currentOffset by rememberUpdatedState(offsetMinutes)
    val onOffset by rememberUpdatedState(onOffsetMinutesChange)
    var dragAccum by remember { mutableFloatStateOf(0f) }
    var scrubbing by remember { mutableStateOf(false) }

    val scrubGlow by animateFloatAsState(
        targetValue = if (scrubbing) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "solarMapScrubGlow",
    )

    val sunriseColor = scheme.primary
    val sunsetColor = scheme.tertiary
    val dayDotColor = if (isDark) scheme.onSurface.copy(alpha = 0.62f) else scheme.onSurface.copy(alpha = 0.68f)
    val nightDotColor = if (isDark) scheme.onSurfaceVariant.copy(alpha = 0.22f) else scheme.onSurfaceVariant.copy(alpha = 0.28f)
    val oceanDayFill = if (isDark) scheme.surfaceContainer else scheme.surfaceContainerLow
    val nightWash = if (isDark) Color.Black.copy(alpha = 0.44f) else scheme.onSurface.copy(alpha = 0.14f)
    val gridHairline = scheme.onSurfaceVariant.copy(alpha = 0.10f)
    val pillBgDay = scheme.surfaceContainerHighest.copy(alpha = 0.92f)
    val pillBgNight = if (isDark) Color(0xCC120D0D) else scheme.inverseSurface.copy(alpha = 0.82f)
    val pillInkNight = if (isDark) scheme.onSurface else scheme.inverseOnSurface

    val measurer = rememberTextMeasurer()
    val pinLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 9.5.sp,
        fontWeight = FontWeight.SemiBold,
    )

    val headerLabel = remember(offsetMinutes) {
        if (offsetMinutes == 0) {
            "Live daylight"
        } else {
            val sign = if (offsetMinutes > 0) "+" else "−"
            val absMin = abs(offsetMinutes)
            val h = absMin / 60
            val m = absMin % 60
            when {
                h > 0 && m > 0 -> "Preview $sign${h}h ${m}m"
                h > 0 -> "Preview $sign${h}h"
                else -> "Preview $sign${m}m"
            }
        }
    }
    val headerColor by animateColorAsState(
        if (offsetMinutes != 0) scheme.primary else scheme.onSurface,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "solarHeaderColor",
    )

    Surface(
        color = scheme.surfaceContainerHigh,
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = if (compact) 10.dp else 14.dp,
                    bottom = if (compact) 10.dp else 12.dp,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.titleSmallEmphasized.copy(
                            fontFeatureSettings = "tnum",
                        ),
                        color = headerColor,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LegendDot(color = sunriseColor, label = "Sunrise")
                        LegendDot(color = sunsetColor, label = "Sunset")
                    }
                }

                if (offsetMinutes != 0) {
                    val resetPress = remember { MutableInteractionSource() }
                    Surface(
                        onClick = {
                            haptics.play(Haptic.Threshold)
                            onOffsetMinutesChange(0)
                        },
                        shape = CircleShape,
                        color = scheme.secondaryContainer,
                        interactionSource = resetPress,
                        modifier = Modifier.pressScale(resetPress),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Reset to now",
                                tint = scheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                "Now",
                                style = MaterialTheme.typography.labelMedium,
                                color = scheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (compact) 2.05f else 1.88f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(oceanDayFill)
                    .holdsTabSwipes()
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                scrubbing = true
                                dragAccum = currentOffset.toFloat()
                            },
                            onDragEnd = { scrubbing = false },
                            onDragCancel = { scrubbing = false },
                        ) { change, dx ->
                            change.consume()
                            // 1:1 geographic lock: sunlight moves westward (right -> left) as time
                            // advances, so dragging the sunrise/sunset curve left advances time (+).
                            val minsPerPx = 1440f / size.width.coerceAtLeast(1)
                            dragAccum = (dragAccum - dx * minsPerPx).coerceIn(
                                -MAP_MAX_OFFSET_MINUTES.toFloat(),
                                MAP_MAX_OFFSET_MINUTES.toFloat(),
                            )
                            val snapped = ((dragAccum / MAP_STEP_MINUTES).roundToInt() * MAP_STEP_MINUTES)
                                .coerceIn(-MAP_MAX_OFFSET_MINUTES, MAP_MAX_OFFSET_MINUTES)
                            if (snapped != currentOffset) {
                                when {
                                    snapped == 0 -> haptics.play(Haptic.Threshold)
                                    snapped % 60 == 0 -> haptics.play(Haptic.Segment)
                                }
                                onOffset(snapped)
                            }
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val latSpan = WorldSolarData.LAT_MAX - WorldSolarData.LAT_MIN

                    fun lonToX(lonDeg: Float): Float = ((lonDeg + 180f) / 360f) * w
                    fun latToY(latDeg: Float): Float = ((WorldSolarData.LAT_MAX - latDeg) / latSpan) * h

                    // 1. Subtle equator hairline for crisp cartographic balance.
                    val eqY = latToY(0f)
                    drawLine(
                        color = gridHairline,
                        start = Offset(0f, eqY),
                        end = Offset(w, eqY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f), 0f),
                    )

                    // 2. Smooth astronomical Night shadow polygon.
                    val samples = 120
                    val termX = FloatArray(samples + 1)
                    val termY = FloatArray(samples + 1)
                    val termLonRad = FloatArray(samples + 1)
                    for (i in 0..samples) {
                        val lonDeg = -180f + (i.toFloat() / samples) * 360f
                        val latDeg = WorldSolarData.terminatorLatDeg(lonDeg, solar)
                        termX[i] = lonToX(lonDeg)
                        termY[i] = latToY(latDeg)
                        termLonRad[i] = lonDeg * PI.toFloat() / 180f
                    }

                    val nightPath = Path().apply {
                        moveTo(termX[0], termY[0])
                        for (i in 1..samples) {
                            lineTo(termX[i], termY[i])
                        }
                        if (solar.declinationRad < 0f) {
                            lineTo(w, 0f)
                            lineTo(0f, 0f)
                        } else {
                            lineTo(w, h)
                            lineTo(0f, h)
                        }
                        close()
                    }
                    drawPath(nightPath, color = nightWash)

                    // 3. Living 1,078-dot Natural Earth continent matrix lit by exact solar altitude.
                    val sinDecl = sin(solar.declinationRad)
                    val cosDecl = cos(solar.declinationRad)
                    val subLonRad = solar.subsolarLonRad
                    val baseDotR = (w / (WorldSolarData.GRID_COLS * 2.55f)).coerceIn(1.2.dp.toPx(), 2.6.dp.toPx())

                    for (dot in dots) {
                        val sinAlt = dot.sinLat * sinDecl + dot.cosLat * cosDecl * cos(dot.lonRad - subLonRad)
                        val dayT = ((sinAlt + 0.08f) / 0.22f).coerceIn(0f, 1f)
                        val twiRaw = (1f - abs(sinAlt) / 0.135f).coerceIn(0f, 1f)
                        val twiT = twiRaw * twiRaw * (3f - 2f * twiRaw)

                        val baseCol = lerp(nightDotColor, dayDotColor, dayT)
                        val col = if (twiT > 0.02f) {
                            val edgeCol = if (WorldSolarData.isSunsetHalf(dot.lonRad, solar)) sunsetColor else sunriseColor
                            lerp(baseCol, edgeCol, twiT * 0.90f)
                        } else {
                            baseCol
                        }
                        val rad = baseDotR * (0.85f + 0.16f * dayT + 0.28f * twiT)
                        drawCircle(
                            color = col,
                            radius = rad,
                            center = Offset(lonToX(dot.lonDeg), latToY(dot.latDeg)),
                        )
                    }

                    // 4. Dual-tone Sunrise (primary) & Sunset (tertiary) terminator curve + atmospheric bloom.
                    val glowWidth = 12.dp.toPx()
                    val crispWidth = 1.75.dp.toPx()
                    for (pass in 0..1) {
                        val strokeW = if (pass == 0) glowWidth else crispWidth
                        val alphaMul = if (pass == 0) 0.17f else 0.88f
                        var segSunset = WorldSolarData.isSunsetHalf(termLonRad[0], solar)
                        var segPath = Path().apply { moveTo(termX[0], termY[0]) }
                        for (i in 1..samples) {
                            val midLonRad = (termLonRad[i - 1] + termLonRad[i]) * 0.5f
                            val isSunset = WorldSolarData.isSunsetHalf(midLonRad, solar)
                            if (isSunset != segSunset) {
                                drawPath(
                                    path = segPath,
                                    color = (if (segSunset) sunsetColor else sunriseColor).copy(alpha = alphaMul),
                                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                )
                                segSunset = isSunset
                                segPath = Path().apply { moveTo(termX[i - 1], termY[i - 1]) }
                            }
                            segPath.lineTo(termX[i], termY[i])
                        }
                        drawPath(
                            path = segPath,
                            color = (if (segSunset) sunsetColor else sunriseColor).copy(alpha = alphaMul),
                            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }

                    // 5. Live Subsolar Sun beacon (where it is currently solar noon).
                    val sunX = lonToX(solar.subsolarLonDeg)
                    val sunY = latToY(solar.declinationDeg).coerceIn(10.dp.toPx(), h - 10.dp.toPx())
                    drawCircle(sunriseColor.copy(alpha = 0.22f), radius = 10.dp.toPx(), center = Offset(sunX, sunY))
                    drawCircle(sunriseColor.copy(alpha = 0.92f), radius = 3.2.dp.toPx(), center = Offset(sunX, sunY))

                    // 6. Quiet hollow home marker (when user's own zone isn't already pinned).
                    if (!homeAlreadyPinned) {
                        val hx = lonToX(homeGeo.lonDeg)
                        val hy = latToY(homeGeo.latDeg).coerceIn(8.dp.toPx(), h - 8.dp.toPx())
                        drawCircle(
                            color = scheme.onSurface.copy(alpha = 0.72f),
                            radius = 4.2.dp.toPx(),
                            center = Offset(hx, hy),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }

                    // 7. Pinned cities with solar-aware halos and clamped pill labels.
                    val padH = 5.dp.toPx()
                    val padV = 2.dp.toPx()
                    val edgeMargin = 6.dp.toPx()
                    val placedBoxes = mutableListOf<androidx.compose.ui.geometry.Rect>()

                    cityPoints.forEach { (city, geo) ->
                        val px = lonToX(geo.lonDeg)
                        val py = latToY(geo.latDeg).coerceIn(10.dp.toPx(), h - 10.dp.toPx())
                        val latRad = geo.latDeg * PI.toFloat() / 180f
                        val lonRad = geo.lonDeg * PI.toFloat() / 180f
                        val sinAlt = sin(latRad) * sinDecl + cos(latRad) * cosDecl * cos(lonRad - subLonRad)
                        val inTwilight = abs(sinAlt) <= 0.135f
                        val isDay = sinAlt > 0f
                        val isFocused = highlightedZoneId == city.zone.id

                        val pinColor = when {
                            inTwilight -> if (WorldSolarData.isSunsetHalf(lonRad, solar)) sunsetColor else sunriseColor
                            isDay -> sunriseColor
                            else -> scheme.secondary
                        }

                        drawCircle(
                            color = pinColor.copy(alpha = if (isFocused) 0.42f else 0.28f),
                            radius = if (isFocused) 10.5.dp.toPx() else 7.5.dp.toPx(),
                            center = Offset(px, py),
                        )
                        drawCircle(
                            color = pinColor,
                            radius = if (isFocused) 4.2.dp.toPx() else 3.3.dp.toPx(),
                            center = Offset(px, py),
                        )

                        val shortName = if (city.city.length > 12) city.city.take(11) + "…" else city.city
                        val layout = measurer.measure(
                            shortName,
                            pinLabelStyle.copy(color = if (isDay) scheme.onSurface else pillInkNight),
                        )
                        val boxW = layout.size.width + padH * 2f
                        val boxH = layout.size.height + padV * 2f
                        val left = (px - boxW / 2f).coerceIn(edgeMargin, (w - boxW - edgeMargin).coerceAtLeast(edgeMargin))
                        var top = if (py > boxH + 14.dp.toPx()) py - boxH - 7.dp.toPx() else py + 8.dp.toPx()
                        top = top.coerceIn(edgeMargin, (h - boxH - edgeMargin).coerceAtLeast(edgeMargin))

                        // Nudge vertically if overlapping an earlier city pill.
                        var rect = androidx.compose.ui.geometry.Rect(left, top, left + boxW, top + boxH)
                        if (placedBoxes.any { it.overlaps(rect) }) {
                            val altTop = if (top < py) py + 8.dp.toPx() else py - boxH - 7.dp.toPx()
                            val clampedAlt = altTop.coerceIn(edgeMargin, (h - boxH - edgeMargin).coerceAtLeast(edgeMargin))
                            rect = androidx.compose.ui.geometry.Rect(left, clampedAlt, left + boxW, clampedAlt + boxH)
                        }
                        placedBoxes.add(rect)

                        drawRoundRect(
                            color = if (isDay) pillBgDay else pillBgNight,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(boxW, boxH),
                            cornerRadius = CornerRadius(boxH / 2f),
                        )
                        drawText(
                            layout,
                            topLeft = Offset(rect.left + padH, rect.top + padV),
                        )
                    }

                    // 8. Layer-1 hairline horizontal scrub micro-chevrons at left & right edges.
                    val chevAlpha = 0.20f + 0.44f * scrubGlow
                    val chevColor = scheme.onSurfaceVariant.copy(alpha = chevAlpha)
                    val chevInset = 9.dp.toPx()
                    val chevH = 4.5.dp.toPx()
                    val chevW = 3.2.dp.toPx()
                    val cy = h / 2f
                    val chevStroke = 1.4.dp.toPx()
                    // Left `<`
                    drawLine(chevColor, Offset(chevInset + chevW, cy - chevH), Offset(chevInset, cy), chevStroke, StrokeCap.Round)
                    drawLine(chevColor, Offset(chevInset, cy), Offset(chevInset + chevW, cy + chevH), chevStroke, StrokeCap.Round)
                    // Right `>`
                    val rx = w - chevInset
                    drawLine(chevColor, Offset(rx - chevW, cy - chevH), Offset(rx, cy), chevStroke, StrokeCap.Round)
                    drawLine(chevColor, Offset(rx, cy), Offset(rx - chevW, cy + chevH), chevStroke, StrokeCap.Round)

                    // Subtle rim highlight while actively dragging time.
                    if (scrubGlow > 0.01f) {
                        val rim = 1.8.dp.toPx()
                        drawRoundRect(
                            color = sunriseColor.copy(alpha = 0.42f * scrubGlow),
                            topLeft = Offset(rim / 2f, rim / 2f),
                            size = Size(w - rim, h - rim),
                            cornerRadius = CornerRadius(20.dp.toPx()),
                            style = Stroke(width = rim),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
