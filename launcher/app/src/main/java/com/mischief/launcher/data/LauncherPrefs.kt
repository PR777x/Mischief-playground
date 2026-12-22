package com.mischief.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Home-screen entries that are folders are stored as this prefix plus the folder id. */
const val FOLDER_PREFIX = "folder:"

/** How many recent launches are kept to rank suggestions. */
private const val LAUNCH_HISTORY = 120

enum class ClockFormat { SYSTEM, H12, H24 }
enum class IconColor { MONOCHROME, TINTED, ORIGINAL }
enum class IconShape { BARE, CIRCLE, SQUIRCLE, OUTLINE }

/** What a monochrome icon sits on: see-through glass, a white plate (dark glyph) or a black one. */
enum class IconPlate { GLASS, WHITE, BLACK }
enum class ClockFont { BEBAS, ANTON, RIGHTEOUS, MONOTON, CREEPSTER, MAJOR_MONO, SYSTEM_BOLD, SYSTEM_LIGHT }
enum class ClockAlign { START, CENTER, END }

/**
 * Where the clock sits. AUTO keeps it on the far side from the apps. TOP / MIDDLE / BOTTOM
 * are for a column or row (it steps around the apps if they'd overlap); IN_ARC tucks it
 * inside the arc, shrunk to fit. A choice that doesn't apply to the layout acts as AUTO.
 */
enum class ClockPlacement { AUTO, TOP, MIDDLE, BOTTOM, IN_ARC }

/** What a home-screen gesture does. */
enum class GestureAction(val label: String) {
    NONE("Nothing"),
    NOTIFICATIONS("Notifications"),
    QUICK_SETTINGS("Quick settings"),
    SEARCH("Search apps"),
    LOCK("Lock the screen"),
    APP("Open an app"),
    SETTINGS("Launcher settings"),
}

/** How the home-screen apps are laid out. */
enum class HomeLayout { ARC, COLUMN, ROW }

/** Where on the screen the home-screen apps sit. The arc only uses the corners. */
enum class HAnchor { LEFT, CENTER, RIGHT }
enum class VAnchor { TOP, CENTER, BOTTOM }

/** How the drawer lists apps when you're not searching. */
enum class DrawerView { AZ, CATEGORIES }

/** Days for the focus schedule, as bits: Monday is bit 0 ... Sunday bit 6. */
const val WEEKDAYS = 0b0011111
const val EVERY_DAY = 0b1111111
const val WEEKENDS = 0b1100000

/**
 * One stretch of the focus schedule: [start] to [end] (minutes after midnight) on [days].
 * A stretch that ends at or before it starts runs past midnight and belongs to the day it starts.
 */
data class FocusWindow(val days: Int = WEEKDAYS, val start: Int = 9 * 60, val end: Int = 17 * 60)

/** [LauncherSettings.focusUntil] when focus mode stays on until turned off. */
const val FOCUS_FOREVER = -1L

/** Degrees in the weather line. AUTO follows the phone's region. */
enum class TempUnit { AUTO, CELSIUS, FAHRENHEIT }

/** [LauncherSettings.weatherLat] and [LauncherSettings.weatherLon] when no city is set. */
const val NO_COORDINATE = 999f

data class Folder(val id: String, val name: String, val apps: List<String>)

/**
 * A drawer filter the user made: a name, the apps picked for it, and optionally one of the
 * automatic [AppCategory] groups (by name) whose apps it takes in as well.
 */
data class DrawerTag(val id: String, val name: String, val apps: List<String>, val category: String? = null) {
    fun includes(key: String, category: AppCategory): Boolean = key in apps || category.name == this.category
}

/** A look you saved under a name, to come back to and keep editing. Only its look fields count. */
data class SavedTheme(val id: String, val name: String, val look: LauncherSettings)

/**
 * This settings' whole look (colors, icons and sizes, clock, layout) replaced by [from]'s.
 * Weather, focus, gestures and everything else stay as they are.
 */
fun LauncherSettings.withLookOf(from: LauncherSettings): LauncherSettings = withParts(SettingParts, from)

/** Whether two settings look the same, by the fields a saved theme keeps. */
fun LauncherSettings.sameLookAs(other: LauncherSettings): Boolean = withLookOf(other) == this

