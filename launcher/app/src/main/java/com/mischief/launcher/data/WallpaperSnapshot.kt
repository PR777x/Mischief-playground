package com.mischief.launcher.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * A small copy of the home wallpaper, for the settings preview.
 *
 * Android 13+ won't hand the wallpaper image to apps without a broad storage permission, so
 * the launcher keeps its own copy of every home wallpaper it sets (drawn or rotating photo)
 * and remembers the wallpaper's id. If the id no longer matches (you set one somewhere
 * else), the copy is stale and the preview falls back to the wallpaper's colors, which
 * Android does share.
 */
object WallpaperSnapshot {
    private const val FILE = "wallpaper_home_preview.jpg"
    private const val PREFS = "wallpaper_snapshot"
    private const val WIDTH = 360

    private val _version = MutableStateFlow(0)
    /** Bumps whenever a new copy is saved, so the preview reloads. */
    val version: StateFlow<Int> = _version

    /** Keeps a small copy of [bitmap], just set as the home wallpaper with id [id]. */
    fun save(context: Context, bitmap: Bitmap, id: Int) {
        runCatching {
            val h = (bitmap.height * WIDTH.toFloat() / bitmap.width).roundToInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(bitmap, WIDTH, h, true)
            File(context.filesDir, FILE).outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            if (small !== bitmap) small.recycle()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("id", id).apply()
            _version.value++
        }
    }

    /** What home's wallpaper looks like: our copy if it's current, else Android's own image if it lets us, else null. */
    suspend fun load(ctx: Context): Bitmap? = withContext(Dispatchers.IO) {
        val context = ctx.applicationContext
        val wm = WallpaperManager.getInstance(context)
        val current = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("id", Int.MIN_VALUE)
        val file = File(context.filesDir, FILE)
        if (file.exists() && current >= 0 && current == saved) {
            BitmapFactory.decodeFile(file.path)?.let { return@withContext it }
        }
        // Older Android (or a phone that allows it) can read the wallpaper directly.
        runCatching {
            (wm.peekDrawable() as? BitmapDrawable)?.bitmap?.let { full ->
                val h = (full.height * WIDTH.toFloat() / full.width).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, WIDTH, h, true)
            }
        }.getOrNull()
    }

    /** The home wallpaper's main colors (ARGB), brightest role first, or empty if unknown. */
    fun colors(context: Context): List<Int> = runCatching {
        val c = WallpaperManager.getInstance(context.applicationContext).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return emptyList()
        listOfNotNull(c.primaryColor, c.secondaryColor, c.tertiaryColor).map { it.toArgb() }
    }.getOrDefault(emptyList())
}
