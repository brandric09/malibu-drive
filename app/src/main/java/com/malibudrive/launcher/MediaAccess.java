package com.malibudrive.launcher;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Lets the launcher read the current song title, and show alerts from the ZUS car app
 * and the next turn while Google Maps on this screen is navigating. It also reads the song from
 * Open Headunit's own notification, which survives when its media card loses it.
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
    /** When the last direction arrived. */
    static long routeAt;
    static Runnable onNav;
    /** The phone's song from Open Headunit's notification; songName is null when there is none. */
    static String songName, songBy, songTimes;
    static boolean songPlaying;
    private static int songMark;
    /** What picture the phone last sent, for the check in Settings. */
    static String sent = "no song yet";
    static android.graphics.Bitmap songCover;
    static Runnable onSong;
    private static String songKey;

    private static boolean isSong(StatusBarNotification posted) {
        return HeadunitRoute.PACKAGE.equals(posted.getPackageName())
                && "media_v2".equals(posted.getNotification().getChannelId());
    }

    /** Posted again every second with the position, so only a real change reaches the screen. */
    private static void song(StatusBarNotification posted) {
        Notification n = posted.getNotification();
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null || title.toString().trim().isEmpty()) return;
        CharSequence by = n.extras.getCharSequence(Notification.EXTRA_TEXT);
        String name = title.toString(), artist = by == null ? "" : by.toString();
        // Previous, play or pause, next: the middle one is named after what it would do.
        boolean playing = n.actions != null && n.actions.length == 3
                && String.valueOf(n.actions[1].title).toLowerCase(java.util.Locale.US).startsWith("pause");
        CharSequence times = n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
        songTimes = times == null ? null : times.toString();
        android.os.Parcelable full = n.extras.getParcelable(Notification.EXTRA_PICTURE);
        android.graphics.Bitmap cover = full instanceof android.graphics.Bitmap ? (android.graphics.Bitmap) full : null;
        // The phone may send the same song again without its picture: the good one stays.
        boolean kept = Covers.blank(cover) && name.equals(songName) && artist.equals(songBy) && songCover != null;
        if (kept) cover = songCover;
        boolean same = name.equals(songName) && artist.equals(songBy) && playing == songPlaying
                && Covers.mark(cover) == songMark;   // a better picture may follow the first one
        songMark = Covers.mark(cover);
        if (!same && !kept) sent = cover == null ? "none" : cover.getWidth() + " x " + cover.getHeight() + (Covers.blank(cover) ? ", empty" : ", good");
        if (!same && Covers.blank(cover)) {
            cover = null;
            // Looked up now, so it is ready when the home screen comes back.
            if (connected != null) Covers.get(connected, name, artist, () -> { if (onSong != null) onSong.run(); });
        }
        if (same) cover = songCover;   // keep the picture already on screen, not a new copy each second
        songKey = posted.getKey();
        songName = name; songBy = artist; songPlaying = playing; songCover = cover;
        if (!same && onSong != null) onSong.run();
    }

    private static long askedAt;
    /** Android can leave the reader switched on but not running, mostly after an update or low memory. */
    static boolean running() { return connected != null; }

    /** Starts the reader again when Android let it go, and picks up a song it may have missed. */
    static void wake(android.content.Context c) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (connected == null) {
            if (askedAt != 0 && now - askedAt < 12_000) return;
            askedAt = now;
            try { requestRebind(new android.content.ComponentName(c, MediaAccess.class)); }
            catch (RuntimeException e) { /* tried again later */ }
            return;
        }
        if (songName != null) return;
        try {
            StatusBarNotification[] active = connected.getActiveNotifications();
            if (active != null) for (StatusBarNotification posted : active) if (isSong(posted)) song(posted);
        } catch (RuntimeException e) { /* access was just withdrawn */ }
    }

    static void clearSong() {
        songName = songBy = songTimes = songKey = null;
        songPlaying = false;
        songCover = null;
        if (onSong != null) onSong.run();
    }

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
        clearSong();
    }

    @Override public void onNotificationRemoved(StatusBarNotification posted) {
        if (posted.getKey().equals(songKey)) { clearSong(); return; }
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
        if (isSong(posted)) { song(posted); return; }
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
