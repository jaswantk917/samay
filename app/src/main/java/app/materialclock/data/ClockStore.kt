package app.materialclock.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.materialclock.core.Alarm
import app.materialclock.core.ClockTimer
import app.materialclock.core.Lap
import app.materialclock.core.Stopwatch
import app.materialclock.core.TimerHistory
import app.materialclock.core.TimerRun
import app.materialclock.core.TimerState
import app.materialclock.core.WorldCity
import app.materialclock.ui.theme.Palette
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.prefs: DataStore<Preferences> by preferencesDataStore("clock")

/** One-time kinetic affordances that erase themselves permanently once the user tries the gesture. */
data class GestureHints(
    val numberSwipeSeen: Boolean = false,
    val timerSwipeSeen: Boolean = false,
)

/**
 * Everything that has to survive the process.
 *
 * Preferences DataStore rather than Room: the whole dataset is a handful of alarms, a handful of
 * cities and two dozen scalars, and none of it is queried; it is read once at start and written
 * whole. A database would add a schema, a migration story and a code generator to store what fits
 * in a few kilobytes of JSON.
 *
 * Alarms and cities are JSON *strings* inside the preference file, using `org.json`, which is in
 * the platform. Adding kotlinx-serialization for two record types would be a plugin, a dependency
 * and a compiler step to save about forty lines.
 *
 * Reads are cold flows. Writes are suspending and atomic per call, so a crash mid-write leaves the
 * previous state rather than half of the new one. For the alarm list that is the difference between
 * an alarm that does not ring and an alarm list that cannot be parsed.
 */
class ClockStore(private val context: Context) {

    val settings: Flow<ClockSettings> = context.prefs.data.map { it.toSettings() }
    val alarms: Flow<List<Alarm>> = context.prefs.data.map { p ->
        p[KEY_ALARMS]?.let(::parseAlarms) ?: SEED_ALARMS
    }
    val cities: Flow<List<WorldCity>> = context.prefs.data.map { p ->
        p[KEY_CITIES]?.let(::parseCities) ?: SEED_CITIES
    }
    val timers: Flow<List<ClockTimer>> = context.prefs.data.map { p ->
        p[KEY_TIMERS]?.let(::parseTimers)
            ?: p[KEY_TIMER]?.let(::parseTimer)?.let(::listOf)
            ?: emptyList()
    }
    val timer: Flow<ClockTimer?> = timers.map { it.firstOrNull() }
    val timerHistory: Flow<List<TimerRun>> = context.prefs.data.map { p ->
        p[KEY_TIMER_HISTORY]?.let(::parseTimerHistory) ?: emptyList()
    }
    val gestureHints: Flow<GestureHints> = context.prefs.data.map { p ->
        GestureHints(
            numberSwipeSeen = p[KEY_HINT_NUMBER_SWIPE] ?: false,
            timerSwipeSeen = p[KEY_HINT_TIMER_SWIPE] ?: false,
        )
    }
    val dismissedHorizonKeys: Flow<Set<String>> = context.prefs.data.map { p ->
        p[KEY_HORIZON_DISMISSED]?.let(::parseStringList)?.toSet() ?: emptySet()
    }
    val stopwatch: Flow<Stopwatch> = context.prefs.data.map { p ->
        p[KEY_STOPWATCH]?.let(::parseStopwatch) ?: Stopwatch()
    }

    /** A one-shot read, for the receivers and services that have no scope to collect in. */
    suspend fun settingsNow(): ClockSettings = settings.first()
    suspend fun alarmsNow(): List<Alarm> = alarms.first()
    suspend fun timersNow(): List<ClockTimer> = timers.first()
    suspend fun timerNow(): ClockTimer? = timersNow().firstOrNull()

    suspend fun putAlarms(list: List<Alarm>) {
        val json = encodeAlarms(list)
        context.prefs.edit { it[KEY_ALARMS] = json }
        mirrorAlarmsToDeviceProtected(context, json)
    }

