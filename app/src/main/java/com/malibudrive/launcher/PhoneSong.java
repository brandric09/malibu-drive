package com.malibudrive.launcher;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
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
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.util.concurrent.CountDownLatch;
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
    private static String title = "", shownTitle = "", artist = "";
    private static volatile boolean live;
    private static Bitmap picture;

    private final Context context;
    private final Runnable onSong;
    private volatile boolean closed, wanted, looking;
    private volatile Closeable link;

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

    /** What the phone plays right now, by the helper's word; null when it is not connected. */
    static String song() { return live && !title.isEmpty() ? title : null; }
    static String by() { return artist; }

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
        Closeable s = link;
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
            InputStream in = nearby(radio);
            if (in == null && !closed && wanted) in = paired(radio);
            if (in == null) {
                if (!status.startsWith("this radio")) say("helper not found");
                rest(misses++ < 6 ? 2_000 : 15_000);   // the phone is in the car, so it is worth trying again soon
                continue;
            }
            misses = 0;
            listen(in);
            rest(500);
        } catch (InterruptedException e) { /* closed, or asked again */ }
        catch (SecurityException e) { say("the radio does not allow it"); pause(); }
        catch (RuntimeException e) { say("Bluetooth trouble: " + e.getClass().getSimpleName()); pause(); }
    }

    private void pause() { try { rest(60_000); } catch (InterruptedException e) { /* closed */ } }

    /** Finds the helper by what it announces. No pairing needed. */
    private InputStream nearby(BluetoothAdapter radio) throws InterruptedException {
        BluetoothLeScanner scanner = radio.getBluetoothLeScanner();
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
        // The straight channel came with Android 10. Radios often run something older than they claim.
        if (Build.VERSION.SDK_INT >= 29 && !android.util.Log.isLoggable("MalibuOldRadio", android.util.Log.DEBUG)) try {
            return open(r.getDevice().createInsecureL2capChannel((said[1] & 255) << 8 | said[2] & 255));
        } catch (IOException e) { /* the other line, then */ }
        Line line = new Line();
        link = line;
        if (line.open(r.getDevice())) return line.in;
        line.close();
        link = null;
        say("helper found, but no connection");
        return null;
    }

    /** The older kind of Bluetooth link: the helper sends small pieces, which are put together here. */
    private final class Line extends BluetoothGattCallback implements Closeable {
        final PipedInputStream in = new PipedInputStream(512 * 1024);
        private final PipedOutputStream pieces = new PipedOutputStream();
        private final CountDownLatch ready = new CountDownLatch(1);
        private volatile boolean works;
        private volatile BluetoothGatt gatt;

        boolean open(BluetoothDevice phone) throws InterruptedException {
            try { pieces.connect(in); } catch (IOException e) { return false; }
            gatt = phone.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE);
            return gatt != null && ready.await(20, TimeUnit.SECONDS) && works;
        }

        @Override public void onConnectionStateChange(BluetoothGatt g, int result, int state) {
            if (state == BluetoothProfile.STATE_CONNECTED && result == BluetoothGatt.GATT_SUCCESS) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);
                if (!g.requestMtu(517)) g.discoverServices();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) end();
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int result) { g.discoverServices(); }
        @Override public void onServicesDiscovered(BluetoothGatt g, int result) {
            BluetoothGattService service = g.getService(SongWire.ID);
            BluetoothGattCharacteristic c = service == null ? null : service.getCharacteristic(SongWire.LINE);
            BluetoothGattDescriptor on = c == null ? null : c.getDescriptor(SongWire.SWITCH);
            if (on == null || !g.setCharacteristicNotification(c, true)) { end(); return; }
            on.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
            if (!g.writeDescriptor(on)) end();
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int result) {
            works = result == BluetoothGatt.GATT_SUCCESS;
            ready.countDown();
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] piece = c.getValue();
            try { if (piece != null) { pieces.write(piece); pieces.flush(); } } catch (IOException e) { /* nobody reads any more */ }
        }
        private void end() { works = false; ready.countDown(); try { pieces.close(); } catch (IOException e) { /* never opened */ } }
        @Override public void close() {
            end();
            BluetoothGatt g = gatt;
            gatt = null;
            if (g != null) try { g.disconnect(); g.close(); } catch (RuntimeException e) { /* Bluetooth went off */ }
        }
    }

    /** The other way, for a phone that is paired with this radio. */
    private InputStream paired(BluetoothAdapter radio) {
        for (BluetoothDevice d : radio.getBondedDevices()) {
            BluetoothClass kind = d.getBluetoothClass();
            if (closed || !wanted) return null;
            if (kind == null || kind.getMajorDeviceClass() != BluetoothClass.Device.Major.PHONE) continue;
            try { return open(d.createInsecureRfcommSocketToServiceRecord(SongWire.ID)); }
            catch (IOException e) { /* a phone without the helper */ }
        }
        return null;
    }

    private InputStream open(BluetoothSocket s) throws IOException {
        link = s;
        try { s.connect(); return s.getInputStream(); }
        catch (IOException e) { link = null; try { s.close(); } catch (IOException ignored) {} throw e; }
    }

    private volatile long heard;
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (link == null || closed) return;
            if (android.os.SystemClock.elapsedRealtime() - heard > 26_000) { hangUp(); return; }
            MAIN.postDelayed(this, 5_000);
        }
    };

    private void listen(InputStream from) {
        heard = android.os.SystemClock.elapsedRealtime();
        MAIN.removeCallbacks(watch);
        MAIN.postDelayed(watch, 5_000);
        say("connected");
        Closeable open = link;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(from, 16 * 1024))) {
            while (!closed && wanted) {
                SongWire next = SongWire.read(in);
                heard = android.os.SystemClock.elapsedRealtime();
                take(next);
            }
        } catch (IOException e) { /* the phone left */ }
        finally {
            link = null;
            live = false;
            if (open != null) try { open.close(); } catch (IOException e) { /* gone already */ }
            say("helper went away");
            MAIN.post(onSong);
        }
    }

    private void take(SongWire song) {
        if (song == null) return;
        Bitmap b = song.picture.length == 0 ? null : BitmapFactory.decodeByteArray(song.picture, 0, song.picture.length);
        android.util.Log.i("MalibuSong", "song came, picture of " + song.picture.length + " bytes");
        say(b == null ? "connected, no picture for this song" : "connected, picture " + b.getWidth() + " x " + b.getHeight());
        MAIN.post(() -> {
            title = song.title; shownTitle = song.shownTitle; artist = song.artist; picture = b; live = link != null;
            if (b != null) {
                Covers.keep(context, title, song.artist, b);
                if (!shownTitle.isEmpty() && !shownTitle.equals(title)) Covers.keep(context, shownTitle, song.artist, b);
            }
            onSong.run();
        });
    }
}
