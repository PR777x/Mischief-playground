package com.mischief.launcher.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    /** A bigger copy, drawn fitted when home turns sideways. */
    private const val FULL = "wallpaper_home_full.jpg"
    private const val FULL_MAX = 1600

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
            val scale = (FULL_MAX.toFloat() / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
            val big = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1), (bitmap.height * scale).roundToInt().coerceAtLeast(1), true) else bitmap
            File(context.filesDir, FULL).outputStream().use { big.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (big !== bitmap) big.recycle()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("id", id).apply()
            _version.value++
        }
    }

    /** What home's wallpaper looks like: our copy if it's still the one on the phone, else null. */
    suspend fun load(ctx: Context): Bitmap? = read(ctx, FILE)

    /** The bigger copy (or the small one, from before there was a bigger one), for drawing home fitted when sideways. */
    suspend fun loadFull(ctx: Context): Bitmap? = read(ctx, FULL) ?: read(ctx, FILE)

    private suspend fun read(ctx: Context, name: String): Bitmap? = withContext(Dispatchers.IO) {
        val context = ctx.applicationContext
        val wm = WallpaperManager.getInstance(context)
        val current = runCatching { wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("id", Int.MIN_VALUE)
        val file = File(context.filesDir, name)
        if (file.exists() && current >= 0 && current == saved) runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() else null
    }

    /** The home wallpaper's main colors (ARGB), brightest role first, or empty if unknown. */
    fun colors(context: Context): List<Int> = if (android.os.Build.VERSION.SDK_INT < 27) emptyList() else runCatching {
        val c = WallpaperManager.getInstance(context.applicationContext).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return emptyList()
        listOfNotNull(c.primaryColor, c.secondaryColor, c.tertiaryColor).map { it.toArgb() }
    }.getOrDefault(emptyList())
}
