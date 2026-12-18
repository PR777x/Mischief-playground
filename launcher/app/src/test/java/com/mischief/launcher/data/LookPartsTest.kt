package com.mischief.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookPartsTest {
    private val mine = LauncherSettings(
        homeLayout = HomeLayout.COLUMN, iconSize = 40f, clockSize = 80f, accent = 0xFF00FF00.toInt(),
        weatherPlace = "Somewhere private", focusUntil = 99L,
    )
    private val look = LauncherSettings(
        homeLayout = HomeLayout.ROW, iconSize = 60f, clockSize = 150f, clockFont = ClockFont.ANTON,
        accent = 0xFFFF0000.toInt(), iconGlow = true,
    )

    @Test fun onlyChosenPartsChange() {
        val colorsOnly = mine.withParts(setOf(LookPart.COLORS), look)
        assertEquals(look.accent, colorsOnly.accent)
        assertEquals(HomeLayout.COLUMN, colorsOnly.homeLayout)
        assertEquals(40f, colorsOnly.iconSize, 0f)
        val sizes = mine.withParts(setOf(LookPart.ICONS, LookPart.CLOCK), look)
        assertEquals(60f, sizes.iconSize, 0f)
        assertEquals(150f, sizes.clockSize, 0f)
        assertEquals(ClockFont.ANTON, sizes.clockFont)
        assertEquals(mine.accent, sizes.accent)
    }

    @Test fun personalSettingsNeverMove() {
        val all = mine.withParts(SettingParts, look)
        assertEquals("Somewhere private", all.weatherPlace)
        assertEquals(99L, all.focusUntil)
    }

    @Test fun changedPartsListsWhatDiffers() {
        assertEquals(SettingParts, mine.changedParts(look))
        assertTrue(mine.changedParts(mine).isEmpty())
        val sameLayout = look.copy(homeLayout = mine.homeLayout)
        assertFalse(LookPart.LAYOUT in mine.changedParts(sameLayout))
    }

    @Test fun themeCodeRoundTripsAndLeavesPrivateThingsOut() {
        val code = ThemeCode.encode("Sunny", mine.withParts(SettingParts, look).copy(weatherPlace = "Home address"))
        assertTrue(code.startsWith(ThemeCode.PREFIX))
        val decoded = ThemeCode.decode("Try this: $code !")
        assertNotNull(decoded)
        val (name, back) = decoded!!
        assertEquals("Sunny", name)
        assertEquals(look.accent, back.accent)
        assertEquals(HomeLayout.ROW, back.homeLayout)
        assertEquals(60f, back.iconSize, 0f)
        assertEquals("", back.weatherPlace)
        assertFalse(String(java.util.Base64.getUrlDecoder().decode(code.removePrefix(ThemeCode.PREFIX))).contains("Home address"))
    }

    @Test fun badCodesAreRefused() {
        assertNull(ThemeCode.decode("hello"))
        assertNull(ThemeCode.decode(ThemeCode.PREFIX + "!!!"))
    }

    @Test fun oldGestureSwitchesCarryOver() {
        val old = LauncherPrefs.decodeSettings(JSONObject("""{"swipeDownForNotifications":false,"doubleTapToLock":true}"""))
        assertEquals(GestureAction.NONE, old.gestureSwipeDown)
        assertEquals(GestureAction.LOCK, old.gestureDoubleTap)
        val fresh = LauncherPrefs.decodeSettings(JSONObject("{}"))
        assertEquals(GestureAction.NOTIFICATIONS, fresh.gestureSwipeDown)
        assertEquals(GestureAction.NONE, fresh.gestureDoubleTap)
    }

    @Test fun newSettingsSurviveSaving() {
        val s = LauncherSettings(
            presetParts = setOf(LookPart.COLORS, LookPart.WALLPAPER), iconPack = "com.pack", showNowPlaying = false,
            hiddenLock = true, searchContacts = true, searchCalculator = false,
            gestureSwipeDown = GestureAction.APP, gestureSwipeDownApp = "a/b#0",
        )
        val back = LauncherPrefs.decodeSettings(JSONObject(LauncherPrefs.encodeSettings(s).toString()))
        assertEquals(s.presetParts, back.presetParts)
        assertEquals(s.iconPack, back.iconPack)
        assertEquals(s.showNowPlaying, back.showNowPlaying)
        assertEquals(s.hiddenLock, back.hiddenLock)
        assertEquals(s.searchContacts, back.searchContacts)
        assertEquals(s.searchCalculator, back.searchCalculator)
        assertEquals(s.gestureSwipeDown, back.gestureSwipeDown)
        assertEquals(s.gestureSwipeDownApp, back.gestureSwipeDownApp)
    }

    @Test fun existingUsersSkipTheWelcome() {
        assertTrue(LauncherPrefs.decode(JSONObject("""{"seeded":true}""")).onboarded)
        assertFalse(LauncherPrefs.decode(JSONObject("{}")).onboarded)
    }

    @Test
    fun homeRotatesUnlessTurnedOff() {
        // One release saved "turnWithPhone": false for everyone by mistake: that's ignored.
        assertEquals(true, LauncherPrefs.decodeSettings(org.json.JSONObject("""{"turnWithPhone": false}""")).turnWithPhone)
        val off = LauncherSettings(turnWithPhone = false)
        assertEquals(false, LauncherPrefs.decodeSettings(org.json.JSONObject(LauncherPrefs.encodeSettings(off).toString())).turnWithPhone)
    }
}
