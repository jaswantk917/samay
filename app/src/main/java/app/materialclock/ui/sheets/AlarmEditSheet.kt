package app.materialclock.ui.sheets

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.outlined.AlarmOff
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import kotlinx.coroutines.flow.drop
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimePickerSelectionMode
import androidx.compose.material3.TimePickerState
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.materialclock.core.Alarm
import app.materialclock.core.humanUntil
import app.materialclock.data.WeekStart
import app.materialclock.data.order
import app.materialclock.ui.theme.Numerals
import app.materialclock.ui.util.SecondaryPageTopBar
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/**
 * Full-screen Material 3 Expressive alarm add/edit secondary page.
 *
 * A new alarm arrives as an [Alarm] with `id == 0`, which the view model reads as "insert".
 * Closing with the top-left close button or Predictive Back safely discards without
 * accidentally enabling an off alarm; Save commits and morphs back into the grid.
 */
@Composable
fun AlarmEditSheet(
    initial: Alarm,
    weekStart: WeekStart,
    showSwipeHint: Boolean = false,
    onNumberSwiped: () -> Unit = {},
    onDismiss: () -> Unit,
    /** The edited alarm, and whether its next ring should be skipped. */
    onSave: (Alarm, Boolean) -> Unit,
    onDelete: ((Long) -> Unit)?,
) {
    val context = LocalContext.current

    var label by rememberSaveable(initial.id) { mutableStateOf(initial.label) }
    var days by remember(initial.id) { mutableStateOf(initial.days) }
    var vibrate by rememberSaveable(initial.id) { mutableStateOf(initial.vibrate) }
    var soundUri by rememberSaveable(initial.id) { mutableStateOf(initial.soundUri) }
    var skip by remember(initial.id) { mutableStateOf(initial.skipping(ZonedDateTime.now()) != null) }

    val timeState = rememberTimePickerState(
        initialHour = initial.time.hour,
        initialMinute = initial.time.minute,
        // The system's own 12/24 preference, not the app's world-clock one: that setting belongs to
        // another tab, and a picker disagreeing with every other picker on the phone is a bug.
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )
    val haptics = rememberHaptics()
    // the dial's texture: a tick each time the hour or minute under the finger changes
    LaunchedEffect(timeState) {
        snapshotFlow { timeState.hour to timeState.minute }.drop(1).collect { haptics.play(Haptic.Segment) }
    }

    fun edited() = initial.copy(
        time = LocalTime.of(timeState.hour, timeState.minute),
        label = label.trim(),
        days = days,
        enabled = true,
        vibrate = vibrate,
        soundUri = soundUri,
    )

    fun commitAndClose() {
        onSave(edited(), skip && days.isNotEmpty())
        onDismiss()
    }

    val ringtonePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            // A null pick is "Silent", which is a legitimate choice and must be distinguishable
            // from "unset". Storing the literal string keeps that difference in one nullable field.
            soundUri = picked?.toString() ?: SILENT
        }
    }

    val now = ZonedDateTime.now()
    val previewAlarm = remember(timeState.hour, timeState.minute, days, skip) {
        val base = initial.copy(
            time = LocalTime.of(timeState.hour, timeState.minute),
            days = days,
            enabled = true,
            snoozedUntilMillis = null,
            skippedAtMillis = null,
        )
        if (skip && days.isNotEmpty()) base.withSkip(true, now) else base
    }
    val countdownSubtitle = remember(previewAlarm) {
        previewAlarm.nextFire(now)?.let { "Rings in ${humanUntil(now, it)}" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        SecondaryPageTopBar(
            title = if (initial.id == 0L) "New alarm" else "Edit alarm",
            subtitle = countdownSubtitle,
            navIcon = Icons.Rounded.Close,
            navDescription = "Cancel",
            horizontalPadding = EDGE,
            onNavigateUp = onDismiss,
            trailing = {
                if (onDelete != null) {
                    FilledTonalIconButton(
                        onClick = {
                            haptics.play(Haptic.Delete)
                            onDelete(initial.id)
                            onDismiss()
                        },
                        shapes = IconButtonDefaults.shapes(
                            shape = CircleShape,
                            pressedShape = RoundedCornerShape(14.dp),
                        ),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete alarm")
                    }
                }
            },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 12.dp, bottom = 20.dp),
        ) {
            WideTimeField(
                state = timeState,
                showSwipeHint = showSwipeHint,
                onNumberSwiped = onNumberSwiped,
            )

            Spacer(Modifier.height(14.dp))
            PillDial(
                state = timeState,
                modifier = Modifier.padding(horizontal = EDGE),
                onHourPicked = { timeState.selection = TimePickerSelectionMode.Minute },
            )

            Spacer(Modifier.height(22.dp))
            SettingsGroup(modifier = Modifier.padding(horizontal = EDGE)) {
                SettingsCard(position = CardPosition.TOP) {
                    DayToggles(
                        order = weekStart.order(systemFirstDay()),
                        selected = days,
                        onToggle = { d -> days = if (d in days) days - d else days + d },
                    )
                }

                AlarmLabelRow(
                    value = label,
                    onValueChange = { label = it },
                    position = CardPosition.MIDDLE,
                )

                SettingsActionRow(
                    icon = Icons.Outlined.MusicNote,
                    title = "Sound",
                    trailingText = ringtoneName(soundUri),
                    position = CardPosition.MIDDLE,
                    onClick = {
                        ringtonePicker.launch(
                            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alarm sound")
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                                .putExtra(
                                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                    soundUri?.takeIf { it != SILENT }?.let(Uri::parse),
                                )
                        )
                    },
                )

                SettingsSwitchRow(
                    icon = Icons.Outlined.Vibration,
                    title = "Vibrate",
                    checked = vibrate,
                    position = if (days.isNotEmpty()) CardPosition.MIDDLE else CardPosition.BOTTOM,
                    onChange = { vibrate = it },
                )

                AnimatedVisibility(
                    visible = days.isNotEmpty(),
                    enter = expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
                ) {
                    val nextRing = edited().copy(skippedAtMillis = null).nextFire(now)
                    val skipTitle = nextRing?.let {
                        "Skip ${it.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}"
                    } ?: "Skip next"
                    SettingsSwitchRow(
                        icon = Icons.Outlined.AlarmOff,
                        title = skipTitle,
                        checked = skip,
                        position = CardPosition.BOTTOM,
                        onChange = { skip = it },
                    )
                }
            }
        }

        Button(
            onClick = { haptics.play(Haptic.Confirm); commitAndClose() },
            shape = CircleShape,
            contentPadding = PaddingValues(horizontal = 24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EDGE)
                .padding(top = 8.dp, bottom = 16.dp)
                .height(ROW_H),
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Save", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun AlarmLabelRow(
    value: String,
    onValueChange: (String) -> Unit,
    position: CardPosition,
) {
    SettingsCard(position = position) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(
                        if (value.isNotBlank()) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = null,
                    tint = if (value.isNotBlank()) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = "Add label",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear label",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Hour and minute as two pills that **hug their digits**.
 *
 * The library's selector is a fixed 96 x 80 dp box, which is portrait, and portrait is the wrong
 * proportion for numerals that are half again as wide as they are tall. These are built from
 * [Numerals], whose box *is* its ink, so the pill is exactly the digits plus a constant padding:
 * short because the cap height is 30 dp, wide because `wdth` 151 makes each digit 1.55 x that.
 * Nothing is guessed and nothing is left over.
 *
 * Tapping a pill sets `TimePickerState.selection`, which is the same public property the library's
 * own display writes, so the dial follows without any wiring between them.
 */
@Composable
private fun WideTimeField(
    state: TimePickerState,
    showSwipeHint: Boolean = false,
    onNumberSwiped: () -> Unit = {},
) {
    val hour = if (state.is24hour) state.hour else ((state.hour % 12).takeIf { it != 0 } ?: 12)
    val onHour = state.selection == TimePickerSelectionMode.Hour

    Row(
        Modifier.fillMaxWidth().padding(horizontal = EDGE),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FieldPill(
            text = "%02d".format(hour),
            valueForDirection = state.hour,
            selected = onHour,
            stepPxDp = 24f,
            showSwipeHint = showSwipeHint && onHour,
            onUserDrag = onNumberSwiped,
            onClick = { state.selection = TimePickerSelectionMode.Hour },
            onStep = { delta ->
                state.selection = TimePickerSelectionMode.Hour
                state.hour = (state.hour + delta).mod(24)
            },
        )
        Text(
            ":",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        FieldPill(
            text = "%02d".format(state.minute),
            valueForDirection = state.minute,
            selected = !onHour,
            stepPxDp = 16f,
            showSwipeHint = showSwipeHint && !onHour,
            onUserDrag = onNumberSwiped,
            onClick = { state.selection = TimePickerSelectionMode.Minute },
            onStep = { delta ->
                state.selection = TimePickerSelectionMode.Minute
                state.minute = (state.minute + delta).mod(60)
            },
        )
        if (!state.is24hour) {
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(MERIDIEM_GAP)) {
                MeridiemChip("AM", state.hour < 12) { if (state.hour >= 12) state.hour -= 12 }
                MeridiemChip("PM", state.hour >= 12) { if (state.hour < 12) state.hour += 12 }
            }
        }
    }
}

/**
 * Hour or minute pill: tap to focus the dial, or drag vertically directly over the numerals to
 * roll the value up/down one unit at a time without leaving the pill. Hairline top/bottom
 * micro-chevrons and a one-time self-erasing kinetic nudge teach scrubbing without text.
 */
@Composable
private fun FieldPill(
    text: String,
    valueForDirection: Int,
    selected: Boolean,
    stepPxDp: Float,
    showSwipeHint: Boolean = false,
    onUserDrag: () -> Unit = {},
    onClick: () -> Unit,
    onStep: (Int) -> Unit,
) {
    val haptics = rememberHaptics()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val onStepState by rememberUpdatedState(onStep)
    val onUserDragState by rememberUpdatedState(onUserDrag)
    val prevVal = remember { mutableStateOf(valueForDirection) }
    val increasing = valueForDirection >= prevVal.value
    LaunchedEffect(valueForDirection) { prevVal.value = valueForDirection }

    var dragging by remember { mutableStateOf(false) }
    val nudgeY = remember { androidx.compose.animation.core.Animatable(0f) }
    var hintedThisSession by remember { mutableStateOf(false) }

    LaunchedEffect(showSwipeHint) {
        if (showSwipeHint && !hintedThisSession) {
            hintedThisSession = true
            kotlinx.coroutines.delay(400L)
            if (!dragging) {
                val upPx = with(density) { -6.dp.toPx() }
                val downPx = with(density) { 3.5.dp.toPx() }
                nudgeY.animateTo(
                    upPx,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.72f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                    ),
                )
                nudgeY.animateTo(
                    downPx,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.75f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                    ),
                )
                nudgeY.animateTo(
                    0f,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.65f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
                    ),
                )
            }
        }
    }

    val fill by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "fieldFill",
    )
    val ink by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "fieldInk",
    )
    val chevAlpha by androidx.compose.animation.core.animateFloatAsState(
        when {
            dragging -> 0.72f
            selected -> 0.36f
            else -> 0.16f
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "fieldChevAlpha",
    )
    Surface(
        color = fill,
        shape = CircleShape,
        interactionSource = press,
        modifier = Modifier
            .pressScale(press)
            .pointerInput(stepPxDp) {
                val stepPx = stepPxDp.dp.toPx()
                var accum = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        accum = 0f
                        dragging = true
                        onUserDragState()
                    },
                    onDragEnd = {
                        accum = 0f
                        dragging = false
                    },
                    onDragCancel = {
                        accum = 0f
                        dragging = false
                    },
                ) { change, dragAmount ->
                    change.consume()
                    // Dragging upward rolls higher numbers into view (+1); dragging downward lowers (-1).
                    accum -= dragAmount
                    while (accum >= stepPx) {
                        accum -= stepPx
                        onStepState(1)
                    }
                    while (accum <= -stepPx) {
                        accum += stepPx
                        onStepState(-1)
                    }
                }
            },
        onClick = { if (!selected) haptics.play(Haptic.Tap); onClick() },
    ) {
        Box(
            modifier = Modifier.drawWithContent {
                drawContent()
                val cx = size.width / 2f
                val hw = 4.5.dp.toPx()
                val hhPx = 2.4.dp.toPx()
                val stroke = 1.4.dp.toPx()
                val topY = 5.5.dp.toPx()
                val botY = size.height - 5.5.dp.toPx()
                val c = ink.copy(alpha = chevAlpha)
                drawLine(c, Offset(cx - hw, topY + hhPx), Offset(cx, topY), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx, topY), Offset(cx + hw, topY + hhPx), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx - hw, botY - hhPx), Offset(cx, botY), stroke, StrokeCap.Round)
                drawLine(c, Offset(cx, botY), Offset(cx + hw, botY - hhPx), stroke, StrokeCap.Round)
            },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier
                    .padding(horizontal = 18.dp, vertical = FIELD_PAD_V)
                    .graphicsLayer { translationY = nudgeY.value },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                text.forEachIndexed { idx, ch ->
                    AnimatedContent(
                        targetState = ch,
                        transitionSpec = {
                            val dir = if (increasing) 1 else -1
                            (slideInVertically(
                                androidx.compose.animation.core.spring(
                                    dampingRatio = 0.72f,
                                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
                                ),
                            ) { dir * it / 2 } + fadeIn(androidx.compose.animation.core.tween(80)))
                                .togetherWith(
                                    slideOutVertically { -dir * it / 2 } +
                                        fadeOut(androidx.compose.animation.core.tween(60)),
                                )
                                .using(SizeTransform(clip = false))
                        },
                        label = "fieldDigit$idx",
                    ) { digit ->
                        Numerals(
                            text = digit.toString(),
                            capHeight = FIELD_CAP,
                            color = ink,
                            width = 142f,
                            weight = 460,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MeridiemChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val fill by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "meridiemFill",
    )
    val ink by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "meridiemInk",
    )
    Surface(
        modifier = Modifier.height(MERIDIEM_CHIP_H).pressScale(press),
        color = fill,
        contentColor = ink,
        shape = CircleShape,
        interactionSource = press,
        onClick = { if (!selected) haptics.play(Haptic.Segment); onClick() },
    ) {
        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLargeEmphasized,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** One inset for every row on the page, so top bar, dial, cards, and Save align on exact rails. */
private val EDGE = 20.dp
private val ROW_H = 56.dp
private val FIELD_CAP = 30.dp
private val FIELD_PAD_V = 14.dp
/** The digits' ink plus its padding: [FieldPill]'s height, and the one the meridiem must match. */
private val FIELD_PILL_H = FIELD_CAP + FIELD_PAD_V * 2
private val MERIDIEM_GAP = 4.dp
private val MERIDIEM_CHIP_H = (FIELD_PILL_H - MERIDIEM_GAP) / 2


/**
 * Digits wider than they are tall.
 *
 * `wdth` 151 is the top of Google Sans Flex's width axis. Paired with a cap height well under the
 * advance it produces numerals that read as *set into* a wide pill rather than dropped into one.
 * That is the opposite of the ultra-condensed 25 the alarm grid uses, and deliberately so: the
 * grid is a wall of numerals and this is one field.
 */


/** The literal stored for a deliberately silent alarm, as distinct from "never chose one". */
const val SILENT = "silent"

/**
 * How much of the screen a sheet may take.
 *
 * The remainder is what makes it legible as a sheet rather than a screen: you can see what you came
 * from, and dragging down is obviously the way back.
 */
const val SHEET_MAX_FRACTION = 0.88f

@Composable
private fun ringtoneName(uri: String?): String {
    val context = LocalContext.current
    return remember(uri) {
        when {
            uri == null -> "Default"
            uri == SILENT -> "Silent"
            else -> runCatching {
                RingtoneManager.getRingtone(context, Uri.parse(uri))?.getTitle(context)
            }.getOrNull() ?: "Default"
        }
    }
}

/**
 * Seven day toggles nested neatly inside the Repeat segmented card.
 *
 * [ToggleButton] is the M3 Expressive control for exactly this case, a persistent on/off whose
 * *shape* changes with state, not only its fill. Its default shape set is the round-to-squircle
 * pair, which is the tactic that makes a selected day readable without relying on colour alone.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DayToggles(order: List<DayOfWeek>, selected: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val haptics = rememberHaptics()
        order.forEach { day ->
            ToggleButton(
                checked = day in selected,
                onCheckedChange = { on -> haptics.play(if (on) Haptic.ToggleOn else Haptic.ToggleOff); onToggle(day) },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f).height(46.dp),
            ) {
                Text(
                    day.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** The locale's own first day, used when the setting says "system default". */
fun systemFirstDay(): DayOfWeek =
    java.time.temporal.WeekFields.of(Locale.getDefault()).firstDayOfWeek
