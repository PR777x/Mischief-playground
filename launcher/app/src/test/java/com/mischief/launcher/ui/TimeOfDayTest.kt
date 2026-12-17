package com.mischief.launcher.ui

import com.mischief.launcher.data.AppFacts
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeOfDayTest {
    private data class App(
        override val packageName: String,
        override val key: String = "$packageName/Main#0",
        override val isWorkProfile: Boolean = false,
        override val isSystem: Boolean = false,
        override val installTime: Long = 0L,
    ) : AppFacts

    private fun hours(vararg pairs: Pair<Int, Int>) = IntArray(24).also { a -> pairs.forEach { (h, n) -> a[h] = n } }

    private val news = App("news")
    private val games = App("games")
    private val chat = App("chat")

    // News in the morning, games at night, chat all day long.
    private val hourly = mapOf(
        "news" to hours(7 to 20, 8 to 25),
        "games" to hours(21 to 20, 22 to 25),
        "chat" to IntArray(24) { 3 },
    )
    private val totals = hourly.mapValues { it.value.sum() }

    private fun rank(hour: Int, timeAware: Boolean = true) = rankForNow(
        listOf(news, games, chat), { it }, totals, hourly, emptyMap(), emptyMap(), hour, timeAware,
    )

    @Test
    fun `mornings and evenings get different chips`() {
        assertEquals(news, rank(8).first())
        assertEquals(games, rank(22).first())
    }

    @Test
    fun `without time of day the most used app leads`() {
        assertEquals(chat, rank(8, timeAware = false).first())
    }

    @Test
    fun `neighboring hours count half`() {
        assertEquals(25f + 0.5f * 20f, nearHour(hourly["news"], 8), 0.01f)
        assertEquals(3f + 3f, nearHour(hourly["chat"], 0), 0.01f)
        assertEquals(0f, nearHour(null, 5), 0.01f)
    }

    @Test
    fun `launcher launches are counted by hour and skip unknown hours`() {
        val result = hourlyLaunches(listOf("a", "b", "a", "c"), listOf(9, 9, 10, -1))
        assertEquals(1, result.getValue("a")[9])
        assertEquals(1, result.getValue("a")[10])
        assertEquals(1, result.getValue("b")[9])
        assertEquals(null, result["c"])
    }

    @Test
    fun `apps with no use are not suggested`() {
        val idle = App("idle")
        val ranked = rankForNow(listOf(idle, chat), { it }, totals, hourly, emptyMap(), emptyMap(), 12, true)
        assertEquals(listOf(chat), ranked)
    }
}
