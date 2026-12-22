package com.mischief.launcher.ui

import android.appwidget.AppWidgetManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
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
import com.mischief.launcher.data.GestureAction
import com.mischief.launcher.data.LauncherSettings
import com.mischief.launcher.data.WidgetSlot
import com.mischief.launcher.data.FOCUS_FOREVER
import com.mischief.launcher.data.FOLDER_PREFIX
import com.mischief.launcher.data.Folder
import com.mischief.launcher.data.categorize
import com.mischief.launcher.data.categoryNamed
import com.mischief.launcher.data.focusTurnedOff
import com.mischief.launcher.data.isFocusActive
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableLongStateOf
import java.util.Calendar
import com.mischief.launcher.launcherApp
import com.mischief.launcher.lock.LockService
import com.mischief.launcher.update.UpdateStatus
import com.mischief.launcher.notifications.NotificationCenter
import com.mischief.launcher.util.LauncherActions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** How far up (as a share of the screen) a slow pull must go before letting go opens the drawer. */
private const val DRAWER_OPEN_FRACTION = 0.18f

private data class AppSheetTarget(val entry: AppEntry, val folderId: String?)

private sealed interface DialogState {
    data class RenameApp(val entry: AppEntry) : DialogState
    data class RenameFolder(val folder: Folder) : DialogState
    data class NewFolder(val appKey: String?) : DialogState
    data class PickFolder(val appKey: String) : DialogState
    data class PickCategory(val entry: AppEntry) : DialogState
    data class FocusGate(val entry: AppEntry) : DialogState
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

