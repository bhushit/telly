package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The household's watch history, one JSON line per event in {@code files/history.jsonl} on the TV:
 * <ul>
 *   <li>{@code watch}: one viewing session (app, when, minutes played, where in the item it started and stopped, its
 *       length, whether it was finished) and its name, with how we know it ({@code named_by}).</li>
 *   <li>{@code update}: a later correction to a {@code watch} line, by id (an earlier episode worked out from the one
 *       that followed it). Readers fold these in.</li>
 *   <li>{@code marked}: a title we said we'd seen (Already Watched), with no viewing details.</li>
 *   <li>{@code remove}: an entry we took out on the Watch History page, by id. The line it removes stays in the
 *       file, so a rebuild or a reader that ignores removals still has everything.</li>
 * </ul>
 *
 * <p>Built to cost the TV nothing noticeable: playback updates are folded in memory on one background thread, the file
 * is written once per session (a few lines an evening), Continue Watching is read once per session a minute after it
 * ends, and nothing polls while nothing plays. A year is a few megabytes.
 */
final class History implements Viewing.Sink {
    private static final String TAG = "CouchHistory";
    private static final String FILE = "history.jsonl";
    private static final String OPEN_FILE = "history_open.json";
    private static final String RAW_FILE = "now_playing.jsonl";
    /** History is the point, so it is kept for years; past this the oldest half goes (about five years of evenings). */
    private static final long MAX_BYTES = 15_000_000;
    private static final long RAW_MAX_BYTES = 1_000_000;
    /** Continue Watching is read this long after a session ends: Hulu and Prime update theirs only once you stop. */
    private static final long NAME_DELAY_MS = 60_000;
    private static final long TICK_MS = 15_000;
    /** Open sessions are saved this often, so a long film survives Telly being restarted mid-watch. */
    private static final long CHECKPOINT_MS = 5 * 60_000;

    private static History instance;

