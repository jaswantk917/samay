package app.materialclock.ui.sheets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.screens.solarHeight
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.SheetColumn
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.widget.WidgetCategory
import app.materialclock.widget.WidgetColours
import app.materialclock.widget.WidgetEntryPoints
import app.materialclock.widget.WidgetKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One placed Samay widget instance shown in Widgets Studio with its independent theme state. */
internal data class PlacedWidgetItem(
    val appWidgetId: Int,
    val kind: WidgetKind,
    val instanceNumber: Int?,
    val theme: WidgetThemeConfig,
)

/**
 * In-app Widgets Studio: customizes individual placed home-screen widgets independently from the
 * app theme, previews all eleven crafted Samay widgets in your live theme across filterable style
 * categories, and pins any widget directly to the home screen with a real rendered preview.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WidgetsSheet(
    settings: ClockSettings,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberHaptics()
    val store = remember(context) { ClockStore(context.applicationContext) }
    val canPin = remember(context) { WidgetEntryPoints.canPin(context) }

    var placed by remember(context) { mutableStateOf(WidgetEntryPoints.placedWidgets(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                placed = WidgetEntryPoints.placedWidgets(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val widgetThemes by store.allWidgetThemes.collectAsStateWithLifecycle(initialValue = emptyMap())
    val analogConfigs by store.allWidgetConfigs.collectAsStateWithLifecycle(initialValue = emptyMap())

    val placedItems = remember(placed, widgetThemes, analogConfigs) {
        val countsByKind = placed.groupingBy { it.kind }.eachCount()
        val seenByKind = mutableMapOf<WidgetKind, Int>()
        placed.map { entry ->
            val seq = (seenByKind[entry.kind] ?: 0) + 1
            seenByKind[entry.kind] = seq
            val theme = if (entry.kind == WidgetKind.ANALOG) {
                analogConfigs[entry.appWidgetId]?.let { cfg ->
                    WidgetThemeConfig(
                        colour = cfg.colour,
                        palette = cfg.palette,
                        appearance = cfg.appearance,
                        amoledBlack = cfg.amoledBlack,
                    )
                } ?: WidgetThemeConfig()
            } else {
                widgetThemes[entry.appWidgetId] ?: WidgetThemeConfig()
            }
            PlacedWidgetItem(
                appWidgetId = entry.appWidgetId,
                kind = entry.kind,
                instanceNumber = if ((countsByKind[entry.kind] ?: 0) > 1) seq else null,
                theme = theme,
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        app.materialclock.ui.util.SecondaryPageTopBar(
            title = "Widgets",
            onNavigateUp = onDismiss,
            trailing = {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "${WidgetKind.entries.size} styles",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            },
        )
        WidgetsSheetContent(
            settings = settings,
            canPin = canPin,
            placedWidgets = placedItems,
            showHeader = false,
            onConfigure = { item ->
                haptics.play(Haptic.Tap)
                WidgetEntryPoints.configureWidget(context, item.kind, item.appWidgetId)
            },
            onPin = { kind ->
                haptics.play(Haptic.Confirm)
                WidgetEntryPoints.requestPin(context, kind, settings)
                onDismiss()
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun WidgetsSheetContent(
    settings: ClockSettings = ClockSettings(),
    canPin: Boolean = true,
    initialCategory: WidgetCategory? = null,
    placedWidgets: List<PlacedWidgetItem> = emptyList(),
    showHeader: Boolean = true,
    onConfigure: (PlacedWidgetItem) -> Unit = {},
    onPin: (WidgetKind) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    val visibleKinds = remember(selectedCategory) {
        if (selectedCategory == null) WidgetKind.entries
        else WidgetKind.entries.filter { it.category == selectedCategory }
    }

    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .padding(bottom = 28.dp),
    ) {
        if (showHeader) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Widgets",
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "${WidgetKind.entries.size} styles",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        if (placedWidgets.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            SettingsSectionLabel("On your home screen")
            SettingsGroup {
                placedWidgets.forEachIndexed { idx, item ->
                    PlacedWidgetCard(
                        item = item,
                        settings = settings,
                        position = cardPosition(idx, placedWidgets.size),
                        onConfigure = { onConfigure(item) },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            SettingsSectionLabel("Add a widget")
        } else {
            Spacer(Modifier.height(12.dp))
        }

        // Filter chips: All · Clocks · Expressive · Utility
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CategoryPill(
                label = "All",
                selected = selectedCategory == null,
                onClick = {
                    if (selectedCategory != null) {
                        haptics.play(Haptic.Segment)
                        selectedCategory = null
                    }
                },
            )
            WidgetCategory.entries.forEach { cat ->
                CategoryPill(
                    label = cat.label,
                    selected = selectedCategory == cat,
                    onClick = {
                        if (selectedCategory != cat) {
                            haptics.play(Haptic.Segment)
                            selectedCategory = cat
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        SettingsGroup {
            visibleKinds.forEachIndexed { idx, kind ->
                WidgetGalleryCard(
                    kind = kind,
                    position = cardPosition(idx, visibleKinds.size),
                    canPin = canPin,
                    onAdd = { onPin(kind) },
                )
            }
        }
    }
}

@Composable
private fun PlacedWidgetCard(
    item: PlacedWidgetItem,
    settings: ClockSettings,
    position: CardPosition,
    onConfigure: () -> Unit,
) {
    val context = LocalContext.current
    val appScheme = MaterialTheme.colorScheme
    val widgetScheme = remember(context, settings, item.theme, appScheme) {
        if (item.theme.isDefaultFollowApp) {
            appScheme
        } else {
            WidgetColours.resolveScheme(context, settings, item.theme)
        }
    }
    val press = remember { MutableInteractionSource() }
    val displayTitle = if (item.instanceNumber != null) {
        "${item.kind.title} #${item.instanceNumber}"
    } else {
        item.kind.title
    }
    val customized = !item.theme.isDefaultFollowApp

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(position),
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(press, pressed = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = press,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    onClick = onConfigure,
                )
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MaterialTheme(colorScheme = widgetScheme) {
                WidgetMiniPreview(item.kind, Modifier.size(width = 108.dp, height = 66.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    displayTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf(
                            widgetScheme.primary,
                            widgetScheme.tertiary,
                            widgetScheme.surfaceContainerHighest,
                        ).forEach { swatch ->
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(swatch)
                                    .border(
                                        0.5.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                        CircleShape,
                                    ),
                            )
                        }
                    }
                    Text(
                        item.theme.summary(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (customized) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (customized) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (customized) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    )
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    if (item.kind == WidgetKind.ANALOG) Icons.Rounded.Tune else Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = if (customized) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    if (item.kind == WidgetKind.ANALOG) "Edit" else "Theme",
                    style = MaterialTheme.typography.labelLargeEmphasized,
                    color = if (customized) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                )
            }
        }
    }
}

@Composable
private fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val ink = if (selected) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = ink,
        )
    }
}

@Composable
private fun WidgetGalleryCard(
    kind: WidgetKind,
    position: CardPosition,
    canPin: Boolean,
    onAdd: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = cardShape(position),
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(press, pressed = 0.985f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canPin) {
                        Modifier.clickable(
                            interactionSource = press,
                            indication = androidx.compose.foundation.LocalIndication.current,
                            onClick = onAdd,
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetMiniPreview(kind, Modifier.size(width = 108.dp, height = 66.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    kind.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    kind.vibeTag,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    kind.sizeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (canPin) {
                Spacer(Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        "Add",
                        style = MaterialTheme.typography.labelLargeEmphasized,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
internal fun WidgetMiniPreview(kind: WidgetKind, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val primary = scheme.primary
    val primaryContainer = scheme.primaryContainer
    val onPrimaryContainer = scheme.onPrimaryContainer
    val secondaryContainer = scheme.secondaryContainer
    val onSecondaryContainer = scheme.onSecondaryContainer
    val tertiary = scheme.tertiary
    val tertiaryContainer = scheme.tertiaryContainer
    val onTertiaryContainer = scheme.onTertiaryContainer
    val surface = scheme.surface
    val surfaceHighest = scheme.surfaceContainerHighest
    val onSurface = scheme.onSurface
    val onVariant = scheme.onSurfaceVariant
    val outlineVariant = scheme.outlineVariant
    val inverseSurface = scheme.inverseSurface
    val inverseOnSurface = scheme.inverseOnSurface
    val inversePrimary = scheme.inversePrimary

    when (kind) {
        WidgetKind.ANALOG -> Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(62.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(
                        Brush.verticalGradient(
                            listOf(surfaceHighest, primaryContainer.copy(alpha = 0.55f)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.40f
                    for (i in 0 until 12) {
                        val a = (i * 30.0 - 90.0) * PI / 180.0
                        val dot = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat())
                        drawCircle(
                            if (i % 3 == 0) primary.copy(alpha = 0.7f) else onVariant.copy(alpha = 0.35f),
                            radius = if (i % 3 == 0) 1.8.dp.toPx() else 1.1.dp.toPx(),
                            center = dot,
                        )
                    }
                    drawLine(primary, c, Offset(c.x - r * 0.52f, c.y - r * 0.36f), strokeWidth = 3.8.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(tertiary, c, Offset(c.x + r * 0.66f, c.y - r * 0.44f), strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(onSurface, radius = 2.6.dp.toPx(), center = c)
                }
            }
        }

        WidgetKind.FLIP -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(surfaceHighest)
                .border(0.75.dp, outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("FRI 25", fontSize = 6.5.sp, fontWeight = FontWeight.Bold, color = onVariant)
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(tertiaryContainer)
                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                    ) {
                        Text("6:45a", fontSize = 6.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer)
                    }
                }
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    listOf("07" to onSurface, "15" to tertiary).forEach { (digits, ink) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(surface, surfaceHighest.copy(alpha = 0.85f)),
                                    ),
                                )
                                .border(0.6.dp, outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(digits, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = ink)
                            // Center mechanical split seam + side hinge pins
                            Canvas(Modifier.fillMaxSize()) {
                                val mid = size.height / 2f
                                drawLine(
                                    onSurface.copy(alpha = 0.35f),
                                    Offset(0f, mid),
                                    Offset(size.width, mid),
                                    strokeWidth = 1.2.dp.toPx(),
                                )
                                drawRoundRect(
                                    onVariant.copy(alpha = 0.65f),
                                    topLeft = Offset(1.5.dp.toPx(), mid - 3.dp.toPx()),
                                    size = Size(2.dp.toPx(), 6.dp.toPx()),
                                    cornerRadius = CornerRadius(1.dp.toPx()),
                                )
                                drawRoundRect(
                                    onVariant.copy(alpha = 0.65f),
                                    topLeft = Offset(size.width - 3.5.dp.toPx(), mid - 3.dp.toPx()),
                                    size = Size(2.dp.toPx(), 6.dp.toPx()),
                                    cornerRadius = CornerRadius(1.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            }
        }

        WidgetKind.EDITORIAL -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            primaryContainer.copy(alpha = 0.24f),
                            tertiaryContainer.copy(alpha = 0.20f),
                        ),
                    ),
                )
                .border(0.75.dp, outlineVariant.copy(alpha = 0.3f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("07", fontSize = 24.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black, color = primary)
                    Text(":", fontSize = 20.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = onVariant.copy(alpha = 0.5f))
                    Text("15", fontSize = 24.sp, lineHeight = 24.sp, fontWeight = FontWeight.Black, color = tertiary)
                }
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(surfaceHighest.copy(alpha = 0.90f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("Fri, Dec 25 · 6:45a", fontSize = 6.5.sp, fontWeight = FontWeight.Bold, color = onSurface)
                }
            }
        }

        WidgetKind.STACKED -> Box(modifier, contentAlignment = Alignment.Center) {
            val minuteInk = Color(
                app.materialclock.widget.WidgetRenderUtils.ensureContrastOn(
                    tertiary.toArgb(), primaryContainer.toArgb(), onPrimaryContainer.toArgb(), minRatio = 4.3f,
                ),
            )
            Box(
                Modifier
                    .size(64.dp)
                    .clip(MaterialShapes.Cookie12Sided.toShape())
                    .background(
                        Brush.verticalGradient(listOf(primaryContainer, primary.copy(alpha = 0.25f))),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.40f
                    for (i in 0 until 12) {
                        if (i == 6) continue
                        val a = (i * 30.0 - 90.0) * PI / 180.0
                        drawCircle(
                            if (i % 3 == 0) minuteInk.copy(alpha = 0.45f) else onPrimaryContainer.copy(alpha = 0.22f),
                            radius = if (i % 3 == 0) 1.3.dp.toPx() else 0.9.dp.toPx(),
                            center = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat()),
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("07", fontSize = 18.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer)
                    Text("15", fontSize = 18.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = minuteInk)
                }
            }
        }

        WidgetKind.PILL_DUO -> Row(
            modifier.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(0.62f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(4.dp).clip(CircleShape).background(tertiary.copy(alpha = 0.7f)))
                    Spacer(Modifier.height(2.dp))
                    Text("7:15", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer)
                }
            }
            Box(
                Modifier
                    .weight(0.38f)
                    .fillMaxHeight()
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("FRI", fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer.copy(alpha = 0.8f))
                    Text("25", fontSize = 14.sp, lineHeight = 14.sp, fontWeight = FontWeight.Black, color = onTertiaryContainer)
                }
            }
        }

        WidgetKind.HORIZON -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(surfaceHighest)
                .border(0.75.dp, outlineVariant.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val midY = size.height * 0.62f
                val amp = size.height * 0.28f
                val path = Path()
                val ribbon = Path()
                for (i in 0..32) {
                    val f = i / 32f
                    val x = size.width * f
                    val y = midY - amp * solarHeight((22f + f * 24f) % 24f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    if (f <= 0.42f) {
                        if (i == 0) ribbon.moveTo(x, y) else ribbon.lineTo(x, y)
                    }
                }
                drawCircle(onVariant.copy(alpha = 0.35f), 1.dp.toPx(), Offset(size.width * 0.16f, midY + amp * 0.45f))
                drawCircle(onVariant.copy(alpha = 0.35f), 1.2.dp.toPx(), Offset(size.width * 0.28f, midY + amp * 0.62f))
                drawPath(path, onVariant.copy(alpha = 0.34f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                drawPath(
                    ribbon,
                    Brush.horizontalGradient(listOf(primary, tertiary)),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                )
                val pinX = size.width * 0.42f
                val pinY = midY - amp * solarHeight((22f + 0.42f * 24f) % 24f)
                drawCircle(tertiary.copy(alpha = 0.25f), radius = 6.5.dp.toPx(), center = Offset(pinX, pinY))
                drawCircle(tertiary, radius = 3.2.dp.toPx(), center = Offset(pinX, pinY))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("7h 42m", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = onSurface)
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(tertiaryContainer)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text("6:40a", fontSize = 6.5.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer)
                }
            }
        }

        WidgetKind.DAY_PROGRESS -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (scheme.surfaceContainerHigh == Color.Black) Color.Black else surfaceHighest)
                .border(0.75.dp, outlineVariant.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                .padding(horizontal = 9.dp, vertical = 7.dp),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Afternoon", fontSize = 6.5.sp, fontWeight = FontWeight.SemiBold, color = onVariant, maxLines = 1)
                        Text("64%", fontSize = 14.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = onSurface, maxLines = 1)
                    }
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(tertiaryContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text("8h left", fontSize = 6.5.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer, maxLines = 1, softWrap = false)
                    }
                }
                Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                    val midY = size.height / 2f
                    val frac = 0.64f
                    val splitX = size.width * frac
                    val gap = 6.dp.toPx()
                    if (splitX + gap < size.width) {
                        drawLine(
                            outlineVariant.copy(alpha = 0.5f),
                            Offset(splitX + gap, midY),
                            Offset(size.width, midY),
                            strokeWidth = 2.4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    val wave = Path()
                    val steps = 40
                    val wavelength = size.width / 4.8f
                    fun smooth(v: Float): Float {
                        val c = v.coerceIn(0f, 1f)
                        return c * c * (3f - 2f * c)
                    }
                    for (i in 0..steps) {
                        val t = i.toFloat() / steps
                        val x = splitX * t
                        val distTip = splitX - x
                        val env = smooth(distTip / 6.dp.toPx()) * smooth(x / 4.dp.toPx())
                        val y = midY - sin(distTip / wavelength * 2.0 * PI).toFloat() * 2.8.dp.toPx() * env
                        if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
                    }
                    drawPath(
                        wave,
                        Brush.horizontalGradient(listOf(primary, tertiary)),
                        style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                    drawCircle(tertiary.copy(alpha = 0.28f), 5.5.dp.toPx(), Offset(splitX, midY))
                    drawCircle(tertiary, 3.dp.toPx(), Offset(splitX, midY))
                }
            }
        }

        WidgetKind.NEXT_ALARM -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(tertiaryContainer)
                .border(0.75.dp, onTertiaryContainer.copy(alpha = 0.20f), RoundedCornerShape(14.dp)),
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .align(Alignment.BottomEnd)
                    .clip(MaterialShapes.SoftBurst.toShape())
                    .background(onTertiaryContainer.copy(alpha = 0.08f)),
            )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 9.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Work", fontSize = 7.5.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer.copy(alpha = 0.82f))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(onTertiaryContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text("Skip", fontSize = 6.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, color = tertiaryContainer)
                    }
                }
                Text("7:15 AM", fontSize = 15.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (d in 0 until 7) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (d < 5) onTertiaryContainer else onTertiaryContainer.copy(alpha = 0.16f),
                                ),
                        )
                    }
                }
            }
        }

        WidgetKind.WORLD -> Row(
            modifier.padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val nightBg = Color(0xFF1A1428)
            val nightInk = Color(0xFFF5EFFA)
            val nightDot = Color(0xFFCDB9FF)
            val daySunDot = Color(
                app.materialclock.widget.WidgetRenderUtils.ensureContrastOn(
                    tertiary.toArgb(), primaryContainer.toArgb(), onPrimaryContainer.toArgb(), minRatio = 3.8f,
                ),
            )
            val samples = listOf(
                Triple("09:30", "LDN", false),
                Triple("18:30", "TYO", true),
                Triple("01:30", "S.F.", true),
            )
            samples.forEach { (time, code, night) ->
                val bg = if (night) nightBg else primaryContainer
                val ink = if (night) nightInk else onPrimaryContainer
                val dot = if (night) nightDot else daySunDot
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .border(0.5.dp, ink.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(vertical = 6.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(time, fontSize = 8.5.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                        Text(code, fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.72f), maxLines = 1)
                    }
                }
            }
        }

        WidgetKind.TIMER -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(surfaceHighest)
                .border(0.75.dp, outlineVariant.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                .padding(horizontal = 7.dp, vertical = 7.dp),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Text("Quick timer", fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = onSurface)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val chips = listOf(
                        Triple("1m", primaryContainer, onPrimaryContainer),
                        Triple("5m", tertiaryContainer, onTertiaryContainer),
                        Triple("10m", secondaryContainer, onSecondaryContainer),
                    )
                    chips.forEach { (lbl, fill, ink) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(24.dp)
                                .clip(CircleShape)
                                .background(fill),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(lbl, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, color = ink)
                        }
                    }
                }
            }
        }

        WidgetKind.STOPWATCH -> Box(
            modifier
                .clip(RoundedCornerShape(14.dp))
                .background(primaryContainer)
                .border(0.75.dp, onPrimaryContainer.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                .padding(horizontal = 7.dp, vertical = 5.dp),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Running", fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer.copy(alpha = 0.78f))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(tertiaryContainer)
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    ) {
                        Text("L2", fontSize = 5.5.sp, lineHeight = 6.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer)
                    }
                }
                Text("1:24", fontSize = 14.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(18.dp)
                            .clip(CircleShape)
                            .background(onPrimaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Pause", fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, color = primaryContainer)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(18.dp)
                            .clip(CircleShape)
                            .background(tertiaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Lap", fontSize = 6.5.sp, lineHeight = 7.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer)
                    }
                }
            }
        }
    }
}
