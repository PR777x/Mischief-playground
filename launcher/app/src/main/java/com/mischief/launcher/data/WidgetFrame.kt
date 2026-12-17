package com.mischief.launcher.data

const val MIN_WIDGET_HEIGHT = 64f
const val MAX_WIDGET_HEIGHT = 400f

/** The widget's size and nudge, in dp: what "Move & resize" changes. */
data class WidgetFrame(val width: Float, val height: Float, val x: Float, val y: Float)

const val MIN_WIDGET_WIDTH = 120f

/** Where a widget [width] wide starts, from the left, before its nudge. */
fun widgetBaseLeft(align: ClockAlign, full: Float, width: Float): Float = when (align) {
    ClockAlign.START -> 0f
    ClockAlign.CENTER -> (full - width) / 2f
    ClockAlign.END -> full - width
}

/**
 * Keeps a frame usable: no narrower or shorter than a widget can be drawn, no wider than the
 * screen, and never pushed off its left or right edge.
 */
fun clampWidgetFrame(f: WidgetFrame, align: ClockAlign, full: Float): WidgetFrame {
    val w = f.width.coerceIn(minOf(MIN_WIDGET_WIDTH, full), full)
    val h = f.height.coerceIn(MIN_WIDGET_HEIGHT, MAX_WIDGET_HEIGHT)
    val base = widgetBaseLeft(align, full, w)
    return WidgetFrame(w, h, f.x.coerceIn(-base, full - w - base), f.y.coerceIn(-MAX_WIDGET_SHIFT, MAX_WIDGET_SHIFT))
}

/** How far up or down the widget can be moved from its place, in dp. */
const val MAX_WIDGET_SHIFT = 600f


/** Back to the widget's own height, full width, centered, unmoved. */
fun LauncherSettings.resetWidgetFrame(): LauncherSettings =
    copy(widgetHeight = 0f, widgetWidth = 0f, widgetAlign = ClockAlign.CENTER, widgetOffsetX = 0f, widgetOffsetY = 0f)

/** Saves a frame from "Move & resize": full width is stored as 0 so it follows the screen. */
fun LauncherSettings.withWidgetFrame(f: WidgetFrame, fullWidth: Float): LauncherSettings =
    copy(
        widgetWidth = if (f.width >= fullWidth - 0.5f) 0f else f.width,
        widgetHeight = f.height,
        widgetOffsetX = f.x,
        widgetOffsetY = f.y,
    )

