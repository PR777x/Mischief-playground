package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class HomeInfoTest {
    private val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    private val minute = 60_000L
    private val hour = 60 * minute
    // 2026-12-17 08:00 UTC
    private val now = 1_797_494_400_000L
    private val midnight = startOfDay(now, utc)

    @Test
    fun `start of day is midnight`() {
        assertEquals(now - 8 * hour, midnight)
    }

    @Test
    fun `fahrenheit follows the region on auto`() {
        assertTrue(useFahrenheit(TempUnit.AUTO, "US"))
        assertFalse(useFahrenheit(TempUnit.AUTO, "GB"))
        assertTrue(useFahrenheit(TempUnit.FAHRENHEIT, "DE"))
        assertFalse(useFahrenheit(TempUnit.CELSIUS, "US"))
    }

    @Test
    fun `reads an Open-Meteo forecast`() {
        val json = """
            {"current":{"time":"2026-12-17T08:00","temperature_2m":41.6,"weather_code":61,"is_day":1},
             "daily":{"temperature_2m_max":[47.2],"temperature_2m_min":[35.4]}}
        """.trimIndent()
        val w = parseForecast(json, fahrenheit = true, now = now)
        assertEquals(42, w.temperature)
        assertEquals(47, w.high)
        assertEquals(35, w.low)
        assertEquals(61, w.code)
        assertEquals("\u2602 42\u00b0", w.short)
        assertEquals("Rain", weatherDescription(w.code))
    }

    @Test
    fun `reads places from the geocoder`() {
        val json = """
            {"results":[{"name":"Portland","latitude":45.52,"longitude":-122.68,"admin1":"Oregon","country":"United States"},
                        {"name":"Portland","latitude":43.66,"longitude":-70.26,"admin1":"Maine","country":"United States"}]}
        """.trimIndent()
        val places = parsePlaces(json)
        assertEquals(2, places.size)
        assertEquals("Portland, Oregon, United States", places[0].name)
        assertEquals(45.52f, places[0].lat, 0.001f)
        assertTrue(parsePlaces("{}").isEmpty())
    }

    @Test
    fun `clear night shows the moon`() {
        assertEquals("\u263E", weatherSymbol(0, isDay = false))
        assertEquals("\u2600", weatherSymbol(0, isDay = true))
        assertEquals("\u2744", weatherSymbol(73))
    }

    @Test
    fun `next event skips all-day, ended and far-off events`() {
        val events = listOf(
            AgendaEvent("Holiday", midnight, midnight + 24 * hour, allDay = true),
            AgendaEvent("Breakfast", now - 2 * hour, now - hour, allDay = false),
            AgendaEvent("Standup", now + 2 * hour, now + 2 * hour + 15 * minute, allDay = false),
            AgendaEvent("Next week", now + 7 * 24 * hour, now + 7 * 24 * hour + hour, allDay = false),
        )
        assertEquals("Standup", pickNextEvent(events, now)?.title)
        assertNull(pickNextEvent(events.take(2), now))
    }

    @Test
    fun `event labels say now, today or tomorrow`() {
        val fmt: (Long) -> String = { t -> "%d:%02d".format(((t - midnight) / hour) % 24, ((t - midnight) / minute) % 60) }
        assertEquals("Now: Call", eventLabel(AgendaEvent("Call", now - minute, now + hour, false), now, fmt, utc))
        assertEquals("Standup at 10:30", eventLabel(AgendaEvent("Standup", now + 150 * minute, now + 3 * hour, false), now, fmt, utc))
        assertEquals("Tomorrow 9:00 Dentist", eventLabel(AgendaEvent("Dentist", midnight + 33 * hour, midnight + 34 * hour, false), now, fmt, utc))
        assertEquals("Event at 9:00", eventLabel(AgendaEvent(" ", midnight + 9 * hour, midnight + 10 * hour, false), now, fmt, utc))
    }

    @Test
    fun `screen time adds up time apps are in front`() {
        val ticks = listOf(
            // Already open at midnight, closed at 00:10.
            UsageTick("reader", TICK_BACKGROUND, midnight + 10 * minute),
            UsageTick("launcher", TICK_FOREGROUND, midnight + 10 * minute),
            UsageTick("launcher", TICK_BACKGROUND, midnight + 11 * minute),
            UsageTick("chat", TICK_FOREGROUND, midnight + 11 * minute),
            // Switching activities inside the same app doesn't break the run.
            UsageTick("chat", TICK_BACKGROUND, midnight + 20 * minute),
            UsageTick("chat", TICK_FOREGROUND, midnight + 20 * minute),
            UsageTick("chat", TICK_SCREEN_OFF, midnight + 31 * minute),
            UsageTick("android", TICK_SCREEN_OFF, midnight + 31 * minute),
            // Still open now.
            UsageTick("maps", TICK_FOREGROUND, now - 5 * minute),
        )
        val total = screenTime(ticks, midnight, now, excluded = setOf("launcher"))
        assertEquals((10 + 20 + 5) * minute, total)
    }

    @Test
    fun `durations read naturally`() {
        assertEquals("under a minute", durationLabel(30_000))
        assertEquals("45m", durationLabel(45 * minute))
        assertEquals("2h 14m", durationLabel(134 * minute))
    }
}
