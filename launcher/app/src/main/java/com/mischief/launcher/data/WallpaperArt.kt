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
}

/** All styles, the ones made for [layout] first. */
fun suggestedWallpapers(layout: HomeLayout): List<WallpaperStyle> {
    val best = when (layout) {
        HomeLayout.ARC -> listOf(WallpaperStyle.ORBIT, WallpaperStyle.ECLIPSE)
        HomeLayout.ROW -> listOf(WallpaperStyle.HORIZON, WallpaperStyle.DUNES)
        HomeLayout.COLUMN -> listOf(WallpaperStyle.PILLAR, WallpaperStyle.GRID)
    }
    return best + (WallpaperStyle.entries - best.toSet())
}

/** Whether [style] is one of the two made for [layout]. */
fun isMadeFor(style: WallpaperStyle, layout: HomeLayout): Boolean = style in suggestedWallpapers(layout).take(2)

/**
 * Colors for a wallpaper, all from one accent (ARGB). The base is nearly black with a hint
 * of the accent, so white text and icons read well on it.
 */
data class WallpaperPalette(val base: Int, val deep: Int, val accent: Int, val light: Int) {
    companion object {
        fun from(accent: Int): WallpaperPalette = WallpaperPalette(
            base = mixArgb(0xFF050505.toInt(), accent, 0.07f),
            deep = mixArgb(0xFF000000.toInt(), accent, 0.32f),
            accent = accent or 0xFF000000.toInt(),
            light = mixArgb(accent, 0xFFFFFFFF.toInt(), 0.4f),
        )
    }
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
