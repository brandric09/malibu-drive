package com.malibudrive.launcher;

import static org.junit.Assert.*;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE, qualifiers = "w1024dp-h600dp-land")
public class LauncherUiTest {
    private ActivityController<MainActivity> controller;
    private MainActivity activity;

    @Before public void setup() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        activity = controller.get();
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
        MediaAccess.closeAlert();
        MediaAccess.navTitle = MediaAccess.navText = null;
        MediaAccess.route = null;
    }

    private View findText(View node, String target) {
        if (node instanceof TextView && target.contentEquals(((TextView) node).getText())) return node;
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findText(group.getChildAt(i), target);
                if (result != null) return result;
            }
        }
        return null;
    }

    private View find(String text) {
        return findText(activity.getWindow().getDecorView(), text);
    }

    @Test public void homeContainsRealShortcutsAndSettings() {
        assertNotNull(find("Malibu Drive"));
        assertNotNull(find("Navigate  ›"));
        assertNotNull(find("Android Auto"));
        assertNotNull(find("iPhone"));
        assertNotNull(find("Radio"));
        assertNotNull(find("Camera"));
        assertNotNull(find("Car health"));
        assertNotNull(find("All apps"));
        assertNotNull(find("Settings"));
    }

    @Test public void nightModeIsSelectableAndRetainsTheCameraButton() {
        find("Settings").performClick();
        assertNotNull(find("Day and night mode"));
        tap("Day and night mode");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getListView().performItemClick(null, 2, 2);
        assertEquals("night", activity.getSharedPreferences("malibu_drive", Context.MODE_PRIVATE).getString("theme_mode", ""));
        assertNotNull(find("Night brightness"));
        find("‹  Home").performClick();
        assertNotNull(find("Night"));
        assertNotNull(find("Camera"));
        assertEquals(Color.parseColor("#0B0E14"),
                ((android.graphics.drawable.GradientDrawable) ((android.graphics.drawable.LayerDrawable) ((ViewGroup) activity.getWindow().getDecorView().findViewById(android.R.id.content)).getChildAt(0).getBackground()).getDrawable(0)).getColors()[0]);
    }

    @Test public void dayNightButtonFlipsInOneTap() {
        // The starting mode depends on the clock, so flip from whichever is showing.
        String first = find("Day") != null ? "Day" : "Night";
        String other = first.equals("Day") ? "Night" : "Day";
        tap(first);
        assertNotNull(find(other));
        tap(other);
        assertNotNull(find(first));
    }

    @Test public void leavingLauncherReleasesWindowBrightness() {
        float active = activity.getWindow().getAttributes().screenBrightness;
        assertTrue(active >= 0.1f && active <= 1.0f);
        controller.pause();
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                activity.getWindow().getAttributes().screenBrightness, 0.001f);
        controller.resume();
    }

    @Test public void carHealthRequiresExplicitAction() {
        find("Car health").performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        assertNotNull(dialog.getButton(AlertDialog.BUTTON_POSITIVE));
        assertEquals("Read engine codes", dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
    }

    private void install(String label, String pkg) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        ResolveInfo info = new ResolveInfo();
        info.nonLocalizedLabel = label;
        info.activityInfo = new ActivityInfo();
        info.activityInfo.packageName = pkg;
        info.activityInfo.name = pkg + ".Main";
        info.activityInfo.applicationInfo = new ApplicationInfo();
        info.activityInfo.applicationInfo.packageName = pkg;
        Shadows.shadowOf(activity.getPackageManager()).addResolveInfoForIntent(query, info);
    }

    private void tap(String text) {
        View v = find(text);
        while (v != null && !v.hasOnClickListeners()) v = (View) v.getParent();
        assertNotNull(text, v);
        v.performClick();
    }

    private String startedPackage() {
        Intent i = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(i);
        return i.getComponent().getPackageName();
    }

    @Test public void carConnectOpensOpenHeadunitFirst() {
        install("Open Headunit", "example.headunit");
        install("ZLink", "example.zlink");
        tap("Android Auto");
        assertEquals("example.headunit", startedPackage());
    }

    @Test public void iPhoneOpensZlink() {
        install("Open Headunit", "example.headunit");
        install("ZLink", "example.zlink");
        tap("iPhone");
        assertEquals("example.zlink", startedPackage());
    }

    @Test public void androidNeverOpensZlink() {
        install("ZLink", "example.zlink");
        tap("Android Auto");
        assertEquals(Intent.ACTION_VIEW, Shadows.shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test public void carConnectWithoutEitherOpensDownloadPage() {
        tap("Android Auto");
        Intent i = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, i.getAction());
        assertTrue(i.getDataString().endsWith("/open-headunit/releases"));
    }

    @Test public void androidSettingsOpensFromSettingsScreen() {
        tap("Settings");
        tap("Android settings");
        assertEquals(android.provider.Settings.ACTION_SETTINGS,
                Shadows.shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test public void androidSettingsOpensFromAllApps() {
        install("Radio", "example.radio");
        tap("All apps");
        tap("Android settings");
        assertEquals(android.provider.Settings.ACTION_SETTINGS,
                Shadows.shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test public void carHealthOpensZusWhenInstalled() {
        install("ZUS", "us.nonda.zus");
        tap("Car health");
        assertEquals("us.nonda.zus", startedPackage());
    }

    @Test public void homeShowsTheCurrentRoute() {
        MediaAccess.navTitle = "200 ft · Turn right";
        MediaAccess.navText = "Arrive 5:30 PM";
        tap(find("Day") != null ? "Day" : "Night");
        assertNotNull(find("200 ft · Turn right"));
        assertNotNull(find("Arrive 5:30 PM"));
        MediaAccess.navTitle = MediaAccess.navText = null;
    }

    private static android.service.notification.StatusBarNotification note(String pkg, int id, int flags, String title, String body) {
        android.app.Notification n = new android.app.Notification();
        n.flags = flags;
        n.extras.putCharSequence(android.app.Notification.EXTRA_TITLE, title);
        n.extras.putCharSequence(android.app.Notification.EXTRA_TEXT, body);
        return new android.service.notification.StatusBarNotification(pkg, pkg, id, null, 1, 1, 0, n,
                android.os.Process.myUserHandle(), 0);
    }

    @Test public void onlyZusAlertsAndMapsRoutesReachTheScreen() {
        MediaAccess service = new MediaAccess();
        int ongoing = android.app.Notification.FLAG_ONGOING_EVENT;
        service.onNotificationPosted(note("com.chat", 1, 0, "Private message", "hello"));
        service.onNotificationPosted(note("us.nonda.zus", 2, ongoing, "ZUS is running", ""));
        assertNull(MediaAccess.alertTitle);
        service.onNotificationPosted(note("us.nonda.zus", 3, 0, "Engine alert", "P0420"));
        assertNotNull(find("Engine alert"));
        service.onNotificationRemoved(note("us.nonda.zus", 3, 0, "Engine alert", "P0420"));
        assertNull(find("Engine alert"));
        service.onNotificationPosted(note("com.google.android.apps.maps", 4, ongoing, "200 ft", "Main St"));
        assertNotNull(find("200 ft · Main St"));
        android.service.notification.StatusBarNotification download =
                note("com.google.android.apps.maps", 5, ongoing, "Downloading map", "");
        download.getNotification().extras.putInt(android.app.Notification.EXTRA_PROGRESS_MAX, 100);
        service.onNotificationPosted(download);
        service.onNotificationRemoved(download);
        assertNotNull(find("200 ft · Main St"));
        service.onNotificationRemoved(note("com.google.android.apps.maps", 4, ongoing, "200 ft", "Main St"));
        assertNotNull(find("Navigate  ›"));
    }

    @Test public void engineCodeBannerOpensItsDetails() {
        MediaAccess.show("Check your car", "P0420", "P0420 details");
        tap("View");
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        assertNull(find("Check your car"));
    }

    @Test public void mapStreamIsCutIntoWholePictures() throws Exception {
        byte[] all = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("tests/live_map.h264"));
        for (int step : new int[] {1, 7, 1460, all.length}) {
            int[] seen = new int[3];
            H264Splitter s = new H264Splitter((data, length, key) -> {
                seen[0]++; if (key) seen[1]++; seen[2] += length;
                assertEquals(0, data[0]); assertEquals(0, data[1]);
            });
            for (int at = 0; at < all.length; at += step) {
                int n = Math.min(step, all.length - at);
                s.feed(java.util.Arrays.copyOfRange(all, at, at + n), n);
            }
            s.flush();
            assertEquals("pictures at step " + step, 60, seen[0]);
            assertEquals("key pictures", 2, seen[1]);
            assertEquals("no bytes lost", all.length, seen[2]);
        }
    }

    /** The radio only slept while the car was off, and closed the launcher meanwhile. */
    @Test public void theStartUpClipPlaysAfterASleepThatClosedTheLauncher() throws Exception {
        android.content.SharedPreferences p = activity.getSharedPreferences("intro-test", 0);
        long asleep = android.os.SystemClock.elapsedRealtime() - android.os.SystemClock.uptimeMillis();
        for (String f : new String[] {"slept", "wokeAt"}) {
            java.lang.reflect.Field field = Intro.class.getDeclaredField(f);
            field.setAccessible(true);
            field.setLong(null, -1);
        }
        p.edit().putInt("intro_boot", 0).putLong("intro_slept", asleep - 90_000).commit();
        assertTrue(Intro.due(activity, p));
        assertFalse("only once per start", Intro.due(activity, p));
        java.lang.reflect.Field slept = Intro.class.getDeclaredField("slept");
        slept.setAccessible(true);
        slept.setLong(null, -1);
        assertFalse("restarted without a sleep", Intro.due(activity, p));
    }

    @Test public void songAndPictureCrossOverUnharmed() throws Exception {
        byte[] picture = new byte[40_000];
        new java.util.Random(4).nextBytes(picture);
        java.io.ByteArrayOutputStream wire = new java.io.ByteArrayOutputStream();
        java.io.DataOutputStream out = new java.io.DataOutputStream(wire);
        SongWire.ping(out);
        new SongWire("Kilo (feat. French Montana, Louie V Gutta & Yo Gotti)", null, "Jim Jones", picture).write(out);
        new SongWire("No picture \u00e9", "Shown", null, null).write(out);
        java.io.DataInputStream in = new java.io.DataInputStream(new java.io.ByteArrayInputStream(wire.toByteArray()));
        assertNull(SongWire.read(in));
        SongWire first = SongWire.read(in);
        assertEquals("Kilo (feat. French Montana, Louie V Gutta & Yo Gotti)", first.title);
        assertArrayEquals(picture, first.picture);
        assertEquals("Shown", SongWire.read(in).shownTitle);
        for (byte[] bad : new byte[][] {{1, 2, 3, 4, 1}, {0x4D, 0x44, 0x53, 0x31, 9}, {0x4D, 0x44, 0x53, 0x31, 1, 0, 0, 0, 0, 0, 0, 0x7F, 0, 0, 0}}) {
            try { SongWire.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bad))); fail(); }
            catch (java.io.IOException expected) { }
        }
    }

    /** The owner's phone on 12-29 said "Standing in Kitchen" for "Standing In the Kitchen". */
    @Test public void aSongNamedALittleDifferentlyStillGetsItsCover() throws Exception {
        String reply = "{\"results\":[{\"trackName\":\"Down in the DM\",\"artistName\":\"Yo Gotti\",\"artworkUrl100\":\"https://a/100x100bb.jpg\"},"
                + "{\"trackName\":\"Standing In the Kitchen\",\"artistName\":\"Someone\",\"artworkUrl100\":\"https://b/100x100bb.jpg\"},"
                + "{\"trackName\":\"Standing In the Kitchen\",\"artistName\":\"Yo Gotti\",\"artworkUrl100\":\"https://c/100x100bb.jpg\"}]}";
        assertEquals("https://c/400x400bb.jpg", Covers.pick(reply, "Standing in Kitchen", "Yo Gotti"));
        assertNull(Covers.pick(reply, "Kitchen", "Yo Gotti"));
        assertNull(Covers.pick(reply, "The", "Yo Gotti"));
        String faces = "{\"data\":[{\"name\":\"Yo Gotti Jr\",\"picture_big\":\"https://x/1.jpg\"},{\"name\":\"Yo Gotti\",\"picture_big\":\"https://x/2.jpg\"}]}";
        assertEquals("https://x/2.jpg", Covers.pickFace(faces, "Yo Gotti, Moneybagg Yo"));
        assertNull(Covers.pickFace("{\"data\":[{\"name\":\"Yo Gotti\",\"picture_big\":\"https://x/images/artist//500.jpg\"}]}", "Yo Gotti"));
    }

    /** The reader missed the song's notice: it is picked up from those still showing. */
    @Test public void aMissedSongIsPickedUp() {
        MediaAccess service = Robolectric.setupService(MediaAccess.class);
        service.onListenerConnected();
        assertTrue(MediaAccess.running());
        android.app.Notification n = new android.app.Notification.Builder(activity, "media_v2")
                .setContentTitle("Missed Song").setContentText("Someone").build();
        ((org.robolectric.shadows.ShadowNotificationListenerService) Shadows.shadowOf((android.service.notification.NotificationListenerService) service))
                .addActiveNotification(HeadunitRoute.PACKAGE, 2, n);
        assertNull(MediaAccess.songName);
        MediaAccess.wake(activity);
        assertEquals("Missed Song", MediaAccess.songName);
        service.onListenerDisconnected();
        assertFalse(MediaAccess.running());
        assertNull(MediaAccess.songName);
        MediaAccess.wake(activity);   // asks Android to start it again; must not fail
    }

    /** Open Headunit greets with SPS and PPS, may continue mid-stream, and sends later key pictures bare. */
    @Test public void keyPictureGetsInstructionsThatCameEarlier() {
        byte[] sps = {0, 0, 0, 1, 0x67, 1, 2, 3}, pps = {0, 0, 0, 1, 0x68, 4, 5, 6};
        byte[] p = {0, 0, 0, 1, 0x41, (byte) 0x9A, 7, 7}, idr = {0, 0, 0, 1, 0x65, (byte) 0x88, 8, 8};
        java.util.List<byte[]> keys = new java.util.ArrayList<>();
        H264Splitter s = new H264Splitter((data, length, key) -> { if (key) keys.add(data); });
        for (byte[] part : new byte[][] {sps, pps, p, p, idr, p, idr, p}) s.feed(part, part.length);
        s.flush();
        assertEquals(2, keys.size());
        for (byte[] key : keys) {
            assertEquals(24, key.length);
            assertEquals(0x67, key[4]); assertEquals(0x68, key[12]); assertEquals(0x65, key[20]);
        }
    }

    @Test public void openHeadunitStateReply() {
        assertEquals(Boolean.TRUE, HeadunitRoute.connected("{\"action\":\"x\",\"connected\":true,\"ok\":true}"));
        assertEquals(Boolean.FALSE, HeadunitRoute.connected("{\"connected\": false}"));
        assertNull(HeadunitRoute.connected(null));
        assertNull(HeadunitRoute.connected("{}"));
        assertEquals("The phone's connection dropped", HeadunitRoute.ended("disconnected", "link_lost"));
        assertEquals("", HeadunitRoute.ended("projecting", ""));
    }

    @Test public void townAndWeather() throws Exception {
        java.nio.file.Path towns = java.nio.file.Paths.get("app/src/main/assets/towns.txt");
        assertEquals("Red Bud, IL", Outside.nearest(java.nio.file.Files.newBufferedReader(towns), 38.21, -89.99));
        assertEquals("", Outside.nearest(java.nio.file.Files.newBufferedReader(towns), 0, 0));
        Outside.Weather w = Outside.Weather.parse("{\"current\":{\"temperature_2m\":-3.6,\"apparent_temperature\":-9.2,"
                + "\"weather_code\":66,\"wind_speed_10m\":12.4,\"is_day\":0},\"daily\":{\"temperature_2m_max\":[31.5],"
                + "\"temperature_2m_min\":[-5.1],\"precipitation_probability_max\":[null]}}");
        assertEquals(-4, w.temp); assertEquals(32, w.high); assertEquals(0, w.rain);
        assertEquals("Freezing rain, roads may be icy", w.words());
        assertNotNull(find("Turn on weather"));
    }

    @Test public void coverNeedsTheSameSongAndArtist() throws Exception {
        String reply = "{\"results\":[{\"trackName\":\"Thug\",\"artistName\":\"Somebody Else\",\"artworkUrl100\":\"https://a/100x100bb.jpg\"},"
                + "{\"trackName\":\"Thug (feat. A)\",\"artistName\":\"Slim Thug & B\",\"artworkUrl100\":\"https://b/100x100bb.jpg\"}]}";
        assertEquals("https://b/400x400bb.jpg", Covers.pick(reply, "Thug", "Slim Thug"));
        assertNull(Covers.pick(reply, "Thugs", "Slim Thug"));
        assertNull(Covers.pick(reply, "Thug", "Slim"  + "mer"));
        assertEquals("wasted", Covers.clean("Wasted (feat. Plies)"));
        assertTrue(Net.known("is1-ssl.mzstatic.com"));
        assertFalse(Net.known("evilmzstatic.com"));
    }

    @Test public void streetMapPosition() {
        double[] t = StreetMap.tile(37.0237, -94.7352, 16);   // Baxter Springs
        assertEquals(15521, (int) t[0]);
        assertEquals(25503, (int) t[1]);
        assertEquals(1, StreetMap.tile(0, 0, 1)[1], 1e-9);
    }

    @Test public void homeIsFullScreenWithAClock() {
        int ui = activity.getWindow().getDecorView().getSystemUiVisibility();
        assertTrue((ui & View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY) != 0 && (ui & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0);
        assertNotNull(find(android.text.format.DateFormat.getTimeFormat(activity).format(new java.util.Date())));
    }

    @Test public void roadLineMustAgreeWithThePhone() throws Exception {
        String reply = "{\"routes\":[{\"distance\":9000,\"geometry\":{\"coordinates\":[[-94.7,37.0],[-94.7,37.08]]}},"
                + "{\"distance\":10100,\"geometry\":{\"coordinates\":[[-94.7,37.0],[-94.6,37.0],[-94.6,37.01]]}}]}";
        double[] line = RouteLine.line(reply, 10000);
        assertEquals(6, line.length);
        assertEquals(37.01, line[4], 1e-9);
        assertNull(RouteLine.line(reply, 20000));
        assertEquals(0, RouteLine.away(line, 37.0, -94.65), 0.5);
        assertEquals(111, RouteLine.away(line, 37.001, -94.65), 2);
        assertEquals(2, RouteLine.nearest(line, 37.005, -94.6));
    }

    @Test public void musicCardOpensTheFullScreenPlayer() {
        android.provider.Settings.Secure.putString(activity.getContentResolver(), "enabled_notification_listeners",
                activity.getPackageName() + "/com.malibudrive.launcher.MediaAccess");
        View card = find("Your music");
        while (!card.hasOnClickListeners()) card = (View) card.getParent();
        card.performClick();
        assertNotNull(find("Play a song on your phone"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        activity.onBackPressed();
        assertNull(find("Play a song on your phone"));
    }

    @Test public void secondCoverSourceNeedsTheSameSong() throws Exception {
        String reply = "{\"data\":[{\"title\":\"Surf Swag\",\"artist\":{\"name\":\"Someone\"},\"album\":{\"cover_big\":\"https://x/1.jpg\"}},"
                + "{\"title\":\"Surf Swag (feat. A)\",\"artist\":{\"name\":\"Lil Wayne\"},\"album\":{\"cover_big\":\"https://x/2.jpg\"}}]}";
        assertEquals("https://x/2.jpg", Covers.pickDeezer(reply, "Surf Swag", "Lil Wayne"));
        assertNull(Covers.pickDeezer("{\"error\":{}}", "Surf Swag", "Lil Wayne"));
        assertFalse(Net.known("dzcdn.net.example.com"));
    }

    @Test public void offlineGpsIsOffered() {
        tap("Settings"); tap("Phone & maps"); tap("Offline GPS");
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
    }

    @Test public void coverSearchUsesTheFirstArtist() {
        assertEquals("Do It Remix Gucci Mane", Covers.words("Do It (Remix)", "Gucci Mane, Yo Gotti, Nelly & Travis Porter"));
        assertEquals("No Mediocre T.I.", Covers.words("No Mediocre (feat. Iggy Azalea)", "T.I."));
        assertEquals("Head toward US-59 N", HeadunitRoute.of(1, 3, "Depart", -1, "toward US-59 N", "", 600, 5000, "").road);
    }

    @Test public void onlyCarPlayCountsAsAnIphone() {
        assertEquals(true, MainActivity.iphone("CONNECTED", "carplay_wireless"));
        assertEquals(false, MainActivity.iphone("CONNECTED", "auto_wireless"));
        assertEquals(false, MainActivity.iphone("DISCONNECT", null));
        assertNull(MainActivity.iphone("MAIN_PAGE_SHOW", "carplay_wired"));
    }

    @Test public void mapTurnsTheShortWay() {
        assertEquals(180, StreetMap.direction(37.01, -94.7, 37.0, -94.7), 0.01);
        assertEquals(90, StreetMap.direction(37, -94.71, 37, -94.7), 0.01);
        assertEquals(20, StreetMap.turn(350, 10), 0.01);
        assertEquals(-20, StreetMap.turn(10, 350), 0.01);
    }

    @Test public void lastSongShowsUntilTheNextOne() {
        assertEquals("35 min · 6.2 mi · 2:48 PM", HeadunitRoute.of(4, 1, "Turn", 90, "A", "2:48 PM", 2100, 10000, "").summary);
        assertTrue(Covers.blank(null));
    }

    @Test public void songTimes() {
        assertEquals("2:05", SongBar.clock(125_900));
        assertEquals("1:01:01", SongBar.clock(3_661_000));
        assertEquals(243_000, SongBar.times("02:05 / 04:03")[1]);
        assertEquals(125_000, SongBar.times("02:05 / 04:03")[0]);
        assertNull(SongBar.times("02:05"));
        assertNull(SongBar.times(null));
    }

    @Test public void openHeadunitDirections() {
        HeadunitRoute r = HeadunitRoute.of(4, 2, "Turn", 480, "Main St", "5:30 PM", 720, 6500, "725 Circle Dr");
        assertEquals("→", r.arrow);
        assertEquals("0.3 mi", r.distance);
        assertEquals("Turn right onto Main St", r.road);
        assertEquals("Arrive 5:30 PM · 12 min · 4.0 mi · 725 Circle Dr", r.trip);
        assertEquals("300 ft", HeadunitRoute.distance(90));
        assertNull(HeadunitRoute.of(0, 3, "Action", -1, "", "", -1, -1, ""));
    }

    @Test public void homeButtonClosesPopUps() {
        tap("Car health");
        AlertDialog open = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(open.isShowing());
        controller.newIntent(new Intent(Intent.ACTION_MAIN));
        assertFalse(open.isShowing());
    }

    @Test public void appsAreFoundByPackageWhateverTheirName() {
        install("Phone Link", "com.zjinnova.zlink");
        install("HUR", "com.andrerinas.headunitrevived");
        tap("iPhone");
        assertEquals("com.zjinnova.zlink", startedPackage());
        tap("Android Auto");
        assertEquals("com.andrerinas.headunitrevived", startedPackage());
    }

    @Test public void wrongFactoryTimeZoneDoesNotSwapDayAndNight() {
        java.util.TimeZone before = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
            java.util.Calendar c = java.util.Calendar.getInstance();
            boolean noonish = c.get(java.util.Calendar.HOUR_OF_DAY) >= 9 && c.get(java.util.Calendar.HOUR_OF_DAY) < 16;
            boolean dark = c.get(java.util.Calendar.HOUR_OF_DAY) >= 21 || c.get(java.util.Calendar.HOUR_OF_DAY) < 5;
            controller.newIntent(new Intent(Intent.ACTION_MAIN));
            if (noonish) assertNotNull(find("Day"));
            if (dark) assertNotNull(find("Night"));
        } finally { java.util.TimeZone.setDefault(before); }
    }

    @Test public void carAlertBannerShowsAndCloses() {
        MediaAccess.alertTitle = "Check engine";
        MediaAccess.alertText = "Test alert";
        tap(find("Day") != null ? "Day" : "Night");
        assertNotNull(find("Check engine"));
        tap("Close");
        assertEquals(null, MediaAccess.alertTitle);
    }

    @Test public void radioOpensInOneTap() {
        install("Radio", "example.radio");
        tap("Radio");
        assertEquals("example.radio", startedPackage());
    }

    @Test public void settingsTabsShowTheirRows() {
        install("ZLink", "example.zlink");
        tap("Settings");
        assertNotNull(find("Day and night mode"));
        tap("Apps");
        assertNotNull(find("Android Auto button"));
        tap("Car");
        assertNotNull(find("Check car when launcher opens"));
        tap("Phone & maps");
        tap("Apple CarPlay");
        assertEquals("example.zlink", startedPackage());
    }
}
