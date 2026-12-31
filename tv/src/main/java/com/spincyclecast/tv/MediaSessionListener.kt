package com.spincyclecast.tv

import android.service.notification.NotificationListenerService

/**
 * The TV Companion's notification listener. It reads no notifications: being
 * an allowed listener is what lets the TV Companion see YouTube's media
 * session through `MediaSessionManager`. Allowed once over adb (see the
 * TV setup in `docs/setup.md`).
 */
class MediaSessionListener : NotificationListenerService()
