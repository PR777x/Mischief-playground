package com.mischief.launcher.ui

import android.content.pm.ShortcutInfo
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.data.Folder
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.notifications.AppNotification
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class AppAction { ToggleHome, MoveUp, MoveDown, Rename, AddToFolder, RemoveFromFolder, Category, ToggleFocus, Hide, Info, Uninstall }

enum class FolderAction { Open, ToggleHome, MoveUp, MoveDown, Rename, Delete }

/** Long-press menu for an app: its shortcuts, then launcher actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppActionsSheet(
    entry: AppEntry,
    settings: LauncherSettings,
    onHome: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    folderName: String?,
    distracting: Boolean,
    onDismiss: () -> Unit,
    onAction: (AppAction) -> Unit,
) {
    val context = LocalContext.current
    var shortcuts by remember(entry.key) { mutableStateOf(emptyList<ShortcutInfo>()) }
    LaunchedEffect(entry.key) {
        shortcuts = withContext(Dispatchers.IO) { LauncherActions.shortcuts(context, entry.app) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(entry.app, settings, 40.dp, showDot = false)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(entry.label, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    val details = listOfNotNull(
                        entry.app.label.takeIf { it != entry.label },
                        "Work profile".takeIf { entry.app.isWorkProfile },
                    )
                    if (details.isNotEmpty()) {
                        Text(details.joinToString(" \u00b7 "), fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f))
                    }
                }
            }
            if (shortcuts.isNotEmpty()) {
                shortcuts.forEach { s ->
                    SheetRow(s.shortLabel?.toString().orEmpty(), Icons.AutoMirrored.Filled.ArrowForward) {
                        onDismiss()
                        LauncherActions.launchShortcut(context, s)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color.White.copy(alpha = 0.1f))
            }
            SheetRow(if (onHome) "Remove from home" else "Add to home", Icons.Default.Home) { onAction(AppAction.ToggleHome) }
            if (onHome && canMoveUp) SheetRow("Move earlier", Icons.Default.KeyboardArrowUp) { onAction(AppAction.MoveUp) }
            if (onHome && canMoveDown) SheetRow("Move later", Icons.Default.KeyboardArrowDown) { onAction(AppAction.MoveDown) }
            SheetRow("Rename", Icons.Default.Edit) { onAction(AppAction.Rename) }
            if (folderName != null) {
                SheetRow("Remove from $folderName", Icons.Default.Close) { onAction(AppAction.RemoveFromFolder) }
            } else {
                SheetRow("Add to folder", Icons.Default.Add) { onAction(AppAction.AddToFolder) }
            }
            SheetRow("Category: ${entry.category.label}", Icons.AutoMirrored.Filled.List) { onAction(AppAction.Category) }
            SheetRow(
                if (distracting) "Don't hide during focus" else "Hide during focus",
                Icons.Default.Clear,
            ) { onAction(AppAction.ToggleFocus) }
            SheetRow("Hide", Icons.Default.Lock) { onAction(AppAction.Hide) }
            SheetRow("App info", Icons.Default.Info) { onAction(AppAction.Info) }
            SheetRow("Uninstall", Icons.Default.Delete) { onAction(AppAction.Uninstall) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderActionsSheet(
    folder: Folder,
    onHome: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onAction: (FolderAction) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(
                folder.name,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            SheetRow("Open", Icons.AutoMirrored.Filled.ArrowForward) { onAction(FolderAction.Open) }
            SheetRow(if (onHome) "Remove from home" else "Add to home", Icons.Default.Home) { onAction(FolderAction.ToggleHome) }
            if (onHome && canMoveUp) SheetRow("Move earlier", Icons.Default.KeyboardArrowUp) { onAction(FolderAction.MoveUp) }
            if (onHome && canMoveDown) SheetRow("Move later", Icons.Default.KeyboardArrowDown) { onAction(FolderAction.MoveDown) }
            SheetRow("Rename", Icons.Default.Edit) { onAction(FolderAction.Rename) }
            SheetRow("Delete folder", Icons.Default.Delete) { onAction(FolderAction.Delete) }
        }
    }
}

/** A pop-up list of apps: a folder's contents, or recently installed apps. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppListSheet(
    title: String,
    apps: List<AppEntry>,
    settings: LauncherSettings,
    notifications: Map<String, List<AppNotification>>,
    emptyText: String,
    onDismiss: () -> Unit,
    onAppClick: (AppEntry) -> Unit,
    onAppLongClick: (AppEntry) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SheetColor,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
        )
        if (apps.isEmpty()) {
            Text(
                emptyText,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 560.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(apps, key = { it.key }) { app ->
                AppRow(
                    entry = app,
                    settings = settings,
                    hasNotification = notifications[app.notificationKey].orEmpty().isNotEmpty(),
                    onClick = { onAppClick(app) },
                    onLongClick = { onAppLongClick(app) },
                )
            }
        }
    }
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "Save",
    resetLabel: String? = null,
    onReset: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { focus.requestFocus() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetColor,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(enabled = text.text.isNotBlank(), onClick = { onConfirm(text.text.trim()) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            Row {
                if (resetLabel != null && onReset != null) {
                    TextButton(onClick = onReset) { Text(resetLabel) }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
fun FolderPickerDialog(
    folders: List<Folder>,
    onPick: (String) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SheetColor,
        title = { Text("Add to folder") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                folders.forEach { f ->
                    Text(
                        f.name,
                        fontSize = 17.sp,
                        color = Color.White,
                        modifier = Modifier.fillMaxWidth().clickable { onPick(f.id) }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Text("New folder") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
