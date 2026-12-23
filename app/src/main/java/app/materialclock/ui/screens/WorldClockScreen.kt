package app.materialclock.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The world clock.
 *
 * Its hero is one dial with a hand per city, each hand tipped with a capsule tinted by whether
 * that city is currently in daytime (`primary`) or night (`secondaryContainer`), so "who is awake"
 * reads as a shape and a colour at a glance.
 *
 * Dragging horizontally across the dial scrubs all cities forward or backward in time (±12 hours)
 * in 15-minute steps with hourly haptic ticks, making cross-timezone planning effortless without
 * adding any extra controls when you just want the current time.
 */
private const val ROW_HEIGHT_DP = 128
private const val MAX_OFFSET_MINUTES = 12 * 60
private const val STEP_MINUTES = 15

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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item {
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
                AnimatedVisibility(
                    visible = offsetMinutes != 0,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Surface(
                        onClick = {
                            haptics.play(Haptic.Threshold)
                            onOffsetMinutesChange(0)
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(bottom = 12.dp),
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
        }
        items(cities, key = { it.zone.id }) { city ->
            CityRow(
                city = city,
                home = home,
                nowUtcMillis = effectiveMillis,
                use24h = use24h,
                showSeconds = settings.showSeconds && offsetMinutes == 0,
                onRemove = { onRemove(city) },
                modifier = Modifier.animateItem(),
            )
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
                detectHorizontalDragGestures(
                    onDragStart = { dragAccum = currentOffset.toFloat() },
                ) { change, dx ->
                    change.consume()
                    val minsPerPx = 360f / size.width.coerceAtLeast(1)
                    dragAccum = (dragAccum + dx * minsPerPx).coerceIn(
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
            },
    ) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        drawCircle(face, radius = r, center = c)

        // 12 / 3 / 6 / 9 set large and ghosted; the rest are dots. Straight from the render.
        for (i in 0 until 12) {
            val a = (i / 12f) * 2f * PI.toFloat() - PI.toFloat() / 2f
            val p = Offset(c.x + cos(a) * (r - 44.dp.toPx()), c.y + sin(a) * (r - 44.dp.toPx()))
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
            val len = r - 62.dp.toPx()
            val tip = Offset(c.x + cos(rad) * len, c.y + sin(rad) * len)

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
                .padding(horizontal = 16.dp)
                .height(ROW_HEIGHT_DP.dp)
                .pressScale(press)
                .combinedClickable(
                    interactionSource = press,
                    indication = null,
                    hapticFeedbackEnabled = false,
                    onLongClick = { haptics.play(Haptic.Hold); menu = true },
                    onLongClickLabel = "Remove",
                    onClick = {},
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
                    modifier = Modifier.size(51.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (night) Icons.Outlined.Bedtime else Icons.Outlined.LightMode,
                            contentDescription = if (night) "night" else "daytime",
                            tint = badgeInk,
                            modifier = Modifier.size(24.dp),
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
                    style = if (showSeconds) {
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
