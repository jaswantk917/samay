package app.materialclock.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.materialclock.alarm.AlarmScheduler
import app.materialclock.alarm.AlarmService
import app.materialclock.alarm.ClockSurfaces
import app.materialclock.alarm.Notifications
import app.materialclock.alarm.TimerScheduler
import app.materialclock.core.Alarm
import app.materialclock.core.CalendarEvent
import app.materialclock.core.ClockTimer
import app.materialclock.core.Lap
import app.materialclock.core.Stopwatch
import app.materialclock.core.TimerRun
import app.materialclock.core.TimerState
import app.materialclock.core.WorldCity
import app.materialclock.data.ClockSettings
import app.materialclock.data.ClockStore
import app.materialclock.data.GestureHints
import app.materialclock.data.LocalCalendarReader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A frame-paced clock, for anything that has to look continuous.
 *
 * `withFrameMillis` rather than a fixed `delay`: the stopwatch shows hundredths, and a counter
 * sampled on its own schedule beats against the display's refresh and visibly stutters. Tying the
 * read to Compose's own frame clock gives one sample per drawn frame, which is both the minimum
 * needed and the maximum useful. It also stops on its own when the composition leaves the screen.
 */
@Composable
fun rememberElapsedTicker(active: Boolean = true): State<Long> =
    produceState(initialValue = SystemClock.elapsedRealtime(), active) {
        while (active) {
            withFrameMillis { }
            value = SystemClock.elapsedRealtime()
        }
    }

/**
 * A wall-clock ticker at [periodMillis].
 *
 * The world clock and the alarm list change once a second at most, and waking every frame to
 * re-derive six time zones would burn battery for nothing. It re-aligns to the second boundary
 * each tick so the displayed seconds turn over when they should rather than drifting.
 */
@Composable
fun rememberWallTicker(periodMillis: Long = 1000L): State<Long> =
    produceState(initialValue = System.currentTimeMillis(), periodMillis) {
        while (true) {
            val now = System.currentTimeMillis()
            value = now
            delay(periodMillis - (now % periodMillis))
        }
    }

/**
 * The whole app's state, read from and written to [ClockStore].
 *
 * Nothing is held in memory as the source of truth. Every mutation writes the store and the flows
 * come back around. That is what makes a notification button, a widget tap, a voice intent, and
 * an on-screen button the same operation.
 */
class ClockViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ClockStore(app)
    private val ctx get() = getApplication<Application>()

    val settings: StateFlow<ClockSettings> =
        store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, ClockSettings())
    val alarms: StateFlow<List<Alarm>> =
        store.alarms.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val cities: StateFlow<List<WorldCity>> =
        store.cities.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val timers: StateFlow<List<ClockTimer>> =
        store.timers.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val timerHistory: StateFlow<List<TimerRun>> =
        store.timerHistory.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val gestureHints: StateFlow<GestureHints> =
        store.gestureHints.stateIn(viewModelScope, SharingStarted.Eagerly, GestureHints())
    val dismissedHorizonKeys: StateFlow<Set<String>> =
        store.dismissedHorizonKeys.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val stopwatch: StateFlow<Stopwatch> =
        store.stopwatch.stateIn(viewModelScope, SharingStarted.Eagerly, Stopwatch())

    private val _calendarEvents = MutableStateFlow<List<CalendarEvent>>(emptyList())
    val calendarEvents: StateFlow<List<CalendarEvent>> = _calendarEvents.asStateFlow()

    val homeZone: ZoneId = ZoneId.systemDefault()

    init {
        // The first run has never scheduled anything, and a reinstall wipes AlarmManager. Doing it
        // on launch is cheap and covers both without a separate first-run flag.
        viewModelScope.launch {
            Notifications.ensureChannels(ctx)
            AlarmScheduler.scheduleAll(ctx, store.alarmsSafe())
            val activeTimers = store.timersNow()
            if (activeTimers.isNotEmpty()) {
                TimerScheduler.syncAll(ctx, activeTimers)
            }
            ClockSurfaces.onAlarmsChanged(ctx)
            refreshCalendarEvents()
        }
    }

    fun refreshCalendarEvents() = viewModelScope.launch {
        val enabled = store.settingsNow().alarms.calendarAwareness
        _calendarEvents.value = if (enabled && LocalCalendarReader.hasPermission(ctx)) {
            LocalCalendarReader.readUpcoming(ctx, ZonedDateTime.now())
        } else {
            emptyList()
        }
    }

    /* ── Settings ───────────────────────────────────────────────────────────────────────────── */

    fun updateSettings(block: (ClockSettings) -> ClockSettings) {
        viewModelScope.launch {
            val before = store.settingsNow()
            store.update(block)
            val after = store.settingsNow()
            if (before.theme != after.theme) {
                ClockSurfaces.onThemeChanged(ctx)
            }
            if (before.alarms.calendarAwareness != after.alarms.calendarAwareness) {
                refreshCalendarEvents()
            }
        }
    }

    fun markNumberSwipeSeen() = viewModelScope.launch { store.markNumberSwipeSeen() }

    fun markTimerSwipeSeen() = viewModelScope.launch { store.markTimerSwipeSeen() }

    fun dismissHorizonSuggestion(key: String) = viewModelScope.launch { store.dismissHorizonKey(key) }

    fun forgetTimerSuggestion(durationSeconds: Int) = viewModelScope.launch {
        store.forgetTimerDuration(durationSeconds)
    }

    /* ── Alarms ─────────────────────────────────────────────────────────────────────────────── */

    fun toggleAlarm(id: Long) = viewModelScope.launch {
        val next = store.alarmsNow().map {
            if (it.id == id) it.copy(enabled = !it.enabled, snoozedUntilMillis = null, skippedAtMillis = null) else it
        }
        store.putAlarms(next)
        next.firstOrNull { it.id == id }?.let { a ->
            if (a.enabled) AlarmScheduler.schedule(ctx, a) else AlarmScheduler.cancel(ctx, id)
        }
        ClockSurfaces.onAlarmsChanged(ctx)
    }

    /** Insert or replace. An [Alarm.id] of 0 means "new", which is what the sheet sends. */
    fun saveAlarm(draft: Alarm, skipNext: Boolean = false) = viewModelScope.launch {
        val id = if (draft.id == 0L) store.nextId() else draft.id
        val alarm = draft.copy(id = id, snoozedUntilMillis = null, skippedAtMillis = null)
            .let { if (skipNext) it.withSkip(true, ZonedDateTime.now()) else it }
        val current = store.alarmsNow()
        val next = if (current.any { it.id == id }) {
            current.map { if (it.id == id) alarm else it }
        } else {
            current + alarm
        }
        store.putAlarms(next.sortedWith(compareBy({ it.time.hour }, { it.time.minute })))
        AlarmScheduler.schedule(ctx, alarm)
        ClockSurfaces.onAlarmsChanged(ctx)
    }

    /** Passes over the next ring of a repeating alarm, or undoes that. */
    fun skipNext(id: Long, skip: Boolean) = viewModelScope.launch {
        val now = ZonedDateTime.now()
        val next = store.alarmsNow().map { a -> if (a.id == id) a.withSkip(skip, now) else a }
        store.putAlarms(next)
        next.firstOrNull { it.id == id }?.let { AlarmScheduler.schedule(ctx, it) }
        ClockSurfaces.onAlarmsChanged(ctx)
    }

    /**
     * Cancels a pending snooze early: one-shot alarms turn off, while repeating alarms stay armed
     * for their next regular occurrence.
     */
    fun dismissSnooze(id: Long) = viewModelScope.launch {
        val next = store.alarmsNow().map { a ->
            if (a.id == id) {
                a.copy(
                    snoozedUntilMillis = null,
                    enabled = a.days.isNotEmpty(),
                )
            } else {
                a
            }
        }
        store.putAlarms(next)
        next.firstOrNull { it.id == id }?.let { updated ->
            if (updated.enabled) AlarmScheduler.schedule(ctx, updated) else AlarmScheduler.cancel(ctx, id)
        }
        ClockSurfaces.onAlarmsChanged(ctx)
    }

    fun deleteAlarm(id: Long) = viewModelScope.launch {
        AlarmScheduler.cancel(ctx, id)
        store.putAlarms(store.alarmsNow().filterNot { it.id == id })
        ClockSurfaces.onAlarmsChanged(ctx)
    }

    /* ── World clock ────────────────────────────────────────────────────────────────────────── */

    fun addCity(city: WorldCity) = viewModelScope.launch {
        val current = store.cities.first()
        if (current.none { it.zone == city.zone }) {
            store.putCities(current + city)
            ClockSurfaces.onCitiesChanged(ctx)
        }
    }

    fun removeCity(zone: ZoneId) = viewModelScope.launch {
        store.putCities(store.cities.first().filterNot { it.zone == zone })
        ClockSurfaces.onCitiesChanged(ctx)
    }

    /* ── Timers ─────────────────────────────────────────────────────────────────────────────── */

    /**
     * Digits fill from the right the way every phone keypad works: "2", "5" reads as 25 seconds,
     * then a third digit pushes it into minutes. Kept in memory rather than the store, because a
     * half-typed duration is not state worth surviving a reboot.
     */
    var timerDigits: String by mutableStateOf("")
        private set

    val draftDuration: Duration
        get() {
            val d = timerDigits.padStart(6, '0')
            return Duration.ofHours(d.substring(0, 2).toLong())
                .plusMinutes(d.substring(2, 4).toLong())
                .plusSeconds(d.substring(4, 6).toLong())
        }

    fun pressDigit(c: Char) {
        if (timerDigits.length >= 6) return
        if (timerDigits.isEmpty() && c == '0') return
        timerDigits += c
    }

    fun backspace() {
        timerDigits = timerDigits.dropLast(1)
    }

    fun clearDraft() {
        timerDigits = ""
    }

    fun windToSeconds(seconds: Int) {
        timerDigits = if (seconds <= 0) "" else
            "%d%02d%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60).trimStart('0')
    }

    fun startTimer(label: String = "Timer") = viewModelScope.launch {
        val total = draftDuration
        if (total.isZero) return@launch
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val t = ClockTimer(
            id = store.nextId(),
            label = label.trim().ifBlank { "Timer" },
            total = total,
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowElapsed + total.toMillis(),
            deadlineWallMillis = nowWall + total.toMillis(),
        )
        timerDigits = ""
        val next = store.timersNow() + t
        store.putTimers(next)
        store.recordTimerRun(total.seconds.toInt(), nowWall)
        TimerScheduler.syncAll(ctx, next)
        ClockSurfaces.onTimersChanged(ctx)
    }

    fun pauseOrResumeTimer(id: Long) = viewModelScope.launch {
        val current = store.timersNow()
        val target = current.firstOrNull { it.id == id } ?: return@launch
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val updated = when (target.state) {
            TimerState.RUNNING -> {
                TimerScheduler.cancel(ctx, target.id)
                target.copy(
                    state = TimerState.PAUSED,
                    pausedRemaining = target.remaining(nowElapsed),
                    deadlineWallMillis = 0L,
                )
            }
            else -> {
                val leftMs = target.pausedRemaining.toMillis()
                target.copy(
                    state = TimerState.RUNNING,
                    deadlineElapsedMillis = nowElapsed + leftMs,
                    deadlineWallMillis = nowWall + leftMs,
                )
            }
        }
        val next = current.map { if (it.id == id) updated else it }
        store.putTimers(next)
        TimerScheduler.syncAll(ctx, next)
        ClockSurfaces.onTimersChanged(ctx)
    }

    /** +10 s, the one adjustment a running timer needs. Extends the deadline, not a counter. */
    fun addTenSeconds(id: Long) = viewModelScope.launch {
        val current = store.timersNow()
        val target = current.firstOrNull { it.id == id } ?: return@launch
        val updated = when (target.state) {
            TimerState.RUNNING -> target.copy(
                total = target.total.plusSeconds(10),
                deadlineElapsedMillis = target.deadlineElapsedMillis + 10_000,
                deadlineWallMillis = if (target.deadlineWallMillis > 0L) target.deadlineWallMillis + 10_000 else 0L,
            )
            else -> target.copy(
                total = target.total.plusSeconds(10),
                pausedRemaining = target.pausedRemaining.plusSeconds(10),
            )
        }
        val next = current.map { if (it.id == id) updated else it }
        store.putTimers(next)
        TimerScheduler.syncAll(ctx, next)
        ClockSurfaces.onTimersChanged(ctx)
    }

    fun renameTimer(id: Long, label: String) = viewModelScope.launch {
        val clean = label.trim().ifBlank { "Timer" }
        val next = store.timersNow().map { if (it.id == id) it.copy(label = clean) else it }
        store.putTimers(next)
        TimerScheduler.syncAll(ctx, next)
        ClockSurfaces.onTimersChanged(ctx)
    }

    fun cancelTimer(id: Long) = viewModelScope.launch {
        val active = AlarmService.session.value
        if (active is AlarmService.RingingSession.Timer && active.id == id) {
            AlarmService.stop(ctx)
        }
        TimerScheduler.cancel(ctx, id)
        val next = store.timersNow().filterNot { it.id == id }
        store.putTimers(next)
        TimerScheduler.syncAll(ctx, next)
        ClockSurfaces.onTimersChanged(ctx)
    }

    /* ── Stopwatch ──────────────────────────────────────────────────────────────────────────── */

    fun toggleStopwatch() = viewModelScope.launch {
        val sw = store.stopwatch.first()
        val now = SystemClock.elapsedRealtime()
        val next = if (sw.running) {
            sw.copy(running = false, accumulated = sw.elapsed(now))
        } else {
            sw.copy(running = true, startedAtElapsed = now)
        }
        store.putStopwatch(next)
        Notifications.showStopwatch(ctx, next)
        ClockSurfaces.onStopwatchChanged(ctx)
    }

    fun lap() = viewModelScope.launch {
        val sw = store.stopwatch.first()
        if (!sw.running) return@launch
        val total = sw.elapsed(SystemClock.elapsedRealtime())
        val previous = sw.laps.firstOrNull()?.total ?: Duration.ZERO
        // Newest first: the list is read from the top and the freshest lap is the one you took.
        val next = sw.copy(laps = listOf(Lap(sw.laps.size + 1, total.minus(previous), total)) + sw.laps)
        store.putStopwatch(next)
        Notifications.showStopwatch(ctx, next)
        ClockSurfaces.onStopwatchChanged(ctx)
    }

    fun resetStopwatch() = viewModelScope.launch {
        store.putStopwatch(Stopwatch())
        Notifications.hideStopwatch(ctx)
        ClockSurfaces.onStopwatchChanged(ctx)
    }

    /** Seeds a brand-new alarm for the editor: the given [time], or the next round hour. */
    fun blankAlarm(
        time: LocalTime = LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0),
        label: String = "",
    ): Alarm = Alarm(
        id = 0L,
        time = time.withSecond(0).withNano(0),
        label = label,
        days = emptySet<DayOfWeek>(),
    )
}
