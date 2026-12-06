package dev.couch.home;

/** One row an app published to the system's Continue watching (Watch Next) table. */
final class WatchItem {
    /** watch_next_type values, from TvContract.WatchNextPrograms. */
    static final int TYPE_CONTINUE = 0;
    static final int TYPE_NEXT = 1;
    static final int TYPE_NEW = 2;
    static final int TYPE_WATCHLIST = 3;

    long id;
    String pkg;
    String title;
    String episodeTitle;
    String season;
    String episode;
    String posterUri;
    String intentUri;
    int type;
    long lastEngagementMs;
    long positionMs;
    long durationMs;

    /** Watched fraction, 0..1; 0 when the app gave no duration. */
    float progress() {
        if (durationMs <= 0 || positionMs <= 0) return 0f;
        return Math.max(0f, Math.min(1f, (float) positionMs / (float) durationMs));
    }

    /** Whole minutes left, rounded up; -1 when unknown. */
    int minutesLeft() {
        if (durationMs <= 0 || positionMs < 0 || positionMs >= durationMs) return -1;
        return (int) Math.ceil((durationMs - positionMs) / 60000.0);
    }

    /** "S2 · E4", "E4", or "" when the app gave neither. */
    String episodeLabel() {
        boolean s = season != null && !season.trim().isEmpty();
        boolean e = episode != null && !episode.trim().isEmpty();
        if (s && e) return "S" + season.trim() + " · E" + episode.trim();
        if (e) return "E" + episode.trim();
        return "";
    }
}
