package com.mischief.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.AppCategory
import com.mischief.launcher.data.DrawerTag
import com.mischief.launcher.data.LauncherSettings

/** Apps a drawer filter takes in, A-Z as given. */
fun List<AppEntry>.inTag(tag: DrawerTag): List<AppEntry> = filter { tag.includes(it.key, it.category) }

/**
 * The drawer's pinned filters: "All", then the user's own, then "+". Tap one to show only its
 * apps; long-press to edit it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TagChipRow(
    tags: List<DrawerTag>,
    selected: String?,
    onSelect: (String?) -> Unit,
    onEdit: (DrawerTag) -> Unit,
    onNew: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") { TagChip("All", selected == null, onClick = { onSelect(null) }) }
        items(tags, key = { it.id }) { tag ->
            TagChip(
                tag.name,
                tag.id == selected,
                onClick = { onSelect(if (tag.id == selected) null else tag.id) },
                onLongClick = { onEdit(tag) },
            )
        }
        item(key = "new") {
            Row(
                Modifier
                    .height(34.dp)
                    .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
                    .clickable(onClick = onNew)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                if (tags.isEmpty()) {
                    Spacer(Modifier.width(4.dp))
                    Text("New filter", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TagChip(label: String, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Text(
        label,
        color = if (selected) Color.Black else Color.White.copy(alpha = 0.9f),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .height(34.dp)
            .background(if (selected) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.12f), RoundedCornerShape(50))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/**
 * Make or change a drawer filter: a name, an optional automatic category to start from,
 * and any apps ticked by hand.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagEditorSheet(
    tag: DrawerTag?,
    entries: List<AppEntry>,
    settings: LauncherSettings,
    onSave: (name: String, apps: List<String>, category: String?) -> Unit,
    onDelete: (() -> Unit)?,
    onMove: ((Int) -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(tag?.name ?: "") }
    var category by remember { mutableStateOf(tag?.category) }
    var picked by remember { mutableStateOf(tag?.apps?.toSet() ?: emptySet()) }
    var filter by remember { mutableStateOf("") }
    val accent = MaterialTheme.colorScheme.primary
    val fromCategory = AppCategory.entries.firstOrNull { it.name == category }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (tag == null) "New filter" else "Edit filter",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            if (onMove != null) {
                IconButton(onClick = { onMove(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Move left", tint = Color.White)
                }
                IconButton(onClick = { onMove(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Move right", tint = Color.White)
                }
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            placeholder = { Text("Daily, Work, Kids\u2026") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Text(
            "Include a whole category (optional)",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        FlowRow(
            Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AppCategory.entries.forEach { c ->
                FilterChip(
                    selected = c.name == category,
                    onClick = {
                        category = if (c.name == category) null else c.name
                        if (name.isBlank() || AppCategory.entries.any { it.label == name }) name = if (category == null) "" else c.label
                    },
                    label = { Text(c.label, fontSize = 12.sp) },
                )
            }
        }
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            placeholder = { Text("Find apps to add") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        )
        val shown = remember(entries, filter, picked) {
            val q = filter.trim()
            val matching = if (q.isEmpty()) entries else entries.filter { it.label.contains(q, ignoreCase = true) }
            // Ticked apps first, so you can see what's in it.
            matching.sortedBy { if (it.key in picked) 0 else 1 }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
            items(shown, key = { it.key }) { entry ->
                val auto = fromCategory != null && entry.category == fromCategory
                val checked = auto || entry.key in picked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !auto) {
                            picked = if (entry.key in picked) picked - entry.key else picked + entry.key
                        }
                        .padding(horizontal = 24.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(entry.app, settings, 32.dp, showDot = false)
                    Spacer(Modifier.width(14.dp))
                    Text(entry.label, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (auto) Text("from category", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                    Checkbox(
                        checked = checked,
                        enabled = !auto,
                        onCheckedChange = { picked = if (it) picked + entry.key else picked - entry.key },
                        colors = CheckboxDefaults.colors(checkedColor = accent),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onDelete != null) {
                TextButton(onClick = onDelete) { Text("Delete", color = Color(0xFFFF6B6B)) }
            }
            Spacer(Modifier.weight(1f))
            val count = entries.count { (fromCategory != null && it.category == fromCategory) || it.key in picked }
            TextButton(onClick = onDismiss) { Text("Cancel") }
            TextButton(
                enabled = name.isNotBlank() && count > 0,
                onClick = { onSave(name, entries.map { it.key }.filter { it in picked }, category) },
            ) { Text(if (count > 0) "Save ($count)" else "Save") }
        }
    }
}
