package com.mischief.launcher.ui

import com.mischief.launcher.data.AppCategory
import com.mischief.launcher.data.AppInfo
import com.mischief.launcher.data.categorize
import com.mischief.launcher.data.categoryNamed
import com.mischief.launcher.data.FOLDER_PREFIX
import com.mischief.launcher.data.Folder
import com.mischief.launcher.notifications.NotificationCenter
import java.text.Collator

/** An app as the UI shows it: with the user's rename, if any. */
data class AppEntry(val app: AppInfo, val label: String, val category: AppCategory = AppCategory.OTHER) {
    val key: String get() = app.key
    val notificationKey: String get() = NotificationCenter.appKey(app.packageName, app.userSerial)
}

/** One row on the home screen. */
sealed interface HomeEntry {
    val key: String

    data class App(val entry: AppEntry) : HomeEntry {
        override val key: String get() = entry.key
    }

    data class FolderEntry(val folder: Folder, val apps: List<AppEntry>) : HomeEntry {
        override val key: String get() = FOLDER_PREFIX + folder.id
    }
}

/** Visible apps with renames applied, sorted the way the user's language sorts. */
fun buildEntries(
    apps: List<AppInfo>,
    hidden: Set<String>,
    renames: Map<String, String>,
    categoryOverrides: Map<String, String> = emptyMap(),
): List<AppEntry> {
    val collator = Collator.getInstance()
    return apps.asSequence()
        .filter { it.key !in hidden }
        .map {
            val category = categoryNamed(categoryOverrides[it.key])
                ?: categorize(it.declaredCategory, it.isGame, it.packageName, it.label)
            AppEntry(it, renames[it.key] ?: it.label, category)
        }
        .sortedWith { a, b -> collator.compare(a.label, b.label) }
        .toList()
}
