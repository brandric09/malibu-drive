package com.malibudrive.launcher;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.view.Surface;
import android.view.TextureView;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;

/**
 * Plays the phone's live Android Auto map inside the map card. Open Headunit offers it as a second
 * screen on this same radio, so this only ever connects to 127.0.0.1. Runs only while the home
 * screen is in front.
 */
final class LiveMap extends TextureView implements TextureView.SurfaceTextureListener {
    static final int PORT = 5000;
    private static final int RETRY_MS = 3000;

    private final Runnable onChange;
    private Player player;
    private boolean allowed, live;
    private static boolean softwareDecoder;   // chosen for good once the hardware one fails
    private volatile String status = "";
    private int videoWidth = 800, videoHeight = 480;

    LiveMap(Context context, Runnable onChange) {
        super(context);
        this.onChange = onChange;
        setOpaque(false);
        setAlpha(0.01f);   // some radios paint an empty video surface black
        setSurfaceTextureListener(this);
    }

    boolean isLive() { return live; }

    /** Why there is no map yet, in plain words. */
    String status() { return status; }

    /** On while the launcher is in front; off frees the video decoder for Android Auto itself. */
    void setAllowed(boolean on) { allowed = on; update(); }

    private void update() {
        boolean wanted = allowed && isAvailable();
        if (wanted && player == null) {
            player = new Player(getSurfaceTexture());
            player.start();
        } else if (!wanted && player != null) {
            player.close();
            player = null;
            setLive(false);
        }
    }

    private void setLive(boolean now) {
        if (live == now) return;
        live = now;
        setAlpha(now ? 1f : 0.01f);
        onChange.run();
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) { fit(); update(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) { fit(); }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) {
        if (player != null) { player.close(); player = null; }
        live = false;
        return true;
    }

    /**
     * Fills the card. The phone draws its directions right to the edges, so a little stretch, too
     * little to notice, comes before trimming anything.
     */
    private void fit() {
        if (getWidth() == 0 || getHeight() == 0) return;
        float card = (float) getWidth() / getHeight(), video = (float) videoWidth / videoHeight;
        Matrix m = new Matrix();
        float over = card > video ? card / video : video / card, trim = Math.max(1, over / 1.09f);
        // The view already stretches the picture to its own shape; only the trimmed part is scaled up.
        m.setScale(card > video ? 1 : trim, card > video ? trim : 1, getWidth() / 2f, getHeight() / 2f);
        setTransform(m);
    }

    private final class Player extends Thread implements H264Splitter.Sink {
        private final Surface surface;
        private volatile boolean closed;
        private volatile Socket socket;
        private MediaCodec codec;
        private boolean shown;
        private long frames, received;

        private void say(String now) {
            if (now.equals(status)) return;
            status = now;
            post(() -> { if (player == this) onChange.run(); });
        }

        Player(SurfaceTexture texture) { super("malibu-live-map"); setDaemon(true); surface = new Surface(texture); }

        void close() {
            closed = true;
            Socket s = socket;
            if (s != null) try { s.close(); } catch (IOException ignored) {}
            interrupt();
        }

        @Override public void run() {
            while (!closed) {
                try { play(); }
                catch (java.net.ConnectException e) { say("No live map from the phone yet"); }
                catch (Exception e) { if (!closed && received > 0) say("Map stopped: " + e.getClass().getSimpleName()); }
                finally { release(); }
                if (shown) { shown = false; post(() -> { if (player == this) setLive(false); }); }
                if (!closed) try { sleep(RETRY_MS); } catch (InterruptedException e) { break; }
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
                say("Map: waiting for your phone");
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
                    if (codec == null && android.os.SystemClock.elapsedRealtime() - began > 9000) return;
                    if (!shown && frames > 90) {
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
                for (int tries = 0; tries < 20 && !closed; tries++) {
                    int i = codec.dequeueInputBuffer(20000);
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
                    if (w > 0 && h > 0) post(() -> { videoWidth = w; videoHeight = h; fit(); });
                } else if (i >= 0) {
                    codec.releaseOutputBuffer(i, true);
                    if (!shown) { shown = true; post(() -> { if (player == this) setLive(true); }); }
                }
            }
        }

        private void release() {
            socket = null;
            if (codec == null) return;
            try { codec.stop(); } catch (IllegalStateException ignored) {}
            codec.release();
            codec = null;
        }
    }
}
