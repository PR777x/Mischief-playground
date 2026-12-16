package com.mischief.launcher.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.MainActivity
import com.mischief.launcher.data.ClockAlign
import com.mischief.launcher.data.ClockFont
import com.mischief.launcher.data.ClockFormat
import com.mischief.launcher.data.Hand
import com.mischief.launcher.data.IconColor
import com.mischief.launcher.data.IconShape
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.ui.AccentSwatches
import com.mischief.launcher.ui.AppEntry
import com.mischief.launcher.ui.AppIcon
import com.mischief.launcher.ui.ClockHeader
import com.mischief.launcher.ui.ThemePresets
import com.mischief.launcher.ui.buildEntries
import com.mischief.launcher.ui.family
import com.mischief.launcher.ui.label
import com.mischief.launcher.ui.wallpaperAccent
import com.mischief.launcher.ui.weight
import com.mischief.launcher.util.LauncherActions

private val Subtle = Color.White.copy(alpha = 0.6f)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    val entries = remember(apps, state.renames) { buildEntries(apps, emptySet(), state.renames) }
    val previewApps = remember(entries, state.home) {
        val byKey = entries.associateBy { it.key }
        (state.home.mapNotNull { byKey[it] } + entries).distinctBy { it.key }.take(5)
    }
    val hiddenApps = remember(entries, state.hidden) { entries.filter { it.key in state.hidden } }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    Scaffold(
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                title = { Text("Customize") },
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

            stickyHeader { LivePreview(s, previewApps) }

            // ---- Theme
            item { SectionHeader("Theme") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ThemePresets, key = { it.name }) { preset ->
                        PresetCard(preset.name, preset.apply(s)) { update(preset.apply) }
                    }
                }
            }
            item {
                Label("Accent color")
                AccentPicker(
                    selected = s.accent,
                    fromWallpaper = s.accentFromWallpaper,
                    wallpaperColor = remember { wallpaperAccent(context) },
                    onPick = { c -> update { it.copy(accent = c.toArgb(), accentFromWallpaper = false) } },
                    onWallpaper = { update { it.copy(accentFromWallpaper = true) } },
                )
            }

            // ---- Icons
            item { SectionHeader("Icons") }
            item {
                ChoiceRow("Color", IconColor.entries, s.iconColor, {
                    when (it) {
                        IconColor.MONOCHROME -> "Monochrome"
                        IconColor.TINTED -> "Accent tint"
                        IconColor.ORIGINAL -> "Original"
                    }
                }) { v -> update { it.copy(iconColor = v) } }
            }
            item {
                ChoiceRow("Shape", IconShape.entries, s.iconShape, {
                    when (it) {
                        IconShape.BARE -> "Bare"
                        IconShape.CIRCLE -> "Circle"
                        IconShape.SQUIRCLE -> "Squircle"
                        IconShape.OUTLINE -> "Outline"
                    }
                }) { v -> update { it.copy(iconShape = v) } }
            }
            item { SliderRow("Size", s.iconSize, 36f..64f, { "${it.toInt()} dp" }) { v -> update { it.copy(iconSize = v) } } }
            item { SwitchRow("Glow", "A soft halo in the accent color", s.iconGlow) { v -> update { it.copy(iconGlow = v) } } }

            // ---- Clock
            item { SectionHeader("Clock") }
            item {
                Label("Font")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ClockFont.entries, key = { it.name }) { font ->
                        FontCard(font, selected = font == s.clockFont) { update { it.copy(clockFont = font) } }
                    }
                }
            }
            item { SliderRow("Size", s.clockSize, 56f..160f, { "${it.toInt()}" }) { v -> update { it.copy(clockSize = v) } } }
            item {
                ChoiceRow("Position", ClockAlign.entries, s.clockAlign, {
                    when (it) {
                        ClockAlign.START -> "Left"
                        ClockAlign.CENTER -> "Center"
                        ClockAlign.END -> "Right"
                    }
                }) { v -> update { it.copy(clockAlign = v) } }
            }
            item { SwitchRow("Stacked", "Hours above minutes", s.clockStacked) { v -> update { it.copy(clockStacked = v) } } }
            item {
                ChoiceRow("Format", ClockFormat.entries, s.clockFormat, {
                    when (it) {
                        ClockFormat.SYSTEM -> "Phone setting"
                        ClockFormat.H12 -> "12-hour"
                        ClockFormat.H24 -> "24-hour"
                    }
                }) { v -> update { it.copy(clockFormat = v) } }
            }
            item { SwitchRow("Date", null, s.showDate) { v -> update { it.copy(showDate = v) } } }
            item { SwitchRow("Battery", null, s.showBattery) { v -> update { it.copy(showBattery = v) } } }
            item { SwitchRow("Next alarm", "When one is set within a day", s.showAlarm) { v -> update { it.copy(showAlarm = v) } } }

            // ---- Home
            item { SectionHeader("Home arc") }
            item {
                ChoiceRow("Built for", Hand.entries, s.hand, {
                    when (it) {
                        Hand.RIGHT -> "Right thumb"
                        Hand.LEFT -> "Left thumb"
                    }
                }) { v -> update { it.copy(hand = v) } }
            }
            item { SliderRow("Arc size", s.arcSize, 0.55f..0.95f, { "${(it * 100).toInt()}%" }) { v -> update { it.copy(arcSize = v) } } }
            item { SwitchRow("Arc line", "The thin guide line and scroll marker", s.arcTrack) { v -> update { it.copy(arcTrack = v) } } }
            item { SwitchRow("Search button", "In the corner the arc wraps around", s.showSearchButton) { v -> update { it.copy(showSearchButton = v) } } }
            item { SwitchRow("Swipe down for notifications", null, s.swipeDownForNotifications) { v -> update { it.copy(swipeDownForNotifications = v) } } }

            // ---- Drawer
            item { SectionHeader("App drawer") }
            item { SwitchRow("Open the keyboard right away", "Swipe up and start typing", s.openKeyboardInDrawer) { v -> update { it.copy(openKeyboardInDrawer = v) } } }
            item { SwitchRow("Letter strip", "A to Z along the edge, to jump", s.showLetterStrip) { v -> update { it.copy(showLetterStrip = v) } } }
            item { SliderRow("Text size", s.textScale, 0.85f..1.3f, { "${(it * 100).toInt()}%" }) { v -> update { it.copy(textScale = v) } } }

            // ---- Notifications
            item { SectionHeader("Notifications") }
            if (!notificationAccess) {
                item {
                    ClickRow("Allow notification access", "For dots on icons and the newest notification under the clock") {
                        LauncherActions.openNotificationAccessSettings(context)
                    }
                }
            } else {
                item { SwitchRow("Dots on icons", null, s.showNotificationDots) { v -> update { it.copy(showNotificationDots = v) } } }
                item { SwitchRow("Newest notification under the clock", null, s.showNotificationPeek) { v -> update { it.copy(showNotificationPeek = v) } } }
            }

            // ---- Hidden apps
            item { SectionHeader("Hidden apps") }
            if (hiddenApps.isEmpty()) {
                item { Text("None. Long-press an app and pick Hide.", color = Subtle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            }
            items(hiddenApps, key = { it.key }) { app ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIcon(app.app, s, 32.dp, showDot = false)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(app.label, color = Color.White, fontSize = 16.sp)
                        if (app.app.isWorkProfile) Text("Work profile", color = Subtle, fontSize = 13.sp)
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

/** The clock and a few icons drawn with the current settings, pinned while you scroll. */
@Composable
private fun LivePreview(settings: LauncherSettings, apps: List<AppEntry>) {
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.background(Color.Black).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(listOf(accent.copy(alpha = 0.35f), Color(0xFF0B0B0B), Color(0xFF1A1A1A))),
                    RoundedCornerShape(24.dp),
                )
                .padding(vertical = 16.dp),
        ) {
            ClockHeader(
                settings.copy(clockSize = settings.clockSize * 0.55f),
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                interactive = false,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.End),
            ) {
                apps.forEachIndexed { i, app ->
                    AppIcon(app.app, settings, (settings.iconSize * 0.85f).dp, showDot = i == 1)
                }
            }
        }
    }
}

