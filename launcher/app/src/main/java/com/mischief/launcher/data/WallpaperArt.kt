package com.mischief.launcher.data

/**
 * The wallpapers the launcher can draw to match its look. Each one keeps the busy, bright
 * part away from the apps so icons stay easy to see, and some echo a layout's shape.
 */
enum class WallpaperStyle(val label: String) {
    HALO("Halo"),
    ORBIT("Orbit"),
    ECLIPSE("Eclipse"),
    HORIZON("Horizon"),
    DUNES("Dunes"),
    PILLAR("Pillar"),
    GRID("Grid"),
    SUNBURST("Sunburst"),
    VINYL("Vinyl"),
    NEBULA("Nebula"),
    SKYLINE("Skyline"),
    AURORA("Aurora"),
    TIDE("Tide"),
    RAIN("Rain"),
    CURTAIN("Curtain"),
    PRISM("Prism"),
}

/** How many styles each layout has made just for it. */
const val MADE_FOR_COUNT = 5

/** All styles, the ones made for [layout] first. */
fun suggestedWallpapers(layout: HomeLayout): List<WallpaperStyle> {
    val best = when (layout) {
        HomeLayout.ARC -> listOf(WallpaperStyle.ORBIT, WallpaperStyle.SUNBURST, WallpaperStyle.VINYL, WallpaperStyle.ECLIPSE, WallpaperStyle.NEBULA)
        HomeLayout.ROW -> listOf(WallpaperStyle.HORIZON, WallpaperStyle.SKYLINE, WallpaperStyle.AURORA, WallpaperStyle.TIDE, WallpaperStyle.DUNES)
        HomeLayout.COLUMN -> listOf(WallpaperStyle.PILLAR, WallpaperStyle.PRISM, WallpaperStyle.CURTAIN, WallpaperStyle.RAIN, WallpaperStyle.GRID)
    }
    return best + (WallpaperStyle.entries - best.toSet())
}

/** Whether [style] is one of those made for [layout]. */
fun isMadeFor(style: WallpaperStyle, layout: HomeLayout): Boolean = style in suggestedWallpapers(layout).take(MADE_FOR_COUNT)

/**
 * Colors for a wallpaper, all from one accent (ARGB). The base is nearly black with a hint
 * of the accent, so white text and icons read well on it.
 */
data class WallpaperPalette(
    val base: Int,
    val deep: Int,
    val accent: Int,
    val light: Int,
    /** The theme's second color: shadows and far glows lean this way. */
    val second: Int = deep,
) {
    companion object {
        /** [accent2] of 0 picks a neighbor of [accent] on the color wheel. */
        fun from(accent: Int, accent2: Int = 0): WallpaperPalette {
            val a = accent or 0xFF000000.toInt()
            val second = if (accent2 == 0) rotateHue(a, 38f) else accent2 or 0xFF000000.toInt()
            return WallpaperPalette(
                base = mixArgb(0xFF050505.toInt(), second, 0.08f),
                deep = mixArgb(0xFF000000.toInt(), mixArgb(a, second, 0.55f), 0.34f),
                accent = a,
                light = mixArgb(a, 0xFFFFFFFF.toInt(), 0.4f),
                second = second,
            )
        }
    }
}

/** [argb] turned [degrees] around the color wheel, same saturation and brightness. */
fun rotateHue(argb: Int, degrees: Float): Int {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    if (d < 1e-4f) return argb or 0xFF000000.toInt()
    var h = when (max) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }
    h = ((h + degrees) % 360f + 360f) % 360f
    val s = d / max
    val c = max * s
    val x = c * (1 - kotlin.math.abs((h / 60f) % 2f - 1))
    val m = max - c
    val (rr, gg, bb) = when {
        h < 60 -> Triple(c, x, 0f)
        h < 120 -> Triple(x, c, 0f)
        h < 180 -> Triple(0f, c, x)
        h < 240 -> Triple(0f, x, c)
        h < 300 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    fun ch(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (ch(rr) shl 16) or (ch(gg) shl 8) or ch(bb)
}

/** [a] blended toward [b] by [t] (0..1), fully opaque. */
fun mixArgb(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    fun ch(shift: Int): Int {
        val x = (a shr shift) and 0xFF
        val y = (b shr shift) and 0xFF
        return (x + (y - x) * k + 0.5f).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

/** [argb] with its alpha set to [alpha] (0..1). */
fun withAlpha(argb: Int, alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 24) or (argb and 0x00FFFFFF)
