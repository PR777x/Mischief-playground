package com.mischief.launcher.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.mischief.launcher.data.FOLDER_PREFIX
import com.mischief.launcher.data.Folder
import com.mischief.launcher.launcherApp
import com.mischief.launcher.update.UpdateStatus
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private data class AppSheetTarget(val entry: AppEntry, val folderId: String?)

private sealed interface DialogState {
    data class RenameApp(val entry: AppEntry) : DialogState
    data class RenameFolder(val folder: Folder) : DialogState
    data class NewFolder(val appKey: String?) : DialogState
    data class PickFolder(val appKey: String) : DialogState
}

/**
 * The whole launcher: page 0 is the home screen, page 1 the app drawer.
 * Swipe up to open the drawer; swipe down (or Back, or Home) to return.
 */
@Composable
fun LauncherScreen(homePresses: Flow<Unit>) {
    val context = LocalContext.current
    val launcher = remember(context) { context.launcherApp }
    val prefs = launcher.prefs
    val apps by launcher.repository.apps.collectAsState()
    val state by prefs.state.collectAsState()
    val allNotifications by NotificationCenter.byApp.collectAsState()
    val settings = state.settings
    val notifications = allNotifications

    val entries = remember(apps, state.hidden, state.renames) { buildEntries(apps, state.hidden, state.renames) }
    val byKey = remember(entries) { entries.associateBy { it.key } }
    val folders = remember(state.folders, byKey) {
        state.folders.map { f -> HomeEntry.FolderEntry(f, f.apps.mapNotNull { byKey[it] }) }
    }
    val homeEntries = remember(state.home, folders, byKey) {
        state.home.mapNotNull { key ->
            if (key.startsWith(FOLDER_PREFIX)) folders.find { it.key == key }
            else byKey[key]?.let { HomeEntry.App(it) }
        }
    }
    val peek = remember(notifications, entries) {
        val byNotificationKey = entries.associateBy { it.notificationKey }
        notifications.entries
            .mapNotNull { (key, list) -> byNotificationKey[key]?.let { app -> list.firstOrNull()?.let { NotificationPeek(app, it) } } }
            .maxByOrNull { it.notification.postTime }
    }
    val usageRepo = launcher.usage
    val usageSnapshot by usageRepo.snapshot.collectAsState()
    val hasUsageAccess by usageRepo.hasAccess.collectAsState()

    // Most-used apps first (phone-wide when usage access is on, plus opens from here);
    // fall back to the home screen while there's no history yet.
    val suggestions = remember(state.usage, usageSnapshot, entries, homeEntries) {
        fun score(e: AppEntry): Int {
            val phone = if (e.app.isWorkProfile) 0 else usageSnapshot?.recent?.get(e.app.packageName)?.opens ?: 0
            return phone + 2 * (state.usage[e.key] ?: 0)
        }
        val used = entries.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        val fallback = homeEntries.filterIsInstance<HomeEntry.App>().map { it.entry }
        (used + fallback).distinctBy { it.key }.take(8)
    }

    // Apps on the home screen, directly or inside a folder that's there.
    val onHome = remember(state.home, state.folders) {
        state.home.toSet() + state.folders.filter { FOLDER_PREFIX + it.id in state.home }.flatMap { it.apps }
    }
    val forHome = remember(entries, onHome, state.dismissedSuggestions, usageSnapshot, state.usage) {
        suggestForHome(entries, { it.app }, onHome, state.dismissedSuggestions, usageSnapshot?.recent, state.usage)
    }
    val unusedApps = remember(entries, usageSnapshot, state.keptApps) {
        usageSnapshot?.let { u -> findUnused(entries, { it.app }, u.lastUsed, u.protectedPackages, state.keptApps, u.takenAt) }
            .orEmpty()
    }
    var appSizes by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    val unusedPackages = remember(unusedApps) { unusedApps.map { it.item.app.packageName } }
    LaunchedEffect(unusedPackages) { appSizes = usageRepo.appSizes(unusedPackages) }
    val unused = remember(unusedApps, appSizes) {
        unusedApps.map { it.copy(sizeBytes = appSizes[it.item.app.packageName]) }
    }
    val updater = launcher.updater
    val update by updater.available.collectAsState()
    val updateStatus by updater.status.collectAsState()
    val suggest = settings.showSuggestions
    val insights = DrawerInsights(
        showUsagePrompt = suggest && !hasUsageAccess && !settings.usagePromptDismissed,
        fromPhoneUsage = usageSnapshot != null,
        forHome = if (suggest) forHome else emptyList(),
        unused = if (suggest) unused else emptyList(),
        usageAsked = settings.usageAccessAsked,
        update = update,
        updateStatus = updateStatus,
    )
    val recentApps = remember(entries) { entries.sortedByDescending { it.app.installTime }.take(15) }

    // First run: put a few everyday apps on the home screen.
    LaunchedEffect(apps.isNotEmpty(), state.seeded) {
        if (apps.isNotEmpty() && !state.seeded) prefs.seedHome(LauncherActions.defaultHomeKeys(context, apps))
    }

    var appSheet by remember { mutableStateOf<AppSheetTarget?>(null) }
    var folderSheetId by remember { mutableStateOf<String?>(null) }
    var folderMenuId by remember { mutableStateOf<String?>(null) }
    var showRecent by remember { mutableStateOf(false) }
    var showUnused by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    var showHomeMenu by remember { mutableStateOf(false) }
    var showWidgetPicker by remember { mutableStateOf(false) }
    var showWidgetMenu by remember { mutableStateOf(false) }
    val widgetId by launcher.widgets.widgetId.collectAsState()
    val addWidget = rememberWidgetAdder()

    fun closeOverlays() {
        appSheet = null
        folderSheetId = null
        folderMenuId = null
        showRecent = false
        showUnused = false
        showHomeMenu = false
        showWidgetMenu = false
        showWidgetPicker = false
        dialog = null
    }

    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var searchFocusToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(homePresses) {
        homePresses.collect {
            closeOverlays()
            pagerState.animateScrollToPage(0)
        }
    }
    // Coming back from an app always lands on the home screen.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        closeOverlays()
        scope.launch { pagerState.scrollToPage(0) }
    }
    // Usage numbers: re-read on coming back (e.g. from granting access) and on opening the drawer.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch { usageRepo.refresh() }
        scope.launch { updater.check() }
        scope.launch { launcher.weather.refresh(prefs.state.value.settings) }
    }
    // A new city, unit or the switch itself: fetch at once.
    LaunchedEffect(settings.showWeather, settings.weatherLat, settings.weatherLon, settings.tempUnit) {
        launcher.weather.refresh(settings)
    }
    LaunchedEffect(pagerState.settledPage) { if (pagerState.settledPage == 1) usageRepo.refresh() }
    BackHandler {
        if (pagerState.currentPage != 0) scope.launch { pagerState.animateScrollToPage(0) }
    }

    val launch: (AppEntry) -> Unit = {
        prefs.recordLaunch(it.key)
        LauncherActions.launch(context, it.app)
    }
    val insightActions = remember(prefs, context, scope) {
        InsightActions(
            onInstallUpdate = { info ->
                scope.launch {
                    updater.install(info)
                    if (updater.status.value == UpdateStatus.NeedsInstallPermission) {
                        LauncherActions.openInstallPermissionSettings(context)
                    }
                }
            },
            onOpenAppPage = { LauncherActions.openOwnAppInfo(context) },
            onAllowUsage = {
                prefs.updateSettings { it.copy(usageAccessAsked = true) }
                LauncherActions.openUsageAccessSettings(context)
            },
            onDismissPrompt = { prefs.updateSettings { it.copy(usagePromptDismissed = true) } },
            onAddToHome = { entry ->
                if (entry.key !in prefs.state.value.home) prefs.toggleHome(entry.key)
                Toast.makeText(context, "Added ${entry.label} to home", Toast.LENGTH_SHORT).show()
            },
            onDismissSuggestion = { prefs.dismissSuggestion(it.key) },
            onAppLongClick = { appSheet = AppSheetTarget(it, null) },
            onOpenUnused = { showUnused = true },
        )
    }

    Box(
        Modifier.fillMaxSize().drawBehind {
            // Darken the wallpaper as the drawer slides in.
            val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
            drawRect(Color.Black.copy(alpha = 0.72f * progress))
        },
    ) {
        VerticalPager(state = pagerState, beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()) { page ->
            if (page == 0) {
                HomeScreen(
                    entries = homeEntries,
                    notifications = notifications,
                    peek = peek,
                    settings = settings,
                    onAppClick = launch,
                    onAppLongClick = { appSheet = AppSheetTarget(it, null) },
                    onFolderClick = { folderSheetId = it.folder.id },
                    onFolderLongClick = { folderMenuId = it.folder.id },
                    onPeekClick = { p -> if (!NotificationCenter.open(context, p.notification)) launch(p.app) },
                    onSearchClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(1)
                            searchFocusToken++
                        }
                    },
                    onSwipeDown = { if (settings.swipeDownForNotifications) LauncherActions.expandNotifications(context) },
                    onLongPressEmpty = { showHomeMenu = true },
                    onWidgetLongPress = { showWidgetMenu = true },
                )
            } else {
                DrawerScreen(
                    entries = entries,
                    folders = folders,
                    notifications = notifications,
                    settings = settings,
                    suggestions = suggestions,
                    usage = state.usage,
                    insights = insights,
                    insightActions = insightActions,
                    isActive = pagerState.settledPage == 1,
                    searchFocusToken = searchFocusToken,
                    onAppClick = launch,
                    onAppLongClick = { appSheet = AppSheetTarget(it, null) },
                    onFolderClick = { folderSheetId = it.folder.id },
                    onFolderLongClick = { folderMenuId = it.folder.id },
                    onRecentClick = { showRecent = true },
                    onSettingsClick = { LauncherActions.openSettings(context) },
                )
            }
        }
    }

    appSheet?.let { target ->
        val key = target.entry.key
        val index = state.home.indexOf(key)
        AppActionsSheet(
            entry = target.entry,
            settings = settings,
            onHome = index >= 0,
            canMoveUp = index > 0,
            canMoveDown = index in 0 until state.home.lastIndex,
            folderName = target.folderId?.let { id -> state.folders.find { it.id == id }?.name },
            onDismiss = { appSheet = null },
            onAction = { action ->
                // Moving keeps the menu open so you can move several steps.
                if (action != AppAction.MoveUp && action != AppAction.MoveDown) appSheet = null
                when (action) {
                    AppAction.ToggleHome -> prefs.toggleHome(key)
                    AppAction.MoveUp -> prefs.moveOnHome(key, -1)
                    AppAction.MoveDown -> prefs.moveOnHome(key, 1)
                    AppAction.Rename -> dialog = DialogState.RenameApp(target.entry)
                    AppAction.AddToFolder -> dialog =
                        if (state.folders.isEmpty()) DialogState.NewFolder(key) else DialogState.PickFolder(key)
                    AppAction.RemoveFromFolder -> target.folderId?.let { prefs.removeFromFolder(it, key) }
                    AppAction.Hide -> prefs.hide(key)
                    AppAction.Info -> LauncherActions.appInfo(context, target.entry.app)
                    AppAction.Uninstall -> LauncherActions.uninstall(context, target.entry.app)
                }
            },
        )
    }

    folderMenuId?.let { id ->
        val folder = state.folders.find { it.id == id }
        if (folder != null) {
            val key = FOLDER_PREFIX + id
            val index = state.home.indexOf(key)
            FolderActionsSheet(
                folder = folder,
                onHome = index >= 0,
                canMoveUp = index > 0,
                canMoveDown = index in 0 until state.home.lastIndex,
                onDismiss = { folderMenuId = null },
                onAction = { action ->
                    if (action != FolderAction.MoveUp && action != FolderAction.MoveDown) folderMenuId = null
                    when (action) {
                        FolderAction.Open -> folderSheetId = id
                        FolderAction.ToggleHome -> prefs.toggleHome(key)
                        FolderAction.MoveUp -> prefs.moveOnHome(key, -1)
                        FolderAction.MoveDown -> prefs.moveOnHome(key, 1)
                        FolderAction.Rename -> dialog = DialogState.RenameFolder(folder)
                        FolderAction.Delete -> prefs.deleteFolder(id)
                    }
                },
            )
        }
    }

    folderSheetId?.let { id ->
        val folder = folders.find { it.folder.id == id }
        if (folder != null) {
            AppListSheet(
                title = folder.folder.name,
                apps = folder.apps,
                settings = settings,
                notifications = notifications,
                emptyText = "Empty. Long-press any app and pick \u201cAdd to folder\u201d.",
                onDismiss = { folderSheetId = null },
                onAppClick = {
                    folderSheetId = null
                    launch(it)
                },
                onAppLongClick = {
                    folderSheetId = null
                    appSheet = AppSheetTarget(it, id)
                },
            )
        }
    }

    if (showUnused) {
        UnusedAppsSheet(
            apps = unused,
            settings = settings,
            now = usageSnapshot?.takenAt ?: System.currentTimeMillis(),
            onDismiss = { showUnused = false },
            // The sheet stays open: an uninstalled app drops off the list by itself.
            onUninstall = { LauncherActions.uninstall(context, it.app) },
            onKeep = { prefs.keepApp(it.key) },
        )
    }

    if (showHomeMenu) {
        HomeMenuSheet(
            hasWidget = launcher.widgets.info(widgetId) != null,
            onDismiss = { showHomeMenu = false },
            onAddWidget = {
                showHomeMenu = false
                showWidgetPicker = true
            },
            onSettings = {
                showHomeMenu = false
                LauncherActions.openSettings(context)
            },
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

    if (showWidgetMenu) {
        WidgetMenuSheet(
            settings = settings,
            onDismiss = { showWidgetMenu = false },
            onHeight = { h -> prefs.updateSettings { it.copy(widgetHeight = h) } },
            onChange = {
                showWidgetMenu = false
                showWidgetPicker = true
            },
            onRemove = {
                showWidgetMenu = false
                launcher.widgets.remove()
            },
        )
    }

    if (showRecent) {
        AppListSheet(
            title = "Recently installed",
            apps = recentApps,
            settings = settings,
            notifications = notifications,
            emptyText = "Nothing here yet.",
            onDismiss = { showRecent = false },
            onAppClick = {
                showRecent = false
                launch(it)
            },
            onAppLongClick = {
                showRecent = false
                appSheet = AppSheetTarget(it, null)
            },
        )
    }

    when (val d = dialog) {
        is DialogState.RenameApp -> TextInputDialog(
            title = "Rename",
            initial = d.entry.label,
            onConfirm = { name ->
                prefs.rename(d.entry.key, name.takeIf { it != d.entry.app.label })
                dialog = null
            },
            onDismiss = { dialog = null },
            resetLabel = "Reset".takeIf { d.entry.label != d.entry.app.label },
            onReset = {
                prefs.rename(d.entry.key, null)
                dialog = null
            },
        )
        is DialogState.RenameFolder -> TextInputDialog(
            title = "Rename folder",
            initial = d.folder.name,
            onConfirm = { name ->
                prefs.renameFolder(d.folder.id, name)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DialogState.NewFolder -> TextInputDialog(
            title = "New folder",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                prefs.createFolder(name, d.appKey)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DialogState.PickFolder -> FolderPickerDialog(
            folders = state.folders,
            onPick = { id ->
                prefs.addToFolder(id, d.appKey)
                dialog = null
            },
            onNew = { dialog = DialogState.NewFolder(d.appKey) },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}