    suspend fun putCities(list: List<WorldCity>) {
        context.prefs.edit { it[KEY_CITIES] = encodeCities(list) }
    }

    suspend fun putTimers(list: List<ClockTimer>) {
        context.prefs.edit { p ->
            p.remove(KEY_TIMER)
            if (list.isEmpty()) p.remove(KEY_TIMERS) else p[KEY_TIMERS] = encodeTimers(list)
        }
    }

    suspend fun putTimer(t: ClockTimer?) {
        putTimers(if (t == null) emptyList() else listOf(t))
    }

    suspend fun recordTimerRun(durationSeconds: Int, nowMillis: Long = System.currentTimeMillis()) {
        if (durationSeconds <= 0) return
        context.prefs.edit { p ->
            val current = p[KEY_TIMER_HISTORY]?.let(::parseTimerHistory) ?: emptyList()
            val updated = TimerHistory.record(current, durationSeconds, nowMillis)
            p[KEY_TIMER_HISTORY] = encodeTimerHistory(updated)
        }
    }

    suspend fun forgetTimerDuration(durationSeconds: Int) {
        context.prefs.edit { p ->
            val current = p[KEY_TIMER_HISTORY]?.let(::parseTimerHistory) ?: emptyList()
            val updated = TimerHistory.forget(current, durationSeconds)
            if (updated.isEmpty()) p.remove(KEY_TIMER_HISTORY) else p[KEY_TIMER_HISTORY] = encodeTimerHistory(updated)
        }
    }

    suspend fun markNumberSwipeSeen() {
        context.prefs.edit { it[KEY_HINT_NUMBER_SWIPE] = true }
    }

    suspend fun markTimerSwipeSeen() {
        context.prefs.edit { it[KEY_HINT_TIMER_SWIPE] = true }
    }

    suspend fun dismissHorizonKey(key: String) {
        context.prefs.edit { p ->
            val current = p[KEY_HORIZON_DISMISSED]?.let(::parseStringList) ?: emptyList()
            val updated = (current.filterNot { it == key } + key).takeLast(14)
            p[KEY_HORIZON_DISMISSED] = encodeStringList(updated)
        }
    }

    suspend fun putStopwatch(s: Stopwatch) {
        context.prefs.edit { it[KEY_STOPWATCH] = encodeStopwatch(s) }
    }

    /** Monotonic ids, so a rescheduled alarm never collides with a PendingIntent request code. */
    suspend fun nextId(): Long {
        var out = 0L
        context.prefs.edit { p ->
            out = (p[KEY_NEXT_ID] ?: 100L)
            p[KEY_NEXT_ID] = out + 1
        }
        return out
    }

    /* ── Direct Boot safe access ────────────────────────────────────────────────────────── */

    /**
     * Reads alarms safely whether the device is unlocked (normal credential-encrypted DataStore) or
     * locked after an overnight reboot (device-protected mirror). Keeps `LOCKED_BOOT_COMPLETED`
     * from crashing and guarantees morning alarms still ring before first unlock.
     */
    suspend fun alarmsSafe(): List<Alarm> = if (isUserUnlocked(context)) {
        val list = alarmsNow()
        mirrorAlarmsToDeviceProtected(context, encodeAlarms(list))
        list
    } else {
        readBootMirrorAlarms(context)
    }

    suspend fun citiesSafe(): List<WorldCity> =
        if (isUserUnlocked(context)) cities.first() else emptyList()

    suspend fun stopwatchSafe(): Stopwatch =
        if (isUserUnlocked(context)) stopwatch.first() else Stopwatch()

    suspend fun timerHistorySafe(): List<TimerRun> =
        if (isUserUnlocked(context)) timerHistory.first() else emptyList()

    suspend fun putAlarmsSafe(list: List<Alarm>) {
        val json = encodeAlarms(list)
        mirrorAlarmsToDeviceProtected(context, json)
        if (isUserUnlocked(context)) {
            context.prefs.edit { it[KEY_ALARMS] = json }
        }
    }