@Composable
private fun PresetCard(name: String, look: LauncherSettings, onClick: () -> Unit) {
    val accent = Color(look.accent)
    Column(
        Modifier
            .width(104.dp)
            .background(Color(0xFF181818), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Box(Modifier.height(40.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                "9:41",
                style = TextStyle(
                    color = Color.White,
                    fontFamily = look.clockFont.family,
                    fontWeight = look.clockFont.weight,
                    fontSize = 30.sp,
                    lineHeight = 30.sp,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
                maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Box(
                Modifier.size(12.dp).background(
                    if (look.accentFromWallpaper) Brush.sweepGradient(AccentSwatches) else Brush.linearGradient(listOf(accent, accent)),
                    CircleShape,
                ),
            )
            Spacer(Modifier.width(6.dp))
            Text(name, color = Color.White, fontSize = 13.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentPicker(
    selected: Int,
    fromWallpaper: Boolean,
    wallpaperColor: Color?,
    onPick: (Color) -> Unit,
    onWallpaper: () -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AccentSwatches.forEach { c ->
            Swatch(Brush.linearGradient(listOf(c, c)), selected = !fromWallpaper && c.toArgb() == selected) { onPick(c) }
        }
        if (wallpaperColor != null) {
            Row(
                Modifier
                    .height(36.dp)
                    .border(1.dp, if (fromWallpaper) Color.White else Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                    .clickable(onClick = onWallpaper)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(16.dp).background(wallpaperColor, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text("From wallpaper", color = Color.White, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun Swatch(brush: Brush, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .background(brush, CircleShape)
            .then(if (selected) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Default.Check, contentDescription = "Selected", tint = Color.Black.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun FontCard(font: ClockFont, selected: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .width(112.dp)
            .background(Color(0xFF181818), RoundedCornerShape(18.dp))
            .then(if (selected) Modifier.border(2.dp, accent, RoundedCornerShape(18.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "3:25",
            style = TextStyle(color = Color.White, fontFamily = font.family, fontWeight = font.weight, fontSize = 34.sp),
            maxLines = 1,
        )
        Text(font.label, color = Subtle, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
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
        color = MaterialTheme.colorScheme.primary,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 4.dp),
    )
}

@Composable
private fun Label(text: String) {
    Text(text, color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 8.dp))
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 10.dp),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

/** A slider that applies as you drag, so the preview follows along. */
@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onDone: (Float) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row {
            Text(title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(format(current), color = Subtle, fontSize = 14.sp)
        }
        Slider(value = current, onValueChange = { current = it; onDone(it) }, valueRange = range)
    }
}
