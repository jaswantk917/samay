package app.materialclock.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialclock.core.Alarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.DarkMode
import app.materialclock.data.ThemeSettings
import app.materialclock.data.WidgetConfig
import app.materialclock.ui.sheets.WidgetsSheetContent
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.theme.Palette
import app.materialclock.widget.DayProgressWidgetProvider
import app.materialclock.widget.FlipClockWidgetProvider
import app.materialclock.widget.HorizonWidgetProvider
import app.materialclock.widget.NextAlarmWidgetProvider
import app.materialclock.widget.PillDuoWidgetProvider
import app.materialclock.widget.StackedClockWidgetProvider
import app.materialclock.widget.StopwatchWidgetProvider
import app.materialclock.widget.TimerWidgetProvider
import app.materialclock.widget.WidgetConfigScreen
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

private const val STUDIO_TALL_SPEC = "spec:width=412dp,height=1240dp,dpi=420"
private const val CANVASES_TALL_SPEC = "spec:width=420dp,height=1580dp,dpi=420"
private const val PRESETS_TALL_SPEC = "spec:width=412dp,height=1240dp,dpi=420"

@Preview(name = "Studio_Light_All11", device = STUDIO_TALL_SPEC, showBackground = true)
@Composable
fun WidgetStudioFullLight() {
    ClockTheme(ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
                WidgetsSheetContent(canPin = true)
            }
        }
    }
}

@Preview(name = "Studio_Dark_All11", device = STUDIO_TALL_SPEC, showBackground = true)
@Composable
fun WidgetStudioFullDark() {
    ClockTheme(ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
                WidgetsSheetContent(canPin = true)
            }
        }
    }
}

@Preview(name = "Analog_11Presets_Grid", device = PRESETS_TALL_SPEC, showBackground = true)
@Composable
fun AnalogPresetsGridLight() {
    val settings = ClockSettings(theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT))
    ClockTheme(settings.theme) {
        WidgetConfigScreen(
            initial = WidgetConfig(),
            settings = settings,
            isNew = true,
            onCancel = {},
            onSave = {},
        )
    }
}

@Preview(name = "WidgetTheme_Customizer_Dark", device = "spec:width=412dp,height=892dp,dpi=420", showBackground = true)
@Composable
fun WidgetThemeCustomizerPreview() {
    val settings = ClockSettings(theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK))
    ClockTheme(settings.theme) {
        app.materialclock.widget.WidgetThemeConfigScreen(
            kind = app.materialclock.widget.WidgetKind.DAY_PROGRESS,
            initial = app.materialclock.data.WidgetThemeConfig(
                colour = app.materialclock.data.ColourSource.PALETTE,
                palette = Palette.FOREST,
                appearance = app.materialclock.data.WidgetAppearance.DARK,
                amoledBlack = true,
            ),
            settings = settings,
            onCancel = {},
            onSave = {},
        )
    }
}

