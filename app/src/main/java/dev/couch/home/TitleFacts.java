package dev.couch.home;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What Watch History's side panel says about a show beyond our own viewings: its seasons and episode counts, and
 * what's next for us (the next episode, a new season out, one on the way, or all caught up), from TMDB's details
 * matched against what we watched. Pure, so it can be tested.
 */
final class TitleFacts {
    /** An episode of ours: partway through, or finished. */
    static final int NONE = 0, PART = 1, DONE = 2;
    /** Watched this far, an episode counts as watched even if the app never said it finished. */
    static final double NEARLY_DONE = .85;
    /** In {@link #watched}, the "episode" that stands for a whole season marked as watched. */
    static final int WHOLE = 0;

    /** Whether a season was marked as watched as a whole. */
    static boolean whole(TreeMap<Integer, TreeMap<Integer, Integer>> watched, int season) {
        TreeMap<Integer, Integer> eps = watched.get(season);
        return eps != null && eps.containsKey(WHOLE);
    }

    /** Episodes per season (specials left out), in order. */
    final TreeMap<Integer, Integer> seasons = new TreeMap<>();
    /** When each season began airing (TMDB's "2015-09-24"), where known. */
    final TreeMap<Integer, String> aired = new TreeMap<>();
    /** The latest episode out, and the next one announced (with its date), as {season, episode}; null if unknown. */
    int[] lastAired, nextAir;
    String nextDate = "", status = "";

