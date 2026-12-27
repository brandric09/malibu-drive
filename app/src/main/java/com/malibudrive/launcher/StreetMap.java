package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A real street map that follows the car, from OpenStreetMap. Only the squares on screen are
 * fetched, and they are kept on the radio, so streets already driven also show without internet.
 */
final class StreetMap extends View {
    private static final int TILE = 256;
    private static final float ENLARGE = 1.5f;   // street names readable from the driver's seat
    private static final long KEEP = 30L * 24 * 3600_000;
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> TILES = new LruCache<>(30);
    private static final Map<String, Long> RETRY = new HashMap<>();
    private static final Set<String> COMING = new HashSet<>();
    private static StreetMap shown;
    private static boolean offline;

    // Kept between screens, so returning home does not start from nothing.
    private static double lat = Double.NaN, lon, fromLat, fromLon;
    /** Direction of travel; the map turns so that this is always up. */
    private static float bearing = Float.NaN, fromBearing;
    private static boolean exact;
    private static long movedAt;
    private static int zoom = 16;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint ground = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path arrow = new Path();
    private final RectF box = new RectF();
    private final boolean day;
    private final float unit;
    private final Runnable onReady;
    private String waiting = "Finding your location...";
    private boolean ready, blank;
    private String noInternet = "The map needs internet";

    /** Nothing to show here right now, for lack of internet. */
    boolean blank() { return blank && offline; }
    void noInternetWords(String words) { if (!words.equals(noInternet)) { noInternet = words; invalidate(); } }

