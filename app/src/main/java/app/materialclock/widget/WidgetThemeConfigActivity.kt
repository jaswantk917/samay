package app.materialclock.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.materialclock.core.Alarm
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.ColourSource
import app.materialclock.data.WidgetAppearance
import app.materialclock.data.WidgetThemeConfig
import app.materialclock.ui.sheets.SwitchRow
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.rememberHaptics
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.roundToInt

/**
 * Per-widget independent theme customizer for every non-analog Samay home-screen widget.
 *
 * Reachable in two ways:
 * 1. Long-press any placed Samay widget on your home screen → tap Android's native Edit button
 *    (`reconfigurable|configuration_optional`).
 * 2. Open Samay → Settings → Widgets → tap any placed widget under "On your home screen".
 *
 * Follows the exact same launcher task contract as [ClockWidgetConfigActivity]: no `launchMode`,
 * `taskAffinity`, or `noHistory`; `RESULT_CANCELED` set immediately before `setContent`; persist
 * and re-render awaited before `RESULT_OK`.
 */
class WidgetThemeConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val manager = AppWidgetManager.getInstance(this)
        val provider = manager.getAppWidgetInfo(appWidgetId)?.provider
        val kind = provider?.let { WidgetEntryPoints.kindForComponent(this, it) }
        if (kind == null) {
            finish()
            return
        }
        if (kind == WidgetKind.ANALOG) {
            startActivity(
                Intent(this, ClockWidgetConfigActivity::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            finish()
            return
        }

        val store = ClockStore(applicationContext)

        setContent {
            val settings by store.settings.collectAsStateWithLifecycle(initialValue = ClockSettings())
            val existing by store.widgetTheme(appWidgetId)
                .collectAsStateWithLifecycle(initialValue = WidgetThemeConfig())

            ClockTheme(settings.theme) {
                WidgetThemeConfigScreen(
                    kind = kind,
                    initial = existing,
                    settings = settings,
                    onCancel = { finish() },
                    onSave = { theme -> commit(appWidgetId, kind, theme) },
                )
            }
        }
    }

    private fun commit(appWidgetId: Int, kind: WidgetKind, theme: WidgetThemeConfig) {
        lifecycleScope.launch {
            val app = applicationContext
            val store = ClockStore(app)
            store.putWidgetTheme(appWidgetId, theme)
            WidgetEntryPoints.refreshWidget(app, kind, appWidgetId)
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
            finish()
        }
    }
}

