package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Household discovery edition. Only complete editions replace the last successful response. */
final class Discovery {
    static final class Pick {
        final String key, title, genres, description, art, trailer, link;
        final Service service;
        /** Title treatment, US rating and air dates. Empty when TMDB has none. */
        final String logo, rating, since, nextAir, lastAir;
        final boolean premiere;
        /**
         * For titles from saved clips (tools/clips): the YouTube video ID and Instagram Reel shortcode.
         * A YouTube clip can be a long recap. A title can be rent or buy only (then {@link #service} is null).
         */
        final String clip, reel;
        final boolean clipLong, rent;
        /** Portrait poster (TMDB w342), for Search. Empty when unknown. */
        final String poster;

        Pick(
                String key,
                String title,
                String genres,
                String description,
                String art,
                String trailer,
                String link,
                Service service) {
            this(key, title, genres, description, art, trailer, link, service, "", "", "", "", "", false);
        }

        Pick(
                String key,
                String title,
                String genres,
                String description,
                String art,
                String trailer,
                String link,
                Service service,
                String logo,
                String rating,
                String since,
                String nextAir,
                String lastAir,
                boolean premiere) {
            this(key, title, genres, description, art, trailer, link, service, logo, rating, since, nextAir,
                    lastAir, premiere, "", false, false);
        }

        Pick(
                String key,
                String title,
                String genres,
                String description,
                String art,
                String trailer,
                String link,
                Service service,
                String logo,
                String rating,
                String since,
                String nextAir,
                String lastAir,
                boolean premiere,
                String clip,
                boolean clipLong,
                boolean rent) {
            this(key, title, genres, description, art, trailer, link, service, logo, rating, since, nextAir,
                    lastAir, premiere, clip, clipLong, rent, "");
        }

        Pick(
                String key,
                String title,
                String genres,
                String description,
                String art,
                String trailer,
                String link,
                Service service,
                String logo,
                String rating,
                String since,
                String nextAir,
                String lastAir,
                boolean premiere,
                String clip,
                boolean clipLong,
                boolean rent,
                String poster) {
            this(key, title, genres, description, art, trailer, link, service, logo, rating, since, nextAir,
                    lastAir, premiere, clip, clipLong, rent, poster, "");
        }

        Pick(String key, String title, String genres, String description, String art, String trailer,
                String link, Service service, String logo, String rating, String since, String nextAir,
                String lastAir, boolean premiere, String clip, boolean clipLong, boolean rent, String poster,
                String reel) {
            this.poster = poster == null ? "" : poster;
            this.clip = clip;
            this.reel = reel.matches("[A-Za-z0-9_-]{1,64}") ? reel : "";
            this.clipLong = clipLong;
            this.rent = rent;
            this.key = key;
            this.title = title;
            this.genres = genres;
            this.description = description;
            this.art = art;
            this.trailer = trailer;
            this.link = link;
            this.service = service;
            this.logo = logo;
            this.rating = rating;
            this.since = since;
            this.nextAir = nextAir;
            this.lastAir = lastAir;
            this.premiere = premiere;
        }

        boolean isClip() {
            return !clip.isEmpty() || !reel.isEmpty();
        }

        boolean isShow() {
            return key.startsWith("tv/");
        }

        /** "TV Show · Crime · Thriller" */
        String kindAndGenres() {
            String kind = isShow() ? "TV Show" : "Movie";
            return genres.isEmpty() ? kind : kind + " · " + genres;
        }

        /** The one timely fact worth a badge, or "" when nothing is new. */
        String badge(java.time.LocalDate today) {
            java.time.LocalDate next = date(nextAir), last = date(lastAir), first = date(since);
            if (isShow()) {
                if (next != null && !next.isBefore(today)) {
                    long days = java.time.temporal.ChronoUnit.DAYS.between(today, next);
                    String what = premiere ? "New Season " : "New Episode ";
                    if (days == 0) return what + "Today";
                    if (days == 1) return what + "Tomorrow";
                    if (days < 7)
                        return what
                                + next.getDayOfWeek()
                                        .getDisplayName(
                                                java.time.format.TextStyle.FULL,
                                                java.util.Locale.US);
                    if (premiere && days <= 30)
                        return what
                                + next.format(
                                        java.time.format.DateTimeFormatter.ofPattern(
                                                "MMM d", java.util.Locale.US));
                }
                if (first != null && within(first, today, 30)) return "New Series";
                if (last != null && within(last, today, 7)) return "New Episode";
                return "";
            }
            return first != null && within(first, today, 45) ? "New Release" : "";
        }

