package app.materialclock.ui.screens

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.fillMaxHeight
import java.time.ZonedDateTime
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material3.toShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.util.lerp
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.ui.util.Haptic
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.materialclock.core.Alarm
import app.materialclock.data.WeekStart
import app.materialclock.data.order
import app.materialclock.ui.sheets.systemFirstDay
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import app.materialclock.ui.util.TransitionOrigin
import app.materialclock.ui.theme.CapText
import app.materialclock.ui.theme.ClockFace
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.theme.inkBounds
import app.materialclock.ui.theme.rememberInkBounds
import app.materialclock.ui.theme.StretchedCaps
import app.materialclock.ui.theme.StretchedCapsFit
import java.time.DayOfWeek

/**
 * The alarm grid.
 *
 * Proportions are measured off the research-concept renders in `clock-mockups/reference/concept/`.
 * At 412 dp wide the render gives a tile of 184 × 250 dp on a 15.7 dp margin with a 12 dp gutter,
 * a 23.9 dp corner radius, and an hour numeral whose cap height is 153 dp: **0.62 of the tile**.
 * That figure is the design; it is what makes the grid read as a wall of numerals rather than a
 * list of cards with big text on them.
 *
 * Armed and disarmed differ by **weight, not by fill**: `wght` 260 against `wght` 120 on the same
 * ultra-condensed cut, solved from the render's measured stem-over-cap of 0.0639 and 0.0306. The
 * off state is a light numeral, not an outlined one.
 *
 * Every element of the time (hour, minutes, meridiem) carries the *same* tracking. See
 * [ClockFace.CONDENSED_TRACKING] for why that is one constant rather than solved per element.
 */
/**
 * The inset every edge of the tile shares: numeral ink, day letters, switch track alike.
 *
 * The render measured this twice and got the same answer both times: numeral ink 17.9 dp down a
 * 250 dp tile, and the switch's visible track 18.2 dp up from its bottom. It was a *fraction* of
 * the tile height while the tile had a fixed aspect; now the height is derived from the content it
 * has to be an absolute, or the two would chase each other.
 */
private const val CONTENT_INSET_DP = 18.1f

/**
 * From the top of the day row's box to the bottom of the switch you can *see*.
 *
 * `Switch` is 48 dp of touch target around a 32 dp track, centred, so the visible track starts 8 dp
 * down. The column's bottom padding gives the other 8 dp back, which is what lands the track on
 * [CONTENT_INSET_DP].
 */
private const val SWITCH_ROW_VISIBLE_DP = 40f
/** Measured: the minutes are three-quarters of the hour's cap height, cap-tops aligned. */
private const val MINUTE_CAP_FRACTION = 0.743f
/** Measured: the meridiem's cap is 0.145 of the hour's. */
private const val MERIDIEM_FRACTION = 0.145f
/** Derived, so the column closes on the hour's baseline: 1 − 0.743 − 0.145. */
private const val MERIDIEM_GAP_FRACTION = 1f - MINUTE_CAP_FRACTION - MERIDIEM_FRACTION
/**
 * The gap between the hour's and the minutes' boxes, as a fraction of the hour's cap.
 *
 * A fraction rather than the 8.3 dp it was measured at, because the cap is now solved per tile: a
 * fixed gap would be a different proportion of a 140 dp numeral than of a 170 dp one, and the fit
 * would drift between tiles.
 */
/**
 * What one step of [ClockFace.TRACKING_DELTA] is worth, measured in hour-caps.
 *
 * Tracking is in em and this gap is in caps, so the two only trade through the digit's own
 * ink-to-em ratio: a font size of `cap / DIGIT_EM` means `delta` em is `delta / DIGIT_EM` of a cap.
 * There are exactly two internal digit gaps in a time, one inside the hour and one inside the
 * minutes, so twice this comes out of the gap between them and the block's width is unchanged.
 */
private const val TRACKING_DELTA_AS_CAP = ClockFace.TRACKING_DELTA / ClockFace.DIGIT_EM
private const val GAP_FRACTION = 8.3f / 155f - 2f * TRACKING_DELTA_AS_CAP
/**
 * `Switch` reserves a 48 dp touch target around a 32 dp track, so its visible top is 8 dp below the
 * row's. Every vertical measurement here is of the switch you can *see*, so the row is placed 8 dp
 * higher than the number says.
 */
private const val SWITCH_TOUCH_INSET_DP = 8f
/** A little shorter than the switch's 32 dp track, because level with it reads as shouting. */
private const val DAY_CAP_DP = 23f
/** Fixed, so the block is one width whatever the repeat pattern and the switch never shifts. */
private const val DAY_BLOCK_DP = 91f
/** The constant slice of space between letters. The scale is derived from it, not tuned. */
private const val DAY_TRACKING_DP = 2.2f

