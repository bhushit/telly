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
    enum Service {
        NETFLIX(8, "Netflix", "com.netflix.ninja", R.drawable.provider_8, "www.netflix.com"),
        APPLE(
                350,
                "Apple TV",
                "com.apple.atve.androidtv.appletv",
                R.drawable.provider_350,
                "tv.apple.com"),
        PRIME(
                9,
                "Prime Video",
                "com.amazon.amazonvideo.livingroom",
                R.drawable.provider_9,
                "watch.amazon.com",
                "app.primevideo.com"),
        HULU(15, "Hulu", "com.hulu.livingroomplus", R.drawable.provider_15, "www.hulu.com"),
        DISNEY(
                337,
                "Disney+",
                "com.disney.disneyplus",
                R.drawable.provider_337,
                "www.disneyplus.com"),
        MAX(
                1899,
                "HBO Max",
                "com.wbd.stream",
                R.drawable.provider_1899,
                "play.hbomax.com",
                "play.max.com"),
        PEACOCK(
                386,
                "Peacock",
                "com.peacocktv.peacockandroid",
                R.drawable.provider_386,
                "www.peacocktv.com");
        final int id, icon;
        final String label, pkg;
        final List<String> hosts;

        Service(int id, String label, String pkg, int icon, String... hosts) {
            this.id = id;
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
            this.hosts = java.util.Arrays.asList(hosts);
        }
    }

    static final class Pick {
        final String key, title, genres, description, art, trailer, link;
        final Service service;
        /** Title treatment, US rating and air dates. Empty when TMDB has none. */
        final String logo, rating, since, nextAir, lastAir;
        final boolean premiere;
        /**
         * For titles from a saved YouTube clip (tools/clips): the clip's video ID, whether it is a long recap
         * rather than a Short, and whether the title is only to rent or buy (then {@link #service} is null).
         */
        final String clip;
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
            this.poster = poster == null ? "" : poster;
            this.clip = clip;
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
            return !clip.isEmpty();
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
                    j.optString("poster"));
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
                                    + "&include_image_language=null,en&language=en-US");
            JSONObject us =
                    item.getJSONObject("watch/providers")
                            .getJSONObject("results")
                            .optJSONObject("US");
            if (us == null || us.optJSONArray("flatrate") == null) continue;
            JSONArray offers = us.getJSONArray("flatrate");
            for (Service s : Service.values()) {
                List<Pick> bucket = groups.get(s);
                if (bucket.size() >= 5 || !offers(offers, s.id)) continue;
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
                s == null ? "" : providerLink(s, item.optString("homepage", "")),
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
                if (offers(flat, s.id) && installed.contains(s.pkg)) return new Where(s, "");
            for (Service s : Service.values()) if (offers(flat, s.id)) return new Where(null, "On " + s.label);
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
    static Pick details(String key, Set<String> installed) throws Exception {
        JSONObject item =
                api(key
                        + "?append_to_response=watch%2Fproviders,images,videos,"
                        + (key.startsWith("tv/") ? "content_ratings" : "release_dates")
                        + "&include_image_language=null,en&language=en-US");
        Where w = where(item.optJSONObject("watch/providers"), installed);
        Service s = w == null ? null : w.service;
        return build(key, item, s, w != null && w.rent(), false);
    }

    /** A TMDB API call, for Search. */
    static JSONObject tmdb(String path) throws Exception {
        return api(path);
    }

    private static boolean offers(JSONArray list, int id) throws JSONException {
        for (int i = 0; i < list.length(); i++) {
            int p = list.getJSONObject(i).optInt("provider_id");
            // Peacock lists its two plans separately.
            if (p == id || (id == 386 && p == 387)) return true;
        }
        return false;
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

    private static String trailer(JSONArray videos) throws JSONException {
        for (int i = 0; i < videos.length(); i++) {
            JSONObject v = videos.getJSONObject(i);
            if (v.optString("site").equals("YouTube")
                    && v.optString("type").equals("Trailer")
                    && v.optBoolean("official")
                    && v.optString("key").matches("[A-Za-z0-9_-]{11}")) return v.getString("key");
        }
        return "";
    }

    /** Use only provider-owned title URLs. Netflix TV requires its details payload. */
    static String providerLink(Service s, String url) {
        Uri uri = Uri.parse(url);
        if (!"https".equals(uri.getScheme()) || !s.hosts.contains(uri.getHost())) return "";
        String path = uri.getPath();
        if (path == null || path.length() < 2) return "";
        if (s == Service.NETFLIX) {
            Matcher m = Pattern.compile("/(?:title|watch)/(\\d+)").matcher(path);
            return m.find()
                    ? "https://www.netflix.com/deeplink?payload=m%3D"
                            + m.group(1)
                            + "%26action%3Dmdp"
                    : "";
        }
        if (s == Service.APPLE && !path.contains("umc.")) return "";
        return uri.toString();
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
            String link = providerLink(p.service, nested == null ? target : nested);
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
