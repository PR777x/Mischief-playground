package com.mischief.launcher.data

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.Log
import android.view.inputmethod.InputMethodManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How one app was used: opens and screen time over the recent window, and when it was last open. */
data class AppUsage(val opens: Int = 0, val foregroundMs: Long = 0L, val lastUsed: Long = 0L)

/** Phone-wide app usage, from Android's usage stats. Keyed by package name. */
data class UsageSnapshot(
    /** Opens and screen time over the last [UsageRepository.RECENT_DAYS] days. */
    val recent: Map<String, AppUsage>,
    /** When each app was last in the foreground, over the last [UsageRepository.HISTORY_DAYS] days. */
    val lastUsed: Map<String, Long>,
    /** Never suggested for uninstalling: launchers, keyboards, the default phone and SMS apps. */
    val protectedPackages: Set<String>,
    val takenAt: Long,
    /** Opens over the recent window by hour of day (24 slots), for time-of-day suggestions. */
    val hourlyOpens: Map<String, IntArray> = emptyMap(),
)

/**
 * Reads which apps you use, across the whole phone (not only what you open from this
 * launcher). Needs "Usage access", which the user grants in system settings; without it
 * [snapshot] stays null.
 */
class UsageRepository(private val context: Context) {
    private val _snapshot = MutableStateFlow<UsageSnapshot?>(null)
    val snapshot: StateFlow<UsageSnapshot?> = _snapshot.asStateFlow()

    private val _hasAccess = MutableStateFlow(false)
    val hasAccess: StateFlow<Boolean> = _hasAccess.asStateFlow()

    private val lock = Mutex()

    /** Whether the user has granted usage access. Cheap; call it on every resume. */
    fun checkAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        val granted = if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
        _hasAccess.value = granted
        if (!granted) _snapshot.value = null
        return granted
    }

    /** Reads fresh numbers, unless the last read is less than [maxAgeMs] old. */
    suspend fun refresh(maxAgeMs: Long = 10 * MINUTE) = lock.withLock {
        if (!checkAccess()) return@withLock
        val now = System.currentTimeMillis()
        val last = _snapshot.value
        if (last != null && now - last.takenAt < maxAgeMs) return@withLock
        val fresh = withContext(Dispatchers.IO) {
            runCatching { read(now) }.onFailure { Log.w(TAG, "Couldn't read usage stats", it) }.getOrNull()
        }
        if (fresh != null) _snapshot.value = fresh
    }

    /** Space each app takes (the app plus its data and cache), for the packages given. */
    suspend fun appSizes(packages: Collection<String>): Map<String, Long> = withContext(Dispatchers.IO) {
        if (packages.isEmpty() || !_hasAccess.value) return@withContext emptyMap()
        val storage = context.getSystemService(StorageStatsManager::class.java)
        val pm = context.packageManager
        val user = Process.myUserHandle()
        packages.mapNotNull { pkg ->
            runCatching {
                val uuid = pm.getApplicationInfo(pkg, 0).storageUuid
                val stats = storage.queryStatsForPackage(uuid, pkg, user)
                pkg to stats.appBytes + stats.dataBytes
            }.getOrNull()
        }.toMap()
    }

    /** Screen time since midnight, not counting home screens; null without usage access. */
    suspend fun screenTimeToday(now: Long = System.currentTimeMillis()): Long? = withContext(Dispatchers.IO) {
        if (!_hasAccess.value) return@withContext null
        runCatching {
            val start = startOfDay(now)
            val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(start, now)
            val event = UsageEvents.Event()
            val ticks = ArrayList<UsageTick>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == TICK_FOREGROUND || event.eventType == TICK_BACKGROUND || event.eventType == TICK_SCREEN_OFF) {
                    ticks += UsageTick(event.packageName, event.eventType, event.timeStamp)
                }
            }
            screenTime(ticks, start, now, homePackages())
        }.onFailure { Log.w(TAG, "Couldn't read screen time", it) }.getOrNull()
    }

    private fun homePackages(): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.queryIntentActivities(home, 0).mapTo(HashSet()) { it.activityInfo.packageName } +
            context.packageName
    }

    private fun read(now: Long): UsageSnapshot {
        val usm = context.getSystemService(UsageStatsManager::class.java)
        val recentStart = now - RECENT_DAYS * DAY

        // An "open" is the app coming to the front after something else was there.
        val opens = HashMap<String, Int>()
        val hourly = HashMap<String, IntArray>()
        val clock = java.util.Calendar.getInstance()
        val events = usm.queryEvents(recentStart, now)
        val event = UsageEvents.Event()
        var front: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == FOREGROUND && event.packageName != front) {
                front = event.packageName
                opens.merge(event.packageName, 1, Int::plus)
                clock.timeInMillis = event.timeStamp
                hourly.getOrPut(event.packageName) { IntArray(24) }[clock.get(java.util.Calendar.HOUR_OF_DAY)]++
            }
        }

        val recentStats = usm.queryAndAggregateUsageStats(recentStart, now)
        val history = usm.queryAndAggregateUsageStats(now - HISTORY_DAYS * DAY, now)
        val lastUsed = history.mapValues { (_, s) -> s.lastTimeUsed }.filterValues { it in 1..now }
        val recent = (opens.keys + recentStats.keys).associateWith { pkg ->
            AppUsage(
                opens = opens[pkg] ?: 0,
                foregroundMs = recentStats[pkg]?.totalTimeInForeground ?: 0L,
                lastUsed = lastUsed[pkg] ?: 0L,
            )
        }
        return UsageSnapshot(recent, lastUsed, protectedPackages(), now, hourly)
    }

    private fun protectedPackages(): Set<String> = buildSet {
        addAll(homePackages())
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.forEach { add(it.packageName) }
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()?.let(::add)
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()?.let(::add)
    }

    companion object {
        private const val TAG = "UsageRepository"
        const val RECENT_DAYS = 14L
        const val HISTORY_DAYS = 90L
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE

        /** ACTIVITY_RESUMED from API 29, MOVE_TO_FOREGROUND before: the same value. */
        private const val FOREGROUND = 1
    }
}
