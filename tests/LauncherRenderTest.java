package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE, qualifiers = "w1024dp-h600dp-land")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LauncherRenderTest {
    @Test public void renderDayAndNightAtHeadUnitResolution() throws Exception {
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
        MainActivity activity = controller.get();
        activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        controller.setup();
        try {
            render(activity, "day", "build/Malibu_Drive_Day.png");
            render(activity, "night", "build/Malibu_Drive_Night.png");
        } finally {
            controller.pause().stop().destroy();
        }
    }

    private void render(MainActivity activity, String mode, String file) throws Exception {
        activity.getSharedPreferences("malibu_drive", Context.MODE_PRIVATE)
                .edit().putString("theme_mode", mode).commit();
        activity.onConfigurationChanged(activity.getResources().getConfiguration());
        View decor = activity.getWindow().getDecorView();
        int w = View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY);
        int h = View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY);
        decor.measure(w, h);
        decor.layout(0, 0, 1024, 600);
        Bitmap bitmap = Bitmap.createBitmap(1024, 600, Bitmap.Config.ARGB_8888);
        decor.draw(new Canvas(bitmap));
        assertButtonTextIsVisible(decor, bitmap, "Phone", mode);
        assertButtonTextIsVisible(decor, bitmap, "Settings", mode);
        File target = new File(file);
        target.getParentFile().mkdirs();
        try (FileOutputStream output = new FileOutputStream(target)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                throw new AssertionError("Failed to render " + file);
        }
        bitmap.recycle();
    }

    private void assertButtonTextIsVisible(View decor, Bitmap bitmap, String name, String mode) {
        TextView button = findText(decor, name);
        if (button == null) throw new AssertionError("Missing button " + name);
        Rect bounds = new Rect();
        button.getDrawingRect(bounds);
        ((ViewGroup) decor).offsetDescendantRectToMyCoords(button, bounds);
        int ink = 0;
        for (int y = Math.max(0, bounds.top + 7); y < Math.min(600, bounds.bottom - 7); y++) {
            for (int x = Math.max(0, bounds.left + 7); x < Math.min(1024, bounds.right - 7); x++) {
                int color = bitmap.getPixel(x, y);
                boolean dark = Color.red(color) < 100 && Color.green(color) < 120 && Color.blue(color) < 120;
                boolean light = Color.red(color) > 180 && Color.green(color) > 180 && Color.blue(color) > 180;
                if (("day".equals(mode) && dark) || ("night".equals(mode) && light)) ink++;
            }
        }
        if (ink < 10) throw new AssertionError(name + " label is not visible in " + mode + " mode");
    }

    private TextView findText(View view, String target) {
        if (view instanceof TextView && target.contentEquals(((TextView) view).getText()))
            return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView child = findText(group.getChildAt(i), target);
                if (child != null) return child;
            }
        }
        return null;
    }

}
