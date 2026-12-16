package com.mischief.launcher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/** Accent used for the active letter, notification dots, switches and the cursor. Change freely. */
val Accent = Color(0xFFFF4B4B)

val SheetColor = Color(0xFF161616)

/** Keeps white text readable over any wallpaper. */
val TextShadow = Shadow(color = Color.Black.copy(alpha = 0.6f), offset = Offset(0f, 2f), blurRadius = 8f)

private val Colors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent,
    background = Color.Black,
    onBackground = Color.White,
    surface = SheetColor,
    onSurface = Color.White,
    surfaceContainerLow = SheetColor,
    surfaceContainer = SheetColor,
    surfaceContainerHigh = Color(0xFF202020),
    surfaceContainerHighest = Color(0xFF2A2A2A),
)

@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
