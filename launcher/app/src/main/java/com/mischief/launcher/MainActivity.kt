package com.mischief.launcher

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mischief.launcher.ui.LauncherScreen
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
            LauncherTheme(accent = rememberAccent(state.settings)) {
                LauncherScreen(homePresses = homePresses)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) homePresses.tryEmit(Unit)
    }
}
