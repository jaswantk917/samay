package app.materialclock.ui.sheets

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.AvTimer
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.materialclock.alarm.AlarmRingActivity
import app.materialclock.data.ClockSettings
import app.materialclock.data.DarkMode
import app.materialclock.data.HourFormat
import app.materialclock.data.WeekStart
import app.materialclock.ui.theme.Palette
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.NestedDepthPushHost
import app.materialclock.ui.util.SecondaryPageTopBar
import app.materialclock.ui.util.rememberHaptics
import app.materialclock.ui.util.stateMorph

/**
 * The shared suite Settings secondary page.
 *
 * Follows the suite's visual-first M3 Expressive rules in `DESIGN.md`: segmented `24 dp / 4 dp`
 * card groups, a visual Look hero card (theme selector + morphing swatches), zero explanatory
 * prose under self-evident rows, inline-expanding value pills, and a ColorOS-smooth Level-2
 * parallel depth push into Widgets Studio with 1:1 Predictive Back support.
 */
@Composable
fun SettingsSheet(
    settings: ClockSettings,
    onChange: ((ClockSettings) -> ClockSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var expandedKey by remember { mutableStateOf<String?>(null) }
    var showWidgets by remember { mutableStateOf(false) }
    fun toggle(key: String) {
        expandedKey = if (expandedKey == key) null else key
    }

    NestedDepthPushHost(
        visible = showWidgets,
        onDismissRequest = { showWidgets = false },
        parentContent = { parentModifier ->
            Column(
                modifier = parentModifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                SecondaryPageTopBar(
                    title = "Settings",
                    onNavigateUp = onDismiss,
                )
                SettingsSheetContent(
                    settings = settings,
                    expandedKey = expandedKey,
                    showTitle = false,
                    onToggleExpand = ::toggle,
                    onOpenWidgets = { showWidgets = true },
                    onChange = onChange,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        childContent = {
            WidgetsSheet(settings = settings, onDismiss = { showWidgets = false })
        },
    )
}

@Composable
internal fun SettingsSheetContent(
    settings: ClockSettings,
    expandedKey: String? = null,
    showTitle: Boolean = true,
    onToggleExpand: (String) -> Unit = {},
    onOpenWidgets: () -> Unit = {},
    onChange: ((ClockSettings) -> ClockSettings) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .padding(bottom = 28.dp),
    ) {
        if (showTitle) {
            Text(
                "Settings",
                style = MaterialTheme.typography.headlineMediumEmphasized,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }

        LookSection(settings, onChange)
        AlarmSection(settings, expandedKey, onToggleExpand, onChange)
        TimerSection(settings, onChange)
        MoreSection(
            settings = settings,
            expandedKey = expandedKey,
            onToggleExpand = onToggleExpand,
            onOpenWidgets = onOpenWidgets,
            onChange = onChange,
        )
        SuiteFooter()
    }
}

@Composable
private fun LookSection(
    settings: ClockSettings,
    onChange: ((ClockSettings) -> ClockSettings) -> Unit,
) {
    val showPureBlack = settings.theme.darkMode != DarkMode.LIGHT
    val effectiveDark = when (settings.theme.darkMode) {
        DarkMode.SYSTEM -> isSystemInDarkTheme()
        DarkMode.LIGHT -> false
        DarkMode.DARK -> true
    }

    SettingsSectionLabel("Look")
    SettingsGroup {
        // Hero visual card: 3-way theme mode strip + morphing colour swatches, zero explanatory prose.
        SettingsCard(position = CardPosition.TOP) {
            ThemeModeStrip(
                selected = settings.theme.darkMode,
                onSelect = { mode -> onChange { it.copy(theme = it.theme.copy(darkMode = mode)) } },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
            )
            PaletteRow(
                dark = effectiveDark,
                dynamic = settings.theme.dynamicColor,
                selected = settings.theme.palette,
                onDynamic = { onChange { it.copy(theme = it.theme.copy(dynamicColor = true)) } },
                onSelect = { v -> onChange { it.copy(theme = it.theme.copy(palette = v, dynamicColor = false)) } },
            )
        }

        if (showPureBlack) {
            SettingsSwitchRow(
                icon = Icons.Rounded.DarkMode,
                title = "Pure black",
                checked = settings.theme.amoledBlack,
                position = CardPosition.MIDDLE,
                onChange = { v -> onChange { it.copy(theme = it.theme.copy(amoledBlack = v)) } },
            )
        }

        SettingsSwitchRow(
            icon = Icons.Rounded.BlurOn,
            title = "Edge blur",
            checked = settings.theme.blur,
            position = CardPosition.BOTTOM,
            onChange = { v -> onChange { it.copy(theme = it.theme.copy(blur = v)) } },
        )
    }
}

@Composable
private fun ThemeModeStrip(
    selected: DarkMode,
    onSelect: (DarkMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val entries = listOf(
        Triple(DarkMode.SYSTEM, "Auto", Icons.Rounded.BrightnessAuto),
        Triple(DarkMode.LIGHT, "Light", Icons.Rounded.LightMode),
        Triple(DarkMode.DARK, "Dark", Icons.Rounded.DarkMode),
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        entries.forEachIndexed { i, (mode, label, icon) ->
            ToggleButton(
                checked = selected == mode,
                onCheckedChange = {
                    if (selected != mode) {
                        haptics.play(Haptic.Segment)
                        onSelect(mode)
                    }
                },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLargeEmphasized)
            }
        }
    }
}

@Composable
private fun AlarmSection(
    settings: ClockSettings,
    expandedKey: String?,
    onToggleExpand: (String) -> Unit,
    onChange: ((ClockSettings) -> ClockSettings) -> Unit,
) {
    val context = LocalContext.current
    val needsFullScreen = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        context.getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() == false

    SettingsSectionLabel("Alarms")
    SettingsGroup {
        if (needsFullScreen) {
            SettingsActionRow(
                icon = Icons.Rounded.Fullscreen,
                title = "Full-screen alarms",
                subtitle = "Allow over lock screen",
                trailingText = "Allow",
                position = CardPosition.TOP,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                badgeColor = MaterialTheme.colorScheme.tertiary,
                badgeIconColor = MaterialTheme.colorScheme.onTertiary,
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                                .setData(Uri.parse("package:${context.packageName}"))
                        )
                    }
                },
            )
        }

        SettingsChoiceRow(
            icon = Icons.Rounded.Snooze,
            title = "Snooze",
            selected = settings.alarms.snoozeMinutes,
            options = listOf(5, 10, 15, 20, 30),
            valueLabel = { "$it min" },
            expanded = expandedKey == "snooze",
            position = if (needsFullScreen) CardPosition.MIDDLE else CardPosition.TOP,
            onToggleExpand = { onToggleExpand("snooze") },
            onSelect = { v ->
                onChange { it.copy(alarms = it.alarms.copy(snoozeMinutes = v)) }
                onToggleExpand("snooze")
            },
        )

        SettingsChoiceRow(
            icon = Icons.Rounded.AlarmOff,
            title = "Silence after",
            selected = settings.alarms.silenceAfterMinutes,
            options = listOf(5, 10, 15, 30, 0),
            valueLabel = { if (it == 0) "Never" else "$it min" },
            expanded = expandedKey == "silence",
            position = CardPosition.MIDDLE,
            onToggleExpand = { onToggleExpand("silence") },
            onSelect = { v ->
                onChange { it.copy(alarms = it.alarms.copy(silenceAfterMinutes = v)) }
                onToggleExpand("silence")
            },
        )

        SettingsChoiceRow(
            icon = Icons.Rounded.GraphicEq,
            title = "Gradual volume",
            selected = settings.alarms.gradualVolumeSeconds,
            options = listOf(0, 15, 30, 60),
            valueLabel = { if (it == 0) "Off" else "$it s" },
            expanded = expandedKey == "gradual",
            position = CardPosition.MIDDLE,
            onToggleExpand = { onToggleExpand("gradual") },
            onSelect = { v ->
                onChange { it.copy(alarms = it.alarms.copy(gradualVolumeSeconds = v)) }
                onToggleExpand("gradual")
            },
        )

        SettingsChoiceRow(
            icon = Icons.Rounded.CalendarMonth,
            title = "Week starts",
            selected = settings.alarms.weekStart,
            options = WeekStart.entries,
            valueLabel = { if (it == WeekStart.SYSTEM) "Phone" else it.label.take(3) },
            expanded = expandedKey == "weekStart",
            position = CardPosition.MIDDLE,
            onToggleExpand = { onToggleExpand("weekStart") },
            onSelect = { v ->
                onChange { it.copy(alarms = it.alarms.copy(weekStart = v)) }
                onToggleExpand("weekStart")
            },
        )

        var calendarGranted by remember { mutableStateOf(app.materialclock.data.LocalCalendarReader.hasPermission(context)) }
        val calendarPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            calendarGranted = granted
            onChange { it.copy(alarms = it.alarms.copy(calendarAwareness = granted)) }
        }
        SettingsSwitchRow(
            icon = Icons.AutoMirrored.Rounded.EventNote,
            title = "Calendar awareness",
            checked = settings.alarms.calendarAwareness && calendarGranted,
            position = CardPosition.MIDDLE,
            onChange = { enable ->
                if (!enable) {
                    onChange { it.copy(alarms = it.alarms.copy(calendarAwareness = false)) }
                } else if (calendarGranted) {
                    onChange { it.copy(alarms = it.alarms.copy(calendarAwareness = true)) }
                } else {
                    calendarPermLauncher.launch(android.Manifest.permission.READ_CALENDAR)
                }
            },
        )

        SettingsActionRow(
            icon = Icons.Rounded.NotificationsActive,
            title = "Preview alarm screen",
            trailingText = "Test",
            position = CardPosition.BOTTOM,
            onClick = {
                context.startActivity(AlarmRingActivity.previewIntent(context))
            },
        )
    }
}