@Composable
fun AlarmsScreen(
    alarms: List<Alarm>,
    weekStart: WeekStart,
    nowMinuteMillis: Long = System.currentTimeMillis(),
    suggestion: app.materialclock.core.HorizonSuggestion? = null,
    hiddenAlarmId: Long? = null,
    onToggle: (Long) -> Unit,
    onEdit: (Alarm) -> Unit,
    onEditWithOrigin: ((Alarm, TransitionOrigin?) -> Unit)? = null,
    onCreateAt: (java.time.LocalTime) -> Unit = {},
    onCreateSuggested: (java.time.LocalTime, String) -> Unit = { t, _ -> onCreateAt(t) },
    onDismissSuggestion: (String) -> Unit = {},
    onDelete: (Alarm) -> Unit,
    onSkip: (Long, Boolean) -> Unit,
    onDismissSnooze: (Long) -> Unit = {},
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    // The setting reaches all the way into the tile, not only into the editor. An app that starts
    // the week on Monday in the picker and on Sunday in the grid is worse than one with no setting.
    val order = remember(weekStart) { weekStart.order(systemFirstDay()) }
    val now = remember(nowMinuteMillis) {
        java.time.Instant.ofEpochMilli(nowMinuteMillis).atZone(java.time.ZoneId.systemDefault())
    }
    val openEdit: (Alarm, TransitionOrigin?) -> Unit = { alarm, origin ->
        if (onEditWithOrigin != null) onEditWithOrigin(alarm, origin) else onEdit(alarm)
    }
    if (alarms.isEmpty()) {
        Column(
            modifier.fillMaxSize().padding(contentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AlarmHorizon(
                alarms = alarms,
                now = now,
                suggestion = suggestion,
                onEditAlarm = { openEdit(it, null) },
                onCreateAt = onCreateAt,
                onCreateSuggested = onCreateSuggested,
                onSkipAlarm = { id -> onSkip(id, true) },
                onDismissSuggestion = onDismissSuggestion,
            )
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(88.dp).clip(MaterialShapes.Cookie12Sided.toShape()).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(36.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text("No alarms", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    val snoozedAlarms = remember(alarms, nowMinuteMillis) {
        alarms.filter { a ->
            val until = a.snoozedUntilMillis
            a.enabled && until != null && until > nowMinuteMillis
        }.sortedBy { it.snoozedUntilMillis }
    }
    val rows = remember(alarms) { pairUp(alarms) }
    val fitMetrics = rememberGridFitMetrics()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val noteLineHeightSp = MaterialTheme.typography.labelLarge.lineHeight
    val noteLineHeight = remember(noteLineHeightSp, density) {
        with(density) {
            if (noteLineHeightSp.isSp) noteLineHeightSp.toDp() else 20.dp
        }
    }
    var highlightedId by remember { mutableStateOf<Long?>(null) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp

        if (isLandscape) {
            val startPad = contentPadding.calculateLeftPadding(layoutDirection)
            val endPad = contentPadding.calculateRightPadding(layoutDirection)
            val topPad = contentPadding.calculateTopPadding()
            val bottomPad = contentPadding.calculateBottomPadding()
            val paneGap = 16.dp
            val innerWidth = (maxWidth - startPad - endPad - paneGap).coerceAtLeast(1.dp)
            val rightPaneWidth = (innerWidth * 0.56f).coerceAtLeast(1.dp)

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPad, end = endPad),
                horizontalArrangement = Arrangement.spacedBy(paneGap),
            ) {
                LazyColumn(
                    modifier = Modifier.weight(0.44f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(GRID_GAP),
                ) {
                    if (snoozedAlarms.isNotEmpty()) {
                        items(snoozedAlarms, key = { "snooze-${it.id}" }) { snoozed ->
                            SnoozedAlarmBanner(
                                alarm = snoozed,
                                onDismiss = { onDismissSnooze(snoozed.id) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    item(key = "horizon") {
                        AlarmHorizon(
                            alarms = alarms,
                            now = now,
                            suggestion = suggestion,
                            onEditAlarm = { openEdit(it, null) },
                            onCreateAt = onCreateAt,
                            onCreateSuggested = onCreateSuggested,
                            onSkipAlarm = { id -> onSkip(id, true) },
                            onDismissSuggestion = onDismissSuggestion,
                            onHighlightChange = { highlightedId = it },
                            compactHeight = true,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(0.56f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
                    verticalArrangement = Arrangement.spacedBy(GRID_GAP),
                ) {
                    items(rows, key = { row -> row.alarms.joinToString("-") { it.id.toString() } }) { row ->
                        TileRow(
                            row = row,
                            now = now,
                            rowWidth = rightPaneWidth,
                            fitMetrics = fitMetrics,
                            noteLineHeight = noteLineHeight,
                            modifier = Modifier.animateItem(),
                        ) { alarm, wide, targetWidth ->
                            AlarmTile(
                                alarm = alarm,
                                order = order,
                                now = now,
                                targetWidth = targetWidth,
                                fitMetrics = fitMetrics,
                                highlighted = highlightedId == alarm.id,
                                lifted = hiddenAlarmId == alarm.id,
                                onToggle = { onToggle(alarm.id) },
                                onEdit = { origin -> openEdit(alarm, origin) },
                                onDelete = { onDelete(alarm) },
                                onSkip = { skip -> onSkip(alarm.id, skip) },
                                wide = wide,
                            )
                        }
                    }
                }
            }
        } else {
            val rowWidth = (
                maxWidth -
                    contentPadding.calculateLeftPadding(layoutDirection) -
                    contentPadding.calculateRightPadding(layoutDirection)
                ).coerceAtLeast(1.dp)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(GRID_GAP),
            ) {
                if (snoozedAlarms.isNotEmpty()) {
                    items(snoozedAlarms, key = { "snooze-${it.id}" }) { snoozed ->
                        SnoozedAlarmBanner(
                            alarm = snoozed,
                            onDismiss = { onDismissSnooze(snoozed.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                item(key = "horizon") {
                    AlarmHorizon(
                        alarms = alarms,
                        now = now,
                        suggestion = suggestion,
                        onEditAlarm = { openEdit(it, null) },
                        onCreateAt = onCreateAt,
                        onCreateSuggested = onCreateSuggested,
                        onSkipAlarm = { id -> onSkip(id, true) },
                        onDismissSuggestion = onDismissSuggestion,
                        onHighlightChange = { highlightedId = it },
                        modifier = Modifier.animateItem(),
                    )
                }
                items(rows, key = { row -> row.alarms.joinToString("-") { it.id.toString() } }) { row ->
                    TileRow(
                        row = row,
                        now = now,
                        rowWidth = rowWidth,
                        fitMetrics = fitMetrics,
                        noteLineHeight = noteLineHeight,
                        modifier = Modifier.animateItem(),
                    ) { alarm, wide, targetWidth ->
                        AlarmTile(
                            alarm = alarm,
                            order = order,
                            now = now,
                            targetWidth = targetWidth,
                            fitMetrics = fitMetrics,
                            highlighted = highlightedId == alarm.id,
                            lifted = hiddenAlarmId == alarm.id,
                            onToggle = { onToggle(alarm.id) },
                            onEdit = { origin -> openEdit(alarm, origin) },
                            onDelete = { onDelete(alarm) },
                            onSkip = { skip -> onSkip(alarm.id, skip) },
                            wide = wide,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Calm Material 3 Expressive pill banner shown when an alarm is actively snoozed, giving the user
 * a 1-tap way to stop the pending snooze without toggling off a repeating schedule.
 */
@Composable
private fun SnoozedAlarmBanner(
    alarm: Alarm,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberHaptics()
    val untilMillis = alarm.snoozedUntilMillis ?: return
    val untilTime = remember(untilMillis) {
        java.time.Instant.ofEpochMilli(untilMillis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalTime()
    }
    val use24h = remember(context) { android.text.format.DateFormat.is24HourFormat(context) }
    val untilLabel = remember(untilTime, use24h) {
        if (use24h) {
            "%02d:%02d".format(untilTime.hour, untilTime.minute)
        } else {
            val h12 = (untilTime.hour % 12).takeIf { it != 0 } ?: 12
            val ap = if (untilTime.hour < 12) "AM" else "PM"
            "%d:%02d %s".format(h12, untilTime.minute, ap)
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Snooze,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = alarm.label.ifBlank { "Alarm snoozed" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Rings again at $untilLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    maxLines = 1,
                )
            }
            FilledTonalButton(
                onClick = {
                    haptics.play(Haptic.Confirm)
                    onDismiss()
                },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Dismiss", style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
    }
}

/**
 * Closed-form grid-wide proportion constants for [AlarmTile] numerals, measured once at
 * [REFERENCE_CAP_DP] and reused across every tile without per-tile or per-frame font measurements.
 */
private class TimeFit(val cap: Dp, val padStart: Dp, val padEnd: Dp)

private class GridFitMetrics(
    val k: Float,
    val lf: Float,
    val rf: Float,
) {
    fun solve(tileWidth: Dp, inset: Dp): TimeFit {
        val cap = ((tileWidth - inset * 2f) / (k - lf - rf)).coerceAtLeast(12.dp)
        val slack = tileWidth - cap * k
        val padStart = (slack + cap * (rf - lf)) / 2f
        return TimeFit(cap = cap, padStart = padStart, padEnd = slack - padStart)
    }
}

private fun tileInset(tileWidth: Dp): Dp = (tileWidth * 0.095f).coerceIn(12.dp, CONTENT_INSET_DP.dp)

private fun computeTileHeight(
    tileWidth: Dp,
    wide: Boolean,
    hasNote: Boolean,
    noteLineHeight: Dp,
    metrics: GridFitMetrics,
): Dp {
    val numeralWidth = if (wide) ((tileWidth - GRID_GAP) / 2f).coerceAtLeast(1.dp) else tileWidth
    val inset = tileInset(numeralWidth)
    val cap = metrics.solve(numeralWidth, inset).cap
    if (wide) return inset * 2 + cap
    val timeToDays = (cap * MERIDIEM_GAP_FRACTION - SWITCH_TOUCH_INSET_DP.dp).coerceAtLeast(8.dp)
    val noteExtra = if (hasNote) noteLineHeight else 0.dp
    return inset * 2 + cap + timeToDays + SWITCH_ROW_VISIBLE_DP.dp + noteExtra
}

@Composable
private fun rememberGridFitMetrics(): GridFitMetrics {
    val density = LocalDensity.current
    val ref = REFERENCE_CAP_DP.dp
    val hourStyle = remember {
        ClockFace.numerals(
            ref, ClockFace.CONDENSED, ClockFace.WEIGHT_ON,
            tabular = true, tracking = ClockFace.CONDENSED_TRACKING,
        )
    }
    val minuteStyle = remember {
        ClockFace.numerals(
            ref * MINUTE_CAP_FRACTION, ClockFace.CONDENSED, ClockFace.WEIGHT_ON,
            tabular = true, tracking = ClockFace.CONDENSED_TRACKING,
        )
    }
    val meridiemStyle = remember {
        ClockFace.capitals(
            ref * MERIDIEM_FRACTION, ClockFace.CONDENSED, tracking = ClockFace.CONDENSED_TRACKING,
        )
    }
    val h = rememberInkBounds("00", hourStyle)
    val m = rememberInkBounds("00", minuteStyle)
    val a = rememberInkBounds("AM", meridiemStyle)

    return remember(h, m, a, density) {
        with(density) {
            val trailing = if (m.advance >= a.advance) m else a
            val k = (h.advance + maxOf(m.advance, a.advance)).toDp() / ref + GAP_FRACTION
            val lf = h.left.toDp() / ref
            val rf = trailing.right.toDp() / ref
            GridFitMetrics(k = k, lf = lf, rf = rf)
        }
    }
}

/** The `wdth` that makes the meridiem as wide as the minutes, and the shift that squares them up. */
private class MeridiemFit(val width: Float, val offsetX: Dp)

private data class MeridiemCacheKey(
    val meridiem: String,
    val minutes: String,
    val bucketCapDp: Int,
    val weight: Int,
    val densityBits: Int,
)

private const val MAX_MERIDIEM_CACHE = 256

private val meridiemFitCache = object : LinkedHashMap<MeridiemCacheKey, MeridiemFit>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MeridiemCacheKey, MeridiemFit>?): Boolean =
        size > MAX_MERIDIEM_CACHE
}

/**
 * Stretches `AM`/`PM` on the **width axis** until its ink is exactly as wide as the minutes above
 * it, then nudges it so the two are concentric.
 *
 * Solved ONLY at the tile's settled [settledHourCap] (never on intermediate width-morph frames)
 * and memoized in a bounded process-wide LRU cache. Since `ClockFace.family` quantizes `wdth` to
 * integers across `25..151` (126 values), 8 bisection steps already converge to < 0.5 units.
 */
@Composable
private fun rememberMeridiemFit(
    meridiem: String,
    minutes: String,
    settledHourCap: Dp,
    weight: Int,
): MeridiemFit {
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val bucketCapDp = ((settledHourCap.value / 2f).toInt() * 2).coerceAtLeast(12)
    val key = MeridiemCacheKey(
        meridiem = meridiem,
        minutes = minutes,
        bucketCapDp = bucketCapDp,
        weight = weight,
        densityBits = density.density.toRawBits(),
    )
    return remember(key) {
        synchronized(meridiemFitCache) { meridiemFitCache[key] } ?: run {
            val bucketCap = bucketCapDp.dp
            val minuteInk = inkBounds(
                resolver, density, minutes,
                ClockFace.numerals(
                    bucketCap * MINUTE_CAP_FRACTION, ClockFace.CONDENSED, weight,
                    tracking = ClockFace.CONDENSED_TRACKING,
                ),
            )
            val cap = bucketCap * MERIDIEM_FRACTION
            fun measure(w: Float) = inkBounds(
                resolver, density, meridiem,
                ClockFace.capitals(cap, w, tracking = ClockFace.CONDENSED_TRACKING),
            )

            var lo = ClockFace.CONDENSED
            var hi = 151f
            repeat(8) {
                val mid = (lo + hi) / 2f
                if (measure(mid).width < minuteInk.width) lo = mid else hi = mid
            }
            val width = (lo + hi) / 2f
            val fitted = measure(width)
            val boxOffset = (fitted.advance - minuteInk.advance) / 2f
            val minuteMid = minuteInk.left + minuteInk.width / 2f
            val meridiemMid = fitted.left + fitted.width / 2f
            val result = MeridiemFit(width, with(density) { (boxOffset + minuteMid - meridiemMid).toDp() })
            synchronized(meridiemFitCache) { meridiemFitCache[key] = result }
            result
        }
    }
}

/** Any size would do; widths are linear in the cap, so this only sets the measurement's precision. */
private const val REFERENCE_CAP_DP = 120f

/**
 * Renders the tile's numerals once at [settledFit] (zero font/glyph churn during width animations)
 * and smoothly scales them on the GPU to match the tile's live width in the layout phase.
 * When the spring settles (`liveWidth == settledWidth`), `scale == 1f` for native pixel sharpness.
 */
@Composable
private fun ScalingNumeralBlock(
    settledWidth: Dp,
    settledFit: TimeFit,
    fitMetrics: GridFitMetrics,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val settledWidthPx = settledWidth.roundToPx().coerceAtLeast(1)
        val placeable = measurables.first().measure(Constraints.fixedWidth(settledWidthPx))
        val liveWidthPx = if (constraints.hasBoundedWidth) constraints.maxWidth else settledWidthPx
        val liveWidthDp = liveWidthPx.toDp()
        val liveFit = fitMetrics.solve(liveWidthDp, tileInset(liveWidthDp))
        val scale = (liveFit.cap.value / settledFit.cap.value).coerceIn(0.45f, 1.85f)
        val reportedHeight = liveFit.cap.roundToPx().coerceAtLeast(1)
        layout(liveWidthPx, reportedHeight) {
            val x = (liveWidthPx - placeable.width) / 2
            if (kotlin.math.abs(scale - 1f) < 0.002f) {
                placeable.place(x, 0)
            } else {
                placeable.placeWithLayer(x, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
            }
        }
    }
}

@Composable
private fun AlarmTile(
    alarm: Alarm,
    order: List<DayOfWeek>,
    now: ZonedDateTime,
    targetWidth: Dp,
    fitMetrics: GridFitMetrics,
    highlighted: Boolean = false,
    lifted: Boolean = false,
    onToggle: () -> Unit,
    onEdit: (TransitionOrigin?) -> Unit,
    onDelete: () -> Unit,
    onSkip: (Boolean) -> Unit,
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val armed = alarm.enabled
    val skipping = alarm.skipping(now)
    val note = alarm.note(now)
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    var tileBounds by remember { mutableStateOf<Rect?>(null) }
    val container by animateColorAsState(
        if (armed) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tileFill",
    )
    val ink by animateColorAsState(
        if (armed) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "tileInk",
    )
    val corner by androidx.compose.animation.core.animateDpAsState(
        if (armed) 28.dp else 24.dp,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tileCorner",
    )
    val highlightBorder by animateColorAsState(
        if (highlighted) MaterialTheme.colorScheme.tertiary else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "tileHighlight",
    )
    // arming pops the tile up for a beat; disarming lets it settle back a touch
    val pop = remember { Animatable(1f) }
    var lastArmed by remember { mutableStateOf(armed) }
    LaunchedEffect(armed) {
        if (armed != lastArmed) {
            pop.animateTo(if (armed) 1.05f else 0.97f, spring(stiffness = Spring.StiffnessHigh))
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow))
        }
        lastArmed = armed
    }
    val weight = if (armed) ClockFace.WEIGHT_ON else ClockFace.WEIGHT_OFF

    val hour12 = (alarm.time.hour % 12).takeIf { it != 0 } ?: 12
    val meridiem = if (alarm.time.hour < 12) "AM" else "PM"
    val minutesText = "%02d".format(alarm.time.minute)

    val settledTileWidth = if (wide) ((targetWidth - GRID_GAP) / 2f).coerceAtLeast(1.dp) else targetWidth
    val inset = tileInset(settledTileWidth)
    val settledFit = remember(fitMetrics, settledTileWidth, inset) {
        fitMetrics.solve(settledTileWidth, inset)
    }
    val settledCap = settledFit.cap
    val meridiemFit = rememberMeridiemFit(meridiem, minutesText, settledCap, weight)
    val timeToDays = (settledCap * MERIDIEM_GAP_FRACTION - SWITCH_TOUCH_INSET_DP.dp).coerceAtLeast(8.dp)

    // Smoothly bloom card details back in on Edit Alarm touchdown so numerals, days, label, and
    // switch emerge gracefully inside the landed card instead of popping in on a single frame.
    val contentReveal = remember { Animatable(if (lifted) 0f else 1f) }
    LaunchedEffect(lifted) {
        if (lifted) {
            contentReveal.snapTo(0f)
        } else if (contentReveal.value < 1f) {
            contentReveal.animateTo(
                1f,
                tween(durationMillis = 180, easing = FastOutSlowInEasing),
            )
        }
    }

    val tileShape = RoundedCornerShape(corner)
    Surface(
        color = container,
        shape = tileShape,
        border = if (highlightBorder.alpha > 0.01f) androidx.compose.foundation.BorderStroke(2.dp, highlightBorder) else null,
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords -> if (!lifted) tileBounds = coords.boundsInRoot() }
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = if (lifted) 0f else 1f
            }
            .pressScale(press)
            .clip(tileShape)
            .combinedClickable(
                interactionSource = press,
                indication = LocalIndication.current,
                hapticFeedbackEnabled = false,
                onLongClick = { haptics.play(Haptic.Hold); menu = true },
                onLongClickLabel = "Delete",
                onClick = {
                    onEdit(tileBounds?.let { TransitionOrigin(it, cornerRadius = corner, containerColor = container) })
                },
            )
            // One announcement for the whole tile. Otherwise a screen reader finds a bare Switch
            // beside a time it reads out digit by digit, and seven unlabelled day letters.
            .clearAndSetSemantics {
                contentDescription = buildString {
                    append("%d:%02d %s".format(hour12, alarm.time.minute, meridiem))
                    if (alarm.label.isNotBlank()) append(", ${alarm.label}")
                    append(", ${alarm.repeatLabel()}")
                    append(if (armed) ", on" else ", off")
                    append(", double tap to edit")
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val r = contentReveal.value
                    alpha = r
                    val s = lerp(0.94f, 1f, r)
                    scaleX = s
                    scaleY = s
                },
        ) {
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                    onClick = { menu = false; onDelete() },
                )
                if (armed) {
                    DropdownMenuItem(
                        text = { Text(if (skipping != null) "Don't skip" else "Skip next") },
                        leadingIcon = { Icon(if (skipping != null) Icons.Outlined.Alarm else Icons.Outlined.AlarmOff, null) },
                        onClick = {
                            menu = false
                            haptics.play(if (skipping != null) Haptic.ToggleOn else Haptic.ToggleOff)
                            onSkip(skipping == null)
                        },
                    )
                }
            }
            val numerals: @Composable (Modifier) -> Unit = { m ->
                ScalingNumeralBlock(
                    settledWidth = settledTileWidth,
                    settledFit = settledFit,
                    fitMetrics = fitMetrics,
                    modifier = m,
                ) {
                    Row(
                        // Centred on the **advance box**, plus one grid-wide ink trim, so every tile's
                        // block moves by the same amount.
                        modifier = Modifier.padding(
                            start = settledFit.padStart.coerceAtLeast(0.dp),
                            end = settledFit.padEnd.coerceAtLeast(0.dp),
                        ),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Numerals(
                            text = "%02d".format(hour12),
                            capHeight = settledCap,
                            color = ink,
                            width = ClockFace.CONDENSED,
                            weight = weight,
                            tracking = ClockFace.CONDENSED_TRACKING,
                        )
                        Spacer(Modifier.width(settledCap * GAP_FRACTION))
                        // minutes + gap + meridiem sum to the hour's cap, so AM lands on its baseline
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Numerals(
                                text = minutesText,
                                capHeight = settledCap * MINUTE_CAP_FRACTION,
                                color = ink,
                                width = ClockFace.CONDENSED,
                                weight = weight,
                                tracking = ClockFace.CONDENSED_TRACKING,
                            )
                            Spacer(Modifier.height(settledCap * MERIDIEM_GAP_FRACTION))
                            CapText(
                                text = meridiem,
                                capHeight = settledCap * MERIDIEM_FRACTION,
                                color = ink,
                                width = meridiemFit.width,
                                tracking = ClockFace.CONDENSED_TRACKING,
                                modifier = Modifier.offset(x = meridiemFit.offsetX),
                            )
                        }
                    }
                }
            }
            val toggle: @Composable (Modifier) -> Unit = { m ->
                Switch(
                    checked = armed,
                    onCheckedChange = { onToggle() },
                    modifier = m,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = container,
                        checkedTrackColor = ink,
                        checkedBorderColor = Color.Transparent,
                        uncheckedThumbColor = ink,
                        uncheckedTrackColor = Color.Transparent,
                        uncheckedBorderColor = ink,
                    ),
                )
            }
            val dayStyle = MaterialTheme.typography.titleMediumEmphasized
            if (wide) {
                // Corners, not a centred blob: clock top-left, switch top-right, days bottom-right
                // on the meridiem's line. The width goes to air, the words never truncate.
                Row(Modifier.fillMaxSize().padding(top = inset, bottom = inset, end = inset)) {
                    numerals(Modifier.width(settledTileWidth))
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        toggle(Modifier.offset(y = -SWITCH_TOUCH_INSET_DP.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            if (note != null) {
                                Text(
                                    note,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ink.copy(alpha = 0.8f),
                                    maxLines = 2,
                                    textAlign = TextAlign.End,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                            }
                            if (alarm.hasLetters()) {
                                DayLetters(alarm, order, ink)
                            } else {
                                Text(alarm.dayWord(now), style = dayStyle, color = ink, maxLines = 1)
                            }
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = inset, bottom = (inset - SWITCH_TOUCH_INSET_DP.dp).coerceAtLeast(6.dp)),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    numerals(Modifier.fillMaxWidth())
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(timeToDays.coerceAtMost(8.dp)))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = inset),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (alarm.hasLetters()) {
                                DayLetters(
                                    alarm = alarm,
                                    order = order,
                                    ink = ink,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                            } else {
                                Text(
                                    alarm.dayWord(now),
                                    style = dayStyle,
                                    color = ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = dayStyle.fontSize),
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                            }
                            toggle(Modifier)
                        }
                        if (note != null) {
                            Text(
                                note,
                                style = MaterialTheme.typography.labelLarge,
                                color = ink.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = inset),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayLetters(
    alarm: Alarm,
    order: List<DayOfWeek>,
    ink: Color,
    modifier: Modifier = Modifier,
    targetWidth: Dp = DAY_BLOCK_DP.dp,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val bold = remember { ClockFace.capitals(DAY_CAP_DP.dp, ClockFace.CONDENSED, weight = DAY_WEIGHT_ON) }
    val light = remember { ClockFace.capitals(DAY_CAP_DP.dp, ClockFace.CONDENSED, weight = DAY_WEIGHT_OFF) }

    // Tracking in em, so it rides the type size the way the rest of the face's tracking does.
    val style = remember(bold, density.fontScale) {
        bold.copy(
            fontSize = (bold.fontSize.value / density.fontScale).sp,
            letterSpacing = (DAY_TRACKING_DP / bold.fontSize.value).em,
        )
    }

    // Colorless AnnotatedString for measurement so animating `ink` never invalidates `measurer.measure`.
    val measureText = remember(alarm.days, alarm.isOneShot, order, bold, light) {
        buildAnnotatedString {
            order.forEach { day ->
                val on = !alarm.isOneShot && day in alarm.days
                withStyle(
                    SpanStyle(
                        fontFamily = (if (on) bold else light).fontFamily,
                        fontWeight = if (on) bold.fontWeight else light.fontWeight,
                        fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None,
                    ),
                ) {
                    append(day.name.take(1))
                }
            }
        }
    }
    val measuredLayout = remember(measureText, style) { measurer.measure(measureText, style) }

    val coloredText = remember(alarm.days, alarm.isOneShot, order, ink, bold, light) {
        buildAnnotatedString {
            order.forEach { day ->
                val on = !alarm.isOneShot && day in alarm.days
                withStyle(
                    SpanStyle(
                        // Weight is the state here too, matching the numerals above.
                        fontFamily = (if (on) bold else light).fontFamily,
                        fontWeight = if (on) bold.fontWeight else light.fontWeight,
                        fontSynthesis = androidx.compose.ui.text.font.FontSynthesis.None,
                        color = if (on) ink else ink.copy(alpha = 0.30f),
                    ),
                ) {
                    append(day.name.take(1))
                }
            }
        }
    }

    StretchedCapsFit(
        text = coloredText,
        style = style,
        capHeight = DAY_CAP_DP.dp,
        maxTargetWidth = targetWidth,
        firstBaselinePx = measuredLayout.firstBaseline,
        measuredWidthPx = measuredLayout.size.width.coerceAtLeast(1),
        modifier = modifier,
    )
}

/** Weight is the state, the same way it is on the numerals above. Not a second colour ramp. */
private val GRID_GAP = 12.dp

private class AlarmRow(val alarms: List<Alarm>)

private fun Alarm.hasLetters() = !isOneShot && days.size != 7 && days != Alarm.WEEKDAYS && days != Alarm.WEEKENDS

private fun Alarm.isHeavy(now: ZonedDateTime) = hasLetters() || note(now) != null

private fun Alarm.minComfortDp(now: ZonedDateTime): Float = when {
    hasLetters() -> 162f
    enabled || dayWord(now).length >= 6 -> 156f
    else -> 126f
}

/**
 * Smart staggered column split for a 2-alarm row:
 * - Lets compact/disarmed tiles shrink cleanly beside a heavy (7-day or labeled) tile when screen
 *   width allows, keeping the asymmetrical editorial rhythm.
 * - Turning a compact tile ON smoothly expands it (and clamps to [minComfortDp]) so active words
 *   like `"Tomorrow"` and armed numerals always fit without clipping.
 */
internal fun computeStaggeredFirstFraction(
    a: Alarm,
    b: Alarm,
    now: ZonedDateTime,
    roomDp: Float,
): Float {
    val safeRoom = roomDp.coerceAtLeast(1f)
    val heavyA = a.isHeavy(now)
    val heavyB = b.isHeavy(now)

    val raw = when {
        heavyA && !heavyB -> if (b.enabled) 0.56f else 0.62f
        heavyB && !heavyA -> if (a.enabled) 0.44f else 0.38f
        !heavyA && !heavyB && a.enabled != b.enabled -> if (a.enabled) 0.56f else 0.44f
        heavyA && heavyB && a.enabled != b.enabled -> if (a.enabled) 0.54f else 0.46f
        else -> 0.50f
    }

    val minA = (a.minComfortDp(now) / safeRoom).coerceIn(0.36f, 0.50f)
    val minB = (b.minComfortDp(now) / safeRoom).coerceIn(0.36f, 0.50f)
    val maxA = (1f - minB).coerceAtLeast(minA)
    return raw.coerceIn(minA, maxA)
}

/** Alarms in time order, paired into 2-column smart rows (with an odd trailing alarm spanning full width). */
private fun pairUp(alarms: List<Alarm>): List<AlarmRow> =
    alarms.chunked(2).map(::AlarmRow)

/** The days in a word, for a tile that doesn't spell them out: "Every day", "Tomorrow". */
private fun Alarm.dayWord(now: ZonedDateTime): String = when {
    isOneShot && enabled -> nextFire(now)?.let { dayWord(it.toLocalDate(), now.toLocalDate()).replaceFirstChar(Char::uppercase) } ?: "Once"
    isOneShot -> "Once"
    else -> repeatLabel()
}

/**
 * Single-pass, zero-subcomposition row layout for 1 or 2 alarm tiles.
 *
 * Reads the animated split fraction exclusively inside the `Layout` measure block so toggling an
 * alarm never recomposes `TileRow`, sibling `AlarmTile`s, or any `TextMeasurer` / font lookup
 * during the spring glide.
 */
@Composable
private fun TileRow(
    row: AlarmRow,
    now: ZonedDateTime,
    rowWidth: Dp,
    fitMetrics: GridFitMetrics,
    noteLineHeight: Dp,
    modifier: Modifier,
    tile: @Composable (Alarm, Boolean, Dp) -> Unit,
) {
    val wide = row.alarms.size == 1
    val roomDp = (rowWidth - GRID_GAP * (row.alarms.size - 1)).coerceAtLeast(1.dp)
    val targetFirst = if (row.alarms.size == 2) {
        computeStaggeredFirstFraction(row.alarms[0], row.alarms[1], now, roomDp.value)
    } else {
        1f
    }
    val targetWidths = remember(row.alarms.size, roomDp, targetFirst) {
        if (row.alarms.size == 2) {
            val w0 = roomDp * targetFirst
            listOf(w0, (roomDp - w0).coerceAtLeast(1.dp))
        } else {
            listOf(roomDp)
        }
    }
    val firstFractionState: State<Float> = androidx.compose.animation.core.animateFloatAsState(
        targetValue = targetFirst,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "rowStagger",
    )
    val hasNotes = remember(row.alarms, now) { row.alarms.map { it.note(now) != null } }

    Layout(
        content = {
            row.alarms.forEachIndexed { idx, alarm ->
                tile(alarm, wide, targetWidths[idx])
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val gapPx = GRID_GAP.roundToPx()
        val roomPx = (constraints.maxWidth - gapPx * (measurables.size - 1)).coerceAtLeast(1)
        val fraction = firstFractionState.value
        val widthsPx = if (measurables.size == 2) {
            val w0 = (roomPx * fraction).toInt().coerceIn(1, (roomPx - 1).coerceAtLeast(1))
            listOf(w0, roomPx - w0)
        } else {
            listOf(roomPx)
        }
        var maxHeightPx = 1
        for (i in widthsPx.indices) {
            val tileH = computeTileHeight(
                tileWidth = widthsPx[i].toDp(),
                wide = wide,
                hasNote = hasNotes.getOrElse(i) { false },
                noteLineHeight = noteLineHeight,
                metrics = fitMetrics,
            ).roundToPx()
            if (tileH > maxHeightPx) maxHeightPx = tileH
        }
        val placeables = measurables.mapIndexed { i, measurable ->
            measurable.measure(Constraints.fixed(widthsPx[i], maxHeightPx))
        }
        layout(constraints.maxWidth, maxHeightPx) {
            var x = 0
            placeables.forEachIndexed { i, p ->
                p.place(x, 0)
                x += widthsPx[i] + gapPx
            }
        }
    }
}

/** One quiet line at most: what's skipped, then the label. A tile with one is laid out wide. */
private fun Alarm.note(now: ZonedDateTime): String? = listOfNotNull(
    skipping(now)?.let { "Skips ${dayWord(it.toLocalDate(), now.toLocalDate())}" },
    label.takeIf { it.isNotBlank() },
).joinToString(" · ").takeIf { it.isNotEmpty() }

/** "today", "tomorrow", or the weekday, for the skip line. */
private fun dayWord(day: java.time.LocalDate, today: java.time.LocalDate): String = when (day) {
    today -> "today"
    today.plusDays(1) -> "tomorrow"
    else -> day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
}

private const val DAY_WEIGHT_ON = 700
private const val DAY_WEIGHT_OFF = 400
