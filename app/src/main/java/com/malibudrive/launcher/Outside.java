package com.malibudrive.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Where the car is and what the weather is like. Works only while the home screen is in front.
 * The town is found on the radio itself. Only a position rounded to about 7 miles goes to
 * Open-Meteo, the free weather service. Each position is also handed to the street map.
 */
final class Outside implements LocationListener {
    static final long SHOW_FOR = 3 * 3600_000L;
    private static final long REFRESH = 20 * 60_000L;

    /** One weather reading. */
    static final class Weather {
        int temp, feels, high, low, rain, wind, code;
        boolean day;
        long at;
        double lat, lon;

        static Weather parse(String json) throws JSONException {
            JSONObject all = new JSONObject(json), now = all.getJSONObject("current"), today = all.getJSONObject("daily");
            Weather w = new Weather();
            w.temp = (int) Math.round(now.getDouble("temperature_2m"));
            w.feels = (int) Math.round(now.getDouble("apparent_temperature"));
            w.wind = (int) Math.round(now.getDouble("wind_speed_10m"));
            w.code = now.getInt("weather_code");
            w.day = now.getInt("is_day") == 1;
            w.high = (int) Math.round(today.getJSONArray("temperature_2m_max").getDouble(0));
            w.low = (int) Math.round(today.getJSONArray("temperature_2m_min").getDouble(0));
            w.rain = today.getJSONArray("precipitation_probability_max").optInt(0, 0);
            return w;
        }

        String icon() {
            if (code <= 1) return day ? "☀️" : "🌙";
            if (code == 2) return day ? "⛅" : "☁️";
            if (code == 3) return "☁️";
            if (code <= 48) return "🌫️";
            if (code >= 95) return "⛈️";
            if (code >= 71 && code <= 77 || code == 85 || code == 86) return "❄️";
            return "🌧️";
        }

        String words() {
            if (code == 0) return "Clear";
            if (code == 1) return "Mostly clear";
            if (code == 2) return "Partly cloudy";
            if (code == 3) return "Cloudy";
            if (code <= 48) return "Fog";
            if (code <= 55) return "Drizzle";
            if (code == 56 || code == 57 || code == 66 || code == 67) return "Freezing rain, roads may be icy";
            if (code >= 95) return "Thunderstorms";
            if (code >= 71 && code <= 77 || code == 85 || code == 86) return "Snow";
            return "Rain";
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable onChange;
    /** Every new position, for the map. */
    java.util.function.Consumer<Location> onMove;
    private long exactAt;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final LocationManager manager;
    private boolean running, fetching;
    private long tried;
    private double lat = Double.NaN, lon;
    private String town = "";
    private Weather weather;

    Outside(Context context, SharedPreferences prefs, Runnable onChange) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.onChange = onChange;
        manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        town = prefs.getString("town", "");
        if (prefs.contains("place_lat")) { lat = prefs.getFloat("place_lat", 0); lon = prefs.getFloat("place_lon", 0); }
        try {
            weather = Weather.parse(prefs.getString("weather", ""));
            weather.at = prefs.getLong("weather_at", 0);
            weather.lat = prefs.getFloat("weather_lat", 0);
            weather.lon = prefs.getFloat("weather_lon", 0);
        } catch (JSONException none) { weather = null; }
    }

    boolean allowed() {
        return context.checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION") == PackageManager.PERMISSION_GRANTED;
    }

    boolean switchedOn() {
        if (manager == null) return false;
        for (String p : manager.getProviders(true)) if (!LocationManager.PASSIVE_PROVIDER.equals(p)) return true;
        return false;
    }

    String town() { return town; }
    double latitude() { return lat; }
    double longitude() { return lon; }

    /** The reading, unless it is too old or was taken somewhere else. */
    Weather weather() {
        if (weather == null) return null;
        long age = System.currentTimeMillis() - weather.at;
        return age < 0 || age > SHOW_FOR || miles(lat, lon, weather.lat, weather.lon) > 40 ? null : weather;
    }