        /** Card caption for a theatrical release: "In theatres · Dec 19" or "In theatres". */
        String theatreLabel(java.time.LocalDate today) {
            if (service != null) return "In theatres · " + service.label;
            java.time.LocalDate d = date(since);
            if (d == null) return "In theatres";
            return "In theatres · " + shortDate(d, today);
        }

        /** Card caption for an upcoming release or returning show: "New Season · Jan 15" or "Coming Jan 23". */
        String comingLabel(java.time.LocalDate today) {
            if (isShow()) {
                java.time.LocalDate next = date(nextAir);
                if (next != null && !next.isBefore(today)) {
                    String b = badge(today);
                    if (!b.isEmpty()) return b;
                    return (premiere ? "New Season · " : "New Episode · ") + shortDate(next, today);
                }
                return "Returning soon";
            }
            java.time.LocalDate d = date(since);
            if (d != null && !d.isBefore(today)) return "Coming " + shortDate(d, today);
            return "Coming soon";
        }

        private static String shortDate(java.time.LocalDate d, java.time.LocalDate today) {
            String pattern = d.getYear() == today.getYear() ? "MMM d" : "MMM d, yyyy";
            return d.format(java.time.format.DateTimeFormatter.ofPattern(pattern, java.util.Locale.US));
        }

        private static boolean within(java.time.LocalDate d, java.time.LocalDate today, int days) {
            return !d.isAfter(today) && !d.isBefore(today.minusDays(days));
        }

        private static java.time.LocalDate date(String s) {
            if (s == null || s.isEmpty()) return null;
            try {
                return java.time.LocalDate.parse(s);
            } catch (java.time.format.DateTimeParseException e) {
                return null;
            }
        }

        JSONObject json() throws JSONException {
            return new JSONObject()
                    .put("key", key)
                    .put("title", title)
                    .put("genres", genres)
                    .put("description", description)
                    .put("art", art)
                    .put("trailer", trailer)
                    .put("link", link)
                    .put("service", service == null ? "" : service.name())
                    .put("logo", logo)
                    .put("rating", rating)
                    .put("since", since)
                    .put("nextAir", nextAir)
                    .put("lastAir", lastAir)
                    .put("premiere", premiere)
                    .put("clip", clip)
                    .put("reel", reel)
                    .put("clipLong", clipLong)
                    .put("rent", rent)
                    .put("poster", poster);
        }

        static Pick parse(JSONObject j) throws JSONException {
            return new Pick(
                    j.getString("key"),
                    j.getString("title"),
                    j.getString("genres"),
                    j.getString("description"),
                    j.getString("art"),
                    j.optString("trailer"),
                    j.optString("link"),
                    j.optString("service").isEmpty() ? null : Service.valueOf(j.getString("service")),
                    j.optString("logo"),
                    j.optString("rating"),
                    j.optString("since"),
                    j.optString("nextAir"),
                    j.optString("lastAir"),
                    j.optBoolean("premiere"),
                    j.optString("clip"),
                    j.optBoolean("clipLong"),
                    j.optBoolean("rent"),
                    j.optString("poster"), j.optString("reel"));
        }

    }

