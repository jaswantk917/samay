package app.materialclock.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialclock.alarm.Notifications
import app.materialclock.core.Alarm
import app.materialclock.core.TimerState
import app.materialclock.core.humanUntil
import app.materialclock.ui.screens.AlarmsScreen
import app.materialclock.ui.screens.StopwatchScreen
import app.materialclock.ui.screens.TimersScreen
import app.materialclock.ui.screens.WorldClockScreen
import app.materialclock.ui.sheets.AddCitySheet
import app.materialclock.ui.sheets.AlarmEditSheet
import app.materialclock.ui.sheets.SettingsSheet
import app.materialclock.ui.theme.ClockTheme
import app.materialclock.ui.util.Haptic
import app.materialclock.ui.util.LocalBlur
import app.materialclock.ui.util.LocalSwipeLock
import app.materialclock.ui.util.SecondaryPageHost
import app.materialclock.ui.util.TransitionOrigin
import app.materialclock.ui.util.edgeBlur
import app.materialclock.ui.util.rememberHaptics
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/** Breathing room between the dock and the navigation bar. */
private val DOCK_CLEARANCE = 20.dp

/**
 * How much of the bottom of every screen the floating dock is standing on.
 * Derived from [DOCK_HEIGHT] so the reserve can never silently drift out of sync.
 */
private val DOCK_RESERVE = DOCK_HEIGHT + DOCK_CLEARANCE + 12.dp

/** Extra comfortable scroll tail below the final alarm tile so it clears the floating dock easily. */
private val ALARMS_BOTTOM_TAIL = 32.dp

enum class Tab(
    val label: String,
    val dockLabel: String,
    val icon: ImageVector,
    val key: String,
) {
    ALARMS("Alarms", "Alarms", Icons.Outlined.Alarm, Notifications.TAB_ALARMS),
    WORLD("World Clock", "World", Icons.Outlined.Public, "world"),
    TIMERS("Timers", "Timers", Icons.Outlined.HourglassEmpty, Notifications.TAB_TIMERS),
    STOPWATCH("Stopwatch", "Stopwatch", Icons.Outlined.Timer, Notifications.TAB_STOPWATCH),
}

private sealed interface SecondaryRoute {
    data class EditAlarm(val draft: Alarm) : SecondaryRoute
    data object Settings : SecondaryRoute
    data object AddCity : SecondaryRoute
}

/**
 * The app shell.
 *
 * Navigation is [ClockDock], a floating pill with a detached add button and no navigation bar, so
 * the alarm grid and the world-clock list run full-bleed to the bottom edge.
 *
 * Every secondary destination (Edit/New Alarm, Settings → Widgets, Add City) opens through
 * [SecondaryPageHost] with a ColorOS-smooth Origin Container Morph and 1:1 Predictive Back.
 */
