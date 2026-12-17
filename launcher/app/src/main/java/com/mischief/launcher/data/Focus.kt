package com.mischief.launcher.data

import java.util.Calendar

// Plain Kotlin, so focus mode's rules are covered by JVM unit tests.

/** Whether focus mode is on at [now]: turned on by hand, or inside its schedule. */
fun isFocusActive(s: LauncherSettings, now: Long, calendar: Calendar = Calendar.getInstance()): Boolean {
    if (s.focusUntil == FOCUS_FOREVER || s.focusUntil > now) return true
    if (!s.focusScheduled || now < s.focusSkipUntil) return false
    return scheduledWindowEnd(s, now, calendar) != null
}

/**
 * When the scheduled stretch that [now] falls in ends, or null if [now] is outside the
 * schedule. A stretch can run past midnight (22:00 to 07:00): it belongs to the day it starts.
 */
fun scheduledWindowEnd(s: LauncherSettings, now: Long, calendar: Calendar = Calendar.getInstance()): Long? {
    if (s.focusStart == s.focusEnd || s.focusDays == 0) return null
    val c = calendar.clone() as Calendar
    c.timeInMillis = now
    val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    val today = dayBit(c)
    val yesterday = (today + 6) % 7
    fun on(day: Int) = s.focusDays and (1 shl day) != 0

    val endDayOffset: Int = if (s.focusStart < s.focusEnd) {
        if (on(today) && minute >= s.focusStart && minute < s.focusEnd) 0 else return null
    } else {
        when {
            on(today) && minute >= s.focusStart -> 1
            on(yesterday) && minute < s.focusEnd -> 0
            else -> return null
        }
    }
    c.add(Calendar.DAY_OF_YEAR, endDayOffset)
    c.set(Calendar.HOUR_OF_DAY, s.focusEnd / 60)
    c.set(Calendar.MINUTE, s.focusEnd % 60)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/** When focus mode, on at [now], turns itself off; null if it stays on until turned off. */
fun focusEndsAt(s: LauncherSettings, now: Long, calendar: Calendar = Calendar.getInstance()): Long? {
    val manual = when {
        s.focusUntil == FOCUS_FOREVER -> return null
        s.focusUntil > now -> s.focusUntil
        else -> null
    }
    val scheduled = if (s.focusScheduled && now >= s.focusSkipUntil) scheduledWindowEnd(s, now, calendar) else null
    return listOfNotNull(manual, scheduled).maxOrNull()
}

/** The settings with focus mode turned off now, including the rest of a scheduled stretch. */
fun focusTurnedOff(s: LauncherSettings, now: Long, calendar: Calendar = Calendar.getInstance()): LauncherSettings {
    val windowEnd = if (s.focusScheduled) scheduledWindowEnd(s, now, calendar) else null
    return s.copy(focusUntil = 0L, focusSkipUntil = windowEnd ?: s.focusSkipUntil)
}

/** Monday 0 ... Sunday 6. */
private fun dayBit(c: Calendar): Int = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7

/** "Mon–Fri", "Every day", "Sat, Sun". */
fun focusDaysLabel(days: Int): String {
    val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    return when (days and EVERY_DAY) {
        EVERY_DAY -> "Every day"
        WEEKDAYS -> "Mon\u2013Fri"
        0b1100000 -> "Weekends"
        0 -> "No days"
        else -> names.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
    }
}

/** "9:00" or "21:30" in 24-hour time, or "9:00 AM" style when [is24h] is false. */
fun minutesLabel(minutes: Int, is24h: Boolean): String {
    val h = minutes / 60
    val m = minutes % 60
    return if (is24h) "%d:%02d".format(h, m)
    else "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")
}