    private static final long DAY = 86_400_000L;
    /** Bump when Pick gains fields so the cached edition is refetched once. */
    private static final int SCHEMA = 3;
    private static final Pattern CLICKOUT =
            Pattern.compile("href=\"(https://click\\.justwatch\\.com/[^\"]+)\"");

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("discovery-us-v1", Context.MODE_PRIVATE);
    }

    static List<Pick> stored(Context ctx, String name) {
        List<Pick> result = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(name, "[]"));
            for (int i = 0; i < arr.length(); i++) result.add(Pick.parse(arr.getJSONObject(i)));
        } catch (JSONException | IllegalArgumentException e) {
            return Collections.emptyList();
        }
        return result;
    }

    static String encode(List<Pick> picks) {
        JSONArray a = new JSONArray();
        try {
            for (Pick p : picks) a.put(p.json());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return a.toString();
    }

    static void saveList(Context ctx, List<Pick> picks) {
        prefs(ctx).edit().putString("saved", encode(picks)).apply();
    }

    /** The last complete edition, or nothing until the first refresh succeeds. */
    static List<Pick> cached(Context ctx) {
        return stored(ctx, "edition");
    }

    static boolean due(Context ctx) {
        long age = System.currentTimeMillis() - prefs(ctx).getLong("updated", 0);
        boolean stale = age < 0 || age >= DAY || prefs(ctx).getInt("schema", 1) < SCHEMA;
        return !BuildConfig.TMDB_TOKEN.isEmpty() && stale;
    }

    static synchronized List<Pick> refresh(Context ctx) throws Exception {
        if (!due(ctx)) return cached(ctx);
        Map<String, JSONObject> candidates = new LinkedHashMap<>();
        for (int page = 1; page <= 3; page++) {
            JSONObject trends = api("trending/all/week?language=en-US&page=" + page);
            JSONArray rows = trends.getJSONArray("results");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String type = row.optString("media_type");
                if ((type.equals("movie") || type.equals("tv"))
                        && !row.isNull("backdrop_path")
                        && !row.optBoolean("adult"))
                    candidates.put(type + "/" + row.getInt("id"), row);
            }
            if (page >= trends.optInt("total_pages", 1)) break;
        }
        Map<Service, List<Pick>> groups = new LinkedHashMap<>();
        for (Service s : Service.values()) groups.put(s, new ArrayList<>());
        for (Map.Entry<String, JSONObject> entry : candidates.entrySet()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            String key = entry.getKey();
            JSONObject item =
                    api(
                            key
                                    + "?append_to_response=watch%2Fproviders,images,videos,"
                                    + (key.startsWith("tv/") ? "content_ratings" : "release_dates")
                                    + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
            JSONObject us =
                    item.getJSONObject("watch/providers")
                            .getJSONObject("results")
                            .optJSONObject("US");
            if (us == null || us.optJSONArray("flatrate") == null) continue;
            JSONArray offers = us.getJSONArray("flatrate");
            for (Service s : Service.values()) {
                List<Pick> bucket = groups.get(s);
                if (bucket.size() >= 5 || !s.offeredIn(offers)) continue;
                Pick built = build(key, item, s, false, true);
                if (built != null) bucket.add(built);
            }
        }
        // Take one per service each round. Multiple subscriptions can carry the same title.
        List<Pick> edition = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (int i = 0; i < 5; i++)
            for (List<Pick> bucket : groups.values()) {
                if (i < bucket.size() && used.add(bucket.get(i).key)) edition.add(bucket.get(i));
            }
        if (edition.isEmpty()) throw new IOException("No qualifying picks");
        prefs(ctx)
                .edit()
                .putString("edition", encode(edition))
                .putLong("updated", System.currentTimeMillis())
                .putInt("schema", SCHEMA)
                .apply();
        Log.i("CouchDiscovery", "Refreshed US edition: " + edition.size() + " titles");
        return edition;
    }

    // ---------------------------------------------------------------- Pick Tonight's wider pool

    /** Pages of each kind (movies, shows) to take from TMDB's discover lists, 20 titles a page. */
    private static final int POOL_PAGES = 3;
    private static final int POOL_SCHEMA = 1;

    /** Popular movies and shows streaming on our services, with trailers: the wider list behind Pick Tonight. */
    static List<Pick> pool(Context ctx) {
        return stored(ctx, "pool");
    }

    static boolean poolDue(Context ctx) {
        long age = System.currentTimeMillis() - prefs(ctx).getLong("pool_updated", 0);
        return !BuildConfig.TMDB_TOKEN.isEmpty()
                && (age < 0 || age >= DAY || prefs(ctx).getInt("pool_schema", 0) < POOL_SCHEMA);
    }

    /**
     * Rebuilds the pool: TMDB's most popular movies and shows on our services in the US, each looked up for its
     * trailer, logo and artwork. A few hundred requests, so it runs in the background, at most daily.
     */
    static synchronized List<Pick> refreshPool(Context ctx) throws Exception {
        if (!poolDue(ctx)) return pool(ctx);
        StringBuilder ids = new StringBuilder();
        for (Service s : Service.values())
            for (int id : s.tmdbIds) ids.append(ids.length() == 0 ? "" : "%7C").append(id);
        List<String> keys = new ArrayList<>();
        for (String kind : new String[] {"movie", "tv"})
            for (int page = 1; page <= POOL_PAGES; page++) {
                JSONArray rows = api("discover/" + kind + "?with_watch_providers=" + ids
                        + "&watch_region=US&with_watch_monetization_types=flatrate&sort_by=popularity.desc"
                        + "&include_adult=false&language=en-US&page=" + page).getJSONArray("results");
                for (int i = 0; i < rows.length(); i++) keys.add(kind + "/" + rows.getJSONObject(i).getInt("id"));
            }
        List<Pick> out = new ArrayList<>();
        for (String key : keys) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            try {
                JSONObject item = api(key + "?append_to_response=watch%2Fproviders,images,videos,"
                        + (key.startsWith("tv/") ? "content_ratings" : "release_dates")
                        + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
                JSONObject us = item.getJSONObject("watch/providers").getJSONObject("results").optJSONObject("US");
                JSONArray offers = us == null ? null : us.optJSONArray("flatrate");
                if (offers == null) continue;
                Service service = null;
                for (Service s : Service.values()) if (s.offeredIn(offers)) { service = s; break; }
                if (service == null) continue;
                Pick built = build(key, item, service, false, true);
                if (built != null && !built.trailer.isEmpty()) out.add(built);
            } catch (JSONException | IOException skipped) {
                // One title failing doesn't spoil the rest.
            }
        }
        if (out.isEmpty()) throw new IOException("Empty pool");
        prefs(ctx).edit().putString("pool", encode(out)).putLong("pool_updated", System.currentTimeMillis())
                .putInt("pool_schema", POOL_SCHEMA).apply();
        Log.i("CouchDiscovery", "Refreshed pool: " + out.size() + " titles");
        return out;
    }

    // ---------------------------------------------------------------- In Theatres & Coming Soon

    private static final int THEATRES_SCHEMA = 1;
    private static final int COMING_SCHEMA = 1;

    /** Movies currently playing in US theatres. */
    static List<Pick> inTheatres(Context ctx) {
        return stored(ctx, "theatres");
    }

    static boolean theatresDue(Context ctx) {
        long age = System.currentTimeMillis() - prefs(ctx).getLong("theatres_updated", 0);
        return !BuildConfig.TMDB_TOKEN.isEmpty()
                && (age < 0 || age >= DAY || prefs(ctx).getInt("theatres_schema", 0) < THEATRES_SCHEMA);
    }

    /** Rebuilds the US theatrical list from TMDB now_playing, at most daily. */
    static synchronized List<Pick> refreshInTheatres(Context ctx) throws Exception {
        if (!theatresDue(ctx)) return inTheatres(ctx);
        Set<String> installed = new HashSet<>();
        for (AppsRepo.App a : AppsRepo.load(ctx)) installed.add(a.pkg);
        JSONArray rows = api("movie/now_playing?region=US&language=en-US&page=1").getJSONArray("results");
        List<Pick> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.length() && out.size() < 16; i++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            JSONObject row = rows.getJSONObject(i);
            if (row.optBoolean("adult") || row.isNull("backdrop_path")) continue;
            String key = "movie/" + row.getInt("id");
            if (!seen.add(key)) continue;
            try {
                JSONObject item = api(key + "?append_to_response=watch%2Fproviders,images,videos,release_dates"
                        + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
                Where w = where(item.optJSONObject("watch/providers"), installed);
                Service s = w == null ? null : w.service;
                Pick built = build(key, item, s, w != null && w.rent(), true);
                if (built != null) out.add(built);
            } catch (JSONException | IOException skipped) {
                // One title failing doesn't spoil the rest.
            }
        }
        if (out.isEmpty()) throw new IOException("Empty theatres list");
        prefs(ctx).edit().putString("theatres", encode(out)).putLong("theatres_updated", System.currentTimeMillis())
                .putInt("theatres_schema", THEATRES_SCHEMA).apply();
        Log.i("CouchDiscovery", "Refreshed In Theatres: " + out.size() + " titles");
        return out;
    }

    /** Returning shows the household follows, plus upcoming movies ranked by taste. */
    static List<Pick> comingSoon(Context ctx) {
        return stored(ctx, "coming_soon");
    }

    static boolean comingDue(Context ctx) {
        long age = System.currentTimeMillis() - prefs(ctx).getLong("coming_updated", 0);
        return !BuildConfig.TMDB_TOKEN.isEmpty()
                && (age < 0 || age >= DAY || prefs(ctx).getInt("coming_schema", 0) < COMING_SCHEMA);
    }

    /**
     * Rebuilds Coming Soon: first, returning shows from Watch Later, Watch History and Continue Watching that have an
     * upcoming episode or season on TMDB; then upcoming US movies ranked toward the household's genres.
     */
    static synchronized List<Pick> refreshComingSoon(Context ctx) throws Exception {
        if (!comingDue(ctx)) return comingSoon(ctx);
        java.time.LocalDate today = java.time.LocalDate.now();
        Set<String> installed = new HashSet<>();
        for (AppsRepo.App a : AppsRepo.load(ctx)) installed.add(a.pkg);

        // 1. Returning shows we already follow (saved Watch Later shows + Watch History + Continue Watching).
        Set<String> tvKeys = new java.util.LinkedHashSet<>();
        Map<String, Integer> genreWeights = new java.util.HashMap<>();
        List<Pick> savedList = stored(ctx, "saved");
        List<Pick> clipsList = Clips.cached(ctx);
        for (Pick p : savedList) {
            if (p.isShow()) tvKeys.add(p.key);
            addGenreWeights(genreWeights, p.genres, 3);
        }
        for (Pick p : clipsList) {
            if (p.isShow()) tvKeys.add(p.key);
            addGenreWeights(genreWeights, p.genres, 2);
        }
        for (Pick p : cached(ctx)) addGenreWeights(genreWeights, p.genres, 1);

        // Recent show names from Continue Watching and Watch History, resolved to TMDB tv/{id}.
        Set<String> watchNames = new java.util.LinkedHashSet<>();
        if (WatchNextRepo.hasPermission(ctx))
            for (WatchItem w : WatchNextRepo.read(ctx))
                if (w.title != null && !w.title.trim().isEmpty()) watchNames.add(w.title.trim());
        List<JSONObject> hist = History.read(ctx);
        for (int i = hist.size() - 1; i >= 0 && watchNames.size() < 12; i--) {
            String t = hist.get(i).optString("title", "").trim();
            if (!t.isEmpty()) watchNames.add(t);
        }
        int lookups = 0;
        for (String name : watchNames) {
            if (lookups >= 10 || tvKeys.size() >= 18) break;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            lookups++;
            try {
                JSONArray res = api("search/tv?query=" + Uri.encode(name) + "&language=en-US&page=1")
                        .optJSONArray("results");
                if (res != null && res.length() > 0)
                    tvKeys.add("tv/" + res.getJSONObject(0).getInt("id"));
            } catch (JSONException | IOException ignored) { }
        }

        List<Pick> returning = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (String key : tvKeys) {
            if (returning.size() >= 10) break;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            try {
                JSONObject item = api(key + "?append_to_response=watch%2Fproviders,images,videos,content_ratings"
                        + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
                JSONObject next = item.optJSONObject("next_episode_to_air");
                java.time.LocalDate air = next == null ? null : Pick.date(next.optString("air_date"));
                if (air == null || air.isBefore(today)) continue;
                Where w = where(item.optJSONObject("watch/providers"), installed);
                Service s = w == null ? null : w.service;
                Pick built = build(key, item, s, w != null && w.rent(), true);
                if (built != null && used.add(built.key)) returning.add(built);
            } catch (JSONException | IOException skipped) { }
        }
        returning.sort((a, b) -> a.nextAir.compareTo(b.nextAir));

        // 2. Upcoming US movies (strictly after today, skipping titles already in In Theatres), ranked by taste.
        Set<String> theatreKeys = new HashSet<>();
        for (Pick p : inTheatres(ctx)) theatreKeys.add(p.key);
        List<Pick> upcoming = new ArrayList<>();
        for (int page = 1; page <= 2 && upcoming.size() < 14; page++) {
            JSONArray rows = api("movie/upcoming?region=US&language=en-US&page=" + page).getJSONArray("results");
            for (int i = 0; i < rows.length() && upcoming.size() < 14; i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                JSONObject row = rows.getJSONObject(i);
                if (row.optBoolean("adult") || row.isNull("backdrop_path")) continue;
                java.time.LocalDate rel = Pick.date(row.optString("release_date"));
                if (rel == null || !rel.isAfter(today)) continue;
                String key = "movie/" + row.getInt("id");
                if (theatreKeys.contains(key) || !used.add(key)) continue;
                try {
                    JSONObject item = api(key + "?append_to_response=watch%2Fproviders,images,videos,release_dates"
                            + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
                    Where w = where(item.optJSONObject("watch/providers"), installed);
                    Service s = w == null ? null : w.service;
                    Pick built = build(key, item, s, w != null && w.rent(), true);
                    if (built != null) upcoming.add(built);
                } catch (JSONException | IOException skipped) { }
            }
        }
        upcoming.sort((a, b) -> {
            int scoreDiff = Integer.compare(genreScore(b.genres, genreWeights), genreScore(a.genres, genreWeights));
            return scoreDiff != 0 ? scoreDiff : a.since.compareTo(b.since);
        });

        List<Pick> out = new ArrayList<>(returning.size() + upcoming.size());
        out.addAll(returning);
        out.addAll(upcoming);
        if (out.isEmpty()) throw new IOException("Empty coming soon list");
        prefs(ctx).edit().putString("coming_soon", encode(out)).putLong("coming_updated", System.currentTimeMillis())
                .putInt("coming_schema", COMING_SCHEMA).apply();
        Log.i("CouchDiscovery", "Refreshed Coming Soon: " + returning.size() + " returning, "
                + upcoming.size() + " upcoming");
        return out;
    }

    static void addGenreWeights(Map<String, Integer> weights, String genres, int weight) {
        if (genres == null || genres.isEmpty()) return;
        for (String g : genres.split(" · ")) {
            String t = g.trim();
            if (!t.isEmpty()) weights.put(t, weights.getOrDefault(t, 0) + weight);
        }
    }

    static int genreScore(String genres, Map<String, Integer> weights) {
        if (genres == null || genres.isEmpty() || weights.isEmpty()) return 0;
        int total = 0;
        for (String g : genres.split(" · ")) total += weights.getOrDefault(g.trim(), 0);
        return total;
    }

    /**
     * A hero title from a TMDB details response (with watch/providers, images, videos and ratings appended).
     * With {@code needArt}, returns null when there is no clean 16:9 backdrop; otherwise falls back to TMDB's own.
     */
    private static Pick build(String key, JSONObject item, Service s, boolean rent, boolean needArt)
            throws JSONException {
        boolean show = key.startsWith("tv/");
        JSONObject images = item.optJSONObject("images");
        String art = images == null ? "" : backdrop(images.getJSONArray("backdrops"));
        if (art.isEmpty() && needArt) return null;
        if (art.isEmpty() && !item.isNull("backdrop_path")) art = item.optString("backdrop_path");
        String name = show ? item.getString("name") : item.getString("title");
        JSONArray genres = item.getJSONArray("genres");
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < Math.min(2, genres.length()); i++)
            labels.add(genres.getJSONObject(i).getString("name"));
        JSONObject next = item.optJSONObject("next_episode_to_air");
        JSONObject last = item.optJSONObject("last_episode_to_air");
        String logo = images == null ? "" : logo(images.optJSONArray("logos"));
        JSONObject videos = item.optJSONObject("videos");
        String poster = item.isNull("poster_path") ? "" : item.optString("poster_path");
        return new Pick(
                key,
                name,
                String.join(" · ", labels),
                item.optString("overview"),
                art.isEmpty() ? "" : "https://image.tmdb.org/t/p/original" + art,
                videos == null ? "" : trailer(videos.getJSONArray("results")),
                s == null ? "" : s.link(item.optString("homepage", "")),
                s,
                logo.isEmpty() ? "" : "https://image.tmdb.org/t/p/w500" + logo,
                rating(item, show),
                item.optString(show ? "first_air_date" : "release_date"),
                next == null ? "" : next.optString("air_date"),
                last == null ? "" : last.optString("air_date"),
                next != null && next.optInt("episode_number") == 1,
                "",
                false,
                rent,
                poster.isEmpty() ? "" : POSTER + poster);
    }

    /** Poster size for Search: sharp at the poster's on-screen size, light enough to load a row at once. */
    static final String POSTER = "https://image.tmdb.org/t/p/w342";

    /** Where a title streams in the US: one of our services that is installed, or a note about elsewhere. */
    static final class Where {
        /** Null when none of our installed services carries it. */
        final Service service;
        /** "On Paramount+", "Free on Tubi", "Rent or buy", or "" when {@link #service} is set. */
        final String note;

        Where(Service service, String note) {
            this.service = service;
            this.note = note;
        }

        boolean rent() {
            return service == null && "Rent or buy".equals(note);
        }
    }

    /**
     * Reads a title's US providers. Returns null when it can't be watched anywhere in the US, so Search can leave
     * it out.
     */
    static Where where(JSONObject providers, Set<String> installed) throws JSONException {
        JSONObject us = providers == null ? null : providers.optJSONObject("results");
        us = us == null ? null : us.optJSONObject("US");
        if (us == null) return null;
        JSONArray flat = us.optJSONArray("flatrate");
        if (flat != null) {
            for (Service s : Service.values())
                if (s.offeredIn(flat) && installed.contains(s.pkg)) return new Where(s, "");
            for (Service s : Service.values()) if (s.offeredIn(flat)) return new Where(null, "On " + s.label);
            String name = provider(flat);
            if (!name.isEmpty()) return new Where(null, "On " + name);
        }
        for (String free : new String[] {"free", "ads"}) {
            String name = provider(us.optJSONArray(free));
            if (!name.isEmpty()) return new Where(null, "Free on " + name);
        }
        if (us.optJSONArray("rent") != null || us.optJSONArray("buy") != null) return new Where(null, "Rent or buy");
        return null;
    }

    /** "Cinemax Apple TV Channel" → "Cinemax": a service sold through another store is still that service. */
    private static final Pattern CHANNEL =
            Pattern.compile("\\s+(Amazon|Apple TV|Roku Premium|Prime Video)\\s+Channel$", Pattern.CASE_INSENSITIVE);

    /** The first provider's name, preferring a service's own app to an Amazon or Apple channel of it. */
    private static String provider(JSONArray list) throws JSONException {
        if (list == null || list.length() == 0) return "";
        String first = "";
        for (int i = 0; i < list.length(); i++) {
            String n = list.getJSONObject(i).optString("provider_name").trim();
            if (first.isEmpty()) first = n;
            if (!CHANNEL.matcher(n).find()) {
                first = n;
                break;
            }
        }
        return CHANNEL.matcher(first.replaceAll(" (Standard|Basic|Premium)? ?with Ads$", "")).replaceAll("").trim();
    }

    /** US availability only: the light call Search makes for each result while the viewer types. */
    static Where where(String key, Set<String> installed) throws Exception {
        return where(api(key + "/watch/providers"), installed);
    }

    /** Everything the hero needs for any title, for a Search result the viewer chose. */
    /**
     * The same, plus the cast, in one request (TMDB's append_to_response), for Watch History's panel. Returns the
     * Pick and the raw details (a show's seasons and episodes to air are in it, and the cast under
     * "aggregate_credits" or "credits").
     */
    static Object[] detailsWithCast(String key, Set<String> installed) throws Exception {
        boolean show = key.startsWith("tv/");
        JSONObject item =
                api(key
                        + "?append_to_response=watch%2Fproviders,images,videos,"
                        + (show ? "content_ratings,aggregate_credits" : "release_dates,credits")
                        + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
        Where w = where(item.optJSONObject("watch/providers"), installed);
        Service s = w == null ? null : w.service;
        return new Object[] {build(key, item, s, w != null && w.rent(), false), item};
    }

    static Pick details(String key, Set<String> installed) throws Exception {
        JSONObject item =
                api(key
                        + "?append_to_response=watch%2Fproviders,images,videos,"
                        + (key.startsWith("tv/") ? "content_ratings" : "release_dates")
                        + "&include_image_language=null,en&language=en-US" + VIDEO_LANGUAGES);
        Where w = where(item.optJSONObject("watch/providers"), installed);
        Service s = w == null ? null : w.service;
        return build(key, item, s, w != null && w.rent(), false);
    }

    /**
     * How long a title takes to watch, for deciding: a movie's runtime ("1h 52m"), or a show's seasons ("3 Seasons")
     * or, with one season, its episodes ("8 Episodes"), with an episode's length ("· 45m") when TMDB has it.
     * Empty when unknown.
     */
    static String length(JSONObject details, boolean show) {
        if (!show) return duration(details.optInt("runtime"));
        int seasons = details.optInt("number_of_seasons"), episodes = details.optInt("number_of_episodes");
        String count = seasons > 1 ? seasons + " Seasons" : episodes > 1 ? episodes + " Episodes"
                : episodes == 1 ? "1 Episode" : "";
        JSONArray runs = details.optJSONArray("episode_run_time");
        int each = runs != null && runs.length() > 0 ? runs.optInt(0) : 0;
        JSONObject last = details.optJSONObject("last_episode_to_air");
        if (each <= 0 && last != null) each = last.optInt("runtime");
        String per = duration(each);
        if (count.isEmpty()) return per;
        return per.isEmpty() ? count : count + " · " + per;
    }

    /** The year a movie came out or a show began ("2024"), or empty. */
    static String year(JSONObject details, boolean show) {
        String date = details.optString(show ? "first_air_date" : "release_date", "");
        return date.length() >= 4 && date.substring(0, 4).matches("\\d{4}") ? date.substring(0, 4) : "";
    }

    private static String duration(int minutes) {
        if (minutes <= 0) return "";
        if (minutes < 60) return minutes + "m";
        return minutes % 60 == 0 ? minutes / 60 + "h" : minutes / 60 + "h " + minutes % 60 + "m";
    }

    /** A TMDB API call, for Search. */
    static JSONObject tmdb(String path) throws Exception {
        return api(path);
    }

    private static String backdrop(JSONArray images) throws JSONException {
        String best = "";
        long top = 0;
        for (int i = 0; i < images.length(); i++) {
            JSONObject img = images.getJSONObject(i);
            int w = img.optInt("width"), h = img.optInt("height");
            if (w < 1280 || h < 720 || Math.abs(w / (double) h - 16.0 / 9) > .04) continue;
            long quality = (img.isNull("iso_639_1") ? 10_000 : 0) + Math.min(w, 3840);
            if (quality > top) {
                best = img.getString("file_path");
                top = quality;
            }
        }
        return best;
    }

    /**
     * Whole sentences that fill about two lines of the hero. A stub like "Paris, 1830." takes the
     * next sentence with it; a long first sentence is left for the view to ellipsize.
     */
    static String logline(String text) {
        if (text == null) return "";
        text = text.trim();
        java.text.BreakIterator it = java.text.BreakIterator.getSentenceInstance(java.util.Locale.US);
        it.setText(text);
        int start = it.first(), end = it.next(), taken = 0;
        while (end != java.text.BreakIterator.DONE) {
            if (taken > 0 && (end > 130 || taken >= 70)) break;
            taken = end;
            end = it.next();
        }
        return taken == 0 ? text : text.substring(start, taken).trim();
    }

    /** English title treatment, falling back to a language-neutral one. PNG only. */
    static String logo(JSONArray logos) throws JSONException {
        if (logos == null) return "";
        String neutral = "";
        for (int i = 0; i < logos.length(); i++) {
            JSONObject l = logos.getJSONObject(i);
            String path = l.optString("file_path");
            if (!path.endsWith(".png")) continue;
            if ("en".equals(l.optString("iso_639_1"))) return path;
            if (neutral.isEmpty() && l.isNull("iso_639_1")) neutral = path;
        }
        return neutral;
    }

    /** US certification: TV-MA for shows, PG-13 for movies. */
    static String rating(JSONObject item, boolean show) throws JSONException {
        JSONObject block = item.optJSONObject(show ? "content_ratings" : "release_dates");
        JSONArray rows = block == null ? null : block.optJSONArray("results");
        if (rows == null) return "";
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!"US".equals(row.optString("iso_3166_1"))) continue;
            if (show) return row.optString("rating").trim();
            JSONArray dates = row.optJSONArray("release_dates");
            for (int d = 0; dates != null && d < dates.length(); d++) {
                String cert = dates.getJSONObject(d).optString("certification").trim();
                if (!cert.isEmpty()) return cert;
            }
        }
        return "";
    }

    /**
     * TMDB returns only English videos with language=en-US. Many Indian, Korean and European titles file their
     * trailer under the original language, so ask for those too; trailer() still prefers an English one.
     */
    private static final String VIDEO_LANGUAGES =
            "&include_video_language=en,null,hi,ta,te,ml,kn,mr,bn,pa,gu,ko,ja,zh,es,fr,de,it,pt,tr,th,id";

    /**
     * The YouTube trailer to play: an official trailer in English, then one in any language, then any trailer, then
     * a teaser. Empty when TMDB has none.
     */
    private static String trailer(JSONArray videos) throws JSONException {
        String[] best = new String[4];
        for (int i = 0; i < videos.length(); i++) {
            JSONObject v = videos.getJSONObject(i);
            if (!v.optString("site").equals("YouTube") || !v.optString("key").matches("[A-Za-z0-9_-]{11}")) continue;
            boolean trailer = v.optString("type").equals("Trailer"), official = v.optBoolean("official");
            int rank = trailer && official && "en".equals(v.optString("iso_639_1")) ? 0
                    : trailer && official ? 1 : trailer ? 2 : v.optString("type").equals("Teaser") ? 3 : -1;
            if (rank >= 0 && best[rank] == null) best[rank] = v.getString("key");
        }
        for (String key : best) if (key != null) return key;
        return "";
    }

    static String resolveLink(Context ctx, Pick p) throws Exception {
        if (!p.link.isEmpty()) return p.link;
        if (p.service == null) return "";
        String cacheKey = "link-" + p.service.name() + p.key;
        String cached = prefs(ctx).getString(cacheKey, "");
        if (!cached.isEmpty()) return cached;
        String html = read("https://www.themoviedb.org/" + p.key + "/watch?locale=US", false);
        Matcher links = CLICKOUT.matcher(html);
        while (links.find()) {
            Uri click = Uri.parse(links.group(1).replace("&amp;", "&"));
            String target = click.getQueryParameter("r");
            if (target == null) continue;
            Uri redirect = Uri.parse(target);
            String nested = redirect.isHierarchical() ? redirect.getQueryParameter("u") : null;
            String link = p.service.link(nested == null ? target : nested);
            if (!link.isEmpty()) {
                prefs(ctx).edit().putString(cacheKey, link).apply();
                return link;
            }
        }
        return "";
    }

    private static JSONObject api(String path) throws Exception {
        return new JSONObject(read("https://api.themoviedb.org/3/" + path, true));
    }

    private static String read(String url, boolean authenticate) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(9000);
        if (authenticate) c.setRequestProperty("Authorization", "Bearer " + BuildConfig.TMDB_TOKEN);
        try (InputStream in = c.getInputStream();
                ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] block = new byte[16384];
            int n;
            while ((n = in.read(block)) != -1) {
                if (bytes.size() + n > 5_000_000) throw new IOException("Response too large");
                bytes.write(block, 0, n);
            }
            return bytes.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
