package dev.couch.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

/**
 * Prints what Couch sees to logcat (tag CouchDump), for diagnosing on the TV without a debuggable build: every Watch
 * Next row and whether Home shows it, and the latest now-playing records. Only adb can send it (DUMP permission):
 * {@code adb shell am broadcast -a dev.couch.home.DUMP -n dev.couch.home/.DumpReceiver}
 */
public final class DumpReceiver extends BroadcastReceiver {
    /** Quiet mode switches itself off after this long, so a forgotten test never leaves the family's trailers silent. */
    private static final long QUIET_MS = 2 * 60 * 60 * 1000L;

    /**
     * Whether Telly's own players (Pick Tonight's trailers, the full-screen trailer) should stay muted: set over adb
     * while an agent tests on the TV, because the box can't reliably mute the TV itself (its mute key goes to the TV
     * over HDMI-CEC as a toggle, with no way to read it back).
     */
    static boolean quiet(Context ctx) {
        return System.currentTimeMillis() < ctx.getSharedPreferences("testing", Context.MODE_PRIVATE)
                .getLong("quiet_until", 0);
    }

    static void setQuiet(Context ctx, boolean on) {
        ctx.getSharedPreferences("testing", Context.MODE_PRIVATE).edit()
                .putLong("quiet_until", on ? System.currentTimeMillis() + QUIET_MS : 0).apply();
    }

