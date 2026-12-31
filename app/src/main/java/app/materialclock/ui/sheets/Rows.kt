package app.materialclock.ui.sheets

import android.media.RingtoneManager
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Shared M3 Expressive Settings primitives for the app suite (Samay, Tring, Tring++).
 *
 * Design rules (see `DESIGN.md`):
 * - Segmented cards: `24 dp` outer corners, `4 dp` inner seam corners, `2 dp` gap.
 * - Zero verbose subtitles on self-evident rows; show the live value as a trailing pill or short
 *   label instead.
 * - Multi-choice controls stay collapsed into a value pill at rest and expand inline inside their
 *   own card when tapped.
 */
enum class CardPosition { SINGLE, TOP, MIDDLE, BOTTOM }

fun cardShape(position: CardPosition): Shape = when (position) {
    CardPosition.SINGLE -> RoundedCornerShape(OUTER_CORNER)
    CardPosition.TOP -> RoundedCornerShape(
        topStart = OUTER_CORNER,
        topEnd = OUTER_CORNER,
        bottomStart = INNER_CORNER,
        bottomEnd = INNER_CORNER,
    )
    CardPosition.MIDDLE -> RoundedCornerShape(INNER_CORNER)
    CardPosition.BOTTOM -> RoundedCornerShape(
        topStart = INNER_CORNER,
        topEnd = INNER_CORNER,
        bottomStart = OUTER_CORNER,
        bottomEnd = OUTER_CORNER,
    )
}

/** Computes a card's [CardPosition] inside a dynamic list of [count] visible cards. */
fun cardPosition(index: Int, count: Int): CardPosition = when {
    count <= 1 -> CardPosition.SINGLE
    index == 0 -> CardPosition.TOP
    index >= count - 1 -> CardPosition.BOTTOM
    else -> CardPosition.MIDDLE
}

/** Short 1–2 word eyebrow above a segmented card group. */
@Composable
fun SettingsSectionLabel(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp),
    )
}

/** Vertical stack of segmented cards with the suite's `2 dp` seam rhythm. */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(CARD_GAP),
        content = content,
    )
}

/** A generic segmented card surface for custom visual hero content (e.g. Look swatches). */
@Composable
fun SettingsCard(
    position: CardPosition,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = containerColor,
        shape = cardShape(position),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Clean switch row inside a [SettingsGroup]. Title only — no prose subtitle. */
@Composable
fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    position: CardPosition,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    val flip: (Boolean) -> Unit = { on ->
        haptics.play(if (on) Haptic.ToggleOn else Haptic.ToggleOff)
        onChange(on)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(position),
        modifier = modifier.fillMaxWidth().pressScale(press, pressed = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = press,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    role = Role.Switch,
                    onClick = { flip(!checked) },
                )
                .padding(horizontal = ROW_PAD_H, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(icon = icon, active = checked)
            Spacer(Modifier.width(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = flip)
        }
    }
}

/**
 * Single-choice setting that stays collapsed into a crisp tinted value pill at rest and expands
 * its connected [ChoiceGroup] inline inside the same card when tapped.
 */
@Composable
fun <T> SettingsChoiceRow(
    icon: ImageVector,
    title: String,
    selected: T,
    options: List<T>,
    valueLabel: (T) -> String,
    optionLabel: (T) -> String = valueLabel,
    expanded: Boolean,
    position: CardPosition,
    onToggleExpand: () -> Unit,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    val pillFill by animateColorAsState(
        if (expanded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "choicePillFill",
    )
    val pillInk by animateColorAsState(
        if (expanded) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "choicePillInk",
    )
    val chevronRot by animateFloatAsState(
        if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "choiceChevron",
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(position),
        modifier = modifier.fillMaxWidth().pressScale(press, pressed = 0.985f),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = press,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = {
                            haptics.play(Haptic.Tap)
                            onToggleExpand()
                        },
                    )
                    .padding(horizontal = ROW_PAD_H, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(icon = icon, active = expanded)
                Spacer(Modifier.width(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(pillFill)
                        .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = valueLabel(selected),
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = pillInk,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = pillInk,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevronRot },
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
                exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
            ) {
                ChoiceGroup(
                    options = options,
                    selected = selected,
                    label = optionLabel,
                    onSelect = onSelect,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}

/** Navigation / picker / action row inside a [SettingsGroup], showing an optional trailing value. */
@Composable
fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    position: CardPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    subtitle: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    badgeColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    badgeIconColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    Surface(
        color = containerColor,
        shape = cardShape(position),
        modifier = modifier.fillMaxWidth().pressScale(press, pressed = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = press,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = {
                        haptics.play(Haptic.Tap)
                        onClick()
                    },
                )
                .padding(horizontal = ROW_PAD_H, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(ICON_BADGE_SIZE)
                    .clip(CircleShape)
                    .background(badgeColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = badgeIconColor, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailingText != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = trailingText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 152.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun IconBadge(icon: ImageVector, active: Boolean) {
    val bg by animateColorAsState(
        if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "badgeBg",
    )
    val tint by animateColorAsState(
        if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "badgeTint",
    )
    Box(
        modifier = Modifier
            .size(ICON_BADGE_SIZE)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** Connected M3 Expressive toggle strip used inside expanded [SettingsChoiceRow] cards. */
@Composable
fun <T> ChoiceGroup(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = {
                    if (option != selected) {
                        haptics.play(Haptic.Segment)
                        onSelect(option)
                    }
                },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 4.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    label(option),
                    maxLines = 1,
                    softWrap = false,
                    style = MaterialTheme.typography.labelLargeEmphasized,
                )
            }
        }
    }
}

@Composable
fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmallEmphasized,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp),
    )
}

@Composable
fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val haptics = rememberHaptics()
    val flip: (Boolean) -> Unit = { on ->
        haptics.play(if (on) Haptic.ToggleOn else Haptic.ToggleOff)
        onChange(on)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Switch) { flip(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = flip)
    }
}

private val ringtoneTitleCache = ConcurrentHashMap<String, String>()

/**
 * Resolves a ringtone [uri] title off the main thread with an in-memory cache so opening Settings
 * or Edit Alarm never stalls frame 0 on a synchronous MediaProvider Binder IPC call.
 */
@Composable
internal fun rememberRingtoneTitle(uri: String?, silentToken: String): String {
    if (uri == null) return "Default"
    if (uri == silentToken) return "Silent"
    val cached = ringtoneTitleCache[uri]
    if (cached != null) return cached
    val appContext = LocalContext.current.applicationContext
    val title by produceState(initialValue = "Default", key1 = uri) {
        val resolved = withContext(Dispatchers.IO) {
            runCatching {
                RingtoneManager.getRingtone(appContext, Uri.parse(uri))?.getTitle(appContext)
            }.getOrNull()
        } ?: "Default"
        ringtoneTitleCache[uri] = resolved
        value = resolved
    }
    return title
}

private val OUTER_CORNER = 24.dp
private val INNER_CORNER = 4.dp
private val CARD_GAP = 2.dp
private val ROW_PAD_H = 14.dp
private val ICON_BADGE_SIZE = 36.dp
