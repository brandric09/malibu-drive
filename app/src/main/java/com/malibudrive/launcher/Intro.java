package com.malibudrive.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.io.IOException;

/**
 * The short, silent start-up clip. It shows once after the car starts, over the finished home screen,
 * and always leaves: at its end, on a touch, on any error, or after a few seconds.
 */
final class Intro extends FrameLayout implements TextureView.SurfaceTextureListener {
    private static final long LONGEST = 6000, LONGEST_WAIT = 10_000, ASLEEP = 60_000;
    private static boolean checked;
    private static long offSince;
    private static long wokeAt = -1;
    /** Time spent fully asleep since the radio booted; it grows only while the car is off. */
    private static long slept = -1;
    private static boolean showing;
    private static Runnable after;

    /** Runs now, or as soon as the clip has left the screen. */
    static void then(Runnable r) { if (showing) after = r; else r.run(); }
    static boolean showing() { return showing; }
    private MediaPlayer player;
    private final TextureView screen;
    private boolean leaving, again;
    private final Runnable tooLong = () -> leave(true);

    /** The radio's screen went off or came on; a short dark moment is not a new start of the car. */
    static void screen(boolean on) {
        long now = SystemClock.elapsedRealtime();
        if (!on) offSince = now;
        else if (offSince > 0) { if (now - offSince > ASLEEP) wokeAt = now; offSince = 0; }
    }

    /** True once per start of the car. */
    static boolean due(Activity a, SharedPreferences prefs) {
        long asleep = SystemClock.elapsedRealtime() - SystemClock.uptimeMillis();
        boolean woke = wokeAt >= 0 && SystemClock.elapsedRealtime() - wokeAt < 20_000
                || slept >= 0 && asleep - slept > ASLEEP;
        int boot = Settings.Global.getInt(a.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        // Many radios only sleep while the car is off, and close the launcher meanwhile. The sleep
        // measured before that is on record, so waking still counts as a start.
        if (slept < 0 && boot == prefs.getInt("intro_boot", -1)) {
            long before = prefs.getLong("intro_slept", -1);
            woke |= before >= 0 && asleep - before > ASLEEP;
        }
        if (slept < 0 || asleep - slept > 1000) prefs.edit().putLong("intro_slept", asleep).apply();
        slept = asleep;
        wokeAt = -1;
        boolean started = !checked && boot != prefs.getInt("intro_boot", -1);
        checked = true;
        if (started) prefs.edit().putInt("intro_boot", boot).apply();
        return (woke || started) && prefs.getBoolean("intro", true);
    }

    /** Laid over the whole window, so a press of Home underneath does not cut it short. */
    static void play(Activity a) {
        if (showing) return;
        try (AssetFileDescriptor clip = a.getAssets().openFd("intro.mp4")) {
            if (clip.getLength() < 1000) return;
        } catch (IOException missing) { return; }
        showing = true;
        ((ViewGroup) a.getWindow().getDecorView()).addView(new Intro(a), new FrameLayout.LayoutParams(-1, -1));
    }

    private Intro(Activity a) {
        super(a);
        setBackgroundColor(Color.BLACK);
        setContentDescription("Start-up animation. Touch to skip.");
        screen = new TextureView(a);
        screen.setSurfaceTextureListener(this);
        addView(screen, new LayoutParams(-1, -1));
        setOnClickListener(v -> leave(true));
        postDelayed(tooLong, LONGEST_WAIT);   // a radio that has just started is slow to open a video
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        if (leaving || player != null) return;
        Surface surface = new Surface(t);
        try (AssetFileDescriptor clip = getContext().getAssets().openFd("intro.mp4")) {
            player = new MediaPlayer();
            player.setDataSource(clip.getFileDescriptor(), clip.getStartOffset(), clip.getLength());
            player.setSurface(surface);
            player.setOnPreparedListener(p -> { p.start(); removeCallbacks(tooLong); postDelayed(tooLong, LONGEST); });
            player.setOnCompletionListener(p -> leave(true));
            player.setOnErrorListener((p, what, more) -> {
                // Right after starting, the radio's video part may not be ready. One more try.
                if (again || leaving) { leave(false); return true; }
                again = true;
                p.release();
                player = null;
                postDelayed(() -> { if (!leaving && t == screen.getSurfaceTexture()) onSurfaceTextureAvailable(t, w, h); else leave(false); }, 1500);
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException e) { leave(false); }
        finally { surface.release(); }
    }

    void leave(boolean fade) {
        if (leaving) return;
        leaving = true;
        setClickable(false);
        animate().alpha(0).setDuration(fade ? 350 : 0).withEndAction(() -> {
            if (getParent() != null) ((ViewGroup) getParent()).removeView(this);
        });
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        leaving = true;
        if (player != null) player.release();
        player = null;
        showing = false;
        Runnable next = after;
        after = null;
        if (next != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(next);
    }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}
}
