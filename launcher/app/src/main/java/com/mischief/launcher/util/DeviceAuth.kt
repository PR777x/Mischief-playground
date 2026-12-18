package com.mischief.launcher.util

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Asks for the phone's own fingerprint, face or screen lock: no PIN of the launcher's own to
 * forget. On Android 10+ through the system prompt; on 8–9 through the lock-screen check
 * (start [confirmIntent] for a result).
 */
object DeviceAuth {
    /** True when the phone has a screen lock, so there's something to ask for. */
    fun canAsk(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** On Android 8–9: the lock-screen check to start for a result. Null on 10+, or with no lock. */
    fun confirmIntent(context: Context, title: String): Intent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null
        @Suppress("DEPRECATION")
        return context.getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, null)
    }

    /** Shows the system prompt (Android 10+). [onResult] gets true once the person is confirmed. */
    fun prompt(context: Context, title: String, subtitle: String, onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) { onResult(false); return }
        val builder = BiometricPrompt.Builder(context).setTitle(title).setSubtitle(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onResult(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onResult(false)
        }
        runCatching { builder.build().authenticate(CancellationSignal(), context.mainExecutor, callback) }
            .onFailure { onResult(false) }
    }
}