@Composable
internal fun WidgetThemeConfigScreen(
    kind: WidgetKind,
    initial: WidgetThemeConfig,
    settings: ClockSettings,
    onCancel: () -> Unit,
    onSave: (WidgetThemeConfig) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var draft by remember(initial) { mutableStateOf(initial) }
    val previewScheme = remember(context, settings, draft) {
        WidgetColours.resolveScheme(context, settings, draft)
    }

    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().navigationBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        kind.title,
                        style = MaterialTheme.typography.headlineSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        draft.summary(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!draft.isDefaultFollowApp) {
                    OutlinedButton(
                        onClick = {
                            haptics.play(Haptic.Tap)
                            draft = WidgetThemeConfig()
                        },
                        modifier = Modifier.height(38.dp),
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Live real-renderer preview stage — updates instantaneously as you pick colours.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(30.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(horizontal = 16.dp, vertical = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                LiveWidgetThemePreview(
                    kind = kind,
                    scheme = previewScheme,
                    settings = settings,
                    theme = draft,
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 6.dp),
            ) {
                OptionGroup("Colour", draft.colour, ColourSource.entries, { it.label }) {
                    haptics.play(Haptic.Segment)
                    draft = draft.copy(colour = it)
                }

                if (draft.colour == ColourSource.PALETTE) {
                    PaletteCarousel(draft.palette) {
                        haptics.play(Haptic.Segment)
                        draft = draft.copy(palette = it)
                    }
                }

                OptionGroup("Appearance", draft.appearance, WidgetAppearance.entries, { it.label }) {
                    haptics.play(Haptic.Segment)
                    draft = draft.copy(
                        appearance = it,
                        amoledBlack = if (it == WidgetAppearance.LIGHT) false else draft.amoledBlack,
                    )
                }

                if (draft.appearance != WidgetAppearance.LIGHT) {
                    Box(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                        SwitchRow(
                            title = "AMOLED pure black",
                            checked = draft.amoledBlack,
                            onChange = { draft = draft.copy(amoledBlack = it) },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { haptics.play(Haptic.Tap); onCancel() },
                    modifier = Modifier.weight(1f).height(56.dp),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { haptics.play(Haptic.Confirm); onSave(draft) },
                    modifier = Modifier.weight(1.6f).height(56.dp),
                ) {
                    Text("Save theme")
                }
            }
        }
    }
}

/**
 * Renders the ACTUAL Canvas artwork for [kind] using [scheme] so what you see in the customizer
 * matches the exact pixels placed on your home screen.
 */
@Composable
private fun LiveWidgetThemePreview(
    kind: WidgetKind,
    scheme: ColorScheme,
    settings: ClockSettings,
    theme: WidgetThemeConfig,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val contrastAccent = remember(scheme) {
        Color(
            WidgetRenderUtils.ensureContrastOn(
                scheme.tertiary.toArgb(),
                scheme.primaryContainer.toArgb(),
                scheme.onPrimaryContainer.toArgb(),
                minRatio = 4.3f,
            ),
        )
    }

    when (kind) {
        WidgetKind.STACKED -> {
            val bmp = remember(scheme, density) {
                val px = (172 * density).roundToInt().coerceAtLeast(172)
                StackedClockWidgetProvider.renderCookieMedallion(px, px, scheme)
            }
            Box(Modifier.size(172.dp), contentAlignment = Alignment.Center) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("07", fontSize = 44.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                    Text("15", fontSize = 44.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = contrastAccent)
                    Spacer(Modifier.height(4.dp))
                    Text("Sat 26 · 6:40a", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                }
            }
        }

        WidgetKind.FLIP -> {
            val bmp = remember(scheme, density) {
                FlipClockWidgetProvider.renderChassisBackdrop(
                    scheme, (324 * density).roundToInt(), (152 * density).roundToInt(), density,
                )
            }
            Box(Modifier.fillMaxWidth().height(152.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("SAT · DEC 26", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                        Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("6:40a", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("07", fontSize = 58.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        }
                        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("15", fontSize = 58.sp, fontWeight = FontWeight.Bold, color = scheme.tertiary)
                        }
                    }
                }
            }
        }

        WidgetKind.EDITORIAL -> {
            Column(
                Modifier.fillMaxWidth().height(136.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("07", fontSize = 62.sp, lineHeight = 62.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                    Text(":", fontSize = 50.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface.copy(alpha = 0.42f))
                    Text("15", fontSize = 62.sp, lineHeight = 62.sp, fontWeight = FontWeight.Bold, color = scheme.tertiary)
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(scheme.surfaceContainerHigh.copy(alpha = 0.90f))
                        .padding(horizontal = 13.dp, vertical = 5.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Sat, Dec 26", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        Text("· 6:40a", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.tertiary)
                    }
                }
            }
        }

        WidgetKind.PILL_DUO -> {
            val bmp = remember(scheme, density) {
                PillDuoWidgetProvider.renderDuoBackdrop(
                    scheme, (324 * density).roundToInt(), (138 * density).roundToInt(), density,
                )
            }
            Box(Modifier.fillMaxWidth().height(138.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(0.62f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("7:15", fontSize = 44.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                        Text("AM · 6:40a", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = contrastAccent)
                    }
                    Column(Modifier.weight(0.38f).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("SAT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer.copy(alpha = 0.78f))
                        Text("26", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                    }
                }
            }
        }

        WidgetKind.HORIZON -> {
            val bmp = remember(scheme, settings, theme, density) {
                val w = (324 * density).roundToInt()
                val h = (156 * density).roundToInt()
                val zone = ZoneId.systemDefault()
                val now = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(22, 15), zone)
                val alarms = listOf(
                    Alarm(1L, LocalTime.of(6, 40), "Gym", DayOfWeek.entries.toSet()),
                    Alarm(2L, LocalTime.of(7, 15), "Work", DayOfWeek.entries.toSet()),
                )
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                    HorizonWidgetProvider.drawHorizonBitmap(
                        context, Canvas(b), settings, alarms, now, w.toFloat(), h.toFloat(), density, theme,
                    )
                }
            }
            Image(bmp.asImageBitmap(), null, Modifier.fillMaxWidth().height(156.dp), contentScale = ContentScale.FillBounds)
        }

        WidgetKind.DAY_PROGRESS -> {
            val snap = remember { DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(15, 25)) }
            val bmp = remember(scheme, density) {
                DayProgressWidgetProvider.renderWideWaveBackdrop(
                    context, scheme, snap, use24h = false,
                    w = (324 * density).roundToInt(), h = (146 * density).roundToInt(), dp = density,
                )
            }
            Box(Modifier.fillMaxWidth().height(146.dp)) {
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
                        Text("3:25", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = scheme.primary)
                        Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 9.dp, vertical = 2.dp)) {
                            Text("Sat, Dec 26", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        }
                    }
                }
            }
        }

        WidgetKind.NEXT_ALARM -> {
            val bmp = remember(scheme, density) {
                val zone = ZoneId.systemDefault()
                val now = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(22, 15), zone)
                val alarm = Alarm(1L, LocalTime.of(6, 40), "Gym", Alarm.WEEKDAYS)
                val next = alarm to now.plusDays(1).with(LocalTime.of(6, 40))
                NextAlarmWidgetProvider.renderCardBackdrop(
                    context, scheme, next, now,
                    (324 * density).roundToInt(), (140 * density).roundToInt(), density,
                )
            }
            Box(Modifier.fillMaxWidth().height(140.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp)) {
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
        }

        WidgetKind.WORLD -> {
            val bmp = remember(scheme, density) {
                WorldClockWidgetProvider.renderCapsulesBackdrop(
                    scheme, listOf(false, true, true),
                    (324 * density).roundToInt(), (140 * density).roundToInt(), density,
                )
            }
            Box(Modifier.fillMaxWidth().height(140.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Row(Modifier.fillMaxSize().padding(2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val samples = listOf(
                        Triple("16:45", "London", "−5½ h") to false,
                        Triple("01:45", "Tokyo", "+3½ h") to true,
                        Triple("08:45", "S.F.", "−13½ h") to true,
                    )
                    samples.forEach { (data, night) ->
                        val ink = if (night) Color(0xFFF5EFFA) else scheme.onPrimaryContainer
                        val acc = if (night) Color(0xFFCDB9FF) else contrastAccent
                        Column(
                            Modifier.weight(1f).fillMaxSize().padding(top = 42.dp, bottom = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Text(data.first, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = ink)
                            Text(data.second, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = ink)
                            Text(data.third, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = acc)
                        }
                    }
                }
            }
        }

        WidgetKind.TIMER -> {
            val bmp = remember(scheme, density) {
                TimerWidgetProvider.renderCardBackdrop(
                    scheme, running = false, active = false, progressFraction = 0f,
                    w = (264 * density).roundToInt(), h = (138 * density).roundToInt(), dp = density,
                )
            }
            Box(Modifier.size(width = 264.dp, height = 138.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Column(Modifier.fillMaxSize().padding(15.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Quick timer", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                        Text("Tap to start", fontSize = 10.5.sp, color = scheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple("1m", scheme.primaryContainer, scheme.onPrimaryContainer),
                            Triple("5m", scheme.tertiaryContainer, scheme.onTertiaryContainer),
                            Triple("10m", scheme.secondaryContainer, scheme.onSecondaryContainer),
                        ).forEach { (lbl, fill, ink) ->
                            Box(Modifier.weight(1f).height(42.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
                                Text(lbl, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = ink)
                            }
                        }
                    }
                }
            }
        }

        WidgetKind.STOPWATCH -> {
            val bmp = remember(scheme, density) {
                StopwatchWidgetProvider.renderChronoBackdrop(
                    scheme, running = true,
                    w = (264 * density).roundToInt(), h = (138 * density).roundToInt(), dp = density,
                )
            }
            Box(Modifier.size(width = 264.dp, height = 138.dp)) {
                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                Column(Modifier.fillMaxSize().padding(15.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Running", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer.copy(alpha = 0.8f))
                        Box(Modifier.clip(CircleShape).background(scheme.tertiaryContainer).padding(horizontal = 8.dp, vertical = 1.dp)) {
                            Text("L2 · 0:36", fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        }
                    }
                    Text("1:24", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f).height(34.dp).clip(CircleShape).background(scheme.onPrimaryContainer), contentAlignment = Alignment.Center) {
                            Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.primaryContainer)
                        }
                        Box(Modifier.weight(1f).height(34.dp).clip(CircleShape).background(scheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                            Text("Lap", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = scheme.onTertiaryContainer)
                        }
                    }
                }
            }
        }

        WidgetKind.ANALOG -> Unit
    }
}
