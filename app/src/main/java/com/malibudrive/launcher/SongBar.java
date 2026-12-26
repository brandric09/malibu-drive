package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import java.util.Locale;

/**
 * Thin progress line with a round marker and the times under it. It cannot be dragged. The times are
 * painted rather than being text views, so a new second costs one small redraw and no layout.
 */
final class SongBar extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float part;
    private String now = "", end = "";

    SongBar(Context context) {
        super(context);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(long position, long duration) {
        String at = clock(position), length = clock(duration);
        if (at.equals(now) && length.equals(end)) return;
        part = duration <= 0 ? 0 : Math.max(0, Math.min(1, (float) position / duration));
        now = at;
        end = length;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight() * 0.45f, y = h / 2, r = h * 0.42f, left = r, right = getWidth() - r, x = left + (right - left) * part;
        paint.setStrokeWidth(h * 0.28f);
        paint.setColor(0x66FFFFFF);
        c.drawLine(x, y, right, y, paint);
        paint.setColor(0xFFF04452);
        c.drawLine(left, y, x, y, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFFF04452);
        c.drawCircle(x, y, r * 0.72f, paint);
        paint.setColor(0xFFFFFFFF);
        paint.setTextSize(getHeight() * 0.42f);
        float base = getHeight() - paint.descent();
        c.drawText(now, 0, base, paint);
        c.drawText(end, getWidth() - paint.measureText(end), base, paint);
    }

    static String clock(long ms) {
        long s = Math.max(0, ms) / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** "02:05 / 04:03" as milliseconds {position, length}, or null when there is no length. */
    static long[] times(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+):(\\d\\d) / (\\d+):(\\d\\d)").matcher(text);
        if (!m.matches()) return null;
        return new long[] {(Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 1000,
                (Long.parseLong(m.group(3)) * 60 + Long.parseLong(m.group(4))) * 1000};
    }
}
