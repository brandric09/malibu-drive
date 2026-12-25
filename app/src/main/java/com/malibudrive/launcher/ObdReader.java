package com.malibudrive.launcher;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in, one-shot, read-only emissions-code request over an ELM-compatible adapter. */
final class ObdReader {
    interface Callback { void complete(String response, String error); }
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean done = new AtomicBoolean(false);
    private volatile BluetoothSocket socket;

    void start(final BluetoothDevice device, final Callback callback) {
        main.postDelayed(() -> finish(callback, null, "Connection timed out. Check the adapter and try again."), 30000);
        Thread worker = new Thread(() -> {
            try {
                socket = device.createRfcommSocketToServiceRecord(SPP);
                if (done.get()) return;
                socket.connect();
                if (done.get()) return;
                InputStream input = socket.getInputStream();
                OutputStream output = socket.getOutputStream();
                // Adapter configuration and mode 03 are the only commands sent.
                String[] setup = {"ATZ", "ATE0", "ATL0", "ATS1", "ATH0", "ATSP0"};
                for (String command : setup) {
                    String result = command(input, output, command, 6000);
                    if (result.contains("?") || result.toUpperCase(Locale.US).contains("ERROR"))
                        throw new IOException("The adapter did not accept " + command + ".");
                }
                String response = command(input, output, "03", 10000);
                finish(callback, response, null);
            } catch (SecurityException e) {
                finish(callback, null, "Bluetooth permission is not available on this screen.");
            } catch (Exception e) {
                finish(callback, null, "Could not read the adapter: " + safeMessage(e));
            } finally { close(); }
        }, "malibu-obd-read");
        worker.setDaemon(true);
        worker.start();
    }

    void cancel() { done.set(true); close(); }

    private void finish(Callback callback, String response, String error) {
        if (!done.compareAndSet(false, true)) return;
        close();
        main.post(() -> callback.complete(response, error));
    }

    private void close() {
        BluetoothSocket current = socket;
        if (current != null) try { current.close(); } catch (IOException ignored) {}
    }

    private static String safeMessage(Exception e) {
        String s = e.getMessage();
        return (s == null || s.trim().isEmpty()) ? "connection failed" : s;
    }

    private String command(InputStream in, OutputStream out, String command, long timeout)
            throws IOException, InterruptedException {
        if (done.get()) throw new IOException("cancelled");
        out.write((command + "\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        long until = android.os.SystemClock.elapsedRealtime() + timeout;
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        while (android.os.SystemClock.elapsedRealtime() < until && !done.get()) {
            while (in.available() > 0) {
                int c = in.read();
                if (c < 0) throw new IOException("adapter disconnected");
                if (c == '>') return result.toString("US-ASCII");
                if (result.size() >= 8192) throw new IOException("adapter response was too long");
                result.write(c);
            }
            Thread.sleep(40);
        }
        throw new IOException("adapter did not respond to " + command);
    }
}
