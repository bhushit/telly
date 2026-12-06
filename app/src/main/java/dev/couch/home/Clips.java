package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Titles from the household's saved YouTube clips and Instagram Reels, for Watch Later. A Mac (tools/clips) checks which
 * movie each clip shows and serves the list on the home network; the TV pulls it, keeps the last good copy so
 * Watch Later works when the Mac is off, and remembers titles the viewer removed. The YouTube playlist itself is
 * never changed.
 */
final class Clips {
    private Clips() {}

    private static final long STALE_MS = 30 * 60_000L;
    private static final int CACHE_VERSION = 1;

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("clips", Context.MODE_PRIVATE);
    }

    /** The last list the Mac served, without removed titles. */
    static List<Discovery.Pick> cached(Context ctx) {
        return parse(prefs(ctx).getString("feed", ""), hidden(ctx));
    }

    static boolean due(Context ctx) {
        if (BuildConfig.CLIPS_URL.isEmpty()) return false; // No feed configured (tools/clips).
        SharedPreferences cache = prefs(ctx);
        long age = System.currentTimeMillis() - cache.getLong("fetched", 0);
        return cache.getInt("version", 0) != CACHE_VERSION || age < 0 || age >= STALE_MS;
    }

    /** Fetches the list from the Mac. Keeps the previous copy if the Mac can't be reached. */
    static List<Discovery.Pick> refresh(Context ctx) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(BuildConfig.CLIPS_URL).openConnection();
        c.setConnectTimeout(4000);
        c.setReadTimeout(8000);
        String body;
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (out.size() + n > 4_000_000) throw new java.io.IOException("Feed too large");
                out.write(buf, 0, n);
            }
            body = out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
        List<Discovery.Pick> picks = parse(body, hidden(ctx));
        prefs(ctx).edit().putString("feed", body).putLong("fetched", System.currentTimeMillis())
                .putInt("version", CACHE_VERSION).apply();
        return picks;
    }

    static Set<String> hidden(Context ctx) {
        return new HashSet<>(prefs(ctx).getStringSet("hidden", Collections.emptySet()));
    }

    /** Removes a title from Watch Later on this TV. */
    static void hide(Context ctx, String key) {
        Set<String> h = hidden(ctx);
        h.add(key);
        prefs(ctx).edit().putStringSet("hidden", h).apply();
    }

    /** The feed's items as picks: titles on one of our services first, then those to rent or buy. */
    static List<Discovery.Pick> parse(String body, Set<String> hidden) {
        List<Discovery.Pick> on = new ArrayList<>(), rent = new ArrayList<>();
        if (body == null || body.isEmpty()) return on;
        try {
            JSONArray items = new JSONObject(body).optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String key = it.optString("key");
                if (key.isEmpty() || hidden.contains(key)) continue;
                String svc = it.optString("service", "");
                Service service = null;
                if (!svc.isEmpty() && !"null".equals(svc)) {
                    try {
                        service = Service.valueOf(svc);
                    } catch (IllegalArgumentException unknown) {
                        service = null;
                    }
                }
                JSONObject clip = it.optJSONObject("clip");
                Discovery.Pick p = new Discovery.Pick(
                        key,
                        it.optString("title"),
                        it.optString("genres"),
                        it.optString("description"),
                        it.optString("art"),
                        it.optString("trailer"),
                        service == null ? "" : service.link(it.optString("homepage")),
                        service,
                        it.optString("logo"),
                        it.optString("rating"),
                        "", "", "", false,
                        clip == null ? "" : clip.optString("id"),
                        clip != null && clip.optBoolean("long"),
                        service == null && it.optBoolean("rent"), "", it.optString("instagram_reel"));
                (service == null ? rent : on).add(p);
            }
        } catch (Exception e) {
            android.util.Log.w("CouchClips", "Unreadable feed: " + e.getClass().getSimpleName());
        }
        on.addAll(rent);
        return on;
    }
}
