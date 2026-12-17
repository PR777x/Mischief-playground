package com.mischief.launcher.data

import android.content.ComponentName
import android.os.UserHandle

/** What the suggestion logic needs to know about an app (kept small so tests can fake it). */
interface AppFacts {
    val key: String
    val packageName: String
    val isWorkProfile: Boolean
    val isSystem: Boolean
    val installTime: Long
}

/** One launchable activity, in the personal or the work profile. */
data class AppInfo(
    /** Stable id used in saved settings: "package/class#userSerial". */
    override val key: String,
    override val packageName: String,
    val className: String,
    /** The label the app itself declares. Renames are applied in the UI. */
    val label: String,
    val user: UserHandle,
    val userSerial: Long,
    override val isWorkProfile: Boolean,
    override val installTime: Long,
    /** Part of the phone's system image: can't be fully uninstalled. */
    override val isSystem: Boolean = false,
    /** ApplicationInfo.category, or -1 if the app doesn't say. */
    val declaredCategory: Int = -1,
    val isGame: Boolean = false,
) : AppFacts {
    val component: ComponentName get() = ComponentName(packageName, className)

    companion object {
        fun keyOf(packageName: String, className: String, userSerial: Long) =
            "$packageName/$className#$userSerial"
    }
}
