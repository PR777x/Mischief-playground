package com.mischief.launcher

import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.compose.runtime.SideEffect
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mischief.launcher.ui.LauncherScreen
import androidx.lifecycle.lifecycleScope
import com.mischief.launcher.notifications.NowPlaying
import com.mischief.launcher.data.WallpaperRotator
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.mischief.launcher.ui.LauncherTheme
import com.mischief.launcher.ui.rememberAccent
import kotlinx.coroutines.flow.MutableSharedFlow

/** The home screen. */
class MainActivity : ComponentActivity() {

    /** Fires when the user presses Home while the launcher is already showing. */
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val state by launcherApp.prefs.state.collectAsState()
            val rotate = state.settings.turnWithPhone || resources.configuration.smallestScreenWidthDp >= 600
            SideEffect {
                // Unspecified: rotate just as before this setting existed (the phone decides).
                val wanted = if (rotate) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                if (requestedOrientation != wanted) requestedOrientation = wanted
            }
            LauncherTheme(accent = rememberAccent(state.settings)) {
                LauncherScreen(homePresses = homePresses)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        launcherApp.widgets.dropIfGone()
        launcherApp.widgets.startListening()
        NowPlaying.start(this)
        // Back on home: change the wallpaper if the alarm was slept through.
        lifecycleScope.launch { WallpaperRotator.rotateIfDue(applicationContext) }
    }

    override fun onStop() {
        super.onStop()
        launcherApp.widgets.stopListening()
        NowPlaying.stop()
    }

    @Deprecated("Widget setup screens report back through the old activity-result API.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!launcherApp.widgets.onActivityResult(requestCode, resultCode)) {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) homePresses.tryEmit(Unit)
    }
}
