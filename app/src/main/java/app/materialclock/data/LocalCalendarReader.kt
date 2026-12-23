package app.materialclock.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import app.materialclock.core.CalendarEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

/**
 * Strictly local, read-only query against Android's on-device `CalendarContract.Instances`.
 *
 * Never requests permissions itself and never touches the network. Returns an empty list if
 * `READ_CALENDAR` has not been explicitly granted by the user.
 */
object LocalCalendarReader {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Reads visible calendar instances spanning `[now - 24h, now + 48h]` so both local timed events
     * and UTC-aligned all-day events for tomorrow are captured accurately in every time zone.
     */
    suspend fun readUpcoming(context: Context, now: ZonedDateTime): List<CalendarEvent> =
        withContext(Dispatchers.IO) {
            if (!hasPermission(context)) return@withContext emptyList()
            val windowStart = now.minusHours(24).toInstant().toEpochMilli()
            val windowEnd = now.plusHours(48).toInstant().toEpochMilli()
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.AVAILABILITY,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                CalendarContract.Instances.VISIBLE,
            )
            runCatching {
                val out = mutableListOf<CalendarEvent>()
                CalendarContract.Instances.query(
                    context.contentResolver,
                    projection,
                    windowStart,
                    windowEnd,
                )?.use { cursor ->
                    val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                    val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                    val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                    val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                    val availIdx = cursor.getColumnIndex(CalendarContract.Instances.AVAILABILITY)
                    val calIdx = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
                    val visibleIdx = cursor.getColumnIndex(CalendarContract.Instances.VISIBLE)

                    while (cursor.moveToNext()) {
                        if (visibleIdx >= 0 && cursor.getInt(visibleIdx) == 0) continue
                        val title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else ""
                        val begin = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                        val end = if (endIdx >= 0) cursor.getLong(endIdx) else begin
                        val allDay = allDayIdx >= 0 && cursor.getInt(allDayIdx) != 0
                        val isFree = availIdx >= 0 &&
                            cursor.getInt(availIdx) == CalendarContract.Events.AVAILABILITY_FREE
                        val calName = if (calIdx >= 0) cursor.getString(calIdx).orEmpty() else ""
                        if (begin > 0L) {
                            out += CalendarEvent(
                                title = title,
                                startMillis = begin,
                                endMillis = end,
                                allDay = allDay,
                                isFree = isFree,
                                calendarName = calName,
                            )
                        }
                    }
                }
                out
            }.getOrDefault(emptyList())
        }
}
