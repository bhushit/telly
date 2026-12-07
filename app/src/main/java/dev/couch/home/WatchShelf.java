package dev.couch.home;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Sorts the watch history into what the Watch History page shows: months, newest first, each a row of cards. A card
 * is one show or film that month (a binge is one card: "Abbott Elementary · 6 episodes"), all of that month's YouTube
 * in one, and each app's unnamed viewing in one, so nothing watched is hidden. Plain Java, for tests.
 */
final class WatchShelf {
    private WatchShelf() {}

    static final String SHOW = "show", FILM = "film", YOUTUBE = "youtube", APP = "app", MARKED = "marked";

    static final class Card {
        String key, title, pkg, kind;
        /** Its history entries, newest first. */
        final List<JSONObject> entries = new ArrayList<>();
        long last, playedMs;
        int episodes, videos, shorts;
        /** Art an app gave us (Continue Watching), until TMDB's poster arrives. */
        String art;
        /** How far into the newest viewing, 0..1, when it was left partway; -1 otherwise. */
        float progress = -1;
    }

    static final class Month {
        int year, month;
        long playedMs;
        final List<Card> cards = new ArrayList<>();

        String label(int thisYear) {
            String name = new java.text.DateFormatSymbols(Locale.US).getMonths()[month];
            return year == thisYear ? name : name + " " + year;
        }
    }

    static long when(JSONObject e) {
        return e.has("start") ? e.optLong("start") : e.optLong("t");
    }

