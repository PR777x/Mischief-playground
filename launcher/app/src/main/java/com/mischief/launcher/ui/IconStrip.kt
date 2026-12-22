package com.mischief.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.mischief.launcher.data.HAnchor
import com.mischief.launcher.data.IconFit
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.PlannedSection
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.notifications.AppNotification
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the chosen position puts the column or row inside the home screen's app area. */
val LauncherSettings.appsAlignment: Alignment
    get() = BiasAlignment(
        horizontalBias = when (appsH) {
            HAnchor.LEFT -> -1f
            HAnchor.CENTER -> 0f
            HAnchor.RIGHT -> 1f
        },
        verticalBias = when (appsV) {
            VAnchor.TOP -> -1f
            VAnchor.CENTER -> 0f
            VAnchor.BOTTOM -> 1f
        },
    )

/**
 * How visible an icon is with its center [distance] from the edge it's scrolling under: all of
 * it while it's fully on screen, then gone by the time its middle reaches the edge. Same units.
 */
internal fun edgeFade(distance: Float, icon: Float): Float = if (icon <= 0f) 1f else (distance / (icon * 0.6f)).coerceIn(0f, 1f)

/** Fades and shrinks the icon at [index] as it scrolls under either end, so nothing is cut off. */
private fun Modifier.fadeAtEnds(index: Int, scroll: ScrollState, leadPx: Float, stepPx: Float, iconPx: Float, lengthPx: Float) =
    graphicsLayer {
        val center = leadPx + index * stepPx + iconPx / 2 - scroll.value
        val a = edgeFade(min(center, lengthPx - center), iconPx)
        alpha = a
        scaleX = 0.7f + 0.3f * a
        scaleY = 0.7f + 0.3f * a
        // Fades without cutting the glow off at the icon's own bounds.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }

/** Flings that come to rest on a whole icon, so the middle one is always dead center. */
@Composable
private fun rememberIconSnap(scroll: ScrollState, stepPx: Float): FlingBehavior {
    val provider = remember(scroll, stepPx) {
        object : SnapLayoutInfoProvider {
            private fun toStep(target: Float): Float {
                if (stepPx <= 0f) return 0f
                val rest = ((target / stepPx).roundToInt() * stepPx).coerceIn(0f, scroll.maxValue.toFloat())
                return rest - scroll.value
            }
            override fun calculateApproachOffset(velocity: Float, decayOffset: Float) = toStep(scroll.value + decayOffset)
            override fun calculateSnapOffset(velocity: Float) = toStep(scroll.value.toFloat())
        }
    }
    return rememberSnapFlingBehavior(provider)
}

/**
 * Home-screen favorites in a column. It takes only the room its icons need and scrolls when
 * there are more than fit, so the rest of the wallpaper stays clear. [search], when given,
 * sits at the bottom, nearest the thumb.
 */
@Composable
fun IconColumn(
    entries: List<HomeEntry>,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    iconSize: Dp,
    /** Most icons to show at once; with more, the column scrolls with its window sized to whole icons. */
    maxVisible: Int,
    modifier: Modifier = Modifier,
    search: (@Composable () -> Unit)? = null,
) {
    val gap = iconSize * IconFit.GAP
    // Room around the icons so glows and ripples aren't cut off by the scroll clip.
    val halo = iconSize * IconFit.HALO
    val scrolls = entries.size > maxVisible
    val window = IconFit.viewport(maxVisible.coerceAtMost(entries.size.coerceAtLeast(1)), iconSize.value).dp
    val scroll = remember(entries.size, iconSize) { ScrollState(0) }
    val density = LocalDensity.current
    val stepPx = with(density) { (iconSize + gap).toPx() }
    Column(modifier.padding(halo), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            (if (scrolls) Modifier.height(window) else Modifier.weight(1f, fill = false))
                .verticalScroll(scroll, flingBehavior = rememberIconSnap(scroll, stepPx))
                .padding(halo),
            verticalArrangement = Arrangement.spacedBy(gap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            entries.forEachIndexed { i, entry ->
                key(entry.key) {
                    HomeEntryButton(
                        entry, settings, notifications, iconSize, onAppClick, onAppLongClick, onFolderClick, onFolderLongClick,
                        if (!scrolls) Modifier
                        else with(density) { Modifier.fadeAtEnds(i, scroll, halo.toPx(), stepPx, iconSize.toPx(), window.toPx()) },
                    )
                }
            }
        }
        // The search button stays put; only the apps scroll when there are too many.
        if (search != null) {
            Spacer(Modifier.height(gap))
            Box(Modifier.size(iconSize)) { search() }
        }
    }
}

/**
 * One section of the home row, as wide as [plan] gives it. When its apps fit they gather at its
 * side, or spread out if it covers several spots. When they don't, it scrolls: icons slide all
 * the way to the section's edges and fade out there, resting with one in the middle.
 */
@Composable
fun IconRow(
    entries: List<HomeEntry>,
    plan: PlannedSection,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    search: (@Composable () -> Unit)? = null,
) {
    val gap = iconSize * IconFit.GAP
    val width = plan.width.dp
    val anchor = plan.section.anchor
    val searchFirst = anchor == HAnchor.LEFT
    val searchButton: @Composable () -> Unit = { if (search != null) Box(Modifier.size(iconSize)) { search() } }
    val lengthOf = { slots: Int -> iconSize * slots + gap * (slots - 1).coerceAtLeast(0) }

    if (!plan.scrolls) {
        val group = lengthOf(IconFit.slots(entries.size, search != null))
        // The same margin a single position always had, or less in a section it only just fits.
        val margin = min(10f + 2 * IconFit.HALO * iconSize.value, ((width - group) / 2).value.coerceAtLeast(0f)).dp
        val side = when (anchor) {
            HAnchor.LEFT -> Alignment.Start
            HAnchor.CENTER -> Alignment.CenterHorizontally
            HAnchor.RIGHT -> Alignment.End
        }
        Row(
            modifier.width(width).padding(horizontal = if (plan.spread) 0.dp else margin),
            horizontalArrangement = if (plan.spread) Arrangement.SpaceEvenly else Arrangement.spacedBy(gap, side),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (searchFirst) searchButton()
            entries.forEach { entry ->
                key(entry.key) {
                    HomeEntryButton(entry, settings, notifications, iconSize, onAppClick, onAppLongClick, onFolderClick, onFolderLongClick)
                }
            }
            if (!searchFirst) searchButton()
        }
        return
    }

    val hasSearch = search != null
    // At rest the visible icons (and search) sit centered, with the next ones fading at the edges.
    val margin = ((width - lengthOf(IconFit.slots(plan.visible, hasSearch))) / 2).coerceAtLeast(0.dp)
    val length = if (hasSearch) width - margin - iconSize else width
    val lead = if (hasSearch && searchFirst) gap else margin
    val tail = if (hasSearch && !searchFirst) gap else margin
    val scroll = remember(entries.size, iconSize, plan.width) { ScrollState(0) }
    val density = LocalDensity.current
    val stepPx = with(density) { (iconSize + gap).toPx() }
    Row(modifier.width(width), verticalAlignment = Alignment.CenterVertically) {
        if (hasSearch && searchFirst) {
            Spacer(Modifier.width(margin))
            searchButton()
        }
        Row(
            Modifier.width(length)
                .horizontalScroll(scroll, flingBehavior = rememberIconSnap(scroll, stepPx))
                .padding(start = lead, end = tail),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            entries.forEachIndexed { i, entry ->
                key(entry.key) {
                    HomeEntryButton(
                        entry, settings, notifications, iconSize, onAppClick, onAppLongClick, onFolderClick, onFolderLongClick,
                        with(density) { Modifier.fadeAtEnds(i, scroll, lead.toPx(), stepPx, iconSize.toPx(), length.toPx()) },
                    )
                }
            }
        }
        if (hasSearch && !searchFirst) searchButton()
    }
}

/** One home-screen app or folder icon: tap to open, long-press for its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeEntryButton(
    entry: HomeEntry,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    iconSize: Dp,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(iconSize)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = iconSize * 0.7f),
                onClick = {
                    when (entry) {
                        is HomeEntry.App -> onAppClick(entry.entry)
                        is HomeEntry.FolderEntry -> onFolderClick(entry)
                    }
                },
                onLongClick = {
                    when (entry) {
                        is HomeEntry.App -> onAppLongClick(entry.entry)
                        is HomeEntry.FolderEntry -> onFolderLongClick(entry)
                    }
                },
            ),
    ) {
        when (entry) {
            is HomeEntry.App -> AppIcon(
                entry.entry.app,
                settings,
                iconSize,
                showDot = settings.showNotificationDots &&
                    notifications[entry.entry.notificationKey].orEmpty().isNotEmpty(),
            )
            is HomeEntry.FolderEntry -> FolderIcon(
                entry,
                settings,
                iconSize,
                showDot = settings.showNotificationDots && entry.hasNotification(notifications),
            )
        }
    }
}
