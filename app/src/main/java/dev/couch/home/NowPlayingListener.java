package dev.couch.home;

import android.content.ComponentName;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Notification access, used only for what's playing. Android lets an app with notification access read the
 * playback sessions other apps publish (title, progress, state) for remotes and the Assistant. Couch records
 * those to files/now_playing.jsonl on the TV, to learn which apps report titles. Notifications themselves are
 * never read.
 *
 * <p>There is no settings screen for this on Android TV; grant it once over adb:
 * {@code adb shell cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener}
 */
public final class NowPlayingListener extends NotificationListenerService {
    private static final String TAG = "CouchNowPlaying";
    private static final long MAX_BYTES = 2_000_000;
    private MediaSessionManager sessions;
    private final Map<MediaController, MediaController.Callback> watched = new HashMap<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener onChange = this::watch;

    @Override
    public void onListenerConnected() {
        sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, NowPlayingListener.class);
        try {
            sessions.addOnActiveSessionsChangedListener(onChange, me);
            watch(sessions.getActiveSessions(me));
        } catch (SecurityException e) {
            Log.w(TAG, "No access to playback sessions: " + e.getMessage());
        }
    }

    @Override
    public void onListenerDisconnected() {
        if (sessions != null) sessions.removeOnActiveSessionsChangedListener(onChange);
        for (Map.Entry<MediaController, MediaController.Callback> e : watched.entrySet())
            e.getKey().unregisterCallback(e.getValue());
        watched.clear();
    }

    private void watch(List<MediaController> controllers) {
        if (controllers == null) return;
        Log.i(TAG, "watching " + controllers.size() + " playback sessions");
        for (MediaController c : controllers) {
            boolean known = false;
            for (MediaController w : watched.keySet())
                if (w.getSessionToken().equals(c.getSessionToken())) known = true;
            if (known) continue;
            MediaController.Callback cb = new MediaController.Callback() {
                @Override public void onMetadataChanged(MediaMetadata metadata) { record(c, "metadata"); }

                @Override public void onPlaybackStateChanged(PlaybackState state) { record(c, "state"); }
            };
            c.registerCallback(cb);
            watched.put(c, cb);
            record(c, "seen");
        }
    }

    /** Per app: what was last written, and when. */
    private final Map<String, String> lastSig = new HashMap<>();
    private final Map<String, Long> lastAt = new HashMap<>();
    /** While nothing changes, one line this often keeps a record of time spent playing. */
    private static final long HEARTBEAT_MS = 5 * 60 * 1000;

    /**
     * One line per real change: the app, its state, and whatever it says is playing. Position-only updates are
     * skipped (Hulu sends one almost every second), apart from a heartbeat every five minutes.
     */
    private void record(MediaController c, String why) {
        try {
            PlaybackState now = c.getPlaybackState();
            MediaMetadata meta = c.getMetadata();
            String sig = (now == null ? "-" : String.valueOf(now.getState())) + "|"
                    + (meta == null ? "" : meta.getString(MediaMetadata.METADATA_KEY_TITLE) + "|"
                    + meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) + "|"
                    + meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
            String pkg = c.getPackageName();
            long t = System.currentTimeMillis();
            Long at = lastAt.get(pkg);
            if (sig.equals(lastSig.get(pkg)) && at != null && t - at < HEARTBEAT_MS) return;
            lastSig.put(pkg, sig);
            lastAt.put(pkg, t);
            JSONObject line = new JSONObject().put("t", System.currentTimeMillis()).put("why", why)
                    .put("pkg", c.getPackageName());
            PlaybackState st = c.getPlaybackState();
            if (st != null) line.put("state", st.getState()).put("position", st.getPosition());
            MediaMetadata m = c.getMetadata();
            if (m != null) {
                line.put("title", m.getString(MediaMetadata.METADATA_KEY_TITLE))
                        .put("display_title", m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
                        .put("subtitle", m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
                        .put("artist", m.getString(MediaMetadata.METADATA_KEY_ARTIST))
                        .put("album", m.getString(MediaMetadata.METADATA_KEY_ALBUM))
                        .put("media_id", m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
                        .put("duration", m.getLong(MediaMetadata.METADATA_KEY_DURATION));
                CharSequence desc = m.getDescription() == null ? null : m.getDescription().getTitle();
                if (desc != null) line.put("description", desc.toString());
            }
            Log.i(TAG, line.toString());
            File f = new File(getFilesDir(), "now_playing.jsonl");
            if (f.length() > MAX_BYTES) f.renameTo(new File(getFilesDir(), "now_playing.old.jsonl"));
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(line.toString());
                w.write('\n');
            }
        } catch (Exception e) {
            Log.w(TAG, "record failed: " + e);
        }
    }
}