    private static final String TAG = "CouchDump";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        // Testing on the TV: {@code --ez quiet true} plays Telly's trailers muted, {@code false} brings the sound back.
        if (intent.hasExtra("quiet")) {
            setQuiet(ctx, intent.getBooleanExtra("quiet", false));
            Log.i(TAG, "quiet: " + quiet(ctx));
            return;
        }
        // While history is young: {@code --ez rebuild_history true} rebuilds it from the raw log, then dump again.
        if (intent.getBooleanExtra("rebuild_history", false)) {
            History.get(ctx).rebuild();
            return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                dump(ctx.getApplicationContext());
            } finally {
                pending.finish();
            }
        }).start();
    }

    private static void dump(Context ctx) {
        long now = System.currentTimeMillis();
        List<WatchItem> rows = WatchNextRepo.readAll(ctx);
        List<WatchItem> kept = WatchNext.filter(rows, now);
        Map<String, Long> hidden = HiddenWatch.load(ctx);
        Log.i(TAG, "watch next: " + rows.size() + " rows, permission=" + WatchNextRepo.hasPermission(ctx));
        for (WatchItem it : rows) {
            String why;
            if (!kept.contains(it)) why = "dropped by filter";
            else if (HiddenWatch.hidden(hidden, it)) why = "removed by viewer";
            else if (it.type != WatchItem.TYPE_CONTINUE && it.type != WatchItem.TYPE_NEXT) why = "type not shown";
            else why = "SHOWN";
            Log.i(TAG, String.format(java.util.Locale.US, "  %s | type=%d | %s | S%s E%s | %s | %d%% of %d | %.1f days ago (%s) | %s",
                    it.pkg, it.type, it.title, it.season, it.episode, it.episodeTitle,
                    it.durationMs > 0 ? Math.round(100f * Math.max(0, it.positionMs) / it.durationMs) : -1,
                    it.durationMs,
                    it.lastEngagementMs > 0 ? (now - it.lastEngagementMs) / 86_400_000f : -1f,
                    new java.text.SimpleDateFormat("MMM d HH:mm:ss", java.util.Locale.US).format(new java.util.Date(it.lastEngagementMs)),
                    why));
        }
        dumpSignals(ctx);
        dumpHistory(ctx);
        File f = new File(ctx.getFilesDir(), "now_playing.jsonl");
        Log.i(TAG, "now playing: " + (f.exists() ? f.length() + " bytes" : "no file"));
        if (!f.exists()) return;
        Deque<String> tail = new ArrayDeque<>();
        // Per app: records, records with a title, playing records, and the titles seen.
        Map<String, int[]> counts = new java.util.TreeMap<>();
        Map<String, java.util.Set<String>> titles = new java.util.TreeMap<>();
        String first = null, last = null;
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String line; (line = r.readLine()) != null; ) {
                tail.addLast(line);
                if (tail.size() > 40) tail.removeFirst();
                try {
                    org.json.JSONObject j = new org.json.JSONObject(line);
                    String pkg = j.optString("pkg");
                    String title = j.optString("title", "").trim();
                    if (title.isEmpty()) title = j.optString("display_title", "").trim();
                    int[] c = counts.computeIfAbsent(pkg, k -> new int[3]);
                    c[0]++;
                    if (!title.isEmpty() && !"null".equals(title)) {
                        c[1]++;
                        java.util.Set<String> t = titles.computeIfAbsent(pkg, k -> new java.util.LinkedHashSet<>());
                        if (t.size() < 12) t.add(title + (j.optString("subtitle").isEmpty() ? "" : " / " + j.optString("subtitle")));
                    }
                    if (j.optString("state").contains("PLAYING") || "3".equals(j.optString("state"))) c[2]++;
                    long t = j.optLong("t");
                    if (first == null) first = String.valueOf(t);
                    last = String.valueOf(t);
                } catch (Exception ignored) {
                    // a torn line
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "could not read now playing: " + e);
        }
        Log.i(TAG, "now playing from " + first + " to " + last);
        for (Map.Entry<String, int[]> e : counts.entrySet()) {
            int[] c = e.getValue();
            Log.i(TAG, "  " + e.getKey() + ": " + c[0] + " records, " + c[1] + " with a title, " + c[2] + " playing");
            java.util.Set<String> t = titles.get(e.getKey());
            if (t != null) for (String title : t) Log.i(TAG, "      " + title);
        }
        for (String line : tail) Log.i(TAG, "np " + line);
    }

    /** The watch history, folded: how many entries, then the latest 60 by start, one line each. */
    private static void dumpHistory(Context ctx) {
        File f = History.file(ctx);
        List<org.json.JSONObject> all = History.read(ctx);
        Log.i(TAG, "history: " + (f.exists() ? f.length() + " bytes, " : "no file, ") + all.size() + " entries");
        for (String line : History.get(ctx).describe()) Log.i(TAG, "  " + line);
        java.text.SimpleDateFormat when = new java.text.SimpleDateFormat("MMM d HH:mm", java.util.Locale.US);
        all.sort((x, y) -> Long.compare(x.optLong("start", x.optLong("t")), y.optLong("start", y.optLong("t"))));
        for (org.json.JSONObject j : all.subList(Math.max(0, all.size() - 60), all.size())) {
            if ("marked".equals(j.optString("type"))) {
                Log.i(TAG, "  " + when.format(new java.util.Date(j.optLong("t"))) + " | marked watched | " + j.optString("title"));
                continue;
            }
            String ep = j.has("episode") ? " S" + j.optInt("season") + "E" + j.optInt("episode") : "";
            String epName = j.optString("episode_title", "");
            Log.i(TAG, String.format(java.util.Locale.US, "  %s | %s | %s%s%s%s | %s | played %dm | %s→%s of %s | %s%s",
                    when.format(new java.util.Date(j.optLong("start"))), j.optString("app"),
                    j.optString("title", "(unnamed)"), ep, epName.isEmpty() ? "" : " \"" + epName + "\"",
                    j.has("channel") ? " · " + j.optString("channel") : "",
                    j.optString("kind"), j.optLong("played_ms") / 60000, clock(j.optLong("from_ms", -1)),
                    clock(j.optLong("to_ms", -1)), clock(j.optLong("duration_ms", -1)),
                    j.optBoolean("finished") ? "finished" : "partway", " · by " + j.optString("named_by")
                            + (j.optBoolean("backfill") ? " · backfill" : "")));
        }
    }

    private static String clock(long ms) {
        if (ms < 0) return "?";
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Telly's own activity log (Signals): counts per event, then the latest few lines. */
    private static void dumpSignals(Context ctx) {
        File f = Signals.file(ctx);
        Log.i(TAG, "signals: " + (f.exists() ? f.length() + " bytes" : "no file"));
        if (!f.exists()) return;
        Map<String, Integer> counts = new java.util.TreeMap<>();
        Deque<String> tail = new ArrayDeque<>();
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String line; (line = r.readLine()) != null; ) {
                try {
                    String event = new org.json.JSONObject(line).optString("event");
                    counts.merge(event, 1, Integer::sum);
                } catch (org.json.JSONException ignored) {
                    // A torn line; skip it.
                }
                tail.addLast(line);
                if (tail.size() > 15) tail.removeFirst();
            }
        } catch (java.io.IOException e) {
            Log.i(TAG, "  unreadable: " + e.getMessage());
            return;
        }
        Log.i(TAG, "  " + counts);
        for (String line : tail) Log.i(TAG, "  " + line);
    }
}