@Composable
private fun TimerSection(
    settings: ClockSettings,
    onChange: ((ClockSettings) -> ClockSettings) -> Unit,
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            onChange { it.copy(timers = it.timers.copy(soundUri = picked?.toString() ?: SILENT)) }
        }
    }

    val soundName = remember(settings.timers.soundUri) {
        when (val u = settings.timers.soundUri) {
            null -> "Default"
            SILENT -> "Silent"
            else -> runCatching {
                RingtoneManager.getRingtone(context, Uri.parse(u))?.getTitle(context)
            }.getOrNull() ?: "Default"
        }
    }

    SettingsSectionLabel("Timers")
    SettingsGroup {
        SettingsActionRow(
            icon = Icons.Rounded.MusicNote,
            title = "Sound",
            trailingText = soundName,
            position = CardPosition.TOP,
            onClick = {
                picker.launch(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Timer sound")
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                )
            },
        )

        SettingsSwitchRow(
            icon = Icons.Rounded.Vibration,
            title = "Vibrate",
            checked = settings.timers.vibrate,
            position = CardPosition.BOTTOM,
            onChange = { v -> onChange { it.copy(timers = it.timers.copy(vibrate = v)) } },
        )
    }
}

@Composable
private fun MoreSection(
    settings: ClockSettings,
    expandedKey: String?,
    onToggleExpand: (String) -> Unit,
    onOpenWidgets: () -> Unit,
    onChange: ((ClockSettings) -> ClockSettings) -> Unit,
) {
    val worldOn = settings.world.enabled

    // Count visible rows so corners stay crisp regardless of whether World Clock sub-rows are shown.
    val total = 1 + (if (worldOn) 2 else 0) + 1 + 1
    var cursor = 0

    SettingsSectionLabel("More")
    SettingsGroup {
        SettingsSwitchRow(
            icon = Icons.Rounded.Public,
            title = "World Clock",
            checked = worldOn,
            position = cardPosition(cursor++, total),
            onChange = { v -> onChange { it.copy(world = it.world.copy(enabled = v)) } },
        )

        if (worldOn) {
            SettingsSwitchRow(
                icon = Icons.Rounded.AvTimer,
                title = "Seconds",
                checked = settings.world.showSeconds,
                position = cardPosition(cursor++, total),
                onChange = { v -> onChange { it.copy(world = it.world.copy(showSeconds = v)) } },
            )

            SettingsChoiceRow(
                icon = Icons.Rounded.Schedule,
                title = "Time format",
                selected = settings.world.hourFormat,
                options = HourFormat.entries,
                valueLabel = {
                    when (it) {
                        HourFormat.SYSTEM -> "Phone"
                        HourFormat.H12 -> "12-hour"
                        HourFormat.H24 -> "24-hour"
                    }
                },
                expanded = expandedKey == "hourFormat",
                position = cardPosition(cursor++, total),
                onToggleExpand = { onToggleExpand("hourFormat") },
                onSelect = { v ->
                    onChange { it.copy(world = it.world.copy(hourFormat = v)) }
                    onToggleExpand("hourFormat")
                },
            )
        }

        SettingsActionRow(
            icon = Icons.Rounded.Widgets,
            title = "Widgets",
            trailingText = "${app.materialclock.widget.WidgetKind.entries.size}",
            position = cardPosition(cursor++, total),
            onClick = onOpenWidgets,
        )

        LicencesRow(position = cardPosition(cursor, total))
    }
}

