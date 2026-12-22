package com.mischief.launcher.ui.settings

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Delete
import kotlin.math.min
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyListState
import androidx.activity.compose.BackHandler
import com.mischief.launcher.data.CrashLog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import com.mischief.launcher.data.LookPart
import com.mischief.launcher.data.ThemeCode
import com.mischief.launcher.data.WallpaperPalette
import com.mischief.launcher.data.WallpaperStyle
import com.mischief.launcher.data.changedParts
import com.mischief.launcher.ui.FullLooks
import com.mischief.launcher.ui.WallpaperLayout
import com.mischief.launcher.ui.applyWallpaper
import com.mischief.launcher.data.GestureAction
import com.mischief.launcher.data.FOLDER_PREFIX
import com.mischief.launcher.lock.LockService
import com.mischief.launcher.ui.ArrangeHomeSheet
import com.mischief.launcher.ui.HomeArea
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.mischief.launcher.ui.secondColor
import com.mischief.launcher.ui.rawAccent
import com.mischief.launcher.data.IconPlate
import com.mischief.launcher.ui.HomeMiniature
import com.mischief.launcher.ui.HomeEntry
import com.mischief.launcher.data.IconFit
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.roundToInt
import android.app.TimePickerDialog
import android.text.format.DateFormat
import com.mischief.launcher.data.DrawerView
import com.mischief.launcher.data.FOCUS_FOREVER
import com.mischief.launcher.data.FocusWindow
import com.mischief.launcher.data.scheduleLabel
import com.mischief.launcher.data.WEEKENDS
import com.mischief.launcher.data.EVERY_DAY
import com.mischief.launcher.data.focusTurnedOff
import com.mischief.launcher.data.isFocusActive
import com.mischief.launcher.data.minutesLabel
import com.mischief.launcher.ui.FocusAppsSheet
import android.Manifest
import androidx.compose.ui.platform.LocalDensity
import com.mischief.launcher.data.Agenda
import com.mischief.launcher.data.NO_COORDINATE
import com.mischief.launcher.data.TempUnit
import com.mischief.launcher.data.useFahrenheit
import com.mischief.launcher.data.weatherDescription
import com.mischief.launcher.ui.WidgetPickerSheet
import com.mischief.launcher.ui.rememberWidgetAdder
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Face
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.mischief.launcher.update.UpdateStatus
import com.mischief.launcher.update.UpdateInfo
import com.mischief.launcher.ui.updateStatusText
import com.mischief.launcher.ui.UpdateCard
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import android.widget.Toast
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.Canvas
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
import com.mischief.launcher.data.HAnchor
import androidx.compose.ui.semantics.selected
import com.mischief.launcher.data.toggleCell
import com.mischief.launcher.data.rowSections
import com.mischief.launcher.data.rowCells
import com.mischief.launcher.data.cellIndex
import com.mischief.launcher.data.RowPlanner
import com.mischief.launcher.data.RowPlan
import com.mischief.launcher.data.HomeLayout
import com.mischief.launcher.data.ClockPlacement
import com.mischief.launcher.ui.effectivePlacement
import com.mischief.launcher.data.IconColor
import com.mischief.launcher.data.IconShape
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.VAnchor
import com.mischief.launcher.launcherApp
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.ui.AccentSwatches
import com.mischief.launcher.ui.AppEntry
import com.mischief.launcher.ui.AppIcon
import com.mischief.launcher.ui.ClockHeader
import com.mischief.launcher.ui.ThemePresets
import com.mischief.launcher.ui.WallpaperGallery
import com.mischief.launcher.data.RotationIntervals
import com.mischief.launcher.data.RotationSource
import com.mischief.launcher.data.SUGGESTED_ALBUM
import com.mischief.launcher.data.WallpaperRotator
import com.mischief.launcher.data.SavedTheme
import com.mischief.launcher.data.sameLookAs
import com.mischief.launcher.data.intervalLabel
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import com.mischief.launcher.ui.buildEntries
import com.mischief.launcher.ui.family
import com.mischief.launcher.ui.label
import com.mischief.launcher.ui.wallpaperAccent
import com.mischief.launcher.ui.weight
import com.mischief.launcher.data.ContactSearch
import com.mischief.launcher.util.DeviceAuth
import com.mischief.launcher.util.LauncherActions