    static synchronized History get(Context ctx) {
        if (instance == null) instance = new History(ctx.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final Handler h;
    private final Viewing live = new Viewing(this);
    /** Closed sessions waiting to be named, oldest first. */
    private final Deque<Viewing.Session> pending = new ArrayDeque<>();
    /**
     * Per app, the run of unnamed sessions that each rolled into the next, newest last, in case the episode after them
     * names the lot (a Hulu binge: "Up next E7" names the six before it, E6 back to E1).
     */
    private final Map<String, List<Waiting>> unnamed = new HashMap<>();
    private long lastCheckpoint;
    private boolean ticking;

    private static final class Waiting {
        final String id;
        final Viewing.Session s;

        Waiting(String id, Viewing.Session s) {
            this.id = id;
            this.s = s;
        }
    }

    private History(Context ctx) {
        this.ctx = ctx;
        HandlerThread t = new HandlerThread("telly-history", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        h = new Handler(t.getLooper());
        h.post(this::restoreOpen);
        h.post(this::backfillOnce);
    }

    // ---- Fed by NowPlayingListener and HomeRedirect (any thread) ----

    void update(Viewing.Update u) {
        h.post(() -> {
            live.feed(u);
            startTicking();
            if (u.t - lastCheckpoint >= CHECKPOINT_MS) checkpoint(u.t);
        });
    }

    void screenTitle(String pkg, String show, int season, int episode, String episodeTitle) {
        h.post(() -> live.screenTitle(pkg, show, season, episode, episodeTitle));
    }

    /** The raw playback log, for diagnosing apps; written here so the listener never touches the disk. */
    void raw(String line) {
        h.post(() -> {
            File f = new File(ctx.getFilesDir(), RAW_FILE);
            if (f.length() > RAW_MAX_BYTES) f.renameTo(new File(ctx.getFilesDir(), "now_playing.old.jsonl"));
            appendTo(f, line);
        });
    }

    /** A title we said we've seen, from Pick Tonight or Watch Later. */
    static void mark(Context ctx, Discovery.Pick p, String source) {
        if (p == null) return;
        History me = get(ctx);
        long now = System.currentTimeMillis();
        JSONObject o = Signals.with("type", "marked", "id", "marked@" + now, "t", now, "key", p.key,
                "title", p.title, "kind", p.isShow() ? "show" : "movie", "source", source);
        if (p.service != null) put(o, "service", p.service.name());
        me.h.post(() -> me.append(o));
    }

    /**
     * Seasons of a show we watched before Telly could see (from Watch History's progress page): one mark per season,
     * with no viewing time, so they count for progress and what's next but never as time watched. Returns the marks,
     * for the page to show at once; {@code written} runs once they're on disk.
     */
    static List<JSONObject> markSeasons(Context ctx, String title, String key, List<Integer> seasons, String source,
            Runnable written) {
        History me = get(ctx);
        long now = System.currentTimeMillis();
        List<JSONObject> marks = new ArrayList<>();
        for (int s : seasons) {
            JSONObject o = Signals.with("type", "marked", "id", "marked@" + now + "s" + s, "t", now, "title", title,
                    "kind", "show", "season", s, "whole_season", true, "source", source);
            if (key != null) put(o, "key", key);
            marks.add(o);
        }
        me.h.post(() -> {
            for (JSONObject o : marks) me.append(o);
            if (written != null) written.run();
        });
        return marks;
    }

    /** Takes an entry out of the history, from the Watch History page; {@code written} runs once it's on disk. */
    static void remove(Context ctx, String id, Runnable written) {
        History me = get(ctx);
        JSONObject o = Signals.with("type", "remove", "id", id, "t", System.currentTimeMillis());
        me.h.post(() -> {
            me.append(o);
            if (written != null) written.run();
        });
    }

    // ---- Sessions ----

    @Override
    public void closed(Viewing.Session s) {
        // Too short to keep can still name the episode before it (Netflix lists only the one now playing).
        if (Viewing.isTrailer(s)) return;
        if (!Viewing.worthKeeping(s) && s.prev == null) return;
        pending.addLast(s);
        startTicking();
    }

    private void startTicking() {
        if (ticking) return;
        ticking = true;
        h.postDelayed(this::tick, TICK_MS);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        live.tick(now);
        List<WatchItem> rows = null;
        while (!pending.isEmpty() && now - pending.peekFirst().end >= NAME_DELAY_MS) {
            if (rows == null) rows = WatchNextRepo.readAll(ctx);
            write(pending.removeFirst(), rows, false);
        }
        if (live.idle()) clearCheckpoint();
        ticking = !live.idle() || !pending.isEmpty();
        if (ticking) h.postDelayed(this::tick, TICK_MS);
    }

    private void write(Viewing.Session s, List<WatchItem> rows, boolean backfill) {
        Viewing.Named n = Viewing.name(s, rows);
        String id = s.pkg + "@" + s.start;
        if (!Viewing.worthKeeping(s)) {
            if (!"none".equals(n.by)) nameRunBefore(s, n);
            return;
        }
        JSONObject o = new JSONObject();
        put(o, "type", "watch");
        put(o, "id", id);
        put(o, "pkg", s.pkg);
        put(o, "app", appLabel(s.pkg));
        put(o, "start", s.start);
        put(o, "end", s.end);
        put(o, "played_ms", s.playedMs);
        if (s.fromMs >= 0) put(o, "from_ms", s.fromMs);
        if (s.toMs >= 0) put(o, "to_ms", s.toMs);
        if (n.durationMs > 0) put(o, "duration_ms", n.durationMs);
        put(o, "finished", n.finished || Viewing.finished(s, n.durationMs));
        if (s.rolledIntoNext()) put(o, "rolled_on", true);
        putNamed(o, n);
        if (Viewing.notEmpty(s.mediaId)) put(o, "media_id", s.mediaId);
        JSONObject from = launchFor(s, n);
        if (from != null) {
            put(o, "from", from.optString("source"));
            if (from.has("key")) put(o, "from_key", from.optString("key"));
        }
        if (backfill) put(o, "backfill", true);
        append(o);

        List<Waiting> run = unnamed.get(s.pkg);
        if (!"none".equals(n.by)) nameRunBefore(s, n);
        if ("none".equals(n.by) && s.rolledIntoNext()) {
            if (run == null) unnamed.put(s.pkg, run = new ArrayList<>());
            if (!run.isEmpty() && run.get(run.size() - 1).s.next != s) run.clear();
            run.add(new Waiting(id, s));
        } else if ("none".equals(n.by) && run != null) {
            run.clear();
        }
    }

    /** Unnamed sessions that rolled, one into the next, into this named episode were the episodes before it. */
    private void nameRunBefore(Viewing.Session s, Viewing.Named n) {
        List<Waiting> run = unnamed.get(s.pkg);
        if (run == null || run.isEmpty()) return;
        if (run.get(run.size() - 1).s.next == s) {
            Viewing.Named later = n;
            for (int i = run.size() - 1; i >= 0; i--) {
                Viewing.Named prev = Viewing.before(later);
                if (prev == null) break;
                JSONObject u = Signals.with("type", "update", "id", run.get(i).id, "t", System.currentTimeMillis(),
                        "finished", true);
                putNamed(u, prev);
                append(u);
                later = prev;
            }
        }
        run.clear();
    }

    // ---- Where a viewing came from ----

    /** A viewing that starts this soon after Telly opened its app counts as opened from Telly. */
    private static final long LAUNCH_WINDOW_MS = 10 * 60_000;
    private static final int LAUNCHES_KEPT = 100;

    /**
     * Telly opened a title in its app (from Pick Tonight, or Home's hero): remembered for a while, so the viewing that
     * follows can say where it came from. Kept in a short list rather than only the latest, so a rebuild can match too.
     */
    static void launched(Context ctx, Discovery.Pick p, String source) {
        if (p == null || p.service == null) return;
        android.content.SharedPreferences prefs = ctx.getSharedPreferences("launches", Context.MODE_PRIVATE);
        synchronized (History.class) {
            org.json.JSONArray list;
            try {
                list = new org.json.JSONArray(prefs.getString("list", "[]"));
            } catch (JSONException e) {
                list = new org.json.JSONArray();
            }
            list.put(Signals.with("t", System.currentTimeMillis(), "pkg", p.service.pkg, "title", p.title,
                    "key", p.key, "source", source));
            org.json.JSONArray kept = new org.json.JSONArray();
            for (int i = Math.max(0, list.length() - LAUNCHES_KEPT); i < list.length(); i++) kept.put(list.opt(i));
            prefs.edit().putString("list", kept.toString()).apply();
        }
    }

    /**
     * The launch a viewing followed: the latest one in the same app shortly before the run of episodes it belongs to
     * began (so a binge carries it), whose title matches the one the app named. Null when it wasn't opened from Telly,
     * or the app didn't say what was playing.
     */
    private JSONObject launchFor(Viewing.Session s, Viewing.Named n) {
        Viewing.Session first = s;
        while (first.prev != null) first = first.prev;
        org.json.JSONArray list;
        try {
            list = new org.json.JSONArray(ctx.getSharedPreferences("launches", Context.MODE_PRIVATE)
                    .getString("list", "[]"));
        } catch (JSONException e) {
            return null;
        }
        for (int i = list.length() - 1; i >= 0; i--) {
            JSONObject l = list.optJSONObject(i);
            if (l == null || !s.pkg.equals(l.optString("pkg"))) continue;
            long gap = first.start - l.optLong("t");
            if (gap < -30_000 || gap > LAUNCH_WINDOW_MS) continue;
            // Only a viewing the app named, as the title Telly opened: an unnamed one could be anything in that app.
            if (n.title == null || !PickerActivity.norm(n.title).equals(PickerActivity.norm(l.optString("title"))))
                continue;
            return l;
        }
        return null;
    }

    private static void putNamed(JSONObject o, Viewing.Named n) {
        put(o, "named_by", n.by);
        put(o, "kind", n.kind);
        if (n.title != null) put(o, "title", n.title);
        if (n.season >= 0) put(o, "season", n.season);
        if (n.episode >= 0) put(o, "episode", n.episode);
        if (n.episodeTitle != null) put(o, "episode_title", n.episodeTitle);
        if (n.channel != null) put(o, "channel", n.channel);
        if (n.poster != null) put(o, "poster", n.poster);
    }

    private String appLabel(String pkg) {
        Service svc = Service.ofPackage(pkg);
        if (svc != null) return svc.label;
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    // ---- Surviving a restart mid-watch ----

    private void checkpoint(long now) {
        lastCheckpoint = now;
        org.json.JSONArray a = new org.json.JSONArray();
        for (Viewing.Session s : live.openSessions()) a.put(toJson(s));
        File f = new File(ctx.getFilesDir(), OPEN_FILE);
        try (FileWriter w = new FileWriter(f, false)) {
            w.write(a.toString());
        } catch (IOException e) {
            Log.w(TAG, "checkpoint failed: " + e.getMessage());
        }
    }

    private void clearCheckpoint() {
        File f = new File(ctx.getFilesDir(), OPEN_FILE);
        if (f.exists()) f.delete();
    }

    /** Sessions open when Telly last stopped: closed where they were last seen. */
    private void restoreOpen() {
        File f = new File(ctx.getFilesDir(), OPEN_FILE);
        if (!f.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            org.json.JSONArray a = new org.json.JSONArray(r.readLine());
            for (int i = 0; i < a.length(); i++) {
                Viewing.Session s = fromJson(a.getJSONObject(i));
                s.end = s.lastAt;
                if (s.toMs < 0) s.toMs = s.lastPos;
                s.closed = true;
                closed(s);
            }
        } catch (Exception e) {
            Log.w(TAG, "could not restore open sessions: " + e);
        }
        f.delete();
    }

    private static JSONObject toJson(Viewing.Session s) {
        return Signals.with("pkg", s.pkg, "start", s.start, "lastAt", s.lastAt, "played", s.playedMs,
                "from", s.fromMs, "pos", s.lastPos, "dur", s.durationMs, "title", str(s.title),
                "subtitle", str(s.subtitle), "artist", str(s.artist), "media", str(s.mediaId),
                "show", str(s.screenShow), "sseason", s.screenSeason, "sepisode", s.screenEpisode,
                "sname", str(s.screenEpisodeTitle));
    }

    private static Viewing.Session fromJson(JSONObject j) {
        Viewing.Session s = new Viewing.Session();
        s.pkg = j.optString("pkg");
        s.start = j.optLong("start");
        s.lastAt = j.optLong("lastAt");
        s.playedMs = j.optLong("played");
        s.fromMs = j.optLong("from", -1);
        s.lastPos = j.optLong("pos", -1);
        s.durationMs = j.optLong("dur", -1);
        s.title = nul(j.optString("title"));
        s.subtitle = nul(j.optString("subtitle"));
        s.artist = nul(j.optString("artist"));
        s.mediaId = nul(j.optString("media"));
        s.screenShow = nul(j.optString("show"));
        s.screenSeason = j.optInt("sseason", -1);
        s.screenEpisode = j.optInt("sepisode", -1);
        s.screenEpisodeTitle = nul(j.optString("sname"));
        return s;
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }

    private static String nul(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    // ---- One-time backfill from the playback log Telly kept before history existed ----

    private void backfillOnce() {
        SharedPreferences prefs = ctx.getSharedPreferences("history", Context.MODE_PRIVATE);
        if (prefs.getBoolean("backfilled", false)) return;
        long began = System.currentTimeMillis();
        List<Viewing.Session> found = new ArrayList<>();
        Viewing replay = new Viewing(found::add);
        long last = 0;
        for (String name : new String[]{"now_playing.old.jsonl", RAW_FILE}) {
            File f = new File(ctx.getFilesDir(), name);
            if (!f.exists()) continue;
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                for (String line; (line = r.readLine()) != null; ) {
                    Viewing.Update u = parseRaw(line);
                    if (u == null || u.t < last) continue;
                    replay.tick(u.t);
                    replay.feed(u);
                    last = u.t;
                }
            } catch (IOException e) {
                Log.w(TAG, "backfill could not read " + name + ": " + e.getMessage());
            }
        }
        // What's playing now is the live session's to record, not the backfill's.
        java.util.Set<String> playing = new java.util.HashSet<>();
        for (Viewing.Session s : live.openSessions()) playing.add(s.pkg);
        replay.closeAll(last, playing);
        List<WatchItem> rows = WatchNextRepo.readAll(ctx);
        int kept = 0;
        for (Viewing.Session s : found) {
            if (Viewing.isTrailer(s) || (!Viewing.worthKeeping(s) && s.prev == null)) continue;
            write(s, rows, true);
            if (Viewing.worthKeeping(s)) kept++;
        }
        unnamed.clear();
        prefs.edit().putBoolean("backfilled", true).apply();
        Log.i(TAG, "backfill: " + kept + " of " + found.size() + " sessions kept, "
                + (System.currentTimeMillis() - began) + " ms");
    }

    /** What's being watched right now and what's waiting to be named, one line each, for the dump. */
    List<String> describe() {
        List<String> out = new ArrayList<>();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        h.post(() -> {
            long now = System.currentTimeMillis();
            for (Viewing.Session s : live.openSessions())
                out.add(String.format(java.util.Locale.US, "open: %s since %ds ago, played %ds, at %ds, state %d, %s",
                        s.pkg, (now - s.start) / 1000, s.playedMs / 1000, s.positionAt(now) / 1000, s.state,
                        Viewing.notEmpty(s.title) ? s.title : Viewing.notEmpty(s.screenShow) ? s.screenShow + " (screen)" : "unnamed"));
            for (Viewing.Session s : pending)
                out.add("to name: " + s.pkg + " ended " + (now - s.end) / 1000 + "s ago");
            done.countDown();
        });
        try {
            done.await(2, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return out;
    }

    /** Throws away the history and builds it again from the raw playback log. Only the adb dump asks for this. */
    void rebuild() {
        h.post(() -> {
            file(ctx).delete();
            unnamed.clear();
            ctx.getSharedPreferences("history", Context.MODE_PRIVATE).edit().putBoolean("backfilled", false).commit();
            backfillOnce();
        });
    }

    /** A line of the old now-playing log, as the update the listener would have sent. */
    static Viewing.Update parseRaw(String line) {
        try {
            JSONObject j = new JSONObject(line);
            Viewing.Update u = new Viewing.Update();
            u.pkg = j.optString("pkg", null);
            u.t = j.optLong("t");
            u.state = j.optInt("state", Viewing.STATE_NONE);
            u.position = j.optLong("position", -1);
            u.duration = j.optLong("duration", -1);
            u.title = j.has("title") ? j.optString("title") : null;
            u.subtitle = j.has("subtitle") ? j.optString("subtitle") : null;
            u.artist = j.has("artist") ? j.optString("artist") : null;
            u.mediaId = j.has("media_id") ? j.optString("media_id") : null;
            u.newSession = "seen".equals(j.optString("why"));
            return u.pkg == null || u.t <= 0 ? null : u;
        } catch (JSONException e) {
            return null;
        }
    }

    // ---- The file ----

    private void append(JSONObject o) {
        File f = new File(ctx.getFilesDir(), FILE);
        try {
            if (f.length() > MAX_BYTES) trim(f);
        } catch (IOException e) {
            Log.w(TAG, "could not trim: " + e.getMessage());
        }
        appendTo(f, o.toString());
        Log.i(TAG, o.toString());
    }

    private static void appendTo(File f, String line) {
        try (FileWriter w = new FileWriter(f, true)) {
            w.write(line);
            w.write('\n');
        } catch (IOException e) {
            Log.w(TAG, "could not write " + f.getName() + ": " + e.getMessage());
        }
    }

    private static void trim(File f) throws IOException {
        byte[] keep;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(r.length() / 2);
            r.readLine();
            keep = new byte[(int) (r.length() - r.getFilePointer())];
            r.readFully(keep);
        }
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f, false)) {
            out.write(keep);
        }
    }

    static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE);
    }

    /**
     * Folds the file into one entry per watch (updates applied, oldest first), plus marks, leaving out what was
     * removed. For the dump and the Watch History page. Reads the file on the caller's thread: call it off the main one.
     */
    static List<JSONObject> read(Context ctx) {
        Map<String, JSONObject> byId = new LinkedHashMap<>();
        List<JSONObject> out = new ArrayList<>();
        java.util.Set<String> removed = new java.util.HashSet<>();
        File f = file(ctx);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String line; (line = r.readLine()) != null; ) {
                JSONObject j;
                try {
                    j = new JSONObject(line);
                } catch (JSONException e) {
                    continue;
                }
                String type = j.optString("type");
                if ("watch".equals(type)) {
                    byId.put(j.optString("id"), j);
                    out.add(j);
                } else if ("update".equals(type)) {
                    JSONObject w = byId.get(j.optString("id"));
                    if (w == null) continue;
                    java.util.Iterator<String> keys = j.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        if (!k.equals("type") && !k.equals("id") && !k.equals("t")) put(w, k, j.opt(k));
                    }
                } else if ("marked".equals(type)) {
                    if (!j.has("id")) put(j, "id", "marked@" + j.optLong("t"));
                    out.add(j);
                } else if ("remove".equals(type)) {
                    removed.add(j.optString("id"));
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "could not read history: " + e.getMessage());
        }
        if (!removed.isEmpty()) out.removeIf(j -> removed.contains(j.optString("id")));
        return out;
    }

    private static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (JSONException ignored) {
            // Keys are literals and values plain; this doesn't happen.
        }
    }
}
