package dev.couch.home;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Decides which Watch Next rows are worth a card. Pure Java, so it runs in unit tests.
 *
 * Apps leave rows behind: field reports in docs/watch-next.md saw a six-month-old row and a "continue" row
 * sitting at 99% of its episode. So rows are aged out, finished ones dropped, and one title kept per app.
 */
final class WatchNext {
    static final long MAX_AGE_MS = 60L * 24 * 60 * 60 * 1000;
    static final float FINISHED_AT = 0.95f;
    static final int MAX_ITEMS = 20;

    private WatchNext() {}

    /**
     * Some apps write seconds where Android asks for milliseconds: Hulu gives a 21-minute episode a duration of 1290.
     * Nothing a person watches is under 36 seconds long, so a duration below 36,000 is read as seconds.
     */
    static void normalizeUnits(WatchItem it) {
        if (it.durationMs > 0 && it.durationMs < 36_000) {
            it.durationMs *= 1000;
            if (it.positionMs > 0) it.positionMs *= 1000;
        }
    }

    static List<WatchItem> filter(List<WatchItem> rows, long nowMs) {
        Map<String, WatchItem> newestPerTitle = new HashMap<>();
        for (WatchItem it : rows) {
            if (it == null || isBlank(it.title) || isBlank(it.intentUri) || isBlank(it.pkg)) continue;
            // A row with no engagement time cannot be aged, so it is kept; one with a time must be recent.
            if (it.lastEngagementMs > 0 && nowMs - it.lastEngagementMs > MAX_AGE_MS) continue;
            if (it.type == WatchItem.TYPE_CONTINUE && it.durationMs > 0 && it.progress() >= FINISHED_AT) continue;
            String key = it.pkg + "\n" + it.title.trim().toLowerCase(java.util.Locale.ROOT);
            WatchItem seen = newestPerTitle.get(key);
            if (seen == null || it.lastEngagementMs > seen.lastEngagementMs) newestPerTitle.put(key, it);
        }
        List<WatchItem> out = new ArrayList<>(newestPerTitle.values());
        out.sort(Comparator
                .comparingInt((WatchItem it) -> rank(it.type))
                .thenComparing((WatchItem it) -> -it.lastEngagementMs)
                .thenComparing((WatchItem it) -> it.title));
        return out.size() > MAX_ITEMS ? new ArrayList<>(out.subList(0, MAX_ITEMS)) : out;
    }

    /**
     * In progress and next episodes together, most recently watched first, as Apple TV's Up Next orders them; then
     * watchlist, then promotions. Ranking "next episode" below every "in progress" pushed a show watched yesterday
     * behind week-old ones, off the edge of the row.
     */
    private static int rank(int type) {
        switch (type) {
            case WatchItem.TYPE_CONTINUE:
            case WatchItem.TYPE_NEXT:
                return 0;
            case WatchItem.TYPE_WATCHLIST: return 1;
            default: return 2;
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
