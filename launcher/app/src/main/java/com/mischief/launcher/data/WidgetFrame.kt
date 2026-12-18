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


/**
 * Where one home-screen widget sits, in dp. 0 width fills the screen; 0 height uses the
 * widget's own. Kept per widget, next to its id, since ids belong to this phone.
 */
data class WidgetPlacement(
    val width: Float = 0f,
    val height: Float = 0f,
    val align: ClockAlign = ClockAlign.CENTER,
    val x: Float = 0f,
    val y: Float = 0f,
) {
    val isDefault: Boolean get() = this == WidgetPlacement()

    /** Saves a frame from "Move & resize": full width is stored as 0 so it follows the screen. */
    fun withFrame(f: WidgetFrame, fullWidth: Float) =
        copy(width = if (f.width >= fullWidth - 0.5f) 0f else f.width, height = f.height, x = f.x, y = f.y)

    fun encode(): String = "$width;$height;${align.name};$x;$y"

    companion object {
        fun decode(text: String?): WidgetPlacement {
            val p = text?.split(';') ?: return WidgetPlacement()
            if (p.size != 5) return WidgetPlacement()
            fun f(i: Int, range: ClosedFloatingPointRange<Float>) = (p[i].toFloatOrNull() ?: 0f).coerceIn(range)
            return WidgetPlacement(
                width = f(0, 0f..2000f),
                height = f(1, 0f..MAX_WIDGET_HEIGHT),
                align = ClockAlign.entries.firstOrNull { it.name == p[2] } ?: ClockAlign.CENTER,
                x = f(3, -2000f..2000f),
                y = f(4, -2000f..2000f),
            )
        }
    }
}

/** The one widget's frame from before widgets were kept apart: moved onto that widget once. */
fun LauncherSettings.legacyWidgetPlacement() =
    WidgetPlacement(widgetWidth, widgetHeight, widgetAlign, widgetOffsetX, widgetOffsetY)
