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
    private static final String TAG = "CouchDump";

    @Override
    public void onReceive(Context ctx, Intent intent) {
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
            Log.i(TAG, String.format(java.util.Locale.US, "  %s | type=%d | %s | S%s E%s | %s | %d%% of %d | %.1f days ago | %s",
                    it.pkg, it.type, it.title, it.season, it.episode, it.episodeTitle,
                    it.durationMs > 0 ? Math.round(100f * Math.max(0, it.positionMs) / it.durationMs) : -1,
                    it.durationMs,
                    it.lastEngagementMs > 0 ? (now - it.lastEngagementMs) / 86_400_000f : -1f, why));
        }
        dumpSignals(ctx);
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
