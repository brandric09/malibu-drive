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
import android.graphics.drawable.ColorDrawable;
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
        assertNotNull(find("MALIBU DRIVE"));
        assertNotNull(find("NAVIGATE  ›"));
        assertNotNull(find("Car Connect"));
        assertNotNull(find("Radio"));
        assertNotNull(find("Camera"));
        assertNotNull(find("Car health"));
        assertNotNull(find("All apps"));
        assertNotNull(find("Settings"));
    }

    @Test public void nightModeIsSelectableAndRetainsTheCameraButton() {
        find("Settings").performClick();
        assertNotNull(find("Make it yours"));
        tap("Day and night mode");
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getListView().performItemClick(null, 3, 3);
        assertEquals("night", activity.getSharedPreferences("malibu_drive", Context.MODE_PRIVATE).getString("theme_mode", ""));
        assertNotNull(find("Night brightness"));
        find("‹  Home").performClick();
        assertNotNull(find("☾  Night"));
        assertNotNull(find("Camera"));
        assertEquals(Color.parseColor("#0C171B"),
                ((ColorDrawable) ((ViewGroup) activity.getWindow().getDecorView().findViewById(android.R.id.content)).getChildAt(0).getBackground()).getColor());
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

    @Test public void carConnectOpensOpenHeadunitNotZlink() {
        install("ZLink", "example.zlink");
        install("Open Headunit", "example.headunit");
        tap("Car Connect");
        assertEquals("example.headunit", startedPackage());
    }

    @Test public void carConnectWithoutOpenHeadunitOpensDownloadPage() {
        install("ZLink", "example.zlink");
        tap("Car Connect");
        Intent i = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, i.getAction());
        assertTrue(i.getDataString().endsWith("/open-headunit/releases"));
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
        assertNotNull(find("Car Connect (Android)"));
        tap("Car");
        assertNotNull(find("Check car when launcher opens"));
        tap("Phone & maps");
        tap("Apple CarPlay");
        assertEquals("example.zlink", startedPackage());
    }
}
