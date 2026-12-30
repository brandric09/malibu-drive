package com.malibudrive.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Ordinary Android home activity: no overlays, no root, and no access to the
 * reverse-camera stream. Vendor firmware retains responsibility for reversing.
 */
public final class MainActivity extends Activity implements SensorEventListener {
    private static final String PREFS = "malibu_drive";
    private static final int REQ_BLUETOOTH = 44;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private SensorManager sensorManager;
    private Sensor lightSensor;
    private boolean resumed;
    private boolean sensorDay;
    private boolean hasSensorValue;
    private int pendingSensorState = -1;
    private long pendingSensorSince;
    private boolean showingSettings;
    private int settingsTab;
    private boolean showingApps;
    private String appsTitle, appsKey;
    private boolean appsOpen, appsFromSettings;
    private Boolean lastDay;
    private ObdReader obdReader;
    private AlertDialog obdDialog;
    private int bg, card, text, muted, border, accent, accentSoft;

    private ImageView songArt;
    private TextView songTitle, songArtist, playButton, coverNote;
    private boolean songKnown;
    private MediaSessionManager sessions;
    private MediaController player;
    private final MediaController.Callback playerCallback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata data) { showSong(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { showSong(); }
        @Override public void onSessionDestroyed() { followPlayer(null); }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener = this::pickPlayer;

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            maybeUpdateTheme();
            showClock();
            // On the minute, so the clock never lags.
            handler.postDelayed(this, Math.min(15000, 60_050 - System.currentTimeMillis() % 60_000));
        }
    };

    /** Same layout on every display and text size setting: always 1024 units across. */
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        android.util.DisplayMetrics screen = base.getResources().getDisplayMetrics();
        android.content.res.Configuration fit = new android.content.res.Configuration();
        fit.densityDpi = Math.max(120, Math.max(screen.widthPixels, screen.heightPixels) * 160 / 1024);
        fit.fontScale = 1f;
        applyOverrideConfiguration(fit);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        lightSensor = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        outside = new Outside(this, prefs, this::showOutside);
        outside.onMove = l -> {
            if (streets != null) streets.moveTo(l);
            here = l;
            planRoute();
        };
        RouteLine.onChange = () -> { if (streets != null) streets.route(RouteLine.points); };
        // Kept while the launcher is behind Android Auto, so the route is ready on return.
        android.content.IntentFilter shared = new android.content.IntentFilter(HeadunitRoute.NAVIGATION);
        shared.addAction(HeadunitRoute.SESSION);
        registerReceiver(headunit, shared);
        android.content.IntentFilter power = new android.content.IntentFilter(Intent.ACTION_SCREEN_ON);
        power.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screenPower, power);
        registerReceiver(zlink, new android.content.IntentFilter("com.zjinnova.zlink"));
        showHome();
    }

    private final android.content.BroadcastReceiver screenPower = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent i) {
            Intro.screen(Intent.ACTION_SCREEN_ON.equals(i.getAction()));
            if (!resumed) return;
            maybeUpdateTheme();
            if (Intro.due(MainActivity.this, prefs)) Intro.play(MainActivity.this);
        }
    };

    /** An iPhone is on CarPlay in the radio's own ZLink app. */
    private static boolean iphoneOn;
    private boolean iphoneCard;

    /** Null when the message says nothing about whether a phone is connected. */
    static Boolean iphone(String status, String mode) {
        if (status == null) return null;
        switch (status) {
            case "CONNECTED": case "MAIN_AUDIO_START": case "PHONE_CALL_ON":
                return mode == null ? null : mode.toLowerCase(Locale.US).startsWith("carplay");
            case "DISCONNECT": case "DISCONNECTED": case "EXITED": return false;
            default: return null;
        }
    }

    /** ZLink says when a phone comes and goes, but not which song it plays. */
    private final android.content.BroadcastReceiver zlink = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent i) {
            Boolean now = iphone(i.getStringExtra("status"), i.getStringExtra("phoneMode"));
            if (now == null || now == iphoneOn) return;
            iphoneOn = now;
            if (!resumed) return;
            try { if (sessions != null) { pickPlayer(sessions.getActiveSessions(mediaAccess())); return; } }
            catch (SecurityException e) { /* access was just withdrawn */ }
            showSong();
        }
    };

    private final android.content.BroadcastReceiver headunit = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent i) {
            if (HeadunitRoute.SESSION.equals(i.getAction())) {
                String state = i.getStringExtra("state");
                headunitConnected = "connected".equals(state) || "projecting".equals(state);
                headunitReason = HeadunitRoute.ended(state, i.getStringExtra("reason"));
                if (resumed) showSong();
                if (!"disconnected".equals(state) && !"failed".equals(state)) return;
                MediaAccess.route = null;
                RouteLine.clear();
            } else {
                MediaAccess.route = HeadunitRoute.of(i.getIntExtra("next_event_type", 0), i.getIntExtra("turn_side", 3),
                        i.getStringExtra("action_text"), i.getIntExtra("distance_meters", -1), i.getStringExtra("road"),
                        i.getStringExtra("estimated_arrival"), i.getLongExtra("total_time_seconds", -1),
                        i.getIntExtra("total_distance_meters", -1), i.getStringExtra("destination"));
                MediaAccess.routeAt = SystemClock.elapsedRealtime();
                if (!prefs.getBoolean("directions_seen", false)) prefs.edit().putBoolean("directions_seen", true).apply();
                if (MediaAccess.route == null) RouteLine.clear(); else planRoute();
            }
            if (resumed) showRoute();
        }
    };

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        phoneSince = SystemClock.elapsedRealtime();
        registerLightSensor();
        if (showingApps) showAppGrid(); // apps may have been added or removed meanwhile
        maybeUpdateTheme();
        applyWindowBrightness();
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        outside.start();
        showOutside();
        handler.removeCallbacks(askHeadunit);
        handler.postDelayed(askHeadunit, 300);
        handler.postDelayed(() -> { if (resumed) showRoute(); }, 2600);
        autoCheckCar();
        videoNext = false;
        if (phoneSong == null) { phoneSong = new PhoneSong(this, () -> { if (resumed) showSong(); }); phoneSong.start(); }
        phoneSong.want(phoneOn(), true);
        if (liveMap != null) liveMap.back();
        if (songAccess()) MediaAccess.wake(this);
        watchMusic();
        MediaAccess.onAlert = this::showAlert;
        MediaAccess.onNav = this::showRoute;
        MediaAccess.onSong = () -> {
            // The phone's song wins over an idle player of the radio itself.
            try { if (sessions != null && !headunitRunning()) { pickPlayer(sessions.getActiveSessions(mediaAccess())); return; } }
            catch (SecurityException e) { /* access was just withdrawn */ }
            showSong();
        };
        showRoute();
        showAlert();
        if (Intro.due(this, prefs)) Intro.play(this);
        Intro.then(() -> { if (resumed) offerOldRemoval(); });
    }

    @Override protected void onPause() {
        resumed = false;
        if (phoneSong != null) phoneSong.want(phoneOn(), false);   // stays connected, but does not search
        // Android Auto and CarPlay need the video decoder; behind anything else the map keeps running.
        if (liveMap != null) liveMap.away(!videoNext);
        stopWatchingMusic();
        MediaAccess.onAlert = null;
        MediaAccess.onNav = null;
        MediaAccess.onSong = null;
        handler.removeCallbacks(clockTick);
        handler.removeCallbacks(askHeadunit);
        handler.removeCallbacks(songTick);
        outside.stop();
        if (sensorManager != null) sensorManager.unregisterListener(this);
        if (obdReader != null) { obdReader.cancel(); obdReader = null; }
        if (obdDialog != null) { obdDialog.dismiss(); obdDialog = null; }
        // The launcher only overrides brightness while its own window is in front.
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
        super.onPause();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (showingApps) showAppGrid(); else if (showingSettings) showSettings(); else showHome();
    }

    /** The radio's Home button returns to the launcher's home screen. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (openDialog != null && openDialog.isShowing()) openDialog.cancel();
        // Already there: nothing to draw again, so nothing flickers.
        if (!showingSettings && !showingApps && lastDay != null && lastDay == isDay()) closePlayer(); else showHome();
    }

    @Override public void onBackPressed() {
        if (bigPlayer != null) closePlayer(); else if (showingApps) closeApps(); else if (showingSettings) showHome();
        else if (!isDefaultHome()) super.onBackPressed();
    }

    /** As the home screen there is nothing behind it, so Back must not close and redraw it. */
    private boolean isDefaultHome() {
        ResolveInfo home = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        return home != null && home.activityInfo != null && getPackageName().equals(home.activityInfo.packageName);
    }

    @Override protected void onDestroy() {
        unregisterReceiver(headunit);
        unregisterReceiver(screenPower);
        unregisterReceiver(zlink);
        outside.close();
        if (phoneSong != null) phoneSong.close();
        if (liveMap != null) liveMap.close();
        if (openDialog != null && openDialog.isShowing()) openDialog.dismiss();
        super.onDestroy();
    }

    private AlertDialog openDialog;

    /** Pop-ups follow day and night, and the Home button closes them. */
    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, isDay() ? android.R.style.Theme_Material_Light_Dialog_Alert
                : android.R.style.Theme_Material_Dialog_Alert) {
            @Override public AlertDialog create() {
                openDialog = super.create();
                openDialog.getWindow().getDecorView().setSystemUiVisibility(FULL);   // stay full screen behind it
                return openDialog;
            }
        };
    }

    private void registerLightSensor() {
        if (sensorManager == null) return;
        sensorManager.unregisterListener(this);
        if ("sensor".equals(prefs.getString("theme_mode", "auto")) && lightSensor != null)
            sensorManager.registerListener(this, lightSensor, SensorManager.SENSOR_DELAY_NORMAL);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_LIGHT || event.values.length == 0) return;
        float lux = event.values[0];
        if (Float.isNaN(lux) || Float.isInfinite(lux) || lux < 0) return;
        if (!hasSensorValue) {
            sensorDay = lux >= 40f;
            hasSensorValue = true;
            maybeUpdateTheme();
            return;
        }
        int candidate = lux <= 20f ? 0 : lux >= 80f ? 1 : (sensorDay ? 1 : 0);
        if (candidate == (sensorDay ? 1 : 0)) { pendingSensorState = -1; return; }
        long now = SystemClock.elapsedRealtime();
        if (candidate != pendingSensorState) {
            pendingSensorState = candidate;
            pendingSensorSince = now;
        } else if (now - pendingSensorSince >= 5000) {
            sensorDay = candidate == 1;
            pendingSensorState = -1;
            maybeUpdateTheme();
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    /** Middle of the US: within about half an hour for Central time, with no location permission. */
    private static final int NIGHT_BRIGHTNESS = 80;
    private static final double LATITUDE = 37, LONGITUDE = -95;

    private boolean isDay() {
        String mode = prefs.getString("theme_mode", "auto");
        if ("day".equals(mode)) return true;
        if ("night".equals(mode)) return false;
        if ("sensor".equals(mode) && lightSensor != null && hasSensorValue) return sensorDay;
        // Never longer than a day, in case the radio's clock was wrong when it was set.
        long left = prefs.getLong("override_until", 0) - System.currentTimeMillis();
        if (left > 0 && left <= 86400000L)
            return prefs.getBoolean("override_day", true);
        int[] sun = sunToday();
        return ThemeSchedule.isDay(minuteNow(), sun[0], sun[1]);
    }

    private int minuteNow() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        return c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
    }

    private int[] sunToday() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int offset = c.getTimeZone().getOffset(c.getTimeInMillis()) / 60000;
        // Radios often keep a factory time zone while the clock is set by hand. Trust the clock.
        if (offset < -600 || offset > -240)
            offset = java.util.TimeZone.getTimeZone("America/Chicago").getOffset(c.getTimeInMillis()) / 60000;
        return ThemeSchedule.sun(c.get(java.util.Calendar.DAY_OF_YEAR), LATITUDE, LONGITUDE, offset);
    }

    private void maybeUpdateTheme() {
        if (showingApps) return;
        boolean day = isDay();
        if (lastDay == null || lastDay != day) {
            boolean big = bigPlayer != null;
            if (showingSettings) showSettings(); else showHome();
            if (big) openPlayer();
        }
    }

    /**
     * No system bars. A swipe from the top slides them over the launcher and they leave by
     * themselves. The layout always has the full screen, so nothing jumps when they come and go.
     */
    private static final int FULL = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

    private void fullScreen() { getWindow().getDecorView().setSystemUiVisibility(FULL); }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) fullScreen();
    }

    private TextView clock;

    private void showClock() {
        if (clock == null) return;
        String now = android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date());
        if (!now.contentEquals(clock.getText())) clock.setText(now);
    }

    private void chooseColors(boolean day) {
        bg = Color.parseColor(day ? "#FFFFFF" : "#0B0E14");
        card = Color.parseColor(day ? "#F2FFFFFF" : "#33FFFFFF");
        text = Color.parseColor(day ? "#000000" : "#FFFFFF");
        muted = Color.parseColor(day ? "#2A303C" : "#DDE3EE");
        border = Color.parseColor(day ? "#FFD3DBEA" : "#59FFFFFF");
        int style = prefs.getInt("accent", 0);
        String[] dark = {"#2F63D6", "#006F61", "#386438", "#714A17"};
        String[] light = {"#8FB6FF", "#56DDC2", "#A7DE91", "#FFCE83"};
        int safe = Math.max(0, Math.min(style, dark.length - 1));
        accent = Color.parseColor(day ? dark[safe] : light[safe]);
        accentSoft = Color.parseColor(day ? "#EAEEF7" : "#2A3142");
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        fullScreen();
    }

    private void applyWindowBrightness() {
        if (!resumed || prefs == null) return;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (prefs.getBoolean("brightness_control", true)) {
            int percent = prefs.getInt(isDay() ? "brightness_day" : "brightness_night", isDay() ? 100 : NIGHT_BRIGHTNESS);
            lp.screenBrightness = Math.max(0.10f, Math.min(1f, percent / 100f));
        } else {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }
        getWindow().setAttributes(lp);
    }

    private void showHome() {
        closePlayer();
        showingSettings = false;
        showingApps = false;
        boolean day = isDay();
        lastDay = day;
        chooseColors(day);
        applyWindowBrightness();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(14));
        root.setBackground(wallpaper(day));
        if (liveMap != null) liveMap.leaving();
        setContentView(root);

        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        clock = label("", 36, text, true);
        header.addView(clock, new LinearLayout.LayoutParams(-2, -2));
        showClock();
        TextView title = label("Malibu Drive", 19, muted, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1.0f);
        titleLp.leftMargin = dp(16);
        header.addView(title, titleLp);
        outsidePill = pill("", "sun");
        outsidePill.setCompoundDrawables(null, null, null, null);
        outsidePill.setOnClickListener(v -> openOutside());
        LinearLayout.LayoutParams outsideLp = new LinearLayout.LayoutParams(-2, dp(44));
        outsideLp.rightMargin = dp(10);
        header.addView(outsidePill, outsideLp);
        showOutside();
        TextView theme = pill(day ? "Day" : "Night", day ? "sun" : "moon");
        theme.setContentDescription(day ? "Switch to night mode" : "Switch to day mode");
        theme.setOnClickListener(v -> flipDayNight());
        header.addView(theme, new LinearLayout.LayoutParams(dp(112), dp(44)));
        TextView settings = pill("Settings", "gear");
        settings.setOnClickListener(v -> showSettings());
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(dp(132), dp(44));
        settingsLp.leftMargin = dp(10);
        header.addView(settings, settingsLp);
        root.addView(header);

        LinearLayout cards = row();
        LinearLayout.LayoutParams cardsLp = new LinearLayout.LayoutParams(-1, 0, 1);
        cardsLp.topMargin = dp(12);
        cardsLp.bottomMargin = dp(12);
        root.addView(cards, cardsLp);

        FrameLayout navigation = new FrameLayout(this);
        navigation.setBackground(surface(32));
        navigation.setClipToOutline(true);
        streets = new StreetMap(this, day, this::showRoute);
        streets.startAt(outside.latitude(), outside.longitude());
        navigation.addView(streets, new FrameLayout.LayoutParams(-1, -1));
        showOutside();
        // One map for as long as the launcher runs: a new one would have to join the stream again.
        if (liveMap == null) liveMap = new LiveMap(this, this::showRoute);
        else if (liveMap.getParent() != null) ((ViewGroup) liveMap.getParent()).removeView(liveMap);
        liveMap.day(day);
        navigation.addView(liveMap, new FrameLayout.LayoutParams(-1, -1));
        if (resumed) liveMap.back();
        mapNote = label("Loading your phone's map...", 15, Color.WHITE, true);
        mapNote.setPadding(dp(14), dp(7), dp(14), dp(8));
        mapNote.setBackground(rounded(0xD9202A3C, 0x33FFFFFF, 18));
        mapNote.setVisibility(View.GONE);
        FrameLayout.LayoutParams mapNoteLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mapNoteLp.bottomMargin = dp(12);
        LinearLayout navLabel = new LinearLayout(this);
        navLabel.setOrientation(LinearLayout.VERTICAL);
        navLabel.setPadding(dp(20), dp(10), dp(20), dp(10));
        navLabel.setBackground(rounded(accent, accent, 30));
        int onAccent = day ? Color.WHITE : Color.parseColor("#0B1A30");
        navTitle = label("", 24, onAccent, true);
        navText = label("", 14, onAccent, false);
        navText.setSingleLine(false);
        navText.setMaxLines(3);
        // Sized by their own text, so the button grows when the message changes.
        navLabel.addView(navTitle, new LinearLayout.LayoutParams(-2, -2));
        navLabel.addView(navText, new LinearLayout.LayoutParams(-2, -2));
        FrameLayout.LayoutParams navTextLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        navTextLp.setMargins(dp(14), 0, dp(14), dp(14));
        navigation.addView(navLabel, navTextLp);
        navShortcut = navLabel;
        addRouteBars(navigation, day);
        navigation.addView(mapNote, mapNoteLp);
        routeCard = new LinearLayout(this);
        routeCard.setOrientation(LinearLayout.VERTICAL);
        routeCard.setGravity(Gravity.CENTER_VERTICAL);
        routeCard.setPadding(dp(24), dp(12), dp(24), dp(12));
        routeCard.setBackgroundColor(Color.parseColor(day ? "#F2E6EEFF" : "#F2121A2C"));
        LinearLayout next = row();
        next.setGravity(Gravity.CENTER_VERTICAL);
        routeArrow = label("", 76, accent, true);
        next.addView(routeArrow);
        routeDistance = label("", 52, text, true);
        LinearLayout.LayoutParams distanceLp = new LinearLayout.LayoutParams(0, -2, 1);
        distanceLp.leftMargin = dp(18);
        next.addView(routeDistance, distanceLp);
        routeCard.addView(next);
        routeRoad = label("", 24, text, true);
        routeRoad.setSingleLine(false);
        routeRoad.setMaxLines(2);
        routeCard.addView(routeRoad);
        routeTrip = label("", 17, muted, false);
        routeTrip.setSingleLine(false);
        routeTrip.setMaxLines(2);
        LinearLayout.LayoutParams tripLp = new LinearLayout.LayoutParams(-1, -2);
        tripLp.topMargin = dp(8);
        routeCard.addView(routeTrip, tripLp);
        navigation.addView(routeCard, new FrameLayout.LayoutParams(-1, -1));
        showRoute();
        navigation.setContentDescription("Navigation shortcut. Opens your chosen maps app.");
        navigation.setOnClickListener(v -> {
            // No internet, but the phone has a map: say how to show it.
            if (needsSetup()) {
                // A few times only: then Navigate opens the phone's maps again.
                prefs.edit().putInt("setup_taps", prefs.getInt("setup_taps", 0) + 1).apply();
                directionsHelp();
                return;
            }
            if (streets.blank() && phoneOn() && !liveMap.showing()) { directionsHelp(); return; }
            if (iphoneOn && !phoneOn()) { openShortcut("carplay", "Choose your CarPlay app"); return; }
            if (!phoneOn() && streets.blank() && openOffline()) return;
            // While the phone is connected, its own map is the maps app.
            if ((phoneOn() || MediaAccess.route != null || liveMap.showing()) && openAndroidAuto(v)) return;
            if (MediaAccess.navTitle == null || !launchPackage(MediaAccess.MAPS))
                openShortcut("navigation", "Choose your navigation app");
        });
        // Wide enough for the phone's whole 16:9 map: its speed sign sits right at the edge.
        cards.addView(navigation, new LinearLayout.LayoutParams(0, -1, 1.97f));

        // The cover fills the card; song, progress and buttons sit on its darkened lower half.
        FrameLayout music = new FrameLayout(this);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {Color.parseColor("#5B82FF"), Color.parseColor("#B070FF")});
        back.setCornerRadius(dp(32));
        music.setBackground(back);
        music.setClipToOutline(true);
        music.setOnClickListener(v -> {
            if (iphoneCard) { openShortcut("carplay", "Choose your CarPlay app"); return; }
            if ((!songAccess() || HINTS[2].contentEquals(songArtist.getText())) && openSongAccess()) return;
            openPlayer();
        });
        LinearLayout.LayoutParams musicLp = new LinearLayout.LayoutParams(0, -1, 1.0f);
        musicLp.leftMargin = dp(12);
        cards.addView(music, musicLp);
        songArt = new ImageView(this);
        songArt.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        music.addView(songArt, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x00000000, 0x00000000, 0xB3000000, 0xF5000000}));
        music.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        coverNote = label("", 13, 0xCCFFFFFF, false);
        FrameLayout.LayoutParams noteLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        noteLp.topMargin = dp(14);
        music.addView(coverNote, noteLp);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(18), 0, dp(18), dp(12));
        music.addView(words, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        songTitle = label("Your music", 22, Color.WHITE, true);
        songTitle.setSingleLine(false);
        songTitle.setMaxLines(2);
        songArtist = label("Tap to open", 15, 0xE6FFFFFF, false);
        for (TextView line : new TextView[] {songTitle, songArtist}) {
            line.setGravity(Gravity.CENTER);
            line.setShadowLayer(dp(4), 0, dp(1), 0xB3000000);
            words.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        songBar = new SongBar(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(32));
        barLp.topMargin = dp(6);
        words.addView(songBar, barLp);

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        addControl(controls, "⏮", "Previous track", false, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        addControl(controls, "▶ / Ⅱ", "Play or pause active music", true, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        addControl(controls, "⏭", "Next track", false, KeyEvent.KEYCODE_MEDIA_NEXT);
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(-1, -2);
        controlsLp.topMargin = dp(6);
        words.addView(controls, controlsLp);

        LinearLayout shortcuts = row();
        shortcuts.setBackground(surface(40));
        shortcuts.setPadding(dp(6), 0, dp(6), 0);
        root.addView(shortcuts, new LinearLayout.LayoutParams(-1, dp(114)));
        addShortcut(shortcuts, "Phone", "phone", "Choose your phone app", "phone");
        addAction(shortcuts, "Android Auto", "connect", v -> {
            // Connected: right to it. Otherwise Open Headunit's own page, where connecting starts.
            if (phoneOn() && !prefs.contains("shortcut_android_auto") && openAndroidAuto(v)) return;
            openShortcut("android_auto", "Choose your Android Auto app");
        });
        addShortcut(shortcuts, "iPhone", "carplay", "Choose your CarPlay app", "iphone");
        addShortcut(shortcuts, "Radio", "radio", "Choose your radio app", "radio");
        addShortcut(shortcuts, "Camera", "camera", "Choose your camera app", "camera");
        addAction(shortcuts, "Car health", "health", v -> openCarHealth());
        addAction(shortcuts, "All apps", "apps", v -> showApps());
        showSong();
        showAlert();
    }

    private TextView navTitle, navText, routeArrow, routeDistance, routeRoad, routeTrip;
    private View navShortcut;
    private LinearLayout routeCard;
    private LiveMap liveMap;
    private TextView mapNote;
    private PhoneSong phoneSong;
    /** The next screen is Android Auto or CarPlay. */
    private boolean videoNext;
    private long phoneSince;
    private StreetMap streets;

    /** Null until Open Headunit has answered. Its media card says "Connected" even with no phone. */
    private static Boolean headunitConnected;
    private static String headunitReason = "";

    private boolean headunitRunning() {
        return player != null && HeadunitRoute.PACKAGE.equals(player.getPackageName());
    }

    /** Open Headunit is there, even while another player is on the card. */
    private boolean headunitThere;

    /** Asks Open Headunit whether a phone is really connected, while its card is on the home screen. */
    private final Runnable askHeadunit = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (!resumed) return;
            handler.postDelayed(this, 4000);
            if (phoneSong != null) phoneSong.want(phoneOn(), true);
            if (songAccess()) MediaAccess.wake(MainActivity.this);
            showRoute();
            if (headunitRunning() && MediaAccess.songName == null && songLess != songHint()) showSong();
            if (coverless || songFromNotice && soundOn != sound()) showSong();
            if (!headunitThere) {
                // It may share directions without a media card, so only silence ends them.
                if (sessions != null && SystemClock.elapsedRealtime() - MediaAccess.routeAt > 120_000) endRoute();
                return;
            }
            offerDirections();
            Intent ask = new Intent("com.andrerinas.openheadunit.ACTION_QUERY_STATE")
                    .setClassName(HeadunitRoute.PACKAGE, "com.andrerinas.openheadunit.automation.AutomationReceiver");
            sendOrderedBroadcast(ask, null, new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    Boolean now = HeadunitRoute.connected(getResultData());
                    if (now == null || now.equals(headunitConnected)) return;
                    if (now) phoneSince = SystemClock.elapsedRealtime();
                    headunitConnected = now;
                    if (now) headunitReason = ""; else endRoute();
                    if (resumed) showSong();
                }
            }, handler, -1, null, null);
        }
    };

    private android.location.Location here;

    private void planRoute() {
        HeadunitRoute r = MediaAccess.route;
        // The phone's own map already shows its road.
        if (r != null && here != null && !(liveMap != null && liveMap.showing())) RouteLine.update(r.destination, r.metersLeft, here.getLatitude(), here.getLongitude());
    }

    private boolean phoneOn() { return Boolean.TRUE.equals(headunitConnected) && headunitThere; }

    /** Android Auto is gone, so its last directions are too. */
    private void endRoute() {
        if (MediaAccess.route == null) return;
        MediaAccess.route = null;
        RouteLine.clear();
        if (resumed) showRoute();
    }

    /** Straight to the running Android Auto screen, growing out of what was touched. */
    private boolean openAndroidAuto(View from) {
        android.os.Bundle grow = android.app.ActivityOptions.makeScaleUpAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
        videoNext = true;
        if (phoneOn()) try {
            startActivity(new Intent().setClassName(HeadunitRoute.PACKAGE, "com.andrerinas.openheadunit.aap.AapProjectionActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), grow);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) { /* another version: through its front door */ }
        Intent i = getPackageManager().getLaunchIntentForPackage(HeadunitRoute.PACKAGE);
        if (i == null) return false;
        try { startActivity(i, grow); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    private boolean setupOffered;

    /** Android Auto shares directions only with an app chosen in its settings. Asked once, standing still. */
    private void offerDirections() {
        if (setupOffered || prefs.getBoolean("directions_seen", false) && prefs.getBoolean("live_seen", false) || prefs.getInt("directions_asked", 0) >= 2
                || StreetMap.speed > 1 || !phoneOn()
                || Intro.showing() || bigPlayer != null || showingSettings || showingApps
                || openDialog != null && openDialog.isShowing()) return;
        setupOffered = true;
        prefs.edit().putInt("directions_asked", prefs.getInt("directions_asked", 0) + 1).apply();
        directionsHelp();
    }

    /** Android Auto is on, but neither its map nor its directions have ever reached this app. */
    private boolean needsSetup() {
        return phoneOn() && prefs.getInt("setup_taps", 0) < 4 && MediaAccess.route == null && !(liveMap != null && liveMap.showing())
                && !prefs.getBoolean("directions_seen", false) && !prefs.getBoolean("live_seen", false);
    }

    /** What the phone is really sending, in one place, so one photo of it is enough to find a fault. */
    private String phoneCheck() {
        String map = liveMap != null && liveMap.isLive() ? "working, " + liveMap.size() : liveMap == null || liveMap.status().isEmpty() ? "not checked yet"
                : liveMap.status().startsWith("No live map") ? "off, or not reconnected since" : liveMap.status();
        return "Android Auto: " + (phoneOn() ? "connected" : "not connected") + "\nPhone's map: " + map
                + "\nDirections: " + (MediaAccess.route != null ? "working" : prefs.getBoolean("directions_seen", false) ? "received before" : "never received")
                + "\nSong names: " + (!songAccess() ? "off" : !MediaAccess.running() ? "stopped" : MediaAccess.songName != null ? "working" : "on, no song from the phone")
                + "\nSong picture: " + MediaAccess.sent
                + "\nPhone helper: " + PhoneSong.status()
                + "\nThis radio: Android level " + android.os.Build.VERSION.SDK_INT;
    }

    private static final String[] OFFLINE_GPS = {"com.here.app.maps", "app.organicmaps", "app.organicmaps.web", "app.comaps", "net.osmand"};

    private boolean openOffline() {
        for (String app : OFFLINE_GPS) if (launchPackage(app)) return true;
        return false;
    }

    private void offlineHelp() {
        String found = null;
        for (String app : OFFLINE_GPS) if (found == null && getPackageManager().getLaunchIntentForPackage(app) != null) found = app;
        boolean here = "com.here.app.maps".equals(found);
        AlertDialog.Builder d = dialog().setTitle("Offline GPS").setMessage(found == null
                ? "Organic Maps is free, has no ads, and gives directions with no internet.\n\nInstall it, then download your states in it once, while the radio is online."
                : "Do this once, while the radio is online and you are parked:\n\n1. Open " + (here ? "HERE WeGo" : "the maps app")
                + "\n2. Open its menu and choose to download maps\n3. Pick United States, then your states\n\n"
                + "After that it gives directions with no internet. Navigate opens it by itself when there is no signal.");
        d.setPositiveButton(found == null ? "Get Organic Maps" : "Open it", (x, w) -> {
            if (openOffline()) return;
            try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=app.organicmaps"))); }
            catch (ActivityNotFoundException | SecurityException e) { toast("Open the Play Store and search for Organic Maps."); }
        }).setNegativeButton("Close", null).show();
    }

    private void directionsHelp() {
        dialog().setTitle("Show your route here")
                .setMessage("Works without a hotspot. While parked, in Open Headunit's Settings:\n\n"
                        + "1. Graphics > Displays > Second Android Auto screen > Network stream\n"
                        + "    For a sharper map: Stream size > 1280x720\n"
                        + "2. Advanced > Navigation > Share navigation with apps > Malibu Drive > OK > Save\n"
                        + "3. Disconnect Android Auto and connect it again\n\nRight now\n" + phoneCheck())
                .setPositiveButton("Open Headunit", (d, w) -> launchPackage(HeadunitRoute.PACKAGE))
                .setNegativeButton("Later", null).show();
    }

    private void songHelp() {
        dialog().setTitle("Song pictures without a hotspot")
                .setMessage("Android Auto often leaves the picture out. A small helper app on your phone (not on this radio) sends it over Bluetooth.\n\nOnce, on your phone:\n\n"
                        + "1. In the browser open github.com/brandric09/malibu-drive/releases\n2. Download Malibu_Song_Helper.apk and install it\n3. Open it and turn on both steps\n\nRight now\nPhone helper: "
                        + PhoneSong.status() + "\nSong picture from Android Auto: " + MediaAccess.sent + "\nThis radio: Android level " + android.os.Build.VERSION.SDK_INT)
                .setPositiveButton("OK", null).show();
    }

    private LinearLayout turnBar, tripBar;
    private TextView turnArrow, turnDistance, turnRoad, tripSummary, tripPlace;

    /** The next turn across the top of the map and the arrival along the bottom, as on the phone. */
    private void addRouteBars(FrameLayout map, boolean day) {
        barsOver = false;
        turnBar = row();
        turnBar.setGravity(Gravity.CENTER_VERTICAL);
        turnBar.setPadding(dp(18), dp(8), dp(18), dp(10));
        turnBar.setBackground(rounded(Color.parseColor("#F21B4D3E"), 0x33FFFFFF, 24));
        turnArrow = label("", 44, Color.WHITE, true);
        turnBar.addView(turnArrow);
        LinearLayout lines = new LinearLayout(this);
        lines.setOrientation(LinearLayout.VERTICAL);
        turnDistance = label("", 26, Color.WHITE, true);
        turnRoad = label("", 18, 0xFFE3F1EC, true);
        turnRoad.setSingleLine(false);
        turnRoad.setMaxLines(2);
        lines.addView(turnDistance, new LinearLayout.LayoutParams(-1, -2));
        lines.addView(turnRoad, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams linesLp = new LinearLayout.LayoutParams(0, -2, 1);
        linesLp.leftMargin = dp(16);
        turnBar.addView(lines, linesLp);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        top.setMargins(dp(12), dp(12), dp(12), 0);
        map.addView(turnBar, top);

        tripBar = new LinearLayout(this);
        tripBar.setOrientation(LinearLayout.VERTICAL);
        tripBar.setPadding(dp(18), dp(8), dp(18), dp(10));
        tripBar.setBackground(rounded(Color.parseColor(day ? "#F7FFFFFF" : "#F21B2230"), 0x33808080, 22));
        tripSummary = label("", 22, text, true);
        tripPlace = label("", 14, muted, false);
        tripBar.addView(tripSummary, new LinearLayout.LayoutParams(-2, -2));
        tripBar.addView(tripPlace, new LinearLayout.LayoutParams(-2, -2));
        tripPlace.setMaxWidth(dp(360));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        bottom.setMargins(dp(12), 0, dp(12), dp(30));
        map.addView(tripBar, bottom);
    }

    private boolean barsOver;

    /** Over the phone's map: large, solid, and big enough to hide the phone's own small words. */
    private void sizeBars() {
        boolean o = barsOver;
        turnArrow.setTextSize(o ? 58 : 44);
        turnDistance.setTextSize(o ? 36 : 26);
        turnRoad.setTextSize(o ? 25 : 18);
        turnRoad.setMaxLines(o ? 1 : 2);
        turnRoad.setEllipsize(o ? android.text.TextUtils.TruncateAt.END : null);
        turnBar.setMinimumHeight(o ? dp(108) : 0);
        turnBar.setBackground(rounded(Color.parseColor(o ? "#FF14614F" : "#F21B4D3E"), 0x33FFFFFF, 24));
        FrameLayout.LayoutParams top = (FrameLayout.LayoutParams) turnBar.getLayoutParams();
        top.setMargins(dp(o ? 6 : 12), dp(o ? 6 : 12), dp(o ? 6 : 12), 0);
        turnBar.setLayoutParams(top);
        tripSummary.setTextSize(o ? 28 : 22);
        tripBar.setMinimumWidth(o ? dp(340) : 0);
        tripBar.setGravity(o ? Gravity.CENTER : Gravity.START);
        tripBar.setPadding(dp(18), dp(o ? 6 : 8), dp(18), dp(o ? 7 : 10));
        tripBar.setBackground(rounded(Color.parseColor(isDay() ? "#FFFFFFFF" : "#FF11151F"), 0x33808080, 22));
        FrameLayout.LayoutParams bottom = (FrameLayout.LayoutParams) tripBar.getLayoutParams();
        bottom.gravity = Gravity.BOTTOM | (o ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        bottom.setMargins(dp(12), 0, dp(12), dp(o ? 4 : 30));
        tripBar.setLayoutParams(bottom);
    }

    /** The phone's map has worked here before and is most likely on its way again. */
    private boolean coming() {
        return liveMap != null && prefs.getBoolean("live_seen", false) && SystemClock.elapsedRealtime() - phoneSince < 25_000;
    }

    private void showRoute() {
        if (navTitle == null || routeCard == null) return;
        HeadunitRoute route = MediaAccess.route;
        boolean video = liveMap != null && liveMap.showing();
        boolean live = video || streets != null && streets.ready();
        if (video && !prefs.getBoolean("live_seen", false)) prefs.edit().putBoolean("live_seen", true).apply();
        if (streets != null) streets.noInternetWords(!phoneOn() ? "The map needs internet"
                : coming() ? "Loading your phone's map..." : "No internet. Tap to use your phone's map");
        mapNote.setVisibility(liveMap.waiting() && SystemClock.elapsedRealtime() - phoneSince > 2500 ? View.VISIBLE : View.GONE);
        routeCard.setVisibility(route == null || live ? View.GONE : View.VISIBLE);
        navShortcut.setVisibility(video || route != null || phoneOn() && coming() ? View.GONE : View.VISIBLE);
        // The phone's map brings its own directions and arrival time.
        // Its words are small on this screen, so ours lie over them, larger, whenever the turn is known.
        boolean over = video && route != null && !route.distance.isEmpty() && !route.road.isEmpty();
        boolean bars = live && route != null && (!video || over);
        if (over != barsOver) { barsOver = over; sizeBars(); }
        turnBar.setVisibility(bars ? View.VISIBLE : View.GONE);
        tripBar.setVisibility(bars && !route.summary.isEmpty() ? View.VISIBLE : View.GONE);
        if (streets != null) streets.route(route == null ? null : RouteLine.points);
        if (bars) {
            turnArrow.setText(route.arrow);
            turnDistance.setText(route.distance);
            turnDistance.setVisibility(route.distance.isEmpty() ? View.GONE : View.VISIBLE);
            turnRoad.setText(over ? route.road.replaceFirst("^.*? onto ", "") : route.road);
            tripSummary.setText(route.summary);
            tripPlace.setText(route.destination);
            tripPlace.setVisibility(over || route.destination.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (video || bars) return;
        if (route != null) {
            routeArrow.setText(route.arrow);
            routeDistance.setText(route.distance);
            routeRoad.setText(route.road);
            routeTrip.setText(route.trip);
            return;
        }
        boolean routing = MediaAccess.navTitle != null;
        boolean setUp = !routing && needsSetup();
        navTitle.setText(routing ? MediaAccess.navTitle : setUp ? "Show my route  ›" : "Navigate  ›");
        navText.setText(routing ? MediaAccess.navText : setUp ? "Tap for the one-time setup" : iphoneOn && !phoneOn() ? "Open CarPlay" : "Open your maps app");
    }

    private static final int REQ_LOCATION = 73;
    private TextView outsidePill;
    private Outside outside;

    /** Weather and town, or what is needed to show them. */
    private void showOutside() {
        if (outsidePill == null || outside == null) return;
        Outside.Weather w = outside.weather();
        String town = outside.town();
        String line;
        if (!outside.allowed()) line = "Turn on weather";
        else if (!outside.switchedOn() && town.isEmpty()) line = "Location is off";
        else if (town.isEmpty() && w == null) line = "Finding location...";
        else line = (w == null ? "📍 " : w.icon() + " " + w.temp + "°  ") + town;
        outsidePill.setText(line);
        if (streets != null) streets.waitingFor(!outside.allowed() ? "Tap \"Turn on weather\" to show the map"
                : !outside.switchedOn() ? "Turn on location to show the map" : "Finding your location...");
        outsidePill.setContentDescription("Weather and location. " + line);
    }

    private void openOutside() {
        if (!outside.allowed()) {
            requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION"}, REQ_LOCATION);
            return;
        }
        if (!outside.switchedOn()) {
            try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); return; }
            catch (ActivityNotFoundException | SecurityException e) { /* explained below instead */ }
        }
        Outside.Weather w = outside.weather();
        String town = outside.town().isEmpty() ? "Location not found yet" : outside.town();
        String body = w == null ? "Weather shows up when this radio is on the internet.\n\nYour town works without it."
                : w.words() + ", " + w.temp + "°, feels like " + w.feels + "°\nHigh " + w.high + "°, low " + w.low
                + "°\nChance of rain or snow " + w.rain + "%\nWind " + w.wind + " mph\n\nUpdated "
                + android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(w.at));
        message(town, body + "\n\nWeather: Open-Meteo. Towns: GeoNames. Map: OpenStreetMap, OSRM. Missing covers: Apple Music and Deezer.");
    }

    private void openCarHealth() {
        ComponentName zus = findPackage("nonda");
        if (zus == null || !launch(zus)) showVehicle();
    }

    /** First installed app whose package name contains the word, or null. */
    private ComponentName findPackage(String word) {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : getPackageManager().queryIntentActivities(query, 0))
            if (r.activityInfo != null && r.activityInfo.packageName.contains(word))
                return new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
        return null;
    }

    private static boolean video(String app) { return app.contains("headunit") || app.contains("zlink"); }

    private boolean launchPackage(String name) {
        Intent i = getPackageManager().getLaunchIntentForPackage(name);
        if (i == null) return false;
        videoNext = video(name);
        try { startActivity(i); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    /** A card that slides down over the home screen when the car app reports something. */
    private void showAlert() {
        if (showingSettings || showingApps) return;
        View old = findViewById(android.R.id.content).findViewWithTag("alert");
        if (old != null) ((ViewGroup) old.getParent()).removeView(old);
        if (MediaAccess.alertTitle == null) return;
        LinearLayout banner = row();
        banner.setTag("alert");
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(16), dp(12), dp(12), dp(12));
        int solid = Color.parseColor(isDay() ? "#FFFFFF" : "#242A38");
        banner.setBackground(rounded(solid, Color.parseColor("#EA3350"), 30));
        banner.setElevation(dp(12));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(badge("health"));
        banner.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(14), 0, dp(10), 0);
        words.addView(label(MediaAccess.alertTitle, 20, text, true));
        words.addView(label(MediaAccess.alertText, 15, muted, false));
        banner.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        TextView view = button("View", true);
        view.setOnClickListener(v -> { 
            String details = MediaAccess.alertDetails;
            dismissAlert(banner);
            if (details != null) message("Engine codes", details); else openCarHealth();
        });
        banner.addView(view, new LinearLayout.LayoutParams(dp(100), dp(52)));
        TextView close = button("Close", false);
        close.setOnClickListener(v -> dismissAlert(banner));
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(100), dp(52));
        closeLp.leftMargin = dp(8);
        banner.addView(close, closeLp);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lp.setMargins(dp(40), dp(10), dp(40), 0);
        addContentView(banner, lp);
        banner.setTranslationY(-dp(120));
        banner.animate().translationY(0).setDuration(220).start();
    }

    private void dismissAlert(View banner) {
        MediaAccess.closeAlert();
        if (banner.getParent() != null) ((ViewGroup) banner.getParent()).removeView(banner);
    }

    private static final String[] OLD_VERSIONS = {"com.malibudrive.launcher", "com.malibudrive.home", "com.malibudrive.radio", "com.malibudrive.drive", "com.malibudrive.auto", "com.malibudrive.main", "com.malibudrive.one", "com.malibudrive.home2", "com.malibudrive.home3", "com.malibudrive.home4", "com.malibudrive.home5", "com.malibudrive.home6", "com.malibudrive.home7", "com.malibudrive.home8", "com.malibudrive.home9", "com.malibudrive.home10", "com.malibudrive.home11", "com.malibudrive.home12", "com.malibudrive.home13", "com.malibudrive.home14", "com.malibudrive.home15", "com.malibudrive.home16"};
    private boolean oldOffered;

    private String oldVersion() {
        for (String old : OLD_VERSIONS)
            if (!old.equals(getPackageName()) && getPackageManager().getLaunchIntentForPackage(old) != null) return old;
        return null;
    }

    private boolean oldInstalled() { return oldVersion() != null; }

    /** Asked once each time the launcher starts, until the old version is gone. */
    private void offerOldRemoval() {
        if (oldOffered || !oldInstalled()) return;
        oldOffered = true;
        dialog().setTitle("Remove the old Malibu Drive?")
                .setMessage("The old version is still on this radio. You only need this new one.")
                .setPositiveButton("Remove old version", (d, w) -> removeOld())
                .setNegativeButton("Not now", null).show();
    }

    private void removeOld() {
        String old = oldVersion();
        if (old == null) return;
        oldOffered = false;   // on return, offer the next one if there are several
        openPackageScreen(Intent.ACTION_DELETE, old);
    }

    private void openPackageScreen(String action, String name) {
        try { startActivity(new Intent(action, android.net.Uri.fromParts("package", name, null))); }
        catch (ActivityNotFoundException | SecurityException e) { toast("This screen does not allow that."); }
    }

    private ComponentName mediaAccess() { return new ComponentName(this, MediaAccess.class); }

    /** Only while the launcher is visible; without notification access the card stays generic. */
    private void watchMusic() {
        stopWatchingMusic();
        try {
            sessions = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            if (sessions == null) return;
            sessions.addOnActiveSessionsChangedListener(sessionsListener, mediaAccess(), handler);
            pickPlayer(sessions.getActiveSessions(mediaAccess()));
        } catch (SecurityException e) { sessions = null; followPlayer(null); }
    }

    private void stopWatchingMusic() {
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(sessionsListener);
        sessions = null;
        if (player != null) player.unregisterCallback(playerCallback);
        player = null;
        headunitThere = false;
    }

    private void pickPlayer(List<MediaController> found) {
        MediaController best = null;
        if (found != null) for (MediaController c : found) {
            PlaybackState state = c.getPlaybackState();
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            if (best == null) best = c;
        }
        // Some radios' own player claims to play all day. A song from the phone comes first.
        headunitThere = false;
        if (found != null) for (MediaController c : found) if (HeadunitRoute.PACKAGE.equals(c.getPackageName())) {
            headunitThere = true;
            if (MediaAccess.songName != null && MediaAccess.songPlaying) best = c;
        }
        // With an iPhone connected the buttons belong to ZLink, unless something else really plays.
        PlaybackState playing = best == null ? null : best.getPlaybackState();
        if (iphoneOn && !phoneOn() && (playing == null || playing.getState() != PlaybackState.STATE_PLAYING))
            for (MediaController c : found == null ? new ArrayList<MediaController>() : found) if (c.getPackageName().contains("zlink")) best = c;
        followPlayer(best);
    }

    private void followPlayer(MediaController next) {
        if (player != null) player.unregisterCallback(playerCallback);
        player = next;
        if (player != null) player.registerCallback(playerCallback, handler);
        showSong();
    }

    private static final String[] HINTS = {"Press play to start your music", "Waiting for the song from your phone",
            "Song names stopped. Tap to turn them back on"};
    private int songLess;
    private long readerLost;

    /** Why there is no song while Android Auto is on. */
    private int songHint() {
        if (MediaAccess.running()) readerLost = 0; else if (readerLost == 0) readerLost = SystemClock.elapsedRealtime();
        if (readerLost != 0 && SystemClock.elapsedRealtime() - readerLost > 30_000) return 2;
        return sound() ? 1 : 0;
    }

    private void showSong() {
        if (songTitle == null) return;
        MediaMetadata data = player == null ? null : player.getMetadata();
        String title = data == null ? null : data.getString(MediaMetadata.METADATA_KEY_TITLE);
        String artist = data == null ? null : data.getString(MediaMetadata.METADATA_KEY_ARTIST);
        boolean known = title != null && !title.trim().isEmpty();
        // Open Headunit's stand-in text. Its card can lose the song on connecting; its notification keeps it.
        boolean fromNotice = false;
        if (known && headunitRunning() && "Connected".equals(artist) && ("Android Auto".equals(title) || "Video".equals(title))) {
            fromNotice = MediaAccess.songName != null;
            boolean off = headunitConnected != null && !headunitConnected;
            title = off ? "Phone not connected" : "Android Auto";
            artist = headunitConnected == null ? "Checking..." : !off ? HINTS[songLess = songHint()]
                    : headunitReason.isEmpty() ? "Tap Android Auto to connect" : headunitReason;
        }
        boolean standIn = known && headunitRunning() && "Connected".equals(data.getString(MediaMetadata.METADATA_KEY_ARTIST))
                && ("Android Auto".equals(data.getString(MediaMetadata.METADATA_KEY_TITLE)) || "Video".equals(data.getString(MediaMetadata.METADATA_KEY_TITLE)));
        boolean real = known && (fromNotice || !standIn);
        String by = artist;
        if (fromNotice) {
            title = MediaAccess.songName;
            by = artist = MediaAccess.songBy;
        }
        // Android Auto sometimes sends no song at all. The helper on the phone still knows it.
        boolean fromHelper = standIn && !fromNotice && PhoneSong.song() != null && !Boolean.FALSE.equals(headunitConnected);
        if (fromHelper) { real = true; title = PhoneSong.song(); by = artist = PhoneSong.by(); }
        PlaybackState now = player == null ? null : player.getPlaybackState();
        iphoneCard = iphoneOn && !phoneOn() && !(real && (player.getPackageName().contains("zlink")
                || now != null && now.getState() == PlaybackState.STATE_PLAYING));
        if (iphoneCard) {
            known = true;
            real = standIn = false;
            title = "iPhone";
            artist = "CarPlay is connected. Tap to open";
        }
        if (real) {
            if (!title.equals(prefs.getString("last_song", "")))
                prefs.edit().putString("last_song", title).putString("last_artist", artist == null ? "" : artist).apply();
        } else if (standIn && songLess != 2 && prefs.contains("last_song") && !Boolean.FALSE.equals(headunitConnected)) {
            real = true;
            // The phone sends a song only once it plays. Until then the last one, marked as such.
            title = prefs.getString("last_song", "");
            by = prefs.getString("last_artist", "");
            artist = by.isEmpty() ? "Last played" : "Last played · " + by;
        }
        android.graphics.Bitmap cover = !known || iphoneCard ? null : data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (known && !iphoneCard && cover == null) cover = data.getBitmap(MediaMetadata.METADATA_KEY_ART);
        // The notification may hold the cover when the media card does not.
        if (fromNotice || cover == null && title != null && title.equals(MediaAccess.songName)) cover = MediaAccess.songCover;
        if (standIn && !fromNotice) cover = null;
        if (cover != null && !fromNotice && Covers.blank(cover))
            cover = title != null && title.equals(MediaAccess.songName) ? MediaAccess.songCover : null;
        songFromNotice = fromNotice;
        if (cover != null && real) Covers.keep(this, title, by, cover);
        // The helper on the phone fills the gap without any internet.
        if (cover == null && real) cover = PhoneSong.picture(title);
        // Neither sent one: look it up by name.
        if (cover == null && real) cover = Covers.get(this, title, by, () -> { if (resumed) showSong(); });
        coverless = real && (cover == null || Covers.face(cover, by));
        soundOn = fromNotice && sound();
        if (cover != null) {
            songArt.setPadding(0, 0, 0, 0);
            songArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            songArt.setImageBitmap(cover);
        } else {
            songArt.setPadding(0, 0, 0, dp(140));
            songArt.setScaleType(ImageView.ScaleType.CENTER);
            songArt.setImageDrawable(new LineIcon(iphoneCard ? "iphone" : "music", 0xD9FFFFFF, dp(84)));
        }
        songKnown = known;
        coverNote.setVisibility(coverless && cover == null && (fromNotice || standIn || headunitRunning()) ? View.VISIBLE : View.GONE);
        coverNote.setText("none".equals(MediaAccess.sent) || !fromNotice ? "Your phone sent no picture" : "Your phone's picture: " + MediaAccess.sent);
        songTick.run();
        songTitle.setText(known ? title : "Your music");
        songArtist.setText(!known ? (songAccess() ? "Tap to open" : "Tap to turn on song names") : artist == null ? "" : artist);
        showRoute();
        if (playButton != null) {
            PlaybackState state = player == null ? null : player.getPlaybackState();
            boolean playing = fromHelper ? sound() : fromNotice ? MediaAccess.songPlaying || noPosition() && soundOn : state != null && state.getState() == PlaybackState.STATE_PLAYING;
            playButton.setText(state == null ? "▶ / Ⅱ" : playing ? "Ⅱ" : "▶");
            playButton.setTextSize(state == null ? 15 : 22);
        }
        if (bigPlayer != null) {
            bigTitle.setText(songTitle.getText());
            bigArtist.setText(known ? songArtist.getText() : "Play a song on your phone");
            bigPlay.setText("Ⅱ".contentEquals(playButton.getText()) ? "Ⅱ" : "▶");
            bigArt.setScaleType(cover != null ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.CENTER);
            if (cover != null) bigArt.setImageBitmap(cover); else bigArt.setImageDrawable(new LineIcon("music", 0xD9FFFFFF, dp(150)));
        }
    }

    private boolean songAccess() {
        String allowed = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return allowed != null && allowed.contains(getPackageName() + "/");
    }

    private boolean openSongAccess() {
        try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return true; }
        catch (ActivityNotFoundException | SecurityException e) { toast("This screen has no notification access setting."); return false; }
    }

    private void addControl(LinearLayout row, String text, String description, boolean main, int key) {
        TextView t = button(text, main);
        t.setTextSize(20);
        t.setContentDescription(description);
        t.setTextColor(Color.WHITE);
        t.setBackground(rounded(main ? 0x59FFFFFF : 0x33FFFFFF, 0x26FFFFFF, 30));
        t.setOnClickListener(v -> mediaKey(key));
        if (main) playButton = t;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(60), dp(60));
        if (row.getChildCount() > 0) lp.leftMargin = dp(20);
        row.addView(t, lp);
    }

    private SongBar songBar, bigBar;
    private View bigPlayer, homePage;
    private ImageView bigArt;
    private TextView bigTitle, bigArtist, bigPlay;

    /** The song over the whole screen, like on Android Auto. Back, Home or the arrow closes it. */
    private void openPlayer() {
        if (bigPlayer != null) return;
        LinearLayout page = row();
        page.setGravity(Gravity.CENTER_VERTICAL);
        page.setPadding(dp(36), dp(24), dp(36), dp(24));
        page.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {Color.parseColor("#24304F"), Color.parseColor("#0A0D16")}));
        page.setClickable(true);   // nothing underneath reacts
        bigPlayer = page;
        bigArt = new ImageView(this);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {Color.parseColor("#5B82FF"), Color.parseColor("#B070FF")});
        back.setCornerRadius(dp(32));
        bigArt.setBackground(back);
        bigArt.setClipToOutline(true);
        bigArt.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(bigArt, new LinearLayout.LayoutParams(dp(430), dp(430)));

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(0, -1, 1);
        sideLp.leftMargin = dp(36);
        page.addView(side, sideLp);
        TextView close = button("‹  Home", false);
        close.setTextSize(18);
        close.setTextColor(Color.WHITE);
        close.setBackground(rounded(0x33FFFFFF, 0x26FFFFFF, 28));
        close.setOnClickListener(v -> closePlayer());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(130), dp(54));
        closeLp.gravity = Gravity.END;
        side.addView(close, closeLp);
        side.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        bigTitle = label("", 34, Color.WHITE, true);
        bigTitle.setSingleLine(false);
        bigTitle.setMaxLines(3);
        side.addView(bigTitle, new LinearLayout.LayoutParams(-1, -2));
        bigArtist = label("", 22, 0xFFDDE3EE, false);
        LinearLayout.LayoutParams artistLp = new LinearLayout.LayoutParams(-1, -2);
        artistLp.topMargin = dp(6);
        side.addView(bigArtist, artistLp);
        bigBar = new SongBar(this);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(46));
        barLp.topMargin = dp(22);
        side.addView(bigBar, barLp);
        LinearLayout keys = row();
        keys.setGravity(Gravity.CENTER);
        bigKey(keys, "⏮", "Previous track", KeyEvent.KEYCODE_MEDIA_PREVIOUS, 84);
        bigPlay = bigKey(keys, "▶", "Play or pause", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 104);
        bigKey(keys, "⏭", "Next track", KeyEvent.KEYCODE_MEDIA_NEXT, 84);
        LinearLayout.LayoutParams keysLp = new LinearLayout.LayoutParams(-1, -2);
        keysLp.topMargin = dp(18);
        side.addView(keys, keysLp);
        side.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        homePage = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        addContentView(page, new FrameLayout.LayoutParams(-1, -1));
        homePage.setVisibility(View.INVISIBLE);
        showSong();
    }

    private TextView bigKey(LinearLayout row, String sign, String description, int key, int size) {
        TextView t = button(sign, false);
        t.setTextSize(size > 90 ? 40 : 30);
        t.setTextColor(Color.WHITE);
        t.setContentDescription(description);
        t.setBackground(rounded(size > 90 ? 0x66FFFFFF : 0x33FFFFFF, 0x26FFFFFF, size / 2));
        t.setOnClickListener(v -> mediaKey(key));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(size), dp(size));
        if (row.getChildCount() > 0) lp.leftMargin = dp(26);
        row.addView(t, lp);
        return t;
    }

    private void closePlayer() {
        View page = bigPlayer;
        bigPlayer = null;
        bigBar = null;
        if (homePage != null) homePage.setVisibility(View.VISIBLE);
        homePage = null;
        if (page != null && page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
    }
    private boolean songFromNotice;

    /** Once a second while a song with a known length plays on the visible home screen. */
    private final Runnable songTick = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (resumed && showProgress()) handler.postDelayed(this, 1000);
        }
    };

    private boolean soundOn, coverless;

    private boolean sound() {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        return audio != null && audio.isMusicActive();
    }

    /** The phone gave a length but no position, so its play state is not to be trusted either. */
    private boolean noPosition() {
        long[] t = SongBar.times(MediaAccess.songTimes);
        return t == null || t[0] == 0;
    }

    /** Draws the position; true while it is moving. */
    private boolean showProgress() {
        if (songBar == null) return false;
        PlaybackState state = player == null ? null : player.getPlaybackState();
        MediaMetadata data = player == null ? null : player.getMetadata();
        long length = 0, at = 0;
        boolean playing = false;
        if (songFromNotice) {
            long[] t = SongBar.times(MediaAccess.songTimes);
            if (t != null) { at = t[0]; length = t[1]; playing = MediaAccess.songPlaying; }
            // Sound but no position: a bar stuck at 0:00 would be wrong, so show none until one comes.
            if (at == 0 && soundOn) { songBar.setVisibility(View.GONE); if (bigBar != null) bigBar.setVisibility(View.GONE); return true; }
        } else if (songKnown && state != null && data != null) {
            length = data.getLong(MediaMetadata.METADATA_KEY_DURATION);
            playing = state.getState() == PlaybackState.STATE_PLAYING;
            at = state.getPosition();
            if (playing && state.getLastPositionUpdateTime() > 0)
                at += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        songBar.setVisibility(length > 0 ? View.VISIBLE : View.GONE);
        if (length <= 0) { if (bigBar != null) bigBar.setVisibility(View.GONE); return false; }
        at = Math.min(at, length);
        songBar.show(at, length);
        if (bigBar != null) { bigBar.setVisibility(View.VISIBLE); bigBar.show(at, length); }
        return playing;
    }

    private TextView pill(String value, String icon) {
        TextView t = button(value, false);
        t.setBackground(surface(28));
        t.setCompoundDrawables(new LineIcon(icon, accent, dp(20)), null, null, null);
        t.setCompoundDrawablePadding(dp(6));
        t.setPadding(dp(14), 0, dp(14), 0);
        return t;
    }

    /** A white icon on a coloured rounded square, one colour per destination. */
    private Drawable badge(String icon) {
        String color;
        switch (icon) {
            case "phone": color = "#16A85A"; break;
            case "connect": color = "#2D6BFF"; break;
            case "iphone": color = "#5B78B8"; break;
            case "radio": color = "#F0701A"; break;
            case "camera": color = "#8052F0"; break;
            case "health": color = "#EA3350"; break;
            default: color = "#5C6E90";
        }
        GradientDrawable back = rounded(Color.parseColor(color), Color.parseColor(color), 20);
        LayerDrawable layers = new LayerDrawable(new Drawable[] {back, new LineIcon(icon, Color.WHITE, dp(32))});
        layers.setLayerInset(1, dp(11), dp(11), dp(11), dp(11));
        layers.setBounds(0, 0, dp(54), dp(54));
        return layers;
    }

    /** Soft colour glows behind the glass; drawn once, nothing animates. */
    private LayerDrawable wallpaper(boolean day) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR, day
                ? new int[] {Color.parseColor("#FFFFFF"), Color.parseColor("#FBF9FF")}
                : new int[] {Color.parseColor("#0B0E14"), Color.parseColor("#141022")});
        return new LayerDrawable(new Drawable[] {base,
                glow(day ? "#D3E1FF" : "#553A6FE0", 0.08f, 0.85f),
                glow(day ? "#EADCFF" : "#558A55D0", 0.88f, 0.18f),
                glow(day ? "#D6F5EC" : "#40208C7A", 0.60f, 1.0f)});
    }

    private GradientDrawable glow(String color, float x, float y) {
        GradientDrawable g = new GradientDrawable();
        int solid = Color.parseColor(color);
        g.setColors(new int[] {solid, solid & 0x00FFFFFF});
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientCenter(x, y);
        g.setGradientRadius(dp(430));
        return g;
    }

    private GradientDrawable surface(int radius) { return rounded(card, border, radius); }

    private void addShortcut(LinearLayout container, String title, String key, String pickerTitle, String icon) {
        addAction(container, title, icon, v -> openShortcut(key, pickerTitle));
    }

    private void addAction(LinearLayout container, String title, String icon, View.OnClickListener click) {
        TextView t = button(title, false);
        t.setTextSize(14);
        t.setBackgroundColor(Color.TRANSPARENT);
        t.setCompoundDrawables(null, badge(icon), null, null);
        t.setCompoundDrawablePadding(dp(8));
        t.setPadding(0, dp(14), 0, dp(8));
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        if (container.getChildCount() > 0) lp.leftMargin = dp(2);
        container.addView(t, lp);
    }

    private void mediaKey(int key) {
        // Control the player shown on the card; otherwise let Android choose one.
        if (player != null && !(iphoneCard && headunitRunning())) {
            player.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            player.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
            return;
        }
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null) { toast("Music controls are unavailable on this screen."); return; }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    /** One tap, visible result. Automatic takes over again at the next sunrise or sunset. */
    private void flipDayNight() {
        int[] sun = sunToday();
        int now = minuteNow();
        int next = Math.min(Math.floorMod(sun[0] - now - 1, 1440), Math.floorMod(sun[1] - now - 1, 1440)) + 1;
        prefs.edit().putBoolean("override_day", !isDay()).putString("theme_mode", "auto")
                .putLong("override_until", System.currentTimeMillis() + next * 60000L).apply();
        showHome();
    }

    private void showSettings() {
        showingSettings = true;
        boolean day = isDay();
        lastDay = day;
        chooseColors(day);
        applyWindowBrightness();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(wallpaper(day));
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(16), dp(22), dp(24));
        scroll.addView(page);
        if (liveMap != null) liveMap.leaving();
        setContentView(scroll);

        LinearLayout head = row();
        head.setBaselineAligned(false);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = label("Settings", 30, text, true);
        head.addView(heading, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView back = button("‹  Home", false);
        back.setOnClickListener(v -> showHome());
        head.addView(back, new LinearLayout.LayoutParams(dp(112), dp(44)));
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
        headLp.bottomMargin = dp(8);
        page.addView(head, headLp);
        LinearLayout tabs = row();
        String[] names = {"Screen", "Apps", "Phone & maps", "Car"};
        for (int n = 0; n < names.length; n++) {
            final int tab = n;
            TextView t = button(names[n], n == settingsTab);
            t.setOnClickListener(v -> { settingsTab = tab; showSettings(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
            if (n > 0) lp.leftMargin = dp(8);
            tabs.addView(t, lp);
        }
        page.addView(tabs);

        if (settingsTab == 0) {
            section(page, "SYSTEM");
            setting(page, "Android settings", "Wi-Fi, hotspot, apps and everything else on the radio", v -> openAndroidSettings());
            setting(page, "Uninstall Malibu Drive", "This is version 2.5",
                    v -> openPackageScreen(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, getPackageName()));
            if (oldInstalled()) setting(page, "Remove old version", "Deletes the earlier Malibu Drive", v -> removeOld());
            section(page, "DISPLAY");
            setting(page, "Start-up animation", prefs.getBoolean("intro", true) ? "Plays when the car starts" : "Off", v ->
                    dialog().setTitle("Start-up animation").setItems(new String[] {"Play it now", prefs.getBoolean("intro", true) ? "Turn it off" : "Turn it on"}, (d, which) -> {
                        if (which == 0) Intro.play(this);
                        else { prefs.edit().putBoolean("intro", !prefs.getBoolean("intro", true)).apply(); showSettings(); }
                    }).show());
            setting(page, "Day and night mode", modeDescription(), v -> chooseThemeFromSettings());
            setting(page, "Accent color", accentName(), v -> chooseAccent());
            boolean control = prefs.getBoolean("brightness_control", true);
            setting(page, "Launcher brightness", control ? "Controlled here · tap to use system setting" : "System setting · tap to control here",
                    v -> { prefs.edit().putBoolean("brightness_control", !control).apply(); showSettings(); });
            if (control) {
                setting(page, "Day brightness", prefs.getInt("brightness_day", 100) + "%", v -> brightnessDialog("brightness_day", 100));
                setting(page, "Night brightness", prefs.getInt("brightness_night", NIGHT_BRIGHTNESS) + "%", v -> brightnessDialog("brightness_night", NIGHT_BRIGHTNESS));
            }
            page.addView(note("Brightness changes only while Malibu Drive is visible. The screen cannot exceed its physical maximum. Android Auto has its own theme."));
        } else if (settingsTab == 1) {
            section(page, "SHORTCUTS");
            shortcutSetting(page, "Navigation", "navigation");
            shortcutSetting(page, "Radio", "radio");
            shortcutSetting(page, "Phone", "phone");
            shortcutSetting(page, "Android Auto button", "android_auto");
            shortcutSetting(page, "iPhone button", "carplay");
            shortcutSetting(page, "Camera app", "camera");
            shortcutSetting(page, "Existing car diagnostic app", "diagnostics");
        } else if (settingsTab == 2) {
            section(page, "PHONE");
            setting(page, "Bluetooth", "Pair or remove phones", v -> openBluetoothSettings());
            setting(page, "Route and map from your phone", "Setup, and a check of what the phone sends", v -> directionsHelp());
            setting(page, "Song pictures from your phone", "Phone helper: " + PhoneSong.status(), v -> songHelp());
            setting(page, "Offline GPS", "Directions with no internet at all", v -> offlineHelp());
            setting(page, "Apple CarPlay", "Opens the radio's ZLink app", v -> openShortcut("carplay", "Choose your CarPlay app"));
            page.addView(note("Use the Android Auto or iPhone button on the home screen. Contacts are synced and removed by the radio's own Bluetooth."));
            section(page, "MUSIC AND CAR ALERTS");
            setting(page, "Show songs, directions and car alerts", "Turn on Malibu Drive in the list that opens", v -> openSongAccess());
            section(page, "OFFLINE MAPS");
            page.addView(note("In Google Maps, tap your picture, then Offline maps, and download your area while online."));
        } else {
            section(page, "CAR");
            boolean carCheck = prefs.getBoolean("car_check", true);
            setting(page, "Check car when launcher opens", carCheck ? "On · uses the last adapter you read from" : "Off",
                    v -> { prefs.edit().putBoolean("car_check", !carCheck).apply(); showSettings(); });
            setting(page, "Android home-app settings", "Choose your original home app there", v -> openHomeSettings());
            page.addView(note("The backup camera is controlled by your stereo, not by this launcher. Test it while parked before making this your default home screen."));
        }
    }

    private void openAndroidSettings() {
        try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        catch (ActivityNotFoundException | SecurityException e) { toast("This screen does not let apps open Android settings."); }
    }

    private void openBluetoothSettings() {
        try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        catch (ActivityNotFoundException | SecurityException e) { toast("Open Bluetooth in the screen's Settings."); }
    }

    private void shortcutSetting(LinearLayout page, String title, String key) {
        setting(page, title, chosenName(key), v -> pickApp("Choose " + title, key, false));
    }

    private void chooseThemeFromSettings() {
        final List<String> labels = new ArrayList<>(java.util.Arrays.asList("Automatic (sunset)", "Always day", "Always night"));
        final List<String> values = new ArrayList<>(java.util.Arrays.asList("auto", "day", "night"));
        if (lightSensor != null) { labels.add("Automatic with light sensor"); values.add("sensor"); }
        dialog().setTitle("Day and night")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    prefs.edit().putString("theme_mode", values.get(which)).remove("override_until").apply();
                    hasSensorValue = false;
                    registerLightSensor();
                    showSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private String modeDescription() {
        switch (prefs.getString("theme_mode", "auto")) {
            case "day": return "Always day";
            case "night": return "Always night";
            case "sensor": return lightSensor == null ? "Automatic (sunset)" : "Automatic with light sensor";
            default: return "Automatic: dark at sunset, light at sunrise";
        }
    }

    private String accentName() {
        String[] options = {"Blue", "Teal", "Green", "Gold"};
        int value = Math.max(0, Math.min(options.length - 1, prefs.getInt("accent", 0)));
        return options[value];
    }

    private void chooseAccent() {
        String[] colors = {"Blue", "Teal", "Green", "Gold"};
        dialog().setTitle("Choose an accent color")
                .setItems(colors, (d, which) -> { prefs.edit().putInt("accent", which).apply(); showSettings(); })
                .setNegativeButton("Cancel", null).show();
    }

    private void brightnessDialog(String key, int defaultValue) {
        int previous = prefs.getInt(key, defaultValue);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(12), dp(24), 0);
        TextView value = new TextView(this);
        value.setText(previous + "%");
        value.setTextColor(text);
        value.setTextSize(20);
        box.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(90);
        bar.setProgress(Math.max(0, previous - 10));
        box.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) { value.setText((progress + 10) + "%"); }
            public void onStartTrackingTouch(SeekBar seek) {}
            public void onStopTrackingTouch(SeekBar seek) {}
        });
        dialog().setTitle("Brightness in this launcher")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> { prefs.edit().putInt(key, bar.getProgress() + 10).apply(); showSettings(); })
                .setNegativeButton("Cancel", null).show();
    }

    private void openHomeSettings() {
        try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
        catch (ActivityNotFoundException | SecurityException e) {
            message("Original home screen", "Open Android Settings → Apps → Default apps → Home app, then choose the screen's original home app.");
        }
    }

    private void showApps() {
        pickApp("All apps", null, true);
    }

    /** Drawn once per start of the launcher. */
    private static final android.util.LruCache<ComponentName, Drawable> ICONS = new android.util.LruCache<>(150);

    private static final class AppEntry {
        final String label;
        final ComponentName component;
        final ResolveInfo info;
        android.graphics.drawable.Drawable icon;
        AppEntry(String label, ComponentName component, ResolveInfo info) {
            this.label = label; this.component = component; this.info = info;
        }
    }

    private List<AppEntry> apps() {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found = getPackageManager().queryIntentActivities(query, 0);
        List<AppEntry> entries = new ArrayList<>();
        for (ResolveInfo r : found) {
            if (r.activityInfo == null || getPackageName().equals(r.activityInfo.packageName)) continue;
            CharSequence name = r.loadLabel(getPackageManager());
            if (name == null) continue;
            entries.add(new AppEntry(name.toString(), new ComponentName(r.activityInfo.packageName, r.activityInfo.name), r));
        }
        Collections.sort(entries, Comparator.comparing(a -> a.label.toLowerCase(Locale.US)));
        return entries;
    }

    private void pickApp(String title, String key, boolean openImmediately) {
        appsTitle = title;
        appsKey = key;
        appsOpen = openImmediately;
        appsFromSettings = showingSettings;
        showAppGrid();
    }

    private void closeApps() {
        showingApps = false;
        if (appsFromSettings) showSettings(); else showHome();
    }

    private void showAppGrid() {
        final List<AppEntry> entries = apps();
        if (entries.isEmpty()) {
            message(appsTitle, "No selectable apps were found. Your stereo may hide its built-in apps from Android.");
            return;
        }
        showingApps = true;
        showingSettings = appsFromSettings;
        chooseColors(isDay());
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(14));
        root.setBackground(wallpaper(isDay()));
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(appsTitle, 32, text, true), new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView back = pill(appsFromSettings ? "Back" : "Home", "apps");
        back.setOnClickListener(v -> closeApps());
        header.addView(back, new LinearLayout.LayoutParams(dp(120), dp(44)));
        if (appsKey == null && !appsFromSettings) {
            TextView system = pill("Android settings", "gear");
            system.setOnClickListener(v -> openAndroidSettings());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(190), dp(44));
            lp.rightMargin = dp(10);
            header.addView(system, 1, lp);
        }
        root.addView(header);

        GridView grid = new GridView(this);
        grid.setNumColumns(6);
        grid.setVerticalSpacing(dp(10));
        grid.setPadding(dp(14), dp(20), dp(14), dp(20));
        grid.setBackground(surface(32));
        grid.setVerticalScrollBarEnabled(false);
        grid.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        grid.setClipToPadding(false);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int i) { return entries.get(i).label; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup parent) {
                TextView cell = old instanceof TextView ? (TextView) old : button("", false);
                AppEntry app = entries.get(i);
                if (app.icon == null) app.icon = ICONS.get(app.component);
                if (app.icon == null) {
                    Drawable own = app.info.loadIcon(getPackageManager());
                    if (own != null) app.icon = new android.graphics.drawable.BitmapDrawable(getResources(), AppIcon.of(own, dp(84)));
                    if (app.icon != null) { app.icon.setBounds(0, 0, dp(84), dp(84)); ICONS.put(app.component, app.icon); }
                }
                cell.setText(app.label);
                cell.setTextSize(16);
                cell.setClickable(false);
                cell.setBackgroundColor(Color.TRANSPARENT);
                cell.setMaxLines(1);
                cell.setCompoundDrawables(null, app.icon, null, null);
                cell.setCompoundDrawablePadding(dp(8));
                cell.setPadding(dp(4), dp(8), dp(4), dp(4));
                cell.setLayoutParams(new AbsListView.LayoutParams(-1, dp(138)));
                return cell;
            }
        });
        grid.setOnItemClickListener((parent, view, which, id) -> chooseApp(entries.get(which)));
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(-1, 0, 1);
        gridLp.topMargin = dp(10);
        root.addView(grid, gridLp);
        if (liveMap != null) liveMap.leaving();
        setContentView(root);
    }

    private void chooseApp(AppEntry app) {
        if (appsKey != null) {
            prefs.edit().putString("shortcut_" + appsKey, app.component.flattenToString())
                    .putString("shortcut_label_" + appsKey, app.label).apply();
        }
        boolean launchNow = appsOpen || !appsFromSettings;
        closeApps();
        if (launchNow) launch(app.component);
    }

    private String chosenName(String key) {
        return prefs.getString("shortcut_label_" + key, "Automatic");
    }

    private void openShortcut(String key, String title) {
        String saved = prefs.getString("shortcut_" + key, null);
        ComponentName component = saved == null ? null : ComponentName.unflattenFromString(saved);
        // These two are found by package, whatever name the radio shows for them.
        if (component == null && (key.equals("android_auto") || key.equals("carplay"))) {
            component = findPackage(key.equals("carplay") ? "zlink" : "headunit");
            if (component != null && launch(component)) return;
            component = null;
        }
        if (component == null) {
            List<AppEntry> entries = apps();
            List<String> names = new ArrayList<>();
            for (AppEntry e : entries) names.add(e.label);
            int match = AppMatcher.pick(key, names);
            if (match < 0) {
                if (key.equals("android_auto")) { getOpenHeadunit(); return; }
                pickApp(title, key, false); return;
            }
            AppEntry found = entries.get(match);
            // The Android button is matched again on each tap and only saved when chosen in Settings.
            SharedPreferences.Editor edit = prefs.edit().putString("shortcut_label_" + key, found.label);
            if (!key.equals("android_auto"))
                edit.putString("shortcut_" + key, found.component.flattenToString());
            edit.apply();
            launch(found.component);
            return;
        }
        if (!launch(component)) pickApp(title, key, false);
    }

    /** Opens the download page; Android asks the owner before anything installs. */
    private void getOpenHeadunit() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                    "https://github.com/andreknieriem/open-headunit/releases")));
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("Install Open Headunit from the Play Store to use the Android Auto button.");
        }
    }

    private boolean launch(ComponentName component) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(component);
            videoNext = video(component.getPackageName());
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("That app couldn't be opened. Please choose another.");
            return false;
        }
    }

    private void showVehicle() {
        dialog().setTitle("Car health")
                .setMessage("While parked, turn the ignition on and read stored engine and emissions codes with a paired Bluetooth OBD-II adapter, or open a diagnostic app you already have.\n\nUsing a ZUS adapter? Install the ZUS app and this button opens it.\n\nThis is not a full vehicle inspection. The launcher does not clear codes.")
                .setPositiveButton("Read engine codes", (d, w) -> readCodes())
                .setNeutralButton("Open diagnostic app", (d, w) -> openShortcut("diagnostics", "Choose your diagnostic app"))
                .setNegativeButton("Close", null).show();
    }

    private void readCodes() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, REQ_BLUETOOTH);
            return;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) { message("Bluetooth unavailable", "This screen does not expose Bluetooth to Android apps. You can still open an existing diagnostic app."); return; }
        try {
            if (!adapter.isEnabled()) {
                message("Bluetooth is off", "Turn on Bluetooth and pair an OBD-II adapter in your screen's Bluetooth settings, then try again.");
                return;
            }
            Set<BluetoothDevice> paired = adapter.getBondedDevices();
            if (paired == null || paired.isEmpty()) {
                dialog().setTitle("No paired adapter")
                        .setMessage("Pair a compatible Bluetooth OBD-II adapter in Android Bluetooth settings first. Your phone connection is separate.")
                        .setPositiveButton("Bluetooth settings", (d, w) -> {
                            try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
                            catch (ActivityNotFoundException | SecurityException e) { toast("Open Bluetooth in the screen's Settings."); }
                        }).setNegativeButton("Close", null).show();
                return;
            }
            List<BluetoothDevice> devices = new ArrayList<>(paired);
            String[] names = new String[devices.size()];
            for (int i = 0; i < devices.size(); i++) {
                String name = devices.get(i).getName();
                names[i] = (name == null || name.isEmpty()) ? "Unnamed Bluetooth device" : name;
            }
            dialog().setTitle("Select your paired OBD-II adapter")
                    .setItems(names, (d, which) -> confirmRead(devices.get(which), names[which]))
                    .setNegativeButton("Cancel", null).show();
        } catch (SecurityException e) {
            message("Bluetooth unavailable", "The screen did not allow the launcher to read paired devices.");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == REQ_LOCATION) {
            if (outside.allowed()) { if (resumed) { outside.stop(); outside.start(); } }
            else if (grants.length > 0 && !shouldShowRequestPermissionRationale("android.permission.ACCESS_FINE_LOCATION")) {
                // Android no longer asks after two refusals; only its own page can turn it on.
                toast("Tap Permissions, then Location, then Allow.");
                openPackageScreen(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, getPackageName());
            } else toast("Allow location to see your town and weather.");
            showOutside();
        }
        if (requestCode == REQ_BLUETOOTH) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) readCodes();
            else toast("Bluetooth permission is needed to connect to an OBD adapter.");
        }
    }

    private void confirmRead(BluetoothDevice device, String name) {
        dialog().setTitle("Read engine codes?")
                .setMessage("Connect to " + name + " and request stored emissions-related codes? No codes will be cleared.")
                .setPositiveButton("Read codes", (d, w) -> performRead(device))
                .setNegativeButton("Cancel", null).show();
    }

    private void performRead(BluetoothDevice device) {
        if (obdReader != null) obdReader.cancel();
        obdReader = new ObdReader();
        AlertDialog waiting = dialog().setTitle("Reading engine codes")
                .setMessage("Connecting to the adapter. This can take up to 30 seconds.")
                .setNegativeButton("Cancel", (d, w) -> { if (obdReader != null) obdReader.cancel(); })
                .create();
        obdDialog = waiting;
        waiting.setOnCancelListener(d -> { if (obdReader != null) obdReader.cancel(); });
        waiting.show();
        obdReader.start(device, (response, error) -> {
            if (!resumed || isFinishing()) return;
            if (waiting.isShowing()) waiting.dismiss();
            obdDialog = null;
            obdReader = null;
            if (error != null) { message("Couldn't read codes", error); return; }
            prefs.edit().putString("obd_address", device.getAddress()).apply();
            ObdCodes.Result result = ObdCodes.parseCanMode03(response);
            if (!result.understood) {
                String safe = response == null ? "" : response.replace('>', ' ').trim();
                if (safe.length() > 300) safe = safe.substring(0, 300) + "…";
                message("Response needs review", "The adapter replied, but this version couldn't reliably interpret it. This does not mean the car is clear of problems.\n\n" + safe);
                return;
            }
            if (result.codes.isEmpty()) {
                message("No stored engine codes returned", "This check covers standard stored emissions-related engine codes only. It cannot confirm that every vehicle system is healthy.");
                return;
            }
            StringBuilder text = new StringBuilder();
            for (String code : result.codes) text.append(code).append("\n").append(ObdCodes.guidance(code)).append("\n\n");
            text.append("A code points to a system to investigate; it does not prove which part failed.");
            message("Engine codes", text.toString());
        });
    }

    private long lastCarCheck;

    /** Quiet read with the last adapter the owner chose. Speaks up only when codes are found. */
    private void autoCheckCar() {
        String address = prefs.getString("obd_address", null);
        if (address == null || obdReader != null || !prefs.getBoolean("car_check", true)) return;
        long now = SystemClock.elapsedRealtime();
        if (lastCarCheck != 0 && now - lastCarCheck < 600000) return;
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT") != PackageManager.PERMISSION_GRANTED) return;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) return;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            lastCarCheck = now;
            obdReader = new ObdReader();
            obdReader.start(device, (response, error) -> {
                obdReader = null;
                if (!resumed || isFinishing() || error != null) return;
                ObdCodes.Result result = ObdCodes.parseCanMode03(response);
                if (result.codes.isEmpty()) {
                    if (result.understood || response == null || !response.contains(":")) return;
                    MediaAccess.show("Check your car", "The car sent codes I couldn't read. Open Car health.", null);
                    return;
                }
                StringBuilder body = new StringBuilder();
                for (String code : result.codes) body.append(code).append("\n").append(ObdCodes.guidance(code)).append("\n\n");
                MediaAccess.show("Check your car", TextUtils.join(", ", result.codes), body.toString().trim());
            });
        } catch (IllegalArgumentException | SecurityException e) {
            obdReader = null;
        }
    }

    private void section(LinearLayout page, String text) {
        TextView label = label(text, 13, accent, true);
        label.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(22); lp.bottomMargin = dp(7);
        page.addView(label, lp);
    }

    private void setting(LinearLayout page, String title, String value, View.OnClickListener click) {
        LinearLayout line = row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(22), dp(12), dp(22), dp(12));
        line.setBackground(rounded(card, border, 26));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(label(title, 17, text, true));
        words.addView(label(value, 13, muted, false));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(label("›", 24, accent, true));
        line.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(6);
        page.addView(line, lp);
    }

    private TextView note(String value) {
        TextView t = label(value, 13, muted, false);
        t.setSingleLine(false);
        t.setPadding(dp(4), dp(6), dp(4), dp(4));
        return t;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setSingleLine(true);
        return t;
    }

    private TextView button(String value, boolean filled) {
        TextView t = label(value, 15, filled ? (isDay() ? Color.WHITE : Color.parseColor("#0B1A30")) : text, true);
        // A one-line maximum keeps centered labels visible in our Android 11
        // simulation; SINGLE_LINE plus centered gravity rendered no text there.
        t.setSingleLine(false);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(filled ? accent : card, filled ? accent : border, 24));
        t.setClickable(true);
        return t;
    }

    private LinearLayout row() {
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        return line;
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), stroke);
        return d;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void message(String title, String body) {
        dialog().setTitle(title).setMessage(body).setPositiveButton("OK", null).show();
    }
}
