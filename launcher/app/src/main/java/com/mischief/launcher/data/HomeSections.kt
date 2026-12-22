package com.mischief.launcher.data

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Which spots of the 3 x 3 position picker the home row uses, how the apps are shared out
// between them, and where everything goes. Plain Kotlin, so unit tests cover it.

/** Neighboring picker cells on one line, from column [from] to [to] (0 left, 1 center, 2 right). */
data class RowSection(val v: VAnchor, val from: Int, val to: Int) {
    val cells: Int get() = to - from + 1
    /** Names this section in [LauncherSettings.sectionApps]. */
    val id: Int get() = cellIndex(HAnchor.entries[from], v)
    /** The side its icons gather on when it isn't as wide as they need. */
    val anchor: HAnchor
        get() = when {
            from == 0 && to < 2 -> HAnchor.LEFT
            to == 2 && from > 0 -> HAnchor.RIGHT
            else -> HAnchor.CENTER
        }
    val label: String
        get() {
            val line = when (v) { VAnchor.TOP -> "Top"; VAnchor.CENTER -> "Middle"; VAnchor.BOTTOM -> "Bottom" }
            val side = when (from to to) {
                0 to 2 -> "whole width"
                0 to 0 -> "left"
                1 to 1 -> "center"
                2 to 2 -> "right"
                0 to 1 -> "left and center"
                else -> "center and right"
            }
            return if (v == VAnchor.CENTER && from == 1 && to == 1) "Center" else "$line, $side"
        }
}

/** The picker's cells, numbered left to right, top to bottom. */
fun cellIndex(h: HAnchor, v: VAnchor): Int = v.ordinal * 3 + h.ordinal

/** The spots the home row uses: those picked, or just the one position. */
val LauncherSettings.rowCells: Set<Int>
    get() = appsCells.filterTo(mutableSetOf()) { it in 0..8 }.ifEmpty { setOf(cellIndex(appsH, appsV)) }

/** These settings with one spot switched on or off. The last one can't be switched off. */
fun LauncherSettings.toggleCell(h: HAnchor, v: VAnchor): LauncherSettings {
    val cell = cellIndex(h, v)
    val next = if (cell in rowCells) rowCells - cell else rowCells + cell
    if (next.isEmpty()) return this
    // The one position other layouts, wallpapers and older versions go by: the lowest line used.
    val line = next.maxOf { it / 3 }
    val columns = next.filter { it / 3 == line }.map { it % 3 }
    val side = columns.sum().compareTo(columns.size) // against the center column
    val sections = rowSections(next)
    return copy(
        appsH = if (side < 0) HAnchor.LEFT else if (side > 0) HAnchor.RIGHT else HAnchor.CENTER,
        appsV = VAnchor.entries[line],
        appsCells = if (next.size == 1) emptySet() else next,
        sectionApps = if (sections.size < 2) emptyMap() else sectionApps.filterKeys { k -> sections.any { it.id == k } },
    )
}

/** [cells] joined up where they touch. The lowest line comes first, nearest the thumb. */
fun rowSections(cells: Set<Int>): List<RowSection> = VAnchor.entries.reversed().flatMap { v ->
    val columns = (0..2).filter { v.ordinal * 3 + it in cells }
    when {
        columns.isEmpty() -> emptyList()
        columns == listOf(0, 2) -> listOf(RowSection(v, 0, 0), RowSection(v, 2, 2))
        else -> listOf(RowSection(v, columns.first(), columns.last()))
    }
}

/**
 * Shares [count] apps out between sections, in order: each takes what fits ([capacity]) or the
 * number asked for ([fixed]), keeping back what later ones asked for (or one app) so no section
 * is left empty while there are apps to go round. What's left over goes to the roomiest section,
 * which scrolls.
 */
fun shareApps(count: Int, capacity: List<Int>, fixed: List<Int?>): List<Int> {
    if (capacity.isEmpty()) return emptyList()
    if (capacity.size == 1) return listOf(count)
    var left = count
    val shares = capacity.indices.map { i ->
        val keepBack = (i + 1 until capacity.size).sumOf { fixed[it] ?: 1 }
        val take = min(fixed[i] ?: capacity[i], (left - keepBack).coerceAtLeast(1)).coerceIn(0, left)
        left -= take
        take
    }.toMutableList()
    if (left > 0) {
        val open = capacity.indices.filter { fixed[it] == null }.ifEmpty { capacity.indices.toList() }
        shares[open.maxBy { capacity[it] }] += left
    }
    return shares
}

