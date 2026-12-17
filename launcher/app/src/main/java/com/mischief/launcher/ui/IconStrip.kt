package com.mischief.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mischief.launcher.data.HAnchor
import com.mischief.launcher.data.IconFit
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.notifications.AppNotification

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
 * Home-screen favorites in a straight line: a [vertical] column or a horizontal row.
 * It takes only the room its icons need and scrolls when there are more than fit,
 * so the rest of the wallpaper stays clear. [search], when given, sits at the end
 * nearest the thumb: the bottom of a column, the anchored side of a row.
 */
@Composable
fun IconStrip(
    entries: List<HomeEntry>,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    vertical: Boolean,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
    onFolderClick: (HomeEntry.FolderEntry) -> Unit,
    onFolderLongClick: (HomeEntry.FolderEntry) -> Unit,
    modifier: Modifier = Modifier,
    search: (@Composable () -> Unit)? = null,
    iconSize: Dp = settings.iconSize.dp,
    /** Most icons to show at once; with more, the strip scrolls with its window sized to whole icons. */
    maxVisible: Int = Int.MAX_VALUE,
) {
    val gap = iconSize * IconFit.GAP
    // Room around the icons so glows and ripples aren't cut off by the scroll clip.
    val halo = iconSize * IconFit.HALO
    val scrolls = entries.size > maxVisible
    val window = (iconSize.value * (IconFit.viewport(maxVisible.coerceAtMost(entries.size.coerceAtLeast(1)), 1f))).dp
    val searchFirst = !vertical && settings.appsH == HAnchor.LEFT
    // The search button stays put; only the apps scroll when there are too many.
    val searchButton: @Composable () -> Unit = { if (search != null) Box(Modifier.size(iconSize)) { search() } }
    val apps: @Composable () -> Unit = {
        entries.forEach { entry ->
            key(entry.key) {
                HomeEntryButton(entry, settings, notifications, iconSize, onAppClick, onAppLongClick, onFolderClick, onFolderLongClick)
            }
        }
    }
    if (vertical) {
        Column(modifier.padding(halo), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                (if (scrolls) Modifier.height(window) else Modifier.weight(1f, fill = false))
                    .verticalScroll(remember(entries.size, iconSize) { ScrollState(0) }).padding(horizontal = halo, vertical = halo),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { apps() }
            if (search != null) {
                Spacer(Modifier.height(gap))
                searchButton()
            }
        }
    } else {
        Row(modifier.padding(halo), verticalAlignment = Alignment.CenterVertically) {
            if (search != null && searchFirst) {
                searchButton()
                Spacer(Modifier.width(gap))
            }
            Row(
                (if (scrolls) Modifier.width(window) else Modifier.weight(1f, fill = false))
                    .horizontalScroll(remember(entries.size, iconSize) { ScrollState(0) }).padding(horizontal = halo, vertical = halo),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) { apps() }
            if (search != null && !searchFirst) {
                Spacer(Modifier.width(gap))
                searchButton()
            }
        }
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
