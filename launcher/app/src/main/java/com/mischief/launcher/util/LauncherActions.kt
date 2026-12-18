package com.mischief.launcher.util

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.SearchManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.mischief.launcher.data.AppInfo
import com.mischief.launcher.notifications.NotificationListener
import com.mischief.launcher.ui.settings.SettingsActivity

/** Everything the launcher asks the system to do. */
object LauncherActions {
    private const val TAG = "LauncherActions"

    private fun launcherApps(context: Context) = context.getSystemService(LauncherApps::class.java)

    fun launch(context: Context, app: AppInfo) {
        try {
            launcherApps(context).startMainActivity(app.component, app.user, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't launch ${app.key}", e)
            toast(context, "Can't open ${app.label}")
        }
    }

    fun appInfo(context: Context, app: AppInfo) {
        try {
            launcherApps(context).startAppDetailsActivity(app.component, app.user, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't open app info for ${app.key}", e)
        }
    }

    fun uninstall(context: Context, app: AppInfo) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.packageName, null))
            .putExtra(Intent.EXTRA_USER, app.user)
        if (!start(context, intent, quiet = true)) appInfo(context, app)
    }

    /** The app's long-press shortcuts. Only works while this is the default launcher. */
    fun shortcuts(context: Context, app: AppInfo): List<ShortcutInfo> {
        val apps = launcherApps(context)
        return try {
            if (!apps.hasShortcutHostPermission()) return emptyList()
            val query = LauncherApps.ShortcutQuery()
                .setPackage(app.packageName)
                .setActivity(app.component)
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                )
            apps.getShortcuts(query, app.user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy<ShortcutInfo>({ !it.isDeclaredInManifest }, { it.rank }))
                .take(5)
        } catch (e: Exception) {
            Log.w(TAG, "Can't read shortcuts for ${app.key}", e)
            emptyList()
        }
    }

    fun launchShortcut(context: Context, shortcut: ShortcutInfo) {
        try {
            launcherApps(context).startShortcut(shortcut, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Can't start shortcut ${shortcut.id}", e)
            toast(context, "Can't open that shortcut")
        }
    }

    /** Pulls down the notification shade. Uses a hidden but long-stable system API. */
    @SuppressLint("WrongConstant", "PrivateApi")
    fun expandNotifications(context: Context) {
        try {
            val service = context.getSystemService("statusbar") ?: return
            Class.forName("android.app.StatusBarManager")
                .getMethod("expandNotificationsPanel")
                .invoke(service)
        } catch (e: Exception) {
            Log.w(TAG, "Can't expand the notification shade", e)
        }
    }

    /** Pulls down quick settings (the toggles). Same hidden API family as [expandNotifications]. */
    @SuppressLint("WrongConstant", "PrivateApi")
    fun expandQuickSettings(context: Context) {
        try {
            val service = context.getSystemService("statusbar") ?: return
            Class.forName("android.app.StatusBarManager")
                .getMethod("expandSettingsPanel")
                .invoke(service)
        } catch (e: Exception) {
            Log.w(TAG, "Can't expand quick settings", e)
            expandNotifications(context)
        }
    }

    fun openAlarms(context: Context) {
        start(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    fun openCalendar(context: Context) {
        val uri = CalendarContract.CONTENT_URI.buildUpon()
            .appendPath("time")
            .appendPath(System.currentTimeMillis().toString())
            .build()
        start(context, Intent(Intent.ACTION_VIEW, uri))
    }

    fun webSearch(context: Context, query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val ok = start(context, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q), quiet = true)
        if (!ok) start(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
    }

    fun openSettings(context: Context) {
        start(context, Intent(context, SettingsActivity::class.java))
    }

    fun openNotificationAccessSettings(context: Context) {
        val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(context, NotificationListener::class.java).flattenToString(),
            )
        } else {
            null
        }
        if (detail == null || !start(context, detail, quiet = true)) {
            start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    /** Android's own "Home app" picker, to switch to another launcher, the stock one or this one. */
    fun openHomeSettings(context: Context) {
        if (start(context, Intent(Settings.ACTION_HOME_SETTINGS), quiet = true)) return
        if (start(context, Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS), quiet = true)) return
        start(context, Intent(Settings.ACTION_SETTINGS))
    }

    /** This launcher's own page in system settings (where "Allow restricted settings" lives). */
    fun openOwnAppInfo(context: Context) {
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }

    /** Where the user lets this launcher install its own updates. */
    fun openInstallPermissionSettings(context: Context) {
        start(context, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null)))
    }

    /** The system page where the user turns on Usage access for this launcher. */
    fun openUsageAccessSettings(context: Context) {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        if (!start(context, direct, quiet = true)) start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    /**
     * Whether this is the home app. On Android 10+ the home *role* is the truth: after a crash
     * or a "clear cache", some phones (Samsung especially) drop the preferred-activity record
     * that [PackageManager.resolveActivity] reads, while the role stays with us. Checking only
     * that record made settings say "Not your home screen yet" when it was.
     */
    fun isDefaultLauncher(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val held = runCatching {
                context.getSystemService(RoleManager::class.java)?.let { it.isRoleAvailable(RoleManager.ROLE_HOME) && it.isRoleHeld(RoleManager.ROLE_HOME) }
            }.getOrNull()
            if (held == true) return true
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return resolved?.activityInfo?.packageName == context.packageName
    }

    /** The system "Set as default home app" dialog (Android 10+), or null if not offered. */
    fun defaultLauncherRequestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val roles = context.getSystemService(RoleManager::class.java) ?: return null
        return if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
        } else {
            null
        }
    }

    /** First run: the phone, messages, browser, camera and settings apps, if found. */
    fun defaultHomeKeys(context: Context, apps: List<AppInfo>): List<String> {
        val pm = context.packageManager
        val personal = apps.filter { !it.isWorkProfile }
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Settings.ACTION_SETTINGS),
        )
        return intents.mapNotNull { intent ->
            val pkg = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            personal.firstOrNull { it.packageName == pkg }?.key
        }.distinct()
    }

    /** Next alarm's time in millis, if one is set within the next day. */
    /** The phone's next alarm, and the app that set it when that isn't the clock app. */
    data class NextAlarm(val time: Long, val setBy: String?, val pkg: String? = null)

    /**
     * The next alarm within a day. Android reports whichever app scheduled the soonest
     * "alarm clock" (reminders, calendars and bedtime apps can too), so [NextAlarm.setBy]
     * names that app unless it's a clock app.
     */
    fun nextAlarmWithinADay(context: Context, withinHours: Int = 24, muted: Set<String> = emptySet()): NextAlarm? {
        val info = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return null
        val time = info.triggerTime
        if (time - System.currentTimeMillis() !in 0..withinHours.coerceIn(1, 24) * 60 * 60 * 1000L) return null
        val pkg = info.showIntent?.creatorPackage
        if (pkg != null && pkg in muted) return null
        val setBy = pkg?.takeUnless { isClockApp(context, it) }?.let { p ->
            runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString()
            }.getOrNull()
        }
        return NextAlarm(time, setBy, pkg)
    }

    /**
     * Apps that may set alarms, for picking which ones show: clock and calendar apps, plus
     * whichever app set the next alarm right now. Package name to label, A-Z.
     */
    fun alarmApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val found = LinkedHashSet<String>()
        runCatching {
            pm.queryIntentActivities(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0).forEach { found += it.activityInfo.packageName }
            pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()), 0)
                .forEach { found += it.activityInfo.packageName }
        }
        context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.showIntent?.creatorPackage?.let { found += it }
        return found.mapNotNull { p ->
            runCatching { p to pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrNull()
        }.sortedBy { it.second.lowercase() }
    }

    private fun isClockApp(context: Context, pkg: String): Boolean {
        if (pkg.contains("clock", ignoreCase = true) || pkg.contains("alarm", ignoreCase = true)) return true
        return runCatching {
            context.packageManager.queryIntentActivities(Intent(AlarmClock.ACTION_SHOW_ALARMS), 0)
                .any { it.activityInfo.packageName == pkg }
        }.getOrDefault(false)
    }

    fun start(context: Context, intent: Intent, quiet: Boolean = false): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        if (!quiet) toast(context, "No app can do that")
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "Not allowed to start $intent", e)
        if (!quiet) toast(context, "Not allowed")
        false
    }

    private fun toast(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }
}