@Preview(name = "Studio_Placed_Independent_Themes", device = "spec:width=412dp,height=980dp,dpi=420", showBackground = true)
@Composable
fun WidgetStudioPlacedDark() {
    val settings = ClockSettings(theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK))
    val placed = listOf(
        app.materialclock.ui.sheets.PlacedWidgetItem(
            appWidgetId = 101,
            kind = app.materialclock.widget.WidgetKind.DAY_PROGRESS,
            instanceNumber = null,
            theme = app.materialclock.data.WidgetThemeConfig(
                colour = app.materialclock.data.ColourSource.PALETTE,
                palette = Palette.FOREST,
                appearance = app.materialclock.data.WidgetAppearance.DARK,
                amoledBlack = true,
            ),
        ),
        app.materialclock.ui.sheets.PlacedWidgetItem(
            appWidgetId = 102,
            kind = app.materialclock.widget.WidgetKind.FLIP,
            instanceNumber = null,
            theme = app.materialclock.data.WidgetThemeConfig(
                colour = app.materialclock.data.ColourSource.PALETTE,
                palette = Palette.CORAL,
                appearance = app.materialclock.data.WidgetAppearance.LIGHT,
            ),
        ),
        app.materialclock.ui.sheets.PlacedWidgetItem(
            appWidgetId = 103,
            kind = app.materialclock.widget.WidgetKind.STACKED,
            instanceNumber = 1,
            theme = app.materialclock.data.WidgetThemeConfig(),
        ),
        app.materialclock.ui.sheets.PlacedWidgetItem(
            appWidgetId = 104,
            kind = app.materialclock.widget.WidgetKind.STACKED,
            instanceNumber = 2,
            theme = app.materialclock.data.WidgetThemeConfig(
                colour = app.materialclock.data.ColourSource.PALETTE,
                palette = Palette.LAGOON,
                appearance = app.materialclock.data.WidgetAppearance.DARK,
            ),
        ),
    )
    ClockTheme(settings.theme) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
                WidgetsSheetContent(
                    settings = settings,
                    canPin = true,
                    placedWidgets = placed,
                )
            }
        }
    }
}

/**
 * Renders the REAL pixel-exact Android Canvas bitmaps produced by Samay's widget providers so we
 * can visually inspect spacing, sheen, contrast, and alignment headlessly with `android preview render`.
 */
@Preview(name = "Widget_Real_Canvases_Light", device = CANVASES_TALL_SPEC, showBackground = true)
@Composable
fun WidgetRealCanvasesLight() {
    WidgetRealCanvasesBoard(darkMode = DarkMode.LIGHT)
}

@Preview(name = "Widget_Real_Canvases_Dark", device = CANVASES_TALL_SPEC, showBackground = true)
@Composable
fun WidgetRealCanvasesDark() {
    WidgetRealCanvasesBoard(darkMode = DarkMode.DARK)
}