    // The time, to the minute: focus schedules and time-of-day suggestions follow it.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L)
            now = System.currentTimeMillis()
        }
    }
    val hour = remember(now) { Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY) }
    val focusActive = isFocusActive(settings, now)
    val focusHidden = if (focusActive) state.focusApps else emptySet()

    val entries = remember(apps, state.hidden, state.renames, state.categoryOverrides) {
        buildEntries(apps, state.hidden, state.renames, state.categoryOverrides)
    }
    val byKey = remember(entries) { entries.associateBy { it.key } }
    val folders = remember(state.folders, byKey, focusHidden) {
        state.folders.map { f -> HomeEntry.FolderEntry(f, f.apps.filter { it !in focusHidden }.mapNotNull { byKey[it] }) }
    }
    val homeEntries = remember(state.home, folders, byKey, focusHidden) {
        state.home.mapNotNull { key ->
            if (key.startsWith(FOLDER_PREFIX)) folders.find { it.key == key }
            else byKey[key]?.takeIf { key !in focusHidden }?.let { HomeEntry.App(it) }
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

    // Most-used apps first (phone-wide when usage access is on, plus opens from here), leaning
    // toward what you open at this time of day; the home screen fills in while there's no history.
    val launchHourly = remember(state.launches, state.launchHours) { hourlyLaunches(state.launches, state.launchHours) }
    val suggestions = remember(state.usage, usageSnapshot, entries, homeEntries, hour, settings.timeAwareSuggestions, focusHidden) {
        val candidates = entries.filter { it.key !in focusHidden }
        val used = rankForNow(
            apps = candidates,
            facts = { it.app },
            phoneTotals = usageSnapshot?.recent?.mapValues { it.value.opens },
            phoneHourly = usageSnapshot?.hourlyOpens,
            launchTotals = state.usage,
            launchHourly = launchHourly,
            hour = hour,
            timeAware = settings.timeAwareSuggestions,
        )
        val fallback = homeEntries.filterIsInstance<HomeEntry.App>().map { it.entry }
        (used + fallback).distinctBy { it.key }.take(8)
    }

    // Apps on the home screen, directly or inside a folder that's there.
    val onHome = remember(state.home, state.folders) {
        state.home.toSet() + state.folders.filter { FOLDER_PREFIX + it.id in state.home }.flatMap { it.apps }
    }
    val forHome = remember(entries, onHome, state.dismissedSuggestions, usageSnapshot, state.usage) {
        suggestForHome(entries, { it.app }, onHome, state.dismissedSuggestions + state.focusApps, usageSnapshot?.recent, state.usage)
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

    if (!state.onboarded) {
        OnboardingScreen(state.settings, onDone = { prefs.update { it.copy(onboarded = true) } })
    }

    var appSheet by remember { mutableStateOf<AppSheetTarget?>(null) }
    var folderSheetId by remember { mutableStateOf<String?>(null) }
    var folderMenuId by remember { mutableStateOf<String?>(null) }
    var showRecent by remember { mutableStateOf(false) }
    var showUnused by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<DialogState?>(null) }
    var showHomeMenu by remember { mutableStateOf(false) }
    var showWidgetPicker by remember { mutableStateOf(false) }
    /** The widget whose long-press menu is open. */
    var widgetMenuFor by remember { mutableStateOf<Int?>(null) }
    /** "Move & resize": that widget shows handles until Done or Back. */
    var editingWidget by remember { mutableIntStateOf(AppWidgetManager.INVALID_APPWIDGET_ID) }
    var showFocusSheet by remember { mutableStateOf(false) }
    var showFocusApps by remember { mutableStateOf(false) }
    var showArrange by remember { mutableStateOf(false) }
    var showWallpapers by remember { mutableStateOf(false) }
    val widgetIds by launcher.widgets.ids.collectAsState()
    val addWidget = rememberWidgetAdder()

    fun closeOverlays() {
        appSheet = null
        folderSheetId = null
        folderMenuId = null
        showRecent = false
        showUnused = false
        showHomeMenu = false
        widgetMenuFor = null
        showWidgetPicker = false
        showFocusSheet = false
        showFocusApps = false
        showArrange = false
        showWallpapers = false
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
        now = System.currentTimeMillis()
        scope.launch { usageRepo.refresh() }
        scope.launch { updater.check() }
        scope.launch { launcher.weather.refresh(prefs.state.value.settings) }
    }
    // A new city, unit or the switch itself: fetch at once.
    LaunchedEffect(settings.showWeather, settings.weatherLat, settings.weatherLon, settings.tempUnit) {
        launcher.weather.refresh(settings)
    }
    LaunchedEffect(pagerState.settledPage) { if (pagerState.settledPage == 1) usageRepo.refresh() }
    LaunchedEffect(pagerState.currentPage, widgetIds) {
        if (pagerState.currentPage != 0 || editingWidget !in widgetIds) editingWidget = AppWidgetManager.INVALID_APPWIDGET_ID
    }
    /** Does what the user picked for a home gesture. */
    fun runGesture(action: GestureAction, appKey: String) {
        when (action) {
            GestureAction.NONE -> Unit
            GestureAction.NOTIFICATIONS -> LauncherActions.expandNotifications(context)
            GestureAction.QUICK_SETTINGS -> LauncherActions.expandQuickSettings(context)
            GestureAction.SEARCH -> scope.launch {
                pagerState.animateScrollToPage(1)
                searchFocusToken++
            }
            GestureAction.LOCK -> if (!LockService.lock()) {
                Toast.makeText(context, "Turn on \u201cMischief Launcher: double-tap to lock\u201d in Accessibility settings", Toast.LENGTH_LONG).show()
                LockService.openSettings(context)
            }
            GestureAction.APP -> {
                val app = apps.find { it.key == appKey }
                if (app != null) LauncherActions.launch(context, app)
                else Toast.makeText(context, "Pick the app for this gesture in Settings \u2192 Home layout", Toast.LENGTH_LONG).show()
            }
            GestureAction.SETTINGS -> LauncherActions.openSettings(context)
        }
    }

    BackHandler {
        if (editingWidget != AppWidgetManager.INVALID_APPWIDGET_ID) editingWidget = AppWidgetManager.INVALID_APPWIDGET_ID else if (pagerState.currentPage != 0) scope.launch { pagerState.animateScrollToPage(0) }
    }

    val openApp: (AppEntry) -> Unit = {
        prefs.recordLaunch(it.key)
        LauncherActions.launch(context, it.app)
    }
    // Apps focus mode hides still open from search, after a pause.
    val launch: (AppEntry) -> Unit = { if (it.key in focusHidden) dialog = DialogState.FocusGate(it) else openApp(it) }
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

    Box(Modifier.fillMaxSize()) {
        // Sideways, the whole wallpaper fitted to the screen (when the launcher has a copy).
        SidewaysWallpaper(settings.fitWallpaperSideways)
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                // Darken the wallpaper as the drawer slides in.
                val progress = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                val own = settings.drawerOwnTheme
                drawRect((if (own) Color(settings.drawerTint) else Color.Black).copy(alpha = (if (own) settings.drawerDim else 0.72f) * progress))
            },
        )
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            // Let go under a fifth of the way up and the drawer opens (the default is halfway).
            flingBehavior = PagerDefaults.flingBehavior(pagerState, snapPositionalThreshold = DRAWER_OPEN_FRACTION),
            modifier = Modifier.fillMaxSize(),
        ) { page ->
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
                            if (settings.searchButtonTypes) searchFocusToken++
                        }
                    },
                    onSwipeDown = { runGesture(settings.gestureSwipeDown, settings.gestureSwipeDownApp) },
                    onSwipeUp = { scope.launch { pagerState.animateScrollToPage(1) } },
                    onLongPressEmpty = { showHomeMenu = true },
                    onWidgetLongPress = { widgetMenuFor = it },
                    widgetEditing = editingWidget,
                    onWidgetEdited = { id, frame, full -> launcher.widgets.place(id) { it.withFrame(frame, full) } },
                    onWidgetEditDone = { editingWidget = AppWidgetManager.INVALID_APPWIDGET_ID },
                    onDoubleTapEmpty = if (settings.gestureDoubleTap != GestureAction.NONE) ({
                        runGesture(settings.gestureDoubleTap, settings.gestureDoubleTapApp)
                    }) else null,
                    focusStatus = if (focusActive) focusLabel(settings, now) else null,
                    onFocusClick = { showFocusSheet = true },
                )
            } else {
                // The drawer can keep the main theme or have its own accent.
                DrawerTheme(settings) {
                DrawerScreen(
                    entries = entries,
                    folders = folders,
                    notifications = notifications,
                    settings = settings,
                    suggestions = suggestions,
                    usage = state.usage,
                    insights = insights,
                    insightActions = insightActions,
                    focusHidden = focusHidden,
                    onDrawerViewChange = { v -> prefs.updateSettings { it.copy(drawerView = v) } },
                    isActive = pagerState.settledPage == 1,
                    searchFocusToken = searchFocusToken,
                    onAppClick = launch,
                    onAppLongClick = { appSheet = AppSheetTarget(it, null) },
                    onFolderClick = { folderSheetId = it.folder.id },
                    onFolderLongClick = { folderMenuId = it.folder.id },
                    onRecentClick = { showRecent = true },
                    onSettingsClick = { LauncherActions.openSettings(context) },
                    tags = state.tags,
                    onSaveTag = prefs::saveTag,
                    onDeleteTag = prefs::deleteTag,
                    onMoveTag = prefs::moveTag,
                )
                }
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
            folderName = target.folderId?.let { id -> state.folders.find { it.id == id }?.name },
            distracting = key in state.focusApps,
            onDismiss = { appSheet = null },
            onAction = { action ->
                appSheet = null
                when (action) {
                    AppAction.ToggleHome -> prefs.toggleHome(key)
                    AppAction.Arrange -> showArrange = true
                    AppAction.Rename -> dialog = DialogState.RenameApp(target.entry)
                    AppAction.AddToFolder -> dialog =
                        if (state.folders.isEmpty()) DialogState.NewFolder(key) else DialogState.PickFolder(key)
                    AppAction.RemoveFromFolder -> target.folderId?.let { prefs.removeFromFolder(it, key) }
                    AppAction.Category -> dialog = DialogState.PickCategory(target.entry)
                    AppAction.ToggleFocus -> prefs.setFocusApp(key, key !in state.focusApps)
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
                onDismiss = { folderMenuId = null },
                onAction = { action ->
                    folderMenuId = null
                    when (action) {
                        FolderAction.Open -> folderSheetId = id
                        FolderAction.ToggleHome -> prefs.toggleHome(key)
                        FolderAction.Arrange -> showArrange = true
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
            canAddWidget = widgetIds.size < WidgetSlot.MAX_WIDGETS,
            focusActive = focusActive,
            onFocus = {
                showHomeMenu = false
                showFocusSheet = true
            },
            onArrange = {
                showHomeMenu = false
                showArrange = true
            },
            onWallpaper = {
                showHomeMenu = false
                showWallpapers = true
            },
            onDismiss = { showHomeMenu = false },
            onAddWidget = {
                showHomeMenu = false
                launcher.widgets.replaceNext(AppWidgetManager.INVALID_APPWIDGET_ID)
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
            onDismiss = {
                showWidgetPicker = false
                launcher.widgets.replaceNext(AppWidgetManager.INVALID_APPWIDGET_ID)
            },
            onPick = {
                showWidgetPicker = false
                addWidget(it)
            },
        )
    }

    widgetMenuFor?.let { id ->
        WidgetMenuSheet(
            id = id,
            onDismiss = { widgetMenuFor = null },
            onMoveResize = {
                widgetMenuFor = null
                editingWidget = id
            },
            onChange = {
                widgetMenuFor = null
                launcher.widgets.replaceNext(id)
                showWidgetPicker = true
            },
            onRemove = {
                widgetMenuFor = null
                launcher.widgets.remove(id)
            },
        )
    }

    if (showWallpapers) {
        WallpaperSheet(settings, rawAccent(settings)) { showWallpapers = false }
    }
    if (showArrange) {
        // Everything on home, including apps focus mode is hiding right now.
        val allHome = state.home.mapNotNull { key ->
            if (key.startsWith(FOLDER_PREFIX)) folders.find { it.key == key } else byKey[key]?.let { HomeEntry.App(it) }
        }
        ArrangeHomeSheet(
            entries = allHome,
            settings = settings,
            onReorder = prefs::setHomeOrder,
            onRemove = { prefs.toggleHome(it.key) },
            onDismiss = { showArrange = false },
        )
    }

    if (showFocusSheet) {
        FocusSheet(
            active = focusActive,
            status = focusLabel(settings, now),
            distractingCount = state.focusApps.size,
            onStart = { duration ->
                showFocusSheet = false
                val until = if (duration == null) FOCUS_FOREVER else System.currentTimeMillis() + duration
                prefs.updateSettings { it.copy(focusUntil = until) }
                if (state.focusApps.isEmpty()) showFocusApps = true
            },
            onStop = {
                showFocusSheet = false
                prefs.updateSettings { focusTurnedOff(it, System.currentTimeMillis()) }
            },
            onChooseApps = {
                showFocusSheet = false
                showFocusApps = true
            },
            onDismiss = { showFocusSheet = false },
        )
    }

    if (showFocusApps) {
        FocusAppsSheet(
            entries = entries,
            selected = state.focusApps,
            settings = settings,
            onToggle = { entry, on -> prefs.setFocusApp(entry.key, on) },
            onDismiss = { showFocusApps = false },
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
        is DialogState.PickCategory -> CategoryPickerDialog(
            entry = d.entry,
            overridden = categoryNamed(state.categoryOverrides[d.entry.key]) != null,
            automatic = d.entry.app.let { categorize(it.declaredCategory, it.isGame, it.packageName, it.label) },
            onPick = { category ->
                prefs.setCategory(d.entry.key, category?.name)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DialogState.FocusGate -> FocusGateDialog(
            entry = d.entry,
            onOpen = {
                dialog = null
                openApp(d.entry)
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun DrawerTheme(settings: LauncherSettings, content: @Composable () -> Unit) {
    if (settings.drawerOwnTheme) LauncherTheme(Color(settings.drawerAccent), content) else content()
}
