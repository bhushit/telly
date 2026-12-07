package dev.couch.home;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * One TMDB match per title for Watch History, shared by its posters and its side panel so both describe the same
 * title. A show is searched as TV; anything else across films and TV (an unnamed kind may well be a show). Matches
 * and details are kept for 12 hours (a launcher runs for weeks, and "arrives Dec 11" goes stale); a title TMDB can't
 * find is remembered for 30 minutes, so it isn't searched on every open. Lookups run on their own threads, never
 * behind the page's work.
 */
final class TitleLookup {
    private static final String TAG = "CouchHistory";
    private static final long KEEP_MS = 12 * 3600_000L, MISS_MS = 30 * 60_000L;
    private static final String PROFILE = "https://image.tmdb.org/t/p/w185";
    /** How many of the cast the panel offers. */
    static final int CAST = 10;

    private TitleLookup() {}

    /** TMDB's search result for a title: its key ("tv/1399"), whether it's a show, its poster. */
    static final class Match {
        final String key, poster;
        final boolean show;
        final long at = System.currentTimeMillis();

        Match(String key, String poster, boolean show) {
            this.key = key;
            this.poster = poster;
            this.show = show;
        }
    }

    /** What the panel shows: the match's details, a show's season facts, and the top cast (id, name, photo). */
    static final class Details {
        final Match match;
        Discovery.Pick pick;
        TitleFacts facts;
        final List<String[]> people = new ArrayList<>();
        boolean castDone;
        final long at = System.currentTimeMillis();

        Details(Match match) {
            this.match = match;
        }
    }

    /** A miss, remembered briefly. */
    private static final Match NONE = new Match(null, "", false);
    private static final Map<String, Match> MATCHES = new ConcurrentHashMap<>();
    private static final Map<String, Details> DETAILS = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The cache key: "tv|grey's anatomy" or "multi|dune". */
    static String id(boolean show, String title) {
        return (show ? "tv" : "multi") + "|" + title.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean fresh(long at, long keep) {
        return System.currentTimeMillis() - at < keep;
    }

    /** The match, searching TMDB if needed. Blocks: call it off the main thread. Null when TMDB has nothing. */
    static Match match(boolean show, String title) {
        String id = id(show, title);
        Match known = MATCHES.get(id);
        if (known != null && fresh(known.at, known == NONE || known.key == null ? MISS_MS : KEEP_MS))
            return known.key == null ? null : known;
        Match found = null;
        try {
            JSONObject page = Discovery.tmdb("search/" + (show ? "tv" : "multi")
                    + "?include_adult=false&language=en-US&page=1&query=" + Uri.encode(title));
            JSONArray results = page.optJSONArray("results");
            for (int i = 0; results != null && i < results.length() && found == null; i++) {
                JSONObject r = results.getJSONObject(i);
                String media = r.optString("media_type", show ? "tv" : "");
                if (!media.equals("tv") && !media.equals("movie")) continue;
                String poster = r.isNull("poster_path") ? "" : Discovery.POSTER + r.optString("poster_path");
                found = new Match(media + "/" + r.optInt("id"), poster, media.equals("tv"));
            }
        } catch (Exception e) {
            Log.i(TAG, "No TMDB match for " + title + ": " + e.getClass().getSimpleName());
            // A failed request (not a miss) isn't remembered, so the next open tries again.
            return null;
        }
        MATCHES.put(id, found == null ? new Match(null, "", false) : found);
        return found;
    }

    /** What's already known about a title, if still fresh. */
    static Details cached(boolean show, String title) {
        Details d = DETAILS.get(id(show, title));
        return d != null && d.castDone && fresh(d.at, KEEP_MS) ? d : null;
    }

    /**
     * Looks the title up for the panel. {@code then} runs on the main thread, twice when TMDB answers: with the
     * details and season facts, then again once the cast is in; once with null when TMDB has nothing.
     */
    static void details(Context ctx, boolean show, String title, java.util.function.Consumer<Details> then) {
        Details known = cached(show, title);
        if (known != null) {
            then.accept(known);
            return;
        }
        Context app = ctx.getApplicationContext();
        POOL.execute(() -> {
            Match m = match(show, title);
            if (m == null) {
                MAIN.post(() -> then.accept(null));
                return;
            }
            Details d = new Details(m);
            try {
                Set<String> installed = new HashSet<>();
                for (AppsRepo.App a : AppsRepo.load(app)) installed.add(a.pkg);
                d.pick = Discovery.details(m.key, installed);
                if (m.show) d.facts = TitleFacts.parse(Discovery.tmdb(m.key + "?language=en-US"));
            } catch (Exception e) {
                Log.i(TAG, "No TMDB details for " + title + ": " + e.getClass().getSimpleName());
            }
            MAIN.post(() -> then.accept(d));
            try {
                JSONArray cast = Discovery.tmdb(m.key + (m.show ? "/aggregate_credits" : "/credits") + "?language=en-US")
                        .optJSONArray("cast");
                for (int i = 0; cast != null && i < cast.length() && d.people.size() < CAST; i++) {
                    JSONObject who = cast.getJSONObject(i);
                    String n = who.optString("name", "");
                    if (n.isEmpty() || who.optInt("id") <= 0) continue;
                    d.people.add(new String[] {String.valueOf(who.optInt("id")), n,
                            who.isNull("profile_path") ? "" : PROFILE + who.optString("profile_path")});
                }
            } catch (Exception e) {
                Log.i(TAG, "No TMDB cast for " + title + ": " + e.getClass().getSimpleName());
            }
            d.castDone = true;
            if (d.pick != null) DETAILS.put(id(show, title), d);
            MAIN.post(() -> then.accept(d));
        });
    }
}
