package com.mischief.launcher

import android.app.Application
import android.content.Context
import com.mischief.launcher.data.AppRepository
import com.mischief.launcher.data.CrashLog
import com.mischief.launcher.data.IconLoader
import com.mischief.launcher.data.LauncherPrefs
import com.mischief.launcher.data.UsageRepository
import com.mischief.launcher.data.WeatherRepository
import com.mischief.launcher.data.WidgetSlot
import com.mischief.launcher.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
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
        // An installed or updated app may have a new icon: drop cached ones.
        scope.launch { repository.apps.drop(1).collect { icons.clear() } }
    }
}

val Context.launcherApp: LauncherApp
    get() = applicationContext as LauncherApp