    suspend fun settingsSafe(): ClockSettings = if (isUserUnlocked(context)) {
        val s = settingsNow()
        mirrorSettingsToDeviceProtected(context, s)
        s
    } else {
        readBootMirrorSettings(context)
    }

    /* ── Widgets ────────────────────────────────────────────────────────────────────────── */

    /**
     * One key per widget id, not one blob holding them all.
     *
     * `DataStore.edit` is atomic per call but not across calls, and two config activities can be
     * alive at once, whether that is two widgets dropped in quick succession or a reconfigure
     * racing a pin callback. A shared map would lose the first write. Per-key also makes deletion
     * a `remove` and the orphan sweep a prefix scan.
     */
    fun widgetConfig(id: Int): Flow<WidgetConfig?> =
        context.prefs.data.map { p -> p[widgetKey(id)]?.let(::parseWidgetConfig) }

    suspend fun widgetConfigNow(id: Int): WidgetConfig? = widgetConfig(id).first()

    suspend fun putWidgetConfig(id: Int, config: WidgetConfig) {
        context.prefs.edit { it[widgetKey(id)] = encodeWidgetConfig(config) }
    }

    /**
     * Also the cancelled-add path: a host that never gets `RESULT_OK` deletes the id and sends
     * `onDeleted`, so one cleanup site covers both and the two cases need not be told apart.
     */
    suspend fun deleteWidgetConfigs(ids: IntArray) {
        context.prefs.edit { p -> ids.forEach { p.remove(widgetKey(it)) } }
    }

    /**
     * Restore-from-backup remap. Every removal happens before any write, in one transaction,
     * because an id may appear in both lists and a naive pairwise loop would delete what it just
     * wrote.
     */
    suspend fun remapWidgetConfigs(old: IntArray, new: IntArray) {
        context.prefs.edit { p ->
            val carried = old.map { p[widgetKey(it)] }
            old.forEach { p.remove(widgetKey(it)) }
            carried.forEachIndexed { i, value ->
                if (value != null && i < new.size) p[widgetKey(new[i])] = value
            }
        }
    }

    /** Safety net for records whose widget vanished without an `onDeleted` (a restore, a crash). */
    suspend fun sweepWidgetConfigs(liveIds: IntArray) {
        val live = liveIds.toHashSet()
        context.prefs.edit { p ->
            p.asMap().keys
                .map { it.name }
                .filter { it.startsWith(WIDGET_PREFIX) }
                .filter { it.removePrefix(WIDGET_PREFIX).toIntOrNull() !in live }
                .forEach { p.remove(stringPreferencesKey(it)) }
        }
    }

    /** Per-widget-ID independent theme override for any non-analog Samay widget. */
    fun widgetTheme(id: Int): Flow<WidgetThemeConfig> =
        context.prefs.data.map { p -> p[widgetThemeKey(id)]?.let(::parseWidgetTheme) ?: WidgetThemeConfig() }

    /** Live map of all placed widget theme overrides, keyed by `appWidgetId`. */
    val allWidgetThemes: Flow<Map<Int, WidgetThemeConfig>> = context.prefs.data.map { p ->
        buildMap {
            p.asMap().forEach { (key, value) ->
                if (key.name.startsWith(WIDGET_THEME_PREFIX) && value is String) {
                    key.name.removePrefix(WIDGET_THEME_PREFIX).toIntOrNull()?.let { id ->
                        put(id, parseWidgetTheme(value))
                    }
                }
            }
        }
    }

    /** Live map of all placed Analog Clock widget configs, keyed by `appWidgetId`. */
    val allWidgetConfigs: Flow<Map<Int, WidgetConfig>> = context.prefs.data.map { p ->
        buildMap {
            p.asMap().forEach { (key, value) ->
                if (key.name.startsWith(WIDGET_PREFIX) && value is String) {
                    key.name.removePrefix(WIDGET_PREFIX).toIntOrNull()?.let { id ->
                        put(id, parseWidgetConfig(value))
                    }
                }
            }
        }
    }

