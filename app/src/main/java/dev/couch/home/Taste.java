package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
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
        String id = PickerActivity.norm(title);
        if (id.isEmpty()) return null;
        int now = of(ctx, title) == mark ? NONE : mark;
        SharedPreferences.Editor ed = prefs(ctx).edit();
        if (now == NONE) ed.remove(id);
        else {
            try {
                JSONObject o = new JSONObject().put("v", now).put("title", title).put("t", System.currentTimeMillis());
                if (key != null && !key.isEmpty()) o.put("key", key);
                ed.putString(id, o.toString());
            } catch (Exception ignored) {
                return null;
            }
        }
        ed.apply();
        JSONObject extra = Signals.with("title", title);
        try {
            if (key != null && !key.isEmpty()) extra.put("key", key);
        } catch (Exception ignored) {
            // Logged without the key.
        }
        Signals.log(ctx, now == LIKE ? "liked" : now == DISLIKE ? "disliked" : "unrated", pick, where,
                pick == null ? extra : null);
        return now == LIKE ? "Liked " + title : now == DISLIKE ? "Disliked " + title : "Cleared your rating";
    }

    /** Like and Dislike as menu rows, the current one ticked; {@code said} shows the result. */
    static List<TvMenu.Item> items(Context ctx, String title, String key, Discovery.Pick pick, String where,
            java.util.function.Consumer<String> said) {
        int mark = of(ctx, title);
        List<TvMenu.Item> out = new ArrayList<>();
        out.add(TvMenu.Item.choice("Like", mark == LIKE, () -> said.accept(set(ctx, title, key, pick, LIKE, where))));
        out.add(TvMenu.Item.choice("Dislike", mark == DISLIKE,
                () -> said.accept(set(ctx, title, key, pick, DISLIKE, where))));
        return out;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
