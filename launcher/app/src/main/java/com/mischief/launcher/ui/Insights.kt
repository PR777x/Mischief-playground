package com.mischief.launcher.ui

import com.mischief.launcher.data.AppFacts
import com.mischief.launcher.data.AppUsage
import java.util.Locale
import kotlin.math.max

/** An app that has earned a spot on the home screen, and the numbers behind it. */
data class HomeSuggestion<T>(val item: T, val opens: Int, val minutes: Int) {
    val score: Float get() = opens + minutes / 5f
}

/** An app you don't open. [lastUsed] is null when there's no use in the whole usage history. */
data class UnusedApp<T>(val item: T, val lastUsed: Long?, val sizeBytes: Long? = null)

/** Fewer opens than this over the window and an app isn't worth suggesting. */
const val MIN_SUGGESTION_OPENS = 3

/** Not opened for this long counts as unused. */
const val UNUSED_AFTER_DAYS = 30

private const val DAY_MS = 24L * 60 * 60 * 1000

/**
 * The apps you open most that aren't on your home screen yet, best first.
 *
 * [usage] is phone-wide usage by package (null without usage access); [launches] counts
 * opens from this launcher by app key, and is all there is to go on without usage access.
 * Apps in [onHome] (directly or in a folder there) or [dismissed] are left out, and so is
 * any app with another entry point already on home. Work-profile apps only count launches,
 * since phone-wide usage is for the personal profile.
 */
fun <T> suggestForHome(
    apps: List<T>,
    facts: (T) -> AppFacts,
    onHome: Set<String>,
    dismissed: Set<String>,
    usage: Map<String, AppUsage>?,
    launches: Map<String, Int>,
    limit: Int = 5,
): List<HomeSuggestion<T>> {
    val homeApps = apps.map(facts).filter { it.key in onHome }.map { it.packageName to it.isWorkProfile }.toSet()
    return apps
        .filter { item ->
            val f = facts(item)
            f.key !in onHome && f.key !in dismissed && (f.packageName to f.isWorkProfile) !in homeApps
        }
        .map { item ->
            val f = facts(item)
            val phone = if (f.isWorkProfile) null else usage?.get(f.packageName)
            HomeSuggestion(
                item = item,
                opens = max(phone?.opens ?: 0, launches[f.key] ?: 0),
                minutes = ((phone?.foregroundMs ?: 0L) / 60_000L).toInt(),
            )
        }
        .filter { it.opens >= MIN_SUGGESTION_OPENS }
        // One suggestion per app, even when it has several icons in the app list.
        .groupBy { facts(it.item).let { f -> f.packageName to f.isWorkProfile } }
        .map { (_, same) -> same.maxBy { launches[facts(it.item).key] ?: 0 } }
        .sortedByDescending { it.score }
        .take(limit)
}

/**
 * Apps not opened in [afterDays] days, oldest first: the ones worth uninstalling.
 *
 * [lastUsed] is the last time each package was in the foreground. Left out: system apps,
 * work-profile apps, [protectedPackages] (launchers, keyboards, phone and SMS apps), apps
 * the user chose to keep, and apps installed too recently to judge. With no usage data at
 * all, nothing is called unused.
 */
fun <T> findUnused(
    apps: List<T>,
    facts: (T) -> AppFacts,
    lastUsed: Map<String, Long>,
    protectedPackages: Set<String>,
    kept: Set<String>,
    now: Long,
    afterDays: Int = UNUSED_AFTER_DAYS,
): List<UnusedApp<T>> {
    if (lastUsed.isEmpty()) return emptyList()
    val cutoff = now - afterDays * DAY_MS
    val keptPackages = apps.map(facts).filter { it.key in kept }.map { it.packageName }.toSet()
    return apps
        .filter { item ->
            val f = facts(item)
            !f.isWorkProfile && !f.isSystem &&
                f.packageName !in protectedPackages && f.packageName !in keptPackages &&
                f.installTime < cutoff && (lastUsed[f.packageName] ?: 0L) < cutoff
        }
        .distinctBy { facts(it).packageName }
        .map { UnusedApp(it, lastUsed[facts(it).packageName]?.takeIf { t -> t > 0 }) }
        .sortedBy { it.lastUsed ?: 0L }
}

/** "Last opened 47 days ago", or "Not opened in 3 months" with no use on record. */
fun unusedLabel(lastUsed: Long?, now: Long): String {
    if (lastUsed == null) return "Not opened in 3 months"
    val days = ((now - lastUsed) / DAY_MS).coerceAtLeast(1)
    return "Last opened $days days ago"
}

/** "42 opens", or the screen time when it says more: "3h 10m". */
fun usageLabel(opens: Int, minutes: Int): String = when {
    minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
    else -> "$opens opens"
}

/** Bytes as "860 KB", "212 MB" or "1.4 GB". */
fun formatBytes(bytes: Long): String {
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1 -> String.format(Locale.US, "%.1f GB", gb)
        mb >= 1 -> String.format(Locale.US, "%.0f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}

/** How often an app is opened around [hour]: that hour counts in full, the hours on either side half. */
fun nearHour(counts: IntArray?, hour: Int): Float {
    if (counts == null || counts.size != 24) return 0f
    return counts[hour] + 0.5f * (counts[(hour + 23) % 24] + counts[(hour + 1) % 24])
}

/** Launches from this launcher as 24 hourly counts per app key. Launches with no hour (-1) are skipped. */
fun hourlyLaunches(launches: List<String>, hours: List<Int>): Map<String, IntArray> {
    val result = HashMap<String, IntArray>()
    launches.zip(hours).forEach { (key, hour) ->
        if (hour in 0..23) result.getOrPut(key) { IntArray(24) }[hour]++
    }
    return result
}

/**
 * The suggestion chips: the apps you open most, best first. With [timeAware], what you
 * usually open around [hour] counts for much more, so mornings and evenings get different
 * chips. Phone-wide numbers are by package (personal profile only); launcher numbers by app
 * key, and they count double since they're opens from right here.
 */
fun <T> rankForNow(
    apps: List<T>,
    facts: (T) -> AppFacts,
    phoneTotals: Map<String, Int>?,
    phoneHourly: Map<String, IntArray>?,
    launchTotals: Map<String, Int>,
    launchHourly: Map<String, IntArray>,
    hour: Int,
    timeAware: Boolean,
    limit: Int = 8,
): List<T> = apps
    .map { item ->
        val f = facts(item)
        val phoneTotal = if (f.isWorkProfile) 0 else phoneTotals?.get(f.packageName) ?: 0
        val total = phoneTotal + 2f * (launchTotals[f.key] ?: 0)
        val near = (if (f.isWorkProfile) 0f else nearHour(phoneHourly?.get(f.packageName), hour)) +
            2f * nearHour(launchHourly[f.key], hour)
        item to if (timeAware) 2f * near + total / 4f else total
    }
    .filter { it.second > 0f }
    .sortedByDescending { it.second }
    .map { it.first }
    .distinctBy { facts(it).let { f -> f.packageName to f.isWorkProfile } }
    .take(limit)
