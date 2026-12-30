package com.malibudrive.phone;

import android.app.Notification;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import com.malibudrive.launcher.SongWire;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HttpsURLConnection;

/**
 * Sends the playing song's name and picture to Malibu Drive on the car radio over Bluetooth. Works only
 * while the phone is in the car. Reads no messages and no other notifications' text.
 */
public final class Songs extends NotificationListenerService {
    private static final Uri CAR = Uri.parse("content://androidx.car.app.connection");
    private static final int SIDE = 400;

    static volatile Songs running;
    static volatile String songState = "", carState = "", linkState = "";
    static final AtomicInteger RADIOS = new AtomicInteger();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private MediaSessionManager sessions;
    private MediaController player;
    private Offer offer;
    private int asked;
    private long lastCar;

    /** The newest song; every connected radio waits here for a change. */
    private static final Object NEW = new Object();
    private static SongWire song, quick;
    private static int count;

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = this::pick;
    private final MediaController.Callback playing = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata m) { look(0); }
        @Override public void onPlaybackStateChanged(PlaybackState s) { again(); }
        @Override public void onSessionDestroyed() { again(); }
    };
    private final BroadcastReceiver outside = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { again(); }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { main.removeCallbacks(this); main.postDelayed(this, 60_000); again(); }
    };

    @Override public void onListenerConnected() {
        running = this;
        sessions = getSystemService(MediaSessionManager.class);
        try { sessions.addOnActiveSessionsChangedListener(changed, me(), main); } catch (SecurityException e) { return; }
        IntentFilter f = new IntentFilter("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED");
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(outside, f, 2 /* RECEIVER_EXPORTED */); else registerReceiver(outside, f);
        tick.run();
    }

    @Override public void onListenerDisconnected() {
        running = null;
        main.removeCallbacks(tick);
        try { unregisterReceiver(outside); } catch (IllegalArgumentException e) { /* never registered */ }
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(changed);
        follow(null);
        stopOffer();
        linkState = "";
    }

    private ComponentName me() { return new ComponentName(this, Songs.class); }

    /** Looks at everything afresh: the player, the car, Bluetooth. */
    void again() {
        try { if (sessions != null) pick(sessions.getActiveSessions(me())); } catch (SecurityException e) { return; }
        boolean car = inCar();
        long now = android.os.SystemClock.elapsedRealtime();
        // A pause between songs, or a blink of the connection, is no reason to hang up on the radio.
        if (car) lastCar = now; else if (offer != null && lastCar != 0 && now - lastCar < 90_000) car = true;
        BluetoothAdapter b = BluetoothAdapter.getDefaultAdapter();
        if (!allowed(this)) linkState = "Nearby devices is not allowed yet";
        else if (b == null || !b.isEnabled()) linkState = "Bluetooth is off";
        else if (!car) linkState = "Waiting until you are in the car";
        else {
            if (offer != null && offer.broken) stopOffer();
            if (offer == null) { offer = new Offer(b); offer.start(); }
            return;
        }
        stopOffer();
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 31 || c.checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission("android.permission.BLUETOOTH_ADVERTISE") == PackageManager.PERMISSION_GRANTED;
    }

    /** Android Auto answers 0 for no car. Without an answer, a playing song has to do. */
    private boolean inCar() {
        try (Cursor c = getContentResolver().query(CAR, new String[] {"CarConnectionState"}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getColumnIndex("CarConnectionState") >= 0) {
                boolean yes = c.getInt(c.getColumnIndex("CarConnectionState")) != 0;
                carState = yes ? "Android Auto is on" : "Android Auto is not connected";
                return yes;
            }
        } catch (RuntimeException e) { /* no Android Auto here */ }
        carState = "Android Auto gives no answer";
        PlaybackState s = player == null ? null : player.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    private void pick(List<MediaController> found) {
        MediaController best = null;
        if (found != null) for (MediaController c : found) {
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            if (best == null) best = c;
        }
        if (best != null && player != null && best.getSessionToken().equals(player.getSessionToken())) return;
        follow(best);
    }

    private void follow(MediaController next) {
        if (player != null) player.unregisterCallback(playing);
        player = next;
        if (player != null) { player.registerCallback(playing, main); look(0); }
    }

    /** Some players bring the picture a moment after the name, so it is looked for a few times. */
    private void look(int turn) {
        MediaController from = player;
        MediaMetadata m = from == null ? null : from.getMetadata();
        if (m == null) return;
        int mine = ++asked;
        String title = m.getString(MediaMetadata.METADATA_KEY_TITLE), shown = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String by = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (title == null) title = shown;
        if (title == null) return;
        String name = title, artist = by == null ? m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) : by;
        work.execute(() -> {
            Bitmap found = find(m, from.getPackageName());
            byte[] picture = pack(found, SIDE, 78), tiny = picture == null || picture.length < 9000 ? null : pack(found, 150, 62);
            main.post(() -> {
                if (mine != asked) return;
                songState = name + (picture == null ? ": no picture found" : ": picture ready");
                SongWire now = new SongWire(name, shown, artist, picture);
                synchronized (NEW) {
                    if (song == null || !song.title.equals(now.title) || !song.artist.equals(now.artist) || !java.util.Arrays.equals(song.picture, now.picture)) {
                        // A picture already sent for this song is not taken away again.
                        if (song == null || now.picture.length > 0 || !song.title.equals(now.title) || !song.artist.equals(now.artist)) { song = now; quick = tiny == null ? null : new SongWire(name, shown, artist, tiny); count++; NEW.notifyAll(); }
                    }
                }
                HelperActivity.refresh();
            });
            if (picture == null && turn < 4) main.postDelayed(() -> { if (mine == asked && player == from) look(turn + 1); }, 400L << turn);
        });
    }

    private Bitmap find(MediaMetadata m, String app) {
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(key);
            if (b != null && b.getWidth() >= 48) return b;
        }
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
            String at = m.getString(key);
            Bitmap b = at == null ? null : load(at);
            if (b != null) return b;
        }
        // The player's own notification shows it too.
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification n : all) if (app.equals(n.getPackageName()) && n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
                Drawable d = n.getNotification().getLargeIcon() == null ? null : n.getNotification().getLargeIcon().loadDrawable(this);
                if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
            }
        } catch (RuntimeException e) { /* access was just withdrawn */ }
        return null;
    }

    private Bitmap load(String at) {
        try {
            byte[] data;
            if (at.startsWith("content://")) try (InputStream in = getContentResolver().openInputStream(Uri.parse(at))) { data = all(in); }
            else if (at.startsWith("https://")) {
                HttpsURLConnection c = (HttpsURLConnection) new URL(at).openConnection();
                c.setConnectTimeout(6000); c.setReadTimeout(6000);
                try (InputStream in = c.getInputStream()) { data = all(in); } finally { c.disconnect(); }
            } else return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, Math.min(o.outWidth, o.outHeight) / SIDE)));
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (IOException | RuntimeException | OutOfMemoryError e) { return null; }
    }

    private static byte[] all(InputStream in) throws IOException {
        if (in == null) throw new IOException("nothing there");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16 * 1024];
        for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); if (out.size() > 5 * 1024 * 1024) throw new IOException("too large"); }
        return out.toByteArray();
    }

    /** Small enough to cross in about a second. */
    private static byte[] pack(Bitmap b, int side, int quality) {
        if (b == null) return null;
        try {
            if (b.getConfig() == Bitmap.Config.HARDWARE) b = b.copy(Bitmap.Config.ARGB_8888, false);
            float s = Math.min(1f, (float) side / Math.min(b.getWidth(), b.getHeight()));
            Bitmap small = s < 1 ? Bitmap.createScaledBitmap(b, Math.round(b.getWidth() * s), Math.round(b.getHeight() * s), true) : b;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            return small.compress(Bitmap.CompressFormat.JPEG, quality, out) ? out.toByteArray() : null;
        } catch (RuntimeException | OutOfMemoryError e) { return null; }   // the player threw its picture away
    }

    private void stopOffer() { if (offer != null) offer.close(); offer = null; }

    /** Announces the helper and answers the radio, on both kinds of Bluetooth. */
    private final class Offer {
        final BluetoothAdapter adapter;
        volatile boolean closed, broken;
        BluetoothServerSocket near, classic;
        BluetoothLeAdvertiser said;
        final AdvertiseCallback heard = new AdvertiseCallback() {
            @Override public void onStartFailure(int error) { if (error != ADVERTISE_FAILED_ALREADY_STARTED) { linkState = "Bluetooth announce failed (" + error + ")"; broken = true; } }
        };

        Offer(BluetoothAdapter adapter) { this.adapter = adapter; }

        void start() {
            linkState = "Ready for the radio";
            try {
                near = adapter.listenUsingInsecureL2capChannel();
                int psm = near.getPsm();
                answer(near);
                said = adapter.getBluetoothLeAdvertiser();
                if (said != null) said.startAdvertising(new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(0).build(),
                        new AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false)
                                .addServiceData(new ParcelUuid(SongWire.ID), new byte[] {SongWire.VERSION, (byte) (psm >> 8), (byte) psm}).build(), heard);
            } catch (IOException | RuntimeException e) { linkState = "Bluetooth trouble: " + e.getClass().getSimpleName(); }
            try { classic = adapter.listenUsingInsecureRfcommWithServiceRecord("Malibu Song", SongWire.ID); answer(classic); }
            catch (IOException | RuntimeException e) { /* the first way is enough */ }
            openLines();
            if (near == null && classic == null && lines == null) broken = true;
        }

        private void answer(BluetoothServerSocket door) {
            new Thread(() -> {
                while (!closed) {
                    try { serve(door.accept()); }
                    catch (IOException e) { if (!closed) broken = true; return; }
                }
            }, "malibu-door").start();
        }

        private void serve(BluetoothSocket radio) {
            if (RADIOS.get() >= 2) { try { radio.close(); } catch (IOException e) { /* gone */ } return; }
            RADIOS.incrementAndGet();
            HelperActivity.refresh();
            new Thread(() -> {
                try (BluetoothSocket s = radio; DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream(), 32 * 1024))) { feed(out); }
                catch (IOException | InterruptedException e) { /* the radio left */ }
                finally { RADIOS.decrementAndGet(); HelperActivity.refresh(); }
            }, "malibu-radio").start();
        }

        /** Every change of song, for as long as the radio listens. */
        private void feed(DataOutputStream out) throws IOException, InterruptedException {
            int sent = -1;
            while (!closed) {
                SongWire now = null, first = null;
                synchronized (NEW) {
                    if (count == sent || song == null) NEW.wait(10_000);
                    if (count != sent && song != null) { now = song; first = quick; sent = count; }
                }
                if (first != null) first.write(out);   // there at once; the sharp one follows
                if (now != null) now.write(out); else SongWire.ping(out);
            }
        }

        // Radios with an Android older than 10 cannot use the channel above. They get the same in small pieces.
        private BluetoothGattServer lines;
        private BluetoothGattCharacteristic line;
        private volatile Pieces listener;

        private void openLines() {
            try {
                lines = getSystemService(BluetoothManager.class).openGattServer(Songs.this, asks);
                if (lines == null) return;
                line = new BluetoothGattCharacteristic(SongWire.LINE, BluetoothGattCharacteristic.PROPERTY_NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ);
                line.addDescriptor(new BluetoothGattDescriptor(SongWire.SWITCH, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
                BluetoothGattService service = new BluetoothGattService(SongWire.ID, BluetoothGattService.SERVICE_TYPE_PRIMARY);
                service.addCharacteristic(line);
                lines.addService(service);
            } catch (RuntimeException e) { lines = null; }
        }

        private final java.util.Map<String, Integer> sizes = new java.util.concurrent.ConcurrentHashMap<>();
        private final BluetoothGattServerCallback asks = new BluetoothGattServerCallback() {
            @Override public void onMtuChanged(BluetoothDevice radio, int mtu) { sizes.put(radio.getAddress(), mtu); }
            @Override public void onDescriptorWriteRequest(BluetoothDevice radio, int id, BluetoothGattDescriptor d, boolean prepared, boolean answer, int offset, byte[] value) {
                BluetoothGattServer s = lines;
                if (s == null) return;
                if (answer) s.sendResponse(radio, id, BluetoothGatt.GATT_SUCCESS, 0, value);
                if (value != null && value.length > 0 && value[0] != 0) talk(radio);
            }
            @Override public void onNotificationSent(BluetoothDevice radio, int result) {
                Pieces p = listener;
                if (p != null && p.radio.equals(radio)) p.sent.release();
            }
            @Override public void onConnectionStateChange(BluetoothDevice radio, int result, int state) {
                Pieces p = listener;
                if (state == BluetoothProfile.STATE_DISCONNECTED) { sizes.remove(radio.getAddress()); if (p != null && p.radio.equals(radio)) { p.gone = true; p.sent.release(); } }
            }
        };

        private void talk(BluetoothDevice radio) {
            Pieces before = listener;
            if (before != null) { before.gone = true; before.sent.release(); }
            Integer mtu = sizes.get(radio.getAddress());
            Pieces to = new Pieces(radio, Math.min(512, (mtu == null ? 23 : mtu) - 3));
            listener = to;
            RADIOS.incrementAndGet();
            HelperActivity.refresh();
            new Thread(() -> {
                try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(to, 32 * 1024))) { feed(out); }
                catch (IOException | InterruptedException | RuntimeException e) { /* the radio left */ }
                finally {
                    if (listener == to) listener = null;
                    BluetoothGattServer s = lines;
                    if (s != null) try { s.cancelConnection(radio); } catch (RuntimeException e) { /* Bluetooth is off */ }
                    RADIOS.decrementAndGet();
                    HelperActivity.refresh();
                }
            }, "malibu-line").start();
        }

        /** One piece at a time; the next goes out once the last is confirmed as sent. */
        private final class Pieces extends OutputStream {
            final BluetoothDevice radio;
            final int size;
            final Semaphore sent = new Semaphore(0);
            volatile boolean gone;
            Pieces(BluetoothDevice radio, int size) { this.radio = radio; this.size = size; }
            @Override public void write(int b) throws IOException { write(new byte[] {(byte) b}, 0, 1); }
            @Override public void write(byte[] b, int from, int count) throws IOException {
                for (int at = from, end = from + count; at < end; at += size) {
                    BluetoothGattServer s = lines;
                    if (gone || closed || s == null) throw new IOException("gone");
                    sent.drainPermits();
                    line.setValue(java.util.Arrays.copyOfRange(b, at, Math.min(end, at + size)));
                    if (!s.notifyCharacteristicChanged(radio, line, false)) throw new IOException("not sent");
                    try { if (!sent.tryAcquire(8, TimeUnit.SECONDS)) throw new IOException("no answer"); }
                    catch (InterruptedException e) { throw new IOException(e); }
                }
            }
        }

        void close() {
            closed = true;
            try { if (said != null) said.stopAdvertising(heard); } catch (RuntimeException e) { /* Bluetooth is off */ }
            for (BluetoothServerSocket s : new BluetoothServerSocket[] {near, classic}) if (s != null) try { s.close(); } catch (IOException e) { /* closed */ }
            synchronized (NEW) { NEW.notifyAll(); }
            BluetoothGattServer s = lines;
            Pieces p = listener;
            if (p != null) { p.gone = true; p.sent.release(); }
            if (s != null && p != null) try { s.cancelConnection(p.radio); } catch (RuntimeException e) { /* Bluetooth is off */ }
            lines = null;
            if (s != null) try { s.close(); } catch (RuntimeException e) { /* Bluetooth is off */ }
        }
    }
}
