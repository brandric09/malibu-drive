package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;

/**
 * Plays the phone's live Android Auto map inside the map card. Open Headunit offers it as a second
 * screen on this same radio, so this only ever connects to 127.0.0.1.
 *
 * Joining the stream again costs seconds: the phone sends a full picture only when asked, and Open
 * Headunit asks at most every five seconds. So the map keeps running for a short while when the home
 * screen is left, and the last picture stays on the card while it joins again.
 */
final class LiveMap extends FrameLayout implements TextureView.SurfaceTextureListener {
    static final int PORT = 5000;
    /** How long the map keeps running while another screen is in front. */
    static final int HOLD_MS = 45_000;
    /** An older picture than this would show the car in the wrong place. */
    static final int STILL_MS = 15_000;

    /** Not the view's own queue: that one waits while the map is off the screen. */
    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable onChange;
    private final TextureView view;
    private final ImageView still;
    private Player player;
    private boolean allowed, live;
    private boolean standIn;                  // the last picture is on the card in place of the map
    private long pictureAt;                   // when it was taken
    private Thread last;                      // the player before this one
    private SurfaceTexture kept;              // outlives the screen it was made for
    private volatile boolean drawing;         // only a map on screen may draw, or the decoder gets stuck
    private static boolean softwareDecoder;   // chosen for good once the hardware one fails
    private volatile String status = "";
    private int videoWidth = 800, videoHeight = 480;

    private final Runnable letGo = () -> { if (!onScreen()) stop(); };
    private final Runnable stillOver = this::dropStill;
    private boolean arriving;                 // pictures come, but none worth showing yet
    private final Runnable showAnyway = () -> setLive(true);

    LiveMap(Context context, Runnable onChange) {
        super(context);
        this.onChange = onChange;
        still = new ImageView(context);
        still.setScaleType(ImageView.ScaleType.FIT_XY);
        still.setVisibility(GONE);
        addView(still, new LayoutParams(-1, -1));
        view = new TextureView(context);
        view.setOpaque(false);
        view.setAlpha(0.01f);   // some radios paint an empty video surface black
        view.setSurfaceTextureListener(this);
        addView(view, new LayoutParams(-1, -1));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    /** By day a little more colour and contrast, for a screen in the sun; the phone's own colours at night. */
    void day(boolean day) {
        if (!day) { view.setLayerPaint(null); still.setColorFilter(null); return; }
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(1.18f);
        m.postConcat(new ColorMatrix(new float[] {1.08f, 0, 0, 0, -9, 0, 1.08f, 0, 0, -9, 0, 0, 1.08f, 0, -9, 0, 0, 0, 1, 0}));
        ColorMatrixColorFilter lift = new ColorMatrixColorFilter(m);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(lift);
        view.setLayerPaint(p);
        still.setColorFilter(lift);
    }

    boolean isLive() { return live; }

    /** The map is moving, or its last picture stands in for the moment it takes to join again. */
    boolean showing() { return live || waiting(); }

    /** The last picture is on the card and new ones are on their way. */
    boolean waiting() { return !live && standIn; }

    /** Why there is no map yet, in plain words. */
    String status() { return status; }

    String size() { return videoWidth + " x " + videoHeight; }

    /** The home screen is in front again. */
    void back() { allowed = true; update(); }

    /** Another app is in front. With hold false the video decoder is freed at once for Android Auto. */
    void away(boolean hold) {
        leaving();
        allowed = false;
        if (hold) update(); else stop();
    }

    /** Called just before the home screen is replaced or covered, while the picture can still be read. */
    void leaving() {
        if (!live || !drawing) return;
        keepPicture();
        drawing = false;
    }

    /** For good: the launcher closes. */
    void close() {
        allowed = false;
        onChange = () -> {};
        stop();
        dropStill();
        if (kept != null && !view.isAvailable()) kept.release();
        kept = null;
    }

    /** Only the state of the link, for finding faults with a cable; nothing about the drive. */
    private static void log(String what) { android.util.Log.i("MalibuMap", what); }

    private boolean onScreen() { return allowed && isAttachedToWindow(); }

    private void update() {
        main.removeCallbacks(letGo);
        boolean now = onScreen() && view.isAvailable();
        drawing = now;
        if (now && player == null) {
            player = new Player(kept, last);
            last = player;
            player.start();
        }
        if (!now && player != null) main.postDelayed(letGo, HOLD_MS);
    }

    private void stop() {
        main.removeCallbacks(letGo);
        drawing = false;
        if (player != null) player.close();
        player = null;
        setLive(false);
    }

    /** The first pictures can be plain black. Until a real one is there, the last map stays on the card. */
    private void arrived() {
        if (live) return;
        arriving = true;
        main.removeCallbacks(showAnyway);
        main.postDelayed(showAnyway, 2500);
    }

    private void setLive(boolean now) {
        arriving = false;
        main.removeCallbacks(showAnyway);
        if (live == now) return;
        if (!now && drawing) keepPicture();
        live = now;
        main.removeCallbacks(stillOver);
        // Under a moving map it stays as the background, for the blink in which a new screen has no picture yet.
        long left = still.getDrawable() == null ? 0 : STILL_MS - (SystemClock.elapsedRealtime() - pictureAt);
        standIn = !now && left > 0;
        if (!now) main.postDelayed(stillOver, Math.max(0, left));
        view.animate().cancel();
        if (now) view.animate().alpha(1f).setDuration(180); else view.setAlpha(0.01f);
        onChange.run();
    }

    private void keepPicture() {
        Bitmap b = null;
        try { if (view.isAvailable() && view.getWidth() > 0) b = view.getBitmap(); }
        catch (RuntimeException | OutOfMemoryError e) { /* the card goes back to normal instead */ }
        if (b == null) return;
        pictureAt = SystemClock.elapsedRealtime();
        still.setImageBitmap(b);
        still.setVisibility(VISIBLE);
    }

    private void dropStill() {
        main.removeCallbacks(stillOver);
        if (live) return;
        if (still.getDrawable() == null) return;
        standIn = false;
        still.setImageDrawable(null);
        still.setVisibility(GONE);
        onChange.run();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); update(); }

