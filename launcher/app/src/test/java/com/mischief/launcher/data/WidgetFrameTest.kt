package com.mischief.launcher.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetFrameTest {
    private val full = 379f

    @Test fun staysOnScreenSideways() {
        val f = clampWidgetFrame(WidgetFrame(200f, 150f, 500f, 0f), ClockAlign.CENTER, full)
        // Centered, 200 wide: it can move right until its right edge meets the screen's.
        assertEquals(full - 200f - (full - 200f) / 2f, f.x, 0.01f)
        val left = clampWidgetFrame(WidgetFrame(200f, 150f, -500f, 0f), ClockAlign.START, full)
        assertEquals(0f, left.x, 0.01f)
    }

    @Test fun sizeHasLimits() {
        val tiny = clampWidgetFrame(WidgetFrame(10f, 10f, 0f, 0f), ClockAlign.CENTER, full)
        assertEquals(MIN_WIDGET_WIDTH, tiny.width, 0.01f)
        assertEquals(MIN_WIDGET_HEIGHT, tiny.height, 0.01f)
        val huge = clampWidgetFrame(WidgetFrame(5000f, 5000f, 0f, 9000f), ClockAlign.CENTER, full)
        assertEquals(full, huge.width, 0.01f)
        assertEquals(MAX_WIDGET_HEIGHT, huge.height, 0.01f)
        assertEquals(MAX_WIDGET_SHIFT, huge.y, 0.01f)
    }

    @Test fun fullWidthIsSavedAsFollowTheScreen() {
        val s = LauncherSettings().withWidgetFrame(WidgetFrame(full, 180f, 0f, -40f), full)
        assertEquals(0f, s.widgetWidth, 0f)
        assertEquals(180f, s.widgetHeight, 0f)
        assertEquals(-40f, s.widgetOffsetY, 0f)
        val narrow = LauncherSettings().withWidgetFrame(WidgetFrame(240f, 180f, 12f, 0f), full)
        assertEquals(240f, narrow.widgetWidth, 0f)
        assertEquals(LauncherSettings().widgetAlign, narrow.resetWidgetFrame().widgetAlign)
        assertEquals(0f, narrow.resetWidgetFrame().widgetWidth, 0f)
    }

    @Test fun framesSurviveSaving() {
        val s = LauncherSettings(widgetWidth = 260f, widgetHeight = 140f, widgetAlign = ClockAlign.END, widgetOffsetX = -20f, widgetOffsetY = 64f)
        val back = LauncherPrefs.decodeSettings(JSONObject(LauncherPrefs.encodeSettings(s).toString()))
        assertEquals(s.widgetWidth, back.widgetWidth, 0f)
        assertEquals(s.widgetAlign, back.widgetAlign)
        assertEquals(s.widgetOffsetX, back.widgetOffsetX, 0f)
        assertEquals(s.widgetOffsetY, back.widgetOffsetY, 0f)
        // Older saves have none of these: the widget stays as it was.
        val old = LauncherPrefs.decodeSettings(JSONObject("{}"))
        assertEquals(0f, old.widgetWidth, 0f)
        assertEquals(ClockAlign.CENTER, old.widgetAlign)
    }
}
