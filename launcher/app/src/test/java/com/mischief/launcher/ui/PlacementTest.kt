package com.mischief.launcher.ui

import androidx.compose.ui.geometry.Offset
import com.mischief.launcher.data.ClockPlacement
import com.mischief.launcher.data.DrawerTag
import com.mischief.launcher.data.AppCategory
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.HomeLayout.ARC
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.MADE_FOR_COUNT
import com.mischief.launcher.data.WallpaperPalette
import com.mischief.launcher.data.isMadeFor
import com.mischief.launcher.data.rotateHue
import com.mischief.launcher.data.suggestedWallpapers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PlacementTest {
    @Test
    fun clockStaysPutWhenClear() {
        // Apps band 800..900 on a 1000-tall screen; a clock wanting 100 is fine.
        assertEquals(100, clockSpot(wanted = 100, height = 200, bandTop = 800, bandHeight = 100, gap = 10, total = 1000))
    }

    @Test
    fun clockStepsAroundTheApps() {
        // Wants the middle, but a centered row is there: goes just above it (nearer than below).
        val y = clockSpot(wanted = 400, height = 200, bandTop = 450, bandHeight = 100, gap = 10, total = 1000)
        assertEquals(240, y)
        assertTrue(y + 200 <= 450 - 10)
        // Wants the bottom where a bottom row sits: lands above the row.
        assertEquals(590, clockSpot(wanted = 780, height = 200, bandTop = 800, bandHeight = 200, gap = 10, total = 1000))
    }

    @Test
    fun insideTheArcEveryCornerFits() {
        val pivot = Offset(1000f, 2000f)
        val inner = 500f
        val s = innerScale(width = 600f, height = 300f, right = 1050f, bottom = 1900f, pivot = pivot, inner = inner)
        assertTrue(s in 0.2f..1f)
        val left = 1050f - 600f * s
        val top = 1900f - 300f * s
        listOf(left to top, left to 1900f, 1050f to top).forEach { (x, y) ->
            assertTrue(hypot(x - pivot.x, y - pivot.y) <= inner + 0.5f)
        }
        // Small enough already: no shrinking.
        assertEquals(1f, innerScale(100f, 50f, 1050f, 1900f, pivot, inner))
    }

    @Test
    fun placementOnlyAppliesWhereItMakesSense() {
        val arc = LauncherSettings(homeLayout = ARC, clockPlacement = ClockPlacement.TOP)
        assertEquals(ClockPlacement.AUTO, effectivePlacement(arc))
        assertEquals(ClockPlacement.IN_ARC, effectivePlacement(arc.copy(clockPlacement = ClockPlacement.IN_ARC)))
        val row = LauncherSettings(homeLayout = HomeLayout.ROW, clockPlacement = ClockPlacement.IN_ARC)
        assertEquals(ClockPlacement.AUTO, effectivePlacement(row))
        assertEquals(ClockPlacement.MIDDLE, effectivePlacement(row.copy(clockPlacement = ClockPlacement.MIDDLE)))
    }

    @Test
    fun everyLayoutHasFiveWallpapersOfItsOwn() {
        assertTrue(MADE_FOR_COUNT >= 5)
        HomeLayout.entries.forEach { layout ->
            val own = suggestedWallpapers(layout).take(MADE_FOR_COUNT)
            assertEquals(MADE_FOR_COUNT, own.toSet().size)
            own.forEach { assertTrue(isMadeFor(it, layout)) }
        }
        // No style is "made for" two layouts.
        val all = HomeLayout.entries.flatMap { suggestedWallpapers(it).take(MADE_FOR_COUNT) }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun twoTonePalettes() {
        assertEquals(0xFF00FF00.toInt(), rotateHue(0xFFFF0000.toInt(), 120f))
        val p = WallpaperPalette.from(0xFFFF71CE.toInt(), 0xFF01CDFE.toInt())
        assertEquals(0xFF01CDFE.toInt(), p.second)
        val derived = WallpaperPalette.from(0xFFFF3B3B.toInt())
        assertFalse(derived.second == derived.accent)
    }

    @Test
    fun newSettingsAndFiltersSurviveASave() {
        val state = com.mischief.launcher.data.LauncherState(
            settings = LauncherSettings(accent2 = 0xFF01CDFE.toInt(), clockPlacement = ClockPlacement.IN_ARC),
            tags = listOf(DrawerTag("t1", "Work", listOf("a", "b")), DrawerTag("t2", "Play", emptyList(), "GAMES")),
        )
        val back = com.mischief.launcher.data.LauncherPrefs.decode(
            org.json.JSONObject(com.mischief.launcher.data.LauncherPrefs.encode(state)),
        )
        assertEquals(state.settings.accent2, back.settings.accent2)
        assertEquals(ClockPlacement.IN_ARC, back.settings.clockPlacement)
        assertEquals(state.tags, back.tags)
    }

    @Test
    fun filtersTakeTheirAppsAndCategory() {
        val tag = DrawerTag("t", "Daily", listOf("a"), AppCategory.GAMES.name)
        assertTrue(tag.includes("a", AppCategory.OTHER))
        assertTrue(tag.includes("z", AppCategory.GAMES))
        assertFalse(tag.includes("z", AppCategory.MUSIC))
    }

    @Test
    fun alarmsSayWhenAndWho() {
        val tz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val now = 1_766_000_000_000L - 1_766_000_000_000L % 86_400_000L + 19 * 3_600_000L // 19:00
            val laterToday = now + 2 * 3_600_000L + 30 * 60_000L // 21:30
            val tomorrow = now + 16 * 3_600_000L + 50 * 60_000L // 11:50 next day
            assertEquals("\u23F0 9:30 PM", alarmLabel(laterToday, now, false, null, java.util.Locale.US))
            val label = alarmLabel(tomorrow, now, false, "Reminder", java.util.Locale.US)
            assertTrue(label, label.endsWith("11:50 AM \u00b7 Reminder"))
            assertFalse(label.startsWith("\u23F0 11"))
            assertTrue(alarmLabel(tomorrow, now, true, null, java.util.Locale.US).endsWith(" 11:50"))
        } finally {
            java.util.TimeZone.setDefault(tz)
        }
    }

    @Test
    fun alarmAndDrawerSettingsSurviveASave() {
        val st = LauncherSettings(
            alarmShowSource = false, alarmWithinHours = 3, alarmMutedApps = setOf("com.example.reminder"),
            drawerOwnTheme = true, drawerAccent = 0xFF1DE9B6.toInt(), drawerTint = 0xFF0A1030.toInt(), drawerDim = 0.9f,
            letterSize = 1.4f, iconPlate = com.mischief.launcher.data.IconPlate.WHITE,
        )
        val back = com.mischief.launcher.data.LauncherPrefs.decodeSettings(com.mischief.launcher.data.LauncherPrefs.encodeSettings(st))
        assertEquals(st, back)
    }

    @Test
    fun whiteAndBlackThemesExist() {
        val white = ThemePresets.first { it.name == "White" }.apply(LauncherSettings())
        assertEquals(com.mischief.launcher.data.IconPlate.WHITE, white.iconPlate)
        val black = ThemePresets.first { it.name == "Black" }.apply(LauncherSettings())
        assertEquals(com.mischief.launcher.data.IconPlate.BLACK, black.iconPlate)
        // Every other look puts plates back to glass.
        assertEquals(com.mischief.launcher.data.IconPlate.GLASS, ThemePresets.first { it.name == "Ember" }.apply(white).iconPlate)
    }

    @Test
    fun blackAndGrayAreOfferedAndControlsStayVisible() {
        val black = androidx.compose.ui.graphics.Color(0xFF000000)
        assertTrue(AccentSwatches.contains(black))
        assertTrue(AccentSwatches.contains(androidx.compose.ui.graphics.Color(0xFF8E8E93)))
        // Black stays black for drawing, but controls get a gray they can be seen in.
        assertTrue(legibleAccent(black) != black)
        val red = androidx.compose.ui.graphics.Color(0xFFFF3B3B)
        assertEquals(red, legibleAccent(red))
        assertFalse(LauncherSettings().showQuickRow)
    }
}
