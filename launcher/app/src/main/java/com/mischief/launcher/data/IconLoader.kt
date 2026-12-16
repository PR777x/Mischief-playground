package com.mischief.launcher.data

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Which version of an app icon to load: its themed monochrome layer, or the full-color icon. */
enum class IconStyle { MONOCHROME, COLOR }

/**
 * An app icon ready to draw. [isMonochrome] is true when it came from the app's own
 * monochrome (themed) icon, which is already white; other icons are grayed out by the UI
 * when the monochrome style is on.
 */
class LoadedIcon(val bitmap: ImageBitmap, val isMonochrome: Boolean)

/** Loads app icons off the main thread and keeps recently used ones in memory. */
class IconLoader(private val context: Context, private val repository: AppRepository) {
    private val cache = LruCache<String, LoadedIcon>(400)
    private val sizePx = (56 * context.resources.displayMetrics.density).roundToInt()

    fun cached(app: AppInfo, style: IconStyle): LoadedIcon? = cache.get(cacheKey(app, style))

    suspend fun load(app: AppInfo, style: IconStyle): LoadedIcon? = withContext(Dispatchers.IO) {
        val key = cacheKey(app, style)
        cache.get(key)?.let { return@withContext it }
        val info = repository.activityInfo(app.key) ?: return@withContext null
        val icon = runCatching { render(info, app, style) }.getOrNull() ?: return@withContext null
        cache.put(key, icon)
        icon
    }

    fun clear() = cache.evictAll()

    private fun cacheKey(app: AppInfo, style: IconStyle) = "${app.key}|$style"

    private fun render(info: LauncherActivityInfo, app: AppInfo, style: IconStyle): LoadedIcon? {
        val icon = info.getIcon(context.resources.displayMetrics.densityDpi) ?: return null
        if (style == IconStyle.MONOCHROME &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            icon is AdaptiveIconDrawable
        ) {
            val mono = icon.monochrome
            if (mono != null) return LoadedIcon(renderMonochrome(mono).asImageBitmap(), isMonochrome = true)
        }
        val drawable = if (app.isWorkProfile) context.packageManager.getUserBadgedIcon(icon, app.user) else icon
        return LoadedIcon(drawable.toBitmap(sizePx, sizePx).asImageBitmap(), isMonochrome = false)
    }

    /**
     * A monochrome layer is drawn on a 108dp canvas of which only the middle 72dp shows,
     * so it is scaled up by 1.5x to fill the bitmap.
     */
    private fun renderMonochrome(drawable: Drawable): Bitmap {
        val size = sizePx
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val layer = drawable.mutate()
        layer.setTint(android.graphics.Color.WHITE)
        val inset = size / 4
        layer.setBounds(-inset, -inset, size + inset, size + inset)
        layer.draw(Canvas(bitmap))
        return bitmap
    }
}
