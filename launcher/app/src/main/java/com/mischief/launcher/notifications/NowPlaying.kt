package com.mischief.launcher.notifications

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What's playing, for the home screen's player. */
data class Track(
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val packageName: String,
    val canSkip: Boolean,
    val canGoBack: Boolean,
)

/**
 * Follows the phone's media sessions (music, podcasts, video) through the notification access
 * the launcher already has, and exposes the one that's playing, or paused most recently.
 * Nothing is read unless notification access is on, and nothing leaves the phone.
 */
object NowPlaying {
    private const val TAG = "NowPlaying"
    private val _track = MutableStateFlow<Track?>(null)
    val track: StateFlow<Track?> = _track.asStateFlow()

    private var manager: MediaSessionManager? = null
    private var controller: MediaController? = null
    private val main = Handler(Looper.getMainLooper())

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { pick(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() {
            controller = null
            _track.value = null
        }
    }

    /** Starts following sessions; call when home is shown. Quietly does nothing without access. */
    fun start(context: Context) {
        if (!NotificationCenter.hasAccess(context)) {
            stop() // access may have been turned off while home was away
            _track.value = null
            return
        }
        val app = context.applicationContext
        val msm = app.getSystemService(MediaSessionManager::class.java) ?: return
        val listener = ComponentName(app, NotificationListener::class.java)
        try {
            if (manager == null) msm.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
            manager = msm
            pick(msm.getActiveSessions(listener))
        } catch (e: SecurityException) {
            // Access was turned off since the check.
            Log.w(TAG, "No access to media sessions", e)
            stop()
        }
    }

    fun stop() {
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsChanged) }
        manager = null
        controller?.unregisterCallback(callback)
        controller = null
    }

    /** The playing session if there is one, else the first one (most recently active). */
    private fun pick(sessions: List<MediaController>) {
        val best = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull { it.metadata != null }
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        publish()
    }

    private fun publish() {
        val c = controller
        val meta = c?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || meta == null || title.isNullOrBlank()) {
            _track.value = null
            return
        }
        val state = c.playbackState
        val actions = state?.actions ?: 0L
        _track.value = Track(
            title = title,
            artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
            art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART),
            playing = state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_BUFFERING,
            packageName = c.packageName,
            canSkip = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canGoBack = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
        )
    }

    fun playPause() {
        val t = controller?.transportControls ?: return
        if (_track.value?.playing == true) t.pause() else t.play()
    }

    fun next() = controller?.transportControls?.skipToNext()
    fun previous() = controller?.transportControls?.skipToPrevious()

    /** Opens the player app, at its own player screen when it offers one. */
    fun open(context: Context) {
        val c = controller ?: return
        val activity = c.sessionActivity
        val sent = activity != null && try {
            activity.send(context, 0, null, null, null, null, NotificationCenter.sendOptions())
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
        if (!sent) {
            context.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
                runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}
