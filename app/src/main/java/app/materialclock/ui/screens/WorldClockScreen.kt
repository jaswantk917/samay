package app.materialclock.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialclock.core.WorldCity
import app.materialclock.data.HourFormat
import app.materialclock.data.WorldClockSettings
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.holdsTabSwipes
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The world clock.
 *
 * Offers two synced interactive time-shift heroes:
 * - **Map**: offline Natural Earth dot-matrix world map with live sunrise/sunset twilight
 *   separation and 1:1 horizontal daylight scrubbing.
 * - **Dial**: 360° rotary analog clock with one hand per city tinted by day/night.
 */
private const val ROW_HEIGHT_DP = 128
private const val ROW_HEIGHT_LANDSCAPE_DP = 92
private const val MAX_OFFSET_MINUTES = 12 * 60
private const val STEP_MINUTES = 15

private enum class WorldHeroMode { MAP, DIAL }

@Composable
fun WorldClockScreen(
    cities: List<WorldCity>,
    home: ZoneId,
    nowUtcMillis: Long,
    offsetMinutes: Int = 0,
    onOffsetMinutesChange: (Int) -> Unit = {},
    settings: WorldClockSettings,
    onRemove: (WorldCity) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val use24h = when (settings.hourFormat) {
        HourFormat.SYSTEM -> android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        HourFormat.H12 -> false
        HourFormat.H24 -> true
    }
    val effectiveMillis = nowUtcMillis + offsetMinutes * 60_000L
    val measurer = rememberTextMeasurer()
    val haptics = rememberHaptics()
    val layoutDirection = LocalLayoutDirection.current
    var heroMode by rememberSaveable { mutableStateOf(WorldHeroMode.MAP) }
    var highlightedZoneId by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp

        if (isLandscape) {
            val startPad = contentPadding.calculateStartPadding(layoutDirection) + 16.dp
            val endPad = contentPadding.calculateEndPadding(layoutDirection) + 16.dp
            val topPad = contentPadding.calculateTopPadding()
            val bottomPad = contentPadding.calculateBottomPadding()

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPad, end = endPad),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .padding(top = topPad + 2.dp, bottom = bottomPad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    HeroModeToggle(
                        mode = heroMode,
                        onSelect = {
                            haptics.play(Haptic.Segment)
                            heroMode = it
                        },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    AnimatedContent(
                        targetState = heroMode,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "worldHeroLandscape",
                        modifier = Modifier.weight(1f, fill = false),
                    ) { mode ->
                        if (mode == WorldHeroMode.MAP) {
                            WorldSolarMapCard(
                                cities = cities,
                                home = home,
                                nowUtcMillis = effectiveMillis,
                                offsetMinutes = offsetMinutes,
                                onOffsetMinutesChange = onOffsetMinutesChange,
                                highlightedZoneId = highlightedZoneId,
                                compact = true,
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CityDial(
                                    cities = cities,
                                    nowUtcMillis = effectiveMillis,
                                    offsetMinutes = offsetMinutes,
                                    onOffsetMinutesChange = onOffsetMinutesChange,
                                    measurer = measurer,
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .sizeIn(maxWidth = 220.dp, maxHeight = 220.dp)
                                        .aspectRatio(1f, matchHeightConstraintsFirst = true),
                                )
                                BackToNowChip(
                                    visible = offsetMinutes != 0,
                                    onReset = {
                                        haptics.play(Haptic.Threshold)
                                        onOffsetMinutesChange(0)
                                    },
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(0.54f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(cities, key = { it.zone.id }) { city ->
                        CityRow(
                            city = city,
                            home = home,
                            nowUtcMillis = effectiveMillis,
                            use24h = use24h,
                            showSeconds = settings.showSeconds && offsetMinutes == 0,
                            onTap = {
                                highlightedZoneId = if (highlightedZoneId == city.zone.id) null else city.zone.id
                            },
                            onRemove = { onRemove(city) },
                            rowHeight = ROW_HEIGHT_LANDSCAPE_DP.dp,
                            horizontalOuterPadding = 0.dp,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "world-hero") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        HeroModeToggle(
                            mode = heroMode,
                            onSelect = {
                                haptics.play(Haptic.Segment)
                                heroMode = it
                            },
                            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                        )
                        AnimatedContent(
                            targetState = heroMode,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "worldHeroPortrait",
                        ) { mode ->
                            if (mode == WorldHeroMode.MAP) {
                                WorldSolarMapCard(
                                    cities = cities,
                                    home = home,
                                    nowUtcMillis = effectiveMillis,
                                    offsetMinutes = offsetMinutes,
                                    onOffsetMinutesChange = onOffsetMinutesChange,
                                    highlightedZoneId = highlightedZoneId,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CityDial(
                                        cities = cities,
                                        nowUtcMillis = effectiveMillis,
                                        offsetMinutes = offsetMinutes,
                                        onOffsetMinutesChange = onOffsetMinutesChange,
                                        measurer = measurer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 54.dp, end = 54.dp, top = 4.dp, bottom = 12.dp)
                                            .aspectRatio(1f),
                                    )
                                    BackToNowChip(
                                        visible = offsetMinutes != 0,
                                        onReset = {
                                            haptics.play(Haptic.Threshold)
                                            onOffsetMinutesChange(0)
                                        },
                                        modifier = Modifier.padding(bottom = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                items(cities, key = { it.zone.id }) { city ->
                    CityRow(
                        city = city,
                        home = home,
                        nowUtcMillis = effectiveMillis,
                        use24h = use24h,
                        showSeconds = settings.showSeconds && offsetMinutes == 0,
                        onTap = {
                            highlightedZoneId = if (highlightedZoneId == city.zone.id) null else city.zone.id
                        },
                        onRemove = { onRemove(city) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroModeToggle(
    mode: WorldHeroMode,
    onSelect: (WorldHeroMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = CircleShape,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeroModePill(
                label = "Map",
                icon = Icons.Rounded.Public,
                selected = mode == WorldHeroMode.MAP,
                onClick = { if (mode != WorldHeroMode.MAP) onSelect(WorldHeroMode.MAP) },
            )
            HeroModePill(
                label = "Dial",
                icon = Icons.Rounded.Schedule,
                selected = mode == WorldHeroMode.DIAL,
                onClick = { if (mode != WorldHeroMode.DIAL) onSelect(WorldHeroMode.DIAL) },
            )
        }
    }
}

@Composable
private fun HeroModePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "heroModeFill",
    )
    val ink by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "heroModeInk",
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = fill,
        contentColor = ink,
        interactionSource = press,
        modifier = Modifier.pressScale(press, pressed = 0.94f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLargeEmphasized)
        }
    }
}

@Composable
private fun BackToNowChip(
    visible: Boolean,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Surface(
            onClick = onReset,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = modifier,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    "Back to now",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun CityDial(
    cities: List<WorldCity>,
    nowUtcMillis: Long,
    offsetMinutes: Int,
    onOffsetMinutesChange: (Int) -> Unit,
    measurer: TextMeasurer,
    modifier: Modifier = Modifier,
) {
    val face = MaterialTheme.colorScheme.surfaceContainerHighest
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val nightFill = MaterialTheme.colorScheme.secondaryContainer
    val onNightFill = MaterialTheme.colorScheme.onSecondaryContainer
    val ghost = MaterialTheme.colorScheme.onSurfaceVariant
    val haptics = rememberHaptics()
    val currentOffset by rememberUpdatedState(offsetMinutes)
    val onOffset by rememberUpdatedState(onOffsetMinutesChange)
    var dragAccum by remember { mutableFloatStateOf(0f) }
    var scrubbing by remember { mutableStateOf(false) }

    val rimGlow by animateFloatAsState(
        targetValue = if (scrubbing) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dialScrubRim",
    )

    val hourStyle = MaterialTheme.typography.headlineMedium.copy(color = ghost.copy(alpha = .45f))
    val dayPillStyle = MaterialTheme.typography.labelSmall.copy(
        color = onAccent,
        fontWeight = FontWeight.SemiBold,
    )
    val nightPillStyle = MaterialTheme.typography.labelSmall.copy(
        color = onNightFill,
        fontWeight = FontWeight.SemiBold,
    )

    Canvas(
        modifier
            .holdsTabSwipes()
            .pointerInput(Unit) {
                val twoPi = (2.0 * PI).toFloat()
                val pi = PI.toFloat()
                // 360° around the 12-hour dial = 720 minutes, keeping hands locked 1:1 to your finger
                // in every quadrant (top half, bottom half, left, and right).
                val minsPerRadian = 720f / twoPi
                var lastAngle = Float.NaN

                detectDragGestures(
                    onDragStart = { startPos ->
                        scrubbing = true
                        dragAccum = currentOffset.toFloat()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val deadZone = 16.dp.toPx()
                        lastAngle = if (hypot(startPos.x - cx, startPos.y - cy) >= deadZone) {
                            atan2(startPos.y - cy, startPos.x - cx)
                        } else {
                            Float.NaN
                        }
                    },
                    onDragEnd = {
                        scrubbing = false
                        lastAngle = Float.NaN
                    },
                    onDragCancel = {
                        scrubbing = false
                        lastAngle = Float.NaN
                    },
                ) { change, _ ->
                    change.consume()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val deadZone = 16.dp.toPx()
                    val pos = change.position
                    val dist = hypot(pos.x - cx, pos.y - cy)
                    if (dist < deadZone) {
                        lastAngle = Float.NaN
                        return@detectDragGestures
                    }
                    val angle = atan2(pos.y - cy, pos.x - cx)
                    if (!lastAngle.isNaN()) {
                        var delta = angle - lastAngle
                        if (delta > pi) delta -= twoPi
                        if (delta < -pi) delta += twoPi
                        dragAccum = (dragAccum + delta * minsPerRadian).coerceIn(
                            -MAX_OFFSET_MINUTES.toFloat(),
                            MAX_OFFSET_MINUTES.toFloat(),
                        )
                        val snapped = ((dragAccum / STEP_MINUTES).roundToInt() * STEP_MINUTES)
                            .coerceIn(-MAX_OFFSET_MINUTES, MAX_OFFSET_MINUTES)
                        if (snapped != currentOffset) {
                            when {
                                snapped == 0 -> haptics.play(Haptic.Threshold)
                                snapped % 60 == 0 -> haptics.play(Haptic.Segment)
                            }
                            onOffset(snapped)
                        }
                    }
                    lastAngle = angle
                }
            },
    ) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(face, radius = r, center = c)
        if (rimGlow > 0.01f) {
            val stroke = 2.5.dp.toPx()
            drawCircle(
                color = accent.copy(alpha = 0.45f * rimGlow),
                radius = r - stroke / 2f,
                center = c,
                style = Stroke(width = stroke),
            )
        }

        // Proportional radii so the dial stays balanced both full-size in portrait and compact in landscape.
        val indexRadius = r * 0.72f
        val handTipRadius = r * 0.59f

        // 12 / 3 / 6 / 9 set large and ghosted; the rest are dots. Straight from the render.
        for (i in 0 until 12) {
            val a = (i / 12f) * 2f * PI.toFloat() - PI.toFloat() / 2f
            val p = Offset(c.x + cos(a) * indexRadius, c.y + sin(a) * indexRadius)
            if (i % 3 == 0) {
                val label = if (i == 0) "12" else i.toString()
                val m = measurer.measure(label, hourStyle)
                drawText(m, topLeft = Offset(p.x - m.size.width / 2f, p.y - m.size.height / 2f))
            } else {
                drawCircle(accent.copy(alpha = .45f), radius = 3.5.dp.toPx(), center = p)
            }
        }

        cities.forEach { city ->
            val local = city.timeAt(nowUtcMillis)
            val night = city.isNight(nowUtcMillis)
            val handColor = if (night) ghost.copy(alpha = 0.65f) else accent
            val pillColor = if (night) nightFill else accent
            val pillStyle = if (night) nightPillStyle else dayPillStyle

            val hours12 = (local.hour % 12) + local.minute / 60f
            val angle = hours12 / 12f * 360f - 90f
            val rad = angle * PI.toFloat() / 180f
            val tip = Offset(c.x + cos(rad) * handTipRadius, c.y + sin(rad) * handTipRadius)

            drawLine(handColor, start = c, end = tip, strokeWidth = 2.dp.toPx())

            val m = measurer.measure(city.city, pillStyle)
            val padH = 7.dp.toPx()
            val w = m.size.width + padH * 2
            val h = m.size.height + 5.dp.toPx()
            val flip = if (angle.mod(360f) in 90f..270f) 180f else 0f
            rotate(degrees = angle + flip, pivot = tip) {
                drawRoundRect(
                    color = pillColor,
                    topLeft = Offset(tip.x - w / 2f, tip.y - h / 2f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(h / 2f),
                )
                drawText(
                    m,
                    topLeft = Offset(tip.x - m.size.width / 2f, tip.y - m.size.height / 2f),
                )
            }
        }
        drawCircle(accent, radius = 7.dp.toPx(), center = c)
    }
}

/** Hold a city to remove it. Sideways swipes belong to the tabs, so rows have none. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CityRow(
    city: WorldCity,
    home: ZoneId,
    nowUtcMillis: Long,
    use24h: Boolean,
    showSeconds: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    rowHeight: Dp = ROW_HEIGHT_DP.dp,
    horizontalOuterPadding: Dp = 16.dp,
) {
    val local = city.timeAt(nowUtcMillis)
    val night = city.isNight(nowUtcMillis)
    val clock = buildString {
        if (use24h) {
            append("%02d:%02d".format(local.hour, local.minute))
        } else {
            append("%d:%02d".format((local.hour % 12).takeIf { it != 0 } ?: 12, local.minute))
        }
        if (showSeconds) append(":%02d".format(local.second))
        if (!use24h) append(if (local.hour < 12) "am" else "pm")
    }

    val badgeColor by animateColorAsState(
        if (night) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "cityDayNight",
    )
    val badgeInk by animateColorAsState(
        if (night) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "cityDayNightInk",
    )

    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        DropdownMenu(menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
            DropdownMenuItem(
                text = { Text("Remove") },
                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                onClick = { menu = false; onRemove() },
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(percent = 50),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalOuterPadding)
                .height(rowHeight)
                .pressScale(press)
                .combinedClickable(
                    interactionSource = press,
                    indication = null,
                    hapticFeedbackEnabled = false,
                    onLongClick = { haptics.play(Haptic.Hold); menu = true },
                    onLongClickLabel = "Remove",
                    onClick = {
                        haptics.play(Haptic.Tap)
                        onTap()
                    },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Remove ${city.city}") { onRemove(); true }
                    )
                },
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = badgeColor,
                    shape = CircleShape,
                    modifier = Modifier.size(if (rowHeight < 100.dp) 44.dp else 51.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (night) Icons.Outlined.Bedtime else Icons.Outlined.LightMode,
                            contentDescription = if (night) "night" else "daytime",
                            tint = badgeInk,
                            modifier = Modifier.size(if (rowHeight < 100.dp) 21.dp else 24.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).padding(start = 9.6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        city.city,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${city.region} · ${city.offsetLabel(home, nowUtcMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    clock,
                    style = if (showSeconds || rowHeight < 100.dp) {
                        MaterialTheme.typography.titleLargeEmphasized
                    } else {
                        MaterialTheme.typography.headlineMediumEmphasized
                    },
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}
