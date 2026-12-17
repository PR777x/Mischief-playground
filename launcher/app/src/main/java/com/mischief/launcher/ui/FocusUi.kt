package com.mischief.launcher.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.AppCategory
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.focusEndsAt
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Seconds "Open anyway" stays greyed out, so opening a distracting app takes a moment's thought. */
const val FOCUS_GATE_SECONDS = 5

/** "Focus on · until 17:00", or "Focus on" when it lasts until turned off. */
@Composable
fun focusLabel(settings: LauncherSettings, now: Long): String {
    val context = LocalContext.current
    val end = focusEndsAt(settings, now) ?: return "Focus on"
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
    return "Focus on \u00b7 until " + SimpleDateFormat(pattern, Locale.getDefault()).format(Date(end))
}

/** A small pill under the clock while focus mode is on. Tap it to turn focus off or change it. */
@Composable
fun FocusPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("\u25CF", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = TextStyle(color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp, shadow = TextShadow))
    }
}

/** Start focus mode for a while, stop it, or pick which apps it hides. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusSheet(
    active: Boolean,
    status: String,
    distractingCount: Int,
    onStart: (durationMs: Long?) -> Unit,
    onStop: () -> Unit,
    onChooseApps: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text("Focus mode", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(horizontal = 24.dp))
            Text(
                if (active) status else "Hides your distracting apps from home and the drawer. They stay one search away, with a pause before opening.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
            if (active) {
                SheetRow("Turn off focus", Icons.Default.Close, onStop)
            } else {
                SheetRow("For 30 minutes", Icons.Default.DateRange) { onStart(30 * 60_000L) }
                SheetRow("For 1 hour", Icons.Default.DateRange) { onStart(60 * 60_000L) }
                SheetRow("For 2 hours", Icons.Default.DateRange) { onStart(2 * 60 * 60_000L) }
                SheetRow("Until I turn it off", Icons.Default.Lock) { onStart(null) }
            }
            SheetRow(
                if (distractingCount == 0) "Choose distracting apps" else "Distracting apps ($distractingCount)",
                Icons.Default.Edit,
                onChooseApps,
            )
        }
    }
}

/** Tick the apps focus mode should hide. Your most-used apps are a good start. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusAppsSheet(
    entries: List<AppEntry>,
    selected: Set<String>,
    settings: LauncherSettings,
    onToggle: (AppEntry, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    // Ticked apps first, so you see what's chosen; the order is fixed while the sheet is open.
    val ordered = remember(entries) { entries.sortedBy { if (it.key in selected) 0 else 1 } }
    val shown = remember(ordered, query) { if (query.isBlank()) ordered else rankByQuery(ordered, query) { it.label } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Text("Distracting apps", style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(horizontal = 24.dp))
        Text(
            "Hidden while focus mode is on",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search apps") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(shown, key = { it.key }) { entry ->
                val checked = entry.key in selected
                Row(
                    Modifier.fillMaxWidth().clickable { onToggle(entry, !checked) }.padding(horizontal = 24.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(entry.app, settings, 32.dp, showDot = false)
                    Spacer(Modifier.width(16.dp))
                    Text(entry.label, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Checkbox(checked = checked, onCheckedChange = { onToggle(entry, it) })
                }
            }
        }
    }
}

/** Opening a hidden app during focus: a short pause, then "Open anyway". */
@Composable
fun FocusGateDialog(entry: AppEntry, onOpen: () -> Unit, onDismiss: () -> Unit) {
    var left by remember { mutableIntStateOf(FOCUS_GATE_SECONDS) }
    LaunchedEffect(entry.key) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Focus mode is on") },
        text = { Text("${entry.label} is on your distracting list. Still want to open it?") },
        confirmButton = {
            TextButton(onClick = onOpen, enabled = left == 0) {
                Text(if (left > 0) "Open anyway ($left)" else "Open anyway")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Never mind") } },
    )
}

/** Put an app in a drawer category by hand, or back to the automatic one (null). */
@Composable
fun CategoryPickerDialog(entry: AppEntry, overridden: Boolean, automatic: AppCategory, onPick: (AppCategory?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category for ${entry.label}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CategoryOption("Automatic (${automatic.label})", !overridden) { onPick(null) }
                AppCategory.entries.forEach { category ->
                    CategoryOption(category.label, overridden && entry.category == category) { onPick(category) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CategoryOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 15.sp)
    }
}
