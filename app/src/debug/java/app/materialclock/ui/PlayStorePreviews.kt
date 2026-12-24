package app.materialclock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.materialclock.core.Alarm
import app.materialclock.core.ClockTimer
import app.materialclock.core.HorizonSuggestion
import app.materialclock.core.Lap
import app.materialclock.core.Stopwatch
import app.materialclock.core.TimerState
import app.materialclock.core.TimerSuggestion
import app.materialclock.core.WorldCity
import app.materialclock.data.ClockSettings
import app.materialclock.data.DarkMode
import app.materialclock.data.ThemeSettings
import app.materialclock.data.WeekStart
import app.materialclock.data.WorldClockSettings
import app.materialclock.ui.screens.AlarmsScreen
import app.materialclock.ui.screens.StopwatchScreen
import app.materialclock.ui.screens.TimersScreen
import app.materialclock.ui.screens.WorldClockScreen
import app.materialclock.ui.sheets.SettingsSheetContent
import app.materialclock.ui.sheets.WidgetsSheetContent
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.theme.Palette
import app.materialclock.ui.util.LocalBlur
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

private const val PHONE_SPEC = "spec:width=412dp,height=915dp,dpi=420"

@Composable
private fun PreviewShell(
    tab: Tab,
    subtitle: String?,
    theme: ThemeSettings,
    showAdd: Boolean = tab == Tab.ALARMS || tab == Tab.WORLD,
    content: @Composable (PaddingValues, PaddingValues) -> Unit,
) {
    ClockTheme(theme) {
        CompositionLocalProvider(LocalBlur provides false) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                val topPad = 128.dp
                val bottomPad = 104.dp
                content(
                    PaddingValues(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad),
                    PaddingValues(top = topPad, bottom = bottomPad),
                )

                // Match ClockApp header cleanly with a realistic status-bar inset.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 24.dp, end = 12.dp, top = 46.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    FilledTonalIconButton(
                        onClick = {},
                        shapes = IconButtonDefaults.shapes(
                            shape = CircleShape,
                            pressedShape = RoundedCornerShape(14.dp),
                        ),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Rounded.Settings, "Settings")
                    }
                }

                ClockDock(
                    destinations = Tab.entries,
                    selected = tab,
                    onSelect = {},
                    showAdd = showAdd,
                    addLabel = "Add",
                    onAdd = {},
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 28.dp),
                )
            }
        }
    }
}

@Preview(name = "01_Alarms_Horizon", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore01AlarmsHorizon() {
    val zone = ZoneId.systemDefault()
    val now = ZonedDateTime.of(LocalDate.of(2026, 12, 25), LocalTime.of(21, 15), zone)
    val morningAlarm = Alarm(
        id = 1L,
        time = LocalTime.of(6, 45),
        label = "Morning run",
        days = Alarm.WEEKDAYS + DayOfWeek.SATURDAY,
        enabled = true,
    )
    val alarms = listOf(
        morningAlarm,
        Alarm(
            id = 2L,
            time = LocalTime.of(8, 30),
            label = "Standup",
            days = Alarm.WEEKDAYS,
            enabled = true,
        ),
        Alarm(
            id = 3L,
            time = LocalTime.of(13, 15),
            label = "Lunch break",
            days = emptySet(),
            enabled = false,
        ),
        Alarm(
            id = 4L,
            time = LocalTime.of(17, 30),
            label = "Stretch",
            days = DayOfWeek.entries.toSet(),
            enabled = true,
        ),
    )
    val weekendSkip = HorizonSuggestion.SkipAlarm(
        alarm = morningAlarm,
        fireAt = now.plusDays(1).with(LocalTime.of(6, 45)),
        reason = "Saturday tomorrow",
        fromCalendar = false,
        dismissKey = "preview-skip",
    )
    PreviewShell(
        tab = Tab.ALARMS,
        subtitle = "Rings in 9 h 30 min",
        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT),
    ) { body, _ ->
        AlarmsScreen(
            alarms = alarms,
            weekStart = WeekStart.MONDAY,
            nowMinuteMillis = now.toInstant().toEpochMilli(),
            suggestion = weekendSkip,
            onToggle = {},
            onEdit = {},
            onDelete = {},
            onSkip = { _, _ -> },
            contentPadding = body,
        )
    }
}

