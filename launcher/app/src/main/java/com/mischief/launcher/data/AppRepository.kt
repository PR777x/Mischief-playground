package com.mischief.launcher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps an up-to-date list of every launchable app in every profile (personal and work),
 * and reloads it whenever apps are installed, removed, updated or a profile changes.
 */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val activityInfos = ConcurrentHashMap<String, LauncherActivityInfo>()

    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())

    /** Every launchable app, unsorted. Hidden apps and renames are applied by the UI. */
    val apps: StateFlow<List<AppInfo>> = _apps.asStateFlow()

    private val _changed = MutableSharedFlow<String>(extraBufferCapacity = 64)

    /** A package that was just installed, updated or removed, once [apps] is up to date. */
    val changed: SharedFlow<String> = _changed.asSharedFlow()
    private val changedPackages = ConcurrentLinkedQueue<String>()

    private fun refresh(packageName: String) {
        changedPackages += packageName
        refresh()
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackageAdded(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) = refresh()
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            for (request in refreshRequests) {
                _apps.value = load()
                while (true) _changed.emit(changedPackages.poll() ?: break)
            }
        }
        refresh()
    }

    fun refresh() {
        refreshRequests.trySend(Unit)
    }

    /** The system's record for an app, used to load its icon. */
    fun activityInfo(key: String): LauncherActivityInfo? = activityInfos[key]

    /** Whether "pkg/cls" is itself one of the launchable apps in profile [serial]. */
    fun isLaunchable(component: String, serial: Long): Boolean =
        activityInfos.containsKey(AppInfo.keyOf(component.substringBefore('/'), component.substringAfter('/'), serial))

    private fun load(): List<AppInfo> {
        val me = Process.myUserHandle()
        val result = ArrayList<AppInfo>()
        val infos = HashMap<String, LauncherActivityInfo>()
        for (user in userManager.userProfiles) {
            val serial = userManager.getSerialNumberForUser(user)
            val activities = try {
                launcherApps.getActivityList(null, user)
            } catch (e: SecurityException) {
                Log.w(TAG, "Can't list apps for $user", e)
                emptyList()
            }
            for (info in activities) {
                val component = info.componentName
                // Our own settings entry is reachable from the drawer's "Launcher settings" row.
                if (component.packageName == context.packageName) continue
                val key = AppInfo.keyOf(component.packageName, component.className, serial)
                infos[key] = info
                result += AppInfo(
                    key = key,
                    packageName = component.packageName,
                    className = component.className,
                    label = info.label?.toString()?.trim().orEmpty().ifEmpty { component.packageName },
                    user = user,
                    userSerial = serial,
                    isWorkProfile = user != me,
                    installTime = info.firstInstallTime,
                    isSystem = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    declaredCategory = info.applicationInfo.category,
                    isGame = info.applicationInfo.isGameFlag(),
                )
            }
        }
        activityInfos.keys.retainAll(infos.keys)
        activityInfos.putAll(infos)
        return result
    }

    private companion object {
        const val TAG = "AppRepository"

        /** The old "is a game" flag, still set by many games that declare no category. */
        @Suppress("DEPRECATION")
        fun ApplicationInfo.isGameFlag(): Boolean = flags and ApplicationInfo.FLAG_IS_GAME != 0
    }
}
