package com.malibudrive.launcher;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lets the launcher read the current song title, and show alerts from the ZUS car app
 * and the next turn while Google Maps on this screen is navigating.
 * Every other app's notifications are ignored and nothing is stored or sent anywhere.
 */
public final class MediaAccess extends NotificationListenerService {
    static String alertTitle, alertText;
    static Runnable onAlert;

    static String navTitle, navText;
    static Runnable onNav;
    private static final String MAPS = "com.google.android.apps.maps";

    /** Only a running route counts, not Maps' other notices. */
    private static boolean isRoute(StatusBarNotification posted) {
        return MAPS.equals(posted.getPackageName())
                && (posted.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0;
    }

    private static void route(Notification n) {
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence arrival = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
        if (title == null) return;
        navTitle = body == null ? title.toString() : title + " · " + body;
        navText = arrival == null ? "Google Maps" : arrival.toString();
        if (onNav != null) onNav.run();
    }

    @Override public void onListenerConnected() {
        StatusBarNotification[] active = getActiveNotifications();
        if (active != null) for (StatusBarNotification posted : active)
            if (isRoute(posted)) route(posted.getNotification());
    }

    @Override public void onNotificationRemoved(StatusBarNotification posted) {
        if (!isRoute(posted)) return;
        navTitle = navText = null;
        if (onNav != null) onNav.run();
    }

    static boolean isCarApp(String packageName) { return packageName.contains("nonda"); }

    @Override public void onNotificationPosted(StatusBarNotification posted) {
        Notification n = posted.getNotification();
        if (isRoute(posted)) { route(n); return; }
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
