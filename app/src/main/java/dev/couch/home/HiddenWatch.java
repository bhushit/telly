package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Continue Watching entries the viewer removed from Home. Apps own their entries and Couch can't delete them,
 * so removing hides one here, as Apple TV's "Remove from Up Next" does. It comes back by itself when the
 * viewer watches it again (the app reports newer engagement) or the app moves on to another episode.
 */
final class HiddenWatch {
    private HiddenWatch() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("watch-hidden", Context.MODE_PRIVATE);
    }

    /** Identifies an entry by app, title and episode, so a new episode counts as a new entry. */
    static String key(WatchItem it) {
        return it.pkg + "|" + it.title + "|" + (it.season == null ? "" : it.season.trim()) + "|"
                + (it.episode == null ? "" : it.episode.trim());
    }

    static void hide(Context ctx, WatchItem it) {
        prefs(ctx).edit().putLong(key(it), Math.max(System.currentTimeMillis(), it.lastEngagementMs)).apply();
    }

    static int count(Context ctx) {
        return prefs(ctx).getAll().size();
    }

    /** Brings every removed entry back. */
    static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    static Map<String, Long> load(Context ctx) {
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, ?> e : prefs(ctx).getAll().entrySet())
            if (e.getValue() instanceof Long) out.put(e.getKey(), (Long) e.getValue());
        return out;
    }

    /** True while the entry is hidden: removed, and not watched since. */
    static boolean hidden(Map<String, Long> hidden, WatchItem it) {
        Long at = hidden.get(key(it));
        return at != null && it.lastEngagementMs <= at;
    }

    static List<WatchItem> filter(Map<String, Long> hidden, List<WatchItem> items) {
        List<WatchItem> out = new ArrayList<>();
        for (WatchItem it : items) if (!hidden(hidden, it)) out.add(it);
        return out;
    }
}
