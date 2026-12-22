package com.mischief.launcher.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.mischief.launcher.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** A newer build published on GitHub. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val notes: String,
    /** The release's page on GitHub, to download it by hand if installing here doesn't work. */
    val pageUrl: String = "",
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    data class Downloading(val progress: Float) : UpdateStatus
    data object Installing : UpdateStatus
    /** Android's installer is open; finishing is up to the user there. */
    data object HandedOff : UpdateStatus
    /** Android asks the user to allow installs from this app first. */
    data object NeedsInstallPermission : UpdateStatus
    data class Failed(val message: String) : UpdateStatus
}

/**
 * Checks this repository's GitHub releases for a newer build and installs it. Releases are
 * published by the launcher workflow, one per signed build, tagged "launcher-<versionCode>".
 */
class Updater(private val context: Context) {
    private val prefs = context.getSharedPreferences("updater", Context.MODE_PRIVATE)

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available.asStateFlow()

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val lock = Mutex()
    private val installing = AtomicBoolean(false)

    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    /** Looks for a newer release, at most every [maxAgeMs] unless [force]d. */
    suspend fun check(force: Boolean = false, maxAgeMs: Long = 6 * HOUR) = lock.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0L) < maxAgeMs) return@withLock
        if (force) _status.value = UpdateStatus.Checking
        val result = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
        result
            .onSuccess { latest ->
                // Only a check that got through counts, so being offline doesn't put it off for hours.
                prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
                _available.value = latest?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
                if (force) _status.value = if (_available.value == null) UpdateStatus.UpToDate else UpdateStatus.Idle
            }
            .onFailure {
                Log.w(TAG, "Update check failed", it)
                if (force) _status.value = UpdateStatus.Failed("Couldn't reach GitHub. Check your connection.")
            }
    }

    /** Downloads [info] and asks Android to install it over this app. */
    suspend fun install(info: UpdateInfo) {
        if (!installing.compareAndSet(false, true)) return // a second tap while it's downloading
        try { installOnce(info) } finally { installing.set(false) }
    }

    private suspend fun installOnce(info: UpdateInfo) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            _status.value = UpdateStatus.NeedsInstallPermission
            return
        }
        try {
            val apk = withContext(Dispatchers.IO) { download(info).also { checkApk(it, info) } }
            _status.value = UpdateStatus.Installing
            // Android's own installer screen, the same one that opens for a downloaded APK.
            // Some phones (Samsung among them) never finish a session install that an app
            // starts for itself, so that's only the fallback.
            if (openSystemInstaller(apk)) {
                _status.value = UpdateStatus.HandedOff
            } else {
                withContext(Dispatchers.IO) { commit(apk, info.versionCode) }
            }
        } catch (e: CancellationException) {
            _status.value = UpdateStatus.Idle
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Update failed", e)
            _status.value = UpdateStatus.Failed("Download failed. Try again in a moment.")
        }
    }

    fun reportInstallResult(message: String?) {
        _status.value = if (message == null) UpdateStatus.Idle else UpdateStatus.Failed(message)
    }

    private fun fetchLatest(): UpdateInfo? {
        val conn = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
            .openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "MischiefLauncher")
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode == 404) return null // no releases yet
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val code = json.optString("tag_name").removePrefix("launcher-").toIntOrNull() ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: return null
            return UpdateInfo(
                versionCode = code,
                versionName = json.optString("name").removePrefix("Mischief Launcher ").ifBlank { "build $code" },
                apkUrl = apk.getString("browser_download_url"),
                sizeBytes = apk.optLong("size"),
                notes = json.optString("body"),
                pageUrl = json.optString("html_url"),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun download(info: UpdateInfo): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "mischief-${info.versionCode}.apk")
        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "MischiefLauncher")
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) _status.value = UpdateStatus.Downloading((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return file
    }

    /** Refuses a half-finished download, or a file that isn't this app at the version promised. */
    private fun checkApk(apk: File, info: UpdateInfo) {
        if (info.sizeBytes > 0 && apk.length() != info.sizeBytes) error("Got ${apk.length()} of ${info.sizeBytes} bytes")
        val pkg = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: error("Not a readable APK")
        if (pkg.packageName != context.packageName) error("It's ${pkg.packageName}, not this app")
        if (PackageInfoCompat.getLongVersionCode(pkg) <= BuildConfig.VERSION_CODE) error("It isn't newer than this version")
    }

    private fun openSystemInstaller(apk: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrElse {
        Log.w(TAG, "No installer screen for the update", it)
        false
    }

    private fun commit(apk: File, versionCode: Int) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, versionCode, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    private companion object {
        const val TAG = "Updater"
        const val KEY_LAST_CHECK = "lastCheck"
        const val HOUR = 60 * 60 * 1000L
    }
}