/** One section, laid out: its apps are [start] until [start] + [count]. Lengths in dp. */
data class PlannedSection(
    val section: RowSection,
    val start: Int,
    val count: Int,
    /** The stretch of screen it may draw in. */
    val x: Float,
    val width: Float,
    val hasSearch: Boolean,
    /** Icons shown at once; fewer than [count] means it scrolls. */
    val visible: Int,
    /** Spaced out over the whole stretch, instead of gathered at its anchor. */
    val spread: Boolean,
) {
    val scrolls: Boolean get() = count > visible
}

data class RowPlan(val icon: Float, val sections: List<PlannedSection>)

object RowPlanner {
    /** Space kept free at the screen's edges, in dp, both sides together. */
    const val EDGES = 20f

    /** Whole icons that fit on [cells] thirds of a [width] dp screen. */
    fun capacity(cells: Int, width: Float, icon: Float, hasSearch: Boolean): Int {
        if (cells == 3) return IconFit.wholeIcons(hasSearch, width - EDGES, icon)
        val gap = icon * IconFit.GAP
        val fit = floor((width * cells / 3 - 16f + gap) / (icon + gap)).toInt()
        return max(1, fit - if (hasSearch) 1 else 0)
    }

    /** Everything about the home row for [count] apps on a screen [width] dp wide. */
    fun plan(settings: LauncherSettings, count: Int, width: Float): RowPlan {
        val sections = rowSections(settings.rowCells)
        val search = settings.showSearchButton
        fun alone(s: RowSection) = sections.count { it.v == s.v } == 1

        fun at(icon: Float): List<PlannedSection> {
            val capacity = sections.mapIndexed { i, s -> capacity(s.cells, width, icon, search && i == 0) }
            val shares = shareApps(count, capacity, sections.map { settings.sectionApps[it.id] })
            var start = 0
            return sections.mapIndexed { i, s ->
                val n = shares[i]
                val hasSearch = search && i == 0
                val fitsHere = n <= capacity[i]
                // With the line to itself, a section may grow past the spots picked for it.
                val wide = s.cells == 3 || (!fitsHere && alone(s))
                val visible = when {
                    wide -> IconFit.visibleApps(n, hasSearch, width - EDGES, icon)
                    else -> min(max(n, 1), capacity[i])
                }
                PlannedSection(
                    section = s,
                    start = start,
                    count = n,
                    x = if (wide) 0f else width * s.from / 3,
                    width = if (wide) width else width * s.cells / 3,
                    hasSearch = hasSearch,
                    visible = visible,
                    spread = s.cells > 1 && fitsHere,
                ).also { start += n }
            }
        }

        var icon = IconFit.drawSize(count, search, width - EDGES, settings.iconSize, settings.shrinkToFit && sections.size == 1)
        if (settings.shrinkToFit && sections.size > 1) {
            while (icon > IconFit.MIN_FIT && at(icon).any { it.scrolls }) icon = max(IconFit.MIN_FIT, icon - 1f)
        }
        return RowPlan(icon, at(icon))
    }
}

/** Where the clock block and each line of apps start, from the top. */
data class LinesPlaced(val clock: Int, val lines: Map<VAnchor, Int>)

/**
 * Fits a block [clock] tall (the clock and widgets) between lines of apps in [total]. It goes
 * where it [wanted] to, or the nearest clear spot. If no gap is big enough, it sits as high as
 * it can and the middle line moves down to make room.
 */
fun placeLines(total: Int, clock: Int, wanted: Int, heights: Map<VAnchor, Int>, gap: Int): LinesPlaced {
    val lines = heights.mapValues { (v, h) ->
        when (v) {
            VAnchor.TOP -> 0
            VAnchor.CENTER -> (total - h) / 2
            VAnchor.BOTTOM -> total - h
        }
    }
    fun clear(y: Int) = y >= 0 && y + clock <= total &&
        lines.all { (v, top) -> y + clock <= top - gap || y >= top + heights.getValue(v) + gap }
    val spots = listOf(wanted) + lines.flatMap { (v, top) -> listOf(top - gap - clock, top + heights.getValue(v) + gap) }
    spots.filter(::clear).minByOrNull { kotlin.math.abs(it - wanted) }?.let { return LinesPlaced(it, lines) }

    val y = heights[VAnchor.TOP]?.plus(gap) ?: 0
    val middle = heights[VAnchor.CENTER] ?: return LinesPlaced(y, lines)
    val lowest = (lines[VAnchor.BOTTOM] ?: total) - middle
    return LinesPlaced(y, lines + (VAnchor.CENTER to max(lines.getValue(VAnchor.CENTER), y + clock + gap).coerceAtMost(max(lowest, 0))))
}
