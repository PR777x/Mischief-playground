package com.mischief.launcher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchTest {
    private fun rank(labels: List<String>, query: String) = rankByQuery(labels, query) { it }

    @Test
    fun prefixBeatsContainsBeatsLettersInOrder() {
        assertEquals(
            listOf("Maps", "Gmail", "Amazon", "Messages"),
            rank(listOf("Maps", "Gmail", "Messages", "Amazon"), "ma"),
        )
    }

    @Test
    fun wordStartBeatsContains() {
        assertEquals(listOf("Google Maps", "Gmail"), rank(listOf("Gmail", "Google Maps"), "ma"))
    }

    @Test
    fun initialsMatch() {
        assertEquals(listOf("Gmail", "Google Maps"), rank(listOf("Google Maps", "Gmail", "Settings"), "gm"))
    }

    @Test
    fun usageBreaksTies() {
        // All three start with "s": the most-used comes first, the rest stay alphabetical.
        val uses = mapOf("Spotify" to 9)
        assertEquals(
            listOf("Spotify", "Settings", "Slack"),
            rankByQuery(listOf("Settings", "Slack", "Spotify"), "s", boost = { uses[it] ?: 0 }) { it },
        )
    }

    @Test
    fun ignoresCaseAndAccents() {
        assertEquals(0, matchScore("Café Rio", "CAFE"))
    }

    @Test
    fun noMatch() {
        assertNull(matchScore("Photos", "xyz"))
        assertNull(matchScore("Photos", "   "))
    }

    @Test
    fun sectionLetters() {
        assertEquals("E", sectionLetter("élan"))
        assertEquals("#", sectionLetter("1Password"))
        assertEquals("M", sectionLetter("  maps"))
        assertEquals("#", sectionLetter(""))
    }
}
