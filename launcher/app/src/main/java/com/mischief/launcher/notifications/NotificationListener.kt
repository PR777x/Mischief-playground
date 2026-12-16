package com.mischief.launcher.notifications

import android.app.Notification
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Runs once the user allows notification access in system settings, and keeps
 * [NotificationCenter] up to date. Ongoing notifications (music, downloads) are skipped.
 */
class NotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        NotificationCenter.listener = this
        publish()
    }

    override fun onListenerDisconnected() {
        if (NotificationCenter.listener === this) NotificationCenter.listener = null
        NotificationCenter.publish(emptyMap())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    fun dismiss(key: String) {
        runCatching { cancelNotification(key) }
    }

    private fun publish() {
        val active = try {
            activeNotifications
        } catch (e: Exception) {
            Log.w(TAG, "Can't read notifications", e)
            null
        } ?: return
        val userManager = getSystemService(UserManager::class.java)
        val map = active.asSequence()
            .filter { !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
            .groupBy { NotificationCenter.appKey(it.packageName, userManager.getSerialNumberForUser(it.user)) }
            .mapValues { (_, list) -> list.sortedByDescending { it.postTime }.map { it.toAppNotification() } }
        NotificationCenter.publish(map)
    }

    private fun StatusBarNotification.toAppNotification(): AppNotification {
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        return AppNotification(
            key = key,
            title = title,
            text = text,
            postTime = postTime,
            autoCancel = (notification.flags and Notification.FLAG_AUTO_CANCEL) != 0,
            contentIntent = notification.contentIntent,
        )
    }

    private companion object {
        const val TAG = "NotificationListener"
    }
}
