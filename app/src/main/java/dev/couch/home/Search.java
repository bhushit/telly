package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * Search across services: TMDB finds movies, shows and people, then each title's US providers say whether one of
 * our apps carries it. Only titles that can be watched somewhere are kept. Runs off the main thread.
 */
final class Search {
    private Search() {}

    /** One result card: a title (poster) or a person (photo). */
    static final class Result {
        final String key, title, image;
        /** For titles: the installed service that carries it, or null with a note such as "Rent or buy". */
        final Discovery.Service service;
        final String note;
        /** For people: their TMDB id. */
        final int person;

        Result(String key, String title, String image, Discovery.Service service, String note, int person) {
            this.key = key;
            this.title = title;
            this.image = image;
            this.service = service;
            this.note = note;
            this.person = person;
        }

        boolean isPerson() {
            return person > 0;
        }
    }

    /** What a search found, in the rows the page shows. */
    static final class Found {
        final List<Result> ours = new ArrayList<>(), elsewhere = new ArrayList<>(), people = new ArrayList<>();

        boolean isEmpty() {
            return ours.isEmpty() && elsewhere.isEmpty() && people.isEmpty();
        }
    }

    private static final int MAX_TITLES = 16, MAX_PEOPLE = 8, MAX_CREDITS = 24;
    /** Availability by title key, kept while the page is alive so "dun" → "dune" doesn't ask twice. */
    private static final Map<String, Object> WHERE = new ConcurrentHashMap<>();
    private static final Object NOWHERE = new Object();

    /** Movies, shows and people matching {@code query}, in TMDB's order within each row. */
    static Found query(String query, Set<String> installed, ExecutorService pool) throws Exception {
        JSONObject page = Discovery.tmdb("search/multi?include_adult=false&language=en-US&page=1&query="
                + Uri.encode(query));
        JSONArray rows = page.getJSONArray("results");
        List<Result> titles = new ArrayList<>();
        Found found = new Found();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String type = row.optString("media_type");
            if (row.optBoolean("adult")) continue;
            if (type.equals("person")) {
                if (row.isNull("profile_path") || found.people.size() >= MAX_PEOPLE) continue;
                found.people.add(new Result("person/" + row.getInt("id"), row.optString("name"),
                        "https://image.tmdb.org/t/p/w185" + row.getString("profile_path"), null, "",
                        row.getInt("id")));
            } else if ((type.equals("movie") || type.equals("tv")) && titles.size() < MAX_TITLES) {
                Result t = title(type, row);
                if (t != null) titles.add(t);
            }
        }
        place(titles, installed, pool, found);
        return found;
    }

    /** A person's best-known titles that can be watched somewhere, most-voted first. */
    static Found credits(int person, Set<String> installed, ExecutorService pool) throws Exception {
        JSONObject all = Discovery.tmdb("person/" + person + "/combined_credits?language=en-US");
        List<JSONObject> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String part : new String[] {"cast", "crew"}) {
            JSONArray list = all.optJSONArray(part);
            for (int i = 0; list != null && i < list.length(); i++) {
                JSONObject row = list.getJSONObject(i);
                if (part.equals("crew") && !"Director".equals(row.optString("job"))) continue;
                if (part.equals("cast") && appearsAsThemselves(row)) continue;
                String key = row.optString("media_type") + "/" + row.optInt("id");
                if (seen.add(key)) rows.add(row);
            }
        }
        Collections.sort(rows, (a, b) -> Integer.compare(b.optInt("vote_count"), a.optInt("vote_count")));
        List<Result> titles = new ArrayList<>();
        for (JSONObject row : rows) {
            if (titles.size() >= MAX_CREDITS) break;
            Result t = title(row.optString("media_type"), row);
            if (t != null) titles.add(t);
        }
        Found found = new Found();
        place(titles, installed, pool, found);
        return found;
    }

    /** Talk shows, award shows and news, where the person plays themselves. */
    private static boolean appearsAsThemselves(JSONObject row) throws JSONException {
        String role = row.optString("character").toLowerCase(Locale.US);
        if (role.contains("self") || role.contains("himself") || role.contains("herself")) return true;
        JSONArray genres = row.optJSONArray("genre_ids");
        for (int i = 0; genres != null && i < genres.length(); i++) {
            int g = genres.getInt(i);
            if (g == 10767 || g == 10763 || g == 10764) return true; // talk, news, reality
        }
        return false;
    }

    private static Result title(String type, JSONObject row) throws JSONException {
        if (row.isNull("poster_path") || row.optBoolean("adult")) return null;
        String name = type.equals("tv") ? row.optString("name") : row.optString("title");
        if (name.isEmpty()) return null;
        return new Result(type + "/" + row.getInt("id"), name, Discovery.POSTER + row.getString("poster_path"),
                null, "", 0);
    }

    /** Asks for every title's providers at once, then sorts them into our apps and elsewhere. */
    private static void place(List<Result> titles, Set<String> installed, ExecutorService pool, Found found)
            throws Exception {
        List<Future<Object>> answers = new ArrayList<>();
        for (Result t : titles) {
            answers.add(pool.submit(() -> {
                Object known = WHERE.get(t.key);
                if (known != null) return known;
                Discovery.Where w = Discovery.where(t.key, installed);
                Object value = w == null ? NOWHERE : w;
                WHERE.put(t.key, value);
                return value;
            }));
        }
        for (int i = 0; i < titles.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Object a;
            try {
                a = answers.get(i).get();
            } catch (java.util.concurrent.ExecutionException e) {
                continue; // One title's providers failed: leave it out rather than fail the search.
            }
            if (a == NOWHERE) continue;
            Discovery.Where w = (Discovery.Where) a;
            Result t = titles.get(i);
            Result placed = new Result(t.key, t.title, t.image, w.service, w.note, 0);
            (w.service != null ? found.ours : found.elsewhere).add(placed);
        }
    }

    // ---------------------------------------------------------------- recent searches

    private static final int MAX_RECENT = 6;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("search", Context.MODE_PRIVATE);
    }

    static List<String> recent(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(ctx).getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException e) {
            return out;
        }
        return out;
    }

    static void forget(Context ctx) {
        prefs(ctx).edit().remove("recent").apply();
    }

    /** Remembers a search the viewer acted on, most recent first. */
    static void remember(Context ctx, String query) {
        String q = query.trim();
        if (q.length() < 2) return;
        List<String> list = recent(ctx);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).equalsIgnoreCase(q)) list.remove(i);
        list.add(0, q);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        prefs(ctx).edit().putString("recent", new JSONArray(list).toString()).apply();
    }
}
