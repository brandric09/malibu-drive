package com.malibudrive.launcher;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The road line to the destination the phone is already navigating to. The phone shares the address
 * and the distance left, not the line, so the line comes from OpenStreetMap's free services. It is
 * shown only when its length agrees with the phone's: no line beats a line to the wrong place.
 */
final class RouteLine {
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** {lat, lon, lat, lon, ...} or null. */
    static double[] points;
    static Runnable onChange;
    private static String goal = "";
    private static double[] places;   // possible positions of the goal, best first
    private static long waitUntil;
    private static boolean busy;

    static void clear() {
        goal = "";
        places = null;
        waitUntil = 0;
        if (points != null) { points = null; if (onChange != null) onChange.run(); }
    }

    /** Called with every direction update and position; asks the internet only when needed. */
    static void update(String destination, int metersLeft, double lat, double lon) {
        if (destination == null || destination.trim().isEmpty() || metersLeft < 0 || Double.isNaN(lat)) {
            if (!goal.isEmpty() && destination != null && !destination.equals(goal)) clear();
            return;
        }
        if (!destination.equals(goal)) { clear(); goal = destination; }
        long now = SystemClock.elapsedRealtime();
        if (busy || now < waitUntil || points != null && away(points, lat, lon) < 80) return;
        busy = true;
        String asked = goal;
        double[] known = places;
        WORK.execute(() -> {
            double[] found = known, line = null;
            try {
                if (found == null) found = places(text(String.format(Locale.US, "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=4"
                        + "&countrycodes=us&viewbox=%.2f,%.2f,%.2f,%.2f&q=%s", lon - 1.5, lat + 1.5, lon + 1.5, lat - 1.5, URLEncoder.encode(asked, "UTF-8"))));
                for (int i = 0; line == null && i + 1 < found.length; i += 2)
                    line = line(text(String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%.5f,%.5f;%.5f,%.5f"
                            + "?overview=full&geometries=geojson&alternatives=3", lon, lat, found[i + 1], found[i])), metersLeft);
            } catch (IOException | JSONException e) { /* no internet, or no such place; tried again below */ }
            double[] spots = found, road = line;
            MAIN.post(() -> {
                busy = false;
                if (!asked.equals(goal)) return;
                waitUntil = SystemClock.elapsedRealtime() + (road == null ? 60_000 : 15_000);
                places = spots;
                points = road;
                if (onChange != null) onChange.run();
            });
        });
    }

    private static String text(String address) throws IOException { return new String(Net.get(address, 4 * 1024 * 1024), "UTF-8"); }

    static double[] places(String reply) throws JSONException {
        JSONArray all = new JSONArray(reply);
        double[] out = new double[all.length() * 2];
        for (int i = 0; i < all.length(); i++) {
            out[i * 2] = Double.parseDouble(all.getJSONObject(i).getString("lat"));
            out[i * 2 + 1] = Double.parseDouble(all.getJSONObject(i).getString("lon"));
        }
        return out;
    }

    /** The offered road closest in length to what the phone says, or null when none is close. */
    static double[] line(String reply, int metersLeft) throws JSONException {
        JSONArray roads = new JSONObject(reply).optJSONArray("routes");
        double least = Math.max(400, metersLeft * 0.08);
        JSONArray best = null;
        for (int i = 0; roads != null && i < roads.length(); i++) {
            double off = Math.abs(roads.getJSONObject(i).getDouble("distance") - metersLeft);
            if (off > least) continue;
            least = off;
            best = roads.getJSONObject(i).getJSONObject("geometry").getJSONArray("coordinates");
        }
        if (best == null || best.length() < 2) return null;
        double[] out = new double[best.length() * 2];
        for (int i = 0; i < best.length(); i++) {
            out[i * 2] = best.getJSONArray(i).getDouble(1);
            out[i * 2 + 1] = best.getJSONArray(i).getDouble(0);
        }
        return out;
    }

    /** Index of the piece of road the position is nearest to. */
    static int nearest(double[] line, double lat, double lon) {
        int best = 0;
        double least = Double.MAX_VALUE;
        for (int i = 0; i + 3 < line.length; i += 2) {
            double d = toPiece(line, i, lat, lon);
            if (d < least) { least = d; best = i; }
        }
        return best;
    }

    /** Metres from the position to the line. */
    static double away(double[] line, double lat, double lon) { return toPiece(line, nearest(line, lat, lon), lat, lon); }

    private static double toPiece(double[] p, int i, double lat, double lon) {
        double k = 111_320, c = k * Math.cos(Math.toRadians(lat));
        double ax = (p[i + 1] - lon) * c, ay = (p[i] - lat) * k, bx = (p[i + 3] - lon) * c, by = (p[i + 2] - lat) * k;
        double dx = bx - ax, dy = by - ay, all = dx * dx + dy * dy;
        double t = all == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / all));
        return Math.hypot(ax + t * dx, ay + t * dy);
    }

    private RouteLine() {}
}