    suspend fun widgetThemeNow(id: Int): WidgetThemeConfig = widgetTheme(id).first()

    suspend fun widgetThemeSafe(id: Int): WidgetThemeConfig =
        if (isUserUnlocked(context)) widgetThemeNow(id) else WidgetThemeConfig()

    suspend fun putWidgetTheme(id: Int, theme: WidgetThemeConfig) {
        context.prefs.edit { p ->
            if (theme.isDefaultFollowApp) {
                p.remove(widgetThemeKey(id))
            } else {
                p[widgetThemeKey(id)] = encodeWidgetTheme(theme)
            }
        }
    }

    suspend fun deleteWidgetThemes(ids: IntArray) {
        if (ids.isEmpty()) return
        context.prefs.edit { p -> ids.forEach { p.remove(widgetThemeKey(it)) } }
    }

    suspend fun remapWidgetThemes(old: IntArray, new: IntArray) {
        context.prefs.edit { p ->
            val carried = old.map { p[widgetThemeKey(it)] }
            old.forEach { p.remove(widgetThemeKey(it)) }
            carried.forEachIndexed { i, value ->
                if (value != null && i < new.size) p[widgetThemeKey(new[i])] = value
            }
        }
    }

    suspend fun update(block: (ClockSettings) -> ClockSettings) {
        var updated = ClockSettings()
        context.prefs.edit { p ->
            updated = block(p.toSettings())
            p.writeSettings(updated)
        }
        mirrorSettingsToDeviceProtected(context, updated)
    }

