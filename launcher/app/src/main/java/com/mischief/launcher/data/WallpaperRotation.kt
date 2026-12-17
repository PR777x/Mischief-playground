package com.mischief.launcher.data

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.mischief.launcher.launcherApp
import com.mischief.launcher.ui.screenPixels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.max
import kotlin.random.Random

/** Where a rotating wallpaper's photos come from. */
enum class RotationSource { ALBUM, PICKED }

/** A gallery album (a folder of photos on the phone). */
data class PhotoAlbum(val id: String, val name: String, val count: Int, val cover: Uri)

/** The album name the settings suggest making, and pick by themselves if they find it. */
const val SUGGESTED_ALBUM = "Mischief Background Rotation"

/** Interval choices, in hours: hourly up to monthly. */
val RotationIntervals = listOf(1, 3, 6, 12, 24, 72, 168, 720)

fun intervalLabel(hours: Int): String = when {
    hours == 1 -> "Hourly"
    hours == 24 -> "Daily"
    hours == 168 -> "Weekly"
    hours == 720 -> "Monthly"
    hours % 168 == 0 -> "Every ${hours / 168} weeks"
    hours % 24 == 0 -> "Every ${hours / 24} days"
    else -> "Every $hours hours"
}

/**
 * Picks the next photo at random, without repeats until every photo has had a turn.
 * [shown] is the photos already used this round, oldest first. Returns the pick and the
 * new round; a new round starts when all have been shown, never with the photo just used.
 */
fun pickNextPhoto(photos: List<String>, shown: List<String>, random: Random = Random.Default): Pair<String, List<String>>? {
    if (photos.isEmpty()) return null
    val used = shown.filter { it in photos }
    var left = photos.filterNot { it in used }
    var round = used
    if (left.isEmpty()) {
        val last = used.lastOrNull()
        left = photos.filter { it != last }.ifEmpty { photos }
        round = emptyList()
    }
    val pick = left[random.nextInt(left.size)]
    return pick to (round + pick)
}

/** Whether a change is due: [everyHours] have passed since [lastAt] (or it never ran). */
fun rotationDue(lastAt: Long, now: Long, everyHours: Int): Boolean =
    lastAt <= 0L || now - lastAt >= everyHours.coerceAtLeast(1) * 3_600_000L

/**
 * Turns the wallpaper over to a new photo from your album or picked photos, on a schedule.
 * It runs from an alarm (inexact, so it doesn't drain the battery) and also checks whenever
 * you come back to home, in case the phone slept through the alarm.
 */
object WallpaperRotator {
    private const val PREFS = "wallpaper_rotation"
    const val ACTION = "com.mischief.launcher.ROTATE_WALLPAPER"
    private val lock = Mutex()

    fun lastChange(context: Context): Long = prefs(context).getLong("lastAt", 0L)

    fun nextChange(context: Context, settings: LauncherSettings): Long {
        val last = lastChange(context)
        return if (last <= 0L) System.currentTimeMillis() else last + settings.rotateEveryHours.coerceAtLeast(1) * 3_600_000L
    }

    /** The permission needed to list gallery albums on this Android version. */
    val readPermission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun canReadAlbums(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, readPermission) == PackageManager.PERMISSION_GRANTED

    /** Android 14+: the person allowed only some photos, so albums show just those. */
    fun partialAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 34 && !canReadAlbums(context) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED

