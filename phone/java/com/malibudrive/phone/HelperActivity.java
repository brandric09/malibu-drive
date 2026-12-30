package com.malibudrive.phone;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Two switches to turn on once, and what is happening now. */
public final class HelperActivity extends Activity {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static HelperActivity shown;
    private LinearLayout page;

    static void refresh() { MAIN.post(() -> { if (shown != null) shown.draw(); }); }

    private final Runnable tick = new Runnable() {
        @Override public void run() { MAIN.removeCallbacks(this); if (shown == HelperActivity.this) { draw(); MAIN.postDelayed(this, 2000); } }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.setFitsSystemWindows(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(28), dp(22), dp(28));
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        shown = this;
        if (songs() && Songs.running == null) try { NotificationListenerService.requestRebind(new ComponentName(this, Songs.class)); } catch (RuntimeException e) { /* next time */ }
        if (Songs.running != null) Songs.running.again();
        tick.run();
    }

    @Override protected void onPause() { shown = null; super.onPause(); }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] how) {
        if (!Songs.allowed(this)) details();   // Android asks only twice; after that it is set by hand
    }

    private boolean songs() {
        String on = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return on != null && on.contains(getPackageName() + "/");
    }

    private void draw() {
        page.removeAllViews();
        text("Malibu Song Helper 1.1", 28, Color.BLACK, true, 0);
        text("Sends the picture of the song that is playing to Malibu Drive on your radio. No hotspot needed.", 16, 0xFF444444, false, 6);
        boolean one = songs(), two = Songs.allowed(this);
        text((one ? "✓  " : "1.  ") + "Let it see your music", 20, one ? 0xFF1B7F3B : Color.BLACK, true, 28);
        if (!one) {
            button("Turn on", v -> open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            text("Turn on Malibu Song Helper in the list. If the phone says Restricted setting: tap below, then the three dots at the top, then Allow restricted settings. Then tap Turn on again.", 15, 0xFF444444, false, 10);
            button("Restricted setting? Tap here", v -> details());
        }
        text((two ? "✓  " : "2.  ") + "Let it reach the radio", 20, two ? 0xFF1B7F3B : Color.BLACK, true, 28);
        if (!two) button("Allow nearby devices", v -> requestPermissions(new String[] {"android.permission.BLUETOOTH_CONNECT", "android.permission.BLUETOOTH_ADVERTISE"}, 1));
        if (!one || !two) return;
        boolean radio = Songs.RADIOS.get() > 0;
        text(radio ? "Connected to your radio" : "All set", 22, radio ? 0xFF1B7F3B : Color.BLACK, true, 34);
        text(radio ? "" : Songs.linkState.isEmpty() ? "Starting..." : Songs.linkState + ".", 16, 0xFF444444, false, 4);
        text("Song: " + (Songs.songState.isEmpty() ? "none yet" : Songs.songState), 16, 0xFF444444, false, 10);
        text("Car: " + (Songs.carState.isEmpty() ? "checking" : Songs.carState), 16, 0xFF444444, false, 4);
        text("You can close this. It works by itself in the car.", 16, 0xFF444444, false, 18);
    }

    private void details() { open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))); }
    private void open(Intent i) { try { startActivity(i); } catch (RuntimeException e) { /* this phone has no such screen */ } }

    private void text(String words, int size, int color, boolean bold, int above) {
        if (words.isEmpty()) return;
        TextView t = new TextView(this);
        t.setText(words); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(above);
        page.addView(t, lp);
    }

    private void button(String words, View.OnClickListener tap) {
        Button b = new Button(this);
        b.setText(words); b.setAllCaps(false); b.setTextSize(18); b.setTextColor(Color.WHITE); b.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF2A63D6); shape.setCornerRadius(dp(18));
        b.setBackground(shape); b.setStateListAnimator(null); b.setOnClickListener(tap);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        lp.topMargin = dp(10);
        page.addView(b, lp);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
