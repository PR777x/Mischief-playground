package com.mischief.launcher.notifications

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppNotification(
    val key: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val autoCancel: Boolean,
    val contentIntent: PendingIntent?,
)

/** What the notification listener has seen, for the UI to show next to apps. */
object NotificationCenter {
    private val _byApp = MutableStateFlow<Map<String, List<AppNotification>>>(emptyMap())

    /** Newest first, keyed by [appKey]. Empty until the user grants notification access. */
    val byApp: StateFlow<Map<String, List<AppNotification>>> = _byApp.asStateFlow()

    @Volatile
    internal var listener: NotificationListener? = null

    fun appKey(packageName: String, userSerial: Long) = "$packageName#$userSerial"

    fun hasAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    internal fun publish(map: Map<String, List<AppNotification>>) {
        _byApp.value = map
    }

    /** Opens what the notification points to. Returns false if it has nothing to open. */
    fun open(context: Context, notification: AppNotification): Boolean {
        val intent = notification.contentIntent ?: return false
        return try {
            intent.send(context, 0, null, null, null, null, sendOptions())
            if (notification.autoCancel) listener?.dismiss(notification.key)
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w("NotificationCenter", "Notification intent was cancelled", e)
            false
        }
    }

    /** Android 14+ only lets a notification open an activity if the sender opts in. */
    internal fun sendOptions(): Bundle? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else {
            null
        }
}