@Preview(name = "02_Timers_Winder", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore02TimersWinder() {
    val suggestions = listOf(
        TimerSuggestion(durationSeconds = 300, count = 7, lastStartedAtMillis = 10_000L),
        TimerSuggestion(durationSeconds = 900, count = 5, lastStartedAtMillis = 9_000L),
        TimerSuggestion(durationSeconds = 1500, count = 4, lastStartedAtMillis = 8_000L),
    )
    PreviewShell(
        tab = Tab.TIMERS,
        subtitle = null,
        showAdd = false,
        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK),
    ) { _, edgeToEdge ->
        TimersScreen(
            timers = emptyList(),
            adding = false,
            draft = Duration.ofMinutes(15),
            suggestions = suggestions,
            showSwipeHint = true,
            nowElapsedMillis = 100_000L,
            onDigit = {},
            onBackspace = {},
            onClear = {},
            onWind = {},
            onStart = {},
            onCancelAdd = {},
            onPauseResume = {},
            onAddTen = {},
            onRename = { _, _ -> },
            onCancel = {},
            contentPadding = edgeToEdge,
        )
    }
}

@Preview(name = "03_Timer_Running", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore03TimerRunning() {
    val nowElapsed = 500_000L
    val timers = listOf(
        ClockTimer(
            id = 1L,
            label = "Pour-over coffee",
            total = Duration.ofMinutes(4),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowElapsed + Duration.ofSeconds(168).toMillis(),
        ),
    )
    PreviewShell(
        tab = Tab.TIMERS,
        subtitle = "1 running",
        showAdd = true,
        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT),
    ) { _, edgeToEdge ->
        TimersScreen(
            timers = timers,
            adding = false,
            draft = Duration.ZERO,
            nowElapsedMillis = nowElapsed,
            onDigit = {},
            onBackspace = {},
            onClear = {},
            onWind = {},
            onStart = {},
            onCancelAdd = {},
            onPauseResume = {},
            onAddTen = {},
            onRename = { _, _ -> },
            onCancel = {},
            contentPadding = edgeToEdge,
        )
    }
}

@Preview(name = "04_World_Clock", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore04WorldClock() {
    val home = ZoneId.of("Asia/Kolkata")
    val nowUtc = ZonedDateTime.of(LocalDate.of(2026, 12, 24), LocalTime.of(14, 35), home)
        .toInstant()
        .toEpochMilli()
    val cities = listOf(
        WorldCity(ZoneId.of("Europe/London"), "London", "United Kingdom"),
        WorldCity(ZoneId.of("Asia/Tokyo"), "Tokyo", "Japan"),
        WorldCity(ZoneId.of("America/Los_Angeles"), "San Francisco", "United States"),
    )
    PreviewShell(
        tab = Tab.WORLD,
        subtitle = null,
        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK),
    ) { _, edgeToEdge ->
        WorldClockScreen(
            cities = cities,
            home = home,
            nowUtcMillis = nowUtc,
            offsetMinutes = 0,
            onOffsetMinutesChange = {},
            settings = WorldClockSettings(),
            onRemove = {},
            contentPadding = edgeToEdge,
        )
    }
}

@Preview(name = "05_Widgets_Gallery", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore05WidgetsGallery() {
    Box(Modifier.fillMaxSize()) {
        PlayStore01AlarmsHorizon()
        ClockTheme(ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.36f)),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    CircleShape,
                                ),
                        )
                        Spacer(Modifier.height(14.dp))
                        WidgetsSheetContent(canPin = true)
                    }
                }
            }
        }
    }
}

@Preview(name = "06_Settings_And_Themes", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore06SettingsAndThemes() {
    ClockTheme(ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK)) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize().padding(top = 48.dp)) {
                SettingsSheetContent(
                    settings = ClockSettings(
                        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.DARK),
                    ),
                )
            }
        }
    }
}

@Preview(name = "07_Stopwatch", device = PHONE_SPEC, showBackground = true)
@Composable
fun PlayStore07Stopwatch() {
    val nowElapsed = 200_000L
    val sw = Stopwatch(
        running = true,
        startedAtElapsed = nowElapsed - 84_680L,
        accumulated = Duration.ZERO,
        laps = listOf(
            Lap(3, Duration.ofMillis(26_410), Duration.ofMillis(84_680)),
            Lap(2, Duration.ofMillis(30_150), Duration.ofMillis(58_270)),
            Lap(1, Duration.ofMillis(28_120), Duration.ofMillis(28_120)),
        ),
    )
    PreviewShell(
        tab = Tab.STOPWATCH,
        subtitle = "3 laps",
        showAdd = false,
        theme = ThemeSettings(palette = Palette.CONCEPT, darkMode = DarkMode.LIGHT),
    ) { _, edgeToEdge ->
        StopwatchScreen(
            stopwatch = sw,
            nowElapsedMillis = nowElapsed,
            onToggle = {},
            onLap = {},
            onReset = {},
            contentPadding = edgeToEdge,
        )
    }
}