    /** From TMDB's {@code tv/{id}} details. */
    static TitleFacts parse(JSONObject tv) {
        TitleFacts f = new TitleFacts();
        JSONArray list = tv.optJSONArray("seasons");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject s = list.optJSONObject(i);
            if (s == null || s.optInt("season_number") <= 0 || s.optInt("episode_count") <= 0) continue;
            f.seasons.put(s.optInt("season_number"), s.optInt("episode_count"));
            String date = s.optString("air_date", "");
            if (!s.isNull("air_date") && date.length() >= 4) f.aired.put(s.optInt("season_number"), date);
        }
        JSONObject last = tv.optJSONObject("last_episode_to_air"), next = tv.optJSONObject("next_episode_to_air");
        if (last != null) f.lastAired = new int[] {last.optInt("season_number"), last.optInt("episode_number")};
        if (next != null) {
            f.nextAir = new int[] {next.optInt("season_number"), next.optInt("episode_number")};
            f.nextDate = next.optString("air_date", "");
        }
        f.status = tv.optString("status", "");
        return f;
    }

    /** Our episodes by season: watched if any viewing of it finished (or reached 85%), else partway. */
    static TreeMap<Integer, TreeMap<Integer, Integer>> watched(List<JSONObject> entries) {
        TreeMap<Integer, TreeMap<Integer, Integer>> out = new TreeMap<>();
        for (JSONObject e : entries) {
            int s = e.optInt("season", -1), ep = e.optInt("episode", -1);
            // A season marked as watched (we saw it before Telly): every episode, recorded as episode 0.
            if (s > 0 && e.optBoolean("whole_season")) {
                out.computeIfAbsent(s, k -> new TreeMap<>()).put(WHOLE, DONE);
                continue;
            }
            if (s < 0 || ep < 0) continue;
            Map<Integer, Integer> eps = out.computeIfAbsent(s, k -> new TreeMap<>());
            // Finished, or near enough: apps often stop reporting before the credits.
            long to = e.optLong("to_ms", -1), length = e.optLong("duration_ms", -1);
            boolean nearly = to > 0 && length > 0 && to >= length * NEARLY_DONE;
            int state = e.optBoolean("finished") || nearly ? DONE : PART;
            eps.merge(ep, state, Math::max);
        }
        return out;
    }

    /** What's next, for the row at the top of the panel. */
    static final class Next {
        final String line, detail;
        /** The season the next episode is in, or -1; and whether it's out yet. */
        final int season;
        final boolean out;

        Next(String line, String detail, int season, boolean out) {
            this.line = line;
            this.detail = detail;
            this.season = season;
            this.out = out;
        }
    }

    /**
     * Picks up after the furthest episode we've watched. {@code f} may be null (TMDB couldn't be reached): then only an
     * unfinished episode can be named. {@code app} names where to watch ("Netflix"). Null when there's nothing to say.
     */
    static Next next(TitleFacts f, TreeMap<Integer, TreeMap<Integer, Integer>> watched, String app, long now) {
        if (watched.isEmpty()) return null;
        int s = watched.lastKey(), e = watched.get(s).lastKey();
        boolean whole = whole(watched, s);
        if (whole) e = f != null && f.seasons.containsKey(s) ? outSoFar(f, s, f.seasons.get(s)) : Math.max(e, 1);
        String on = app == null || app.isEmpty() ? "" : "On " + app;
        if (!whole && watched.get(s).get(e) != DONE) return new Next("Finish S" + s + " E" + e, on.isEmpty() ? "Partway through" : "Partway through · " + app, s, true);
        if (f == null) return null;
        int[] cand = null;
        Integer count = f.seasons.get(s);
        if (count != null && e < count) cand = new int[] {s, e + 1};
        else if (f.seasons.higherKey(s) != null) cand = new int[] {f.seasons.higherKey(s), 1};
        boolean newSeason = cand != null && cand[0] != s;
        if (cand != null && f.lastAired != null && compare(cand, f.lastAired) <= 0)
            return new Next("Next: S" + cand[0] + " E" + cand[1], newSeason ? "Season " + cand[0] + " is out" + (on.isEmpty() ? "" : " · " + app) : on,
                    cand[0], true);
        if (f.nextAir != null && (cand == null || compare(cand, f.nextAir) >= 0)) {
            String when = date(f.nextDate, now);
            boolean premiere = f.nextAir[1] == 1;
            return new Next((premiere ? "Season " + f.nextAir[0] : "S" + f.nextAir[0] + " E" + f.nextAir[1])
                    + (when.isEmpty() ? " is coming" : " arrives " + when), "You're caught up till then", f.nextAir[0], false);
        }
        if ("Ended".equals(f.status) || "Canceled".equals(f.status))
            return new Next("You've seen it all", "The series has " + ("Canceled".equals(f.status) ? "been canceled" : "ended"),
                    -1, false);
        return new Next("All caught up", "No new season announced yet", -1, false);
    }

    /**
     * How many of a season's {@code count} episodes are out: all of an earlier season, as far as the latest aired
     * episode in the airing one, none of a later one. Unknown (no TMDB facts): all.
     */
    static int outSoFar(TitleFacts f, int season, int count) {
        if (f == null || f.lastAired == null) return count;
        if (season < f.lastAired[0]) return count;
        if (season == f.lastAired[0]) return Math.min(count, f.lastAired[1]);
        return 0;
    }

    /** One state per episode of a season, for the dots: TMDB's count, or as far as we got when it's unknown. */
    static int[] states(TitleFacts f, TreeMap<Integer, TreeMap<Integer, Integer>> watched, int season) {
        Map<Integer, Integer> eps = watched.get(season);
        int count = f != null && f.seasons.containsKey(season) ? f.seasons.get(season)
                : eps == null || eps.isEmpty() ? 0 : ((TreeMap<Integer, Integer>) eps).lastKey();
        if (eps != null && !eps.isEmpty()) count = Math.max(count, ((TreeMap<Integer, Integer>) eps).lastKey());
        int[] out = new int[count];
        if (whole(watched, season)) {
            // A marked season is watched as far as it's out; episodes still to come stay open.
            java.util.Arrays.fill(out, 0, outSoFar(f, season, count), DONE);
            if (eps != null) for (Map.Entry<Integer, Integer> x : eps.entrySet())
                if (x.getKey() >= 1 && x.getKey() <= count) out[x.getKey() - 1] = Math.max(out[x.getKey() - 1], x.getValue());
            return out;
        }
        if (eps != null) for (Map.Entry<Integer, Integer> x : eps.entrySet())
            if (x.getKey() >= 1 && x.getKey() <= count) out[x.getKey() - 1] = x.getValue();
        return out;
    }

    /** A season's line under its name: "2015 · 24 episodes", or "Coming 2027" for one not out yet. */
    static String seasonLine(TitleFacts f, int season, long now) {
        if (f == null) return "";
        String date = f.aired.get(season);
        Integer eps = f.seasons.get(season);
        String count = eps == null ? "" : eps + (eps == 1 ? " episode" : " episodes");
        if (date == null) return count;
        boolean future = false;
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date);
            future = d != null && d.getTime() > now;
        } catch (Exception ignored) {
            // Leave it as aired.
        }
        String year = date.substring(0, 4);
        if (future) return "Coming " + year;
        return count.isEmpty() ? year : year + " · " + count;
    }

    private static int compare(int[] a, int[] b) {
        return a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]);
    }

    /** "Mar 3", or "Mar 3, 2028" when it isn't within the coming year; "" when TMDB gave no date. */
    static String date(String iso, long now) {
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
            java.util.Date d = in.parse(iso);
            if (d == null) return "";
            boolean soon = d.getTime() - now < 330L * 24 * 3600 * 1000;
            return new java.text.SimpleDateFormat(soon ? "MMM d" : "MMM d, yyyy", Locale.US).format(d);
        } catch (Exception e) {
            return "";
        }
    }
}
