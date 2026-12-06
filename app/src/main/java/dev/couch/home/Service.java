package dev.couch.home;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The streaming services Telly can send you to, and everything it knows about each one. Picks are filtered to these
 * services, Search places titles on them, and Watch opens a title's page in their apps.
 *
 * <p>To add a service, add an entry: its name, Android TV package, logo (res/drawable/provider_<id>.jpg), TMDB watch
 * provider IDs (US) and the web hosts its title pages live on. If its app needs links in a particular form, override
 * {@link #titleLink(Uri)}, as Netflix and Apple TV do. Order matters: when several of your services carry a title,
 * the first one listed wins. tools/clips/clips.py keeps the same list for the Watch Later feed.
 *
 * <p>Entry names are stored with saved picks and sent by tools/clips, so don't rename them.
 */
enum Service {
    NETFLIX("Netflix", "com.netflix.ninja", R.drawable.provider_8, ids(8), "www.netflix.com") {
        /** Netflix's TV app opens a title page only from its own deep link, built from the title's ID. */
        @Override
        String titleLink(Uri uri) {
            Matcher m = NETFLIX_TITLE.matcher(uri.getPath());
            return m.find() ? "https://www.netflix.com/deeplink?payload=m%3D" + m.group(1) + "%26action%3Dmdp" : "";
        }
    },
    APPLE("Apple TV", "com.apple.atve.androidtv.appletv", R.drawable.provider_350, ids(350), "tv.apple.com") {
        /** Only links to a show or movie (their IDs start "umc."), not to a channel or storefront page. */
        @Override
        String titleLink(Uri uri) {
            return uri.getPath().contains("umc.") ? uri.toString() : "";
        }
    },
    PRIME("Prime Video", "com.amazon.amazonvideo.livingroom", R.drawable.provider_9, ids(9),
            "watch.amazon.com", "app.primevideo.com"),
    HULU("Hulu", "com.hulu.livingroomplus", R.drawable.provider_15, ids(15), "www.hulu.com"),
    DISNEY("Disney+", "com.disney.disneyplus", R.drawable.provider_337, ids(337), "www.disneyplus.com"),
    MAX("HBO Max", "com.wbd.stream", R.drawable.provider_1899, ids(1899), "play.hbomax.com", "play.max.com"),
    /** TMDB lists Peacock's two plans as separate providers. */
    PEACOCK("Peacock", "com.peacocktv.peacockandroid", R.drawable.provider_386, ids(386, 387), "www.peacocktv.com");

    private static final Pattern NETFLIX_TITLE = Pattern.compile("/(?:title|watch)/(\\d+)");

    final String label, pkg;
    final int icon;
    /** TMDB watch-provider IDs, US. */
    final List<Integer> tmdbIds;
    /** Hosts of the service's own title pages. Links anywhere else are never opened. */
    final List<String> hosts;

    Service(String label, String pkg, int icon, List<Integer> tmdbIds, String... hosts) {
        this.label = label;
        this.pkg = pkg;
        this.icon = icon;
        this.tmdbIds = tmdbIds;
        this.hosts = Arrays.asList(hosts);
    }

    private static List<Integer> ids(Integer... ids) {
        return Arrays.asList(ids);
    }

    /** Whether a TMDB provider list (such as a title's US "flatrate" list) includes this service. */
    boolean offeredIn(JSONArray providers) throws JSONException {
        for (int i = 0; i < providers.length(); i++)
            if (tmdbIds.contains(providers.getJSONObject(i).optInt("provider_id"))) return true;
        return false;
    }

    /**
     * The link that opens a title in this service's app, from a link to the title on the service's website. Empty
     * when the link isn't the service's own title page.
     */
    final String link(String url) {
        Uri uri = Uri.parse(url);
        if (!"https".equals(uri.getScheme()) || !hosts.contains(uri.getHost())) return "";
        String path = uri.getPath();
        if (path == null || path.length() < 2) return "";
        return titleLink(uri);
    }

    /** Override when the service's app needs title links in a particular form. */
    String titleLink(Uri uri) {
        return uri.toString();
    }

    /** The service an Android package belongs to, or null. */
    static Service ofPackage(String pkg) {
        for (Service s : values()) if (s.pkg.equals(pkg)) return s;
        return null;
    }
}