    /** Runs after the picture view itself was taken off, so the kept surface can go straight back in. */
    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        drawing = false;
        if (player != null) main.postDelayed(letGo, HOLD_MS);
        if (kept != null && view.getSurfaceTexture() != kept) view.setSurfaceTexture(kept);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        if (kept == null) kept = t; else if (t != kept) view.setSurfaceTexture(kept);
        fit();
        update();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) { fit(); }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {
        if (!arriving || live) return;
        Bitmap small = null;
        try { small = view.getBitmap(64, 36); } catch (RuntimeException | OutOfMemoryError e) { /* shown after a moment anyway */ }
        if (small == null) return;
        boolean real = !Covers.blank(small);
        small.recycle();
        if (real) setLive(true);
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
        drawing = false;
        return t != kept;   // the kept one is used again on the next home screen
    }

    /**
     * Fills the card. The phone draws its directions right to the edges, so a little stretch, too
     * little to notice, comes before trimming anything.
     */
    private void fit() {
        int w = view.getWidth(), h = view.getHeight();
        if (w == 0 || h == 0) return;
        float card = (float) w / h, video = (float) videoWidth / videoHeight;
        Matrix m = new Matrix();
        float over = card > video ? card / video : video / card, trim = Math.max(1, over / 1.13f);
        // The view already stretches the picture to its own shape; only the trimmed part is scaled up.
        float x = card > video ? 1 : trim, y = card > video ? trim : 1;
        m.setScale(x, y, w / 2f, h / 2f);
        view.setTransform(m);
        // The kept picture is the whole frame, so it is trimmed the same way.
        still.setScaleX(x);
        still.setScaleY(y);
    }

    private final class Player extends Thread implements H264Splitter.Sink {
        private final Surface surface;
        private volatile boolean closed;
        private volatile Socket socket;
        private MediaCodec codec;
        private boolean shown, decoded;
        private int held = -1;          // newest finished picture, not drawn yet
        private int joins;
        private long frames, received;

        private void say(String now) {
            if (now.equals(status)) return;
            status = now;
            main.post(() -> { if (player == this) onChange.run(); });
        }

        private Thread before;

        Player(SurfaceTexture texture, Thread before) {
            super("malibu-live-map");
            setDaemon(true);
            surface = new Surface(texture);
            this.before = before;
        }

        void close() {
            closed = true;
            Socket s = socket;
            if (s != null) try { s.close(); } catch (IOException ignored) {}
            interrupt();
        }

        @Override public void run() {
            // Two decoders cannot draw on one surface, so the last one goes first.
            if (before != null) try { before.join(2000); } catch (InterruptedException e) { /* closed again */ }
            before = null;
            while (!closed) {
                int wait = 3000;
                try { play(); wait = 300; }
                catch (java.net.ConnectException e) {
                    say("No live map from the phone yet");
                    if (joins == 0) main.post(() -> { if (player == this) dropStill(); });
                }
                catch (Exception e) { if (!closed && received > 0) say("Map stopped: " + e.getClass().getSimpleName()); wait = 1000; }
                finally { log("ended after " + received + " bytes, " + frames + " pictures"); release(); log("released"); }
                if (shown) { shown = false; joins = 0; main.post(() -> { if (player == this) setLive(false); }); }
                if (!closed) try { sleep(wait); } catch (InterruptedException e) { break; }
            }
            surface.release();
        }

        private void play() throws IOException {
            try (Socket s = new Socket()) {
                socket = s;
                s.connect(new InetSocketAddress("127.0.0.1", PORT), 1000);
                // Any non-web greeting asks for the plain stream without the server's one second wait.
                s.getOutputStream().write("MALIBU\n".getBytes("US-ASCII"));
                s.setSoTimeout(60);
                InputStream in = s.getInputStream();
                H264Splitter splitter = new H264Splitter(this);
                byte[] chunk = new byte[64 * 1024];
                long began = android.os.SystemClock.elapsedRealtime();
                received = 0;
                log("joined");
                say("Map: waiting for your phone");
                // Too soon after the last one, Open Headunit skips the request. Later ones get more time.
                int patience = joins++ < 2 ? 5500 : 9000;
                while (!closed) {
                    try {
                        int n = in.read(chunk);
                        if (n < 0) return;
                        received += n;
                        if (!shown) say("Map: loading " + received / 1024 + " KB");
                        splitter.feed(chunk, n);
                    } catch (SocketTimeoutException quiet) { splitter.flush(); }
                    drain();
                    // The phone sends a full picture only when asked, and joining again is how to ask.
                    if (codec == null && android.os.SystemClock.elapsedRealtime() - began > patience) return;
                    if (!decoded && frames > 90) {
                        softwareDecoder = true;
                        throw new IllegalStateException("no picture came out");
                    }
                }
            }
        }

        @Override public void picture(byte[] data, int length, boolean key) {
            try {
                if (codec == null) {
                    if (!key) return;
                    MediaFormat format = MediaFormat.createVideoFormat("video/avc", 800, 480);
                    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1024 * 1024);
                    try {
                        codec = softwareDecoder ? MediaCodec.createByCodecName("OMX.google.h264.decoder")
                                : MediaCodec.createDecoderByType("video/avc");
                        codec.configure(format, surface, null, 0);
                        codec.start();
                    } catch (IOException | RuntimeException e) {
                        softwareDecoder = !softwareDecoder;   // busy or missing: use the other one next time
                        throw e;
                    }
                    frames = 0;
                }
                for (int tries = 0; tries < 100 && !closed; tries++) {
                    int i = codec.dequeueInputBuffer(4000);
                    if (i >= 0) {
                        ByteBuffer in = codec.getInputBuffer(i);
                        in.clear();
                        if (length > in.capacity()) { codec.queueInputBuffer(i, 0, 0, 0, 0); return; }
                        in.put(data, 0, length);
                        codec.queueInputBuffer(i, 0, length, frames++ * 33333, 0);
                        return;
                    }
                    drain();
                }
            } catch (IOException e) { throw new IllegalStateException(e); }
        }

        private void drain() {
            if (codec == null) return;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int i;
            while ((i = codec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    boolean crop = f.containsKey("crop-right") && f.containsKey("crop-bottom");
                    int w = crop ? f.getInteger("crop-right") - f.getInteger("crop-left") + 1 : f.getInteger(MediaFormat.KEY_WIDTH);
                    int h = crop ? f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1 : f.getInteger(MediaFormat.KEY_HEIGHT);
                    if (w > 0 && h > 0) main.post(() -> { videoWidth = w; videoHeight = h; fit(); });
                } else if (i >= 0) {
                    decoded = true;
                    if (held >= 0) codec.releaseOutputBuffer(held, false);
                    held = i;
                }
            }
            // Only the newest is drawn: after a busy moment the map jumps ahead instead of running late.
            if (held < 0 || !drawing) return;
            int newest = held;
            held = -1;
            codec.releaseOutputBuffer(newest, true);
            if (!shown) { shown = true; main.post(() -> { if (player == this) arrived(); }); }
        }

        private void release() {
            socket = null;
            held = -1;
            decoded = false;
            frames = 0;   // counted again for the next join, or it would give up at once
            if (codec == null) return;
            try { codec.stop(); } catch (IllegalStateException ignored) {}
            codec.release();
            codec = null;
        }
    }
}
