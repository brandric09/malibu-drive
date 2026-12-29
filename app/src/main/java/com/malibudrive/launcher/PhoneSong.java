package com.malibudrive.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.TimeUnit;

/**
 * Gets the picture of the playing song from the small helper app on the owner's phone, over Bluetooth.
 * Android Auto often leaves it out, and without a hotspot the radio cannot look it up. The radio only
 * listens: it sends nothing, and talks to nothing but that helper.
 */
final class PhoneSong extends Thread {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile String status = "not checked yet";
    private static String title = "", shownTitle = "";
    private static Bitmap picture;

    private final Context context;
    private final Runnable onSong;
    private volatile boolean closed, wanted, looking;
    private volatile BluetoothSocket socket;

    PhoneSong(Context context, Runnable onSong) {
        super("malibu-phone-song");
        setDaemon(true);
        this.context = context.getApplicationContext();
        this.onSong = onSong;
    }

    static String status() { return status; }

    private static void say(String now) {
        if (now.equals(status)) return;
        status = now;
        android.util.Log.i("MalibuSong", now);
    }

    /** The picture of this song, when the phone sent it. */
    static Bitmap picture(String song) {
        return picture != null && song != null && (Covers.sameSong(title, song, true) || Covers.sameSong(shownTitle, song, true)) ? picture : null;
    }

    /** wanted: Android Auto is on. looking: the home screen is in front, so searching is worth it. */
    void want(boolean wanted, boolean looking) {
        boolean wake = wanted && looking && !(this.wanted && this.looking);
        this.wanted = wanted;
        this.looking = looking;
        if (!wanted) hangUp();
        if (wake) synchronized (this) { notifyAll(); }
    }

    void close() { closed = true; hangUp(); interrupt(); }

    private void hangUp() {
        BluetoothSocket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }

    private synchronized void rest(long ms) throws InterruptedException { wait(ms); }

    @Override public void run() {
        int misses = 0;
        while (!closed) try {
            if (!wanted || !looking) { rest(60_000); continue; }
            BluetoothAdapter radio = BluetoothAdapter.getDefaultAdapter();
            if (radio == null) { say("this radio gives apps no Bluetooth"); rest(300_000); continue; }
            if (!radio.isEnabled()) { say("Bluetooth is off on the radio"); rest(15_000); continue; }
            BluetoothSocket s = nearby(radio);
            if (s == null && !closed && wanted) s = paired(radio);
            if (s == null) {
                if (!status.startsWith("this radio")) say("helper not found");
                rest(Math.min(120_000, 6_000L << Math.min(5, misses++)));
                continue;
            }
            misses = 0;
            listen(s);
            rest(2_000);
        } catch (InterruptedException e) { /* closed, or asked again */ }
        catch (SecurityException e) { say("the radio does not allow it"); pause(); }
        catch (RuntimeException e) { say("Bluetooth trouble: " + e.getClass().getSimpleName()); pause(); }
    }

    private void pause() { try { rest(60_000); } catch (InterruptedException e) { /* closed */ } }

    /** Finds the helper by what it announces. No pairing needed. */
    private BluetoothSocket nearby(BluetoothAdapter radio) throws InterruptedException {
        BluetoothLeScanner scanner = Build.VERSION.SDK_INT >= 29 ? radio.getBluetoothLeScanner() : null;
        if (scanner == null) return null;
        SynchronousQueue<ScanResult> found = new SynchronousQueue<>();
        ParcelUuid id = new ParcelUuid(SongWire.ID);
        ScanCallback seen = new ScanCallback() {
            @Override public void onScanResult(int type, ScanResult r) {
                ScanRecord record = r.getScanRecord();
                byte[] said = record == null ? null : record.getServiceData(id);
                if (said != null && said.length >= 3 && said[0] == SongWire.VERSION) found.offer(r);
            }
            @Override public void onScanFailed(int error) { say("Bluetooth search failed (" + error + ")"); }
        };
        ScanResult r;
        scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), seen);
        try { r = found.poll(12, TimeUnit.SECONDS); }
        finally { try { scanner.stopScan(seen); } catch (RuntimeException e) { /* Bluetooth went off */ } }
        if (r == null) return null;
        byte[] said = r.getScanRecord().getServiceData(id);
        try {
            BluetoothSocket s = r.getDevice().createInsecureL2capChannel((said[1] & 255) << 8 | said[2] & 255);
            return open(s);
        } catch (IOException e) { say("helper found, but no connection"); return null; }
    }

    /** The other way, for a phone that is paired with this radio. */
    private BluetoothSocket paired(BluetoothAdapter radio) {
        for (BluetoothDevice d : radio.getBondedDevices()) {
            BluetoothClass kind = d.getBluetoothClass();
            if (closed || !wanted) return null;
            if (kind == null || kind.getMajorDeviceClass() != BluetoothClass.Device.Major.PHONE) continue;
            try { return open(d.createInsecureRfcommSocketToServiceRecord(SongWire.ID)); }
            catch (IOException e) { /* a phone without the helper */ }
        }
        return null;
    }

    private BluetoothSocket open(BluetoothSocket s) throws IOException {
        socket = s;
        try { s.connect(); return s; }
        catch (IOException e) { socket = null; try { s.close(); } catch (IOException ignored) {} throw e; }
    }

    private void listen(BluetoothSocket s) {
        say("connected");
        try (BluetoothSocket open = s; DataInputStream in = new DataInputStream(new BufferedInputStream(open.getInputStream(), 16 * 1024))) {
            while (!closed && wanted) take(SongWire.read(in));
        } catch (IOException e) { /* the phone left */ }
        finally { socket = null; say("helper went away"); }
    }

    private void take(SongWire song) {
        if (song == null) return;
        Bitmap b = song.picture.length == 0 ? null : BitmapFactory.decodeByteArray(song.picture, 0, song.picture.length);
        say(b == null ? "connected, no picture for this song" : "connected, picture " + b.getWidth() + " x " + b.getHeight());
        MAIN.post(() -> {
            title = song.title; shownTitle = song.shownTitle; picture = b;
            if (b != null) {
                Covers.keep(context, title, song.artist, b);
                if (!shownTitle.isEmpty() && !shownTitle.equals(title)) Covers.keep(context, shownTitle, song.artist, b);
            }
            onSong.run();
        });
    }
}