data class LauncherSettings(
    // Theme
    val accent: Int = 0xFFFF3B3B.toInt(),
    val accentFromWallpaper: Boolean = false,
    /** A theme's second color, for two-tone wallpapers; 0 to derive it from [accent]. */
    val accent2: Int = 0,
    /** Where the clock goes relative to the apps. */
    val clockPlacement: ClockPlacement = ClockPlacement.AUTO,
    // Icons
    val iconColor: IconColor = IconColor.MONOCHROME,
    val iconShape: IconShape = IconShape.CIRCLE,
    val iconSize: Float = 48f,
    val iconGlow: Boolean = false,
    /** How bright the glow is, 1 = normal. */
    val glowStrength: Float = 1f,
    val iconPlate: IconPlate = IconPlate.GLASS,
    /** Name the app that set the next alarm when it isn't the clock app. */
    val alarmShowSource: Boolean = true,
    /** Only show the next alarm once it's this close (hours, 1..24). */
    val alarmWithinHours: Int = 24,
    /** Apps (package names) whose alarms the clock line leaves out. */
    val alarmMutedApps: Set<String> = emptySet(),
    /** The drawer keeps the main theme, or uses its own accent and background below. */
    val drawerOwnTheme: Boolean = false,
    val drawerAccent: Int = 0xFF6C7BFF.toInt(),
    val drawerTint: Int = 0xFF000000.toInt(),
    /** How strongly [drawerTint] covers the wallpaper behind the drawer (0..1). */
    val drawerDim: Float = 0.72f,
    /** Letter strip size, 1 = normal. */
    val letterSize: Float = 1f,
    /** The row of quick picks just above the drawer's search bar. */
    val showQuickRow: Boolean = false,
    /** Shrink row / column icons so all of them fit, instead of keeping the size and scrolling. */
    val shrinkToFit: Boolean = false,
    // Rotating wallpaper from an album or picked photos
    val rotateOn: Boolean = false,
    val rotateSource: RotationSource = RotationSource.ALBUM,
    val rotateAlbumId: String = "",
    val rotateAlbumName: String = "",
    val rotatePicked: List<String> = emptyList(),
    val rotateEveryHours: Int = 24,
    /** Which screens the rotation changes, and whether both share one photo. */
    val rotateHome: Boolean = true,
    val rotateLock: Boolean = false,
    val rotatePaired: Boolean = true,
    // Clock
    val clockFont: ClockFont = ClockFont.BEBAS,
    val clockSize: Float = 104f,
    val clockAlign: ClockAlign = ClockAlign.START,
    val clockStacked: Boolean = false,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val showDate: Boolean = true,
    val showBattery: Boolean = false,
    val showAlarm: Boolean = true,
    // Home
    val homeLayout: HomeLayout = HomeLayout.ARC,
    val appsH: HAnchor = HAnchor.RIGHT,
    val appsV: VAnchor = VAnchor.BOTTOM,
    /** Every spot the row uses when it's more than one (see [cellIndex]); empty for just the position above. */
    val appsCells: Set<Int> = emptySet(),
    /** How many apps go in a section, by [RowSection.id], where the user chose; the rest share out by room. */
    val sectionApps: Map<Int, Int> = emptyMap(),
    val arcSize: Float = 0.82f,
    val arcTrack: Boolean = true,
    val showSearchButton: Boolean = true,
    val showNotificationPeek: Boolean = true,
    val showNotificationDots: Boolean = true,
    /** What swiping down on home does, and the app for [GestureAction.APP]. */
    val gestureSwipeDown: GestureAction = GestureAction.NOTIFICATIONS,
    val gestureSwipeDownApp: String = "",
    /** What double-tapping an empty spot on home does. */
    val gestureDoubleTap: GestureAction = GestureAction.NONE,
    val gestureDoubleTapApp: String = "",
    // Drawer
    val openKeyboardInDrawer: Boolean = true,
    val showLetterStrip: Boolean = true,
    val textScale: Float = 1f,
    // Suggestions
    /** "Suggested for home" and "Unused apps" at the top of the drawer. */
    val showSuggestions: Boolean = true,
    /** The user said "Not now" to the usage access card in the drawer. */
    val usagePromptDismissed: Boolean = false,
    val usageAccessAsked: Boolean = false,
    // Weather and the daily summary under the clock
    val showWeather: Boolean = false,
    val tempUnit: TempUnit = TempUnit.AUTO,
    /** A city the user typed; blank means the phone's location. */
    val weatherPlace: String = "",
    val weatherLat: Float = NO_COORDINATE,
    val weatherLon: Float = NO_COORDINATE,
    val showNextEvent: Boolean = false,
    val showScreenTime: Boolean = false,
    /** Height of the home-screen widget in dp; 0 uses the widget's own size. */
    val widgetHeight: Float = 0f,
    /** Width of the home-screen widget in dp; 0 fills the screen's width. */
    val widgetWidth: Float = 0f,
    /** Which side a narrower widget sits on before any nudge. */
    val widgetAlign: ClockAlign = ClockAlign.CENTER,
    /** How far the widget is moved from its place, in dp (right and down are positive). */
    val widgetOffsetX: Float = 0f,
    val widgetOffsetY: Float = 0f,
    val drawerView: DrawerView = DrawerView.AZ,
    /** Suggestion chips favor what you usually open at this time of day. */
    val timeAwareSuggestions: Boolean = true,
    // Focus mode: distracting apps (in [LauncherState.focusApps]) step out of the way.
    /** On by hand: 0 off, [FOCUS_FOREVER] until turned off, else until that time. */
    val focusUntil: Long = 0L,
    /** On by itself during any of [focusWindows]. */
    val focusScheduled: Boolean = false,
    val focusWindows: List<FocusWindow> = listOf(FocusWindow()),
    /** Turned off by hand during a scheduled stretch: stays off until then. */
    val focusSkipUntil: Long = 0L,
    /** Which parts tapping a preset or theme puts on. */
    val presetParts: Set<LookPart> = DefaultPresetParts,
    /** Package of the icon pack in use; blank for the apps' own icons. */
    val iconPack: String = "",
    /** The playing song or podcast, with controls, under the clock. */
    val showNowPlaying: Boolean = true,
    /** Ask for fingerprint, face or screen lock before showing hidden apps. */
    val hiddenLock: Boolean = false,
    /** Drawer search also answers sums and finds contacts. */
    val searchCalculator: Boolean = true,
    val searchContacts: Boolean = false,
    /** Turn with the phone into landscape (as the phone's rotation lock allows). Tablets always do. */
    val turnWithPhone: Boolean = true,
    /** Sideways, show the whole wallpaper (over a soft blurred fill) instead of a zoomed-in middle. */
    val fitWallpaperSideways: Boolean = true,
    /** Whether the home search button opens the drawer ready to type, or just opens it. */
    val searchButtonTypes: Boolean = true,
    /** Background opacity of the home search button (0 = just the magnifier). */
    val homeSearchAlpha: Float = 0.16f,
    /** Background opacity of the drawer's search bar. */
    val drawerSearchAlpha: Float = 0.94f,
)

