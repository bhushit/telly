package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/**
 * Like and Dislike: our taste, one mark per title, kept for Personal picks. It only records; it never hides a title
 * (Not Interested does that). Titles are matched by name, so a show liked in Pick Tonight reads as liked in Continue
 * Watching and Watch History too. Every change also goes to the activity log ({@link Signals}).
 */
final class Taste {
    static final int NONE = 0, LIKE = 1, DISLIKE = -1;
    private static final String PREFS = "taste";

    private Taste() {}

    /** The mark on a title: LIKE, DISLIKE or NONE. */
    static int of(Context ctx, String title) {
        if (title == null) return NONE;
        String raw = prefs(ctx).getString(PickerActivity.norm(title), null);
        if (raw == null) return NONE;
        try {
            return new JSONObject(raw).optInt("v", NONE);
        } catch (Exception e) {
            return NONE;
        }
    }

    /**
     * Sets the mark; choosing the mark a title already has clears it. {@code key} is the TMDB key when known, and
     * {@code where} names the screen. Returns what to say ("Liked Severance").
     */
    static String set(Context ctx, String title, String key, Discovery.Pick pick, int mark, String where) {
        int now = of(ctx, title) == mark ? NONE : mark;
        if (!put(ctx, title, key, pick, now, where)) return null;
        return now == LIKE ? "Liked " + title : now == DISLIKE ? "Disliked " + title : "Cleared your rating";
    }

    /** Sets the mark as given (no toggling), saved and logged. False if the title has no usable name. */
    static boolean put(Context ctx, String title, String key, Discovery.Pick pick, int mark, String where) {
        String id = title == null ? "" : PickerActivity.norm(title);
        if (id.isEmpty()) return false;
        SharedPreferences.Editor ed = prefs(ctx).edit();
        if (mark == NONE) ed.remove(id);
        else {
            try {
                JSONObject o = new JSONObject().put("v", mark).put("title", title).put("t", System.currentTimeMillis());
                if (key != null && !key.isEmpty()) o.put("key", key);
                ed.putString(id, o.toString());
            } catch (Exception ignored) {
                return false;
            }
        }
        ed.apply();
        JSONObject extra = Signals.with("title", title);
        try {
            if (key != null && !key.isEmpty()) extra.put("key", key);
        } catch (Exception ignored) {
            // Logged without the key.
        }
        Signals.log(ctx, mark == LIKE ? "liked" : mark == DISLIKE ? "disliked" : "unrated", pick, where,
                pick == null ? extra : null);
        return true;
    }

    /**
     * The thumbs row for a title we've watched: the words say what we thought ("Liked it"), or what the focused thumb
     * will do. Choosing the filled thumb clears it.
     */
    static TvMenu.Item rate(Context ctx, String title, String key, Discovery.Pick pick, String where,
            java.util.function.Consumer<String> said) {
        int mark = of(ctx, title);
        String[] says = {
                mark == LIKE ? "Liked it" : mark == DISLIKE ? "Didn't like it" : "How was it?",
                mark == LIKE ? "Clear your like" : "Liked it",
                mark == DISLIKE ? "Clear your dislike" : "Didn't like it"};
        return TvMenu.Item.thumbs(mark, says, false, m -> {
            String s = set(ctx, title, key, pick, m, where);
            if (s != null) said.accept(s);
        });
    }

    /**
     * Already Watched for a title we haven't watched on this TV: the words mark it watched; a thumb marks it watched
     * and rates it. {@code seen} gets the rating (0 for none) after it's saved.
     */
    static TvMenu.Item seen(Context ctx, String title, String key, Discovery.Pick pick, String where,
            java.util.function.IntConsumer seen) {
        String[] says = {"Already Watched", "Watched, liked it", "Watched, didn't like it"};
        return TvMenu.Item.thumbs(NONE, says, true, m -> {
            if (m != NONE) put(ctx, title, key, pick, m, where);
            seen.accept(m);
        });
    }

    /** "Marked Dune as watched", with the rating if one came with it. */
    static String seenSaid(String title, int mark) {
        return "Marked " + title + " as watched" + (mark == LIKE ? " · liked" : mark == DISLIKE ? " · not liked" : "");
    }

    private static java.util.Set<String> watchedNames = java.util.Collections.emptySet();
    private static long watchedStamp = -1;

    /**
     * Whether Watch History has this title (watched on this TV, or marked as watched), so a rating needs no Already
     * Watched. Reads the history once per change to its file; it is small, so this is fine on the main thread.
     */
    static synchronized boolean watched(Context ctx, String title) {
        if (title == null) return false;
        java.io.File f = History.file(ctx);
        long stamp = f.exists() ? f.lastModified() ^ f.length() : 0;
        if (stamp != watchedStamp) {
            java.util.Set<String> names = new java.util.HashSet<>();
            for (JSONObject e : History.read(ctx)) {
                String t = e.optString("title", "");
                if (!t.isEmpty()) names.add(PickerActivity.norm(t));
            }
            watchedNames = names;
            watchedStamp = stamp;
        }
        return watchedNames.contains(PickerActivity.norm(title));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
