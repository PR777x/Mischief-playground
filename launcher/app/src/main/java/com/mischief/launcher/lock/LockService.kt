package com.mischief.launcher.lock

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Turns the screen off when you double-tap the home screen. Android only lets an
 * accessibility service do that without making you re-enter your PIN, so this is one, but
 * it listens to nothing: no events, no window content.
 */
class LockService : AccessibilityService() {
    override fun onServiceConnected() {
        running = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        running = null
        super.onDestroy()
    }

    companion object {
        private var running: LockService? = null

        /** Locking needs Android 9 or later. */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        /** Whether the user turned the service on in Accessibility settings. */
        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, LockService::class.java)
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Locks the phone. False if the service isn't running (not turned on yet). */
        fun lock(): Boolean {
            if (!supported) return false
            return running?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) == true
        }

        fun openSettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }
}
