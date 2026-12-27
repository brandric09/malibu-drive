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
 * Apple's and Deezer's free music search. A picture is used only when both names match: none beats a wrong one.
 */
final class Covers {
    private static final ExecutorService WORK = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> READY = new LruCache<>(10);
    /** When a song may be looked up again. */
    private static final Map<String, Long> WAIT = new HashMap<>();
    private static volatile String latest = "";
    private static int misses;   // in a row without internet: ask less and less often

    /** The cover if it is at hand; otherwise looks for it and runs onFound when it arrives. */
    static Bitmap get(Context context, String title, String artist, Runnable onFound) {
        if (title == null || artist == null || clean(title).isEmpty() || clean(artist).isEmpty()) return null;
        String key = clean(title) + "|" + clean(artist);
        Bitmap ready = READY.get(key);
        if (ready != null) return ready;
        long now = SystemClock.elapsedRealtime();
        Long wait = WAIT.get(key);
        if (wait != null && now < wait) return null;
        WAIT.put(key, now + 30_000);
        latest = key;
        new Search(context, key, title, artist, onFound).start();
        return null;
    }

    /** Asks two free music services at once; the first picture that fits wins. */
    private static final class Search {
        final File folder, saved;
        final String key, title, artist;
        final Runnable onFound;
        int open = 2;
        volatile boolean done;
        boolean trouble;

        Search(Context context, String key, String title, String artist, Runnable onFound) {
            folder = new File(context.getCacheDir(), "covers");
            saved = new File(folder, Integer.toHexString(key.hashCode()) + key.length() + ".jpg");
            this.key = key; this.title = title; this.artist = artist; this.onFound = onFound;
        }

        void start() {
            WORK.execute(() -> {
                Bitmap kept = saved.isFile() ? BitmapFactory.decodeFile(saved.getPath()) : null;
                if (kept != null) { MAIN.post(() -> finish(kept, false)); return; }
                WORK.execute(() -> ask(true));
                ask(false);
            });
        }

        private void ask(boolean second) {
            // The driver has skipped on: the newest song goes first.
            if (!key.equals(latest)) { MAIN.post(() -> finish(null, true)); return; }
            Bitmap found = null;
            boolean failed = false;
            try {
                String words = URLEncoder.encode(words(title, artist), "UTF-8");
                String reply = new String(Net.get(second ? "https://api.deezer.com/search?limit=8&q=" + words
                        : "https://itunes.apple.com/search?media=music&entity=song&country=US&limit=8&term=" + words, 512 * 1024), "UTF-8");
                String address = second ? pickDeezer(reply, title, artist) : pick(reply, title, artist);
                if (address != null && !done) {
                    byte[] picture = Net.get(address, 2 * 1024 * 1024);
                    found = BitmapFactory.decodeByteArray(picture, 0, picture.length);
                    if (found != null) save(folder, saved, picture);
                }
            } catch (IOException | JSONException e) { failed = true; }
            Bitmap cover = found;
            boolean lost = failed;
            MAIN.post(() -> finish(cover, lost));
        }

        private void finish(Bitmap cover, boolean failed) {
            open--;
            trouble |= failed;
            if (done) return;
            if (cover != null) { done = true; misses = 0; READY.put(key, cover); onFound.run(); }
            // Both know no such song: do not ask again. No internet: soon.
            else if (open == 0) WAIT.put(key, trouble ? SystemClock.elapsedRealtime() + Math.min(60_000, 6_000L << Math.min(4, misses++)) : Long.MAX_VALUE);
        }
    }

    static String pickDeezer(String reply, String title, String artist) throws JSONException {
        JSONArray results = new JSONObject(reply).optJSONArray("data");
        for (int pass = 0; results != null && pass < 2; pass++) for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i), who = r.optJSONObject("artist"), album = r.optJSONObject("album");
            String art = album == null ? "" : album.optString("cover_big");
            if (who == null || !art.startsWith("https://")) continue;
            if (pass == 0 && !r.optString("title").trim().equalsIgnoreCase(title.trim())) continue;
            if (clean(r.optString("title")).equals(clean(title)) && sameArtist(who.optString("name"), artist)) return art;
        }
        return null;
    }

    private static boolean sameArtist(String one, String other) {
        String a = clean(one), b = clean(other);
        return !a.isEmpty() && !b.isEmpty() && ((" " + a + " ").contains(" " + b + " ") || (" " + b + " ").contains(" " + a + " "));
    }

    /** Tells one picture from another, without keeping either. */
    static int mark(Bitmap b) {
        if (b == null) return 0;
        int sum = b.getWidth() * 31 + b.getHeight();
        try { for (int x = 1; x < 8; x++) for (int y = 1; y < 8; y++) sum = sum * 31 + b.getPixel(b.getWidth() * x / 8, b.getHeight() * y / 8); }
        catch (IllegalStateException unreadable) { return sum; }
        return sum == 0 ? 1 : sum;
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
        if (b.getConfig() == Bitmap.Config.HARDWARE) return false;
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
        String song = clean(title);
        // The very same version first, then the song under its plain name.
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < results.length(); i++) {
            JSONObject r = results.getJSONObject(i);
            String art = r.optString("artworkUrl100");
            if (pass == 0 && !r.optString("trackName").trim().equalsIgnoreCase(title.trim())) continue;
            if (!clean(r.optString("trackName")).equals(song) || art.isEmpty() || !sameArtist(r.optString("artistName"), artist)) continue;
            return art.replace("100x100bb", "400x400bb");
        }
        return null;
    }

    /** What to search for: a long list of guests finds nothing, so only the first artist. */
    static String words(String title, String artist) {
        String song = title.replaceAll("(?i)\\s*[(\\[](feat|ft|with)\\b[^)\\]]*[)\\]]", " ").replaceAll("[()\\[\\]]", " ");
        return (song + " " + artist.split("(?i),|\\s&\\s|\\sfeat|\\sft\\.|\\sx\\s")[0]).trim().replaceAll("\\s+", " ");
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
