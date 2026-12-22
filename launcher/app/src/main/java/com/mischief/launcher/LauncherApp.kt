package com.mischief.launcher

import android.app.Application
import android.content.Context
import com.mischief.launcher.data.AppRepository
import com.mischief.launcher.data.ClockAlign
import com.mischief.launcher.data.CrashLog
import com.mischief.launcher.data.legacyWidgetPlacement
import com.mischief.launcher.data.IconLoader
import com.mischief.launcher.data.LauncherPrefs
import com.mischief.launcher.data.UsageRepository
import com.mischief.launcher.data.WeatherRepository
import com.mischief.launcher.data.WidgetSlot
import com.mischief.launcher.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Holds the launcher's long-lived singletons. Reach it with [Context.launcherApp]. */
class LauncherApp : Application() {
    lateinit var repository: AppRepository
        private set
    lateinit var prefs: LauncherPrefs
        private set
    lateinit var icons: IconLoader
        private set
    lateinit var usage: UsageRepository
        private set
    lateinit var updater: Updater
        private set
    lateinit var weather: WeatherRepository
        private set
    lateinit var widgets: WidgetSlot
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        prefs = LauncherPrefs(this)
        repository = AppRepository(this)
        icons = IconLoader(this, repository)
        usage = UsageRepository(this)
        updater = Updater(this)
        weather = WeatherRepository(this)
        widgets = WidgetSlot(this)
        // The single widget's frame used to live in settings: give it to that widget.
        if (widgets.adoptLegacyPlacement(prefs.state.value.settings.legacyWidgetPlacement())) {
            prefs.updateSettings { it.copy(widgetWidth = 0f, widgetHeight = 0f, widgetAlign = ClockAlign.CENTER, widgetOffsetX = 0f, widgetOffsetY = 0f) }
        }
        // An installed or updated app may have a new icon, and the icon pack itself may have changed.
        scope.launch { repository.changed.collect { icons.packageChanged(it, prefs.state.value.settings.iconPack) } }
        // Follow the icon pack picked in settings.
        scope.launch { prefs.state.map { it.settings.iconPack }.distinctUntilChanged().collect { icons.usePack(it) } }
    }
}

val Context.launcherApp: LauncherApp
    get() = applicationContext as LauncherApp
