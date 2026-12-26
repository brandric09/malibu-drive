package com.malibudrive.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

/** Gives every app icon the same rounded shape and size, whatever its maker drew. */
final class AppIcon {
    static Bitmap of(Drawable icon, int size) {
        Bitmap art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(art);
        if (icon instanceof AdaptiveIconDrawable) {
            // Its layers are drawn half as large again as what may be seen.
            AdaptiveIconDrawable a = (AdaptiveIconDrawable) icon;
            int extra = size / 4;
            for (Drawable layer : new Drawable[] {a.getBackground(), a.getForeground()}) {
                if (layer == null) continue;
                layer.setBounds(-extra, -extra, size + extra, size + extra);
                layer.draw(c);
            }
            if (a.getBackground() == null) c.drawColor(0xFFFFFFFF, PorterDuff.Mode.DST_OVER);
        } else {
            icon.setBounds(0, 0, size, size);
            icon.draw(c);
            if (!square(art)) {
                // A loose picture goes on a white tile, trimmed to what is really drawn.
                Bitmap loose = art;
                int[] box = drawn(loose);
                art = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                c = new Canvas(art);
                c.drawColor(0xFFFFFFFF);
                float scale = size * 0.74f / Math.max(1, Math.max(box[2] - box[0], box[3] - box[1]));
                c.translate(size / 2f, size / 2f);
                c.scale(scale, scale);
                c.drawBitmap(loose, -(box[0] + box[2]) / 2f, -(box[1] + box[3]) / 2f, new Paint(Paint.FILTER_BITMAP_FLAG));
            } else c.drawColor(0xFFFFFFFF, PorterDuff.Mode.DST_OVER);
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas shape = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        shape.drawPath(tile(size), p);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        shape.drawBitmap(art, 0, 0, p);
        return out;
    }

    /** Fills its frame nearly to the edge, so it can be cut to shape as it is. */
    private static boolean square(Bitmap b) {
        int n = b.getWidth(), a = n * 6 / 100, m = n / 2, z = n - 1 - a, solid = 0;
        int k = n * 14 / 100, y = n - 1 - k;
        int[][] at = {{a, m}, {z, m}, {m, a}, {m, z}, {k, k}, {y, k}, {k, y}, {y, y}};
        for (int[] p : at) if (b.getPixel(p[0], p[1]) >>> 24 > 200) solid++;
        return solid >= 7;
    }

    private static int[] drawn(Bitmap b) {
        int n = b.getWidth(), left = n, top = n, right = 0, bottom = 0;
        for (int y = 0; y < n; y += 2) for (int x = 0; x < n; x += 2) if (b.getPixel(x, y) >>> 24 > 24) {
            left = Math.min(left, x); right = Math.max(right, x + 2);
            top = Math.min(top, y); bottom = Math.max(bottom, y + 2);
        }
        return right <= left ? new int[] {0, 0, n, n} : new int[] {left, top, right, bottom};
    }

    /** A square whose sides flow into its corners. */
    private static Path tile(float size) {
        Path p = new Path();
        float r = size / 2;
        for (int i = 0; i < 72; i++) {
            double a = Math.PI * 2 * i / 72, x = Math.cos(a), y = Math.sin(a);
            float px = r + r * (float) (Math.signum(x) * Math.pow(Math.abs(x), 0.42));
            float py = r + r * (float) (Math.signum(y) * Math.pow(Math.abs(y), 0.42));
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.close();
        return p;
    }

    private AppIcon() {}
}
