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
        val p = WidgetPlacement().withFrame(WidgetFrame(full, 180f, 0f, -40f), full)
        assertEquals(0f, p.width, 0f)
        assertEquals(180f, p.height, 0f)
        assertEquals(-40f, p.y, 0f)
        val narrow = WidgetPlacement().withFrame(WidgetFrame(240f, 180f, 12f, 0f), full)
        assertEquals(240f, narrow.width, 0f)
        assertEquals(false, narrow.isDefault)
    }

    @Test fun placementsSurviveSaving() {
        val p = WidgetPlacement(width = 260f, height = 140f, align = ClockAlign.END, x = -20f, y = 64f)
        assertEquals(p, WidgetPlacement.decode(p.encode()))
        // Nothing saved, or something garbled: the widget's own size, centered.
        assertEquals(WidgetPlacement(), WidgetPlacement.decode(null))
        assertEquals(WidgetPlacement(), WidgetPlacement.decode("1;2;3"))
        assertEquals(ClockAlign.CENTER, WidgetPlacement.decode("100;100;SIDEWAYS;0;0").align)
    }

    @Test fun theOldSingleWidgetFrameCarriesOver() {
        val s = LauncherSettings(widgetWidth = 260f, widgetHeight = 140f, widgetAlign = ClockAlign.END, widgetOffsetX = -20f, widgetOffsetY = 64f)
        val back = LauncherPrefs.decodeSettings(JSONObject(LauncherPrefs.encodeSettings(s).toString()))
        assertEquals(WidgetPlacement(260f, 140f, ClockAlign.END, -20f, 64f), back.legacyWidgetPlacement())
        assertEquals(true, LauncherPrefs.decodeSettings(JSONObject("{}")).legacyWidgetPlacement().isDefault)
    }
}
