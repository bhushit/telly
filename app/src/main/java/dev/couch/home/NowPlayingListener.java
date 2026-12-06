package dev.couch.home;

import android.content.ComponentName;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import android.util.Log;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Notification access, used only for what's playing. Android lets an app with notification access read the
 * playback sessions other apps publish (title, progress, state) for remotes and the Assistant. Couch turns those
 * into the watch history ({@link History}) and keeps a small raw log, files/now_playing.jsonl, for diagnosing apps.
 * Notifications themselves are never read.
 *
 * <p>There is no settings screen for this on Android TV; grant it once over adb:
 * {@code adb shell cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener}
 */
public final class NowPlayingListener extends NotificationListenerService {
    private static final String TAG = "CouchNowPlaying";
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
            if (getPackageName().equals(c.getPackageName())) continue; // Telly's own trailers aren't watching
            boolean known = false;
            for (MediaController w : watched.keySet())
                if (w.getSessionToken().equals(c.getSessionToken())) known = true;
            if (known) continue;
            MediaController.Callback cb = new MediaController.Callback() {
                @Override public void onMetadataChanged(MediaMetadata metadata) { record(c, "metadata"); }

                @Override public void onPlaybackStateChanged(PlaybackState state) { record(c, "state"); }

                @Override public void onSessionDestroyed() { ended(c); }
            };
            c.registerCallback(cb);
            watched.put(c, cb);
            record(c, "seen");
        }
    }

    /** The app closed its playback session (YouTube does when you leave it): it stopped, and we stop listening. */
    private void ended(MediaController c) {
        MediaController.Callback cb = watched.remove(c);
        if (cb != null) c.unregisterCallback(cb);
        Viewing.Update u = new Viewing.Update();
        u.pkg = c.getPackageName();
        u.t = System.currentTimeMillis();
        u.state = Viewing.STATE_STOPPED;
        History.get(this).update(u);
    }

    /** Per app: the last change written to the raw log, and the last time the screen was read. */
    private final Map<String, String> lastSig = new HashMap<>();
    private final Map<String, Long> lastScreenRead = new HashMap<>();
    /** Apps that name nothing in their session but label their player on screen (measured 2026-12-06). */
    private static final java.util.Set<String> SCREEN_NAMED = java.util.Collections.singleton(Service.APPLE.pkg);

    /**
     * Every callback goes to {@link History}, which folds it in memory. The raw log on disk, kept for diagnosing new
     * apps, gets a line only when the app's state (playing, paused, stopped) or its item changes; position updates and
     * buffering never write (Hulu sends several a second).
     */
    private void record(MediaController c, String why) {
        try {
            String pkg = c.getPackageName();
            long t = System.currentTimeMillis();
            PlaybackState st = c.getPlaybackState();
            MediaMetadata m = c.getMetadata();
            Viewing.Update u = new Viewing.Update();
            u.pkg = pkg;
            u.t = t;
            u.newSession = "seen".equals(why);
            if (st != null) {
                u.state = st.getState();
                u.position = positionNow(st);
            }
            if (m != null) {
                u.title = m.getString(MediaMetadata.METADATA_KEY_TITLE);
                u.subtitle = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
                u.artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST);
                u.mediaId = m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
                long d = m.getLong(MediaMetadata.METADATA_KEY_DURATION);
                u.duration = d > 0 ? d : -1;
            }
            History.get(this).update(u);

            int category = Viewing.category(u.state);
            String sig = category + "|" + u.title + "|" + u.subtitle + "|" + u.mediaId + "|" + u.duration;
            if (category == -1 || sig.equals(lastSig.get(pkg))) return;
            lastSig.put(pkg, sig);
            if (SCREEN_NAMED.contains(pkg) && category != Viewing.STATE_STOPPED) readScreenSoon(pkg);
            JSONObject line = new JSONObject().put("t", t).put("why", why).put("pkg", pkg);
            if (st != null) line.put("state", u.state).put("position", u.position);
            if (m != null) {
                line.put("title", u.title).put("subtitle", u.subtitle).put("artist", u.artist)
                        .put("media_id", u.mediaId).put("duration", u.duration);
            }
            Log.i(TAG, line.toString());
            History.get(this).raw(line.toString());
        } catch (Exception e) {
            Log.w(TAG, "record failed: " + e);
        }
    }

    /** Where playback is now: the app's last reported position, moved on by the time since, if playing. */
    private static long positionNow(PlaybackState st) {
        long pos = st.getPosition();
        if (pos < 0) return -1;
        if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0) {
            long since = android.os.SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime();
            if (since > 0) pos += (long) (since * st.getPlaybackSpeed());
        }
        return pos;
    }

    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Reads the player's label shortly after it changes (when its controls are up), at most every 10 seconds. */
    private void readScreenSoon(String pkg) {
        long now = System.currentTimeMillis();
        Long last = lastScreenRead.get(pkg);
        if (last != null && now - last < 10_000) return;
        lastScreenRead.put(pkg, now);
        main.postDelayed(() -> HomeRedirect.readTitle(pkg), 1_500);
        main.postDelayed(() -> HomeRedirect.readTitle(pkg), 5_000);
    }
}
