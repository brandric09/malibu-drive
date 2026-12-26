package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds a song's cover when the phone does not send one. Only the song and artist name go to
 * Apple's free music search. A picture is used only when both names match: none beats a wrong one.
 */
final class Covers {
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> READY = new LruCache<>(4);
    /** When a song may be looked up again. */
    private static final Map<String, Long> WAIT = new HashMap<>();

    /** The cover if it is at hand; otherwise looks for it and runs onFound when it arrives. */
    static Bitmap get(Context context, String title, String artist, Runnable onFound) {
        if (title == null || artist == null || clean(title).isEmpty() || clean(artist).isEmpty()) return null;
        String key = clean(title) + "|" + clean(artist);
        Bitmap ready = READY.get(key);
        if (ready != null) return ready;
        long now = SystemClock.elapsedRealtime();
        Long wait = WAIT.get(key);
        if (wait != null && now < wait) return null;
        WAIT.put(key, now + 60_000);
        File folder = new File(context.getCacheDir(), "covers");
        WORK.execute(() -> {
            Bitmap found = null;
            boolean none = false;
            try {
                File saved = new File(folder, Integer.toHexString(key.hashCode()) + key.length() + ".jpg");
                if (saved.isFile()) found = BitmapFactory.decodeFile(saved.getPath());
                if (found == null) {
                    String words = URLEncoder.encode(plain(title) + " " + artist, "UTF-8");
                    String reply = new String(Net.get("https://itunes.apple.com/search?media=music&entity=song&country=US&limit=15&term=" + words, 512 * 1024), "UTF-8");
                    String address = pick(reply, title, artist);
                    none = address == null;
                    if (address != null) {
                        byte[] picture = Net.get(address, 2 * 1024 * 1024);
                        found = BitmapFactory.decodeByteArray(picture, 0, picture.length);
                        if (found != null) save(folder, saved, picture);
                    }
                }
            } catch (IOException | JSONException e) { /* no internet; tried again in a minute */ }
            Bitmap cover = found;
            boolean noSuchSong = none;
            MAIN.post(() -> {
                if (noSuchSong) WAIT.put(key, Long.MAX_VALUE);
                if (cover == null) return;
                READY.put(key, cover);
                onFound.run();
            });
        });
        return null;
    }

    private static void save(File folder, File file, byte[] data) {
        File[] old = folder.listFiles();
        if (old != null && old.length > 300) for (File f : old) f.delete();
        folder.mkdirs();
        try (OutputStream out = new FileOutputStream(file)) { out.write(data); }
        catch (IOException e) { file.delete(); }
    }

    /** A plain, empty picture, which some phones send in place of a cover. */
    static boolean blank(Bitmap b) {
        if (b == null) return true;
        int low = 255, high = 0;
        for (int x = 1; x < 16; x++) for (int y = 1; y < 16; y++) {
            int p = b.getPixel(b.getWidth() * x / 16, b.getHeight() * y / 16);
            for (int part : new int[] {p >> 16 & 255, p >> 8 & 255, p & 255}) { low = Math.min(low, part); high = Math.max(high, part); }
            if ((p >>> 24) < 128) { low = Math.min(low, 0); high = Math.max(high, 0); }
        }
        return high - low < 24 || high < 40;
    }

    /** The picture address of the first result with the same song and artist, or null. */
    static String pick(String reply, String title, String artist) throws JSONException {
        JSONArray results = new JSONObject(reply).getJSONArray("results");
        String song = clean(title), by = clean(artist);
        // The very same version first, then the song under its plain name.
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String who = clean(r.optString("artistName")), art = r.optString("artworkUrl100");
            if (pass == 0 && !r.optString("trackName").trim().equalsIgnoreCase(title.trim())) continue;
            if (!clean(r.optString("trackName")).equals(song) || who.isEmpty() || art.isEmpty()) continue;
            if (!(" " + who + " ").contains(" " + by + " ") && !(" " + by + " ").contains(" " + who + " ")) continue;
            return art.replace("100x100bb", "600x600bb");
        }
        return null;
    }

    /** Without "(feat. ...)", "[Remastered]" and the like. */
    static String plain(String name) {
        return name.replaceAll("\\s*[(\\[][^)\\]]*[)\\]]", " ").replaceAll("(?i)\\s+(feat\\.?|ft\\.?|featuring)\\s.*", " ").trim();
    }

    static String clean(String name) {
        String p = plain(name);
        if (p.isEmpty()) p = name;
        return p.toLowerCase(Locale.US).replace("&", " and ").replace("'", "").replace("’", "")
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private Covers() {}
}