    /** Gallery albums on the phone, biggest first. */
    suspend fun albums(context: Context): List<PhotoAlbum> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, PhotoAlbum>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
                null, null, "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val bucketCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext()) {
                    val bucket = c.getString(bucketCol) ?: continue
                    val have = found[bucket]
                    found[bucket] = have?.copy(count = have.count + 1) ?: PhotoAlbum(
                        id = bucket,
                        name = c.getString(nameCol) ?: "Photos",
                        count = 1,
                        cover = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol)),
                    )
                }
            }
        }
        found.values.sortedByDescending { it.count }
    }

    /** The photos in an album, as content URIs. */
    suspend fun photosIn(context: Context, albumId: String): List<String> = withContext(Dispatchers.IO) {
        if (albumId.isEmpty()) return@withContext emptyList()
        runCatching {
            val out = mutableListOf<String>()
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID),
                "${MediaStore.Images.Media.BUCKET_ID} = ?", arrayOf(albumId), null,
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                while (c.moveToNext()) {
                    out += ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idCol)).toString()
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    suspend fun photosFor(context: Context, settings: LauncherSettings): List<String> = when (settings.rotateSource) {
        RotationSource.ALBUM -> photosIn(context, settings.rotateAlbumId)
        RotationSource.PICKED -> settings.rotatePicked
    }

    /** Changes the wallpaper if a change is due (or [force]d). Returns true if it changed. */
    suspend fun rotateIfDue(context: Context, force: Boolean = false): Boolean = lock.withLock {
        val app = context.applicationContext
        val settings = app.launcherApp.prefs.state.value.settings
        if (!settings.rotateOn) return@withLock false
        val p = prefs(app)
        val now = System.currentTimeMillis()
        if (!force && !rotationDue(p.getLong("lastAt", 0L), now, settings.rotateEveryHours)) {
            schedule(app, settings)
            return@withLock false
        }
        val photos = photosFor(app, settings)
        val shown = p.getString("shown", null)?.let { s -> runCatching { JSONArray(s).let { a -> List(a.length()) { a.getString(it) } } }.getOrNull() }.orEmpty()
        var round = shown
        var changed = false
        // A photo that's gone or won't open is skipped; try a few.
        repeat(minOf(5, photos.size)) {
            if (changed) return@repeat
            val (pick, next) = pickNextPhoto(photos, round) ?: return@repeat
            round = next
            changed = setPhoto(app, Uri.parse(pick), settings.rotateLockToo)
        }
        p.edit()
            .putString("shown", JSONArray(round.takeLast(1000)).toString())
            .apply { if (changed || photos.isEmpty()) putLong("lastAt", now) }
            .apply()
        schedule(app, settings)
        changed
    }

    /** Sets the next alarm, or cancels it if rotation is off. */
    fun schedule(context: Context, settings: LauncherSettings = context.launcherApp.prefs.state.value.settings) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, RotationReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarms.cancel(pending)
        if (!settings.rotateOn) return
        val at = max(nextChange(context, settings), System.currentTimeMillis() + 60_000L)
        // Inexact on purpose: Android batches it with other wake-ups.
        alarms.set(AlarmManager.RTC, at, pending)
    }

    /** Starts a fresh round, e.g. after picking a new album. */
    fun reset(context: Context) {
        prefs(context).edit().remove("shown").remove("lastAt").apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private suspend fun setPhoto(context: Context, uri: Uri, lockToo: Boolean): Boolean = withContext(Dispatchers.Default) {
        runCatching {
            val (w, h) = screenPixels(context)
            val photo = decode(context, uri, w, h) ?: return@runCatching false
            val bitmap = centerCrop(photo, w, h)
            val flags = WallpaperManager.FLAG_SYSTEM or if (lockToo) WallpaperManager.FLAG_LOCK else 0
            WallpaperManager.getInstance(context).setBitmap(bitmap, null, true, flags)
            if (bitmap !== photo) bitmap.recycle()
            photo.recycle()
            true
        }.getOrDefault(false)
    }

    /** Opens a photo at about screen size (not full camera resolution), the right way up. */
    // The platform EXIF reader is fine here: it only runs on Android 8.x, which reads streams.
    @android.annotation.SuppressLint("ExifInterface")
    private fun decode(context: Context, uri: Uri, w: Int, h: Int): Bitmap? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val scale = max(w.toFloat() / info.size.width, h.toFloat() / info.size.height).coerceAtMost(1f)
                decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val degrees = resolver.openInputStream(uri)?.use {
            when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
        if (degrees == 0) return bitmap
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** Fills the screen, trimming whatever sticks out evenly from both sides. */
    private fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = max(w.toFloat() / src.width, h.toFloat() / src.height)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply {
            postScale(scale, scale)
            postTranslate((w - src.width * scale) / 2f, (h - src.height * scale) / 2f)
        }
        Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
}

/** Wakes up for a scheduled wallpaper change, and re-arms the schedule after a restart. */
class RotationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WallpaperRotator.ACTION, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                WallpaperRotator.rotateIfDue(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
