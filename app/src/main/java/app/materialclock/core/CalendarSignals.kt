package app.materialclock.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Lightweight local snapshot of an on-device calendar event. */
data class CalendarEvent(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean,
    val isFree: Boolean = false,
    val calendarName: String = "",
)

/**
 * At most one calm, high-signal contextual suggestion shown inside `AlarmHorizon`.
 *
 * Every suggestion is safe by construction: it never auto-skips or silently creates alarms,
 * requires an explicit tap, and carries a stable [dismissKey] so dismissing it stays quiet for
 * that day.
 */
sealed interface HorizonSuggestion {
    val dismissKey: String

    /** Offer one-tap Skip for a repeating morning alarm landing on a holiday, day off, or weekend. */
    data class SkipAlarm(
        val alarm: Alarm,
        val fireAt: ZonedDateTime,
        val reason: String,
        val fromCalendar: Boolean,
        override val dismissKey: String,
    ) : HorizonSuggestion

    /** Offer pre-filling an earlier alarm for a timed early-morning calendar event tomorrow. */
    data class EarlyEvent(
        val eventTitle: String,
        val eventStart: ZonedDateTime,
        val suggestedWake: LocalTime,
        override val dismissKey: String,
    ) : HorizonSuggestion
}

/**
 * Pure evaluators for weekend-skip and opt-in local calendar suggestions.
 *
 * Priority order (at most one pill ever appears):
 * 1. Tomorrow is a holiday / OOO / leave day and a repeating morning alarm is armed -> Skip.
 * 2. Tomorrow has an early timed event (e.g. flight / 6:30 AM meeting) with no alarm covering it -> Set.
 * 3. Tomorrow is Saturday or Sunday (evening check) and a repeating morning alarm is armed -> Skip.
 */
object HorizonSignals {