    companion object {
        private const val WIDGET_PREFIX = "widget:"
        private fun widgetKey(id: Int) = stringPreferencesKey("$WIDGET_PREFIX$id")
        private const val WIDGET_THEME_PREFIX = "widget_theme:"
        private fun widgetThemeKey(id: Int) = stringPreferencesKey("$WIDGET_THEME_PREFIX$id")

        private const val BOOT_MIRROR_PREFS = "clock_boot_mirror"
        private const val MIRROR_ALARMS = "alarms"
        private const val MIRROR_SILENCE = "silenceAfter"
        private const val MIRROR_SNOOZE = "snooze"
        private const val MIRROR_GRADUAL = "gradualVolume"
        private const val MIRROR_TIMER_SOUND = "timerSound"
        private const val MIRROR_TIMER_VIBRATE = "timerVibrate"

        private val KEY_ALARMS = stringPreferencesKey("alarms")
        private val KEY_CITIES = stringPreferencesKey("cities")
        private val KEY_TIMER = stringPreferencesKey("timer")
        private val KEY_TIMERS = stringPreferencesKey("timers")
        private val KEY_TIMER_HISTORY = stringPreferencesKey("timerHistory")
        private val KEY_HINT_NUMBER_SWIPE = booleanPreferencesKey("hintNumberSwipe")
        private val KEY_HINT_TIMER_SWIPE = booleanPreferencesKey("hintTimerSwipe")
        private val KEY_HORIZON_DISMISSED = stringPreferencesKey("horizonDismissed")
        private val KEY_STOPWATCH = stringPreferencesKey("stopwatch")
        private val KEY_NEXT_ID = longPreferencesKey("nextId")

        fun isUserUnlocked(context: Context): Boolean =
            context.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked != false

        private fun mirrorAlarmsToDeviceProtected(context: Context, json: String) {
            runCatching {
                context.createDeviceProtectedStorageContext()
                    .getSharedPreferences(BOOT_MIRROR_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(MIRROR_ALARMS, json)
                    .apply()
            }
        }

        private fun mirrorSettingsToDeviceProtected(context: Context, s: ClockSettings) {
            runCatching {
                context.createDeviceProtectedStorageContext()
                    .getSharedPreferences(BOOT_MIRROR_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(MIRROR_SILENCE, s.alarms.silenceAfterMinutes)
                    .putInt(MIRROR_SNOOZE, s.alarms.snoozeMinutes)
                    .putInt(MIRROR_GRADUAL, s.alarms.gradualVolumeSeconds)
                    .putString(MIRROR_TIMER_SOUND, s.timers.soundUri)
                    .putBoolean(MIRROR_TIMER_VIBRATE, s.timers.vibrate)
                    .apply()
            }
        }

        private fun readBootMirrorAlarms(context: Context): List<Alarm> = runCatching {
            val json = context.createDeviceProtectedStorageContext()
                .getSharedPreferences(BOOT_MIRROR_PREFS, Context.MODE_PRIVATE)
                .getString(MIRROR_ALARMS, null)
            json?.let(::parseAlarms) ?: emptyList()
        }.getOrDefault(emptyList())

        private fun readBootMirrorSettings(context: Context): ClockSettings = runCatching {
            val sp = context.createDeviceProtectedStorageContext()
                .getSharedPreferences(BOOT_MIRROR_PREFS, Context.MODE_PRIVATE)
            ClockSettings(
                alarms = AlarmSettings(
                    silenceAfterMinutes = sp.getInt(MIRROR_SILENCE, 10),
                    snoozeMinutes = sp.getInt(MIRROR_SNOOZE, 10),
                    gradualVolumeSeconds = sp.getInt(MIRROR_GRADUAL, 15),
                ),
                timers = TimerSettings(
                    soundUri = sp.getString(MIRROR_TIMER_SOUND, null),
                    vibrate = sp.getBoolean(MIRROR_TIMER_VIBRATE, true),
                ),
            )
        }.getOrDefault(ClockSettings())

        val SEED_ALARMS = listOf(
            Alarm(1, LocalTime.of(6, 40), "Gym", setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
            Alarm(2, LocalTime.of(7, 15), "Work", Alarm.WEEKDAYS),
            Alarm(3, LocalTime.of(8, 0), "Standup", setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY), enabled = false),
        )

        val SEED_CITIES = listOf(
            WorldCity(ZoneId.of("America/Los_Angeles"), "San Francisco", "United States"),
            WorldCity(ZoneId.of("Europe/London"), "London", "United Kingdom"),
            WorldCity(ZoneId.of("Asia/Tokyo"), "Tokyo", "Japan"),
        )
    }
}

/* ── Settings ⇄ preferences ─────────────────────────────────────────────────────────────────── */

private fun Preferences.toSettings() = ClockSettings(
    alarms = AlarmSettings(
        silenceAfterMinutes = this[intPreferencesKey("silenceAfter")] ?: 10,
        snoozeMinutes = this[intPreferencesKey("snooze")] ?: 10,
        gradualVolumeSeconds = this[intPreferencesKey("gradualVolume")] ?: 15,
        weekStart = enumOr(this[stringPreferencesKey("weekStart")], WeekStart.SYSTEM),
        calendarAwareness = this[booleanPreferencesKey("calendarAwareness")] ?: false,
    ),
    world = WorldClockSettings(
        showSeconds = this[booleanPreferencesKey("showSeconds")] ?: false,
        hourFormat = enumOr(this[stringPreferencesKey("hourFormat")], HourFormat.SYSTEM),
        enabled = this[booleanPreferencesKey("worldTab")] ?: false,
    ),
    timers = TimerSettings(
        soundUri = this[stringPreferencesKey("timerSound")],
        vibrate = this[booleanPreferencesKey("timerVibrate")] ?: true,
    ),
    theme = ThemeSettings(
        dynamicColor = this[booleanPreferencesKey("dynamicColor")] ?: false,
        palette = enumOr(this[stringPreferencesKey("palette")], Palette.CONCEPT),
        darkMode = enumOr(this[stringPreferencesKey("darkMode")], DarkMode.SYSTEM),
        amoledBlack = this[booleanPreferencesKey("amoled")] ?: false,
        blur = this[booleanPreferencesKey("blur")] ?: ThemeSettings().blur,
    ),
)

private fun androidx.datastore.preferences.core.MutablePreferences.writeSettings(s: ClockSettings) {
    this[intPreferencesKey("silenceAfter")] = s.alarms.silenceAfterMinutes
    this[intPreferencesKey("snooze")] = s.alarms.snoozeMinutes
    this[intPreferencesKey("gradualVolume")] = s.alarms.gradualVolumeSeconds
    this[stringPreferencesKey("weekStart")] = s.alarms.weekStart.name
    this[booleanPreferencesKey("calendarAwareness")] = s.alarms.calendarAwareness
    this[booleanPreferencesKey("showSeconds")] = s.world.showSeconds
    this[stringPreferencesKey("hourFormat")] = s.world.hourFormat.name
    this[booleanPreferencesKey("worldTab")] = s.world.enabled
    s.timers.soundUri
        ?.let { this[stringPreferencesKey("timerSound")] = it }
        ?: remove(stringPreferencesKey("timerSound"))
    this[booleanPreferencesKey("timerVibrate")] = s.timers.vibrate
    this[booleanPreferencesKey("dynamicColor")] = s.theme.dynamicColor
    this[stringPreferencesKey("palette")] = s.theme.palette.name
    this[stringPreferencesKey("darkMode")] = s.theme.darkMode.name
    this[booleanPreferencesKey("amoled")] = s.theme.amoledBlack
    this[booleanPreferencesKey("blur")] = s.theme.blur
}

/** Falls back rather than throwing: a preference file written by a newer build must not crash. */
private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
    name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: fallback

/* ── JSON ───────────────────────────────────────────────────────────────────────────────────── */

private fun encodeAlarms(list: List<Alarm>) = JSONArray().apply {
    list.forEach { a ->
        put(
            JSONObject()
                .put("id", a.id)
                .put("time", a.time.toSecondOfDay())
                .put("label", a.label)
                .put("days", JSONArray(a.days.map { it.value }))
                .put("enabled", a.enabled)
                .put("vibrate", a.vibrate)
                .apply { a.soundUri?.let { put("sound", it) } }
                .apply { a.snoozedUntilMillis?.let { put("snoozed", it) } }
                .apply { a.skippedAtMillis?.let { put("skipped", it) } }
        )
    }
}.toString()

private fun parseAlarms(s: String): List<Alarm> = runCatching {
    val arr = JSONArray(s)
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        val days = o.getJSONArray("days")
        Alarm(
            id = o.getLong("id"),
            time = LocalTime.ofSecondOfDay(o.getLong("time")),
            label = o.optString("label", ""),
            days = (0 until days.length()).map { DayOfWeek.of(days.getInt(it)) }.toSet(),
            enabled = o.optBoolean("enabled", true),
            vibrate = o.optBoolean("vibrate", true),
            soundUri = o.optString("sound").takeIf { it.isNotEmpty() },
            snoozedUntilMillis = o.optLong("snoozed").takeIf { it > 0L },
            skippedAtMillis = o.optLong("skipped").takeIf { it > 0L },
        )
    }
}.getOrDefault(emptyList())

/* ── Widget config ⇄ JSON ───────────────────────────────────────────────────────────────── */

private fun encodeWidgetConfig(c: WidgetConfig) = JSONObject()
    .put("v", 1)
    .put("shape", c.shape.name)
    .put("pill", c.pillOrientation.name)
    .put("fit", c.fit.name)
    .put("fill", c.faceFill.name)
    .put("outline", c.outline.name)
    .put("hour", c.hourHand.name)
    .put("minute", c.minuteHand.name)
    .put("second", c.secondHand.name)
    .put("pin", c.centrePin)
    .put("numerals", c.numerals.name)
    .put("indices", c.indexSet.name)
    .put("minor", c.minorIndices.name)
    .put("numeralSize", c.numeralSize.name)
    .put("numeralLayout", c.numeralLayout.name)
    .put("numeralWidth", c.numeralWidth.name)
    .put("numeralWeight", c.numeralWeight.name)
    .put("numeralRound", c.numeralRound.name)
    .put("date", c.date.name)
    .put("datePos", c.datePosition.name)
    .put("colour", c.colour.name)
    .put("palette", c.palette.name)
    .put("appearance", c.appearance.name)
    .put("amoled", c.amoledBlack)
    .toString()

/**
 * Never null and never throws.
 *
 * This is parsed inside a `BroadcastReceiver` with a ten-second deadline and no UI. A record from a
 * newer build, or a truncated write, must come back as a plain working circle, because the
 * alternative is a widget the user can neither see nor repair.
 */
private fun parseWidgetConfig(s: String): WidgetConfig = runCatching {
    val o = JSONObject(s)
    WidgetConfig(
        shape = enumOr(o.optString("shape"), FaceShape.CIRCLE),
        pillOrientation = enumOr(o.optString("pill"), PillOrientation.HORIZONTAL),
        fit = enumOr(o.optString("fit"), FitMode.STRETCH),
        faceFill = enumOr(o.optString("fill"), FaceFill.CONTAINER),
        outline = enumOr(o.optString("outline"), OutlineStyle.NONE),
        hourHand = enumOr(o.optString("hour"), HandStyle.BATON),
        minuteHand = enumOr(o.optString("minute"), HandStyle.BATON),
        secondHand = enumOr(o.optString("second"), HandStyle.OFF),
        centrePin = o.optBoolean("pin", true),
        numerals = enumOr(o.optString("numerals"), NumeralSystem.ARABIC),
        indexSet = enumOr(o.optString("indices"), IndexSet.QUARTERS),
        minorIndices = enumOr(o.optString("minor"), MinorIndex.DOTS),
        numeralSize = enumOr(o.optString("numeralSize"), NumeralSize.MEDIUM),
        numeralLayout = enumOr(o.optString("numeralLayout"), NumeralLayout.CIRCLE_UPRIGHT),
        numeralWidth = enumOr(o.optString("numeralWidth"), NumeralWidth.NORMAL),
        numeralWeight = enumOr(o.optString("numeralWeight"), NumeralWeight.MEDIUM),
        numeralRound = enumOr(o.optString("numeralRound"), NumeralRound.NONE),
        date = enumOr(o.optString("date"), DateMode.NONE),
        datePosition = enumOr(o.optString("datePos"), DatePosition.FOUR_THIRTY),
        colour = enumOr(o.optString("colour"), ColourSource.FOLLOW_APP),
        palette = enumOr(o.optString("palette"), Palette.CONCEPT),
        appearance = enumOr(o.optString("appearance"), WidgetAppearance.FOLLOW_APP),
        amoledBlack = o.optBoolean("amoled", false),
    )
}.getOrDefault(WidgetConfig())

private fun encodeWidgetTheme(t: WidgetThemeConfig) = JSONObject()
    .put("v", 1)
    .put("colour", t.colour.name)
    .put("palette", t.palette.name)
    .put("appearance", t.appearance.name)
    .put("amoled", t.amoledBlack)
    .toString()

private fun parseWidgetTheme(s: String): WidgetThemeConfig = runCatching {
    val o = JSONObject(s)
    WidgetThemeConfig(
        colour = enumOr(o.optString("colour"), ColourSource.FOLLOW_APP),
        palette = enumOr(o.optString("palette"), Palette.CONCEPT),
        appearance = enumOr(o.optString("appearance"), WidgetAppearance.FOLLOW_APP),
        amoledBlack = o.optBoolean("amoled", false),
    )
}.getOrDefault(WidgetThemeConfig())

private fun encodeCities(list: List<WorldCity>) = JSONArray().apply {
    list.forEach {
        put(JSONObject().put("zone", it.zone.id).put("city", it.city).put("region", it.region))
    }
}.toString()

private fun parseCities(s: String): List<WorldCity> = runCatching {
    val arr = JSONArray(s)
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.getJSONObject(i)
        // A zone id can vanish between tzdb releases; drop the row rather than the whole list.
        runCatching { WorldCity(ZoneId.of(o.getString("zone")), o.getString("city"), o.getString("region")) }
            .getOrNull()
    }
}.getOrDefault(emptyList())