    StreetMap(Context context, boolean day, Runnable onReady) {
        super(context);
        this.day = day;
        this.onReady = onReady;
        unit = getResources().getDisplayMetrics().density;
        // Night: light and dark swapped, with more contrast so the streets stand out.
        // Day: lifted a little, for a screen in the sun.
        if (day) ground.setColorFilter(new ColorMatrixColorFilter(new float[] {
                1.12f, 0, 0, 0, -8, 0, 1.12f, 0, 0, -8, 0, 0, 1.12f, 0, -8, 0, 0, 0, 1, 0}));
        else ground.setColorFilter(new ColorMatrixColorFilter(new float[] {
                0.30f, -2.22f, -0.28f, 0, 575, -0.80f, -1.12f, -0.28f, 0, 581, -0.80f, -2.22f, 0.82f, 0, 593, 0, 0, 0, 1, 0}));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); shown = this; }
    @Override protected void onDetachedFromWindow() { if (shown == this) shown = null; super.onDetachedFromWindow(); }

    /** True once streets are on screen. */
    boolean ready() { return ready; }

    void waitingFor(String words) { if (!words.equals(waiting)) { waiting = words; invalidate(); } }

    /** A place remembered from the last drive, until the first real position. */
    void startAt(double a, double o) {
        if (!Double.isNaN(lat) || Double.isNaN(a)) return;
        lat = fromLat = a; lon = fromLon = o;
        invalidate();
    }

    /** Where the direction was last worked out from. */
    private static double fromHereLat = Double.NaN, fromHereLon;

    void moveTo(Location l) {
        speed = l.hasSpeed() ? l.getSpeed() : 0;
        // Parked, the position only trembles; redrawing for that would keep the radio busy.
        if (exact && speed < 0.7f && !Double.isNaN(lat)
                && Outside.miles(lat, lon, l.getLatitude(), l.getLongitude()) * 1609.344 < Math.max(3, Math.min(10, l.getAccuracy() / 2))) return;
        double[] now = place();
        float turned = heading();
        boolean first = Double.isNaN(lat) || Outside.miles(lat, lon, l.getLatitude(), l.getLongitude()) > 0.5;
        lat = l.getLatitude(); lon = l.getLongitude();
        fromLat = first ? lat : now[0]; fromLon = first ? lon : now[1];
        movedAt = SystemClock.uptimeMillis();
        exact = !l.hasAccuracy() || l.getAccuracy() < 200;
        // Standing still, a position wanders and says nothing about direction.
        if (l.hasBearing() && speed > 1.5f) bearing = l.getBearing();
        else if (exact) {
            // Measured over some distance, so it also works with a new position every second.
            double gone = Double.isNaN(fromHereLat) || first ? -1 : Outside.miles(fromHereLat, fromHereLon, lat, lon) * 1609.344;
            if (gone > 12 && gone > l.getAccuracy()) bearing = direction(fromHereLat, fromHereLon, lat, lon);
            if (gone < 0 || gone > 12 && gone > l.getAccuracy()) { fromHereLat = lat; fromHereLon = lon; }
        }
        fromBearing = Float.isNaN(turned) ? bearing : turned;
        if (speed > 22) zoom = 15; else if (speed < 17) zoom = 16;   // see further ahead on highways
        invalidate();
    }

    /** Glides from one position to the next instead of jumping. */
    private static double[] place() {
        double part = Math.min(1, Math.max(0, (SystemClock.uptimeMillis() - movedAt) / 900.0));
        return new double[] {fromLat + (lat - fromLat) * part, fromLon + (lon - fromLon) * part};
    }

    /** The turn shown right now, always the short way round. */
    private static float heading() {
        if (Float.isNaN(bearing)) return bearing;
        float part = Math.min(1, Math.max(0, (SystemClock.uptimeMillis() - movedAt) / 900f));
        return fromBearing + turn(fromBearing, bearing) * part;
    }

    /** Degrees from one direction to another, between -180 and 180. */
    static float turn(float from, float to) { return ((to - from) % 360 + 540) % 360 - 180; }

    static float direction(double a, double b, double c, double d) {
        return (float) ((Math.toDegrees(Math.atan2((d - b) * Math.cos(Math.toRadians(a)), c - a)) + 360) % 360);
    }

    /** Position in tiles from the map's top left corner. */
    static double[] tile(double lat, double lon, int zoom) {
        double n = 1 << zoom, r = Math.toRadians(lat);
        return new double[] {(lon + 180) / 360 * n, (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * n};
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), side = TILE * ENLARGE * unit;
        c.drawColor(day ? 0xFFFFFDF6 : 0xFF161B24);
        if (Double.isNaN(lat)) { words(c, waiting); return; }
        double[] at = place(), center = tile(at[0], at[1], zoom);
        int count = 1 << zoom, drawn = 0;
        float turned = heading();
        boolean ahead = !Float.isNaN(turned);
        // The car sits low, so more of the road ahead shows.
        float cx = w / 2, cy = ahead ? h * 0.66f : h / 2, reach = ahead ? (float) Math.hypot(cx, cy) : 0;
        float wide = ahead ? reach : cx, tall = ahead ? reach : cy;
        c.save();
        if (ahead) c.rotate(-turned, cx, cy);
        for (int x = (int) Math.floor(center[0] - wide / side); x <= center[0] + wide / side; x++)
            for (int y = (int) Math.floor(center[1] - tall / side); y <= center[1] + tall / side; y++) {
                if (y < 0 || y >= count) continue;
                Bitmap b = square(zoom, Math.floorMod(x, count), y);
                if (b == null) continue;
                drawn++;
                float left = (float) ((x - center[0]) * side) + cx, top = (float) ((y - center[1]) * side) + cy;
                box.set(left, top, left + side + 0.5f, top + side + 0.5f);
                c.drawBitmap(b, null, box, ground);
            }
        if (drawn > 0 && !ready || blank != (drawn == 0)) { ready |= drawn > 0; blank = drawn == 0; post(onReady); }
        if (drawn > 0 && line != null) road(c, center, cx, cy, side);
        c.restore();
        if (drawn == 0) { words(c, offline ? noInternet : "Loading map..."); return; }
        if (exact) car(c, cx, cy);
        credit(c, w, h);
        if (SystemClock.uptimeMillis() - movedAt < 900 && (fromLat != lat || fromLon != lon || ahead && fromBearing != bearing)) postInvalidateOnAnimation();
    }

    private double[] line;
    private final Path road = new Path();
    /** Metres per second, for things that must wait until the car stands still. */
    static float speed;

    void route(double[] points) { if (line != points) { line = points; invalidate(); } }

    /** The way ahead in blue, from the car on, with a pin at the end. */
    private void road(Canvas c, double[] center, float cx, float cy, float side) {
        road.rewind();
        road.moveTo(cx, cy);
        float x = 0, y = 0, lastX = cx, lastY = cy;
        for (int i = RouteLine.nearest(line, lat, lon) + 2; i + 1 < line.length; i += 2) {
            double[] t = tile(line[i], line[i + 1], zoom);
            x = (float) ((t[0] - center[0]) * side) + cx;
            y = (float) ((t[1] - center[1]) * side) + cy;
            if (Math.abs(x - lastX) + Math.abs(y - lastY) < 3 && i + 3 < line.length) continue;
            road.lineTo(x, y);
            lastX = x; lastY = y;
            // Far outside the card nothing is visible, and huge paths draw slowly.
            if (Math.abs(x - cx) > cx * 6 || Math.abs(y - cy) > cy * 6) break;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(15 * unit); paint.setColor(0xFF1C3FA8); c.drawPath(road, paint);
        paint.setStrokeWidth(10 * unit); paint.setColor(0xFF4C7DFF); c.drawPath(road, paint);
        paint.setStyle(Paint.Style.FILL);
        double[] end = tile(line[line.length - 2], line[line.length - 1], zoom);
        x = (float) ((end[0] - center[0]) * side) + cx;
        y = (float) ((end[1] - center[1]) * side) + cy;
        paint.setColor(0xFFFFFFFF); c.drawCircle(x, y, 14 * unit, paint);
        paint.setColor(0xFFD93025); c.drawCircle(x, y, 11 * unit, paint);
        paint.setColor(0xFFFFFFFF); c.drawCircle(x, y, 4 * unit, paint);
    }

    private void car(Canvas c, float x, float y) {
        float r = 15 * unit;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x332F63D6); c.drawCircle(x, y, r * 2.1f, paint);
        paint.setColor(0xFFFFFFFF); c.drawCircle(x, y, r * 1.2f, paint);
        paint.setColor(0xFF2F63D6); c.drawCircle(x, y, r, paint);
        if (Float.isNaN(bearing)) return;
        arrow.rewind();
        arrow.moveTo(x, y - r * .72f); arrow.lineTo(x + r * .55f, y + r * .55f);
        arrow.lineTo(x, y + r * .25f); arrow.lineTo(x - r * .55f, y + r * .55f); arrow.close();
        paint.setColor(0xFFFFFFFF); c.drawPath(arrow, paint);
    }

    private void credit(Canvas c, float w, float h) {
        String text = "© OpenStreetMap";
        paint.setTextSize(11 * unit);
        float wide = paint.measureText(text);
        paint.setColor(day ? 0xCCFFFFFF : 0xB3000000);
        c.drawRoundRect(w - wide - 34 * unit, h - 25 * unit, w - 18 * unit, h - 7 * unit, 6 * unit, 6 * unit, paint);
        paint.setColor(day ? 0xFF333333 : 0xFFD5DAE3);
        c.drawText(text, w - wide - 26 * unit, h - 12 * unit, paint);
    }

    private void words(Canvas c, String text) {
        paint.setTextSize(19 * unit);
        paint.setColor(day ? 0xFF3D4452 : 0xFFC3CAD8);
        c.drawText(text, (getWidth() - paint.measureText(text)) / 2, getHeight() * 0.42f, paint);
    }

    private Bitmap square(int z, int x, int y) {
        String name = z + "/" + x + "/" + y;
        Bitmap b = TILES.get(name);
        Long wait = RETRY.get(name);
        if (b != null || COMING.contains(name) || wait != null && SystemClock.elapsedRealtime() < wait) return b;
        COMING.add(name);
        File folder = new File(getContext().getCacheDir(), "streets"), file = new File(folder, z + "_" + x + "_" + y + ".png");
        WORK.execute(() -> {
            Bitmap found = file.isFile() ? BitmapFactory.decodeFile(file.getPath()) : null;
            boolean failed = false;
            if (found == null || System.currentTimeMillis() - file.lastModified() > KEEP) {
                try {
                    byte[] data = Net.get("https://tile.openstreetmap.org/" + name + ".png", 1024 * 1024);
                    Bitmap fresh = BitmapFactory.decodeByteArray(data, 0, data.length);
                    if (fresh != null) { found = fresh; save(folder, file, data); }
                } catch (IOException e) { failed = true; }   // an old square is still better than none
            }
            Bitmap done = found;
            boolean lost = failed && done == null;
            MAIN.post(() -> {
                COMING.remove(name);
                offline = lost;
                if (done != null) { TILES.put(name, done); RETRY.remove(name); }
                else {
                    if (RETRY.size() > 500) RETRY.clear();
                    RETRY.put(name, SystemClock.elapsedRealtime() + 15_000);
                    MAIN.postDelayed(() -> { if (shown != null) shown.invalidate(); }, 15_500);
                }
                if (shown != null) shown.invalidate();
            });
        });
        return null;
    }

    private static synchronized void save(File folder, File file, byte[] data) {
        folder.mkdirs();
        File[] all = folder.listFiles();
        if (all != null && all.length > 4000) {   // roughly 60 MB
            Arrays.sort(all, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i < 1000; i++) all[i].delete();
        }
        File part = new File(folder, file.getName() + "." + Thread.currentThread().getId());
        try (OutputStream out = new FileOutputStream(part)) { out.write(data); }
        catch (IOException e) { part.delete(); return; }
        if (!part.renameTo(file)) part.delete();
    }
}