internal val Subtle = Color.White.copy(alpha = 0.6f)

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
    var usageAccess by remember { mutableStateOf(context.launcherApp.usage.checkAccess()) }
    var crash by remember { mutableStateOf(CrashLog.read(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notificationAccess = NotificationCenter.hasAccess(context)
        isDefault = LauncherActions.isDefaultLauncher(context)
        usageAccess = context.launcherApp.usage.checkAccess()
    }
    val roleRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = LauncherActions.isDefaultLauncher(context)
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val screenDp = LocalConfiguration.current.screenWidthDp.toFloat()
    var pastingCode by remember { mutableStateOf(false) }
    var pickingIconPack by remember { mutableStateOf(false) }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        prefs.updateSettings { it.copy(searchContacts = granted) }
        if (!granted) Toast.makeText(context, "Contacts stay off. You can allow it in Android's app settings.", Toast.LENGTH_LONG).show()
    }
    // Hidden apps stay locked until confirmed, and lock again once settings close.
    var hiddenUnlocked by remember { mutableStateOf(false) }
    val canLock = remember { DeviceAuth.canAsk(context) }
    var afterUnlock by remember { mutableStateOf<(() -> Unit)?>(null) }
    val confirmLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) { hiddenUnlocked = true; afterUnlock?.invoke() }
        afterUnlock = null
    }
    val askToUnlock: (() -> Unit) -> Unit = { then ->
        val legacy = DeviceAuth.confirmIntent(context, "Show hidden apps")
        when {
            !canLock -> { hiddenUnlocked = true; then() }
            legacy != null -> { afterUnlock = then; confirmLauncher.launch(legacy) }
            else -> DeviceAuth.prompt(context, "Show hidden apps", "Confirm it's you") { ok -> if (ok) { hiddenUnlocked = true; then() } }
        }
    }

    /**
     * Puts on the switched-on parts of a preset or theme, sets its wallpaper if that part is
     * on, and offers Undo for a few seconds.
     */
    fun putOn(name: String, look: LauncherSettings, themeId: String, wallpaper: WallpaperStyle?) {
        val current = prefs.state.value.settings
        val parts = current.presetParts
        val changes = current.changedParts(look).intersect(parts)
        val withWallpaper = wallpaper != null && LookPart.WALLPAPER in parts
        if (changes.isEmpty() && !withWallpaper) {
            val missing = (current.changedParts(look) - parts).joinToString(", ") { it.label.lowercase() }
            Toast.makeText(
                context,
                if (missing.isEmpty()) "You're already wearing \u201c$name\u201d" else "\u201c$name\u201d only changes $missing. Switch that on under \u201cPut on\u201d.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val before = prefs.applyLook(look, themeId)
        if (withWallpaper && wallpaper != null) scope.launch {
            val now = prefs.state.value.settings
            val ok = applyWallpaper(context, wallpaper, WallpaperPalette.from(now.accent, now.accent2), WallpaperLayout.of(now), home = true, lock = false)
            if (ok && now.rotateOn && now.rotateHome) {
                // The home screen now shows the preset's wallpaper, so rotation stops changing it.
                update { if (it.rotateLock) it.copy(rotateHome = false) else it.copy(rotateOn = false) }
            }
            if (!ok) Toast.makeText(context, "Couldn't set the wallpaper", Toast.LENGTH_SHORT).show()
        }
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = "Put on \u201c$name\u201d" + if (withWallpaper) ". Undo keeps the new wallpaper." else "",
                actionLabel = "Undo",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) prefs.restoreLook(before)
        }
    }
    val updater = context.launcherApp.updater
    val pendingUpdate by updater.available.collectAsState()
    val updateStatus by updater.status.collectAsState()
    LaunchedEffect(Unit) { updater.check(maxAgeMs = 60 * 60 * 1000L) }
    fun installUpdate(info: UpdateInfo) {
        scope.launch {
            updater.install(info)
            if (updater.status.value == UpdateStatus.NeedsInstallPermission) LauncherActions.openInstallPermissionSettings(context)
        }
    }

    // Backup and restore go through the system file picker: no storage permission needed.
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(prefs.exportJson().toByteArray()) } != null }
                    .getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "Backup saved" else "Couldn't save the backup", Toast.LENGTH_SHORT).show()
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val raw = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
            }
            val ok = raw != null && prefs.importJson(raw)
            Toast.makeText(context, if (ok) "Setup restored" else "That file isn't a Mischief Launcher backup", Toast.LENGTH_LONG).show()
        }
    }
    // Weather, the daily summary and the widget.
    var showPlaceDialog by remember { mutableStateOf(false) }
    var showWidgetPicker by remember { mutableStateOf(false) }
    var showAlarmApps by remember { mutableStateOf(false) }
    val widgetIds by launcher.widgets.ids.collectAsState()
    val addWidget = rememberWidgetAdder()
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scope.launch { launcher.weather.refresh(prefs.state.value.settings, force = true) }
        else {
            Toast.makeText(context, "No location, so type a city instead", Toast.LENGTH_LONG).show()
            showPlaceDialog = true
        }
    }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            update { it.copy(showNextEvent = false) }
            Toast.makeText(context, "The next event needs calendar access", Toast.LENGTH_LONG).show()
        }
    }
    val weather by launcher.weather.weather.collectAsState()
    var showFocusApps by remember { mutableStateOf(false) }
    var showArrange by remember { mutableStateOf(false) }
    var lockEnabled by remember { mutableStateOf(LockService.isEnabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { lockEnabled = LockService.isEnabled(context) }
    val focusActive = isFocusActive(s, System.currentTimeMillis())
    val is24h = DateFormat.is24HourFormat(context)

    val entries = remember(apps, state.renames) { buildEntries(apps, emptySet(), state.renames) }
    val previewApps = remember(entries, state.home) {
        val byKey = entries.associateBy { it.key }
        (state.home.mapNotNull { byKey[it] } + entries).distinctBy { it.key }.take(5)
    }
    val homeEntries = remember(entries, state.home, state.folders) {
        val byKey = entries.associateBy { it.key }
        state.home.mapNotNull { key ->
            if (key.startsWith(FOLDER_PREFIX)) {
                state.folders.find { FOLDER_PREFIX + it.id == key }?.let { f -> HomeEntry.FolderEntry(f, f.apps.mapNotNull { byKey[it] }) }
            } else {
                byKey[key]?.let { HomeEntry.App(it) }
            }
        }
    }
    val hiddenApps = remember(entries, state.hidden) { entries.filter { it.key in state.hidden } }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    // Settings are grouped into pages off one short menu, so related options sit together.
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    BackHandler(enabled = page != null) { page = null }
    val listState = remember(page) { LazyListState() }
    // "Find a setting": open its page, then scroll down until the row shows up and flashes.
    val find = remember { FindState() }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(page, find.target) {
        if (page == null || find.target == null) return@LaunchedEffect
        find.found = false
        kotlinx.coroutines.delay(120)
        var tries = 0
        while (!find.found && listState.canScrollForward && tries < 80) {
            listState.animateScrollBy(500f)
            kotlinx.coroutines.delay(30)
            tries++
        }
        if (!find.found) {
            // It's hidden until another option is on: point at that one instead.
            val missing = find.target
            val under = find.under
            listState.scrollToItem(0)
            if (under != null && under != missing) {
                find.under = null
                find.target = under
                Toast.makeText(context, "Turn on \u201c$under\u201d to see \u201c$missing\u201d", Toast.LENGTH_LONG).show()
            } else {
                find.target = null
                Toast.makeText(context, "\u201c$missing\u201d shows once the option it belongs to is on", Toast.LENGTH_LONG).show()
            }
        }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(page?.title ?: "Customize") },
                navigationIcon = {
                    IconButton(onClick = { if (page != null) page = null else onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
            )
        },
    ) { padding ->
      Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        // Pinned above the list, so the result stays in view while you change things below.
        if (page == null || page in PreviewPages) {
            LivePreview(s, homeEntries.ifEmpty { previewApps.map { HomeEntry.App(it) } })
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalFind provides find) {
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
        ) {
            if (!isDefault && page == null) {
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

            pendingUpdate?.takeIf { page == null || page == SettingsPage.SYSTEM }?.let { info ->
                item { UpdateCard(info, updateStatus) { installUpdate(info) } }
            }

            if (page == null) {
                    item {
                        androidx.compose.material3.OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("Find a setting") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Clear") }
                            },
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
            }
            if (page == null && query.isNotBlank()) {
                val results = findSettings(query)
                if (results.isEmpty()) item { Text("Nothing matches \u201c$query\u201d", color = Subtle, modifier = Modifier.padding(20.dp)) }
                items(results, key = { it.page.name + it.title }) { e ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            page = e.page
                            find.target = e.title
                            find.under = e.under
                            query = ""
                        }.padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(e.title, color = Color.White, fontSize = 16.sp)
                        Text(e.page.title, color = Subtle, fontSize = 13.sp)
                    }
                }
            } else when (page) {
                null -> {
                    item { MenuRow(Icons.Default.Star, "Theme & colors", "Themes, your saved themes, accent and second color, drawer colors") { page = SettingsPage.THEME } }
                    item { MenuRow(Icons.Default.Face, "Wallpaper", "Matching wallpapers, rotating photos, home and lock screen") { page = SettingsPage.WALLPAPER } }
                    item { MenuRow(Icons.Default.AccountBox, "Icons", "Color, shape, plate, glow and size") { page = SettingsPage.ICONS } }
                    item { MenuRow(Icons.Default.Home, "Home layout", "Arc, column or row, position, search button, gestures, widget") { page = SettingsPage.HOME } }
                    item { MenuRow(Icons.Default.DateRange, "Clock & today", "Font, size, placement, date, alarm, weather, next event") { page = SettingsPage.CLOCK } }
                    item { MenuRow(Icons.Default.Search, "App drawer & search", "Keyboard, search bar, list style, letter strip, suggestions") { page = SettingsPage.DRAWER } }
                    item {
                        MenuRow(
                            Icons.Default.Lock,
                            "Focus mode",
                            when {
                                focusActive -> "On now"
                                s.focusScheduled && s.focusWindows.isNotEmpty() -> "${s.focusWindows.size} schedule${if (s.focusWindows.size == 1) "" else "s"}"
                                else -> "Hide distracting apps, now or on a schedule"
                            },
                        ) { page = SettingsPage.FOCUS }
                    }
                    item { MenuRow(Icons.Default.Notifications, "Notifications & hidden apps", "Dots on icons, newest notification, apps you've hidden") { page = SettingsPage.NOTIFICATIONS } }
                    item { MenuRow(Icons.Default.Settings, "Home app, backup & updates", "Switch launchers, save or restore your setup, version $version") { page = SettingsPage.SYSTEM } }
                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.THEME -> {
            // ---- Theme
            item { SectionHeader("Theme") }
            item { PresetPartsRow(s.presetParts) { parts -> update { it.copy(presetParts = parts) } } }
            item {
                Label("Full looks")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(FullLooks, key = { it.name }) { preset ->
                        val look = preset.apply(s, screenDp)
                        PresetCard(preset.name, look, caption = fullLookCaption(look, preset)) {
                            putOn(preset.name, look, "", preset.wallpaper)
                        }
                    }
                }
            }
            item {
                Label("Color themes")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ThemePresets, key = { it.name }) { preset ->
                        val look = preset.apply(s, screenDp)
                        PresetCard(preset.name, look) { putOn(preset.name, look, "", null) }
                    }
                }
            }
            item {
                SavedThemes(
                    state,
                    prefs,
                    onPutOn = { theme -> putOn(theme.name, theme.look, theme.id, null) },
                    onShare = { name, look -> shareTheme(context, name, look) },
                )
            }
            item {
                ClickRow("Share this look", "Sends a short code others can paste into their launcher") {
                    shareTheme(context, state.themes.find { it.id == state.activeTheme }?.name ?: "My look", s)
                }
            }
            item { ClickRow("Paste a theme code", "Put on or keep a look someone shared with you") { pastingCode = true } }
            item {
                Label("Accent color")
                AccentPicker(
                    selected = s.accent,
                    fromWallpaper = s.accentFromWallpaper,
                    wallpaperColor = remember { wallpaperAccent(context) },
                    onPick = { c -> update { it.copy(accent = c.toArgb(), accent2 = 0, accentFromWallpaper = false) } },
                    onWallpaper = { update { it.copy(accentFromWallpaper = true) } },
                )
            }
            item {
                Label("Second color")
                Text(
                    "Paired with the accent in wallpapers, the letter bubble and previews. Auto picks a neighbor.",
                    color = Subtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                ColorRow(SecondSwatches, if (s.accentFromWallpaper) 0 else s.accent2, auto = true) { v ->
                    update { it.copy(accent2 = v) }
                }
            }
            item { SectionHeader("App drawer colors") }
            item {
                ChoiceRow("Drawer theme", listOf(false, true), s.drawerOwnTheme, { if (it) "Its own" else "Keep main theme" }) { v ->
                    update { it.copy(drawerOwnTheme = v) }
                }
            }
            if (s.drawerOwnTheme) {
                item {
                    Label("Drawer accent")
                    ColorRow((AccentSwatches.map { it.toArgb() } + 0xFFFFFFFF.toInt()).distinct(), s.drawerAccent, auto = false) { v ->
                        update { it.copy(drawerAccent = v) }
                    }
                }
                item {
                    Label("Background")
                    ColorRow(DrawerTints, s.drawerTint, auto = false) { v -> update { it.copy(drawerTint = v) } }
                }
                item { SliderRow("Background strength", s.drawerDim, 0.3f..1f, { opacityLabel(it) }) { v -> update { it.copy(drawerDim = v) } } }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.WALLPAPER -> {
            item { SectionHeader("Wallpaper") }
            item {
                Label("Wallpapers to match")
                Text(
                    "Drawn in your accent, shaped for your layout. Tap one to set it.",
                    color = Subtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                )
                WallpaperGallery(s, rawAccent(s))
            }
            item { RotationSettings(s, update) }

            item {
                ClickRow("Choose your own", "Any photo, through your phone's wallpaper picker") {
                    runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) }
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.ICONS -> {
            // ---- Icons
            item { SectionHeader("Icons") }
            item {
                ChoiceRow("Icon color", IconColor.entries, s.iconColor, {
                    when (it) {
                        IconColor.MONOCHROME -> "Monochrome"
                        IconColor.TINTED -> "Accent tint"
                        IconColor.ORIGINAL -> "Original"
                    }
                }) { v -> update { it.copy(iconColor = v) } }
            }
            item {
                val packLabel = remember(s.iconPack) {
                    if (s.iconPack.isBlank()) null
                    else runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(s.iconPack, 0)).toString() }.getOrNull()
                }
                val packIcons by launcher.icons.packIcons.collectAsState()
                ClickRow(
                    "Icon pack",
                    when {
                        s.iconPack.isBlank() -> "The apps' own icons. Packs made for other launchers work too"
                        packLabel == null -> "The pack isn't installed any more; using the apps' own icons"
                        packIcons == 0 -> "$packLabel has no icons this launcher can read yet. In Icon Pack Studio, apply or export the pack, then pick it here again"
                        packIcons > 0 -> "$packLabel \u00b7 $packIcons icons. Pick Original color to see its colors"
                        else -> "$packLabel \u2013 loading\u2026"
                    },
                ) { pickingIconPack = true }
            }
            item {
                ChoiceRow("Icon shape", IconShape.entries, s.iconShape, {
                    when (it) {
                        IconShape.BARE -> "Bare"
                        IconShape.CIRCLE -> "Circle"
                        IconShape.SQUIRCLE -> "Squircle"
                        IconShape.OUTLINE -> "Outline"
                    }
                }) { v -> update { it.copy(iconShape = v) } }
            }
            item { SwitchRow("Glow", "A soft halo in the accent color", s.iconGlow) { v -> update { it.copy(iconGlow = v) } } }
            if (s.iconGlow) {
                item { SliderRow("Glow strength", s.glowStrength, 0.2f..2f, { "${(it * 100).roundToInt()}%" }) { v -> update { it.copy(glowStrength = v) } } }
            }
            item {
                ChoiceRow("Icon plate", IconPlate.entries, s.iconPlate, {
                    when (it) {
                        IconPlate.GLASS -> "Glass"
                        IconPlate.WHITE -> "White"
                        IconPlate.BLACK -> "Black"
                    }
                }) { v -> update { it.copy(iconPlate = v) } }
            }


            item { SectionHeader("Icon size") }
            if (s.homeLayout == HomeLayout.ARC) {
                item { SliderRow("Icon size", s.iconSize, IconFit.SLIDER_MIN..IconFit.SLIDER_MAX, { "${it.toInt()} dp" }) { v -> update { it.copy(iconSize = v) } } }
            } else {
                item {
                    IconSizeGuide(
                        homeCount = state.home.size,
                        hasSearch = s.showSearchButton,
                        vertical = s.homeLayout == HomeLayout.COLUMN,
                        current = s.iconSize,
                        shrink = s.shrinkToFit,
                    ) { v -> update { it.copy(iconSize = v) } }
                }
                item {
                    SwitchRow("Shrink to fit", "Make icons smaller so all of them fit, instead of scrolling", s.shrinkToFit) { v ->
                        update { it.copy(shrinkToFit = v) }
                    }
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.HOME -> {
            // ---- Home
            item { SectionHeader("Home layout") }
            item {
                ChoiceRow("Layout", HomeLayout.entries, s.homeLayout, {
                    when (it) {
                        HomeLayout.ARC -> "Arc"
                        HomeLayout.COLUMN -> "Column"
                        HomeLayout.ROW -> "Row"
                    }
                }) { v ->
                    update {
                        // The arc only goes in a corner: move a centered position to the nearest one.
                        if (v == HomeLayout.ARC) {
                            it.copy(
                                homeLayout = v,
                                appsH = if (it.appsH == HAnchor.CENTER) HAnchor.RIGHT else it.appsH,
                                appsV = if (it.appsV == VAnchor.CENTER) VAnchor.BOTTOM else it.appsV,
                            )
                        } else {
                            it.copy(homeLayout = v)
                        }
                    }
                }
            }
            item {
                PositionPicker(s) { h, v ->
                    update {
                        if (it.homeLayout == HomeLayout.ROW) it.toggleCell(h, v)
                        else it.copy(appsH = h, appsV = v, appsCells = emptySet(), sectionApps = emptyMap())
                    }
                }
            }
            if (s.homeLayout == HomeLayout.ROW && s.appsCells.isNotEmpty()) {
                item {
                    val plan = RowPlanner.plan(s, homeEntries.size, screenDp)
                    if (plan.sections.size > 1) {
                        SectionAppsRow(plan, s.sectionApps, homeEntries.size) { id, n ->
                            update { it.copy(sectionApps = if (n == null) it.sectionApps - id else it.sectionApps + (id to n)) }
                        }
                    }
                }
            }
            if (s.homeLayout == HomeLayout.ARC) {
                item { SliderRow("Arc size", s.arcSize, 0.55f..0.95f, { "${(it * 100).toInt()}%" }) { v -> update { it.copy(arcSize = v) } } }
                item { SwitchRow("Arc line", "The thin guide line and scroll marker", s.arcTrack) { v -> update { it.copy(arcTrack = v) } } }
            }
            item {
                SwitchRow(
                    "Search button",
                    if (s.homeLayout == HomeLayout.ARC) "In the corner the arc wraps around" else "At the end of the ${if (s.homeLayout == HomeLayout.COLUMN) "column" else "row"}",
                    s.showSearchButton,
                ) { v -> update { it.copy(showSearchButton = v) } }
            }
            if (s.showSearchButton) {
                item {
                    SliderRow("Search button background", s.homeSearchAlpha, 0f..1f, { opacityLabel(it) }) { v ->
                        update { it.copy(homeSearchAlpha = v) }
                    }
                }
                item {
                    SwitchRow(
                        "Search button starts typing",
                        if (s.searchButtonTypes) "Opens the drawer with the keyboard up" else "Just opens the drawer, no keyboard",
                        s.searchButtonTypes,
                    ) { v -> update { it.copy(searchButtonTypes = v) } }
                }
            }
            item { ClickRow("Arrange home", "Drag your home apps and folders into order") { showArrange = true } }

            // ---- Gestures
            item { SectionHeader("Gestures") }
            item {
                GestureRow("Swipe down", s.gestureSwipeDown, s.gestureSwipeDownApp, apps, lockEnabled) { action, app ->
                    update { it.copy(gestureSwipeDown = action, gestureSwipeDownApp = app) }
                }
            }
            item {
                GestureRow("Double-tap", s.gestureDoubleTap, s.gestureDoubleTapApp, apps, lockEnabled) { action, app ->
                    update { it.copy(gestureDoubleTap = action, gestureDoubleTapApp = app) }
                }
            }
            if (s.gestureSwipeDown == GestureAction.LOCK || s.gestureDoubleTap == GestureAction.LOCK) {
                if (!lockEnabled) {
                    item { ClickRow("Open Accessibility settings", "Turn on \u201cMischief Launcher: double-tap to lock\u201d, under Installed apps or Downloaded apps") { LockService.openSettings(context) } }
                    item { RestrictedSettingsRow { LauncherActions.openOwnAppInfo(context) } }
                }
            }
            item {
                Text(
                    "Swipe up always opens your apps, and long-press opens the home menu.",
                    color = Subtle,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }

            // ---- Widgets
            item { SectionHeader("Widgets") }
            items(widgetIds, key = { "widget-$it" }) { id ->
                val info = remember(id) { launcher.widgets.info(id) }
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(info?.loadLabel(context.packageManager) ?: "Widget", color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { launcher.widgets.remove(id) }) { Text("Remove") }
                }
            }
            if (widgetIds.size < com.mischief.launcher.data.WidgetSlot.MAX_WIDGETS) {
                item {
                    ClickRow(
                        "Add a widget",
                        if (widgetIds.isEmpty()) "Widgets sit under the clock. You can also long-press the home screen."
                        else "Up to ${com.mischief.launcher.data.WidgetSlot.MAX_WIDGETS}, stacked under the clock",
                    ) { launcher.widgets.replaceNext(android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID); showWidgetPicker = true }
                }
            }
            if (widgetIds.isNotEmpty()) {
                item {
                    Text(
                        "To size, move or reorder one, long-press it on the home screen.",
                        color = Subtle,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.CLOCK -> {
            // ---- Clock
            item { SectionHeader("Clock") }
            item {
                val arc = s.homeLayout == HomeLayout.ARC
                val options = if (arc) listOf(ClockPlacement.AUTO, ClockPlacement.IN_ARC)
                else listOf(ClockPlacement.AUTO, ClockPlacement.TOP, ClockPlacement.MIDDLE, ClockPlacement.BOTTOM)
                ChoiceRow("Placement", options, effectivePlacement(s), {
                    when (it) {
                        ClockPlacement.AUTO -> if (arc) "Above the arc" else "Away from the apps"
                        ClockPlacement.IN_ARC -> "Inside the arc"
                        ClockPlacement.TOP -> "Top"
                        ClockPlacement.MIDDLE -> "Middle"
                        ClockPlacement.BOTTOM -> "Bottom"
                    }
                }) { v -> update { it.copy(clockPlacement = v) } }
            }
            item {
                Label("Clock font")
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(ClockFont.entries, key = { it.name }) { font ->
                        FontCard(font, selected = font == s.clockFont) { update { it.copy(clockFont = font) } }
                    }
                }
            }
            item { SliderRow("Clock size", s.clockSize, 56f..160f, { "${it.toInt()}" }) { v -> update { it.copy(clockSize = v) } } }
            item {
                ChoiceRow("Clock alignment", ClockAlign.entries, s.clockAlign, {
                    when (it) {
                        ClockAlign.START -> "Left"
                        ClockAlign.CENTER -> "Center"
                        ClockAlign.END -> "Right"
                    }
                }) { v -> update { it.copy(clockAlign = v) } }
            }
            item { SwitchRow("Stacked", "Hours above minutes", s.clockStacked) { v -> update { it.copy(clockStacked = v) } } }
            item {
                ChoiceRow("Time format", ClockFormat.entries, s.clockFormat, {
                    when (it) {
                        ClockFormat.SYSTEM -> "Phone setting"
                        ClockFormat.H12 -> "12-hour"
                        ClockFormat.H24 -> "24-hour"
                    }
                }) { v -> update { it.copy(clockFormat = v) } }
            }
            item { SwitchRow("Date", null, s.showDate) { v -> update { it.copy(showDate = v) } } }
            item { SwitchRow("Battery", null, s.showBattery) { v -> update { it.copy(showBattery = v) } } }
            item { SwitchRow("Next alarm", "When one is coming up", s.showAlarm) { v -> update { it.copy(showAlarm = v) } } }
            if (s.showAlarm) {
                item {
                    ChoiceRow("Show it", listOf(1, 3, 8, 12, 24), s.alarmWithinHours, {
                        if (it == 24) "Within a day" else "${it}h before"
                    }) { v -> update { it.copy(alarmWithinHours = v) } }
                }
                item {
                    SwitchRow("Name the app that set it", "When it isn't your clock app, like \u201c\u00b7 Reminder\u201d", s.alarmShowSource) { v ->
                        update { it.copy(alarmShowSource = v) }
                    }
                }
                item {
                    ClickRow(
                        "Alarms from",
                        if (s.alarmMutedApps.isEmpty()) "All apps" else "${s.alarmMutedApps.size} app${if (s.alarmMutedApps.size == 1) "" else "s"} left out",
                    ) { showAlarmApps = true }
                }
            }

            // ---- Weather and today
            item { SectionHeader("Weather & today") }
            item {
                val where = s.weatherPlace.ifBlank { "where you are" }
                val now = weather?.takeIf { s.showWeather }
                    ?.let { " \u00b7 now ${it.temperature}\u00b0, ${weatherDescription(it.code).lowercase()}, ${it.low}\u2013${it.high}\u00b0" }
                    .orEmpty()
                SwitchRow("Weather", "Next to the date, for $where$now", s.showWeather) { v ->
                    update { it.copy(showWeather = v) }
                    if (!v) launcher.weather.clear()
                    else if (s.weatherLat == NO_COORDINATE && !launcher.weather.hasLocationPermission()) {
                        askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                }
            }
            if (s.showWeather) {
                item {
                    ClickRow("Place", s.weatherPlace.ifBlank { "Where you are (rough location only)" }) { showPlaceDialog = true }
                }
                item {
                    val auto = if (useFahrenheit(TempUnit.AUTO)) "\u00b0F" else "\u00b0C"
                    ChoiceRow("Units", TempUnit.entries, s.tempUnit, { u ->
                        when (u) {
                            TempUnit.AUTO -> "Auto ($auto)"
                            TempUnit.CELSIUS -> "\u00b0C"
                            TempUnit.FAHRENHEIT -> "\u00b0F"
                        }
                    }) { v -> update { it.copy(tempUnit = v) } }
                }
            }
            item {
                SwitchRow(
                    "Now playing",
                    when {
                        !s.showNowPlaying -> "The song or podcast that's playing, with controls, under the clock"
                        notificationAccess -> "Shows under the clock while something plays. Tap it to open the player."
                        else -> "Needs notification access. Tap to turn it on."
                    },
                    s.showNowPlaying,
                ) { v ->
                    update { it.copy(showNowPlaying = v) }
                    if (v && !notificationAccess) LauncherActions.openNotificationAccessSettings(context)
                }
            }
            item {
                SwitchRow("Next event", "What's next on your calendar today, under the clock", s.showNextEvent) { v ->
                    update { it.copy(showNextEvent = v) }
                    if (v && !Agenda.hasPermission(context)) askCalendar.launch(Manifest.permission.READ_CALENDAR)
                }
            }
            item {
                SwitchRow(
                    "Screen time today",
                    if (usageAccess) "Time on your phone since midnight" else "Needs usage access (see Suggestions)",
                    s.showScreenTime,
                ) { v ->
                    update { it.copy(showScreenTime = v) }
                    if (v && !usageAccess) LauncherActions.openUsageAccessSettings(context)
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.DRAWER -> {
            // ---- Drawer
            item { SectionHeader("App drawer") }
            item { SwitchRow("Open the keyboard right away", "Swipe up and start typing", s.openKeyboardInDrawer) { v -> update { it.copy(openKeyboardInDrawer = v) } } }
            item { SwitchRow("Calculator in search", "Type a sum like 12*4 and see the answer; tap it to copy", s.searchCalculator) { v -> update { it.copy(searchCalculator = v) } } }
            item {
                SwitchRow(
                    "Contacts in search",
                    if (s.searchContacts && !ContactSearch.allowed(context)) "Needs contacts permission: tap to allow" else "Find people by name, open them or call. Read on your phone only",
                    s.searchContacts && ContactSearch.allowed(context),
                ) { v ->
                    if (v && !ContactSearch.allowed(context)) contactsPermission.launch(android.Manifest.permission.READ_CONTACTS)
                    else update { it.copy(searchContacts = v) }
                }
            }
            item {
                SliderRow("Search bar background", s.drawerSearchAlpha, 0f..1f, { opacityLabel(it) }) { v ->
                    update { it.copy(drawerSearchAlpha = v) }
                }
            }
            item {
                ChoiceRow("List apps", DrawerView.entries, s.drawerView, { if (it == DrawerView.AZ) "A\u2013Z" else "By category" }) { v ->
                    update { it.copy(drawerView = v) }
                }
            }
            item { SwitchRow("Letter strip", "A to Z along the edge, to jump", s.showLetterStrip) { v -> update { it.copy(showLetterStrip = v) } } }
            if (s.showLetterStrip) {
                item { SliderRow("Letter size", s.letterSize, 0.8f..1.6f, { "${(it * 100).toInt()}%" }) { v -> update { it.copy(letterSize = v) } } }
            }
            item { SliderRow("Text size", s.textScale, 0.85f..1.3f, { "${(it * 100).toInt()}%" }) { v -> update { it.copy(textScale = v) } } }

            // ---- Suggestions
            item { SectionHeader("Suggestions") }
            item {
                SwitchRow(
                    "Suggestions in the drawer",
                    "Most-used apps to add to home, and apps you never open",
                    s.showSuggestions,
                ) { v -> update { it.copy(showSuggestions = v) } }
            }
            item {
                SwitchRow("Quick picks above the search bar", "A row of apps you'll likely open next", s.showQuickRow) { v ->
                    update { it.copy(showQuickRow = v) }
                }
            }
            if (s.showQuickRow) {
                item {
                    SwitchRow(
                        "Time of day",
                        "Quick picks favor what you usually open around now",
                        s.timeAwareSuggestions,
                    ) { v -> update { it.copy(timeAwareSuggestions = v) } }
                }
            }
            item {
                ClickRow(
                    if (usageAccess) "Usage access: on" else "Turn on usage access",
                    if (usageAccess) {
                        "Suggestions use how you use your whole phone. Tap to turn it off."
                    } else {
                        "Lets suggestions use how you use your whole phone, not just this launcher. Stays on your phone."
                    },
                ) { LauncherActions.openUsageAccessSettings(context) }
            }
            if (!usageAccess) {
                item { RestrictedSettingsRow { LauncherActions.openOwnAppInfo(context) } }
            }
            if (state.dismissedSuggestions.isNotEmpty() || state.keptApps.isNotEmpty()) {
                item {
                    val count = state.dismissedSuggestions.size + state.keptApps.size
                    ClickRow("Bring back dismissed apps", "$count app${if (count == 1) "" else "s"} you said no to or chose to keep") {
                        prefs.resetSuggestions()
                    }
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.FOCUS -> {
            // ---- Focus mode
            item { SectionHeader("Focus mode") }
            item {
                SwitchRow(
                    "Focus now",
                    if (focusActive) "On. Distracting apps are hidden." else "Hide distracting apps until you turn it off",
                    focusActive,
                ) { v ->
                    val t = System.currentTimeMillis()
                    update { if (v) it.copy(focusUntil = FOCUS_FOREVER) else focusTurnedOff(it, t) }
                    if (v && state.focusApps.isEmpty()) showFocusApps = true
                }
            }
            item {
                val n = state.focusApps.size
                ClickRow("Distracting apps", if (n == 0) "None yet. Pick the apps focus mode hides." else "$n app${if (n == 1) "" else "s"} hidden during focus") {
                    showFocusApps = true
                }
            }
            item {
                SwitchRow(
                    "On a schedule",
                    if (s.focusScheduled) scheduleLabel(s.focusWindows, is24h)
                    else "Turn on by itself, e.g. during work hours",
                    s.focusScheduled,
                ) { v ->
                    update { it.copy(focusScheduled = v, focusSkipUntil = 0L, focusWindows = it.focusWindows.ifEmpty { listOf(FocusWindow()) }) }
                }
            }
            if (s.focusScheduled) {
                item {
                    Text(
                        "Add as many times as you like: different hours on different days, or more than one stretch in a day.",
                        color = Subtle,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                s.focusWindows.forEachIndexed { index, w ->
                    item(key = "focus-window-$index") {
                        fun change(f: (FocusWindow) -> FocusWindow) = update { st ->
                            st.copy(focusWindows = st.focusWindows.mapIndexed { i, x -> if (i == index) f(x) else x })
                        }
                        FocusWindowCard(
                            window = w,
                            is24h = is24h,
                            onStart = {
                                TimePickerDialog(context, { _, h, m -> change { it.copy(start = h * 60 + m) } }, w.start / 60, w.start % 60, is24h).show()
                            },
                            onEnd = {
                                TimePickerDialog(context, { _, h, m -> change { it.copy(end = h * 60 + m) } }, w.end / 60, w.end % 60, is24h).show()
                            },
                            onDays = { d -> change { it.copy(days = d) } },
                            onRemove = if (s.focusWindows.size > 1) ({
                                update { st -> st.copy(focusWindows = st.focusWindows.filterIndexed { i, _ -> i != index }) }
                            }) else null,
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                        TextButton(onClick = {
                            update { it.copy(focusWindows = it.focusWindows + FocusWindow(WEEKENDS, 10 * 60, 12 * 60)) }
                        }) { Text("+ Add a time") }
                        TextButton(onClick = {
                            update { it.copy(focusWindows = it.focusWindows + FocusWindow(EVERY_DAY, 22 * 60, 7 * 60)) }
                        }) { Text("+ Add bedtime") }
                    }
                }
            }

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.NOTIFICATIONS -> {
            // ---- Notifications
            item { SectionHeader("Notifications") }
            if (!notificationAccess) {
                item {
                    ClickRow("Allow notification access", "For dots on icons and the newest notification under the clock") {
                        LauncherActions.openNotificationAccessSettings(context)
                    }
                }
                item { RestrictedSettingsRow { LauncherActions.openOwnAppInfo(context) } }
            } else {
                item { SwitchRow("Dots on icons", null, s.showNotificationDots) { v -> update { it.copy(showNotificationDots = v) } } }
                item { SwitchRow("Newest notification under the clock", null, s.showNotificationPeek) { v -> update { it.copy(showNotificationPeek = v) } } }
            }

            // ---- Hidden apps
            item { SectionHeader("Hidden apps") }
            item {
                SwitchRow(
                    "Lock hidden apps",
                    if (canLock) "Ask for your fingerprint, face or screen lock before showing them" else "Set a screen lock on your phone first",
                    s.hiddenLock,
                ) { v ->
                    if (v) {
                        if (canLock) { update { it.copy(hiddenLock = true) }; hiddenUnlocked = true }
                        else Toast.makeText(context, "Set a screen lock in your phone's settings first", Toast.LENGTH_SHORT).show()
                    } else {
                        askToUnlock { update { it.copy(hiddenLock = false) } }
                    }
                }
            }
            val hiddenShown = !s.hiddenLock || hiddenUnlocked || !canLock
            if (hiddenApps.isEmpty()) {
                item { Text("None. Long-press an app and pick Hide.", color = Subtle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            } else if (!hiddenShown) {
                item {
                    ClickRow("Show hidden apps", "${hiddenApps.size} app${if (hiddenApps.size == 1) "" else "s"}, locked") { askToUnlock { } }
                }
            }
            if (hiddenShown) items(hiddenApps, key = { it.key }) { app ->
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

                    item { Spacer(Modifier.height(24.dp)) }
                }
                SettingsPage.SYSTEM -> {
            // ---- Screen
            item { SectionHeader("Screen") }
            item {
                val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
                SwitchRow(
                    "Rotate with the phone",
                    if (tablet) "Always on for tablets. Follows your phone's rotation lock" else "Home turns sideways too. Follows your phone's rotation lock",
                    s.turnWithPhone || tablet,
                ) { v -> if (!tablet) update { it.copy(turnWithPhone = v) } }
            }
            item {
                SwitchRow(
                    "Fit wallpaper when sideways",
                    "Show the whole picture instead of a zoomed-in middle. Works for wallpapers set from this launcher",
                    s.fitWallpaperSideways,
                ) { v -> update { it.copy(fitWallpaperSideways = v) } }
            }

            // ---- Home app
            item { SectionHeader("Home app") }
            item {
                ClickRow(
                    "Switch home app",
                    if (isDefault) "Go back to your previous launcher or your phone's own" else "Pick which launcher your home button opens",
                ) { LauncherActions.openHomeSettings(context) }
            }
            item {
                ClickRow("Run first-time setup again", "Pick a look, turn on access, set as home") {
                    prefs.update { it.copy(onboarded = false) }
                    onBack()
                }
            }

            // ---- Crash report
            crash?.let { report ->
                item { SectionHeader("Crash report") }
                item {
                    ClickRow("Share the last crash", report.lineSequence().drop(1).firstOrNull().orEmpty() + " \u2013 send it to whoever builds the launcher") {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                        runCatching { context.startActivity(Intent.createChooser(send, "Share crash report")) }
                    }
                }
                item {
                    ClickRow("Clear crash report", "Remove it once it's been sent") {
                        CrashLog.clear(context)
                        crash = null
                    }
                }
            }

            // ---- Backup
            item { SectionHeader("Backup") }
            item {
                ClickRow("Save a backup", "Your home apps, folders, hidden apps and every setting, as a file") {
                    saveBackup.launch("mischief-launcher-backup-${java.time.LocalDate.now()}.json")
                }
            }
            item {
                ClickRow("Restore a backup", "Replaces your current setup with one from a backup file") {
                    openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }
            }

            // ---- Updates
            item { SectionHeader("Updates") }
            item {
                val status = updateStatusText(updateStatus)
                ClickRow(
                    if (pendingUpdate != null) "Install ${pendingUpdate?.versionName}" else "Check for updates",
                    when {
                        status.isNotEmpty() -> status
                        pendingUpdate != null -> "A newer version is ready"
                        updateStatus == UpdateStatus.UpToDate -> "You have the newest version (${updater.currentVersionName})"
                        else -> "You have ${updater.currentVersionName}. New versions come from GitHub."
                    },
                ) {
                    val info = pendingUpdate
                    if (info != null) installUpdate(info) else scope.launch { updater.check(force = true) }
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
        }
      }
    }

    if (showPlaceDialog) {
        PlaceDialog(
            current = s.weatherPlace,
            onPick = { place ->
                showPlaceDialog = false
                launcher.weather.clear()
                if (place == null) {
                    update { it.copy(weatherPlace = "", weatherLat = NO_COORDINATE, weatherLon = NO_COORDINATE) }
                    if (!launcher.weather.hasLocationPermission()) askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                } else {
                    update { it.copy(weatherPlace = place.name, weatherLat = place.lat, weatherLon = place.lon) }
                }
                scope.launch { launcher.weather.refresh(prefs.state.value.settings, force = true) }
            },
            onDismiss = { showPlaceDialog = false },
        )
    }
    if (showAlarmApps) {
        AlarmAppsDialog(s.alarmMutedApps, onChange = { muted -> update { it.copy(alarmMutedApps = muted) } }) { showAlarmApps = false }
    }
    if (pickingIconPack) {
        IconPackDialog(
            current = s.iconPack,
            onDismiss = { pickingIconPack = false },
            onPick = { pkg ->
                pickingIconPack = false
                prefs.updateSettings { it.copy(iconPack = pkg) }
                // Picking it again re-reads it: a pack edited in Icon Pack Studio has new icons.
                scope.launch {
                    launcher.icons.usePack(pkg, force = true)
                    val n = launcher.icons.packIcons.value
                    if (pkg.isNotBlank() && n == 0) Toast.makeText(context, "No icons in that pack could be read", Toast.LENGTH_LONG).show()
                    else if (n > 0) Toast.makeText(context, "Icon pack on: $n icons", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    if (pastingCode) {
        ThemeCodeDialog(
            onDismiss = { pastingCode = false },
            // Icon packs aren't shared: someone else's look keeps yours.
            onPutOn = { name, look -> pastingCode = false; putOn(name, look.copy(iconPack = s.iconPack), "", null) },
            onKeep = { name, look ->
                pastingCode = false
                prefs.addTheme(name, look.copy(iconPack = s.iconPack))
                Toast.makeText(context, "Added \u201c$name\u201d to your themes", Toast.LENGTH_SHORT).show()
            },
        )
    }
    if (showArrange) {
        val byKey = entries.associateBy { it.key }
        val homeEntries = state.home.mapNotNull { key ->
            if (key.startsWith(FOLDER_PREFIX)) {
                state.folders.find { FOLDER_PREFIX + it.id == key }?.let { f -> HomeEntry.FolderEntry(f, f.apps.mapNotNull { byKey[it] }) }
            } else {
                byKey[key]?.let { HomeEntry.App(it) }
            }
        }
        ArrangeHomeSheet(
            entries = homeEntries,
            settings = s,
            onReorder = prefs::setHomeOrder,
            onRemove = { prefs.toggleHome(it.key) },
            onDismiss = { showArrange = false },
        )
    }
    if (showFocusApps) {
        FocusAppsSheet(
            entries = remember(apps, state.renames) { buildEntries(apps, state.hidden, state.renames) },
            selected = state.focusApps,
            settings = s,
            onToggle = { entry, on -> prefs.setFocusApp(entry.key, on) },
            onDismiss = { showFocusApps = false },
        )
    }
    if (showWidgetPicker) {
        WidgetPickerSheet(
            onDismiss = { showWidgetPicker = false },
            onPick = {
                showWidgetPicker = false
                addWidget(it)
            },
        )
    }
}

/**
 * Your home screen in miniature (laid out at full size, then shrunk) beside a few icons at
 * the exact size home draws them after fitting. Pinned above the list while you scroll.
 */
@Composable
private fun LivePreview(settings: LauncherSettings, entries: List<HomeEntry>) {
    val accent = MaterialTheme.colorScheme.primary
    val second = secondColor(settings, accent)
    val context = LocalContext.current
    // The real home wallpaper when the launcher knows it, else a gradient of its colors.
    var image by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var colors by remember { mutableStateOf(emptyList<Int>()) }
    var resumed by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumed++ }
    val saved by com.mischief.launcher.data.WallpaperSnapshot.version.collectAsState()
    LaunchedEffect(saved, resumed) {
        image = com.mischief.launcher.data.WallpaperSnapshot.load(context)?.asImageBitmap()
        colors = com.mischief.launcher.data.WallpaperSnapshot.colors(context)
    }
    val wallpaper = if (colors.isNotEmpty()) {
        Brush.verticalGradient(colors.map { Color(it) } + Color(0xFF050505))
    } else {
        Brush.verticalGradient(listOf(accent.copy(alpha = 0.45f), second.copy(alpha = 0.25f).compositeOver(Color(0xFF101010)), Color(0xFF050505)))
    }
    Row(
        Modifier.fillMaxWidth().background(Color.Black).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeMiniature(settings, entries, wallpaper, height = 216.dp, wallpaper = image)
        Spacer(Modifier.width(16.dp))
        BoxWithConstraints(Modifier.weight(1f)) {
            val actual = HomeArea.iconSize.takeIf { it > 0f } ?: settings.iconSize
            val gap = 12.dp
            val fit = ((maxWidth + gap) / (actual.dp + gap)).toInt().coerceIn(1, 4)
            Column {
                Text("Actual size", color = Subtle, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    entries.filterIsInstance<HomeEntry.App>().take(fit).forEachIndexed { i, e ->
                        AppIcon(e.entry.app, settings, actual.dp, showDot = i == 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                val shrunk = settings.homeLayout != HomeLayout.ARC && actual < settings.iconSize - 0.5f
                Text(
                    "${actual.toInt()} dp on your home" + if (shrunk) "\nShrunk from ${settings.iconSize.toInt()} so all ${entries.size} fit" else "",
                    color = Color.White,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

/** Second-color choices: the accents plus white, silver, black and two deep tones. */
private val SecondSwatches: List<Int> = (AccentSwatches.map { it.toArgb() } +
    listOf(0xFFFFFFFF, 0xFFB8C4D6, 0xFF1B1F4A, 0xFF3A1C71).map { it.toInt() }).distinct()

/** Backgrounds for a drawer with its own theme: black and dark tints that keep white text readable. */
private val DrawerTints: List<Int> =
    listOf(0xFF000000, 0xFF1E1E1E, 0xFF0A1030, 0xFF1E0A2A, 0xFF06201A, 0xFF2A0610, 0xFF2A1A00).map { it.toInt() }

/** A row of round color swatches; with [auto], a first "Auto" choice that stands for 0. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorRow(colors: List<Int>, selected: Int, auto: Boolean, onPick: (Int) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (auto) {
            Box(
                Modifier
                    .height(36.dp)
                    .border(if (selected == 0) 2.dp else 1.dp, if (selected == 0) Color.White else Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
                    .clickable { onPick(0) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Auto", color = Color.White, fontSize = 14.sp) }
        }
        colors.forEach { c ->
            val color = Color(c)
            Box(
                Modifier
                    .size(36.dp)
                    .background(color, CircleShape)
                    .border(
                        if (c == selected) 2.dp else 1.dp,
                        if (c == selected) MaterialTheme.colorScheme.primary.takeIf { it != color } ?: Color.Gray else Color.White.copy(alpha = 0.2f),
                        CircleShape,
                    )
                    .clickable { onPick(c) }
                    .semantics { contentDescription = colorName(color); this.selected = c == selected },
                contentAlignment = Alignment.Center,
            ) {
                if (c == selected) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Selected",
                        tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** Tick which apps' alarms show under the clock. Android only reports the very next alarm. */
@Composable
private fun AlarmAppsDialog(muted: Set<String>, onChange: (Set<String>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val apps = remember { LauncherActions.alarmApps(context) }
    var off by remember { mutableStateOf(muted) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Alarms from") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Untick an app to keep its alarms off the clock line. Your phone only shares the very next " +
                        "alarm, so while an unticked app's alarm is next, none shows.",
                    fontSize = 13.sp,
                    color = Subtle,
                )
                if (apps.isEmpty()) Text("No clock or calendar apps found.", modifier = Modifier.padding(top = 12.dp))
                apps.forEach { (pkg, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { off = if (pkg in off) off - pkg else off + pkg }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = pkg !in off, onCheckedChange = { on -> off = if (on) off - pkg else off + pkg })
                        Text(label, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onChange(off); onDismiss() }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PresetCard(
    name: String,
    look: LauncherSettings,
    selected: Boolean = false,
    caption: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val accent = Color(look.accent)
    Column(
        Modifier
            .width(104.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF181818))
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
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
                    if (look.accentFromWallpaper) Brush.sweepGradient(AccentSwatches)
                    else Brush.linearGradient(listOf(accent, if (look.accent2 != 0) Color(look.accent2) else accent)),
                    CircleShape,
                ),
            )
            Spacer(Modifier.width(6.dp))
            Text(name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (caption != null) {
            Text(caption, color = Subtle, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** "Column · small icons": what a full look changes besides colors. */
private fun fullLookCaption(look: LauncherSettings, preset: com.mischief.launcher.ui.ThemePreset): String {
    val layout = when (look.homeLayout) { HomeLayout.ARC -> "Arc"; HomeLayout.COLUMN -> "Column"; HomeLayout.ROW -> "Row" }
    val icons = when {
        look.iconSize < 44f -> "small icons"
        look.iconSize > 54f -> "big icons"
        else -> "medium icons"
    }
    return "$layout \u00b7 $icons" + if (preset.wallpaper != null) " \u00b7 wallpaper" else ""
}

/** Which parts tapping a preset or theme puts on. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetPartsRow(parts: Set<LookPart>, onChange: (Set<LookPart>) -> Unit) {
    Column(Modifier.findable("Put on").fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text("Put on", color = Color.White, fontSize = 16.sp)
        Text("What tapping a look below changes. Turn parts off to borrow just the colors, say.", color = Subtle, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            LookPart.entries.forEach { part ->
                FilterChip(
                    selected = part in parts,
                    onClick = { onChange(if (part in parts) parts - part else parts + part) },
                    label = { Text(part.label) },
                )
            }
        }
        if (LookPart.WALLPAPER in parts) {
            Text("Full looks will also set their wallpaper on your home screen.", color = Subtle, fontSize = 13.sp)
        }
    }
}

/** Sends a theme code through the share sheet. */
private fun shareTheme(context: android.content.Context, name: String, look: LauncherSettings) {
    val code = ThemeCode.encode(name, look)
    val text = "My Mischief Launcher theme \u201c$name\u201d. In Customize \u2192 Theme & colors, tap \u201cPaste a theme code\u201d:\n$code"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    runCatching { context.startActivity(Intent.createChooser(send, "Share theme")) }
}

/** Paste a shared code: put it on now, or keep it in your themes. */
@Composable
private fun ThemeCodeDialog(
    onDismiss: () -> Unit,
    onPutOn: (String, LauncherSettings) -> Unit,
    onKeep: (String, LauncherSettings) -> Unit,
) {
    val context = LocalContext.current
    val clip = remember {
        runCatching {
            val cm = context.getSystemService(android.content.ClipboardManager::class.java)
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()?.takeIf { it.contains(ThemeCode.PREFIX) }.orEmpty()
    }
    var text by remember { mutableStateOf(clip) }
    val parsed = remember(text) { ThemeCode.decode(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Paste a theme code") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(ThemeCode.PREFIX + "\u2026") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    when {
                        text.isBlank() -> "Paste the message or code someone sent you."
                        parsed == null -> "That isn't a theme code."
                        else -> "\u201c${parsed.first}\u201d is ready."
                    },
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let { onPutOn(it.first, it.second) } }) { Text("Put on") }
        },
        dismissButton = {
            Row {
                TextButton(enabled = parsed != null, onClick = { parsed?.let { onKeep(it.first, it.second) } }) { Text("Keep") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Your saved looks: tap to put one on, long-press to rename, update or delete; + saves the current look. */
@Composable
private fun SavedThemes(
    state: com.mischief.launcher.data.LauncherState,
    prefs: com.mischief.launcher.data.LauncherPrefs,
    onPutOn: (SavedTheme) -> Unit,
    onShare: (String, LauncherSettings) -> Unit,
) {
    val s = state.settings
    var naming by remember { mutableStateOf<String?>(null) } // "" = new theme, else id to rename
    var editing by remember { mutableStateOf<SavedTheme?>(null) }
    val active = state.themes.find { it.id == state.activeTheme }
    Column(Modifier.findable("Your themes")) {
        Label("Your themes")
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(state.themes, key = { it.id }) { theme ->
                PresetCard(
                    theme.name,
                    theme.look,
                    selected = theme.id == state.activeTheme,
                    onLongClick = { editing = theme },
                ) { onPutOn(theme) }
            }
            item {
                Column(
                    Modifier
                        .width(104.dp)
                        .height(100.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
                        .clickable { naming = "" }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
                    Text("Save this look", color = Color.White, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
        Text(
            when {
                state.themes.isEmpty() -> "Set colors, icons, clock and layout how you like, then save them as a theme to come back to."
                active != null && !s.sameLookAs(active.look) -> "You've changed \u201c${active.name}\u201d since saving it."
                active != null -> "Wearing \u201c${active.name}\u201d. Change anything, then save it again. Long-press a theme for more."
                else -> "Tap one to put it on. Long-press to rename, update or delete."
            },
            color = Subtle,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
        )
        if (active != null && !s.sameLookAs(active.look)) {
            Row(Modifier.padding(horizontal = 12.dp)) {
                TextButton(onClick = { prefs.updateTheme(active.id) }) { Text("Save changes to \u201c${active.name}\u201d") }
                TextButton(onClick = { naming = "" }) { Text("Save as new") }
            }
        }
    }

    naming?.let { id ->
        val old = state.themes.find { it.id == id }
        ThemeNameDialog(
            title = if (old == null) "Save this look" else "Rename theme",
            initial = old?.name ?: "My theme ${state.themes.size + 1}",
            onDone = { name -> if (old == null) prefs.saveTheme(name) else prefs.renameTheme(old.id, name) },
            onDismiss = { naming = null },
        )
    }
    editing?.let { theme ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(theme.name) },
            text = {
                Column {
                    listOf(
                        "Put it on" to { onPutOn(theme) },
                        "Share" to { onShare(theme.name, theme.look) },
                        "Save the current look into it" to { prefs.updateTheme(theme.id) },
                        "Rename" to { naming = theme.id },
                        "Delete" to { prefs.deleteTheme(theme.id) },
                    ).forEach { (label, action) ->
                        Text(
                            label,
                            color = if (label == "Delete") MaterialTheme.colorScheme.error else Color.Unspecified,
                            fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().clickable { editing = null; action() }.padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun ThemeNameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.material3.OutlinedTextField(value = text, onValueChange = { text = it.take(30) }, singleLine = true, label = { Text("Name") })
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onDone(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
            Swatch(Brush.linearGradient(listOf(c, c)), name = colorName(c), light = c.luminance() > 0.5f, selected = !fromWallpaper && c.toArgb() == selected) { onPick(c) }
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

/** A plain name for a swatch, for TalkBack. */
private fun colorName(c: Color): String {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    val (hue, saturation, value) = hsv
    if (value < 0.15f) return "Black"
    if (saturation < 0.12f) return if (value > 0.9f) "White" else "Gray"
    val name = when (hue) {
        in 15f..<45f -> "Orange"
        in 45f..<70f -> "Yellow"
        in 70f..<165f -> "Green"
        in 165f..<195f -> "Teal"
        in 195f..<255f -> "Blue"
        in 255f..<290f -> "Purple"
        in 290f..<345f -> "Pink"
        else -> "Red"
    }
    return if (value < 0.6f) "Dark ${name.lowercase()}" else if (saturation < 0.45f) "Light ${name.lowercase()}" else name
}

@Composable
private fun Swatch(brush: Brush, name: String, light: Boolean = true, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .background(brush, CircleShape)
            // A thin ring always, so black and gray swatches show on the black page.
            .border(if (selected) 2.dp else 1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = name; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = "Selected",
                tint = if (light) Color.Black.copy(alpha = 0.7f) else Color.White,
                modifier = Modifier.size(18.dp),
            )
        }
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

/** Seven day chips, Monday first. */
@OptIn(ExperimentalLayoutApi::class)
/** One stretch of the focus schedule: its times, its days, and a way to remove it. */
@Composable
private fun FocusWindowCard(
    window: FocusWindow,
    is24h: Boolean,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onDays: (Int) -> Unit,
    onRemove: (() -> Unit)?,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .background(Color(0xFF151515), RoundedCornerShape(18.dp))
            .padding(vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClick = onStart).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Starts", color = Subtle, fontSize = 13.sp)
                Text(minutesLabel(window.start, is24h), color = Color.White, fontSize = 20.sp)
            }
            Column(Modifier.weight(1f).clickable(onClick = onEnd).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(if (window.end <= window.start) "Ends (next day)" else "Ends", color = Subtle, fontSize = 13.sp)
                Text(minutesLabel(window.end, is24h), color = Color.White, fontSize = 20.sp)
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, contentDescription = "Remove this time", tint = Subtle) }
            }
        }
        DayToggles(window.days, onDays)
    }
}

/** Seven round day buttons on one line, Monday first. */
@Composable
private fun DayToggles(days: Int, onChange: (Int) -> Unit) {
    val names = listOf("M", "T", "W", "T", "F", "S", "S")
    val full = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        names.forEachIndexed { i, name ->
            val bit = 1 shl i
            val on = days and bit != 0
            Box(
                Modifier
                    .size(36.dp)
                    .background(if (on) accent else Color.Transparent, CircleShape)
                    .border(1.dp, if (on) accent else Color.White.copy(alpha = 0.3f), CircleShape)
                    .clickable { onChange(days xor bit) }
                    .semantics { contentDescription = full[i] + if (on) ", on" else ", off" },
                contentAlignment = Alignment.Center,
            ) {
                Text(name, color = if (on) MaterialTheme.colorScheme.onPrimary else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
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
        modifier = Modifier.findable(text).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 4.dp),
    )
}

@Composable
private fun Label(text: String) {
    Text(text, color = Color.White, fontSize = 16.sp, modifier = Modifier.findable(text).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 8.dp))
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.findable(title).fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** One home gesture: pick what it does; "Open an app" then asks which app. */
@Composable
private fun GestureRow(
    title: String,
    action: GestureAction,
    appKey: String,
    apps: List<com.mischief.launcher.data.AppInfo>,
    lockEnabled: Boolean,
    onChange: (GestureAction, String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    val actions = GestureAction.entries.filter { it != GestureAction.LOCK || LockService.supported }
    ChoiceRow(title, actions, action, { it.label }) { picked ->
        if (picked == GestureAction.APP && appKey.isBlank()) picking = true
        onChange(picked, appKey)
    }
    when (action) {
        GestureAction.APP -> {
            val name = apps.find { it.key == appKey }?.label
            ClickRow("$title opens", name ?: "Pick an app") { picking = true }
        }
        GestureAction.LOCK -> if (!lockEnabled) {
            Text(
                "Locking needs one more step: the Accessibility switch below.",
                color = Subtle,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        else -> Unit
    }
    if (picking) {
        AppPickDialog(apps, onDismiss = { picking = false }) { app ->
            picking = false
            onChange(GestureAction.APP, app.key)
        }
    }
}

/** A searchable list of apps to pick one from. */
/** Installed icon packs, plus "none" and a link to find more. */
@Composable
private fun IconPackDialog(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val context = LocalContext.current
    var packs by remember { mutableStateOf<List<com.mischief.launcher.data.IconPackInfo>?>(null) }
    LaunchedEffect(Unit) {
        packs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.mischief.launcher.data.IconPacks.installed(context) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Icon pack") },
        text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item { PackChoice("The apps' own icons", current.isBlank()) { onPick("") } }
                val list = packs
                if (list == null) {
                    item { Text("Looking for icon packs\u2026", color = Subtle, modifier = Modifier.padding(vertical = 10.dp)) }
                } else {
                    items(list, key = { it.packageName }) { pack ->
                        PackChoice(pack.label, pack.packageName == current, pack.packageName) { onPick(pack.packageName) }
                    }
                    if (list.isEmpty()) item {
                        Text("No icon packs installed. Most packs for Nova, ADW or Lawnchair work here.", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                    }
                }
                item {
                    Text(
                        "Find icon packs",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().clickable {
                            val market = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=icon%20pack")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(market) }.onFailure {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/search?q=icon%20pack&c=apps")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }
                        }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun PackChoice(label: String, selected: Boolean, packageName: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(start = 6.dp)) {
            Text(label, fontSize = 16.sp)
            // Two packs can share a name (an exported pack and the app that made it).
            if (packageName != null) Text(packageName, fontSize = 12.sp, color = Subtle)
        }
    }
}

@Composable
private fun AppPickDialog(
    apps: List<com.mischief.launcher.data.AppInfo>,
    onDismiss: () -> Unit,
    onPick: (com.mischief.launcher.data.AppInfo) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val shown = remember(apps, query) {
        apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick an app") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search") },
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(shown, key = { it.key }) { app ->
                        Text(
                            app.label + if (app.isWorkProfile) " (work)" else "",
                            fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(app) }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ClickRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(Modifier.findable(title).fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        if (subtitle != null) Text(subtitle, color = Subtle, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(Modifier.findable(title).fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}

private fun opacityLabel(alpha: Float): String = when {
    alpha < 0.02f -> "Clear"
    alpha > 0.98f -> "Solid"
    else -> "${(alpha * 100).roundToInt()}%"
}

/** Pages where the home preview stays pinned at the top. */
private val PreviewPages = setOf(SettingsPage.THEME, SettingsPage.WALLPAPER, SettingsPage.ICONS, SettingsPage.HOME, SettingsPage.CLOCK)

/** The groups of settings, each on its own page. */
private enum class SettingsPage(val title: String) {
    THEME("Theme & colors"),
    WALLPAPER("Wallpaper"),
    ICONS("Icons"),
    HOME("Home layout"),
    CLOCK("Clock & today"),
    DRAWER("App drawer & search"),
    FOCUS("Focus mode"),
    NOTIFICATIONS("Notifications & hidden apps"),
    SYSTEM("Home app, backup & updates"),
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp)
            Text(subtitle, color = Subtle, fontSize = 13.sp, maxLines = 2)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Subtle)
    }
}

/**
 * Under the icon size: how many icons fit in one row or column at that size, what your
 * home apps actually show at, and sizes at which they (and one or two more) fit cleanly.
 * Measured from the home screen itself.
 */
/**
 * The icon size slider for a row or column, with a mark at each size where a given number of
 * icons fits with no scrolling ("5" sits at the biggest size five fit). Tap a mark to snap to it.
 * Your own count is highlighted, and the line under it says what you'll get.
 */
@Composable
private fun IconSizeGuide(homeCount: Int, hasSearch: Boolean, vertical: Boolean, current: Float, shrink: Boolean, onPick: (Float) -> Unit) {
    val configuration = LocalConfiguration.current
    val accent = MaterialTheme.colorScheme.primary
    val measured = if (vertical) HomeArea.columnLength else HomeArea.rowLength
    val available = when {
        vertical && measured > 0f -> measured
        vertical -> configuration.screenHeightDp * 0.55f
        measured > 0f -> min(measured, configuration.screenWidthDp - 20f)
        else -> configuration.screenWidthDp - 20f
    }
    val line = if (vertical) "column" else "row"
    val min = IconFit.SLIDER_MIN
    val max = IconFit.SLIDER_MAX
    var size by remember(current) { mutableFloatStateOf(current) }
    val fitAtSize = IconFit.wholeIcons(hasSearch, available, size)
    val showing = IconFit.visibleApps(homeCount, hasSearch, available, size)
    val mySlots = IconFit.slots(homeCount, hasSearch)
    val marks = IconFit.marks(hasSearch, available)

    Column(Modifier.findable("Icon size").fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row {
            Text("Icon size", color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("${size.roundToInt()} dp", color = Subtle, fontSize = 14.sp)
        }
        Slider(value = size, onValueChange = { size = it; onPick(it) }, valueRange = min..max)
        // The marks line up under the slider's track.
        BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)) {
            // Material's slider keeps half its 4 dp thumb inside each end of the track.
            val inset = 2.dp
            val track = maxWidth - inset * 2
            marks.forEach { (count, at) ->
                val mine = count == mySlots
                val fitsNow = size <= at + 0.5f
                val x = inset + track * ((at - min) / (max - min)) - 14.dp
                Column(
                    Modifier
                        .offset(x = x)
                        .width(28.dp)
                        .clickable { size = at; onPick(at) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.width(2.dp).height(8.dp).background(if (fitsNow) accent else Color.White.copy(alpha = 0.3f)))
                    Text(
                        "$count",
                        color = if (mine) accent else if (fitsNow) Color.White else Subtle,
                        fontSize = if (mine) 15.sp else 13.sp,
                        fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Text(
            "Numbers show how many slots fit in one $line with no scrolling, at up to that size. " +
                (if (hasSearch) "The search button takes one. " else "") +
                "They're odd so one icon sits in the middle.",
            color = Subtle,
            fontSize = 12.sp,
        )
        Text(
            "At ${size.roundToInt()} dp, $fitAtSize " + (if (fitAtSize == 1) "app fits" else "apps fit") +
                if (hasSearch) " next to search." else ".",
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        val shown = IconFit.fitSize(homeCount, hasSearch, available, size)
        Text(
            when {
                homeCount == 0 -> "Add apps to home to see how they fit."
                homeCount <= fitAtSize -> "All $homeCount of your home apps fit."
                shrink -> "You have $homeCount, so they shrink to ${shown.roundToInt()} dp to all fit."
                else -> "You have $homeCount: $showing show at a time" +
                    (if (showing < fitAtSize) " (${IconFit.slots(showing, hasSearch)} slots, so one sits in the middle)" else "") +
                    ", swipe the $line for the other ${homeCount - showing}."
            },
            color = Subtle,
            fontSize = 13.sp,
        )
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
    Column(Modifier.findable(title).fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row {
            Text(title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(format(current), color = Subtle, fontSize = 14.sp)
        }
        Slider(value = current, onValueChange = { current = it; onDone(it) }, valueRange = range)
    }
}

/**
 * Where the home-screen apps go: tap a spot on a little phone. The arc only takes corners; a
 * row can use as many spots as you like, and spots next to each other join up.
 */
@Composable
private fun PositionPicker(settings: LauncherSettings, onPick: (HAnchor, VAnchor) -> Unit) {
    val layout = settings.homeLayout
    val accent = MaterialTheme.colorScheme.primary
    val row = layout == HomeLayout.ROW
    val picked = if (row) settings.rowCells else setOf(cellIndex(settings.appsH, settings.appsV))
    Row(
        Modifier.findable("Position").fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Position", color = Color.White, fontSize = 16.sp)
            Text(
                if (picked.size == 1) positionLabel(settings.appsH, settings.appsV) else rowSections(picked).joinToString("\n") { it.label },
                color = Subtle,
                fontSize = 13.sp,
            )
            Text(
                when (layout) {
                    HomeLayout.ARC -> "Tap a corner"
                    HomeLayout.COLUMN -> "Tap where your apps should sit"
                    HomeLayout.ROW -> "Tap every spot you want apps in, and again to take one off. Spots side by side join into one row."
                },
                color = Subtle,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        Column(
            Modifier
                .size(width = 132.dp, height = 216.dp)
                .border(1.5.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
                .padding(6.dp),
        ) {
            VAnchor.entries.forEach { vv ->
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    HAnchor.entries.forEach { hh ->
                        val allowed = layout != HomeLayout.ARC || (hh != HAnchor.CENTER && vv != VAnchor.CENTER)
                        val selected = cellIndex(hh, vv) in picked
                        // Joined spots touch, so three across reads as one row.
                        fun joined(c: Int) = row && selected && c in 0..2 && cellIndex(HAnchor.entries[c], vv) in picked
                        val left = if (joined(hh.ordinal - 1)) 0.dp else 10.dp
                        val right = if (joined(hh.ordinal + 1)) 0.dp else 10.dp
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(
                                    start = if (left == 0.dp) 0.dp else 2.dp,
                                    end = if (right == 0.dp) 0.dp else 2.dp,
                                    top = 2.dp,
                                    bottom = 2.dp,
                                )
                                .clip(RoundedCornerShape(topStart = left, bottomStart = left, topEnd = right, bottomEnd = right))
                                .background(if (selected) accent.copy(alpha = 0.25f) else Color.Transparent)
                                .then(
                                    if (allowed) {
                                        Modifier
                                            .clickable { onPick(hh, vv) }
                                            .semantics {
                                                contentDescription = positionLabel(hh, vv)
                                                this.selected = selected
                                            }
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (allowed) LayoutGlyph(layout, hh, vv, if (selected) accent else Color.White.copy(alpha = 0.35f))
                        }
                    }
                }
            }
        }
    }
}

/** How many apps sit in each section of the row: shared out by room, or a number you set. */
@Composable
private fun SectionAppsRow(plan: RowPlan, chosen: Map<Int, Int>, total: Int, onChange: (Int, Int?) -> Unit) {
    Column(Modifier.findable("Apps in each section").fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Text("Apps in each section", color = Color.White, fontSize = 16.sp)
        Text(
            "They fill up in the order of Arrange home, starting at the bottom." +
                if (total < plan.sections.size) " Add more home apps to fill every section." else "",
            color = Subtle,
            fontSize = 13.sp,
        )
        plan.sections.forEach { p ->
            val id = p.section.id
            val fixed = chosen[id]
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.section.label, color = Color.White, fontSize = 15.sp)
                    Text(
                        (if (fixed == null) "Automatic" else "Set by you") + if (p.scrolls) " \u00b7 scrolls" else "",
                        color = Subtle,
                        fontSize = 13.sp,
                    )
                }
                if (fixed != null) TextButton(onClick = { onChange(id, null) }) { Text("Auto") }
                StepButton("\u2212", "Fewer apps, ${p.section.label}", p.count > 1) { onChange(id, p.count - 1) }
                Text("${p.count}", color = Color.White, fontSize = 16.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(32.dp))
                StepButton("+", "More apps, ${p.section.label}", p.count in 1..<total - plan.sections.size + 1) { onChange(id, p.count + 1) }
            }
        }
    }
}

@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = description }) {
        Text(sign, color = Color.White.copy(alpha = if (enabled) 1f else 0.3f), fontSize = 22.sp)
    }
}

/** Three dots in the shape of the layout: a column, a row, or a curve around the corner. */
@Composable
private fun LayoutGlyph(layout: HomeLayout, h: HAnchor, v: VAnchor, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val r = 2.6.dp.toPx()
        val w = size.width
        val points = when (layout) {
            HomeLayout.COLUMN -> listOf(0.15f, 0.5f, 0.85f).map { Offset(w / 2, w * it) }
            HomeLayout.ROW -> listOf(0.15f, 0.5f, 0.85f).map { Offset(w * it, w / 2) }
            HomeLayout.ARC -> listOf(100f, 135f, 170f).map { deg ->
                val a = Math.toRadians(deg.toDouble())
                val x = w + w * 0.8f * Math.cos(a).toFloat()
                val y = w - w * 0.8f * Math.sin(a).toFloat()
                Offset(if (h == HAnchor.LEFT) w - x else x, if (v == VAnchor.TOP) w - y else y)
            }
        }
        points.forEach { drawCircle(color, r, it) }
    }
}

private fun positionLabel(h: HAnchor, v: VAnchor): String {
    if (h == HAnchor.CENTER && v == VAnchor.CENTER) return "Center"
    val vertical = when (v) {
        VAnchor.TOP -> "Top"
        VAnchor.CENTER -> "Middle"
        VAnchor.BOTTOM -> "Bottom"
    }
    val horizontal = when (h) {
        HAnchor.LEFT -> "left"
        HAnchor.CENTER -> "center"
        HAnchor.RIGHT -> "right"
    }
    return "$vertical $horizontal"
}

/** Android hides some switches from apps installed from a file until you allow it. */
@Composable
private fun RestrictedSettingsRow(onClick: () -> Unit) {
    ClickRow(
        "Switch greyed out?",
        "Open the app page, tap \u22ee in the corner, choose \u201cAllow restricted settings\u201d and confirm. Then try again.",
        onClick,
    )
}

/**
 * A wallpaper that changes by itself: random photos from a folder (a gallery album; new photos
 * added to it join in) or from photos you picked, every hour up to every month, on the home
 * screen, the lock screen, or both.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun RotationSettings(s: LauncherSettings, update: ((LauncherSettings) -> LauncherSettings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showCustom by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf<Int?>(null) }
    var refresh by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(s.rotateSource, s.rotateAlbumId, s.rotatePicked, refresh) {
        count = WallpaperRotator.photosFor(context, s).size
    }
    LaunchedEffect(s.rotateOn, s.rotateEveryHours) { WallpaperRotator.schedule(context, s) }

    fun changeNow(reset: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            if (reset) WallpaperRotator.reset(context)
            val ok = WallpaperRotator.rotateIfDue(context, force = true)
            refresh++
            busy = false
            Toast.makeText(context, if (ok) "New wallpaper set" else "No photos to use yet", Toast.LENGTH_SHORT).show()
        }
    }

    // A folder through Android's own file picker: no photo permission needed.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = WallpaperRotator.folderName(context, uri)
        update { it.copy(rotateSource = RotationSource.ALBUM, rotateAlbumId = uri.toString(), rotateAlbumName = name, rotateOn = true) }
        changeNow(reset = true)
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // Keep access after the picker closes, so the schedule can open them later.
        uris.forEach { uri ->
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        update { it.copy(rotateSource = RotationSource.PICKED, rotatePicked = (it.rotatePicked + uris.map { u -> u.toString() }).distinct(), rotateOn = true) }
        changeNow(reset = true)
    }

    SwitchRow(
        "Rotate wallpaper",
        "A random photo from an album, changing on its own. No repeats until every photo has had a turn.",
        s.rotateOn,
    ) { on ->
        update { it.copy(rotateOn = on) }
        if (on) {
            val ready = when (s.rotateSource) {
                RotationSource.ALBUM -> s.rotateAlbumId.isNotEmpty()
                RotationSource.PICKED -> s.rotatePicked.isNotEmpty()
            }
            if (ready) changeNow() else if (s.rotateSource == RotationSource.ALBUM) pickFolder.launch(null)
        }
    }
    if (!s.rotateOn) return

    ChoiceRow("Photos from", RotationSource.entries, s.rotateSource, {
        when (it) {
            RotationSource.ALBUM -> "Gallery album"
            RotationSource.PICKED -> "Photos I pick"
        }
    }) { v -> update { it.copy(rotateSource = v) } }

    when (s.rotateSource) {
        RotationSource.ALBUM -> {
            NavRow(
                if (s.rotateAlbumName.isEmpty()) "Choose an album folder" else s.rotateAlbumName,
                when {
                    s.rotateAlbumId.isEmpty() ->
                        "Make an album called \"$SUGGESTED_ALBUM\" in your gallery app, then pick its folder (usually under Pictures or DCIM)"
                    count == null -> "Counting photos\u2026"
                    count == 0 -> "No photos in this folder yet. Tap to choose another."
                    else -> "$count photos \u00b7 new ones you add join the rotation. Tap to change."
                },
            ) { pickFolder.launch(null) }
        }
        RotationSource.PICKED -> {
            NavRow(
                "Add photos",
                (if (s.rotatePicked.isEmpty()) "None yet. " else "${s.rotatePicked.size} picked. ") +
                    "Your phone's photo picker includes Google Photos albums.",
            ) { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            if (s.rotatePicked.isNotEmpty()) {
                NavRow("Clear picked photos", "Start over with a new set") {
                    update { it.copy(rotatePicked = emptyList()) }
                    WallpaperRotator.reset(context)
                }
            }
        }
    }

    val custom = s.rotateEveryHours !in RotationIntervals
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).findable("Change every")) {
        Text("Change every", color = Color.White, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            RotationIntervals.forEach { h ->
                FilterChip(
                    selected = h == s.rotateEveryHours,
                    onClick = { update { it.copy(rotateEveryHours = h) } },
                    label = { Text(intervalLabel(h).removePrefix("Every ")) },
                )
            }
            FilterChip(
                selected = custom,
                onClick = { showCustom = true },
                label = { Text(if (custom) intervalLabel(s.rotateEveryHours) else "Custom\u2026") },
            )
        }
    }
    ScreenTargets("Rotates on", s.rotateHome, s.rotateLock, s.rotatePaired) { home, lock, paired ->
        update { it.copy(rotateHome = home, rotateLock = lock, rotatePaired = paired) }
    }
    val next = remember(s.rotateEveryHours, refresh, s.rotateOn) { WallpaperRotator.nextChange(context, s) }
    NavRow(
        if (busy) "Changing\u2026" else "Next photo now",
        "Otherwise next change " + java.text.SimpleDateFormat("EEE h:mm a", java.util.Locale.getDefault()).format(java.util.Date(next)),
    ) { changeNow() }

    if (showCustom) {
        CustomIntervalDialog(s.rotateEveryHours, onPick = { h -> update { it.copy(rotateEveryHours = h) } }) { showCustom = false }
    }
}

/**
 * Home screen and lock screen, each on or off, and when both are on, whether they share
 * one photo. At least one stays on.
 */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun ScreenTargets(title: String, home: Boolean, lock: Boolean, paired: Boolean, onChange: (Boolean, Boolean, Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).findable(title)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            FilterChip(selected = home, onClick = { if (lock || !home) onChange(!home, lock, paired) }, label = { Text("Home screen") })
            FilterChip(selected = lock, onClick = { if (home || !lock) onChange(home, !lock, paired) }, label = { Text("Lock screen") })
        }
        if (home && lock) {
            Row(
                Modifier.fillMaxWidth().clickable { onChange(home, lock, !paired) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = paired, onCheckedChange = { onChange(home, lock, it) })
                Text(if (paired) "Same photo on both" else "Same photo on both (now each gets its own)", color = Subtle, fontSize = 14.sp)
            }
        }
    }
}

/** Any interval: a number of hours or days. */
@Composable
private fun CustomIntervalDialog(hours: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var inDays by remember { mutableStateOf(hours % 24 == 0) }
    var text by remember { mutableStateOf((if (hours % 24 == 0) hours / 24 else hours).toString()) }
    val n = text.toIntOrNull()?.takeIf { it > 0 }
    val total = n?.let { if (inDays) it * 24 else it }?.takeIf { it in 1..24 * 365 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change every…") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    FilterChip(selected = !inDays, onClick = { inDays = false }, label = { Text("Hours") })
                    FilterChip(selected = inDays, onClick = { inDays = true }, label = { Text("Days") })
                }
                Text(total?.let { intervalLabel(it) } ?: "Up to a year", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(enabled = total != null, onClick = { total?.let(onPick); onDismiss() }) { Text("Set") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A tappable line with a title and a smaller line under it. */
@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.findable(title).fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp)
        Text(subtitle, color = Subtle, fontSize = 13.sp)
    }
}


/** Where "Find a setting" is headed: the setting's title to scroll to and flash. */
private class FindState {
    var target by mutableStateOf<String?>(null)
    var found by mutableStateOf(false)
    /** The switch to show instead, if [target] is hidden until it's turned on. */
    var under: String? = null
}

private val LocalFind = androidx.compose.runtime.staticCompositionLocalOf<FindState?> { null }

/** Marks a setting so "Find a setting" can scroll to it and flash it once. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.findable(title: String): Modifier {
    val find = LocalFind.current
    if (find == null || find.target != title) return this
    val requester = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(title) {
        find.found = true
        kotlinx.coroutines.delay(80)
        requester.bringIntoView()
        flash.animateTo(1f, androidx.compose.animation.core.tween(220))
        kotlinx.coroutines.delay(700)
        flash.animateTo(0f, androidx.compose.animation.core.tween(1200))
        if (find.target == title) find.target = null
    }
    val color = MaterialTheme.colorScheme.primary
    return this
        .bringIntoViewRequester(requester)
        .drawBehind { drawRect(color.copy(alpha = 0.25f * flash.value)) }
}

/**
 * One searchable setting: its title as shown, the page it's on, other words for it, and the
 * switch it sits [under] when it only shows once that's on.
 */
private data class SettingEntry(val title: String, val page: SettingsPage, val also: String = "", val under: String? = null)

private fun findSettings(query: String): List<SettingEntry> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return SettingIndex.filter { e ->
        val hay = (e.title + " " + e.also + " " + e.page.title).lowercase()
        words.all { it in hay }
    }.sortedBy { e -> if (e.title.lowercase().startsWith(words.first())) 0 else 1 }.take(30)
}

/** Every setting "Find a setting" knows, by the title it shows. */
private val SettingIndex: List<SettingEntry> = listOf(
    SettingEntry("Theme", SettingsPage.THEME, ""),
    SettingEntry("Accent color", SettingsPage.THEME, "primary colour"),
    SettingEntry("Second color", SettingsPage.THEME, "secondary two tone colour"),
    SettingEntry("App drawer colors", SettingsPage.THEME, ""),
    SettingEntry("Drawer theme", SettingsPage.THEME, "drawer colors own"),
    SettingEntry("Drawer accent", SettingsPage.THEME, ""),
    SettingEntry("Background", SettingsPage.THEME, ""),
    SettingEntry("Background strength", SettingsPage.THEME, "dim drawer"),
    SettingEntry("Wallpaper", SettingsPage.WALLPAPER, ""),
    SettingEntry("Wallpapers to match", SettingsPage.WALLPAPER, "background drawn"),
    SettingEntry("Choose your own", SettingsPage.WALLPAPER, "photo background"),
    SettingEntry("Icons", SettingsPage.ICONS, ""),
    SettingEntry("Icon color", SettingsPage.ICONS, ""),
    SettingEntry("Icon shape", SettingsPage.ICONS, ""),
    SettingEntry("Glow", SettingsPage.ICONS, "halo"),
    SettingEntry("Glow strength", SettingsPage.ICONS, "intensity halo brightness", under = "Glow"),
    SettingEntry("Icon plate", SettingsPage.ICONS, "background behind icon white black glass"),
    SettingEntry("Icon size", SettingsPage.ICONS, ""),
    SettingEntry("Shrink to fit", SettingsPage.ICONS, ""),
    SettingEntry("Home layout", SettingsPage.HOME, ""),
    SettingEntry("Layout", SettingsPage.HOME, ""),
    SettingEntry("Arc size", SettingsPage.HOME, ""),
    SettingEntry("Arc line", SettingsPage.HOME, ""),
    SettingEntry("Search button", SettingsPage.HOME, "magnifier"),
    SettingEntry("Search button background", SettingsPage.HOME, ""),
    SettingEntry("Search button starts typing", SettingsPage.HOME, ""),
    SettingEntry("Arrange home", SettingsPage.HOME, ""),
    SettingEntry("Gestures", SettingsPage.HOME, "gesture swipe double tap"),
    SettingEntry("Swipe down", SettingsPage.HOME, "gesture notifications quick settings"),
    SettingEntry("Double-tap", SettingsPage.HOME, "gesture lock screen off double tap to lock"),
    SettingEntry("Open Accessibility settings", SettingsPage.HOME, ""),
    SettingEntry("Widgets", SettingsPage.HOME, "widget"),
    SettingEntry("Add a widget", SettingsPage.HOME, "widget size move resize"),
    SettingEntry("Clock", SettingsPage.CLOCK, ""),
    SettingEntry("Placement", SettingsPage.CLOCK, "clock position top middle bottom arc"),
    SettingEntry("Clock font", SettingsPage.CLOCK, ""),
    SettingEntry("Clock size", SettingsPage.CLOCK, ""),
    SettingEntry("Now playing", SettingsPage.CLOCK, "music media player song podcast controls"),
    SettingEntry("Clock alignment", SettingsPage.CLOCK, ""),
    SettingEntry("Stacked", SettingsPage.CLOCK, ""),
    SettingEntry("Time format", SettingsPage.CLOCK, ""),
    SettingEntry("Date", SettingsPage.CLOCK, ""),
    SettingEntry("Battery", SettingsPage.CLOCK, ""),
    SettingEntry("Next alarm", SettingsPage.CLOCK, ""),
    SettingEntry("Show it", SettingsPage.CLOCK, ""),
    SettingEntry("Name the app that set it", SettingsPage.CLOCK, ""),
    SettingEntry("Alarms from", SettingsPage.CLOCK, ""),
    SettingEntry("Weather & today", SettingsPage.CLOCK, ""),
    SettingEntry("Weather", SettingsPage.CLOCK, "temperature"),
    SettingEntry("Place", SettingsPage.CLOCK, ""),
    SettingEntry("Units", SettingsPage.CLOCK, ""),
    SettingEntry("Next event", SettingsPage.CLOCK, "calendar agenda"),
    SettingEntry("Screen time today", SettingsPage.CLOCK, ""),
    SettingEntry("App drawer", SettingsPage.DRAWER, ""),
    SettingEntry("Open the keyboard right away", SettingsPage.DRAWER, "typing"),
    SettingEntry("Search bar background", SettingsPage.DRAWER, ""),
    SettingEntry("List apps", SettingsPage.DRAWER, ""),
    SettingEntry("Letter strip", SettingsPage.DRAWER, "alphabet a-z scroller"),
    SettingEntry("Letter size", SettingsPage.DRAWER, ""),
    SettingEntry("Text size", SettingsPage.DRAWER, ""),
    SettingEntry("Suggestions", SettingsPage.DRAWER, ""),
    SettingEntry("Suggestions in the drawer", SettingsPage.DRAWER, ""),
    SettingEntry("Quick picks above the search bar", SettingsPage.DRAWER, ""),
    SettingEntry("Time of day", SettingsPage.DRAWER, ""),
    SettingEntry("Bring back dismissed apps", SettingsPage.DRAWER, ""),
    SettingEntry("Focus mode", SettingsPage.FOCUS, ""),
    SettingEntry("Focus now", SettingsPage.FOCUS, ""),
    SettingEntry("Distracting apps", SettingsPage.FOCUS, ""),
    SettingEntry("On a schedule", SettingsPage.FOCUS, ""),
    SettingEntry("Notifications", SettingsPage.NOTIFICATIONS, ""),
    SettingEntry("Allow notification access", SettingsPage.NOTIFICATIONS, ""),
    SettingEntry("Dots on icons", SettingsPage.NOTIFICATIONS, ""),
    SettingEntry("Newest notification under the clock", SettingsPage.NOTIFICATIONS, ""),
    SettingEntry("Hidden apps", SettingsPage.NOTIFICATIONS, ""),
    SettingEntry("Calculator in search", SettingsPage.DRAWER, "math sum"),
    SettingEntry("Contacts in search", SettingsPage.DRAWER, "people phone call"),
    SettingEntry("Lock hidden apps", SettingsPage.NOTIFICATIONS, "fingerprint face biometric pin password private"),
    SettingEntry("Home app", SettingsPage.SYSTEM, ""),
    SettingEntry("Switch home app", SettingsPage.SYSTEM, ""),
    SettingEntry("Icon pack", SettingsPage.ICONS, "icons theme pack nova adw"),
    SettingEntry("Rotate with the phone", SettingsPage.SYSTEM, "landscape orientation tablet sideways"),
    SettingEntry("Fit wallpaper when sideways", SettingsPage.SYSTEM, "landscape wallpaper zoom crop fit"),
    SettingEntry("Run first-time setup again", SettingsPage.SYSTEM, "onboarding welcome"),
    SettingEntry("Backup", SettingsPage.SYSTEM, ""),
    SettingEntry("Save a backup", SettingsPage.SYSTEM, ""),
    SettingEntry("Restore a backup", SettingsPage.SYSTEM, ""),
    SettingEntry("Updates", SettingsPage.SYSTEM, ""),
    SettingEntry("About", SettingsPage.SYSTEM, ""),
    SettingEntry("Put on", SettingsPage.THEME, "preset parts apply only colors layout wallpaper"),
    SettingEntry("Full looks", SettingsPage.THEME, "preset minimal bold thumb zen neon"),
    SettingEntry("Color themes", SettingsPage.THEME, "preset"),
    SettingEntry("Share this look", SettingsPage.THEME, "theme code export"),
    SettingEntry("Paste a theme code", SettingsPage.THEME, "import theme share"),
    SettingEntry("Your themes", SettingsPage.THEME, "saved custom save name"),
    SettingEntry("Rotate wallpaper", SettingsPage.WALLPAPER, "rotation album gallery photos slideshow background change"),
    SettingEntry("Change every", SettingsPage.WALLPAPER, "rotation interval hourly daily weekly monthly", under = "Rotate wallpaper"),
    SettingEntry("Rotates on", SettingsPage.WALLPAPER, "lock screen home screen both same photo", under = "Rotate wallpaper"),
    SettingEntry("Next photo now", SettingsPage.WALLPAPER, "rotation skip", under = "Rotate wallpaper"),
    SettingEntry("Photos from", SettingsPage.WALLPAPER, "album google photos picker", under = "Rotate wallpaper"),
)
