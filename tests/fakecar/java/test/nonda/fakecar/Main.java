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
        connected = getIntent().getBooleanExtra("connected", false);
        if (session != null) return;
        boolean hu = getPackageName().startsWith("com.andrerinas");
        session = new MediaSession(getApplicationContext(), "fake");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { state(PlaybackState.STATE_PLAYING); }
            @Override public void onPause() { state(PlaybackState.STATE_PAUSED); }
        });
        android.graphics.Bitmap art = android.graphics.Bitmap.createBitmap(300, 300, android.graphics.Bitmap.Config.ARGB_8888);
        art.eraseColor(0xFFE0703A);
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, hu ? "Android Auto" : "Test Song With A Long Name")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, hu ? "Connected" : "Test Artist")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art).build());
        state(PlaybackState.STATE_PLAYING);
        session.setActive(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("a", "a", NotificationManager.IMPORTANCE_DEFAULT));
        nm.notify(1, new Notification.Builder(this, "a").setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("Check engine light").setContentText("P0420 found").build());
    }
    static void state(int s) {
        session.setPlaybackState(new PlaybackState.Builder().setState(s, 0, 1)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE).build());
    }
}
