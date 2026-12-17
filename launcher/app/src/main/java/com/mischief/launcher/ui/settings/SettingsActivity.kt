package com.mischief.launcher.ui.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.mischief.launcher.launcherApp
import com.mischief.launcher.ui.LauncherTheme
import com.mischief.launcher.ui.rememberAccent

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by launcherApp.prefs.state.collectAsState()
            LauncherTheme(accent = rememberAccent(state.settings)) {
                SettingsScreen(onBack = ::finish)
            }
        }
    }

    @Deprecated("Widget setup screens report back through the old activity-result API.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!launcherApp.widgets.onActivityResult(requestCode, resultCode)) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }
}
