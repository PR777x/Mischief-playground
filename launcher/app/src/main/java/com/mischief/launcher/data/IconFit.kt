package com.mischief.launcher.data

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Sizing for the home column and row, so icons never get cut off at the screen edge.
 * All lengths are in dp. The strip's spacing scales with the icon: a gap of [GAP] icons
 * between icons and a halo of [HALO] icons around them (twice: outside and inside the
 * scrolling part), plus the search button and its gap when it's shown.
 */
object IconFit {
    const val GAP = 0.42f
    const val HALO = 0.3f
    /** Smallest size "Fit to screen" will shrink to; past that the strip scrolls instead. */
    const val MIN_FIT = 30f
    /** The size slider's range, which suggestions stay inside. */
    const val SLIDER_MIN = 36f
    const val SLIDER_MAX = 64f

    /** How many icon-widths a strip of [count] icons takes, end to end. */
    fun units(count: Int, hasSearch: Boolean): Float =
        count + GAP * (count - 1).coerceAtLeast(0) + 4 * HALO + if (hasSearch) 1 + GAP else 0f

    /** Length of the whole strip at [icon] dp. */
    fun length(count: Int, hasSearch: Boolean, icon: Float): Float = units(count, hasSearch) * icon

    /** The size to draw at: [requested], or smaller (down to [MIN_FIT]) so all [count] icons fit in [available]. */
    fun fitSize(count: Int, hasSearch: Boolean, available: Float, requested: Float): Float {
        if (count <= 0 || available <= 0f) return requested
        val fits = available / units(count, hasSearch)
        return min(requested, max(MIN_FIT, fits))
    }

    /** How many whole icons fit in [available] at [icon] dp (at least 1), so a scrolling strip shows no half icons. */
    fun wholeIcons(hasSearch: Boolean, available: Float, icon: Float): Int {
        if (icon <= 0f) return 1
        val room = available / icon - 4 * HALO - (if (hasSearch) 1 + GAP else 0f) + GAP
        return max(1, floor(room / (1 + GAP)).toInt())
    }

    /** Length of the scrolling part when it shows exactly [visible] icons. */
    fun viewport(visible: Int, icon: Float): Float = icon * (visible + GAP * (visible - 1).coerceAtLeast(0) + 2 * HALO)

    /** The biggest icon (dp) at which [count] icons fit end to end in [available]. */
    fun largestFor(count: Int, hasSearch: Boolean, available: Float): Float = floor(available / units(count, hasSearch))

    /**
     * Marks for the size slider: for each number of icons, the largest size in the slider's
     * range at which that many fit with no scrolling. Fewest icons (biggest size) first.
     */
    fun marks(hasSearch: Boolean, available: Float): List<Pair<Int, Float>> {
        if (available <= 0f) return emptyList()
        return (1..40).mapNotNull { n ->
            val size = largestFor(n, hasSearch, available)
            if (size < SLIDER_MIN || size > SLIDER_MAX) null else n to size
        }.distinctBy { it.second }
    }

    /**
     * The size home draws at. By default the chosen size stays and extra icons scroll; with
     * [shrink], it gets smaller (down to [MIN_FIT]) so they all fit. Never wider than one icon fits.
     */
    fun drawSize(count: Int, hasSearch: Boolean, available: Float, requested: Float, shrink: Boolean): Float =
        if (shrink) fitSize(count, hasSearch, available, requested)
        else if (available <= 0f) requested
        else min(requested, max(MIN_FIT, largestFor(1, hasSearch, available)))

    /**
     * Sizes worth locking to: for the current [count] and a couple more (room to add apps),
     * the largest whole-dp size inside the slider range at which all of them fit. Smallest count first.
     */
    fun suggestions(count: Int, hasSearch: Boolean, available: Float, extra: Int = 2): List<Pair<Int, Float>> {
        if (available <= 0f) return emptyList()
        val first = max(count, 1)
        return (first..first + extra).mapNotNull { n ->
            val size = floor(available / units(n, hasSearch))
            if (size < SLIDER_MIN) null else n to min(size, SLIDER_MAX)
        }.distinctBy { it.second }
    }
}
