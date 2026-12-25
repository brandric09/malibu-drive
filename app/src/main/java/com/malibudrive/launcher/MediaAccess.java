package com.malibudrive.launcher;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lets the launcher read the current song title, and show alerts from the ZUS car app.
 * Every other app's notifications are ignored and nothing is stored or sent anywhere.
 */
public final class MediaAccess extends NotificationListenerService {
    static String alertTitle, alertText;
    static Runnable onAlert;

    static boolean isCarApp(String packageName) { return packageName.contains("nonda"); }

    @Override public void onNotificationPosted(StatusBarNotification posted) {
        Notification n = posted.getNotification();
        // The car app's permanent "running" notice is not an alert.
        if (!isCarApp(posted.getPackageName()) || (n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (title == null && body == null) return;
        alertTitle = title == null ? "Car alert" : title.toString();
        alertText = body == null ? "" : body.toString();
        if (onAlert != null) onAlert.run();
    }
}
