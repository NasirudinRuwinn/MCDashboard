package com.nsr.evdashboard.data.media

import com.nsr.evdashboard.domain.model.NowPlaying
import kotlinx.coroutines.flow.StateFlow

/**
 * Compact music control for the dashboard (Requirement 18).
 *
 * This is the app's own abstraction. It is unrelated to the platform class
 * `android.media.session.MediaController`, which implementations must import under an alias.
 */
interface MediaController {

    /**
     * Title and artist of the active media session, or `null` when notification access is not
     * granted or no session exposes metadata (Requirement 18.5).
     */
    val nowPlaying: StateFlow<NowPlaying?>

    /** `true` when the user has granted notification-listener access to this app. */
    val hasAccess: Boolean

    /** Sends play/pause to the active media player (Requirement 18.2). */
    fun playPause()

    /** Sends "next track" to the active media player (Requirement 18.3). */
    fun next()

    /** Sends "previous track" to the active media player (Requirement 18.4). */
    fun previous()

    /**
     * Starts observing active media sessions. Call when the dashboard enters the foreground.
     * Safe to call repeatedly; it also re-checks access, so call it again after the user returns
     * from the notification-access settings screen.
     */
    fun start()

    /** Stops observing media sessions and clears [nowPlaying]. Call when the app goes to background. */
    fun stop()

    /** Opens the system screen where the user can grant notification-listener access. */
    fun openAccessSettings()
}
