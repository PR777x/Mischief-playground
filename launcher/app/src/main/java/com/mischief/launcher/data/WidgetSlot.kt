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
 * The one widget the home screen can hold. Widget ids belong to this phone, so they're kept
 * here rather than in [LauncherPrefs] (and left out of backups).
 *
 * Adding one: [allocate] an id, [bindIfAllowed] (Android asks the user the first time, with
 * [bindIntent]), then [needsConfigure] / [startConfigure], then [commit] or [discard].
 */
class WidgetSlot(private val context: Context) {
    private val prefs = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    val host = AppWidgetHost(context, HOST_ID)

    private val _widgetId = MutableStateFlow(prefs.getInt(KEY_ID, AppWidgetManager.INVALID_APPWIDGET_ID))
    /** The widget on the home screen, or [AppWidgetManager.INVALID_APPWIDGET_ID]. */
    val widgetId: StateFlow<Int> = _widgetId.asStateFlow()

    /** Set while a widget's own setup screen is open. */
    private var configuring: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    fun info(id: Int = _widgetId.value): AppWidgetProviderInfo? =
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) null
        else runCatching { manager.getAppWidgetInfo(id) }.getOrNull()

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

    /** Puts widget [id] on the home screen, replacing the one there. */
    fun commit(id: Int) {
        val old = _widgetId.value
        _widgetId.value = id
        prefs.edit().putInt(KEY_ID, id).apply()
        if (old != AppWidgetManager.INVALID_APPWIDGET_ID && old != id) discard(old)
    }

    /** Frees an id that won't be shown. */
    fun discard(id: Int) {
        runCatching { host.deleteAppWidgetId(id) }
    }

    fun remove() {
        val old = _widgetId.value
        _widgetId.value = AppWidgetManager.INVALID_APPWIDGET_ID
        prefs.edit().remove(KEY_ID).apply()
        if (old != AppWidgetManager.INVALID_APPWIDGET_ID) discard(old)
    }

    /** Drops the widget if its app was uninstalled. */
    fun dropIfGone() {
        if (_widgetId.value != AppWidgetManager.INVALID_APPWIDGET_ID && info() == null) remove()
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
        const val HOST_ID = 0x4D49 // "MI"
        const val REQUEST_CONFIGURE = 0x4D4A
    }
}
