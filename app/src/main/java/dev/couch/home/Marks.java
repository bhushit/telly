package dev.couch.home;

import java.util.HashMap;
import java.util.Map;

/**
 * Small brand marks for the corner of a card, for apps we have one for. The glyphs come from Simple Icons
 * (CC0); each mark belongs to its brand. This build is for personal use.
 */
final class Marks {
    static final class Mark {
        final int drawable;
        /** The brand's own colour; near-black brands are drawn in white so they show on a dark disc. */
        final int color;

        Mark(int drawable, int color) {
            this.drawable = drawable;
            this.color = color;
        }
    }

    private static final Map<String, Mark> BY_PACKAGE = new HashMap<>();

    static {
        put("com.netflix.ninja", R.drawable.mark_netflix, 0xFFE50914);
        put("com.google.android.youtube.tv", R.drawable.mark_youtube, 0xFFFF0000);
        put("com.google.android.youtube.tvmusic", R.drawable.mark_youtubemusic, 0xFFFF0000);
        put("com.google.android.youtube.tvunplugged", R.drawable.mark_youtubetv, 0xFFFF0000);
        put("com.apple.atve.androidtv.appletv", R.drawable.mark_appletv, 0xFFFFFFFF);
        put("com.wbd.stream", R.drawable.mark_hbomax, 0xFFFFFFFF);
        put("com.crunchyroll.crunchyroid", R.drawable.mark_crunchyroll, 0xFFFF5E00);
        put("com.spotify.tv.android", R.drawable.mark_spotify, 0xFF1ED760);
        put("com.tubitv", R.drawable.mark_tubi, 0xFF9B4DFF);
        put("com.instagram.airwave", R.drawable.mark_instagram, 0xFFFF0069);
        put("com.android.vending", R.drawable.mark_googleplay, 0xFFFFFFFF);
    }

    private Marks() {}

    private static void put(String pkg, int drawable, int color) {
        BY_PACKAGE.put(pkg, new Mark(drawable, color));
    }

    /** The mark for an app, or null when we have none and the app's own icon should stand in. */
    static Mark of(String pkg) {
        return BY_PACKAGE.get(pkg);
    }
}
