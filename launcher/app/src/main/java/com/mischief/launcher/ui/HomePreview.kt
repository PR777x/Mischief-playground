package com.mischief.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mischief.launcher.data.LauncherSettings
import kotlin.math.roundToInt

/**
 * The real home screen, laid out at full phone size and shrunk to [height]: the same icon
 * sizes, fitting and clock placement you'll see, just smaller. Touches are ignored.
 */
@Composable
fun HomeMiniature(
    settings: LauncherSettings,
    entries: List<HomeEntry>,
    background: Brush,
    height: Dp,
    modifier: Modifier = Modifier,
    /** The real wallpaper, when known; drawn over [background], cropped to fill. */
    wallpaper: androidx.compose.ui.graphics.ImageBitmap? = null,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val config = LocalConfiguration.current
    // The whole window, bars included, as the home screen gets it.
    val (screenW, screenH) = remember(config) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        }
    }
    val targetH = with(density) { height.toPx() }
    val scale = targetH / screenH
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .width(with(density) { (screenW * scale).toDp() })
            .height(height)
            .clip(shape)
            .background(background)
            .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
            // A picture of home, not a second home: screen readers skip it.
            .clearAndSetSemantics { contentDescription = "Preview of your home screen" }
            .pointerInput(Unit) {
                // Swallow every touch before the home screen inside sees it.
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            },
    ) {
        if (wallpaper != null) {
            androidx.compose.foundation.Image(
                wallpaper,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
        Layout(
            content = {
                Box(Modifier.fillMaxSize()) {
                    HomeScreen(
                        entries = entries,
                        notifications = emptyMap(),
                        peek = null,
                        settings = settings,
                        onAppClick = {},
                        onAppLongClick = {},
                        onFolderClick = {},
                        onFolderLongClick = {},
                        onPeekClick = {},
                        onSearchClick = {},
                        onSwipeDown = {},
                        onLongPressEmpty = {},
                        preview = true,
                    )
                }
            },
        ) { measurables, _ ->
            val p = measurables.first().measure(Constraints.fixed(screenW, screenH))
            layout((screenW * scale).roundToInt(), (screenH * scale).roundToInt()) {
                p.placeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}
