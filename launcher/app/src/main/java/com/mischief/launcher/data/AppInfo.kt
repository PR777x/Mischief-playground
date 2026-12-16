package com.mischief.launcher.data

import android.content.ComponentName
import android.os.UserHandle

/** One launchable activity, in the personal or the work profile. */
data class AppInfo(
    /** Stable id used in saved settings: "package/class#userSerial". */
    val key: String,
    val packageName: String,
    val className: String,
    /** The label the app itself declares. Renames are applied in the UI. */
    val label: String,
    val user: UserHandle,
    val userSerial: Long,
    val isWorkProfile: Boolean,
    val installTime: Long,
) {
    val component: ComponentName get() = ComponentName(packageName, className)

    companion object {
        fun keyOf(packageName: String, className: String, userSerial: Long) =
            "$packageName/$className#$userSerial"
    }
}
