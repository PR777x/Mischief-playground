package com.mischief.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.RowPlanner
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mischief.launcher.data.LauncherSettings

private val ROW_HEIGHT = 60.dp

/** Moves the item at [from] to [to], keeping everything else in order. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * The home screen's apps and folders as a list you reorder by dragging. Drag the handle,
 * or long-press anywhere on a row and drag. The new order is saved when you let go.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArrangeHomeSheet(
    entries: List<HomeEntry>,
    settings: LauncherSettings,
    onReorder: (List<String>) -> Unit,
    onRemove: (HomeEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var items by remember(entries.map { it.key }) { mutableStateOf(entries) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }
    val haptics = LocalHapticFeedback.current
    val save by rememberUpdatedState(onReorder)
    // A row in several sections: say which one each spot in the list lands in.
    val screen = LocalConfiguration.current.screenWidthDp.toFloat()
    val sections = remember(settings, items.size, screen) {
        if (settings.homeLayout != HomeLayout.ROW) emptyList()
        else RowPlanner.plan(settings, items.size, screen).sections.takeIf { it.size > 1 }.orEmpty()
    }

    fun start(key: String) {
        dragged = key
        offset = 0f
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun drag(change: PointerInputChange, dy: Float) {
        change.consume()
        val key = dragged ?: return
        offset += dy
        val from = items.indexOfFirst { it.key == key }
        // Past half a row: swap with the neighbour and carry on from the new spot.
        if (offset > rowPx / 2 && from < items.lastIndex) {
            items = items.moved(from, from + 1)
            offset -= rowPx
        } else if (offset < -rowPx / 2 && from > 0) {
            items = items.moved(from, from - 1)
            offset += rowPx
        }
    }

    fun end() {
        if (dragged != null) save(items.map { it.key })
        dragged = null
        offset = 0f
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Text("Arrange home", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(horizontal = 24.dp))
        Text(
            if (items.isEmpty()) "Nothing on your home screen yet. Long-press any app in the drawer and pick \u201cAdd to home\u201d."
            else if (sections.isNotEmpty()) "Drag to reorder, or to move an app to another section."
            else "Drag to reorder. The first one sits nearest your thumb.",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
        )
        Column(Modifier.verticalScroll(rememberScrollState(), enabled = dragged == null).padding(bottom = 24.dp)) {
            items.forEachIndexed { index, entry ->
                key(entry.key) {
                    val isDragged = entry.key == dragged
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(ROW_HEIGHT)
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragged) offset else 0f
                                scaleX = if (isDragged) 1.02f else 1f
                                scaleY = if (isDragged) 1.02f else 1f
                            }
                            .background(if (isDragged) Color(0xFF2A2A2A) else Color.Transparent, RoundedCornerShape(14.dp))
                            .pointerInput(entry.key) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { start(entry.key) },
                                    onDrag = { change, amount -> drag(change, amount.y) },
                                    onDragEnd = ::end,
                                    onDragCancel = ::end,
                                )
                            }
                            .padding(start = 20.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${index + 1}", color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp, modifier = Modifier.width(22.dp))
                        when (entry) {
                            is HomeEntry.App -> AppIcon(entry.entry.app, settings, 34.dp, showDot = false)
                            is HomeEntry.FolderEntry -> FolderIcon(entry, settings, 34.dp, showDot = false)
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                when (entry) {
                                    is HomeEntry.App -> entry.entry.label
                                    is HomeEntry.FolderEntry -> entry.folder.name
                                },
                                color = Color.White,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            sections.firstOrNull { index in it.start until it.start + it.count }?.let {
                                Text(it.section.label, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        IconButton(onClick = { onRemove(entry) }) {
                            Icon(Icons.Default.Close, contentDescription = "Remove from home", tint = Color.White.copy(alpha = 0.5f))
                        }
                        Box(
                            Modifier
                                .size(48.dp)
                                .pointerInput(entry.key) {
                                    detectDragGestures(
                                        onDragStart = { start(entry.key) },
                                        onDrag = { change, amount -> drag(change, amount.y) },
                                        onDragEnd = ::end,
                                        onDragCancel = ::end,
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Menu, contentDescription = "Drag to move", tint = Color.White.copy(alpha = 0.7f))
                        }
                    }
                }
            }
        }
    }
}
