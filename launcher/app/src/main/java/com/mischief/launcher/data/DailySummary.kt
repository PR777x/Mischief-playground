package com.mischief.launcher.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import java.util.Calendar

/** One calendar event, as the summary line needs it. */
data class AgendaEvent(val title: String, val begin: Long, val end: Long, val allDay: Boolean)

/** A single movement of an app to or from the front, from Android's usage events. */
data class UsageTick(val packageName: String, val type: Int, val time: Long)

/** Reads the calendar for the next thing on today's agenda. Needs the calendar permission. */
object Agenda {
    private const val TAG = "Agenda"
    private const val HOUR = 3_600_000L

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Events from a bit before [now] to a day and a half after it, from calendars shown in the calendar app. */
    fun upcoming(context: Context, now: Long): List<AgendaEvent> {
        if (!hasPermission(context)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 12 * HOUR)
            ContentUris.appendId(it, now + 36 * HOUR)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
        )
        val selection = "${CalendarContract.Instances.VISIBLE} = 1 AND " +
            "${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return runCatching {
            context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(AgendaEvent(c.getString(0).orEmpty().trim(), c.getLong(1), c.getLong(2), c.getInt(3) == 1))
                    }
                }
            }.orEmpty()
        }.onFailure { Log.w(TAG, "Couldn't read the calendar", it) }.getOrDefault(emptyList())
    }
}

/**
 * The event to show: one going on now, or the next to start within [withinMs]. All-day events
 * are left out, since they'd sit there all day.
 */
fun pickNextEvent(events: List<AgendaEvent>, now: Long, withinMs: Long = 24 * 3_600_000L): AgendaEvent? =
    events.asSequence()
        .filter { !it.allDay && it.end > now && it.begin <= now + withinMs }
        .sortedBy { it.begin }
        .firstOrNull()

/**
 * "Now: Standup", "Standup at 10:30" or "Tomorrow 9:00 Dentist". [formatTime] turns a time into
 * "10:30" in the user's 12/24-hour format; [calendar] gives the time zone.
 */
fun eventLabel(
    event: AgendaEvent,
    now: Long,
    formatTime: (Long) -> String,
    calendar: Calendar = Calendar.getInstance(),
): String {
    val title = event.title.ifBlank { "Event" }
    if (event.begin <= now) return "Now: $title"
    return if (sameDay(event.begin, now, calendar)) "$title at ${formatTime(event.begin)}"
    else "Tomorrow ${formatTime(event.begin)} $title"
}

private fun sameDay(a: Long, b: Long, calendar: Calendar): Boolean {
    val c = calendar.clone() as Calendar
    c.timeInMillis = a
    val day = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    c.timeInMillis = b
    return day == c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
}

/** Midnight at the start of the day [now] falls in. */
fun startOfDay(now: Long, calendar: Calendar = Calendar.getInstance()): Long {
    val c = calendar.clone() as Calendar
    c.timeInMillis = now
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/**
 * Time apps spent on screen between [start] and [now], from the usage events in that span,
 * leaving out [excluded] packages (the home screen). An app already open at [start] counts
 * from [start]; one still open counts up to [now].
 */
fun screenTime(ticks: List<UsageTick>, start: Long, now: Long, excluded: Set<String>): Long {
    var total = 0L
    var front: String? = null
    var since = start
    var seenAny = false
    fun close(at: Long) {
        val app = front ?: return
        if (app !in excluded) total += (at - since).coerceAtLeast(0L)
        front = null
    }
    for (tick in ticks) {
        val at = tick.time.coerceIn(start, now)
        when (tick.type) {
            TICK_FOREGROUND -> {
                if (front != tick.packageName) {
                    close(at)
                    front = tick.packageName
                    since = at
                }
            }
            TICK_BACKGROUND -> {
                if (front == tick.packageName) close(at)
                // Open since before [start]: its first event of the day is going to the back.
                else if (!seenAny && front == null && tick.packageName !in excluded) total += at - start
            }
            TICK_SCREEN_OFF -> close(at)
        }
        seenAny = true
    }
    close(now)
    return total
}

/** ACTIVITY_RESUMED / MOVE_TO_FOREGROUND. */
const val TICK_FOREGROUND = 1
/** ACTIVITY_PAUSED / MOVE_TO_BACKGROUND. */
const val TICK_BACKGROUND = 2
/** SCREEN_NON_INTERACTIVE. */
const val TICK_SCREEN_OFF = 16

/** "2h 14m", "45m" or "under a minute". */
fun durationLabel(ms: Long): String {
    val minutes = ms / 60_000L
    return when {
        minutes < 1 -> "under a minute"
        minutes < 60 -> "${minutes}m"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }
}