    void start() {
        running = true;
        main.removeCallbacks(tick);
        if (allowed() && manager != null) {
            try {
                Location best = null;
                List<String> on = manager.getProviders(true);
                for (String p : on) {
                    Location l = manager.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                    boolean gps = LocationManager.GPS_PROVIDER.equals(p);
                    manager.requestLocationUpdates(p, gps ? 1_000 : 30_000, gps ? 4 : 50, this, Looper.getMainLooper());
                }
                if (best != null) onLocationChanged(best);
            } catch (SecurityException | IllegalArgumentException e) { /* withdrawn, or no such source */ }
        }
        main.post(tick);
    }

    void stop() {
        running = false;
        main.removeCallbacks(tick);
        if (manager != null) try { manager.removeUpdates(this); } catch (SecurityException ignored) {}
    }

    void close() { stop(); work.shutdownNow(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            refresh();
            main.postDelayed(this, 60_000);
        }
    };

    @Override public void onLocationChanged(Location l) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (LocationManager.GPS_PROVIDER.equals(l.getProvider())) exactAt = now;
        else if (exactAt > 0 && now - exactAt < 60_000) return;   // rougher than what we have
        if (onMove != null) onMove.accept(l);
        boolean moved = Double.isNaN(lat) || miles(lat, lon, l.getLatitude(), l.getLongitude()) > 0.5;
        if (!moved && !town.isEmpty()) return;
        lat = l.getLatitude();
        lon = l.getLongitude();
        double a = lat, o = lon;
        if (work.isShutdown()) return;
        work.execute(() -> {
            String found;
            try (Reader in = new InputStreamReader(context.getAssets().open("towns.txt"), "UTF-8")) { found = nearest(in, a, o); }
            catch (IOException e) { found = ""; }
            String name = found;
            main.post(() -> {
                town = name;
                prefs.edit().putString("town", name).putFloat("place_lat", (float) a).putFloat("place_lon", (float) o).apply();
                onChange.run();
                refresh();
            });
        });
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (!running || !allowed() || fetching || Double.isNaN(lat) || Math.abs(now - tried) < 55_000 || work.isShutdown()) return;
        if (weather() != null && now - weather.at < REFRESH && miles(lat, lon, weather.lat, weather.lon) < 10) return;
        fetching = true;
        tried = now;
        double a = lat, o = lon;
        work.execute(() -> {
            String body = null;
            Weather read = null;
            try { body = download(a, o); read = Weather.parse(body); }
            catch (IOException | JSONException e) { /* no internet right now; the next minute tries again */ }
            String json = body;
            Weather fresh = read;
            main.post(() -> {
                fetching = false;
                if (fresh == null) return;
                fresh.at = System.currentTimeMillis();
                fresh.lat = a;
                fresh.lon = o;
                weather = fresh;
                prefs.edit().putString("weather", json).putLong("weather_at", fresh.at)
                        .putFloat("weather_lat", (float) a).putFloat("weather_lon", (float) o).apply();
                onChange.run();
            });
        });
    }

    private static String download(double lat, double lon) throws IOException {
        return new String(Net.get(String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
                + "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,is_day"
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&temperature_unit=fahrenheit&wind_speed_unit=mph&timezone=auto&forecast_days=1", lat, lon), 64 * 1024), "UTF-8");
    }

    /** "Town, ST" for the closest listed town within 40 miles, or an empty string. */
    static String nearest(Reader towns, double lat, double lon) throws IOException {
        BufferedReader in = new BufferedReader(towns, 32 * 1024);
        String line, best = "";
        double least = 40;
        while ((line = in.readLine()) != null) {
            if (line.startsWith("#")) continue;
            String[] f = line.split("\\|");
            if (f.length != 4) continue;
            double a = Double.parseDouble(f[2]);
            if (Math.abs(a - lat) > 0.7) continue;
            double d = miles(lat, lon, a, Double.parseDouble(f[3]));
            if (d < least) { least = d; best = f[0] + ", " + f[1]; }
        }
        return best;
    }

    static double miles(double a, double b, double c, double d) {
        double x = Math.toRadians(d - b) * Math.cos(Math.toRadians((a + c) / 2)), y = Math.toRadians(c - a);
        return Math.sqrt(x * x + y * y) * 3958.8;
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override public void onProviderEnabled(String provider) { onChange.run(); }
    @Override public void onProviderDisabled(String provider) { onChange.run(); }
}
