package com.mischief.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.SettingParts
import com.mischief.launcher.data.WallpaperPalette
import com.mischief.launcher.data.withParts
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.launch

private const val STEPS = 4

/**
 * The first time the launcher opens: a welcome, a look to start from, the two kinds of access
 * that make it smarter (each explained), and making it the home app. Every step can be
 * skipped, and nothing here can't be changed later in Customize.
 */
@Composable
fun OnboardingScreen(settings: LauncherSettings, onDone: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = { if (step > 0) step-- },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        BackHandler(enabled = step > 0) { step-- }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0B0B0F), Color.Black)))
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepDots(step)
                    Spacer(Modifier.weight(1f))
                    if (step < STEPS - 1) TextButton(onClick = onDone) { Text("Skip setup") }
                }
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 12.dp),
                ) {
                    when (step) {
                        0 -> WelcomeStep()
                        1 -> LookStep(settings)
                        2 -> AccessStep()
                        else -> HomeAppStep()
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (step > 0) TextButton(onClick = { step-- }) { Text("Back") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { if (step < STEPS - 1) step++ else onDone() }) {
                        Text(
                            when (step) {
                                0 -> "Get started"
                                STEPS - 1 -> "Done"
                                else -> "Next"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepDots(step: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(STEPS) { i ->
            Box(
                Modifier
                    .size(width = if (i == step) 22.dp else 8.dp, height = 8.dp)
                    .clip(CircleShape)
                    .background(if (i <= step) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f)),
            )
        }
    }
}

@Composable
private fun Title(text: String, sub: String) {
    Text(text, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, lineHeight = 36.sp)
    Text(sub, color = Color.White.copy(alpha = 0.65f), fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
}

@Composable
private fun WelcomeStep() {
    Spacer(Modifier.height(40.dp))
    Title(
        "Welcome to Mischief Launcher",
        "A calm home screen that's yours to shape. This takes about a minute, and you can change everything later in Customize.",
    )
    listOf(
        "Your apps in an arc under your thumb, a column or a row",
        "Swipe up for all your apps, A to Z, with search",
        "Themes, wallpapers and a clock you can make your own",
        "Focus mode to quiet distracting apps",
    ).forEach { line ->
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Spacer(Modifier.width(12.dp))
            Text(line, color = Color.White, fontSize = 16.sp)
        }
    }
}

/** Pick one of the full looks (sizes fit this screen); its wallpaper comes along if wanted. */
@Composable
private fun LookStep(settings: LauncherSettings) {
    val context = LocalContext.current
    val prefs = context.launcherApp.prefs
    val scope = rememberCoroutineScope()
    val screenDp = LocalConfiguration.current.screenWidthDp.toFloat()
    var picked by remember { mutableStateOf<String?>(null) }
    var withWallpaper by remember { mutableStateOf(true) }
    Title("Pick a look", "A starting point: colors, icons, clock and layout together. Tap one to try it.")
    FullLooks.forEach { preset ->
        val look = preset.apply(settings, screenDp)
        val selected = picked == preset.name
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF17171B))
                .border(2.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(18.dp))
                .clickable {
                    picked = preset.name
                    prefs.update { st -> st.copy(settings = st.settings.withParts(SettingParts, look), activeTheme = "") }
                    val wallpaper = preset.wallpaper
                    if (withWallpaper && wallpaper != null) scope.launch {
                        applyWallpaper(context, wallpaper, WallpaperPalette.from(look.accent, look.accent2), WallpaperLayout.of(look), home = true, lock = false)
                    }
                }
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).background(
                    Brush.linearGradient(listOf(androidx.compose.ui.graphics.Color(look.accent), androidx.compose.ui.graphics.Color(look.accent2))),
                    CircleShape,
                ),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(preset.name, color = Color.White, fontSize = 17.sp)
                Text(lookBlurb(preset.name), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Checkbox(checked = withWallpaper, onCheckedChange = { withWallpaper = it })
        Text("Set its wallpaper on my home screen too", color = Color.White, fontSize = 15.sp)
    }
    Text(
        "Not sure? Skip this and keep the default; there are 25 more themes in Customize.",
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 13.sp,
        modifier = Modifier.padding(top = 4.dp),
    )
}

private fun lookBlurb(name: String): String = when (name) {
    "Minimal" -> "Small icons in a column, a thin clock, no search button"
    "Bold" -> "Big icons along the bottom, a big stacked clock"
    "Thumb" -> "An arc under your right thumb with the clock inside it"
    "Zen" -> "Soft green, a quiet column, the clock centered on top"
    "Neon" -> "Glowing outlines in an arc, a retro clock"
    else -> ""
}

/** Notification and usage access, each with what it's for, and whether it's on. */
@Composable
private fun AccessStep() {
    val context = LocalContext.current
    var notifications by remember { mutableStateOf(NotificationCenter.hasAccess(context)) }
    var usage by remember { mutableStateOf(context.launcherApp.usage.checkAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notifications = NotificationCenter.hasAccess(context)
        usage = context.launcherApp.usage.checkAccess()
    }
    Title(
        "Two optional extras",
        "Both stay on your phone: the launcher has no account, no ads and sends nothing about you anywhere.",
    )
    AccessCard(
        "Notification access",
        "Dots on apps with something new, the newest notification under the clock, and controls for what's playing.",
        notifications,
    ) { LauncherActions.openNotificationAccessSettings(context) }
    AccessCard(
        "Usage access",
        "Suggests apps you open at this time of day, and finds apps you haven't used in a month.",
        usage,
    ) { LauncherActions.openUsageAccessSettings(context) }
    Text(
        "Android will show its own warning about these. Find Mischief Launcher in the list and switch it on, then come back.",
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 13.sp,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun AccessCard(title: String, body: String, on: Boolean, onTurnOn: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF17171B))
            .padding(16.dp),
    ) {
        Text(title, color = Color.White, fontSize = 17.sp)
        Text(body, color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        if (on) Text("\u2713 On", color = MaterialTheme.colorScheme.primary, fontSize = 15.sp)
        else OutlinedButton(onClick = onTurnOn) { Text("Turn on") }
    }
}

/** Make it the home app, so the Home button opens it. */
@Composable
private fun HomeAppStep() {
    val context = LocalContext.current
    var isDefault by remember { mutableStateOf(LauncherActions.isDefaultLauncher(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { isDefault = LauncherActions.isDefaultLauncher(context) }
    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = LauncherActions.isDefaultLauncher(context)
    }
    Title(
        if (isDefault) "You're all set" else "Make it your home screen",
        if (isDefault) "Mischief Launcher opens when you press Home. Long-press an empty spot on home, or swipe up and tap the gear, to customize."
        else "So it opens every time you press Home. You can switch back to your old launcher any time in Customize \u2192 Home app.",
    )
    if (!isDefault) {
        Button(onClick = {
            val intent = LauncherActions.defaultLauncherRequestIntent(context)
            if (intent != null) runCatching { roleRequest.launch(intent) }.onFailure { LauncherActions.openHomeSettings(context) }
            else LauncherActions.openHomeSettings(context)
        }) { Text("Set as home app") }
        TextButton(onClick = { LauncherActions.openHomeSettings(context) }) { Text("Open Android's home app setting") }
    }
    Spacer(Modifier.height(16.dp))
    Text("Tips", color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(bottom = 6.dp))
    listOf(
        "Swipe up: all apps. Swipe down: notifications.",
        "Long-press an app: add it to home, rename, hide or uninstall.",
        "Long-press empty space: widgets, wallpaper, arrange home, settings.",
    ).forEach { Text("\u2022  $it", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, modifier = Modifier.padding(vertical = 3.dp)) }
}
