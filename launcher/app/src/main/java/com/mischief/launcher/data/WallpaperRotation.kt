package com.mischief.launcher.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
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

/**
 * Which screens to set, one entry per photo needed: home, lock, or both with one shared
 * photo ([paired]) or a different photo each. Values are WallpaperManager flags.
 */
fun rotationTargets(home: Boolean, lock: Boolean, paired: Boolean): List<Int> = when {
    home && lock && paired -> listOf(FLAG_HOME or FLAG_LOCK_SCREEN)
    home && lock -> listOf(FLAG_HOME, FLAG_LOCK_SCREEN)
    home -> listOf(FLAG_HOME)
    lock -> listOf(FLAG_LOCK_SCREEN)
    else -> emptyList()
}

/** WallpaperManager.FLAG_SYSTEM and FLAG_LOCK, kept here so the rule above is testable. */
const val FLAG_HOME = 1
const val FLAG_LOCK_SCREEN = 2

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

    /**
     * The photos in a folder you chose (a gallery album is a folder on the phone), as content
     * URIs. Read through Android's folder access, so no photo permission is needed, and photos
     * added to the folder later are found on the next change.
     */
    suspend fun photosIn(context: Context, folder: String): List<String> = withContext(Dispatchers.IO) {
        if (folder.isEmpty()) return@withContext emptyList()
        runCatching {
            val tree = Uri.parse(folder)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val out = mutableListOf<String>()
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_MIME_TYPE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(1) ?: continue
                    if (mime.startsWith("image/")) out += DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString()
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    /** A readable name for a chosen folder, like "Mischief Background Rotation". */
    fun folderName(context: Context, folder: Uri): String = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: DocumentsContract.getTreeDocumentId(folder).substringAfterLast(':').substringAfterLast('/').ifBlank { "Folder" }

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
        // Each screen that gets its own photo is one pass; paired screens share one.
        val passes = rotationTargets(settings.rotateHome, settings.rotateLock, settings.rotatePaired)
        for (which in passes) {
            var done = false
            // A photo that's gone or won't open is skipped; try a few.
            repeat(minOf(5, photos.size)) {
                if (done) return@repeat
                val (pick, next) = pickNextPhoto(photos, round) ?: return@repeat
                round = next
                done = setPhoto(app, Uri.parse(pick), which)
            }
            changed = changed || done
        }
        p.edit()
            .putString("shown", JSONArray(round.takeLast(1000)).toString())
            .putLong("lastAt", now) // even if no photo would open: trying again every minute would drain the battery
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

    private suspend fun setPhoto(context: Context, uri: Uri, which: Int): Boolean = withContext(Dispatchers.Default) {
        runCatching {
            val (w, h) = screenPixels(context)
            val photo = decode(context, uri, w, h) ?: return@runCatching false
            val bitmap = centerCrop(photo, w, h)
            val wm = WallpaperManager.getInstance(context)
            wm.setBitmap(bitmap, null, true, which)
            if (which and FLAG_HOME != 0) WallpaperSnapshot.save(context, bitmap, wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM))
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

/** Wakes up for a scheduled wallpaper change, and re-arms the schedule after an update. */
class RotationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WallpaperRotator.ACTION, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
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
