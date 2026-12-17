package com.mischief.launcher.ui

import com.mischief.launcher.data.AppFacts
import com.mischief.launcher.data.AppUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InsightsTest {
    private data class App(
        override val packageName: String,
        override val key: String = "$packageName/Main#0",
        override val isWorkProfile: Boolean = false,
        override val isSystem: Boolean = false,
        override val installTime: Long = 0L,
    ) : AppFacts

    private val day = 24L * 60 * 60 * 1000
    private val now = 400 * day

    private fun suggest(
        apps: List<App>,
        usage: Map<String, AppUsage>?,
        launches: Map<String, Int> = emptyMap(),
        onHome: Set<String> = emptySet(),
        dismissed: Set<String> = emptySet(),
    ) = suggestForHome(apps, { it }, onHome, dismissed, usage, launches).map { it.item.packageName }

    @Test fun mostUsedFirstAndRarelyUsedLeftOut() {
        val apps = listOf(App("maps"), App("chat"), App("rare"))
        val usage = mapOf(
            "maps" to AppUsage(opens = 5),
            "chat" to AppUsage(opens = 40),
            "rare" to AppUsage(opens = 2),
        )
        assertEquals(listOf("chat", "maps"), suggest(apps, usage))
    }

    @Test fun screenTimeCounts() {
        val apps = listOf(App("video"), App("timer"))
        val usage = mapOf(
            "video" to AppUsage(opens = 4, foregroundMs = 600 * 60_000L),
            "timer" to AppUsage(opens = 20),
        )
        assertEquals(listOf("video", "timer"), suggest(apps, usage))
    }

    @Test fun skipsHomeDismissedAndOtherIconsOfHomeApps() {
        val apps = listOf(App("a"), App("b"), App("c"), App("c", key = "c/Other#0"))
        val usage = apps.associate { it.packageName to AppUsage(opens = 10) }
        val result = suggest(apps, usage, onHome = setOf("a/Main#0", "c/Main#0"), dismissed = setOf("b/Main#0"))
        assertTrue(result.isEmpty())
    }

    @Test fun withoutUsageAccessFallsBackToLauncherOpens() {
        val apps = listOf(App("a"), App("b"))
        assertEquals(listOf("b"), suggest(apps, usage = null, launches = mapOf("b/Main#0" to 4, "a/Main#0" to 1)))
    }

    @Test fun oneSuggestionPerApp() {
        val apps = listOf(App("g", key = "g/Search#0"), App("g", key = "g/Lens#0"))
        val result = suggestForHome(apps, { it }, emptySet(), emptySet(), mapOf("g" to AppUsage(opens = 9)), mapOf("g/Lens#0" to 3))
        assertEquals(listOf("g/Lens#0"), result.map { it.item.key })
    }

    private fun unused(
        apps: List<App>,
        lastUsed: Map<String, Long>,
        protected: Set<String> = emptySet(),
        kept: Set<String> = emptySet(),
    ) = findUnused(apps, { it }, lastUsed, protected, kept, now).map { it.item.packageName }

    @Test fun unusedAppsOldestFirst() {
        val apps = listOf(App("daily"), App("stale"), App("ancient"), App("never"))
        val lastUsed = mapOf("daily" to now - day, "stale" to now - 45 * day, "ancient" to now - 80 * day)
        assertEquals(listOf("never", "ancient", "stale"), unused(apps, lastUsed))
    }

    @Test fun unusedSkipsSystemWorkProtectedKeptAndNewApps() {
        val apps = listOf(
            App("system", isSystem = true),
            App("work", isWorkProfile = true),
            App("keyboard"),
            App("kept"),
            App("fresh", installTime = now - 3 * day),
            App("junk"),
        )
        val lastUsed = mapOf("other" to now)
        assertEquals(listOf("junk"), unused(apps, lastUsed, protected = setOf("keyboard"), kept = setOf("kept/Main#0")))
    }

    @Test fun noUsageDataMeansNothingIsUnused() {
        assertTrue(unused(listOf(App("a")), emptyMap()).isEmpty())
    }

    @Test fun labels() {
        assertEquals("Last opened 47 days ago", unusedLabel(now - 47 * day, now))
        assertEquals("Not opened in 3 months", unusedLabel(null, now))
        assertEquals("12 opens", usageLabel(12, 30))
        assertEquals("3h 10m", usageLabel(12, 190))
        assertEquals("212 MB", formatBytes(212L * 1024 * 1024))
        assertEquals("1.4 GB", formatBytes(1503238554L))
    }
}