    private val MINOR_OBSERVANCE = Regex(
        """\b(birthday|bday|anniversary|wfh|work from home|working from home|remote|mother'?s day|father'?s day|valentine'?s?|halloween|april fools?|equinox|solstice|daylight saving|earth day|women'?s day|men'?s day|friendship day|groundhog|flag day|black friday|cyber monday|ash wednesday|palm sunday|reminder)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val DAY_OFF_TITLE = Regex(
        """\b(ooo|out of office|vacation|pto|day off|off work|no work|holiday|public holiday|annual leave|sick leave|casual leave|earned leave|personal leave|paid leave|on leave|leave)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val TRAVEL_TITLE = Regex(
        """\b(flight|airport|boarding|train|bus|check-?in|cab|taxi|departure)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val SKIP_EARLY_EVENT = Regex(
        """\b(birthday|bday|anniversary|ooo|out of office|reminder|medication|pill|water)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun evaluate(
        alarms: List<Alarm>,
        events: List<CalendarEvent>,
        now: ZonedDateTime,
        dismissedKeys: Set<String>,
        calendarEnabled: Boolean,
        locale: Locale = Locale.getDefault(),
    ): HorizonSuggestion? {
        val tomorrow = now.toLocalDate().plusDays(1)
        val tomorrowMorningAlarms = alarms
            .asSequence()
            .filter { it.enabled }
            .mapNotNull { alarm -> alarm.nextFire(now)?.let { alarm to it } }
            .filter { (_, at) -> at.toLocalDate() == tomorrow && at.hour in 4..11 }
            .sortedBy { it.second }
            .toList()

        val repeatableMorning = tomorrowMorningAlarms.firstOrNull { (alarm, _) ->
            alarm.days.isNotEmpty() && alarm.skipping(now) == null
        }

        // 1. Calendar holiday / OOO skip suggestion (afternoon/evening before tomorrow).
        if (calendarEnabled && now.hour >= 14 && repeatableMorning != null) {
            val holiday = events.firstOrNull { isDayOffOnDate(it, tomorrow) }
            if (holiday != null) {
                val (alarm, fireAt) = repeatableMorning
                val key = "holiday:$tomorrow:${alarm.id}"
                if (key !in dismissedKeys) {
                    return HorizonSuggestion.SkipAlarm(
                        alarm = alarm,
                        fireAt = fireAt,
                        reason = compactTitle(holiday.title, fallback = "Day off"),
                        fromCalendar = true,
                        dismissKey = key,
                    )
                }
            }
        }

        // 2. Calendar early timed event suggestion (afternoon/evening before tomorrow).
        if (calendarEnabled && now.hour >= 14) {
            val early = findUncoveredEarlyEvent(
                events = events,
                tomorrow = tomorrow,
                zone = now.zone,
                tomorrowAlarms = tomorrowMorningAlarms,
            )
            if (early != null && early.dismissKey !in dismissedKeys) {
                return early
            }
        }

        // 3. Weekend-tomorrow skip suggestion (zero permissions; evening before Sat/Sun).
        val isWeekendTomorrow = tomorrow.dayOfWeek == DayOfWeek.SATURDAY || tomorrow.dayOfWeek == DayOfWeek.SUNDAY
        if (isWeekendTomorrow && now.hour >= 17 && repeatableMorning != null) {
            val (alarm, fireAt) = repeatableMorning
            val key = "weekend:$tomorrow:${alarm.id}"
            if (key !in dismissedKeys) {
                val dayName = tomorrow.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
                return HorizonSuggestion.SkipAlarm(
                    alarm = alarm,
                    fireAt = fireAt,
                    reason = dayName,
                    fromCalendar = false,
                    dismissKey = key,
                )
            }
        }

        return null
    }

    /**
     * Checks whether [event] is an all-day holiday or day-off covering [date].
     *
     * Android stores `CalendarContract` all-day timestamps as UTC midnight bounds `[startUtc, endUtc)`,
     * so comparing in [ZoneOffset.UTC] avoids timezone off-by-one-day shifts in IST/PST/NZ.
     */
    internal fun isDayOffOnDate(event: CalendarEvent, date: LocalDate): Boolean {
        if (!event.allDay) return false
        val startDate = Instant.ofEpochMilli(event.startMillis).atZone(ZoneOffset.UTC).toLocalDate()
        val endExclusive = Instant.ofEpochMilli(event.endMillis.coerceAtLeast(event.startMillis + 1L))
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
        val coversDate = !date.isBefore(startDate) &&
            (date.isBefore(endExclusive) || (endExclusive == startDate && date == startDate))
        if (!coversDate) return false

        val title = event.title.trim()
        if (title.isEmpty()) return false
        if (MINOR_OBSERVANCE.containsMatchIn(title)) return false

        val fromHolidayCal = event.calendarName.contains("holiday", ignoreCase = true)
        return fromHolidayCal || DAY_OFF_TITLE.containsMatchIn(title)
    }

    private fun findUncoveredEarlyEvent(
        events: List<CalendarEvent>,
        tomorrow: LocalDate,
        zone: java.time.ZoneId,
        tomorrowAlarms: List<Pair<Alarm, ZonedDateTime>>,
    ): HorizonSuggestion.EarlyEvent? {
        val candidate = events
            .asSequence()
            .filter { !it.allDay && !it.isFree }
            .filter { it.title.isNotBlank() && !SKIP_EARLY_EVENT.containsMatchIn(it.title) }
            .map { event -> event to Instant.ofEpochMilli(event.startMillis).atZone(zone) }
            .filter { (_, start) ->
                start.toLocalDate() == tomorrow &&
                    !start.toLocalTime().isBefore(LocalTime.of(5, 0)) &&
                    !start.toLocalTime().isAfter(LocalTime.of(9, 30))
            }
            .minByOrNull { it.second }
            ?: return null

        val (event, start) = candidate
        val leadMinutes = if (TRAVEL_TITLE.containsMatchIn(event.title)) 90L else 60L
        val rawWake = start.toLocalTime().minusMinutes(leadMinutes)
        val clamped = if (rawWake.isBefore(LocalTime.of(4, 0))) LocalTime.of(4, 0) else rawWake
        val roundedWake = LocalTime.of(clamped.hour, (clamped.minute / 5) * 5)

        // Stay silent if an enabled alarm already wakes the user up in time for this event.
        val windowStart = start.minusHours(3)
        val latestAcceptableWake = start.toLocalDate().atTime(roundedWake).atZone(zone).plusMinutes(15)
        val alreadyCovered = tomorrowAlarms.any { (_, fireAt) ->
            !fireAt.isBefore(windowStart) && !fireAt.isAfter(latestAcceptableWake)
        }
        if (alreadyCovered) return null

        return HorizonSuggestion.EarlyEvent(
            eventTitle = compactTitle(event.title, fallback = "Event"),
            eventStart = start,
            suggestedWake = roundedWake,
            dismissKey = "early:$tomorrow:$roundedWake",
        )
    }

    private fun compactTitle(raw: String, fallback: String): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return fallback
        return if (clean.length <= 18) clean else clean.take(17).trimEnd() + "…"
    }
}