private fun encodeTimerObject(t: ClockTimer) = JSONObject()
    .put("id", t.id)
    .put("label", t.label)
    .put("total", t.total.toMillis())
    .put("state", t.state.name)
    .put("deadline", t.deadlineElapsedMillis)
    .put("paused", t.pausedRemaining.toMillis())
    .put("deadlineWall", t.deadlineWallMillis)

private fun encodeTimers(list: List<ClockTimer>) = JSONArray().apply {
    list.forEach { put(encodeTimerObject(it)) }
}.toString()

private fun parseTimerObject(o: JSONObject): ClockTimer = ClockTimer(
    id = o.getLong("id"),
    label = o.optString("label", "Timer"),
    total = Duration.ofMillis(o.getLong("total")),
    state = enumOr(o.getString("state"), TimerState.IDLE),
    deadlineElapsedMillis = o.getLong("deadline"),
    pausedRemaining = Duration.ofMillis(o.getLong("paused")),
    deadlineWallMillis = o.optLong("deadlineWall", 0L),
)

private fun parseTimer(s: String): ClockTimer? = runCatching {
    parseTimerObject(JSONObject(s))
}.getOrNull()

private fun parseTimers(s: String): List<ClockTimer> = runCatching {
    val arr = JSONArray(s)
    (0 until arr.length()).mapNotNull { i -> runCatching { parseTimerObject(arr.getJSONObject(i)) }.getOrNull() }
}.getOrDefault(emptyList())

