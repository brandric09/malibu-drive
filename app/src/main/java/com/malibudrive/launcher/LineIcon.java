package com.malibudrive.launcher;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** Small line icons drawn in code on a 24 x 24 grid. */
final class LineIcon extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String kind;
    private final int size;

    LineIcon(String kind, int color, int size) {
        this.kind = kind;
        this.size = size;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        setBounds(0, 0, size, size);
    }

    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }

    private void line(Canvas c, float... v) {
        Path path = new Path();
        path.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
        c.drawPath(path, p);
    }

    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
        switch (kind) {
            case "phone":
                line(c, 7, 3, 10, 8, 8, 10, 11, 13.5f, 14, 16, 16, 14, 21, 17, 20, 21, 14, 20.5f, 8, 16, 4, 10, 3, 4, 7, 3);
                break;
            case "connect": line(c, 12, 3, 20, 21, 12, 16, 4, 21, 12, 3); break;
            case "iphone":
                c.drawRoundRect(7, 2, 17, 22, 2.5f, 2.5f, p);
                line(c, 10.5f, 18.5f, 13.5f, 18.5f);
                break;
            case "radio":
                line(c, 3, 9, 21, 9, 21, 20, 3, 20, 3, 9);
                line(c, 6, 9, 17, 3);
                c.drawCircle(8, 14.5f, 2.5f, p);
                line(c, 14, 13, 18, 13); line(c, 14, 16, 18, 16);
                break;
            case "camera":
                line(c, 3, 7, 7, 7, 9, 4, 15, 4, 17, 7, 21, 7, 21, 20, 3, 20, 3, 7);
                c.drawCircle(12, 13, 4, p);
                break;
            case "health": line(c, 2, 12, 6, 12, 9, 5, 14, 19, 17, 12, 22, 12); break;
            case "apps":
                c.drawRect(4, 4, 10, 10, p); c.drawRect(14, 4, 20, 10, p);
                c.drawRect(4, 14, 10, 20, p); c.drawRect(14, 14, 20, 20, p);
                break;
            case "music":
                line(c, 9, 18, 9, 5, 20, 3, 20, 16);
                c.drawCircle(6, 18, 3, p); c.drawCircle(17, 16, 3, p);
                break;
            case "moon": {
                Path moon = new Path();
                moon.moveTo(20, 14);
                moon.cubicTo(14, 17, 7, 11, 10, 4);
                moon.cubicTo(2, 7, 2, 19, 12, 21);
                moon.cubicTo(16, 21, 19, 18, 20, 14);
                c.drawPath(moon, p);
                break;
            }
            case "gear":
                c.drawCircle(12, 12, 3, p);
                c.drawCircle(12, 12, 7, p);
                for (int i = 0; i < 6; i++) {
                    c.save(); c.rotate(i * 60, 12, 12); line(c, 12, 2.5f, 12, 5); c.restore();
                }
                break;
            default: // sun
                c.drawCircle(12, 12, 4, p);
                for (int i = 0; i < 8; i++) {
                    c.save(); c.rotate(i * 45, 12, 12); line(c, 12, 2, 12, 5); c.restore();
                }
        }
        c.restore();
    }

    @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
