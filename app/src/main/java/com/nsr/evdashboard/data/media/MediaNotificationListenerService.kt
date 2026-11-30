package com.nsr.evdashboard.data.media

import android.service.notification.NotificationListenerService

/**
 * Intentionally empty notification listener.
 *
 * Android only lets an app read other apps' media sessions through
 * `MediaSessionManager.getActiveSessions` when the app has an enabled notification listener.
 * This service exists solely so the user can grant that access; it does not read notifications.
 */
class MediaNotificationListenerService : NotificationListenerService()
