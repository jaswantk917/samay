package app.materialclock.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.materialclock.ui.util.pressScale
import kotlin.math.roundToInt

/**
 * Critically-damped shared dock spring so tab chip expansion, tab chip collapse, and the detached
 * `+` FAB width glide on the exact same curve with zero late snap or overshoot wobble.
 */
private val DOCK_SPRING = spring<Float>(
    dampingRatio = 0.94f,
    stiffness = 480f,
    visibilityThreshold = 0.002f,
)

/**
 * The app's primary navigation: a floating pill with a detached add button, and no navigation bar.
 *
 * Same pattern as Notes' dock, and the same deliberate off-spec choice. The corpus sanctions it in
 * exactly one line (*"Floating toolbars can be used as tabs between related subsequent pages"*),
 * and it is what Google Photos and Google Chat ship. What it buys is the bottom edge: the alarm
 * grid and the world-clock list run full-bleed underneath instead of stopping at a 64 dp bar.
 *
 * **What it costs, and what this file pays.** `FloatingToolbar.kt` contains no `Role.*` and no
 * `selectableGroup()`. A screen reader would announce four unlabelled buttons. The contract that
 * `ShortNavigationBar` gave away free is therefore supplied by hand: the row is a
 * `selectableGroup()`, every destination is `selectable` with `Role.Tab`, and each carries a text
 * label rather than leaning on the icon. If this regresses, it regresses silently.
 *
 * ## Centring & Zero End-Snap
 *
 * Both [DockItem] and [PlusButton] animate their exact reported width (including inner label gap
 * and horizontal padding) continuously on [DOCK_SPRING] via custom [Layout]s rather than
 * `AnimatedVisibility` + `Arrangement.spacedBy`, eliminating the sudden 6 dp horizontal jump that
 * previously occurred when an exiting label unmounted on the final frame.
 */
@Composable
fun ClockDock(
    destinations: List<Tab>,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    showAdd: Boolean,
    addLabel: String,
    onAdd: () -> Unit,
    hideAdd: Boolean = false,
    compact: Boolean = false,
    onAddBoundsChanged: (Rect) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // Read off the *resolved* scheme rather than `isSystemInDarkTheme()`: the app has its own
    // light/dark/system setting and an AMOLED variant on top of it, and only the scheme knows
    // which of those actually won.
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val dockHeight = if (compact) DOCK_HEIGHT_COMPACT else DOCK_HEIGHT
    val itemHeight = if (compact) ITEM_HEIGHT_COMPACT else ITEM_HEIGHT

    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        // `weight(1f, fill = false)` ensures the unweighted PlusButton is always measured FIRST at
        // its full square size (never squished on narrow screens or with Bold Text / large font
        // scale) while keeping natural wrap-content centering when space permits.
        HorizontalFloatingToolbar(
            expanded = true,
            colors = if (dark) {
                FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    toolbarContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FloatingToolbarDefaults.vibrantFloatingToolbarColors()
            },
            contentPadding = PaddingValues(horizontal = 6.dp),
            expandedShadowElevation = 6.dp,
            collapsedShadowElevation = 6.dp,
            modifier = Modifier
                .weight(1f, fill = false)
                .selectableGroup()
                .height(dockHeight),
        ) {
            destinations.forEach { d ->
                DockItem(
                    tab = d,
                    selected = d == selected,
                    dark = dark,
                    itemHeight = itemHeight,
                    onClick = { onSelect(d) },
                )
            }
        }
        PlusButton(
            visible = showAdd,
            hidden = hideAdd,
            fabSize = dockHeight,
            label = addLabel,
            onClick = onAdd,
            onBoundsChanged = onAddBoundsChanged,
        )
    }
}

