package edu.virginia.cs4720.eta.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** One event occurrence, from the Google Calendar API or the phone's own calendars. */
data class CalendarEvent(
    val id: String,
    val title: String,
    val begin: LocalDateTime,
    val end: LocalDateTime,
    val location: String,
    val calendarName: String,
    val source: String = PHONE,
) {
    /**
     * Saved on imported plans so importing twice doesn't make duplicates.
     * Google gives each occurrence of a repeating event its own id; the phone doesn't, so add the start.
     */
    val importKey: String get() = if (source == GOOGLE) "gcal_$id" else "cal_${id}_$begin"

    companion object {
        const val GOOGLE = "google"
        const val PHONE = "phone"
    }
}

/**
 * Reads upcoming events with Android's CalendarContract.
 * Any Google account signed in on the phone syncs its Google Calendar here,
 * so no OAuth or Calendar API key is needed; only the READ_CALENDAR permission.
 */
class CalendarImport(context: Context) {
    private val appContext = context.applicationContext

    fun upcoming(days: Long = 14): List<CalendarEvent> {
        if (!hasPermission(appContext)) return emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + days * 24 * 60 * 60 * 1000)
        }.build()
        val columns = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
        )
        val zone = ZoneId.systemDefault()
        fun time(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), zone)

        val events = mutableListOf<CalendarEvent>()
        appContext.contentResolver.query(uri, columns, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(5) == 1) continue   // all-day events have no time to leave by
                events += CalendarEvent(
                    id = c.getLong(0).toString(),
                    title = c.getString(1).orEmpty().ifBlank { "(No title)" },
                    begin = time(c.getLong(2)),
                    end = time(c.getLong(3)),
                    location = c.getString(4).orEmpty().trim(),
                    calendarName = c.getString(6).orEmpty(),
                )
            }
        }
        return events
    }

    companion object {
        fun hasPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
                PackageManager.PERMISSION_GRANTED
    }
}

/**
 * Hands the tapped calendar event to the New plan screen (an event is too big for a nav argument).
 * The screen also gets the event's importKey as a nav argument and checks it matches.
 */
object PendingImport {
    var event: CalendarEvent? = null
}
