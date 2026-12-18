package com.mischief.launcher.data

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The widgets on the home screen, top to bottom, and where each sits. Widget ids belong to
 * this phone, so they're kept here rather than in [LauncherPrefs] (and left out of backups).
 *
 * Adding one: [allocate] an id, [bindIfAllowed] (Android asks the user the first time, with
 * [bindIntent]), then [needsConfigure] / [startConfigure], then [commit] or [discard]. Call
 * [replaceNext] first to swap a widget out instead of adding another.
 */
class WidgetSlot(private val context: Context) {
    private val prefs = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    val host = AppWidgetHost(context, HOST_ID)

    private val _ids = MutableStateFlow(readIds())
    /** The widgets on home, top to bottom. */
    val ids: StateFlow<List<Int>> = _ids.asStateFlow()

    private val _placements = MutableStateFlow(_ids.value.associateWith { WidgetPlacement.decode(prefs.getString(placeKey(it), null)) })
    val placements: StateFlow<Map<Int, WidgetPlacement>> = _placements.asStateFlow()

    /** Set while a widget's own setup screen is open. */
    private var configuring: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    /** The widget the next [commit] replaces, if any. */
    private var replacing: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    private fun readIds(): List<Int> {
        val list = prefs.getString(KEY_IDS, null)?.split(',')?.mapNotNull { it.trim().toIntOrNull() }
        if (list != null) return list.filter { it != AppWidgetManager.INVALID_APPWIDGET_ID }.distinct()
        // Before there could be several: one id under "id".
        val old = prefs.getInt(KEY_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return if (old == AppWidgetManager.INVALID_APPWIDGET_ID) emptyList() else listOf(old)
    }

    private fun placeKey(id: Int) = "place_$id"

    private fun saveIds(list: List<Int>) {
        _ids.value = list
        prefs.edit().putString(KEY_IDS, list.joinToString(",")).remove(KEY_ID).apply()
    }

    fun info(id: Int): AppWidgetProviderInfo? =
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) null
        else runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

    fun placement(id: Int): WidgetPlacement = _placements.value[id] ?: WidgetPlacement()

    fun place(id: Int, change: (WidgetPlacement) -> WidgetPlacement) {
        val next = change(placement(id))
        _placements.value = _placements.value + (id to next)
        prefs.edit().putString(placeKey(id), next.encode()).apply()
    }

    /**
     * Moves the frame the single widget had in settings onto it, once. Returns true if it did,
     * so the caller can clear the old fields.
     */
    fun adoptLegacyPlacement(legacy: WidgetPlacement): Boolean {
        if (prefs.getBoolean(KEY_ADOPTED, false)) return false
        prefs.edit().putBoolean(KEY_ADOPTED, true).apply()
        val first = _ids.value.firstOrNull() ?: return false
        if (legacy.isDefault || prefs.contains(placeKey(first))) return false
        place(first) { legacy }
        return true
    }

    /** The next [commit] swaps [id] out, keeping its spot and placement. */
    fun replaceNext(id: Int) { replacing = id }

    /** Widgets made for home screens, from every installed app. */
    fun providers(): List<AppWidgetProviderInfo> = runCatching {
        manager.installedProviders.filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
    }.getOrDefault(emptyList())

    fun allocate(): Int = host.allocateAppWidgetId()

    fun bindIfAllowed(id: Int, provider: AppWidgetProviderInfo): Boolean = runCatching {
        manager.bindAppWidgetIdIfAllowed(id, provider.profile, provider.provider, null)
    }.getOrDefault(false)

    /** Android's "Allow Mischief to create widgets?" prompt. */
    fun bindIntent(id: Int, provider: AppWidgetProviderInfo): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, provider.profile)

    /** Whether the widget has a setup screen that must run before it's shown. */
    fun needsConfigure(provider: AppWidgetProviderInfo): Boolean {
        if (provider.configure == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val optional = provider.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
            val reconfigurable = provider.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
            if (optional && reconfigurable) return false
        }
        return true
    }

    /** Opens the widget's setup screen. The result comes back through [onActivityResult]. */
    fun startConfigure(activity: Activity, id: Int) {
        configuring = id
        try {
            host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQUEST_CONFIGURE, null)
        } catch (e: Exception) {
            // No setup screen we can open: show the widget as it is.
            Log.w(TAG, "Couldn't open widget setup", e)
            configuring = AppWidgetManager.INVALID_APPWIDGET_ID
            commit(id)
        }
    }

    /** Call from the activity's onActivityResult. Returns true if it was the widget setup. */
    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_CONFIGURE) return false
        val id = configuring
        configuring = AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return true
        if (resultCode == Activity.RESULT_OK) commit(id) else discard(id)
        return true
    }

    /** Puts widget [id] on the home screen: under the others, or in place of [replaceNext]'s. */
    fun commit(id: Int) {
        val old = replacing
        replacing = AppWidgetManager.INVALID_APPWIDGET_ID
        val list = _ids.value
        if (old != AppWidgetManager.INVALID_APPWIDGET_ID && old != id && old in list) {
            place(id) { placement(old) }
            saveIds(list.map { if (it == old) id else it })
            forget(old)
        } else if (id !in list) {
            saveIds(list + id)
        }
    }

    /** Frees an id that won't be shown. */
    fun discard(id: Int) {
        replacing = AppWidgetManager.INVALID_APPWIDGET_ID // the add was called off
        runCatching { host.deleteAppWidgetId(id) }
    }

    private fun forget(id: Int) {
        _placements.value = _placements.value - id
        prefs.edit().remove(placeKey(id)).apply()
        runCatching { host.deleteAppWidgetId(id) }
    }

    fun remove(id: Int) {
        if (id !in _ids.value) return
        saveIds(_ids.value - id)
        forget(id)
    }

    /** Moves a widget up (-1) or down (+1) the stack. */
    fun move(id: Int, by: Int) {
        val list = _ids.value.toMutableList()
        val from = list.indexOf(id)
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.removeAt(from)
        list.add(to, id)
        saveIds(list)
    }

    /** Drops widgets whose app was uninstalled. */
    fun dropIfGone() {
        _ids.value.filter { info(it) == null }.forEach { remove(it) }
    }

    fun startListening() {
        runCatching { host.startListening() }.onFailure { Log.w(TAG, "startListening failed", it) }
    }

    fun stopListening() {
        runCatching { host.stopListening() }
    }

    companion object {
        private const val TAG = "WidgetSlot"
        private const val KEY_ID = "id"
        private const val KEY_IDS = "ids"
        private const val KEY_ADOPTED = "adopted_legacy_frame"
        /** Enough for a few at once: more would push the apps off the screen. */
        const val MAX_WIDGETS = 6
        const val HOST_ID = 0x4D49 // "MI"
        const val REQUEST_CONFIGURE = 0x4D4A
    }
}
