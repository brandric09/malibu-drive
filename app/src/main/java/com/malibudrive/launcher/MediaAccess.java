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
    static String alertTitle, alertText, alertDetails;
    static Runnable onAlert;
    private static String alertKey;
    private static MediaAccess connected;

    static void show(String title, String text, String details) {
        alertTitle = title; alertText = text; alertDetails = details; alertKey = null;
        if (onAlert != null) onAlert.run();
    }

    /** Closing the card also clears the car app's own notification, so it does not come back. */
    static void closeAlert() {
        try { if (connected != null && alertKey != null) connected.cancelNotification(alertKey); }
        catch (RuntimeException e) { /* access was just withdrawn */ }
        alertTitle = alertText = alertDetails = alertKey = null;
    }

    static String navTitle, navText;
    /** Android Auto directions shared by Open Headunit; null when there is no route. */
    static HeadunitRoute route;
    static Runnable onNav;
    static final String MAPS = "com.google.android.apps.maps";

    /** Only a running route counts, not Maps' other notices. */
    private static boolean isRoute(StatusBarNotification posted) {
        return MAPS.equals(posted.getPackageName())
                && (posted.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0
                // Offline map downloads are ongoing too, but show progress.
                && posted.getNotification().extras.getInt(Notification.EXTRA_PROGRESS_MAX) == 0;
    }

    private static String navKey;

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
        connected = this;
        StatusBarNotification[] active;
        // Android can withdraw access in the same moment it connects.
        try { active = getActiveNotifications(); } catch (RuntimeException e) { return; }
        if (active != null) for (StatusBarNotification posted : active)
            onNotificationPosted(posted);
    }

    @Override public void onListenerDisconnected() {
        connected = null;
        navTitle = navText = null;
        if (onNav != null) onNav.run();
    }

    @Override public void onNotificationRemoved(StatusBarNotification posted) {
        if (posted.getKey().equals(alertKey)) {
            alertTitle = alertText = alertDetails = alertKey = null;
            if (onAlert != null) onAlert.run();
        }
        if (!MAPS.equals(posted.getPackageName()) || !posted.getKey().equals(navKey)) return;
        navTitle = navText = null;
        if (onNav != null) onNav.run();
    }

    static boolean isCarApp(String packageName) { return packageName.contains("nonda"); }

    @Override public void onNotificationPosted(StatusBarNotification posted) {
        Notification n = posted.getNotification();
        if (isRoute(posted)) { navKey = posted.getKey(); route(n); return; }
        // The car app's permanent "running" notice is not an alert.
        if (!isCarApp(posted.getPackageName()) || (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_GROUP_SUMMARY)) != 0) return;
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence body = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        if (title == null && body == null) return;
        String head = title == null ? "Car alert" : title.toString(), rest = body == null ? "" : body.toString();
        // The same alert posted again should not slide in twice.
        if (posted.getKey().equals(alertKey) && head.equals(alertTitle) && rest.equals(alertText)) return;
        show(head, rest, null);
        alertKey = posted.getKey();
    }
}
