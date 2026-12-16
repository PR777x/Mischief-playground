package com.mischief.launcher.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.MainActivity
import com.mischief.launcher.data.ClockFormat
import com.mischief.launcher.data.IconStyle
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.ui.Accent
import com.mischief.launcher.util.LauncherActions

private val Subtle = Color.White.copy(alpha = 0.6f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val launcher = remember(context) { context.launcherApp }
    val prefs = launcher.prefs
    val state by prefs.state.collectAsState()
    val apps by launcher.repository.apps.collectAsState()
    val s = state.settings
    val update: ((LauncherSettings) -> LauncherSettings) -> Unit = { prefs.updateSettings(it) }

    var notificationAccess by remember { mutableStateOf(NotificationCenter.hasAccess(context)) }
    var isDefault by remember { mutableStateOf(LauncherActions.isDefaultLauncher(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationAccess = NotificationCenter.hasAccess(context)
        isDefault = LauncherActions.isDefaultLauncher(context)
    }
    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = LauncherActions.isDefaultLauncher(context)
    }
    val hiddenApps = remember(apps, state.hidden) {
        apps.filter { it.key in state.hidden }.sortedBy { it.label.lowercase() }
    }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text("Launcher settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (!isDefault) {
                item {
                    DefaultLauncherCard(
                        onSetDefault = {
                            val intent = LauncherActions.defaultLauncherRequestIntent(context)
                            if (intent != null) roleRequest.launch(intent) else LauncherActions.openHomeSettings(context)
                        },
                        onSystemSettings = { LauncherActions.openHomeSettings(context) },
                        onPreview = {
                            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        },
                    )
                }
            }

            item { SectionHeader("Look") }
            item {
                ChoiceRow(
                    title = "App icons",
                    options = IconStyle.entries,
                    selected = s.iconStyle,
                    label = {
                        when (it) {
                            IconStyle.MONOCHROME -> "Monochrome"
                            IconStyle.COLOR -> "Color"
                            IconStyle.NONE -> "None"
                        }
                    },
                    onSelect = { v -> update { it.copy(iconStyle = v) } },
                )
            }
            item {
                SwitchRow("App names on home", "Turn off for an icons-only home screen", s.homeLabels) { v ->
                    update { it.copy(homeLabels = v) }
                }
            }
            item { TextSizeRow(s.textScale) { v -> update { it.copy(textScale = v) } } }
            item {
                SwitchRow("Right-handed layout", "Line everything up along the right edge", s.alignRight) { v ->
                    update { it.copy(alignRight = v) }
                }
            }
            item {
                ChoiceRow(
                    title = "Clock",
                    options = ClockFormat.entries,
                    selected = s.clockFormat,
                    label = {
                        when (it) {
                            ClockFormat.SYSTEM -> "Phone setting"
                            ClockFormat.H12 -> "12-hour"
                            ClockFormat.H24 -> "24-hour"
                        }
                    },
                    onSelect = { v -> update { it.copy(clockFormat = v) } },
                )
            }

            item { SectionHeader("Gestures") }
            item {
                SwitchRow("Swipe down for notifications", null, s.swipeDownForNotifications) { v ->
                    update { it.copy(swipeDownForNotifications = v) }
                }
            }
            item {
                SwitchRow("Search button", "The round button at the bottom of the home screen", s.showSearchButton) { v ->
                    update { it.copy(showSearchButton = v) }
                }
            }

            item { SectionHeader("Notifications") }
            if (!notificationAccess) {
                item {
                    ClickRow(
                        "Allow notification access",
                        "Shows the latest notification under each app on the home screen",
                    ) { LauncherActions.openNotificationAccessSettings(context) }
                }
            } else {
                item {
                    SwitchRow("Show notifications next to apps", null, s.showNotifications) { v ->
                        update { it.copy(showNotifications = v) }
                    }
                }
                item {
                    SwitchRow(
                        "Show other apps with notifications",
                        "Apps not on your home screen appear below it while they have notifications",
                        s.showNotificationApps,
                    ) { v -> update { it.copy(showNotificationApps = v) } }
                }
            }

            item { SectionHeader("Hidden apps") }
            if (hiddenApps.isEmpty()) {
                item { Text("None. Long-press an app and pick Hide.", color = Subtle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            }
            items(hiddenApps, key = { it.key }) { app ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(state.renames[app.key] ?: app.label, color = Color.White, fontSize = 16.sp)
                        if (app.isWorkProfile) Text("Work profile", color = Subtle, fontSize = 13.sp)
                    }
                    TextButton(onClick = { prefs.unhide(app.key) }) { Text("Unhide") }
                }
            }

            item { SectionHeader("About") }
            item {
                Text(
                    "Mischief Launcher $version",
                    color = Subtle,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
                )
            }
        }
    }
}

@Composable
private fun DefaultLauncherCard(onSetDefault: () -> Unit, onSystemSettings: () -> Unit, onPreview: () -> Unit) {
    Column(
        Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .background(Color(0xFF1A1A1A), RoundedCornerShape(20.dp))
            .padding(20.dp),
    ) {
        Text("Not your home screen yet", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Make Mischief Launcher your default home app to use it every time you press Home.",
            color = Subtle,
            modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
        )
        Button(onClick = onSetDefault) { Text("Set as default") }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
            TextButton(onClick = onPreview) { Text("Try it first") }
            TextButton(onClick = onSystemSettings) { Text("System settings") }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        color = Accent,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ClickRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
    }
}

@Composable
private fun <T> ChoiceRow(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

@Composable
private fun TextSizeRow(value: Float, onDone: (Float) -> Unit) {
    var current by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text("Text size", color = Color.White, fontSize = 16.sp)
        Text("Aa  Apps look like this", color = Color.White, fontSize = (19 * current).sp, modifier = Modifier.padding(vertical = 6.dp))
        Slider(
            value = current,
            onValueChange = { current = it },
            onValueChangeFinished = { onDone(current) },
            valueRange = 0.8f..1.35f,
            steps = 10,
        )
    }
}
