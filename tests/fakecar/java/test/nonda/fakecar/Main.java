package test.nonda.fakecar;

import android.app.*;
import android.media.MediaMetadata;
import android.media.session.*;
import android.os.Bundle;
import android.widget.TextView;

/** Test only: plays a pretend song and posts a pretend car alert. Never shipped. */
public final class Main extends Activity {
    static MediaSession session;
    public static boolean connected;
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this); t.setText("Fake car app"); setContentView(t);
        if (getIntent().getBooleanExtra("song", false)) {
            // The notification Open Headunit 4.2.2 posts, while its media card shows only the stand-in.
            NotificationManager m = getSystemService(NotificationManager.class);
            m.createNotificationChannel(new NotificationChannel("media_v2", "m", NotificationManager.IMPORTANCE_LOW));
            // Some phones send an empty picture first and the real cover a moment later.
            if (getIntent().getBooleanExtra("late", false)) {
                android.graphics.Bitmap first = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
                first.eraseColor(0xFF000000);
                PendingIntent no = PendingIntent.getBroadcast(this, 1, new android.content.Intent("x"), PendingIntent.FLAG_IMMUTABLE);
                android.os.Handler later = new android.os.Handler(getMainLooper());
                for (int i = 0; i < 3; i++) {
                    if (i == 1) { first = first.copy(android.graphics.Bitmap.Config.ARGB_8888, true); paintCover(first, 0xFFF0C020, 0xFFE02060); }
                    Notification note = new Notification.Builder(this, "media_v2").setSmallIcon(android.R.drawable.ic_media_play)
                            .setContentTitle("Late Cover Song").setContentText("Nobody Known 77").setSubText("00:10 / 03:00").setOngoing(true)
                            // The third one is the same song without its picture, as phones also do.
                            .setStyle(i == 2 ? null : new Notification.BigPictureStyle().bigPicture(first)).addAction(0, "Previous", no).addAction(0, "Pause", no).addAction(0, "Next", no).build();
                    later.postDelayed(() -> m.notify(2, note), i * 6000);
                }
            }
            PendingIntent none = PendingIntent.getBroadcast(this, 1, new android.content.Intent("x"), PendingIntent.FLAG_IMMUTABLE);
            android.graphics.Bitmap pic = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
            paintCover(pic, 0xFF0B4F6C, 0xFF2AA876);
            // What the owner's radio showed: a real song with no cover, no position and "play", while it is heard.
            if (getIntent().getBooleanExtra("bare", false)) {
                android.graphics.Bitmap empty = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
                empty.eraseColor(0xFF000000);
                m.notify(2, new Notification.Builder(this, "media_v2").setSmallIcon(android.R.drawable.ic_media_play)
                        .setLargeIcon(empty).setStyle(new Notification.BigPictureStyle().bigPicture(empty))
                        .setContentTitle("A Bay Bay (The Ratchet Remix) (Extended Radio Mix) (feat. The Game)").setContentText("Hurricane Chris").setSubText("00:00 / 03:50").setOngoing(true)
                        .addAction(0, "Previous", none).addAction(0, "Play", none).addAction(0, "Next", none).build());
                short[] tone = new short[44100];
                for (int i = 0; i < tone.length; i++) tone[i] = (short) (Math.sin(i * .06) * 900);
                android.media.AudioTrack a = new android.media.AudioTrack(android.media.AudioManager.STREAM_MUSIC, 44100, 4, 2, 88200, 0);
                a.write(tone, 0, tone.length); a.setLoopPoints(0, 44100, -1); a.play();
                heard = a;
            } else m.notify(2, new Notification.Builder(this, "media_v2").setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle("Song From Notice").setContentText("Notice Artist").setSubText("00:10 / 03:00").setOngoing(true)
                    .setLargeIcon(pic).setStyle(new Notification.BigPictureStyle().bigPicture(pic)).addAction(0, "Previous", none).addAction(0, "Pause", none).addAction(0, "Next", none).build());
        }
        connected = getIntent().getBooleanExtra("connected", false);
        if (session != null) return;
        boolean hu = getPackageName().startsWith("com.andrerinas");
        session = new MediaSession(getApplicationContext(), "fake");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { state(PlaybackState.STATE_PLAYING); }
            @Override public void onPause() { state(PlaybackState.STATE_PAUSED); }
        });
        // The owner's radio on 12-29: a real song name, but no picture with it.
        boolean plain = getIntent().getBooleanExtra("plain", false);
        if (plain) hu = false;
        android.graphics.Bitmap art = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888);
        paintCover(art, 0xFF8E1020, 0xFFE0703A);
        if (getIntent().hasExtra("name")) {   // as detailed as a real cover
            art = android.graphics.Bitmap.createScaledBitmap(art, 600, 600, true).copy(android.graphics.Bitmap.Config.ARGB_8888, true);
            java.util.Random r = new java.util.Random();
            android.graphics.Canvas on = new android.graphics.Canvas(art); android.graphics.Paint p = new android.graphics.Paint();
            for (int i = 0; i < 2500; i++) { p.setColor(0xFF000000 | r.nextInt(0xFFFFFF)); on.drawCircle(r.nextInt(600), r.nextInt(600), 2 + r.nextInt(9), p); }
        }
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, hu ? "Android Auto" : "Test Song With A Long Name" + (getIntent().hasExtra("name") ? " " + getIntent().getStringExtra("name") : ""))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, hu ? "Connected" : "Test Artist")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, plain ? null : art)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, hu ? 0 : 243000).build());
        state(PlaybackState.STATE_PLAYING);
        session.setActive(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("a", "a", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(1, new Notification.Builder(this, "a").setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Check engine light").setContentText("P0420 found").build());
    }
    static android.media.AudioTrack heard;
    static void state(int s) {
        session.setPlaybackState(new PlaybackState.Builder().setState(s, 125000, 1)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE).build());
    }
    /** A made-up cover: two colours and some shapes. */
    static void paintCover(android.graphics.Bitmap b, int from, int to) {
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(1);
        float w = b.getWidth();
        p.setShader(new android.graphics.LinearGradient(0, 0, w, w, from, to, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, w, p);
        p.setShader(null); p.setColor(0x66FFFFFF);
        c.drawCircle(w * .5f, w * .38f, w * .22f, p);
        p.setColor(0x44000000);
        c.drawCircle(w * .62f, w * .3f, w * .14f, p);
    }
}
