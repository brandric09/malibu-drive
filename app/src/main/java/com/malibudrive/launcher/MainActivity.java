package com.malibudrive.launcher;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextClock;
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
    private Boolean lastDay;
    private ObdReader obdReader;
    private AlertDialog obdDialog;
    private int bg, card, text, muted, border, accent, accentSoft;

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            maybeUpdateTheme();
            handler.postDelayed(this, 15000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        sensorManager = (SensorManager) getSystemService(SENSOR_SERVICE);
        lightSensor = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
        showHome();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        registerLightSensor();
        maybeUpdateTheme();
        applyWindowBrightness();
        handler.removeCallbacks(clockTick);
        handler.post(clockTick);
        autoCheckCar();
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(clockTick);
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
        if (showingSettings) showSettings(); else showHome();
    }

    @Override public void onBackPressed() {
        if (showingSettings) showHome(); else super.onBackPressed();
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

    private boolean isDay() {
        String mode = prefs.getString("theme_mode", "auto");
        if ("day".equals(mode)) return true;
        if ("night".equals(mode)) return false;
        if ("sensor".equals(mode) && lightSensor != null && hasSensorValue) return sensorDay;
        java.util.Calendar c = java.util.Calendar.getInstance();
        int now = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE);
        return ThemeSchedule.isDay(now, prefs.getInt("day_start", 420), prefs.getInt("night_start", 1140));
    }

    private void maybeUpdateTheme() {
        boolean day = isDay();
        if (lastDay == null || lastDay != day) {
            if (showingSettings) showSettings(); else showHome();
        }
    }

    private void chooseColors(boolean day) {
        bg = Color.parseColor(day ? "#FFFFFF" : "#0C171B");
        card = Color.parseColor(day ? "#FFFFFF" : "#19292E");
        text = Color.parseColor(day ? "#000000" : "#F4FAF7");
        muted = Color.parseColor(day ? "#10201C" : "#C0D1CA");
        border = Color.parseColor(day ? "#263C36" : "#3A5050");
        int style = prefs.getInt("accent", 0);
        String[] dark = {"#006F61", "#20578E", "#386438", "#714A17"};
        String[] light = {"#56DDC2", "#90C6FF", "#A7DE91", "#FFCE83"};
        int safe = Math.max(0, Math.min(style, dark.length - 1));
        accent = Color.parseColor(day ? dark[safe] : light[safe]);
        accentSoft = Color.parseColor(day ? "#E2F1ED" : "#29433E");
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility(day ? View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : 0);
    }

    private void applyWindowBrightness() {
        if (!resumed || prefs == null) return;
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (prefs.getBoolean("brightness_control", true)) {
            int percent = prefs.getInt(isDay() ? "brightness_day" : "brightness_night", isDay() ? 100 : 35);
            lp.screenBrightness = Math.max(0.10f, Math.min(1f, percent / 100f));
        } else {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }
        getWindow().setAttributes(lp);
    }

    private void showHome() {
        showingSettings = false;
        boolean day = isDay();
        lastDay = day;
        chooseColors(day);
        applyWindowBrightness();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(14));
        root.setBackgroundColor(bg);
        setContentView(root);

        LinearLayout header = row();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label("MALIBU DRIVE", 17, text, true);
        title.setLetterSpacing(0.08f);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1.0f));

        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm a");
        clock.setFormat24Hour("HH:mm");
        clock.setTextColor(text);
        clock.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        clock.setTextSize(20);
        clock.setGravity(Gravity.CENTER);
        header.addView(clock, new LinearLayout.LayoutParams(dp(112), dp(48)));

        TextView theme = button(day ? "☀  Day" : "☾  Night", false);
        theme.setContentDescription("Change day and night mode");
        theme.setOnClickListener(v -> chooseTheme());
        LinearLayout.LayoutParams themeLp = new LinearLayout.LayoutParams(dp(106), dp(42));
        themeLp.leftMargin = dp(10);
        header.addView(theme, themeLp);

        TextView settings = button("Settings", false);
        settings.setOnClickListener(v -> showSettings());
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(dp(106), dp(42));
        settingsLp.leftMargin = dp(8);
        header.addView(settings, settingsLp);
        root.addView(header);

        LinearLayout cards = row();
        LinearLayout.LayoutParams cardsLp = new LinearLayout.LayoutParams(-1, 0, 1);
        cardsLp.topMargin = dp(12);
        cardsLp.bottomMargin = dp(12);
        root.addView(cards, cardsLp);

        FrameLayout navigation = new FrameLayout(this);
        navigation.setBackground(rounded(card, border, 18));
        navigation.setClipToOutline(true);
        navigation.addView(new MapArt(this, day), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout navLabel = new LinearLayout(this);
        navLabel.setOrientation(LinearLayout.VERTICAL);
        navLabel.setPadding(dp(16), dp(10), dp(16), dp(10));
        navLabel.setBackground(rounded(card, border, 12));
        navLabel.addView(label("NAVIGATE  ›", 22, text, true));
        navLabel.addView(label("Open your maps app", 14, muted, false));
        FrameLayout.LayoutParams navTextLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        navTextLp.setMargins(dp(14), 0, 0, dp(14));
        navigation.addView(navLabel, navTextLp);
        navigation.setContentDescription("Navigation shortcut. Opens your chosen maps app.");
        navigation.setOnClickListener(v -> openShortcut("navigation", "Choose your navigation app"));
        cards.addView(navigation, new LinearLayout.LayoutParams(0, -1, 1.3f));

        LinearLayout music = new LinearLayout(this);
        music.setOrientation(LinearLayout.VERTICAL);
        music.setPadding(dp(18), dp(14), dp(18), dp(14));
        music.setBackground(rounded(card, border, 18));
        music.setGravity(Gravity.CENTER_VERTICAL);
        music.setOnClickListener(v -> openShortcut("music", "Choose your music app"));
        LinearLayout.LayoutParams musicLp = new LinearLayout.LayoutParams(0, -1, 1.0f);
        musicLp.leftMargin = dp(12);
        cards.addView(music, musicLp);
        LinearLayout musicDetails = row();
        musicDetails.setGravity(Gravity.CENTER_VERTICAL);
        TextView art = label("♫", 32, accent, true);
        art.setSingleLine(false);
        art.setMaxLines(1);
        art.setGravity(Gravity.CENTER);
        art.setBackground(rounded(accentSoft, border, 14));
        art.setContentDescription("Music shortcut");
        musicDetails.addView(art, new LinearLayout.LayoutParams(dp(72), dp(72)));
        LinearLayout musicWords = new LinearLayout(this);
        musicWords.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(0, -2, 1);
        wordsLp.leftMargin = dp(14);
        musicDetails.addView(musicWords, wordsLp);
        music.addView(musicDetails);
        TextView musicTitle = label("MUSIC", 14, accent, true);
        musicTitle.setLetterSpacing(0.07f);
        musicWords.addView(musicTitle);
        TextView musicName = label("Your music", 23, text, true);
        LinearLayout.LayoutParams musicTitleLp = new LinearLayout.LayoutParams(-1, -2);
        musicTitleLp.topMargin = dp(5);
        musicWords.addView(musicName, musicTitleLp);
        TextView musicSub = label("Tap to open your music app", 14, muted, false);
        musicWords.addView(musicSub);
        TextView play = button("▶  /  Ⅱ", true);
        play.setContentDescription("Play or pause active music");
        play.setOnClickListener(v -> toggleMusic());
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(128), dp(48));
        playLp.topMargin = dp(12);
        music.addView(play, playLp);

        LinearLayout shortcuts = row();
        root.addView(shortcuts, new LinearLayout.LayoutParams(-1, dp(74)));
        addShortcut(shortcuts, "Phone", "phone", "Choose your phone app");
        addShortcut(shortcuts, "Car Connect", "android_auto", "Choose your phone-link app");
        addShortcut(shortcuts, "Radio", "radio", "Choose your radio app");
        addShortcut(shortcuts, "Camera", "camera", "Choose your camera app");
        addAction(shortcuts, "Car health", v -> showVehicle());
        addAction(shortcuts, "All apps", v -> showApps());
    }

    private void addShortcut(LinearLayout container, String title, String key, String pickerTitle) {
        addAction(container, title, v -> openShortcut(key, pickerTitle));
    }

    private void addAction(LinearLayout container, String title, View.OnClickListener click) {
        TextView t = button(title, false);
        t.setTextSize(18);
        t.setPadding(dp(4), dp(6), dp(4), dp(6));
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1);
        if (container.getChildCount() > 0) lp.leftMargin = dp(8);
        container.addView(t, lp);
    }

    private void toggleMusic() {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null) { toast("Music controls are unavailable on this screen."); return; }
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
    }

    private void chooseTheme() {
        final String[] titles = {"Automatic by time", "Automatic with light sensor", "Day", "Night"};
        final String[] values = {"auto", "sensor", "day", "night"};
        new AlertDialog.Builder(this).setTitle("Day and night")
                .setItems(titles, (dialog, which) -> {
                    prefs.edit().putString("theme_mode", values[which]).apply();
                    hasSensorValue = false;
                    registerLightSensor();
                    if (which == 1 && lightSensor == null)
                        toast("No light sensor found. Using your day and night times instead.");
                    showHome();
                }).setNegativeButton("Cancel", null).show();
    }

    private void showSettings() {
        showingSettings = true;
        boolean day = isDay();
        lastDay = day;
        chooseColors(day);
        applyWindowBrightness();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bg);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(16), dp(22), dp(24));
        scroll.addView(page);
        setContentView(scroll);

        LinearLayout head = row();
        TextView heading = label("Make it yours", 25, text, true);
        head.addView(heading, new LinearLayout.LayoutParams(0, dp(52), 1));
        TextView back = button("‹  Home", false);
        back.setOnClickListener(v -> showHome());
        head.addView(back, new LinearLayout.LayoutParams(dp(112), dp(44)));
        page.addView(head);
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
            section(page, "DISPLAY");
            setting(page, "Day and night mode", modeDescription(), v -> chooseThemeFromSettings());
            int dayStart = prefs.getInt("day_start", 420);
            int nightStart = prefs.getInt("night_start", 1140);
            setting(page, "Day starts", formatTime(dayStart), v -> chooseTime("day_start", dayStart));
            setting(page, "Night starts", formatTime(nightStart), v -> chooseTime("night_start", nightStart));
            setting(page, "Accent color", accentName(), v -> chooseAccent());
            boolean control = prefs.getBoolean("brightness_control", true);
            setting(page, "Launcher brightness", control ? "Controlled here · tap to use system setting" : "System setting · tap to control here",
                    v -> { prefs.edit().putBoolean("brightness_control", !control).apply(); showSettings(); });
            if (control) {
                setting(page, "Day brightness", prefs.getInt("brightness_day", 100) + "%", v -> brightnessDialog("brightness_day", 100));
                setting(page, "Night brightness", prefs.getInt("brightness_night", 35) + "%", v -> brightnessDialog("brightness_night", 35));
            }
            page.addView(note("Brightness changes only while Malibu Drive is visible. The screen cannot exceed its physical maximum. Android Auto has its own theme."));
        } else if (settingsTab == 1) {
            section(page, "SHORTCUTS");
            shortcutSetting(page, "Navigation", "navigation");
            shortcutSetting(page, "Music", "music");
            shortcutSetting(page, "Radio", "radio");
            shortcutSetting(page, "Phone", "phone");
            shortcutSetting(page, "Car Connect (Android)", "android_auto");
            shortcutSetting(page, "Camera app", "camera");
            shortcutSetting(page, "Existing car diagnostic app", "diagnostics");
        } else if (settingsTab == 2) {
            section(page, "PHONE");
            setting(page, "Bluetooth", "Pair or remove phones", v -> openBluetoothSettings());
            setting(page, "Apple CarPlay", "Opens the radio's ZLink app", v -> openShortcut("carplay", "Choose your CarPlay app"));
            page.addView(note("Android phones use Car Connect on the home screen. Contacts are synced and removed by the radio's own Bluetooth."));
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

    private void openBluetoothSettings() {
        try { startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); }
        catch (ActivityNotFoundException | SecurityException e) { toast("Open Bluetooth in the screen's Settings."); }
    }

    private void shortcutSetting(LinearLayout page, String title, String key) {
        setting(page, title, chosenName(key), v -> pickApp("Choose " + title, key, false));
    }

    private void chooseThemeFromSettings() {
        final String[] labels = {"Automatic by time", "Automatic with light sensor", "Day", "Night"};
        final String[] values = {"auto", "sensor", "day", "night"};
        new AlertDialog.Builder(this).setTitle("Day and night")
                .setItems(labels, (d, which) -> {
                    prefs.edit().putString("theme_mode", values[which]).apply();
                    hasSensorValue = false;
                    registerLightSensor();
                    if (which == 1 && lightSensor == null)
                        toast("No light sensor found. Your day and night times will be used.");
                    showSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private String modeDescription() {
        switch (prefs.getString("theme_mode", "auto")) {
            case "day": return "Day";
            case "night": return "Night";
            case "sensor": return lightSensor == null ? "Light sensor unavailable · using schedule" : "Automatic with light sensor";
            default: return "Automatic by time";
        }
    }

    private void chooseTime(String key, int minutes) {
        new TimePickerDialog(this, (view, hour, minute) -> {
            prefs.edit().putInt(key, hour * 60 + minute).apply();
            int a = prefs.getInt("day_start", 420), b = prefs.getInt("night_start", 1140);
            if (a == b) toast("Day and night times match, so day mode is used.");
            showSettings();
        }, minutes / 60, minutes % 60, false).show();
    }

    private String formatTime(int minutes) {
        int h = minutes / 60, m = minutes % 60;
        return String.format(Locale.US, "%d:%02d %s", (h + 11) % 12 + 1, m, h < 12 ? "AM" : "PM");
    }

    private String accentName() {
        String[] options = {"Teal", "Blue", "Green", "Gold"};
        int value = Math.max(0, Math.min(options.length - 1, prefs.getInt("accent", 0)));
        return options[value];
    }

    private void chooseAccent() {
        String[] colors = {"Teal", "Blue", "Green", "Gold"};
        new AlertDialog.Builder(this).setTitle("Choose an accent color")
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
        new AlertDialog.Builder(this).setTitle("Brightness in this launcher")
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

    private static final class AppEntry {
        final String label;
        final ComponentName component;
        AppEntry(String label, ComponentName component) { this.label = label; this.component = component; }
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
            entries.add(new AppEntry(name.toString(), new ComponentName(r.activityInfo.packageName, r.activityInfo.name)));
        }
        Collections.sort(entries, Comparator.comparing(a -> a.label.toLowerCase(Locale.US)));
        return entries;
    }

    private void pickApp(String title, String key, boolean openImmediately) {
        List<AppEntry> entries = apps();
        if (entries.isEmpty()) {
            message(title, "No selectable apps were found. Your stereo may hide its built-in apps from Android.");
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) labels[i] = entries.get(i).label;
        new AlertDialog.Builder(this).setTitle(title).setItems(labels, (d, which) -> {
            AppEntry app = entries.get(which);
            if (key != null) {
                prefs.edit().putString("shortcut_" + key, app.component.flattenToString())
                        .putString("shortcut_label_" + key, app.label).apply();
            }
            if (openImmediately) launch(app.component);
            else if (showingSettings) showSettings();
            else launch(app.component);
        }).setNegativeButton("Cancel", null).show();
    }

    private String chosenName(String key) {
        return prefs.getString("shortcut_label_" + key, "Tap to choose");
    }

    private void openShortcut(String key, String title) {
        String saved = prefs.getString("shortcut_" + key, null);
        ComponentName component = saved == null ? null : ComponentName.unflattenFromString(saved);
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
            // Car Connect is matched again on each tap, so Open Headunit is used
            // even if it is installed after ZLink was first picked.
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
            toast("Install Open Headunit from the Play Store to use Car Connect.");
        }
    }

    private boolean launch(ComponentName component) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.setComponent(component);
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("That app couldn't be opened. Please choose another.");
            return false;
        }
    }

    private void showVehicle() {
        new AlertDialog.Builder(this).setTitle("Car health")
                .setMessage("While parked, turn the ignition on and read stored engine and emissions codes with a paired Bluetooth OBD-II adapter, or open a diagnostic app you already have.\n\nThis is not a full vehicle inspection. The launcher does not clear codes.")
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
                new AlertDialog.Builder(this).setTitle("No paired adapter")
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
            new AlertDialog.Builder(this).setTitle("Select your paired OBD-II adapter")
                    .setItems(names, (d, which) -> confirmRead(devices.get(which), names[which]))
                    .setNegativeButton("Cancel", null).show();
        } catch (SecurityException e) {
            message("Bluetooth unavailable", "The screen did not allow the launcher to read paired devices.");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(requestCode, permissions, grants);
        if (requestCode == REQ_BLUETOOTH) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) readCodes();
            else toast("Bluetooth permission is needed to connect to an OBD adapter.");
        }
    }

    private void confirmRead(BluetoothDevice device, String name) {
        new AlertDialog.Builder(this).setTitle("Read engine codes?")
                .setMessage("Connect to " + name + " and request stored emissions-related codes? No codes will be cleared.")
                .setPositiveButton("Read codes", (d, w) -> performRead(device))
                .setNegativeButton("Cancel", null).show();
    }

    private void performRead(BluetoothDevice device) {
        if (obdReader != null) obdReader.cancel();
        obdReader = new ObdReader();
        AlertDialog waiting = new AlertDialog.Builder(this).setTitle("Reading engine codes")
                .setMessage("Connecting to the adapter. This can take up to 30 seconds.")
                .setNegativeButton("Cancel", (d, w) -> { if (obdReader != null) obdReader.cancel(); })
                .create();
        obdDialog = waiting;
        waiting.setOnCancelListener(d -> { if (obdReader != null) obdReader.cancel(); });
        waiting.show();
        prefs.edit().putString("obd_address", device.getAddress()).apply();
        obdReader.start(device, (response, error) -> {
            if (!resumed || isFinishing()) return;
            if (waiting.isShowing()) waiting.dismiss();
            obdDialog = null;
            obdReader = null;
            if (error != null) { message("Couldn't read codes", error); return; }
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
                if (result.codes.isEmpty()) return;
                StringBuilder body = new StringBuilder();
                for (String code : result.codes) body.append(code).append("\n").append(ObdCodes.guidance(code)).append("\n\n");
                message("Check your car", body.toString());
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
        line.setPadding(dp(14), dp(10), dp(14), dp(10));
        line.setBackground(rounded(card, border, 12));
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
        TextView t = label(value, 15, filled ? (isDay() ? Color.WHITE : Color.parseColor("#092B26")) : text, true);
        // A one-line maximum keeps centered labels visible in our Android 11
        // simulation; SINGLE_LINE plus centered gravity rendered no text there.
        t.setSingleLine(false);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        t.setBackground(rounded(filled ? accent : card, filled ? accent : border, 12));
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
        new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("OK", null).show();
    }

    /** Decorative illustration, never presented as live navigation. */
    private static final class MapArt extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean day;
        MapArt(Context context, boolean day) { super(context); this.day = day; }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            canvas.drawColor(Color.parseColor(day ? "#EAF1E9" : "#253B3B"));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(3, w / 150));
            paint.setColor(Color.parseColor(day ? "#C8D6CE" : "#42605D"));
            for (int i = -2; i < 8; i++) {
                float x = i * w / 5f;
                canvas.drawLine(x, 0, x + w * .25f, h, paint);
                canvas.drawLine(0, i * h / 5f, w, i * h / 5f + h * .30f, paint);
            }
            paint.setColor(Color.parseColor(day ? "#77BBB0" : "#4A8B7F"));
            paint.setStrokeWidth(Math.max(10, w / 35));
            Path water = new Path();
            water.moveTo(w * .80f, 0);
            water.cubicTo(w * .68f, h * .25f, w * .94f, h * .50f, w * .71f, h);
            canvas.drawPath(water, paint);
            paint.setColor(Color.parseColor(day ? "#007F70" : "#5AE1C5"));
            paint.setStrokeWidth(Math.max(4, w / 110));
            paint.setStrokeCap(Paint.Cap.ROUND);
            Path route = new Path();
            route.moveTo(w * .28f, h * .85f);
            route.cubicTo(w * .42f, h * .65f, w * .42f, h * .52f, w * .55f, h * .40f);
            route.cubicTo(w * .65f, h * .30f, w * .60f, h * .13f, w * .67f, 0);
            canvas.drawPath(route, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }
}
