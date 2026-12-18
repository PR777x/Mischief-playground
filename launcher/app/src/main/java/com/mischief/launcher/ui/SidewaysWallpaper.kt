package com.mischief.launcher.ui

import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mischief.launcher.data.WallpaperSnapshot

/**
 * Sideways, Android zooms a portrait wallpaper until it fills the wide screen, so you only see
 * its middle. When the launcher has its own copy of the wallpaper (it set it), this draws the
 * whole picture fitted to the screen over a soft, blurred fill of itself, covering the zoomed
 * one. Upright, or with no copy (a wallpaper set elsewhere), it draws nothing.
 */
@Composable
fun SidewaysWallpaper(enabled: Boolean) {
    val sideways = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (!enabled || !sideways) return
    val context = LocalContext.current
    val version by WallpaperSnapshot.version.collectAsState()
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(version) {
        image = WallpaperSnapshot.loadFull(context)?.asImageBitmap()
    }
    val picture = image ?: return
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val soft = Build.VERSION.SDK_INT >= 31
        Image(
            bitmap = picture,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (soft) Modifier.blur(40.dp) else Modifier),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (soft) 0.35f else 0.6f)))
        Image(
            bitmap = picture,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
