package com.mischief.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSectionsTest {
    private val row = LauncherSettings(homeLayout = HomeLayout.ROW, appsH = HAnchor.CENTER, appsV = VAnchor.BOTTOM, showSearchButton = false, iconSize = 36f)

    /** All three bottom spots and the one in the very middle. */
    private val bottomAndCenter = row
        .toggleCell(HAnchor.LEFT, VAnchor.BOTTOM).toggleCell(HAnchor.RIGHT, VAnchor.BOTTOM).toggleCell(HAnchor.CENTER, VAnchor.CENTER)

    @Test fun oneSpotIsJustThePosition() {
        assertEquals(setOf(7), row.rowCells)
        assertEquals(listOf(RowSection(VAnchor.BOTTOM, 1, 1)), rowSections(row.rowCells))
    }

    @Test fun neighborsJoinAndTheBottomComesFirst() {
        assertEquals(
            listOf(RowSection(VAnchor.BOTTOM, 0, 2), RowSection(VAnchor.CENTER, 1, 1)),
            rowSections(bottomAndCenter.rowCells),
        )
        assertEquals(listOf(RowSection(VAnchor.TOP, 0, 0), RowSection(VAnchor.TOP, 2, 2)), rowSections(setOf(0, 2)))
    }

    @Test fun togglingKeepsAPositionForOtherLayouts() {
        assertEquals(HAnchor.CENTER, bottomAndCenter.appsH)
        assertEquals(VAnchor.BOTTOM, bottomAndCenter.appsV)
        val onlyTopLeft = row.toggleCell(HAnchor.LEFT, VAnchor.TOP).toggleCell(HAnchor.CENTER, VAnchor.BOTTOM)
        assertEquals(HAnchor.LEFT to VAnchor.TOP, onlyTopLeft.appsH to onlyTopLeft.appsV)
        assertTrue(onlyTopLeft.appsCells.isEmpty())
        // The last spot stays on.
        assertEquals(row, row.toggleCell(HAnchor.CENTER, VAnchor.BOTTOM))
    }

    @Test fun everySectionGetsApps() {
        assertEquals(listOf(4, 1), shareApps(5, listOf(7, 2), listOf(null, null)))
        assertEquals(listOf(7, 2), shareApps(9, listOf(7, 2), listOf(null, null)))
        assertEquals(listOf(10, 2), shareApps(12, listOf(7, 2), listOf(null, null)))
        assertEquals(listOf(5, 3), shareApps(8, listOf(7, 2), listOf(null, 3)))
        assertEquals(listOf(1, 0), shareApps(1, listOf(7, 2), listOf(null, null)))
        assertEquals(listOf(0, 0), shareApps(0, listOf(7, 2), listOf(null, null)))
    }

    @Test fun noAppIsEverLostOrShownTwice() {
        for (cells in 1 until 512) for (count in listOf(0, 1, 3, 8, 23)) for (search in listOf(true, false)) {
            val picked = (0..8).filter { cells and (1 shl it) != 0 }.toSet()
            val s = row.copy(appsCells = picked, showSearchButton = search, sectionApps = mapOf(4 to 1, 6 to 40))
            val plan = RowPlanner.plan(s, count, 384f)
            assertEquals(count, plan.sections.sumOf { it.count })
            var next = 0
            plan.sections.forEach { p -> assertEquals(next, p.start); next += p.count }
            plan.sections.forEach { assertTrue(it.x >= 0f && it.x + it.width <= 384.01f) }
        }
    }

    @Test fun moreAppsThanFitUseTheWholeWidth() {
        val plan = RowPlanner.plan(row, 12, 384f).sections.single()
        assertTrue(plan.scrolls)
        assertEquals(0f, plan.x, 0f)
        assertEquals(384f, plan.width, 0f)
        assertEquals(1, plan.visible % 2)
    }

    @Test fun twoSectionsHoldMoreWithoutScrolling() {
        val plan = RowPlanner.plan(bottomAndCenter, 9, 384f)
        assertEquals(listOf(7, 2), plan.sections.map { it.count })
        assertFalse(plan.sections.any { it.scrolls })
        val one = RowPlanner.plan(bottomAndCenter.copy(sectionApps = mapOf(4 to 1)), 8, 384f)
        assertEquals(listOf(7, 1), one.sections.map { it.count })
    }

    @Test fun shrinkToFitCoversAllSections() {
        val plan = RowPlanner.plan(bottomAndCenter.copy(iconSize = 60f, shrinkToFit = true), 8, 384f)
        assertTrue(plan.icon < 60f)
        assertFalse(plan.sections.any { it.scrolls })
    }

    @Test fun sectionsSurviveSavingAndSharing() {
        val s = bottomAndCenter.copy(sectionApps = mapOf(4 to 1))
        val back = LauncherPrefs.decodeSettings(JSONObject(LauncherPrefs.encodeSettings(s).toString()))
        assertEquals(s, back)
        val shared = ThemeCode.decode(ThemeCode.encode("Two rows", s))!!.second
        assertEquals(s.appsCells, shared.appsCells)
        assertEquals(s.sectionApps, shared.sectionApps)
    }

    @Test fun clockSitsBetweenLines() {
        val lines = mapOf(VAnchor.CENTER to 60, VAnchor.BOTTOM to 60)
        val roomy = placeLines(800, 200, 56, lines, 12)
        assertEquals(56, roomy.clock)
        assertEquals(370, roomy.lines[VAnchor.CENTER])
        // Too tall to go above the middle line: that line moves down.
        val tight = placeLines(500, 300, 35, lines, 12)
        assertEquals(0, tight.clock)
        assertEquals(312, tight.lines[VAnchor.CENTER])
        assertEquals(440, tight.lines[VAnchor.BOTTOM])
    }

    @Test fun sharedCodesCantBreakHome() {
        val bad = LauncherPrefs.decodeSettings(
            JSONObject("""{"iconSize":99999,"clockSize":-5,"arcSize":0,"textScale":"x","homeSearchAlpha":7,"appsCells":[1,77,-2],"sectionApps":{"4":-3,"q":2,"1":5}}"""),
        )
        assertEquals(96f, bad.iconSize, 0f)
        assertEquals(32f, bad.clockSize, 0f)
        assertEquals(0.4f, bad.arcSize, 0f)
        assertEquals(1f, bad.textScale, 0f)
        assertEquals(1f, bad.homeSearchAlpha, 0f)
        assertEquals(setOf(1), bad.appsCells)
        assertEquals(mapOf(1 to 5), bad.sectionApps)
        val theirs = ThemeCode.decode(ThemeCode.encode("Pack", LauncherSettings(iconPack = "com.pack", iconSize = 40f)))!!.second
        assertEquals("", theirs.iconPack)
    }
}