@Composable
private fun DockItem(
    tab: Tab,
    selected: Boolean,
    dark: Boolean,
    itemHeight: Dp,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val expand by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = DOCK_SPRING,
        label = "dockExpand",
    )
    val container by animateColorAsState(
        when {
            !selected -> Color.Transparent
            dark -> scheme.primary
            else -> scheme.surfaceContainer
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dockContainer",
    )
    val content by animateColorAsState(
        when {
            !selected -> LocalContentColor.current
            dark -> scheme.onPrimary
            else -> scheme.onSurface
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "dockContent",
    )

    Layout(
        modifier = Modifier
            .height(itemHeight)
            .pressScale(press, pressed = 0.94f)
            .clip(RoundedCornerShape(percent = 50))
            .background(container)
            // Role.Tab and the selected state are supplied here because the component supplies
            // neither. Without these three lines the whole pattern is inaccessible.
            .selectable(
                selected = selected,
                interactionSource = press,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = onClick,
            ),
        content = {
            Icon(
                imageVector = tab.icon,
                // The label below is the accessible name when it is shown; when it is not, the icon
                // has to carry it.
                contentDescription = if (selected) null else tab.label,
                tint = content,
                modifier = Modifier.size(ICON_SIZE),
            )
            Text(
                text = tab.dockLabel,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = content,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.graphicsLayer {
                    alpha = ((expand - 0.14f) / 0.86f).coerceIn(0f, 1f)
                },
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val iconPlaceable = measurables[0].measure(loose)
        val labelPlaceable = measurables[1].measure(loose)

        val e = expand.coerceIn(0f, 1f)
        val padHPx = lerp(11.dp, 13.dp, e).toPx()
        val gapPx = 6.dp.toPx() * e
        val labelW = labelPlaceable.width * e
        val innerW = iconPlaceable.width + gapPx + labelW
        val minW = ITEM_MIN_WIDTH.roundToPx()
        val rawW = maxOf(minW, (innerW + padHPx * 2f).roundToInt())
        val width = rawW.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = constraints.maxHeight

        layout(width, height) {
            val contentW = innerW.roundToInt().coerceAtMost(width)
            val startX = ((width - contentW) / 2f).roundToInt().coerceAtLeast(0)
            iconPlaceable.placeRelative(
                x = startX,
                y = (height - iconPlaceable.height) / 2,
            )
            if (e > 0.01f) {
                labelPlaceable.placeRelative(
                    x = startX + iconPlaceable.width + gapPx.roundToInt(),
                    y = (height - labelPlaceable.height) / 2,
                )
            }
        }
    }
}

/**
 * The add button, which is only meaningful on tabs that can add items.
 *
 * Uses [DOCK_SPRING] in lockstep with [DockItem] so the floating toolbar glides into center at the
 * exact same cadence with zero late step.
 */
@Composable
private fun PlusButton(
    visible: Boolean,
    hidden: Boolean,
    fabSize: Dp,
    label: String,
    onClick: () -> Unit,
    onBoundsChanged: (Rect) -> Unit,
) {
    val grow by animateFloatAsState(if (visible) 1f else 0f, DOCK_SPRING, label = "plusGrow")
    val glyph by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 110),
        label = "plusGlyph",
    )
    if (grow <= 0.001f) return

    Layout(
        content = {
            FloatingActionButton(
                onClick = onClick,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = RoundedCornerShape(lerp(fabSize / 2, FAB_CORNER, grow)),
                modifier = Modifier
                    .size(fabSize)
                    .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
                    .graphicsLayer {
                        scaleX = grow
                        scaleY = grow
                        alpha = if (hidden) 0f else 1f
                    },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = label,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer { scaleX = glyph; scaleY = glyph; alpha = glyph },
                )
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val gap = FAB_GAP.toPx()
        // The gap is inside the animated width, so the pill's slide has no step at either end.
        val width = ((placeable.width + gap) * grow).roundToInt()
        layout(width, placeable.height) {
            placeable.place(width - placeable.width, 0)
        }
    }
}

/**
 * Slightly taller than `FloatingToolbarTokens.ContainerHeight` (64 dp) so unselected items still
 * exceed the 48×48 dp touch target floor while fitting comfortably beside the detached FAB even on
 * compact 360 dp phones with system Bold Text enabled.
 *
 * The FAB matches the pill's height so the two read as one row rather than as two sizes.
 */
val DOCK_HEIGHT = 68.dp
val DOCK_HEIGHT_COMPACT = 58.dp
private val ITEM_HEIGHT = 54.dp
private val ITEM_HEIGHT_COMPACT = 46.dp
private val ITEM_MIN_WIDTH = 48.dp
private val ICON_SIZE = 24.dp

private val FAB_CORNER = 24.dp
private val FAB_GAP = 8.dp