@Composable
fun ClockApp(
    startTab: String? = null,
    openAddAlarm: Boolean = false,
    launchNonce: Int = 0,
    vm: ClockViewModel = viewModel(),
) {
    val settings by vm.settings.collectAsStateWithLifecycle()

    ClockTheme(settings.theme) {
        CompositionLocalProvider(LocalBlur provides settings.theme.blur) {
            var tab by rememberSaveable {
                mutableStateOf(startTab?.let { k -> Tab.entries.firstOrNull { it.key == k } } ?: Tab.ALARMS)
            }
            var activeRoute by remember { mutableStateOf<SecondaryRoute?>(null) }
            var routeOrigin by remember { mutableStateOf<TransitionOrigin?>(null) }
            var gearBounds by remember { mutableStateOf<Rect?>(null) }
            var addFabBounds by remember { mutableStateOf<Rect?>(null) }
            var addingTimer by remember { mutableStateOf(false) }
            var worldOffsetMinutes by remember { mutableIntStateOf(0) }
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()

            val gearContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
            val gearContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            val fabContainerColor = MaterialTheme.colorScheme.tertiaryContainer
            val fabContentColor = MaterialTheme.colorScheme.onTertiaryContainer

            fun openSecondary(route: SecondaryRoute, origin: TransitionOrigin?) {
                routeOrigin = origin
                activeRoute = route
            }

            // Asked once, on first composition. Denying it costs the notifications and nothing else.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
                LaunchedEffect(Unit) { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }

            val haptics = rememberHaptics()
            val tabs = Tab.entries.filter { it != Tab.WORLD || settings.world.enabled }
            val currentTabs by rememberUpdatedState(tabs)
            val pager = rememberPagerState(initialPage = tabs.indexOf(tab).coerceAtLeast(0)) { tabs.size }
            // Suppress intermediate pager.currentPage hops when tapping a distant dock tab so the
            // floating dock glides directly to the tapped destination in one clean motion.
            var programmaticTarget by remember { mutableStateOf<Int?>(null) }
            LaunchedEffect(pager) {
                snapshotFlow { pager.currentPage }.collect { page ->
                    val target = programmaticTarget
                    if (target == null || target == page) {
                        programmaticTarget = null
                        tab = currentTabs.getOrElse(page) { Tab.ALARMS }
                    }
                }
            }
            LaunchedEffect(pager) {
                snapshotFlow { pager.currentPage }.drop(1).collect { page ->
                    val target = programmaticTarget
                    if (target == null || target == page) {
                        haptics.play(Haptic.Segment)
                    }
                }
            }
            // hiding World Clock shifts the pages; stay on the same tab, or fall back to Alarms
            LaunchedEffect(tabs) { pager.scrollToPage(tabs.indexOf(tab).coerceAtLeast(0)) }

            // Handle notification taps, launcher shortcuts, and AlarmClock intents on singleTask launches.
            LaunchedEffect(launchNonce) {
                startTab?.let { key ->
                    val target = currentTabs.indexOfFirst { it.key == key }
                    if (target >= 0) {
                        tab = currentTabs[target]
                        pager.scrollToPage(target)
                    }
                }
                if (openAddAlarm) {
                    openSecondary(SecondaryRoute.EditAlarm(vm.blankAlarm()), null)
                }
            }

            val density = LocalDensity.current
            var headerHeight by remember { mutableStateOf(120.dp) }

            val alarms by vm.alarms.collectAsStateWithLifecycle()
            val timers by vm.timers.collectAsStateWithLifecycle()
            val timerHistory by vm.timerHistory.collectAsStateWithLifecycle()
            val gestureHints by vm.gestureHints.collectAsStateWithLifecycle()
            val dismissedHorizonKeys by vm.dismissedHorizonKeys.collectAsStateWithLifecycle()
            val calendarEvents by vm.calendarEvents.collectAsStateWithLifecycle()
            val sw by vm.stopwatch.collectAsStateWithLifecycle()
            val minute by rememberWallTicker(60_000L)

            // Refresh opt-in local calendar snapshot whenever Samay returns to the foreground.
            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        vm.refreshCalendarEvents()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            val timerSuggestions = remember(timerHistory, minute) {
                app.materialclock.core.TimerHistory.suggestions(timerHistory, minute)
            }
            val horizonSuggestion = remember(
                alarms,
                calendarEvents,
                minute,
                dismissedHorizonKeys,
                settings.alarms.calendarAwareness,
            ) {
                app.materialclock.core.HorizonSignals.evaluate(
                    alarms = alarms,
                    events = calendarEvents,
                    now = ZonedDateTime.now(),
                    dismissedKeys = dismissedHorizonKeys,
                    calendarEnabled = settings.alarms.calendarAwareness,
                )
            }

            if (timers.isEmpty() && addingTimer) {
                addingTimer = false
            }

            val subtitle = when (tab) {
                Tab.ALARMS -> remember(alarms, minute) {
                    val now = ZonedDateTime.now()
                    alarms.mapNotNull { it.nextFire(now) }.minOrNull()?.let { "Rings in ${humanUntil(now, it)}" }
                }
                Tab.TIMERS -> remember(timers) {
                    val runningCount = timers.count { it.state == TimerState.RUNNING }
                    val pausedCount = timers.size - runningCount
                    when {
                        timers.isEmpty() -> null
                        runningCount > 0 && pausedCount > 0 -> "$runningCount running · $pausedCount paused"
                        runningCount > 0 -> if (runningCount == 1) "1 running" else "$runningCount running"
                        else -> if (pausedCount == 1) "Paused" else "$pausedCount paused"
                    }
                }
                Tab.STOPWATCH -> remember(sw.laps.size) {
                    when (sw.laps.size) {
                        0 -> null
                        1 -> "1 lap"
                        else -> "${sw.laps.size} laps"
                    }
                }
                Tab.WORLD -> remember(worldOffsetMinutes) {
                    if (worldOffsetMinutes == 0) {
                        null
                    } else {
                        val sign = if (worldOffsetMinutes > 0) "+" else "−"
                        val abs = kotlin.math.abs(worldOffsetMinutes)
                        val h = abs / 60
                        val m = abs % 60
                        when {
                            h > 0 && m > 0 -> "Previewing $sign${h}h ${m}m"
                            h > 0 -> "Previewing $sign${h}h"
                            else -> "Previewing $sign${m}m"
                        }
                    }
                }
            }

            SecondaryPageHost(
                activeRoute = activeRoute,
                origin = routeOrigin,
                onDismissRequest = { activeRoute = null },
                rootContent = { rootModifier, airborneRoute ->
                    val liftedAlarmId = (airborneRoute as? SecondaryRoute.EditAlarm)?.draft?.id?.takeIf { it != 0L }
                    val liftedSettings = airborneRoute is SecondaryRoute.Settings
                    val liftedAddFab = (airborneRoute is SecondaryRoute.EditAlarm && airborneRoute.draft.id == 0L && routeOrigin != null) ||
                        (airborneRoute is SecondaryRoute.AddCity && routeOrigin != null)

                    BoxWithConstraints(
                        rootModifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                    ) {
                        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 520.dp
                        val layoutDir = androidx.compose.ui.platform.LocalLayoutDirection.current
                        val cutoutPads = WindowInsets.displayCutout.asPaddingValues()
                        val cutoutStart = cutoutPads.calculateStartPadding(layoutDir)
                        val cutoutEnd = cutoutPads.calculateEndPadding(layoutDir)
                        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val activeDockHeight = if (isCompactLandscape) DOCK_HEIGHT_COMPACT else DOCK_HEIGHT
                        val activeDockClearance = if (isCompactLandscape) 8.dp else DOCK_CLEARANCE
                        val underDock = navBottom + activeDockHeight + activeDockClearance + 10.dp
                        val body = PaddingValues(
                            start = 16.dp + cutoutStart,
                            end = 16.dp + cutoutEnd,
                            top = headerHeight,
                            bottom = underDock + if (isCompactLandscape) 12.dp else ALARMS_BOTTOM_TAIL,
                        )
                        val edgeToEdge = PaddingValues(
                            start = cutoutStart,
                            end = cutoutEnd,
                            top = headerHeight,
                            bottom = underDock,
                        )

                        var swipeLocked by remember { mutableStateOf(false) }
                        val lockSwipes = remember { { locked: Boolean -> swipeLocked = locked } }
                        HorizontalPager(
                            state = pager,
                            userScrollEnabled = !swipeLocked && activeRoute == null,
                            modifier = Modifier.fillMaxSize().edgeBlur(
                                top = headerHeight,
                                bottom = navBottom + activeDockHeight + activeDockClearance,
                            ),
                        ) { page ->
                            CompositionLocalProvider(LocalSwipeLock provides lockSwipes) {
                                when (tabs[page]) {
                                    Tab.ALARMS -> {
                                        AlarmsScreen(
                                            alarms = alarms,
                                            weekStart = settings.alarms.weekStart,
                                            nowMinuteMillis = minute,
                                            suggestion = horizonSuggestion,
                                            hiddenAlarmId = liftedAlarmId,
                                            onToggle = { id ->
                                                val on = alarms.firstOrNull { it.id == id }?.enabled == true
                                                haptics.play(if (on) Haptic.ToggleOff else Haptic.ToggleOn)
                                                vm.toggleAlarm(id)
                                            },
                                            onEdit = { alarm ->
                                                haptics.play(Haptic.Tap)
                                                openSecondary(SecondaryRoute.EditAlarm(alarm), null)
                                            },
                                            onEditWithOrigin = { alarm, origin ->
                                                haptics.play(Haptic.Tap)
                                                openSecondary(SecondaryRoute.EditAlarm(alarm), origin)
                                            },
                                            onCreateAt = { time ->
                                                openSecondary(SecondaryRoute.EditAlarm(vm.blankAlarm(time)), null)
                                            },
                                            onCreateSuggested = { time, title ->
                                                openSecondary(
                                                    SecondaryRoute.EditAlarm(vm.blankAlarm(time = time, label = title)),
                                                    null,
                                                )
                                            },
                                            onDismissSuggestion = vm::dismissHorizonSuggestion,
                                            onSkip = vm::skipNext,
                                            onDismissSnooze = vm::dismissSnooze,
                                            onDelete = { alarm ->
                                                haptics.play(Haptic.Delete)
                                                vm.deleteAlarm(alarm.id)
                                                scope.launch {
                                                    val r = snackbar.showSnackbar(
                                                        message = "Alarm deleted",
                                                        actionLabel = "Undo",
                                                        duration = SnackbarDuration.Short,
                                                    )
                                                    if (r == SnackbarResult.ActionPerformed) {
                                                        vm.saveAlarm(alarm, skipNext = alarm.skipping(ZonedDateTime.now()) != null)
                                                    }
                                                }
                                            },
                                            contentPadding = body,
                                        )
                                    }

                                    Tab.WORLD -> {
                                        val cities by vm.cities.collectAsStateWithLifecycle()
                                        val now by rememberWallTicker()
                                        WorldClockScreen(
                                            cities = cities,
                                            home = vm.homeZone,
                                            nowUtcMillis = now,
                                            offsetMinutes = worldOffsetMinutes,
                                            onOffsetMinutesChange = { worldOffsetMinutes = it },
                                            settings = settings.world,
                                            onRemove = { city ->
                                                haptics.play(Haptic.Delete)
                                                vm.removeCity(city.zone)
                                                scope.launch {
                                                    val r = snackbar.showSnackbar(
                                                        message = "Removed ${city.city}",
                                                        actionLabel = "Undo",
                                                        duration = SnackbarDuration.Short,
                                                    )
                                                    if (r == SnackbarResult.ActionPerformed) vm.addCity(city)
                                                }
                                            },
                                            contentPadding = edgeToEdge,
                                        )
                                    }

                                    Tab.TIMERS -> {
                                        val isTimersVisible = tab == Tab.TIMERS
                                        val hasRunning = timers.any { it.state == TimerState.RUNNING }
                                        val now by rememberElapsedTicker(active = hasRunning && isTimersVisible)
                                        val view = androidx.compose.ui.platform.LocalView.current
                                        val keepScreenOn = isTimersVisible && app.materialclock.core.shouldKeepScreenOnForTimers(timers, now)
                                        androidx.compose.runtime.DisposableEffect(view, keepScreenOn) {
                                            if (keepScreenOn) {
                                                view.keepScreenOn = true
                                            }
                                            onDispose {
                                                if (keepScreenOn) {
                                                    view.keepScreenOn = false
                                                }
                                            }
                                        }
                                        TimersScreen(
                                            timers = timers,
                                            adding = addingTimer,
                                            draft = vm.draftDuration,
                                            suggestions = timerSuggestions,
                                            showSwipeHint = !gestureHints.timerSwipeSeen,
                                            nowElapsedMillis = now,
                                            onDigit = { haptics.play(Haptic.Tap); vm.pressDigit(it) },
                                            onBackspace = { haptics.play(Haptic.Tap); vm.backspace() },
                                            onClear = { haptics.play(Haptic.Delete); vm.clearDraft() },
                                            onWind = vm::windToSeconds,
                                            onTimerSwiped = vm::markTimerSwipeSeen,
                                            onForgetSuggestion = vm::forgetTimerSuggestion,
                                            onStart = {
                                                if (!vm.draftDuration.isZero) {
                                                    haptics.play(Haptic.Confirm)
                                                    addingTimer = false
                                                    vm.startTimer()
                                                }
                                            },
                                            onCancelAdd = { haptics.play(Haptic.Tap); addingTimer = false },
                                            onPauseResume = { id ->
                                                val isRunning = timers.firstOrNull { it.id == id }?.state == TimerState.RUNNING
                                                haptics.play(if (isRunning) Haptic.ToggleOff else Haptic.ToggleOn)
                                                vm.pauseOrResumeTimer(id)
                                            },
                                            onAddTen = { id -> haptics.play(Haptic.Tap); vm.addTenSeconds(id) },
                                            onRename = { id, label -> vm.renameTimer(id, label) },
                                            onCancel = { id -> haptics.play(Haptic.Delete); vm.cancelTimer(id) },
                                            contentPadding = edgeToEdge,
                                        )
                                    }

                                    Tab.STOPWATCH -> {
                                        val now by rememberElapsedTicker(active = sw.running)
                                        StopwatchScreen(
                                            stopwatch = sw,
                                            nowElapsedMillis = now,
                                            onToggle = {
                                                haptics.play(if (sw.running) Haptic.ToggleOff else Haptic.ToggleOn)
                                                vm.toggleStopwatch()
                                            },
                                            onLap = { haptics.play(Haptic.Tap); vm.lap() },
                                            onReset = { haptics.play(Haptic.Delete); vm.resetStopwatch() },
                                            contentPadding = edgeToEdge,
                                        )
                                    }
                                }
                            }
                        }

                        Header(
                            title = tab.label,
                            subtitle = subtitle,
                            hideSettings = liftedSettings,
                            compact = isCompactLandscape,
                            onSettings = {
                                haptics.play(Haptic.Tap)
                                openSecondary(
                                    SecondaryRoute.Settings,
                                    gearBounds?.let {
                                        TransitionOrigin(
                                            bounds = it,
                                            cornerRadius = 24.dp,
                                            containerColor = gearContainerColor,
                                            icon = Icons.Rounded.Settings,
                                            iconTint = gearContentColor,
                                            iconSize = 24.dp,
                                        )
                                    },
                                )
                            },
                            onSettingsBoundsChanged = { bounds ->
                                if (activeRoute == null && airborneRoute == null) gearBounds = bounds
                            },
                            modifier = Modifier.onSizeChanged { headerHeight = with(density) { it.height.toDp() } },
                        )
                        // the list blurs right up under the clock; a soft fade keeps the clock readable
                        val surface = MaterialTheme.colorScheme.surface
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .windowInsetsTopHeight(WindowInsets.statusBars)
                                .background(Brush.verticalGradient(0f to surface.copy(alpha = 0.75f), 1f to surface.copy(alpha = 0f))),
                        )

                        val showAdd = tab == Tab.ALARMS || tab == Tab.WORLD || (tab == Tab.TIMERS && timers.isNotEmpty() && !addingTimer)
                        ClockDock(
                            destinations = tabs,
                            selected = tab,
                            onSelect = { t ->
                                if (t != Tab.TIMERS) addingTimer = false
                                val targetIdx = tabs.indexOf(t)
                                if (targetIdx >= 0 && t != tab) {
                                    tab = t
                                    programmaticTarget = targetIdx
                                    haptics.play(Haptic.Segment)
                                    scope.launch {
                                        try {
                                            pager.animateScrollToPage(targetIdx)
                                        } finally {
                                            if (programmaticTarget == targetIdx) programmaticTarget = null
                                        }
                                    }
                                }
                            },
                            showAdd = showAdd,
                            hideAdd = liftedAddFab,
                            compact = isCompactLandscape,
                            addLabel = when (tab) {
                                Tab.WORLD -> "Add city"
                                Tab.TIMERS -> "Add timer"
                                else -> "Add alarm"
                            },
                            onAdd = {
                                haptics.play(Haptic.Tap)
                                val fabOrigin = addFabBounds?.let {
                                    TransitionOrigin(
                                        bounds = it,
                                        cornerRadius = 24.dp,
                                        containerColor = fabContainerColor,
                                        icon = Icons.Rounded.Add,
                                        iconTint = fabContentColor,
                                        iconSize = 28.dp,
                                    )
                                }
                                when (tab) {
                                    Tab.WORLD -> openSecondary(SecondaryRoute.AddCity, fabOrigin)
                                    Tab.TIMERS -> {
                                        vm.clearDraft()
                                        addingTimer = true
                                    }
                                    else -> openSecondary(SecondaryRoute.EditAlarm(vm.blankAlarm()), fabOrigin)
                                }
                            },
                            onAddBoundsChanged = { bounds ->
                                if (activeRoute == null && airborneRoute == null) addFabBounds = bounds
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = activeDockClearance),
                        )

                        SnackbarHost(
                            snackbar,
                            Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = activeDockHeight + activeDockClearance + 8.dp),
                        )
                    }
                },
                pageContent = { route ->
                    when (route) {
                        is SecondaryRoute.EditAlarm -> {
                            AlarmEditSheet(
                                initial = route.draft,
                                weekStart = settings.alarms.weekStart,
                                showSwipeHint = !gestureHints.numberSwipeSeen,
                                onNumberSwiped = vm::markNumberSwipeSeen,
                                onDismiss = { activeRoute = null },
                                onSave = { alarm, skip -> vm.saveAlarm(alarm, skip) },
                                onDelete = if (route.draft.id == 0L) null else ({ id -> vm.deleteAlarm(id) }),
                            )
                        }

                        SecondaryRoute.Settings -> {
                            SettingsSheet(
                                settings = settings,
                                onChange = vm::updateSettings,
                                onDismiss = { activeRoute = null },
                            )
                        }

                        SecondaryRoute.AddCity -> {
                            val cities by vm.cities.collectAsStateWithLifecycle()
                            val now by rememberWallTicker(60_000L)
                            AddCitySheet(
                                existing = cities,
                                nowUtcMillis = now,
                                onAdd = vm::addCity,
                                onDismiss = { activeRoute = null },
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun Header(
    title: String,
    subtitle: String?,
    onSettings: () -> Unit,
    hideSettings: Boolean = false,
    compact: Boolean = false,
    onSettingsBoundsChanged: (Rect) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val surface = MaterialTheme.colorScheme.surface
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to surface.copy(alpha = 0.8f), 0.65f to surface.copy(alpha = 0.6f), 1f to surface.copy(alpha = 0f)))
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(bottom = if (compact) 4.dp else 10.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = if (compact) 20.dp else 24.dp,
                    end = 12.dp,
                    top = if (compact) 4.dp else 8.dp,
                    bottom = if (compact) 2.dp else 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (compact) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AnimatedContent(title, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "title") {
                        Text(it, style = MaterialTheme.typography.headlineMediumEmphasized, color = MaterialTheme.colorScheme.onSurface)
                    }
                    AnimatedVisibility(subtitle != null) {
                        AnimatedContent(
                            subtitle.orEmpty(),
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "subtitle",
                        ) {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                Column(Modifier.weight(1f)) {
                    AnimatedContent(title, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "title") {
                        Text(it, style = MaterialTheme.typography.displaySmallEmphasized, color = MaterialTheme.colorScheme.onSurface)
                    }
                    AnimatedVisibility(subtitle != null) {
                        AnimatedContent(
                            subtitle.orEmpty(),
                            transitionSpec = {
                                (slideInVertically { it / 2 } + fadeIn()) togetherWith
                                    (slideOutVertically { -it / 2 } + fadeOut())
                            },
                            label = "subtitle",
                        ) {
                            Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            val press = remember { MutableInteractionSource() }
            FilledTonalIconButton(
                onClick = onSettings,
                shapes = androidx.compose.material3.IconButtonDefaults.shapes(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    pressedShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                ),
                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                interactionSource = press,
                modifier = Modifier
                    .size(if (compact) 42.dp else 48.dp)
                    .onGloballyPositioned { coords -> onSettingsBoundsChanged(coords.boundsInRoot()) }
                    .graphicsLayer { alpha = if (hideSettings) 0f else 1f },
            ) { Icon(Icons.Rounded.Settings, "Settings") }
        }
    }
}
