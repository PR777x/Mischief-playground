package com.mischief.launcher.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Home-screen entries that are folders are stored as this prefix plus the folder id. */
const val FOLDER_PREFIX = "folder:"

enum class ClockFormat { SYSTEM, H12, H24 }

data class Folder(val id: String, val name: String, val apps: List<String>)

data class LauncherSettings(
    val iconStyle: IconStyle = IconStyle.MONOCHROME,
    val homeLabels: Boolean = true,
    val textScale: Float = 1f,
    val alignRight: Boolean = false,
    val clockFormat: ClockFormat = ClockFormat.SYSTEM,
    val showNotifications: Boolean = true,
    val showNotificationApps: Boolean = true,
    val swipeDownForNotifications: Boolean = true,
    val showSearchButton: Boolean = true,
)

data class LauncherState(
    /** Home screen, top to bottom: app keys and "folder:<id>" entries. */
    val home: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val renames: Map<String, String> = emptyMap(),
    val folders: List<Folder> = emptyList(),
    val settings: LauncherSettings = LauncherSettings(),
    /** True once the home screen got its first-run defaults. */
    val seeded: Boolean = false,
)

/**
 * Everything the user has set up, saved as one JSON document in SharedPreferences.
 * Read it through [state]; change it through the methods below, which save at once.
 */
class LauncherPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<LauncherState> = _state.asStateFlow()

    fun update(transform: (LauncherState) -> LauncherState) {
        val next = _state.updateAndGet(transform)
        prefs.edit().putString(KEY, encode(next)).apply()
    }

    fun updateSettings(transform: (LauncherSettings) -> LauncherSettings) =
        update { it.copy(settings = transform(it.settings)) }

    fun toggleHome(key: String) = update { s ->
        s.copy(home = if (key in s.home) s.home - key else s.home + key)
    }

    fun moveOnHome(key: String, delta: Int) = update { s ->
        val from = s.home.indexOf(key)
        val to = from + delta
        if (from < 0 || to !in s.home.indices) s
        else s.copy(home = s.home.toMutableList().apply { add(to, removeAt(from)) })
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
            LauncherState()
        }
    }

    private companion object {
        const val TAG = "LauncherPrefs"
        const val KEY = "state"

        fun encode(s: LauncherState): String = JSONObject().apply {
            put("home", JSONArray(s.home))
            put("hidden", JSONArray(s.hidden.toList()))
            put("renames", JSONObject().apply { s.renames.forEach { (k, v) -> put(k, v) } })
            put("folders", JSONArray().apply {
                s.folders.forEach { f ->
                    put(JSONObject().put("id", f.id).put("name", f.name).put("apps", JSONArray(f.apps)))
                }
            })
            put("seeded", s.seeded)
            val st = s.settings
            put("settings", JSONObject().apply {
                put("iconStyle", st.iconStyle.name)
                put("homeLabels", st.homeLabels)
                put("textScale", st.textScale.toDouble())
                put("alignRight", st.alignRight)
                put("clockFormat", st.clockFormat.name)
                put("showNotifications", st.showNotifications)
                put("showNotificationApps", st.showNotificationApps)
                put("swipeDownForNotifications", st.swipeDownForNotifications)
                put("showSearchButton", st.showSearchButton)
            })
        }.toString()

        fun decode(o: JSONObject): LauncherState {
            val d = LauncherSettings()
            val st = o.optJSONObject("settings") ?: JSONObject()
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
                seeded = o.optBoolean("seeded", false),
                settings = LauncherSettings(
                    iconStyle = enumOr(st.optString("iconStyle"), d.iconStyle),
                    homeLabels = st.optBoolean("homeLabels", d.homeLabels),
                    textScale = st.optDouble("textScale", d.textScale.toDouble()).toFloat(),
                    alignRight = st.optBoolean("alignRight", d.alignRight),
                    clockFormat = enumOr(st.optString("clockFormat"), d.clockFormat),
                    showNotifications = st.optBoolean("showNotifications", d.showNotifications),
                    showNotificationApps = st.optBoolean("showNotificationApps", d.showNotificationApps),
                    swipeDownForNotifications = st.optBoolean("swipeDownForNotifications", d.swipeDownForNotifications),
                    showSearchButton = st.optBoolean("showSearchButton", d.showSearchButton),
                ),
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