    /** Entries as {@link History#read} gives them (oldest first, updates folded in, removals gone). */
    static List<Month> build(List<JSONObject> entries, TimeZone tz) {
        List<JSONObject> newest = new ArrayList<>(entries);
        newest.sort((a, b) -> Long.compare(when(b), when(a)));
        Map<String, Month> months = new LinkedHashMap<>();
        Map<String, Card> cards = new LinkedHashMap<>();
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        for (JSONObject e : newest) {
            // A season marked as watched belongs to the show's whole story (its panel reads it), not to the month it
            // was marked in: it never makes or reorders a month's card.
            if (e.optBoolean("whole_season")) continue;
            cal.setTimeInMillis(when(e));
            String mk = cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.MONTH);
            Month m = months.get(mk);
            if (m == null) {
                m = new Month();
                m.year = cal.get(Calendar.YEAR);
                m.month = cal.get(Calendar.MONTH);
                months.put(mk, m);
            }
            String key = mk + "|" + cardKey(e);
            Card c = cards.get(key);
            if (c == null) {
                c = new Card();
                c.key = cardKey(e);
                c.pkg = e.optString("pkg", null);
                c.title = title(e);
                c.kind = kindOf(e);
                c.last = when(e);
                cards.put(key, c);
                m.cards.add(c);
            }
            add(c, e);
            m.playedMs += e.optLong("played_ms");
        }
        for (Card c : cards.values()) finish(c);
        return new ArrayList<>(months.values());
    }

    static String cardKey(JSONObject e) {
        String kind = e.optString("kind");
        String pkg = e.optString("pkg");
        if ("short".equals(kind) || "video".equals(kind)) return "yt:" + pkg;
        String title = e.optString("title", "");
        if (!title.isEmpty()) return "t:" + title.trim().toLowerCase(Locale.ROOT);
        return "app:" + pkg;
    }

    private static String title(JSONObject e) {
        String kind = e.optString("kind");
        if ("short".equals(kind) || "video".equals(kind)) return e.optString("app", "YouTube");
        String t = e.optString("title", "");
        return t.isEmpty() ? e.optString("app", "Unnamed") : t;
    }

    private static String kindOf(JSONObject e) {
        String kind = e.optString("kind");
        if ("short".equals(kind) || "video".equals(kind)) return YOUTUBE;
        if ("marked".equals(e.optString("type"))) return MARKED;
        if (e.optString("title", "").isEmpty()) return APP;
        return "episode".equals(kind) ? SHOW : FILM;
    }

    private static void add(Card c, JSONObject e) {
        c.entries.add(e);
        c.playedMs += e.optLong("played_ms");
        if (c.pkg == null && e.has("pkg")) c.pkg = e.optString("pkg");
        // A mark joins the viewings of the same title; viewings decide whether it's a show or a film.
        if (MARKED.equals(c.kind) && "watch".equals(e.optString("type"))) c.kind = kindOf(e);
        if (SHOW.equals(kindOf(e))) c.kind = SHOW;
        if (c.art == null && e.has("poster")) c.art = e.optString("poster");
    }

    private static void finish(Card c) {
        Set<String> eps = new HashSet<>();
        for (JSONObject e : c.entries) {
            if (e.has("episode")) eps.add(e.optInt("season", -1) + "x" + e.optInt("episode"));
            if ("video".equals(e.optString("kind"))) c.videos++;
            if ("short".equals(e.optString("kind"))) c.shorts++;
        }
        c.episodes = eps.size();
        for (JSONObject e : c.entries) {
            if (!"watch".equals(e.optString("type"))) continue;
            long dur = e.optLong("duration_ms", -1), to = e.optLong("to_ms", -1);
            if (!e.optBoolean("finished") && dur > 0 && to >= 0) c.progress = Math.min(1f, (float) to / dur);
            break;
        }
    }

    // ---- Words ----

    /** "45 min", "2 h 15 min", "31 h". */
    static String duration(long ms) {
        long min = Math.round(ms / 60_000.0);
        if (min < 60) return Math.max(1, min) + " min";
        long h = min / 60, m = min % 60;
        if (h >= 10 || m == 0) return Math.round(min / 60.0) + " h";
        return h + " h " + m + " min";
    }

    /** "Dec 5", or "Dec 5, 2025" in another year. */
    static String day(long ms, TimeZone tz, long now) {
        Calendar a = Calendar.getInstance(tz, Locale.US), b = Calendar.getInstance(tz, Locale.US);
        a.setTimeInMillis(ms);
        b.setTimeInMillis(now);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                a.get(Calendar.YEAR) == b.get(Calendar.YEAR) ? "MMM d" : "MMM d, yyyy", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }

    /** What the card was, beneath it when focused: "6 episodes · Dec 3", "S1 E10 · Dec 5", "3 videos · 6 Shorts". */
    static String caption(Card c, TimeZone tz, long now) {
        String what;
        switch (c.kind) {
            case SHOW:
                what = c.episodes > 1 ? c.episodes + " episodes" : episode(c.entries.get(0));
                break;
            case YOUTUBE:
                List<String> parts = new ArrayList<>();
                if (c.videos > 0) parts.add(c.videos + (c.videos == 1 ? " video" : " videos"));
                if (c.shorts > 0) parts.add(c.shorts + (c.shorts == 1 ? " Short" : " Shorts"));
                what = String.join(" · ", parts);
                break;
            case APP:
                what = c.entries.size() + (c.entries.size() == 1 ? " viewing" : " viewings") + ", not named";
                break;
            case MARKED:
                what = "Marked as watched";
                break;
            default:
                what = c.progress >= 0 ? Math.round(c.progress * 100) + "% watched" : "Watched";
        }
        return what.isEmpty() ? day(c.last, tz, now) : what + " · " + day(c.last, tz, now);
    }

    /** "S1 E10", "E10", or "" without an episode. */
    static String episode(JSONObject e) {
        if (!e.has("episode")) return "";
        int s = e.optInt("season", -1);
        return (s >= 0 ? "S" + s + " " : "") + "E" + e.optInt("episode");
    }

    /** One viewing in the card's list: its name ("S1 E10 · Chapter 10", a video's title, "Short"). */
    static String entryName(JSONObject e) {
        if ("marked".equals(e.optString("type")))
            return e.optBoolean("whole_season") ? "Season " + e.optInt("season") + " · marked as watched" : "Marked as watched";
        if ("short".equals(e.optString("kind"))) return "A Short";
        String ep = episode(e);
        String name = e.optString("episode_title", "");
        // "Episode 3" or "Chapter 10" adds nothing to "S1 E3".
        boolean generic = name.isEmpty() || name.matches("(?i)(episode|chapter) \\d+");
        if (!ep.isEmpty()) return generic ? ep : ep + " · " + name;
        if ("video".equals(e.optString("kind"))) {
            String ch = e.optString("channel", "");
            return ch.isEmpty() ? e.optString("title") : e.optString("title") + " · " + ch;
        }
        return e.optString("title", e.optString("app", "Viewing"));
    }

    /** Its details: "Fri, Dec 5 · 9:10 pm · 30 min · Finished". */
    static String entryDetail(JSONObject e, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEE, MMM d · h:mm a", Locale.US);
        f.setTimeZone(tz);
        String when = f.format(new java.util.Date(when(e))).replace("AM", "am").replace("PM", "pm");
        if (!"watch".equals(e.optString("type"))) return when;
        StringBuilder s = new StringBuilder(when).append(" · ").append(duration(e.optLong("played_ms")));
        long dur = e.optLong("duration_ms", -1), to = e.optLong("to_ms", -1);
        if (e.optBoolean("finished")) s.append(" · Finished");
        else if (dur > 0 && to >= 0) s.append(" · ").append(Math.round(100.0 * Math.min(to, dur) / dur)).append("%");
        String app = e.optString("app", "");
        if (!app.isEmpty()) s.append(" · ").append(app);
        return s.toString();
    }
}
