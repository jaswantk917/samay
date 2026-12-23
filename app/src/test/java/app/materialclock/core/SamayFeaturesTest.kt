package app.materialclock.core

import app.materialclock.alarm.AlarmClockIntentHandler
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Calendar
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SamayFeaturesTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = ZonedDateTime.of(2026, 11, 11, 22, 0, 0, 0, zone)

    @Test
    fun nextAlarmPicksSoonestAcrossMixedStates() {
        val disabled = Alarm(id = 1, time = LocalTime.of(22, 30), enabled = false)
        val later = Alarm(id = 2, time = LocalTime.of(8, 0), days = Alarm.WEEKDAYS)
        val sooner = Alarm(id = 3, time = LocalTime.of(6, 45), label = "Run", days = emptySet())
        val skipped = Alarm(id = 4, time = LocalTime.of(6, 0), days = Alarm.WEEKDAYS).withSkip(true, now)

        val picked = listOf(disabled, later, sooner, skipped).nextAlarm(now)
        assertNotNull(picked)
        assertEquals(3L, picked.first.id)
        assertEquals(LocalTime.of(6, 45), picked.second.toLocalTime())
    }

    @Test
    fun nextAlarmReturnsNullWhenAllDisabled() {
        val alarms = listOf(
            Alarm(id = 1, time = LocalTime.of(7, 0), enabled = false),
            Alarm(id = 2, time = LocalTime.of(9, 0), days = Alarm.WEEKDAYS, enabled = false),
        )
        assertNull(alarms.nextAlarm(now))
    }

    @Test
    fun timerRebasesCleanlyAfterReboot() {
        val wallBeforeBoot = 1_700_000_000_000L
        val timer = ClockTimer(
            id = 42L,
            label = "Pasta",
            total = Duration.ofMinutes(10),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = 999_000_000L, // old monotonic clock before reboot
            deadlineWallMillis = wallBeforeBoot + 600_000L,
        )
        // Phone rebooted 2 minutes in; elapsedRealtime restarted at 15_000 ms
        val rebased = timer.rebaseAfterBoot(nowElapsedMillis = 15_000L, nowWallMillis = wallBeforeBoot + 120_000L)
        assertNotNull(rebased)
        assertEquals(15_000L + 480_000L, rebased.deadlineElapsedMillis)
        assertEquals(Duration.ofMinutes(8), rebased.remaining(15_000L))
    }

    @Test
    fun expiredTimerDropsAfterReboot() {
        val wallBeforeBoot = 1_700_000_000_000L
        val timer = ClockTimer(
            id = 43L,
            label = "Tea",
            total = Duration.ofMinutes(3),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = 500_000L,
            deadlineWallMillis = wallBeforeBoot + 180_000L,
        )
        assertNull(timer.rebaseAfterBoot(nowElapsedMillis = 10_000L, nowWallMillis = wallBeforeBoot + 300_000L))
    }

    @Test
    fun pausedTimerSurvivesRebootUntouched() {
        val paused = ClockTimer(
            id = 44L,
            label = "Laundry",
            total = Duration.ofMinutes(30),
            state = TimerState.PAUSED,
            pausedRemaining = Duration.ofMinutes(12),
        )
        val rebased = paused.rebaseAfterBoot(nowElapsedMillis = 5_000L, nowWallMillis = 1_800_000_000_000L)
        assertEquals(paused, rebased)
    }

    @Test
    fun calendarDaysParseCorrectlyForAlarmClockIntent() {
        val parsed = AlarmClockIntentHandler.parseCalendarDays(
            listOf(Calendar.SUNDAY, Calendar.MONDAY, Calendar.FRIDAY, 99)
        )
        assertEquals(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.FRIDAY), parsed)
        assertEquals(emptySet(), AlarmClockIntentHandler.parseCalendarDays(null))
    }

    @Test
    fun horizonPinsCollectsArmedAndSkippedWithin24Hours() {
        val disabled = Alarm(id = 1, time = LocalTime.of(23, 0), enabled = false)
        val morning = Alarm(id = 2, time = LocalTime.of(7, 15), days = Alarm.WEEKDAYS)
        val skipped = Alarm(id = 3, time = LocalTime.of(6, 30), days = Alarm.WEEKDAYS).withSkip(true, now)
        val pins = app.materialclock.ui.screens.collectHorizonPins(listOf(disabled, morning, skipped), now)

        // Skipped 6:30 AM shows as a hollow pin, 7:15 AM shows as active, disabled is omitted.
        assertEquals(2, pins.size)
        assertEquals(3L, pins[0].alarm.id)
        assertEquals(true, pins[0].skipped)
        assertEquals(2L, pins[1].alarm.id)
        assertEquals(false, pins[1].skipped)
    }

    @Test
    fun solarHeightMatchesMidnightDawnNoonDusk() {
        assertEquals(-1f, app.materialclock.ui.screens.solarHeight(0f), 1e-4f)
        assertEquals(0f, app.materialclock.ui.screens.solarHeight(6f), 1e-4f)
        assertEquals(1f, app.materialclock.ui.screens.solarHeight(12f), 1e-4f)
        assertEquals(0f, app.materialclock.ui.screens.solarHeight(18f), 1e-4f)
    }

    @Test
    fun runwayFormattingIsCompact() {
        assertEquals("7h 42m", app.materialclock.ui.screens.formatRunway(7 * 60 + 42))
        assertEquals("8h 00m", app.materialclock.ui.screens.formatRunway(8 * 60))
        assertEquals("45m", app.materialclock.ui.screens.formatRunway(45))
        assertEquals("<1m", app.materialclock.ui.screens.formatRunway(0))
    }
}