@Preview(name = "DayProgress_MultiTime_Verify", device = "spec:width=412dp,height=740dp,dpi=420", showBackground = true)
@Composable
fun DayProgressVerifyDark() {
    val settings = ClockSettings(theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK))
    ClockTheme(settings.theme) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        val density = LocalDensity.current.density
        val times = listOf(
            LocalTime.of(6, 15) to "6:15",
            LocalTime.of(9, 55) to "9:55",
            LocalTime.of(15, 25) to "3:25",
            LocalTime.of(21, 40) to "9:40",
        )
        Surface(color = scheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                times.forEach { (t, clockTxt) ->
                    val snap = DayProgressWidgetProvider.computeDaySnapshot(t)
                    val bmp = remember(t) {
                        DayProgressWidgetProvider.renderWideWaveBackdrop(
                            context, scheme, snap, use24h = false,
                            w = (372 * density).roundToInt(),
                            h = (152 * density).roundToInt(),
                            dp = density,
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(152.dp)) {
                        Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Row(
                            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text("${snap.phase} · ${snap.remainingLabel}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                                Text("${snap.percent}% of day", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(clockTxt, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                                Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 9.dp, vertical = 2.dp)) {
                                    Text("Sat, Dec 26", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetRealCanvasesBoard(darkMode: DarkMode) {
    val settings = ClockSettings(theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = darkMode))
    ClockTheme(settings.theme) {
        val context = LocalContext.current
        val scheme = MaterialTheme.colorScheme
        val density = LocalDensity.current.density
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(22, 15), zone)
        val sampleAlarms = listOf(
            Alarm(1L, LocalTime.of(6, 40), "Gym", Alarm.WEEKDAYS),
            Alarm(2L, LocalTime.of(7, 15), "Work", Alarm.WEEKDAYS),
        )
        val nextPair = sampleAlarms[0] to now.plusDays(1).with(LocalTime.of(6, 40))

        val horizonBmp = remember(darkMode) {
            val w = (368 * density).roundToInt()
            val h = (162 * density).roundToInt()
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                HorizonWidgetProvider.drawHorizonBitmap(
                    context, Canvas(bmp), settings, sampleAlarms, now, w.toFloat(), h.toFloat(), density,
                )
            }
        }
        val flipBmp = remember(darkMode) {
            FlipClockWidgetProvider.renderChassisBackdrop(
                scheme, (368 * density).roundToInt(), (156 * density).roundToInt(), density,
            )
        }
        val duoBmp = remember(darkMode) {
            PillDuoWidgetProvider.renderDuoBackdrop(
                scheme, (368 * density).roundToInt(), (142 * density).roundToInt(), density,
            )
        }
        val dayWideBmp = remember(darkMode) {
            DayProgressWidgetProvider.renderWideWaveBackdrop(
                context,
                scheme,
                DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(15, 25)),
                use24h = false,
                w = (368 * density).roundToInt(),
                h = (146 * density).roundToInt(),
                dp = density,
            )
        }
        val dayCompactBmp = remember(darkMode) {
            DayProgressWidgetProvider.renderCompactRingBackdrop(
                scheme,
                DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(15, 25)),
                w = (168 * density).roundToInt(),
                h = (168 * density).roundToInt(),
                dp = density,
            )
        }
        val stackedBmp = remember(darkMode) {
            StackedClockWidgetProvider.renderCookieMedallion(
                (168 * density).roundToInt(), (168 * density).roundToInt(), scheme,
            )
        }
        val nextAlarmBmp = remember(darkMode) {
            NextAlarmWidgetProvider.renderCardBackdrop(
                context, scheme, nextPair, now,
                (368 * density).roundToInt(), (142 * density).roundToInt(), density,
            )
        }
        val worldBmp = remember(darkMode) {
            app.materialclock.widget.WorldClockWidgetProvider.renderCapsulesBackdrop(
                scheme, listOf(false, true, true),
                (368 * density).roundToInt(), (142 * density).roundToInt(), density,
            )
        }
        val timerIdleBmp = remember(darkMode) {
            TimerWidgetProvider.renderCardBackdrop(
                scheme, running = false, active = false, progressFraction = 0f,
                w = (180 * density).roundToInt(), h = (138 * density).roundToInt(), dp = density,
            )
        }
        val swRunningBmp = remember(darkMode) {
            StopwatchWidgetProvider.renderChronoBackdrop(
                scheme, running = true,
                w = (180 * density).roundToInt(), h = (138 * density).roundToInt(), dp = density,
            )
        }
        val contrastMin = androidx.compose.ui.graphics.Color(
            app.materialclock.widget.WidgetRenderUtils.ensureContrastOn(
                android.graphics.Color.valueOf(scheme.tertiary.red, scheme.tertiary.green, scheme.tertiary.blue).toArgb(),
                android.graphics.Color.valueOf(scheme.primaryContainer.red, scheme.primaryContainer.green, scheme.primaryContainer.blue).toArgb(),
                android.graphics.Color.valueOf(scheme.onPrimaryContainer.red, scheme.onPrimaryContainer.green, scheme.onPrimaryContainer.blue).toArgb(),
                minRatio = 4.3f,
            ),
        )

        Surface(color = scheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "Real Widget Canvases",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )

                // 1. Horizon (full bitmap!)
                Image(
                    bitmap = horizonBmp.asImageBitmap(),
                    contentDescription = "Horizon",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxWidth().height(162.dp),
                )

                // 2. Split-Flap Board with live-style overlay
                Box(Modifier.fillMaxWidth().height(156.dp)) {
                    Image(flipBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("FRI · DEC 25", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                            Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                Text("6:40a", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("07", fontSize = 62.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            }
                            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("15", fontSize = 62.sp, fontWeight = FontWeight.Bold, color = scheme.tertiary)
                            }
                        }
                    }
                }

                // 3. Shape Duo
                Box(Modifier.fillMaxWidth().height(142.dp)) {
                    Image(duoBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(0.62f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("7:15", fontSize = 48.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                            Text("AM · 6:40a", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = contrastMin)
                        }
                        Column(Modifier.weight(0.38f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("FRI", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer.copy(alpha = 0.78f))
                            Text("25", fontSize = 36.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        }
                    }
                }

                // 4. Day Progress (Wide)
                Box(Modifier.fillMaxWidth().height(146.dp)) {
                    Image(dayWideBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Row(
                        Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Afternoon", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                            Text("64% of day", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("3:25", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                            Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                Text("8h 35m left", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                            }
                        }
                    }
                }

                // 5. Stacked Medallion + Compact Day Ring side by side
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
                        Image(stackedBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("07", fontSize = 42.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                            Text("15", fontSize = 42.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = contrastMin)
                            Spacer(Modifier.height(4.dp))
                            Text("Fri 25 · 6:40a", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                        }
                    }
                    Box(Modifier.size(168.dp), contentAlignment = Alignment.Center) {
                        Image(dayCompactBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("3:25", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                            Text("64% · Afternoon", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.tertiary)
                        }
                    }
                }

                // 6. Upgraded Next Alarm beacon card
                Box(Modifier.fillMaxWidth().height(142.dp)) {
                    Image(nextAlarmBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp), verticalArrangement = Arrangement.Top) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Tomorrow · Gym", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer.copy(alpha = 0.82f))
                            Box(Modifier.clip(CircleShape).background(scheme.onTertiaryContainer).padding(horizontal = 12.dp, vertical = 4.dp)) {
                                Text("Skip", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.tertiaryContainer)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text("6:40 AM", fontSize = 30.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        Text("Rings in 8 h 25 min", fontSize = 12.sp, lineHeight = 14.sp, color = scheme.onTertiaryContainer.copy(alpha = 0.82f))
                    }
                }

                // 7. World Clocks 3-city capsules
                Box(Modifier.fillMaxWidth().height(142.dp)) {
                    Image(worldBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Row(Modifier.fillMaxSize().padding(2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val samples = listOf(
                            Triple("16:45", "London", "−5½ h") to false,
                            Triple("01:45", "Tokyo", "+3½ h") to true,
                            Triple("08:45", "S.F.", "−13½ h") to true,
                        )
                        samples.forEach { (data, night) ->
                            val ink = if (night) androidx.compose.ui.graphics.Color(0xFFF5EFFA) else scheme.onPrimaryContainer
                            val acc = if (night) androidx.compose.ui.graphics.Color(0xFFCDB9FF) else contrastMin
                            Column(
                                Modifier.weight(1f).fillMaxSize().padding(top = 42.dp, bottom = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Text(data.first, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = ink)
                                Text(data.second, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = ink)
                                Text(data.third, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = acc)
                            }
                        }
                    }
                }

                // 8. Upgraded Quick Timer + Live Stopwatch side by side
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f).height(138.dp)) {
                        Image(timerIdleBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("Quick timer", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                                Text("Tap to start", fontSize = 10.sp, color = scheme.onSurfaceVariant)
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                listOf(
                                    Triple("1m", scheme.primaryContainer, scheme.onPrimaryContainer),
                                    Triple("5m", scheme.tertiaryContainer, scheme.onTertiaryContainer),
                                    Triple("10m", scheme.secondaryContainer, scheme.onSecondaryContainer),
                                ).forEach { (lbl, fill, ink) ->
                                    Box(Modifier.weight(1f).height(38.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
                                        Text(lbl, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ink)
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.weight(1f).height(138.dp)) {
                        Image(swRunningBmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Running", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer.copy(alpha = 0.8f))
                                Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                    Text("L2 · 0:36", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                                }
                            }
                            Text("1:24", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.weight(1f).height(30.dp).clip(CircleShape).background(scheme.onPrimaryContainer), contentAlignment = Alignment.Center) {
                                    Text("Pause", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.primaryContainer)
                                }
                                Box(Modifier.weight(1f).height(30.dp).clip(CircleShape).background(scheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                                    Text("Lap", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
