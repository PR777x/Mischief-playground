package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class FocusAndCategoriesTest {
    private val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    private val minute = 60_000L
    private val hour = 60 * minute
    // Thursday 2026-12-17, 00:00 UTC.
    private val thursday = 1_797_465_600_000L

    private fun at(dayOffset: Int, h: Int, m: Int = 0) = thursday + dayOffset * 24 * hour + h * hour + m * minute

    @Test
    fun `the test clock starts on a Thursday`() {
        utc.timeInMillis = thursday
        assertEquals(Calendar.THURSDAY, utc.get(Calendar.DAY_OF_WEEK))
        assertEquals(0, utc.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `manual focus lasts until its end time or until turned off`() {
        val now = at(0, 12)
        assertTrue(isFocusActive(LauncherSettings(focusUntil = FOCUS_FOREVER), now, utc))
        assertTrue(isFocusActive(LauncherSettings(focusUntil = now + minute), now, utc))
        assertFalse(isFocusActive(LauncherSettings(focusUntil = now - minute), now, utc))
        assertFalse(isFocusActive(LauncherSettings(), now, utc))
        assertNull(focusEndsAt(LauncherSettings(focusUntil = FOCUS_FOREVER), now, utc))
    }

    @Test
    fun `work-hours schedule covers weekdays only`() {
        val s = LauncherSettings(focusScheduled = true, focusStart = 9 * 60, focusEnd = 17 * 60, focusDays = WEEKDAYS)
        assertTrue(isFocusActive(s, at(0, 9), utc))
        assertTrue(isFocusActive(s, at(0, 16, 59), utc))
        assertFalse(isFocusActive(s, at(0, 17), utc))
        assertFalse(isFocusActive(s, at(0, 8, 59), utc))
        // Saturday.
        assertFalse(isFocusActive(s, at(2, 12), utc))
        assertEquals(at(0, 17), focusEndsAt(s, at(0, 10), utc))
    }

    @Test
    fun `overnight schedule belongs to the day it starts`() {
        // 22:00 to 07:00, Thursdays only.
        val s = LauncherSettings(focusScheduled = true, focusStart = 22 * 60, focusEnd = 7 * 60, focusDays = 1 shl 3)
        assertTrue(isFocusActive(s, at(0, 23), utc))
        assertTrue(isFocusActive(s, at(1, 6, 30), utc)) // Friday morning, from Thursday night
        assertFalse(isFocusActive(s, at(0, 6, 30), utc)) // Thursday morning: Wednesday is off
        assertFalse(isFocusActive(s, at(1, 23), utc)) // Friday night
        assertEquals(at(1, 7), scheduledWindowEnd(s, at(0, 23), utc))
    }

    @Test
    fun `turning focus off skips the rest of the scheduled stretch`() {
        val s = LauncherSettings(focusScheduled = true, focusStart = 9 * 60, focusEnd = 17 * 60, focusDays = EVERY_DAY, focusUntil = FOCUS_FOREVER)
        val off = focusTurnedOff(s, at(0, 10), utc)
        assertEquals(0L, off.focusUntil)
        assertFalse(isFocusActive(off, at(0, 16), utc))
        // Back on by itself the next day.
        assertTrue(isFocusActive(off, at(1, 10), utc))
    }

    @Test
    fun `day and time labels`() {
        assertEquals("Mon\u2013Fri", focusDaysLabel(WEEKDAYS))
        assertEquals("Every day", focusDaysLabel(EVERY_DAY))
        assertEquals("Weekends", focusDaysLabel(0b1100000))
        assertEquals("Mon, Wed", focusDaysLabel(0b101))
        assertEquals("9:05", minutesLabel(9 * 60 + 5, true))
        assertEquals("9:05 PM", minutesLabel(21 * 60 + 5, false))
        assertEquals("12:00 AM", minutesLabel(0, false))
    }

    @Test
    fun `declared categories win`() {
        assertEquals(AppCategory.GAMES, categorize(0, false, "com.example.x", "X"))
        assertEquals(AppCategory.MUSIC, categorize(1, false, "com.example.x", "X"))
        assertEquals(AppCategory.GAMES, categorize(-1, true, "com.example.x", "X"))
        assertEquals(AppCategory.SOCIAL, categorize(4, false, "com.example.bank", "Bank"))
    }

    @Test
    fun `undeclared apps are guessed from their names`() {
        assertEquals(AppCategory.SOCIAL, categorize(-1, false, "com.whatsapp", "WhatsApp"))
        assertEquals(AppCategory.SOCIAL, categorize(-1, false, "com.samsung.android.messaging", "Messages"))
        assertEquals(AppCategory.HEALTH, categorize(-1, false, "com.sec.android.app.shealth", "Samsung Health"))
        assertEquals(AppCategory.MONEY, categorize(-1, false, "com.chase.sig.android", "Chase"))
        assertEquals(AppCategory.MAPS, categorize(-1, false, "com.google.android.apps.maps", "Maps"))
        assertEquals(AppCategory.PRODUCTIVITY, categorize(-1, false, "com.google.android.gm", "Gmail"))
        assertEquals(AppCategory.TOOLS, categorize(-1, false, "com.sec.android.app.popupcalculator", "Calculator"))
        assertEquals(AppCategory.VIDEO, categorize(-1, false, "com.wbd.hbomax", "Max"))
        assertEquals(AppCategory.OTHER, categorize(-1, false, "com.example.zzz", "Zzz"))
        assertEquals(AppCategory.PHOTOS, categoryNamed("PHOTOS"))
        assertNull(categoryNamed("NOPE"))
    }
}
