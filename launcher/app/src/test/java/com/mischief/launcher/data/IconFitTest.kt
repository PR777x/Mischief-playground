package com.mischief.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IconFitTest {
    // A 412 dp wide phone, less the 10 dp margins on each side.
    private val rowWidth = 392f

    @Test
    fun sixAppsAndSearchAt48DoNotFitSoTheyShrink() {
        assertTrue(IconFit.length(6, hasSearch = true, icon = 48f) > rowWidth)
        val size = IconFit.fitSize(6, hasSearch = true, available = rowWidth, requested = 48f)
        assertTrue(size < 48f)
        assertTrue(IconFit.length(6, true, size) <= rowWidth + 0.01f)
    }

    @Test
    fun aSizeThatAlreadyFitsIsLeftAlone() {
        assertEquals(40f, IconFit.fitSize(4, hasSearch = true, available = rowWidth, requested = 40f), 0.001f)
    }

    @Test
    fun neverShrinksBelowTheFloor() {
        assertEquals(IconFit.MIN_FIT, IconFit.fitSize(20, hasSearch = true, available = rowWidth, requested = 48f), 0.001f)
    }

    @Test
    fun scrollingWindowHoldsOnlyWholeIcons() {
        val icon = 48f
        val n = IconFit.wholeIcons(hasSearch = true, available = rowWidth, icon = icon)
        assertTrue(IconFit.length(n, true, icon) <= rowWidth)
        assertTrue(IconFit.length(n + 1, true, icon) > rowWidth)
    }

    @Test
    fun suggestionsFitTheirCountAndStayInTheSliderRange() {
        val options = IconFit.suggestions(5, hasSearch = true, available = rowWidth)
        assertTrue(options.isNotEmpty())
        assertEquals(5, options.first().first)
        options.forEach { (count, size) ->
            assertTrue(size in IconFit.SLIDER_MIN..IconFit.SLIDER_MAX)
            assertTrue(IconFit.length(count, true, size) <= rowWidth)
        }
    }

    @Test
    fun noSuggestionsWhenNothingFitsTheSlider() {
        assertTrue(IconFit.suggestions(30, hasSearch = true, available = rowWidth).isEmpty())
    }

    @Test
    fun wallpapersForEachLayoutComeFirst() {
        assertEquals(WallpaperStyle.ORBIT, suggestedWallpapers(HomeLayout.ARC).first())
        assertEquals(WallpaperStyle.HORIZON, suggestedWallpapers(HomeLayout.ROW).first())
        assertEquals(WallpaperStyle.PILLAR, suggestedWallpapers(HomeLayout.COLUMN).first())
        HomeLayout.entries.forEach { layout ->
            assertEquals(WallpaperStyle.entries.toSet(), suggestedWallpapers(layout).toSet())
            assertEquals(WallpaperStyle.entries.size, suggestedWallpapers(layout).size)
        }
        assertTrue(isMadeFor(WallpaperStyle.ECLIPSE, HomeLayout.ARC))
        assertFalse(isMadeFor(WallpaperStyle.PILLAR, HomeLayout.ROW))
    }

    @Test
    fun paletteStaysDarkAndOpaque() {
        val p = WallpaperPalette.from(0xFFFF3B3B.toInt())
        listOf(p.base, p.deep, p.accent, p.light).forEach { assertEquals(0xFF, (it ushr 24) and 0xFF) }
        val baseRed = (p.base shr 16) and 0xFF
        assertTrue("base should be near black, was $baseRed", baseRed < 40)
        assertEquals(0xFF808080.toInt(), mixArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0x80123456.toInt(), withAlpha(0xFF123456.toInt(), 0.5f))
    }

    @Test
    fun keepsYourSizeAndScrollsUnlessAskedToShrink() {
        // Ten icons in a 391 dp row: they don't all fit at 56 dp.
        val keep = IconFit.drawSize(10, true, 391f, 56f, shrink = false)
        assertEquals(56f, keep, 0.01f)
        assertTrue(IconFit.wholeIcons(true, 391f, keep) < 10)
        val shrunk = IconFit.drawSize(10, true, 391f, 56f, shrink = true)
        assertTrue(shrunk < 56f)
        // Never wider than a single icon could fit.
        assertTrue(IconFit.drawSize(1, true, 60f, 64f, shrink = false) <= 60f)
    }

    @Test
    fun marksSayHowManyFitAtEachSize() {
        val marks = IconFit.marks(true, 391f)
        assertTrue(marks.isNotEmpty())
        marks.forEach { (slots, size) ->
            // Odd slot counts only, with the search button counted as one.
            assertEquals(1, slots % 2)
            val n = slots - 1
            assertTrue(size in IconFit.SLIDER_MIN..IconFit.SLIDER_MAX)
            // At the mark, n fit end to end; one size up they wouldn't.
            assertTrue(IconFit.length(n, true, size) <= 391f)
            assertTrue(IconFit.length(n, true, size + 1) > 391f)
            assertTrue(IconFit.wholeIcons(true, 391f, size) >= n)
        }
        // More icons, smaller size.
        assertEquals(marks.sortedBy { it.first }, marks.sortedByDescending { it.second })
    }

    @Test
    fun scrollingShowsAnOddNumberOfSlots() {
        for (search in listOf(true, false)) {
            for (icon in 36..64) {
                val fit = IconFit.wholeIcons(search, 391f, icon.toFloat())
                val shown = IconFit.visibleApps(30, search, 391f, icon.toFloat())
                assertTrue(shown <= fit)
                if (fit > 1) assertEquals(1, IconFit.slots(shown, search) % 2)
            }
        }
        // When everything fits, everything shows, odd or not.
        assertEquals(3, IconFit.visibleApps(3, true, 391f, 48f))
    }

    @Test
    fun tighterSpacingFitsMore() {
        // A 391 dp row with search holds five 48 dp apps now (it used to be four).
        assertEquals(5, IconFit.wholeIcons(true, 391f, 48f))
        // ...but scrolling shows four, so search + four = five slots with one in the middle.
        assertEquals(4, IconFit.visibleApps(10, true, 391f, 48f))
    }
}
