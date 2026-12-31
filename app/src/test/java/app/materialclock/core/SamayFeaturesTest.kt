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
import kotlin.test.assertTrue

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

    @Test
    fun horizonTagFormats12hAnd24hCompactly() {
        assertEquals("6:40a", app.materialclock.ui.screens.formatHorizonTag(LocalTime.of(6, 40), use24h = false))
        assertEquals("12:05p", app.materialclock.ui.screens.formatHorizonTag(LocalTime.of(12, 5), use24h = false))
        assertEquals("12:00a", app.materialclock.ui.screens.formatHorizonTag(LocalTime.of(0, 0), use24h = false))
        assertEquals("06:40", app.materialclock.ui.screens.formatHorizonTag(LocalTime.of(6, 40), use24h = true))
        assertEquals("19:15", app.materialclock.ui.screens.formatHorizonTag(LocalTime.of(19, 15), use24h = true))
    }

    @Test
    fun horizonCalloutsFlipAdjacentAlarmsToOppositeLanesWithoutOverlap() {
        val a1 = Alarm(id = 1, time = LocalTime.of(6, 40), days = Alarm.WEEKDAYS)
        val a2 = Alarm(id = 2, time = LocalTime.of(7, 15), days = Alarm.WEEKDAYS)
        val a3 = Alarm(id = 3, time = LocalTime.of(7, 20), days = Alarm.WEEKDAYS)
        val pins = app.materialclock.ui.screens.collectHorizonPins(listOf(a1, a2, a3), now)

        val placed = app.materialclock.ui.screens.layoutHorizonCallouts(
            items = listOf(
                Triple(pins[0], 100f, 44f),
                Triple(pins[1], 112f, 44f),
                Triple(pins[2], 114f, 44f),
            ),
            minX = 0f,
            maxX = 320f,
            minGap = 4f,
            preferAbove = { true },
        )

        // First sits on top lane, second flips cleanly to bottom lane, dense 3rd yields cleanly instead of colliding.
        assertEquals(2, placed.size)
        assertEquals(true, placed[0].above)
        assertEquals(false, placed[1].above)
    }

    @Test
    fun learnedTimerChipsAppearOnlyAfterThreeRecentUses() {
        val now = 1_800_000_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        var runs = emptyList<TimerRun>()
        // Two uses of 4m -> still hidden.
        runs = TimerHistory.record(runs, 240, now - 2 * dayMs)
        runs = TimerHistory.record(runs, 240, now - dayMs)
        assertTrue(TimerHistory.suggestions(runs, now).isEmpty())

        // Third use within 30 days -> 4m surfaces.
        runs = TimerHistory.record(runs, 240, now)
        val first = TimerHistory.suggestions(runs, now)
        assertEquals(listOf(240), first.map { it.durationSeconds })
        assertEquals("4m", TimerHistory.formatChip(240))
        assertEquals("1m 30s", TimerHistory.formatChip(90))
        assertEquals("1h 15m", TimerHistory.formatChip(4500))

        // Runs older than 30 days are ignored; more frequent recent duration ranks first.
        runs = runs + listOf(
            TimerRun(600, now - 40 * dayMs),
            TimerRun(600, now - 35 * dayMs),
            TimerRun(600, now - 31 * dayMs),
            TimerRun(1500, now - 5 * dayMs),
            TimerRun(1500, now - 4 * dayMs),
            TimerRun(1500, now - 3 * dayMs),
            TimerRun(1500, now - 1 * dayMs),
        )
        assertEquals(listOf(1500, 240), TimerHistory.suggestions(runs, now).map { it.durationSeconds })

        // Forgetting removes the duration cleanly.
        val afterForget = TimerHistory.forget(runs, 1500)
        assertEquals(listOf(240), TimerHistory.suggestions(afterForget, now).map { it.durationSeconds })
    }

    @Test
    fun weekendSkipSuggestsOnlyWhenRepeatingAlarmTargetsTomorrowMorning() {
        val zone = ZoneId.of("Asia/Kolkata")
        // Friday 20:00 -> tomorrow is Saturday.
        val fridayEvening = ZonedDateTime.of(2026, 12, 25, 20, 0, 0, 0, zone)
        val weekdayOnly = Alarm(id = 1, time = LocalTime.of(7, 0), days = Alarm.WEEKDAYS)
        assertEquals(
            null,
            HorizonSignals.evaluate(listOf(weekdayOnly), emptyList(), fridayEvening, emptySet(), calendarEnabled = false),
        )

        val everyDay = Alarm(id = 2, time = LocalTime.of(7, 0), days = DayOfWeek.entries.toSet())
        // Friday 10:00 AM -> too early, stays quiet.
        val fridayMorning = fridayEvening.withHour(10)
        assertEquals(
            null,
            HorizonSignals.evaluate(listOf(everyDay), emptyList(), fridayMorning, emptySet(), calendarEnabled = false),
        )

        val suggestion = HorizonSignals.evaluate(
            listOf(everyDay),
            emptyList(),
            fridayEvening,
            emptySet(),
            calendarEnabled = false,
            locale = java.util.Locale.US,
        )
        assertTrue(suggestion is HorizonSuggestion.SkipAlarm)
        val skip = suggestion as HorizonSuggestion.SkipAlarm
        assertEquals(2L, skip.alarm.id)
        assertEquals("Saturday", skip.reason)
        assertEquals(false, skip.fromCalendar)

        // Dismissing hides it for this weekend.
        assertEquals(
            null,
            HorizonSignals.evaluate(listOf(everyDay), emptyList(), fridayEvening, setOf(skip.dismissKey), calendarEnabled = false),
        )
    }

    @Test
    fun calendarHolidaySkipsInIstAndFiltersNoiseWhileEarlyFlightSuggestsWakeTime() {
        val ist = ZoneId.of("Asia/Kolkata")
        // Wednesday 19:00 IST -> tomorrow is Thursday 2026-12-24.
        val wedEvening = ZonedDateTime.of(2026, 12, 23, 19, 0, 0, 0, ist)
        val workAlarm = Alarm(id = 10, time = LocalTime.of(7, 30), days = Alarm.WEEKDAYS)

        // All-day events in Android CalendarContract use UTC midnight bounds.
        val thuUtcStart = ZonedDateTime.of(2026, 12, 24, 0, 0, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val friUtcStart = ZonedDateTime.of(2026, 12, 25, 0, 0, 0, 0, java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

        // Minor observance / birthday / WFH must stay silent!
        val noise = listOf(
            CalendarEvent("Mom's Birthday", thuUtcStart, friUtcStart, allDay = true, calendarName = "Holidays in India"),
            CalendarEvent("WFH", thuUtcStart, friUtcStart, allDay = true, calendarName = "Work"),
            CalendarEvent("Mother's Day", thuUtcStart, friUtcStart, allDay = true, calendarName = "Holidays in India"),
        )
        assertEquals(
            null,
            HorizonSignals.evaluate(listOf(workAlarm), noise, wedEvening, emptySet(), calendarEnabled = true),
        )

        // Real public holiday on Thursday -> suggests skipping 7:30a!
        val diwali = CalendarEvent("Diwali", thuUtcStart, friUtcStart, allDay = true, calendarName = "Holidays in India")
        val holidaySuggestion = HorizonSignals.evaluate(
            listOf(workAlarm),
            listOf(diwali),
            wedEvening,
            emptySet(),
            calendarEnabled = true,
        )
        assertTrue(holidaySuggestion is HorizonSuggestion.SkipAlarm)
        assertEquals("Diwali", (holidaySuggestion as HorizonSuggestion.SkipAlarm).reason)
        assertEquals(true, holidaySuggestion.fromCalendar)

        // Early flight at 06:30 IST tomorrow (only 07:30 alarm exists) -> suggests 05:00 wake alarm (90m travel lead).
        val flightStart = ZonedDateTime.of(2026, 12, 24, 6, 30, 0, 0, ist).toInstant().toEpochMilli()
        val flight = CalendarEvent("Flight to Delhi", flightStart, flightStart + 7_200_000L, allDay = false)
        val earlySuggestion = HorizonSignals.evaluate(
            listOf(workAlarm),
            listOf(flight),
            wedEvening,
            emptySet(),
            calendarEnabled = true,
        )
        assertTrue(earlySuggestion is HorizonSuggestion.EarlyEvent)
        val early = earlySuggestion as HorizonSuggestion.EarlyEvent
        assertEquals(LocalTime.of(5, 0), early.suggestedWake)

        // If user already has a 05:00 alarm armed, stay completely silent!
        val earlyAlarm = Alarm(id = 11, time = LocalTime.of(5, 0), days = emptySet())
        assertEquals(
            null,
            HorizonSignals.evaluate(listOf(workAlarm, earlyAlarm), listOf(flight), wedEvening, emptySet(), calendarEnabled = true),
        )
    }

    @Test
    fun staggeredAlarmGridShrinksWhenCompactAndExpandsWhenArmed() {
        val compactOff = Alarm(id = 1, time = LocalTime.of(2, 0), label = "", days = emptySet(), enabled = false)
        val compactOn = compactOff.copy(enabled = true)
        val heavy = Alarm(
            id = 2,
            time = LocalTime.of(6, 40),
            label = "Gym",
            days = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
            enabled = false,
        )

        // Pixel-sized row (~368 dp): disarmed light tile shrinks cleanly into staggered split.
        val offFracWide = app.materialclock.ui.screens.computeStaggeredFirstFraction(compactOff, heavy, now, roomDp = 368f)
        val onFracWide = app.materialclock.ui.screens.computeStaggeredFirstFraction(compactOn, heavy, now, roomDp = 368f)
        assertTrue(offFracWide < 0.42f)
        assertTrue(onFracWide > offFracWide)
        assertTrue(onFracWide * 368f >= 156f)

        // Compact phone (~316 dp): turning it ON expands to guarantee >= 156 dp so "Tomorrow" never clips.
        val onFracSmall = app.materialclock.ui.screens.computeStaggeredFirstFraction(compactOn, heavy, now, roomDp = 316f)
        assertTrue(onFracSmall * 316f >= 155f)

        // Two light tiles: turning the first ON lets it take subtle visual focus over the sleeping neighbor.
        val lightPeerOff = Alarm(id = 3, time = LocalTime.of(9, 0), label = "", days = emptySet(), enabled = false)
        val armedFocus = app.materialclock.ui.screens.computeStaggeredFirstFraction(compactOn, lightPeerOff, now, roomDp = 368f)
        assertTrue(armedFocus > 0.52f)
    }

    @Test
    fun dayProgressSnapshotComputesPhasesAndRemainingTime() {
        val morning = app.materialclock.widget.DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(8, 0))
        assertEquals(33, morning.percent)
        assertEquals("Morning", morning.phase)
        assertEquals(true, morning.isDaylight)
        assertEquals("~16h left", morning.remainingLabel)

        val golden = app.materialclock.widget.DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(17, 30))
        assertEquals("Golden hour", golden.phase)
        assertEquals("~7h left", golden.remainingLabel)

        val lateNight = app.materialclock.widget.DayProgressWidgetProvider.computeDaySnapshot(LocalTime.of(23, 45))
        assertEquals("Night", lateNight.phase)
        assertEquals(false, lateNight.isDaylight)
        assertEquals("<1h left", lateNight.remainingLabel)
    }

    @Test
    fun worldClockWidgetFallsBackToThreeCuratedCitiesAndCapsSaved() {
        val defaults = app.materialclock.widget.WorldClockWidgetProvider.resolveWidgetCities(emptyList())
        assertEquals(listOf("London", "Tokyo", "San Francisco"), defaults.map { it.city })

        val custom = listOf(
            WorldCity(ZoneId.of("Europe/Paris"), "Paris", "France"),
            WorldCity(ZoneId.of("Asia/Singapore"), "Singapore", "Singapore"),
            WorldCity(ZoneId.of("Australia/Sydney"), "Sydney", "Australia"),
            WorldCity(ZoneId.of("America/New_York"), "New York", "United States"),
        )
        val resolved = app.materialclock.widget.WorldClockWidgetProvider.resolveWidgetCities(custom, limit = 3)
        assertEquals(listOf("Paris", "Singapore", "Sydney"), resolved.map { it.city })
        val narrow = app.materialclock.widget.WorldClockWidgetProvider.resolveWidgetCities(custom, limit = 2)
        assertEquals(listOf("Paris", "Singapore"), narrow.map { it.city })
    }

    @Test
    fun timerWidgetPromotesFrequentLearnedDurationsWithDefaultFallback() {
        val nowMs = 1_800_000_000_000L
        val (basePresets, basePersonalized) = app.materialclock.widget.TimerWidgetProvider.resolveQuickPresets(emptyList(), nowMs)
        assertEquals(listOf(60, 300, 600), basePresets)
        assertEquals(false, basePersonalized)

        val runs = listOf(
            TimerRun(240, nowMs - 3_000L),
            TimerRun(240, nowMs - 2_000L),
            TimerRun(240, nowMs - 1_000L),
        )
        val (smartPresets, smartPersonalized) = app.materialclock.widget.TimerWidgetProvider.resolveQuickPresets(runs, nowMs)
        assertEquals(listOf(240, 60, 300), smartPresets)
        assertEquals(true, smartPersonalized)
    }

    @Test
    fun widgetCatalogAndAnalogPresetsStayCompleteAndUnique() {
        assertEquals(11, app.materialclock.widget.WidgetKind.entries.size)
        assertEquals(11, app.materialclock.data.WidgetPreset.entries.size)
        assertEquals(
            app.materialclock.data.WidgetPreset.entries.size,
            app.materialclock.data.WidgetPreset.entries.map { it.config }.toSet().size,
        )
    }

    @Test
    fun timerKeepScreenOnAppliesOnlyWhenRunningWithinThreeMinutes() {
        val nowMs = 1_000_000L
        val exact3m = ClockTimer(
            id = 1L,
            label = "Tea",
            total = Duration.ofMinutes(3),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowMs + 180_000L,
        )
        val over3m = ClockTimer(
            id = 2L,
            label = "Pasta",
            total = Duration.ofMinutes(10),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowMs + 181_000L,
        )
        val paused2m = ClockTimer(
            id = 3L,
            label = "Paused",
            total = Duration.ofMinutes(2),
            state = TimerState.PAUSED,
            pausedRemaining = Duration.ofMinutes(2),
        )
        val expired = ClockTimer(
            id = 4L,
            label = "Done",
            total = Duration.ofMinutes(1),
            state = TimerState.RUNNING,
            deadlineElapsedMillis = nowMs,
        )

        assertEquals(true, shouldKeepScreenOnForTimers(listOf(exact3m), nowMs))
        assertEquals(false, shouldKeepScreenOnForTimers(listOf(over3m), nowMs))
        assertEquals(false, shouldKeepScreenOnForTimers(listOf(paused2m), nowMs))
        assertEquals(false, shouldKeepScreenOnForTimers(listOf(expired), nowMs))
        assertEquals(false, shouldKeepScreenOnForTimers(emptyList(), nowMs))
        // If both a long timer and a short timer run simultaneously, keep screen on for the short one.
        assertEquals(true, shouldKeepScreenOnForTimers(listOf(over3m, exact3m), nowMs))
    }

    @Test
    fun widgetIndependentThemingResolvesPerWidgetWithoutAffectingApp() {
        val appLight = app.materialclock.data.ClockSettings(
            theme = app.materialclock.data.ThemeSettings(
                palette = app.materialclock.ui.theme.Palette.CONCEPT,
                darkMode = app.materialclock.data.DarkMode.LIGHT,
                dynamicColor = false,
                amoledBlack = false,
            ),
        )
        val appDarkAmoled = app.materialclock.data.ClockSettings(
            theme = app.materialclock.data.ThemeSettings(
                palette = app.materialclock.ui.theme.Palette.CONCEPT,
                darkMode = app.materialclock.data.DarkMode.DARK,
                dynamicColor = true,
                amoledBlack = true,
            ),
        )
        val fakeDynLight = app.materialclock.ui.theme.Palette.AZURE.light
        val fakeDynDark = app.materialclock.ui.theme.Palette.AZURE.dark
        val dynProvider: (Boolean) -> androidx.compose.material3.ColorScheme = { dark ->
            if (dark) fakeDynDark else fakeDynLight
        }

        // 1. Default follows app completely (including dynamicColor & AMOLED).
        val defaultTheme = app.materialclock.data.WidgetThemeConfig()
        assertEquals("Follows app", defaultTheme.summary())
        val followedLight = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appLight, defaultTheme, systemDark = true, dynamicScheme = dynProvider,
        )
        assertEquals(app.materialclock.ui.theme.Palette.CONCEPT.light.primary, followedLight.primary)
        val followedDarkAmoled = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appDarkAmoled, defaultTheme, systemDark = false, dynamicScheme = dynProvider,
        )
        assertEquals(fakeDynDark.primary, followedDarkAmoled.primary)
        assertEquals(androidx.compose.ui.graphics.Color.Black, followedDarkAmoled.surface)

        // 2. Custom Palette + forced Dark + AMOLED overrides a Light app independently.
        val forestAmoled = app.materialclock.data.WidgetThemeConfig(
            colour = app.materialclock.data.ColourSource.PALETTE,
            palette = app.materialclock.ui.theme.Palette.FOREST,
            appearance = app.materialclock.data.WidgetAppearance.DARK,
            amoledBlack = true,
        )
        assertEquals("Forest · AMOLED", forestAmoled.summary())
        val resolvedForest = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appLight, forestAmoled, systemDark = false, dynamicScheme = dynProvider,
        )
        assertEquals(app.materialclock.ui.theme.Palette.FOREST.dark.primary, resolvedForest.primary)
        assertEquals(androidx.compose.ui.graphics.Color.Black, resolvedForest.surface)
        assertEquals(androidx.compose.ui.graphics.Color.Black, resolvedForest.surfaceContainerHigh)

        // 3. Forced Light overrides a Dark AMOLED Dynamic app cleanly.
        val coralLight = app.materialclock.data.WidgetThemeConfig(
            colour = app.materialclock.data.ColourSource.PALETTE,
            palette = app.materialclock.ui.theme.Palette.CORAL,
            appearance = app.materialclock.data.WidgetAppearance.LIGHT,
            amoledBlack = false,
        )
        assertEquals("Coral · Light", coralLight.summary())
        val resolvedCoral = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appDarkAmoled, coralLight, systemDark = true, dynamicScheme = dynProvider,
        )
        assertEquals(app.materialclock.ui.theme.Palette.CORAL.light.primary, resolvedCoral.primary)
        assertEquals(app.materialclock.ui.theme.Palette.CORAL.light.surface, resolvedCoral.surface)

        // 4. Independent Wallpaper (Dynamic) works even when the app itself disables dynamicColor.
        val wallpaperDark = app.materialclock.data.WidgetThemeConfig(
            colour = app.materialclock.data.ColourSource.DYNAMIC,
            appearance = app.materialclock.data.WidgetAppearance.DARK,
        )
        assertEquals("Wallpaper · Dark", wallpaperDark.summary())
        val resolvedWallpaper = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appLight, wallpaperDark, systemDark = false, dynamicScheme = dynProvider,
        )
        assertEquals(fakeDynDark.primary, resolvedWallpaper.primary)

        // 5. Independent AMOLED toggle on App colours produces pure black in dark mode even when app AMOLED is off.
        val appDarkNoAmoled = appLight.copy(theme = appLight.theme.copy(darkMode = app.materialclock.data.DarkMode.DARK))
        val amoledOnly = app.materialclock.data.WidgetThemeConfig(amoledBlack = true)
        assertEquals("App colours · AMOLED", amoledOnly.summary())
        val resolvedAmoledOnly = app.materialclock.widget.WidgetColours.resolveSchemePure(
            appDarkNoAmoled, amoledOnly, systemDark = true, dynamicScheme = dynProvider,
        )
        assertEquals(androidx.compose.ui.graphics.Color.Black, resolvedAmoledOnly.surface)
    }

    @Test
    fun responsiveBreakpointsMergeDeduplicateAndCapForFastBinderIpc() {
        val breakpoints = listOf(
            app.materialclock.widget.ResponsiveBreakpoint(115f, 110f, 158f, 158f),
            app.materialclock.widget.ResponsiveBreakpoint(225f, 110f, 290f, 148f),
        )
        // Host currently reports a wide 4x2 portrait + landscape pair: both breakpoints are added
        // so dragging down to 2x2 switches live mid-drag while staying <= 4 total entries.
        val mergedWide = app.materialclock.widget.WidgetRenderUtils.mergeResponsiveSizes(
            hostSizes = listOf(340f to 155f, 520f to 115f),
            breakpoints = breakpoints,
            maxEntries = 4,
        )
        assertEquals(4, mergedWide.size)
        assertEquals(340f, mergedWide[0].minWidthDp)
        assertEquals(520f, mergedWide[1].minWidthDp)
        assertEquals(115f, mergedWide[2].minWidthDp)
        assertEquals(158f, mergedWide[2].renderWidthDp)
        assertEquals(225f, mergedWide[3].minWidthDp)

        // When a host size already sits within 26dp of a breakpoint, don't duplicate it.
        val deduped = app.materialclock.widget.WidgetRenderUtils.mergeResponsiveSizes(
            hostSizes = listOf(125f to 120f),
            breakpoints = breakpoints,
            maxEntries = 4,
        )
        assertEquals(2, deduped.size)
        assertEquals(125f, deduped[0].minWidthDp)
        assertEquals(225f, deduped[1].minWidthDp)

        // Respects maxEntries cap even if host reports many foldable states.
        val capped = app.materialclock.widget.WidgetRenderUtils.mergeResponsiveSizes(
            hostSizes = listOf(120f to 120f, 220f to 120f, 320f to 150f, 450f to 180f),
            breakpoints = breakpoints,
            maxEntries = 4,
        )
        assertEquals(4, capped.size)
    }

    @Test
    fun freshInstallSeedAlarmsAreAllDisabled() {
        val seeds = app.materialclock.data.ClockStore.SEED_ALARMS
        assertTrue(seeds.isNotEmpty())
        assertTrue(seeds.none { it.enabled }, "Fresh install seed alarms must start disabled")
    }
}



