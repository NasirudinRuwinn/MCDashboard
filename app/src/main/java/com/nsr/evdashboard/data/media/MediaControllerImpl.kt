package com.nsr.evdashboard.data.media

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import com.nsr.evdashboard.domain.model.NowPlaying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.media.session.MediaController as PlatformMediaController

/**
 * [MediaController] backed by the Android platform.
 *
 * - Transport commands are sent as media key events through [AudioManager.dispatchMediaKeyEvent],
 *   which reaches the active player without any special permission (Requirement 18.2–18.4).
 * - Track metadata is read from [MediaSessionManager.getActiveSessions], which requires the user
 *   to enable [MediaNotificationListenerService] in the notification-access settings
 *   (Requirement 18.5). Without access, [nowPlaying] stays `null` and the buttons still work.
 *
 * [start] and [stop] must be called on the main thread. Session callbacks are delivered on the
 * main looper as well.
 */
class MediaControllerImpl(context: Context) : MediaController {

    private val appContext: Context = context.applicationContext
    private val audioManager: AudioManager? = appContext.getSystemService(AudioManager::class.java)
    private val sessionManager: MediaSessionManager? =
        appContext.getSystemService(MediaSessionManager::class.java)
    private val listenerComponent = ComponentName(appContext, MediaNotificationListenerService::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    private var observing = false
    private var controllers: List<PlatformMediaController> = emptyList()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { active ->
        bindControllers(active.orEmpty())
    }

    private val controllerCallback = object : PlatformMediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        // The sessions listener delivers the new session list; refresh what we have meanwhile.
        override fun onSessionDestroyed() = publish()
    }

    override val hasAccess: Boolean
        get() = NotificationManagerCompat.getEnabledListenerPackages(appContext)
            .contains(appContext.packageName)

    override fun playPause() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)

    override fun next() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)

    override fun previous() = sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    override fun start() {
        if (observing) return
        val manager = sessionManager ?: return
        if (!hasAccess) {
            _nowPlaying.value = null
            return
        }
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, mainHandler)
            observing = true
            bindControllers(manager.getActiveSessions(listenerComponent).orEmpty())
        } catch (e: SecurityException) {
            // Access was revoked between the check and the call.
            Log.w(TAG, "Notification listener access not granted; media metadata unavailable", e)
            stop()
        }
    }

    override fun stop() {
        if (observing) {
            try {
                sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Failed to remove active sessions listener", e)
            }
            observing = false
        }
        bindControllers(emptyList())
    }

    override fun openAccessSettings() {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Opens the toggle for this app's listener directly (API 30+).
                add(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        listenerComponent.flattenToString(),
                    ),
                )
            }
            add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        for (intent in intents) {
            try {
                appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No activity for ${intent.action}", e)
            }
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val manager = audioManager ?: return
        val now = SystemClock.uptimeMillis()
        manager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        manager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun bindControllers(active: List<PlatformMediaController>) {
        controllers.forEach { it.unregisterCallback(controllerCallback) }
        controllers = active
        controllers.forEach { it.registerCallback(controllerCallback, mainHandler) }
        publish()
    }

    private fun publish() {
        _nowPlaying.value = NowPlayingResolver.resolve(controllers.map { it.toSnapshot() })
    }

    private fun PlatformMediaController.toSnapshot(): MediaSessionSnapshot {
        val meta: MediaMetadata? = this.metadata
        return MediaSessionSnapshot(
            isPlaying = playbackState?.state == PlaybackState.STATE_PLAYING,
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
        )
    }

    private companion object {
        const val TAG = "MediaController"
    }
}

/** Platform-free view of one media session, used to pick what to display. */
data class MediaSessionSnapshot(
    val isPlaying: Boolean,
    val title: String?,
    val artist: String?,
)

/** Chooses the session whose metadata is shown on the dashboard. Pure; testable on the JVM. */
object NowPlayingResolver {

    /**
     * [sessions] are in priority order (as returned by `getActiveSessions`). Prefers the first
     * playing session with a title, then the first session with a title; returns `null` if none.
     */
    fun resolve(sessions: List<MediaSessionSnapshot>): NowPlaying? {
        val withTitle = sessions.filter { !it.title.isNullOrBlank() }
        val chosen = withTitle.firstOrNull { it.isPlaying } ?: withTitle.firstOrNull() ?: return null
        return NowPlaying(title = chosen.title.orEmpty(), artist = chosen.artist.orEmpty())
    }
}