private fun encodeStopwatch(s: Stopwatch) = JSONObject()
    .put("running", s.running)
    .put("startedAt", s.startedAtElapsed)
    .put("accumulated", s.accumulated.toMillis())
    .put(
        "laps",
        JSONArray().apply {
            s.laps.forEach {
                put(
                    JSONObject().put("i", it.index)
                        .put("split", it.split.toMillis())
                        .put("total", it.total.toMillis())
                )
            }
        }
    )
    .toString()

private fun parseStopwatch(s: String): Stopwatch = runCatching {
    val o = JSONObject(s)
    val laps = o.getJSONArray("laps")
    Stopwatch(
        running = o.getBoolean("running"),
        startedAtElapsed = o.getLong("startedAt"),
        accumulated = Duration.ofMillis(o.getLong("accumulated")),
        laps = (0 until laps.length()).map {
            val l = laps.getJSONObject(it)
            Lap(l.getInt("i"), Duration.ofMillis(l.getLong("split")), Duration.ofMillis(l.getLong("total")))
        },
    )
}.getOrDefault(Stopwatch())

private fun encodeTimerHistory(runs: List<TimerRun>) = JSONArray().apply {
    runs.forEach { r ->
        put(JSONObject().put("s", r.durationSeconds).put("t", r.startedAtMillis))
    }
}.toString()

private fun parseTimerHistory(raw: String): List<TimerRun> = runCatching {
    val arr = JSONArray(raw)
    (0 until arr.length()).mapNotNull { i ->
        runCatching {
            val o = arr.getJSONObject(i)
            val secs = o.getInt("s")
            val at = o.getLong("t")
            if (secs > 0 && at > 0L) TimerRun(secs, at) else null
        }.getOrNull()
    }
}.getOrDefault(emptyList())

private fun encodeStringList(items: List<String>) = JSONArray(items).toString()

private fun parseStringList(raw: String): List<String> = runCatching {
    val arr = JSONArray(raw)
    (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotEmpty() } }
}.getOrDefault(emptyList())