@Composable
private fun PaletteRow(
    dark: Boolean,
    dynamic: Boolean,
    selected: Palette,
    onDynamic: () -> Unit,
    onSelect: (Palette) -> Unit,
) {
    val context = LocalContext.current
    val wallpaper = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    LazyRow(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = Palette.CONCEPT.name) {
            Swatch(
                name = Palette.CONCEPT.displayName,
                scheme = if (dark) Palette.CONCEPT.dark else Palette.CONCEPT.light,
                selected = !dynamic && selected == Palette.CONCEPT,
                onClick = { onSelect(Palette.CONCEPT) },
            )
        }
        if (wallpaper != null) {
            item(key = "wallpaper") {
                Swatch("Wallpaper", wallpaper, dynamic, onDynamic)
            }
        }
        items(Palette.entries.filter { it != Palette.CONCEPT }, key = { it.name }) { palette ->
            Swatch(
                name = palette.displayName,
                scheme = if (dark) palette.dark else palette.light,
                selected = !dynamic && palette == selected,
                onClick = { onSelect(palette) },
            )
        }
    }
}

/** The chosen palette swells from a circle into a cookie, so the pick reads by shape, not only a tick. */
@Composable
private fun Swatch(
    name: String,
    scheme: ColorScheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val haptics = rememberHaptics()
    val shape = stateMorph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided, selected)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(50.dp)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        0f to scheme.primary,
                        0.5f to scheme.tertiary,
                        1f to scheme.secondary,
                    )
                )
                .clickable(role = Role.RadioButton) {
                    if (!selected) haptics.play(Haptic.Segment)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.AnimatedVisibility(selected, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
