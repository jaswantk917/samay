package app.materialclock.ui.sheets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialclock.data.ClockSettings
import app.materialclock.ui.screens.solarHeight
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.SheetColumn
import app.materialclock.ui.util.pressScale
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.widget.WidgetEntryPoints
import app.materialclock.widget.WidgetKind

/**
 * In-app Widget Gallery: previews all five Samay widgets in your live theme and pins any of them
 * straight to the home screen with a real rendered preview in the launcher confirmation sheet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun WidgetsSheet(
    settings: ClockSettings,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val canPin = remember(context) { WidgetEntryPoints.canPin(context) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        WidgetsSheetContent(
            canPin = canPin,
            onPin = { kind ->
                haptics.play(Haptic.Confirm)
                WidgetEntryPoints.requestPin(context, kind, settings)
                onDismiss()
            },
        )
    }
}

@Composable
internal fun WidgetsSheetContent(
    canPin: Boolean = true,
    onPin: (WidgetKind) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    SheetColumn(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Text(
            "Widgets",
            style = MaterialTheme.typography.headlineMediumEmphasized,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        Spacer(Modifier.height(14.dp))

        SettingsGroup {
            WidgetKind.entries.forEachIndexed { idx, kind ->
                WidgetGalleryCard(
                    kind = kind,
                    position = cardPosition(idx, WidgetKind.entries.size),
                    canPin = canPin,
                    onAdd = { onPin(kind) },
                )
            }
        }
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WidgetMiniPreview(kind, Modifier.size(width = 96.dp, height = 64.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    kind.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    kind.sizeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canPin) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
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
private fun WidgetMiniPreview(kind: WidgetKind, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val tertiary = MaterialTheme.colorScheme.tertiary
    val tertiaryContainer = MaterialTheme.colorScheme.tertiaryContainer
    val onTertiaryContainer = MaterialTheme.colorScheme.onTertiaryContainer
    val surfaceHighest = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant

    when (kind) {
        WidgetKind.ANALOG -> Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(surfaceHighest),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.36f
                    drawLine(primary, c, Offset(c.x - r * 0.65f, c.y - r * 0.45f), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(tertiary, c, Offset(c.x + r * 0.78f, c.y - r * 0.55f), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(onSurface, radius = 2.8.dp.toPx(), center = c)
                }
            }
        }

        WidgetKind.STACKED -> Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(62.dp)
                    .clip(MaterialShapes.Cookie12Sided.toShape())
                    .background(primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("07", fontSize = 18.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer)
                    Text("15", fontSize = 18.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = tertiary)
                }
            }
        }

        WidgetKind.HORIZON -> Box(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceHighest)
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
                    if (f <= 0.38f) {
                        if (i == 0) ribbon.moveTo(x, y) else ribbon.lineTo(x, y)
                    }
                }
                drawPath(path, onVariant.copy(alpha = 0.35f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
                drawPath(ribbon, tertiary, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                val pinX = size.width * 0.38f
                val pinY = midY - amp * solarHeight((22f + 0.38f * 24f) % 24f)
                drawCircle(tertiary, radius = 3.5.dp.toPx(), center = Offset(pinX, pinY))
            }
            Text("7h 42m", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = onSurface)
        }

        WidgetKind.NEXT_ALARM -> Column(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(tertiaryContainer)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Work", fontSize = 9.sp, color = onTertiaryContainer.copy(alpha = 0.8f), maxLines = 1)
            Text("7:15 AM", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = onTertiaryContainer, maxLines = 1)
            Text("in 7h 42m", fontSize = 9.sp, color = onTertiaryContainer.copy(alpha = 0.8f), maxLines = 1)
        }

        WidgetKind.TIMER -> Column(
            modifier
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceHighest)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Timer", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = onVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("1m", "5m", "10m").forEach { lbl ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(22.dp)
                            .clip(CircleShape)
                            .background(primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(lbl, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = onPrimaryContainer)
                    }
                }
            }
        }
    }
}
