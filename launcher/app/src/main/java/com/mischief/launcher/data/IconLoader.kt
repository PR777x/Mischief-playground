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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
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

    /** [changed] was installed, updated or removed: redraw icons, and re-read the pack if that's what it was. */
    suspend fun packageChanged(changed: String, wantedPack: String) {
        if (wantedPack.isNotBlank() && changed == wantedPack) {
            usePack(wantedPack, force = true)
        } else {
            cache.evictAll()
            _packVersion.update { it + 1 }
        }
    }

    /** The icon pack in use ("" for the apps' own icons). */
    @Volatile var packName: String = ""
        private set
    @Volatile private var pack: IconPack? = null

    /** Switches icon pack; cached icons are dropped so they redraw from the new pack. */
    suspend fun usePack(name: String, force: Boolean = false) = withContext(Dispatchers.IO) {
        // Already in use (or already none): nothing to do unless asked to read it again.
        if (!force && name == packName && (name.isNotBlank() || _packIcons.value == PACK_NONE)) return@withContext
        val loaded = if (name.isBlank()) null else IconPack.load(context, name)
        pack = loaded?.takeIf { it.size > 0 }
        packName = if (pack == null) "" else name
        _packIcons.value = when {
            name.isBlank() -> PACK_NONE
            loaded == null -> PACK_MISSING
            else -> loaded.size
        }
        cache.evictAll()
        _packVersion.update { it + 1 }
    }

    private val _packIcons = MutableStateFlow(PACK_NONE)
    /** How many apps the chosen pack covers; [PACK_NONE] or [PACK_MISSING] otherwise. */
    val packIcons: StateFlow<Int> = _packIcons

    private val _packVersion = MutableStateFlow(0)
    /** Bumps whenever the icon pack changes, so icons on screen reload. */
    val packVersion: StateFlow<Int> = _packVersion

    private fun cacheKey(app: AppInfo, style: IconStyle) = "${app.key}|$style|$packName"

    private fun render(info: LauncherActivityInfo, app: AppInfo, style: IconStyle): LoadedIcon? {
        val dpi = context.resources.displayMetrics.densityDpi
        pack?.drawableFor(app.packageName, app.className, dpi) { repository.isLaunchable(it, app.userSerial) }?.let { themed ->
            val drawable = if (app.isWorkProfile) context.packageManager.getUserBadgedIcon(themed, app.user) else themed
            return LoadedIcon(drawable.toBitmap(sizePx, sizePx).asImageBitmap(), isMonochrome = false)
        }
        val icon = info.getIcon(dpi) ?: return null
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

    companion object {
        const val PACK_NONE = -1
        const val PACK_MISSING = -2
    }
}
