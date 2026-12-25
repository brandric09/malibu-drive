package com.malibudrive.launcher;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Android lets the launcher read the current song title from media sessions
 * once the owner switches on notification access. It does not read notifications.
 */
public final class MediaAccess extends NotificationListenerService {}
