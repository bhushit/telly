package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** IMDb and Rotten Tomatoes audience scores, shared by Pick Tonight and Watch History. */
final class ReviewScores {
    private static final String TAG = "CouchScores";
    private static final String PREFS = "review_scores";
    private static final String QUOTA_UNTIL = "quota_until";
    private static final long DAY_MS = 86_400_000L;
    private static final long RETRY_MS = 15 * 60_000L;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Both maps belong to the main thread. An in-flight lookup can serve multiple screens.
    private static final Map<String, List<Consumer<Cached>>> PENDING = new HashMap<>();
    private static final Map<String, Long> FAILED = new HashMap<>();

    private ReviewScores() {}

    /**
     * Returns saved scores immediately, or null. When a lookup is due and succeeds,
     * refreshed receives the new scores on the main thread. Call from the main thread.
     */
    static Cached load(Context ctx, String key, Consumer<Cached> refreshed) {
        String path = providerPath(key);
        if (path == null) return null;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Cached cached = Cached.read(prefs.getString(key, null));
        long now = System.currentTimeMillis();
        if (BuildConfig.MDBLIST_KEY.trim().isEmpty() || (cached != null && cached.isFresh(now))
                || now < prefs.getLong(QUOTA_UNTIL, 0)) return cached;
        FAILED.values().removeIf(until -> until <= now);
        if (FAILED.containsKey(key)) return cached;
        List<Consumer<Cached>> waiting = PENDING.get(key);
        if (waiting != null) {
            waiting.add(refreshed);
            return cached;
        }
        waiting = new ArrayList<>();
        waiting.add(refreshed);
        PENDING.put(key, waiting);
        IO.execute(() -> refresh(prefs, key, path));
        return cached;
    }

    private static void refresh(SharedPreferences prefs, String key, String path) {
        Cached scores = null;
        try {
            // A lookup already queued when the quota was hit should respect the same backoff.
            if (System.currentTimeMillis() >= prefs.getLong(QUOTA_UNTIL, 0)) {
                Cached fresh = fetch(prefs, path);
                prefs.edit().putString(key, fresh.encode()).apply();
                scores = fresh;
            }
        } catch (IOException | JSONException e) {
            // The request URL contains the key. Exception messages can repeat it.
            Log.i(TAG, "Score lookup failed for " + key + " (" + e.getClass().getSimpleName() + ")");
        }
        Cached result = scores;
        MAIN.post(() -> {
            List<Consumer<Cached>> waiting = PENDING.remove(key);
            if (result == null) {
                FAILED.put(key, System.currentTimeMillis() + RETRY_MS);
            } else {
                for (Consumer<Cached> callback : waiting) callback.accept(result);
            }
        });
    }

    static String providerPath(String key) {
        if (key == null || !key.matches("(movie|tv)/[1-9][0-9]*")) return null;
        String media = key.startsWith("tv/") ? "show/" + key.substring(3) : key;
        return "tmdb/" + media + "/";
    }

    private static Cached fetch(SharedPreferences prefs, String path) throws IOException, JSONException {
        String endpoint = "https://api.mdblist.com/" + path + "?apikey=" + Uri.encode(BuildConfig.MDBLIST_KEY);
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(9000);
        try {
            int status = connection.getResponseCode();
            if (status == 404) return new Cached(System.currentTimeMillis(), -1, -1);
            if (status == 429) {
                long wait = RETRY_MS;
                String header = connection.getHeaderField("Retry-After");
                try {
                    if (header != null) wait = Math.max(1, Integer.parseInt(header)) * 1000L;
                } catch (NumberFormatException ignored) {
                    // The provider documents seconds. Use the normal backoff if it sends an invalid value.
                }
                prefs.edit().putLong(QUOTA_UNTIL, System.currentTimeMillis() + wait).apply();
            }
            if (status != 200) {
                Log.i(TAG, "MDBList returned HTTP " + status);
                throw new IOException();
            }
            try (InputStream in = connection.getInputStream();
                    ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (body.size() + count > 1_000_000) throw new IOException("Response too large");
                    body.write(buffer, 0, count);
                }
                return parse(new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8)),
                        System.currentTimeMillis());
            }
        } finally {
            connection.disconnect();
        }
    }

    static Cached parse(JSONObject item, long fetchedAt) throws JSONException {
        JSONArray ratings = item.getJSONArray("ratings");
        double imdb = -1;
        int audience = -1;
        for (int i = 0; i < ratings.length(); i++) {
            JSONObject rating = ratings.optJSONObject(i);
            if (rating == null) continue;
            double value = rating.optDouble("value");
            boolean percent = value >= 0 && value <= 100 && value == Math.rint(value);
            switch (rating.optString("source")) {
                case "imdb":
                    if (value >= 1 && value <= 10) imdb = value;
                    break;
                case "popcorn":
                    if (percent) audience = (int) value;
                    break;
                case "tomatoesaudience":
                    if (percent && audience < 0) audience = (int) value;
                    break;
            }
        }
        return new Cached(fetchedAt, imdb, audience);
    }

    static final class Cached {
        final long fetchedAt;
        final double imdb;
        final int audience;

        Cached(long fetchedAt, double imdb, int audience) {
            this.fetchedAt = fetchedAt;
            this.imdb = imdb;
            this.audience = audience;
        }

        boolean isFresh(long now) {
            long ttl = imdb < 0 && audience < 0 ? DAY_MS : 10 * DAY_MS;
            return fetchedAt > 0 && fetchedAt <= now && now - fetchedAt < ttl;
        }

        String encode() throws JSONException {
            return new JSONObject().put("at", fetchedAt).put("imdb", imdb).put("audience", audience).toString();
        }

        static Cached read(String raw) {
            if (raw == null) return null;
            try {
                JSONObject json = new JSONObject(raw);
                double imdb = json.getDouble("imdb");
                // Keep the old IMDb score visible while refreshing for the audience score.
                if (json.has("tomatometer") && !json.has("audience")) return new Cached(0, imdb, -1);
                return new Cached(json.getLong("at"), imdb, json.getInt("audience"));
            } catch (JSONException ignored) {
                return null;
            }
        }
    }
}