data class LauncherState(
    /** The arc, in order: app keys and "folder:<id>" entries. */
    val home: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val renames: Map<String, String> = emptyMap(),
    val folders: List<Folder> = emptyList(),
    val settings: LauncherSettings = LauncherSettings(),
    /** App keys, most recent launch first. */
    val launches: List<String> = emptyList(),
    /** True once the home screen got its first-run defaults. */
    val seeded: Boolean = false,
    /** True once the first-run setup was finished or skipped. */
    val onboarded: Boolean = false,
    /** App keys the user doesn't want suggested for the home screen. */
    val dismissedSuggestions: Set<String> = emptySet(),
    /** App keys the user chose to keep, so they're left out of "Unused apps". */
    val keptApps: Set<String> = emptySet(),
    /** Hour of day (0-23) of each launch in [launches], same order. */
    val launchHours: List<Int> = emptyList(),
    /** App key to [AppCategory] name, where the user picked a category by hand. */
    val categoryOverrides: Map<String, String> = emptyMap(),
    /** App keys that focus mode hides. */
    val focusApps: Set<String> = emptySet(),
    /** The drawer's own filters, pinned above the list in this order. */
    val tags: List<DrawerTag> = emptyList(),
    /** Looks you saved, in order, and the one you last applied or saved ("" for none). */
    val themes: List<SavedTheme> = emptyList(),
    val activeTheme: String = "",
) {
    /** Launch count per app over the recent history. */
    val usage: Map<String, Int> by lazy { launches.groupingBy { it }.eachCount() }
}

/**
 * Everything the user has set up, saved as one JSON document in SharedPreferences.
 * Read it through [state]; change it through the methods below, which save at once.
 */
class LauncherPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<LauncherState> = _state.asStateFlow()

    // Saving happens in the background and only for the latest state: dragging a slider changes
    // it dozens of times a second, and writing it all out each time made the preview stutter.
    private val saves = Channel<Unit>(Channel.CONFLATED)

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (save in saves) prefs.edit().putString(KEY, encode(_state.value)).apply()
        }
    }

    fun update(transform: (LauncherState) -> LauncherState) {
        _state.update(transform)
        saves.trySend(Unit)
    }

    fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) =
        update { it.copy(settings = transform(it.settings)) }

    fun recordLaunch(key: String, hour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) = update { s ->
        // Older saves have no hours: pad so both lists stay in step.
        val hours = s.launchHours + List((s.launches.size - s.launchHours.size).coerceAtLeast(0)) { -1 }
        s.copy(
            launches = (listOf(key) + s.launches).take(LAUNCH_HISTORY),
            launchHours = (listOf(hour) + hours).take(LAUNCH_HISTORY),
        )
    }

    /** A null category goes back to the automatic one. */
    fun setCategory(key: String, category: String?) = update { s ->
        s.copy(categoryOverrides = if (category == null) s.categoryOverrides - key else s.categoryOverrides + (key to category))
    }

    fun setFocusApp(key: String, distracting: Boolean) = update { s ->
        s.copy(focusApps = if (distracting) s.focusApps + key else s.focusApps - key)
    }

    fun toggleHome(key: String) = update { s ->
        s.copy(home = if (key in s.home) s.home - key else s.home + key)
    }

    /** A new order for the home screen. Keys not on home already are ignored. */
    fun setHomeOrder(keys: List<String>) = update { s ->
        val ordered = keys.filter { it in s.home }.distinct()
        s.copy(home = ordered + s.home.filter { it !in ordered })
    }

    fun hide(key: String) = update { s ->
        s.copy(
            hidden = s.hidden + key,
            home = s.home - key,
            folders = s.folders.map { f -> f.copy(apps = f.apps - key) },
        )
    }

    fun unhide(key: String) = update { it.copy(hidden = it.hidden - key) }

    /** A blank or null name goes back to the app's own label. */
    fun rename(key: String, name: String?) = update { s ->
        if (name.isNullOrBlank()) s.copy(renames = s.renames - key)
        else s.copy(renames = s.renames + (key to name.trim()))
    }

    /** Makes a folder, puts it on the home screen and returns its id. */
    fun createFolder(name: String, firstApp: String?): String {
        val id = UUID.randomUUID().toString().take(8)
        update { s ->
            s.copy(
                folders = s.folders + Folder(id, name.trim(), listOfNotNull(firstApp)),
                home = s.home + (FOLDER_PREFIX + id),
            )
        }
        return id
    }

    fun addToFolder(folderId: String, appKey: String) = update { s ->
        s.copy(folders = s.folders.map { f ->
            if (f.id == folderId && appKey !in f.apps) f.copy(apps = f.apps + appKey) else f
        })
    }

    fun removeFromFolder(folderId: String, appKey: String) = update { s ->
        s.copy(folders = s.folders.map { f -> if (f.id == folderId) f.copy(apps = f.apps - appKey) else f })
    }

    fun renameFolder(folderId: String, name: String) = update { s ->
        s.copy(folders = s.folders.map { f -> if (f.id == folderId) f.copy(name = name.trim()) else f })
    }

    fun deleteFolder(folderId: String) = update { s ->
        s.copy(folders = s.folders.filterNot { it.id == folderId }, home = s.home - (FOLDER_PREFIX + folderId))
    }

    /** Adds a drawer filter, or replaces the one with the same id. Returns its id. */
    fun saveTag(id: String?, name: String, apps: List<String>, category: String?): String {
        val tagId = id ?: UUID.randomUUID().toString().take(8)
        val tag = DrawerTag(tagId, name.trim().ifBlank { "Untitled" }, apps.distinct(), category)
        update { s ->
            if (s.tags.any { it.id == tagId }) s.copy(tags = s.tags.map { if (it.id == tagId) tag else it })
            else s.copy(tags = s.tags + tag)
        }
        return tagId
    }

    fun deleteTag(id: String) = update { s -> s.copy(tags = s.tags.filterNot { it.id == id }) }

    /** Moves a filter one place left (-1) or right (+1). */
    fun moveTag(id: String, by: Int) = update { s ->
        val i = s.tags.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 0 || j !in s.tags.indices) s
        else s.copy(tags = s.tags.toMutableList().apply { add(j, removeAt(i)) })
    }

    /** Saves the current look as a new theme and makes it the active one. Returns its id. */
    fun saveTheme(name: String): String {
        val id = UUID.randomUUID().toString().take(8)
        update { s -> s.copy(themes = s.themes + SavedTheme(id, name.trim().ifBlank { "My theme" }, s.settings), activeTheme = id) }
        return id
    }

    /** Overwrites a saved theme with the current look. */
    fun updateTheme(id: String) = update { s ->
        s.copy(themes = s.themes.map { if (it.id == id) it.copy(look = s.settings) else it }, activeTheme = id)
    }

    fun renameTheme(id: String, name: String) = update { s ->
        s.copy(themes = s.themes.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })
    }

    fun deleteTheme(id: String) = update { s ->
        s.copy(themes = s.themes.filterNot { it.id == id }, activeTheme = if (s.activeTheme == id) "" else s.activeTheme)
    }

    /**
     * Puts on the parts of [look] that are switched on in [LauncherSettings.presetParts]
     * ([themeId] is "" for a built-in preset). Returns the state before, for undo.
     */
    fun applyLook(look: LauncherSettings, themeId: String = ""): LauncherState {
        val before = state.value
        update { s -> s.copy(settings = s.settings.withParts(s.settings.presetParts, look), activeTheme = themeId) }
        return before
    }

    /** Puts a saved theme on, by the parts switched on. Returns the state before, for undo. */
    fun applyTheme(id: String): LauncherState? {
        val theme = state.value.themes.find { it.id == id } ?: return null
        return applyLook(theme.look, id)
    }

    /** Undoes [applyLook]: the look and the active theme go back; nothing else is touched. */
    fun restoreLook(before: LauncherState) = update { s ->
        s.copy(settings = s.settings.withParts(SettingParts, before.settings), activeTheme = before.activeTheme)
    }

    /** Adds a theme someone shared as a code. Returns its id. */
    fun addTheme(name: String, look: LauncherSettings): String {
        val id = UUID.randomUUID().toString().take(8)
        update { s -> s.copy(themes = s.themes + SavedTheme(id, name.trim().ifBlank { "Shared theme" }, look)) }
        return id
    }

    fun dismissSuggestion(key: String) = update { it.copy(dismissedSuggestions = it.dismissedSuggestions + key) }

    fun keepApp(key: String) = update { it.copy(keptApps = it.keptApps + key) }

    /** Brings back every suggestion and unused app the user waved away. */
    fun resetSuggestions() = update { it.copy(dismissedSuggestions = emptySet(), keptApps = emptySet()) }

    /** Your whole setup as JSON, for a backup file. */
    fun exportJson(): String = JSONObject(encode(_state.value)).put("backupFormat", 1).toString(2)

    /** Replaces the whole setup with a backup made by [exportJson]. False if it isn't one. */
    fun importJson(raw: String): Boolean {
        val restored = try {
            val o = JSONObject(raw)
            if (!o.has("backupFormat") || !o.has("settings")) return false
            decode(o).copy(seeded = true, onboarded = true)
        } catch (e: Exception) {
            Log.w(TAG, "Not a launcher backup", e)
            return false
        }
        update { restored }
        return true
    }

    /** First run only: put a few everyday apps on the home screen. */
    fun seedHome(keys: List<String>) = update { s ->
        if (s.seeded) s else s.copy(home = (s.home + keys).distinct(), seeded = true)
    }

    private fun read(): LauncherState {
        val raw = prefs.getString(KEY, null) ?: return LauncherState()
        return try {
            decode(JSONObject(raw))
        } catch (e: Exception) {
            Log.w(TAG, "Saved launcher state is unreadable; starting fresh", e)
            // Keep it: the next change writes over the saved state, and this may be someone's whole setup.
            prefs.edit().putString(KEY_UNREADABLE, raw).apply()
            LauncherState()
        }
    }

    internal companion object {
        const val TAG = "LauncherPrefs"
        const val KEY = "state"
        const val KEY_UNREADABLE = "state_unreadable"

        fun encode(s: LauncherState): String = JSONObject().apply {
            put("home", JSONArray(s.home))
            put("hidden", JSONArray(s.hidden.toList()))
            put("renames", JSONObject().apply { s.renames.forEach { (k, v) -> put(k, v) } })
            put("folders", JSONArray().apply {
                s.folders.forEach { f ->
                    put(JSONObject().put("id", f.id).put("name", f.name).put("apps", JSONArray(f.apps)))
                }
            })
            put("launches", JSONArray(s.launches))
            put("seeded", s.seeded)
            put("onboarded", s.onboarded)
            put("dismissedSuggestions", JSONArray(s.dismissedSuggestions.toList()))
            put("keptApps", JSONArray(s.keptApps.toList()))
            put("launchHours", JSONArray(s.launchHours))
            put("categoryOverrides", JSONObject().apply { s.categoryOverrides.forEach { (k, v) -> put(k, v) } })
            put("focusApps", JSONArray(s.focusApps.toList()))
            put("tags", JSONArray().apply {
                s.tags.forEach { t ->
                    put(JSONObject().put("id", t.id).put("name", t.name).put("apps", JSONArray(t.apps)).apply {
                        t.category?.let { put("category", it) }
                    })
                }
            })
            put("themes", JSONArray().apply {
                s.themes.forEach { t -> put(JSONObject().put("id", t.id).put("name", t.name).put("look", encodeSettings(t.look))) }
            })
            put("activeTheme", s.activeTheme)
            put("settings", encodeSettings(s.settings))
        }.toString()

        fun encodeSettings(st: LauncherSettings) = JSONObject().apply {
            put("accent", st.accent)
            put("accentFromWallpaper", st.accentFromWallpaper)
            put("accent2", st.accent2)
            put("clockPlacement", st.clockPlacement.name)
            put("iconColor", st.iconColor.name)
            put("iconShape", st.iconShape.name)
            put("iconSize", st.iconSize.toDouble())
            put("iconGlow", st.iconGlow)
            put("iconPlate", st.iconPlate.name)
            put("alarmShowSource", st.alarmShowSource)
            put("alarmWithinHours", st.alarmWithinHours)
            put("alarmMutedApps", JSONArray(st.alarmMutedApps.toList()))
            put("drawerOwnTheme", st.drawerOwnTheme)
            put("drawerAccent", st.drawerAccent)
            put("drawerTint", st.drawerTint)
            put("drawerDim", st.drawerDim.toDouble())
            put("letterSize", st.letterSize.toDouble())
            put("showQuickRow", st.showQuickRow)
            put("shrinkToFit", st.shrinkToFit)
            put("glowStrength", st.glowStrength.toDouble())
            put("rotateOn", st.rotateOn)
            put("rotateSource", st.rotateSource.name)
            put("rotateAlbumId", st.rotateAlbumId)
            put("rotateAlbumName", st.rotateAlbumName)
            put("rotatePicked", JSONArray(st.rotatePicked))
            put("rotateEveryHours", st.rotateEveryHours)
            put("rotateHome", st.rotateHome)
            put("rotateLock", st.rotateLock)
            put("rotatePaired", st.rotatePaired)
            put("clockFont", st.clockFont.name)
            put("clockSize", st.clockSize.toDouble())
            put("clockAlign", st.clockAlign.name)
            put("clockStacked", st.clockStacked)
            put("clockFormat", st.clockFormat.name)
            put("showDate", st.showDate)
            put("showBattery", st.showBattery)
            put("showAlarm", st.showAlarm)
            put("homeLayout", st.homeLayout.name)
            put("appsH", st.appsH.name)
            put("appsV", st.appsV.name)
            put("appsCells", JSONArray(st.appsCells.sorted()))
            put("sectionApps", JSONObject().apply { st.sectionApps.toSortedMap().forEach { (k, v) -> put(k.toString(), v) } })
            put("arcSize", st.arcSize.toDouble())
            put("arcTrack", st.arcTrack)
            put("showSearchButton", st.showSearchButton)
            put("showNotificationPeek", st.showNotificationPeek)
            put("showNotificationDots", st.showNotificationDots)
            put("gestureSwipeDown", st.gestureSwipeDown.name)
            put("gestureSwipeDownApp", st.gestureSwipeDownApp)
            put("gestureDoubleTap", st.gestureDoubleTap.name)
            put("gestureDoubleTapApp", st.gestureDoubleTapApp)
            put("openKeyboardInDrawer", st.openKeyboardInDrawer)
            put("showLetterStrip", st.showLetterStrip)
            put("textScale", st.textScale.toDouble())
            put("showSuggestions", st.showSuggestions)
            put("usagePromptDismissed", st.usagePromptDismissed)
            put("presetParts", JSONArray(st.presetParts.map { it.name }))
            put("iconPack", st.iconPack)
            put("showNowPlaying", st.showNowPlaying)
            put("hiddenLock", st.hiddenLock)
            put("searchCalculator", st.searchCalculator)
            put("searchContacts", st.searchContacts)
            put("followRotation", st.turnWithPhone)
            put("fitWallpaperSideways", st.fitWallpaperSideways)
            put("searchButtonTypes", st.searchButtonTypes)
            put("homeSearchAlpha", st.homeSearchAlpha.toDouble())
            put("drawerSearchAlpha", st.drawerSearchAlpha.toDouble())
            put("focusSkipUntil", st.focusSkipUntil)
            put("focusWindows", JSONArray().apply {
                st.focusWindows.forEach { w -> put(JSONObject().put("days", w.days).put("start", w.start).put("end", w.end)) }
            })
            put("focusScheduled", st.focusScheduled)
            put("focusUntil", st.focusUntil)
            put("timeAwareSuggestions", st.timeAwareSuggestions)
            put("drawerView", st.drawerView.name)
            put("widgetHeight", st.widgetHeight.toDouble())
            put("widgetWidth", st.widgetWidth.toDouble())
            put("widgetAlign", st.widgetAlign.name)
            put("widgetOffsetX", st.widgetOffsetX.toDouble())
            put("widgetOffsetY", st.widgetOffsetY.toDouble())
            put("showScreenTime", st.showScreenTime)
            put("showNextEvent", st.showNextEvent)
            put("weatherLon", st.weatherLon.toDouble())
            put("weatherLat", st.weatherLat.toDouble())
            put("weatherPlace", st.weatherPlace)
            put("tempUnit", st.tempUnit.name)
            put("showWeather", st.showWeather)
            put("usageAccessAsked", st.usageAccessAsked)
        }

        fun decodeSettings(o: JSONObject): LauncherSettings {
            val d = LauncherSettings()
            fun bool(name: String, default: Boolean) = o.optBoolean(name, default)
            fun float(name: String, default: Float) =
                o.optDouble(name, default.toDouble()).toFloat().takeIf { it.isFinite() } ?: default
            // Shared codes and edited backups can hold anything: keep sizes to what home can draw.
            fun float(name: String, default: Float, range: ClosedFloatingPointRange<Float>) = float(name, default).coerceIn(range)
            return LauncherSettings(
                accent = o.optInt("accent", d.accent),
                accentFromWallpaper = bool("accentFromWallpaper", d.accentFromWallpaper),
                accent2 = o.optInt("accent2", d.accent2),
                clockPlacement = enumOr(o.optString("clockPlacement"), d.clockPlacement),
                iconColor = enumOr(o.optString("iconColor"), d.iconColor),
                iconShape = enumOr(o.optString("iconShape"), d.iconShape),
                iconSize = float("iconSize", d.iconSize, 24f..96f),
                iconGlow = bool("iconGlow", d.iconGlow),
                iconPlate = enumOr(o.optString("iconPlate"), d.iconPlate),
                alarmShowSource = bool("alarmShowSource", d.alarmShowSource),
                alarmWithinHours = o.optInt("alarmWithinHours", d.alarmWithinHours).coerceIn(1, 24),
                alarmMutedApps = o.optJSONArray("alarmMutedApps").strings().toSet(),
                drawerOwnTheme = bool("drawerOwnTheme", d.drawerOwnTheme),
                drawerAccent = o.optInt("drawerAccent", d.drawerAccent),
                drawerTint = o.optInt("drawerTint", d.drawerTint),
                drawerDim = float("drawerDim", d.drawerDim, 0f..1f),
                letterSize = float("letterSize", d.letterSize, 0.5f..2f),
                showQuickRow = bool("showQuickRow", d.showQuickRow),
                shrinkToFit = bool("shrinkToFit", d.shrinkToFit),
                glowStrength = float("glowStrength", d.glowStrength).coerceIn(0.1f, 2f),
                rotateOn = bool("rotateOn", d.rotateOn),
                rotateSource = enumOr(o.optString("rotateSource"), d.rotateSource),
                rotateAlbumId = o.optString("rotateAlbumId", d.rotateAlbumId),
                rotateAlbumName = o.optString("rotateAlbumName", d.rotateAlbumName),
                rotatePicked = o.optJSONArray("rotatePicked").strings(),
                rotateEveryHours = o.optInt("rotateEveryHours", d.rotateEveryHours).coerceIn(1, 24 * 365),
                rotateHome = bool("rotateHome", d.rotateHome),
                rotateLock = bool("rotateLock", bool("rotateLockToo", d.rotateLock)),
                rotatePaired = bool("rotatePaired", d.rotatePaired),
                clockFont = enumOr(o.optString("clockFont"), d.clockFont),
                clockSize = float("clockSize", d.clockSize, 32f..220f),
                clockAlign = enumOr(o.optString("clockAlign"), d.clockAlign),
                clockStacked = bool("clockStacked", d.clockStacked),
                clockFormat = enumOr(o.optString("clockFormat"), d.clockFormat),
                showDate = bool("showDate", d.showDate),
                showBattery = bool("showBattery", d.showBattery),
                showAlarm = bool("showAlarm", d.showAlarm),
                homeLayout = enumOr(o.optString("homeLayout"), d.homeLayout),
                // Older versions saved only which thumb the arc was for.
                appsH = enumOr(o.optString("appsH"), if (o.optString("hand") == "LEFT") HAnchor.LEFT else d.appsH),
                appsV = enumOr(o.optString("appsV"), d.appsV),
                appsCells = o.optJSONArray("appsCells")
                    ?.let { a -> List(a.length()) { a.optInt(it, -1) } }.orEmpty().filter { it in 0..8 }.toSet(),
                sectionApps = o.optJSONObject("sectionApps")?.let { m ->
                    m.keys().asSequence().mapNotNull { k ->
                        val n = m.optInt(k, 0)
                        k.toIntOrNull()?.takeIf { it in 0..8 && n in 1..99 }?.let { it to n }
                    }.toMap()
                }.orEmpty(),
                arcSize = float("arcSize", d.arcSize, 0.4f..1.1f),
                arcTrack = bool("arcTrack", d.arcTrack),
                showSearchButton = bool("showSearchButton", d.showSearchButton),
                showNotificationPeek = bool("showNotificationPeek", d.showNotificationPeek),
                showNotificationDots = bool("showNotificationDots", d.showNotificationDots),
                // Older saves had on/off switches for these two gestures.
                gestureSwipeDown = if (o.has("gestureSwipeDown")) enumOr(o.optString("gestureSwipeDown"), d.gestureSwipeDown)
                else if (o.optBoolean("swipeDownForNotifications", true)) GestureAction.NOTIFICATIONS else GestureAction.NONE,
                gestureSwipeDownApp = o.optString("gestureSwipeDownApp", ""),
                gestureDoubleTap = if (o.has("gestureDoubleTap")) enumOr(o.optString("gestureDoubleTap"), d.gestureDoubleTap)
                else if (o.optBoolean("doubleTapToLock", false)) GestureAction.LOCK else GestureAction.NONE,
                gestureDoubleTapApp = o.optString("gestureDoubleTapApp", ""),
                openKeyboardInDrawer = bool("openKeyboardInDrawer", d.openKeyboardInDrawer),
                showLetterStrip = bool("showLetterStrip", d.showLetterStrip),
                textScale = float("textScale", d.textScale, 0.7f..1.6f),
                showSuggestions = bool("showSuggestions", d.showSuggestions),
                usagePromptDismissed = bool("usagePromptDismissed", d.usagePromptDismissed),
                presetParts = o.optJSONArray("presetParts")?.strings()
                    ?.mapNotNull { n -> LookPart.entries.find { it.name == n } }?.toSet() ?: d.presetParts,
                iconPack = o.optString("iconPack", ""),
                showNowPlaying = bool("showNowPlaying", d.showNowPlaying),
                hiddenLock = bool("hiddenLock", d.hiddenLock),
                searchCalculator = bool("searchCalculator", d.searchCalculator),
                searchContacts = bool("searchContacts", d.searchContacts),
                // Saved as "turnWithPhone" (off) by one release that locked phones upright by mistake: ignored.
                turnWithPhone = bool("followRotation", d.turnWithPhone),
                fitWallpaperSideways = bool("fitWallpaperSideways", d.fitWallpaperSideways),
                searchButtonTypes = bool("searchButtonTypes", d.searchButtonTypes),
                homeSearchAlpha = float("homeSearchAlpha", d.homeSearchAlpha, 0f..1f),
                drawerSearchAlpha = float("drawerSearchAlpha", d.drawerSearchAlpha, 0f..1f),
                focusSkipUntil = o.optLong("focusSkipUntil", d.focusSkipUntil),
                focusWindows = o.optJSONArray("focusWindows")?.let { a ->
                    (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }.map { w ->
                        FocusWindow(w.optInt("days", WEEKDAYS), w.optInt("start", 9 * 60), w.optInt("end", 17 * 60))
                    }
                } ?: if (o.has("focusStart")) {
                    // Backups and settings from before several windows: one window.
                    listOf(FocusWindow(o.optInt("focusDays", WEEKDAYS), o.optInt("focusStart", 9 * 60), o.optInt("focusEnd", 17 * 60)))
                } else {
                    d.focusWindows
                },
                focusScheduled = bool("focusScheduled", d.focusScheduled),
                focusUntil = o.optLong("focusUntil", d.focusUntil),
                timeAwareSuggestions = bool("timeAwareSuggestions", d.timeAwareSuggestions),
                drawerView = enumOr(o.optString("drawerView"), d.drawerView),
                widgetHeight = float("widgetHeight", d.widgetHeight, 0f..2000f),
                widgetWidth = float("widgetWidth", d.widgetWidth).coerceIn(0f, 2000f),
                widgetAlign = enumOr(o.optString("widgetAlign"), d.widgetAlign),
                widgetOffsetX = float("widgetOffsetX", d.widgetOffsetX).coerceIn(-2000f, 2000f),
                widgetOffsetY = float("widgetOffsetY", d.widgetOffsetY).coerceIn(-2000f, 2000f),
                showScreenTime = bool("showScreenTime", d.showScreenTime),
                showNextEvent = bool("showNextEvent", d.showNextEvent),
                weatherLon = float("weatherLon", d.weatherLon),
                weatherLat = float("weatherLat", d.weatherLat),
                weatherPlace = o.optString("weatherPlace", d.weatherPlace),
                tempUnit = enumOr(o.optString("tempUnit"), d.tempUnit),
                showWeather = bool("showWeather", d.showWeather),
                usageAccessAsked = bool("usageAccessAsked", d.usageAccessAsked),
            )
        }

        fun decode(o: JSONObject): LauncherState {
            val renames = o.optJSONObject("renames")
            return LauncherState(
                home = o.optJSONArray("home").strings(),
                hidden = o.optJSONArray("hidden").strings().toSet(),
                renames = buildMap<String, String> {
                    renames?.let { r -> r.keys().forEach { k -> put(k, r.optString(k)) } }
                },
                folders = o.optJSONArray("folders").objects().map { f ->
                    Folder(f.optString("id"), f.optString("name"), f.optJSONArray("apps").strings())
                },
                launches = o.optJSONArray("launches").strings(),
                seeded = o.optBoolean("seeded", false),
                // People who already had a home screen set up don't need the welcome.
                onboarded = o.optBoolean("onboarded", o.optBoolean("seeded", false)),
                dismissedSuggestions = o.optJSONArray("dismissedSuggestions").strings().toSet(),
                keptApps = o.optJSONArray("keptApps").strings().toSet(),
                launchHours = o.optJSONArray("launchHours").let { a -> if (a == null) emptyList() else List(a.length()) { a.optInt(it, -1) } },
                categoryOverrides = buildMap<String, String> {
                    o.optJSONObject("categoryOverrides")?.let { c -> c.keys().forEach { k -> put(k, c.optString(k)) } }
                },
                focusApps = o.optJSONArray("focusApps").strings().toSet(),
                tags = o.optJSONArray("tags").objects().map { t ->
                    DrawerTag(
                        t.optString("id"),
                        t.optString("name"),
                        t.optJSONArray("apps").strings(),
                        t.optString("category").takeIf { it.isNotBlank() },
                    )
                },
                themes = o.optJSONArray("themes").objects().map { t ->
                    SavedTheme(t.optString("id"), t.optString("name"), decodeSettings(t.optJSONObject("look") ?: JSONObject()))
                },
                activeTheme = o.optString("activeTheme", ""),
                settings = decodeSettings(o.optJSONObject("settings") ?: JSONObject()),
            )
        }

        inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: default

        fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else List(length()) { optString(it) }.filter { it.isNotEmpty() }

        fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull()
    }
}
