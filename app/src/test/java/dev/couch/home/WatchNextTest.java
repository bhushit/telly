package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class WatchNextTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static WatchItem item(String pkg, String title, int type, long ageDays, long pos, long dur) {
        WatchItem it = new WatchItem();
        it.pkg = pkg;
        it.title = title;
        it.intentUri = "intent:#Intent;end";
        it.type = type;
        it.lastEngagementMs = NOW - ageDays * DAY;
        it.positionMs = pos;
        it.durationMs = dur;
        return it;
    }

    @Test
    public void dropsRowsThatCannotBeShownOrOpened() {
        WatchItem noTitle = item("a", " ", WatchItem.TYPE_CONTINUE, 1, 10, 100);
        WatchItem noIntent = item("a", "Show", WatchItem.TYPE_CONTINUE, 1, 10, 100);
        noIntent.intentUri = null;
        assertTrue(WatchNext.filter(Arrays.asList(noTitle, noIntent, null), NOW).isEmpty());
    }

    @Test
    public void dropsStaleAndFinishedRows() {
        WatchItem stale = item("a", "Old", WatchItem.TYPE_CONTINUE, 61, 10, 100);
        WatchItem finished = item("a", "Done", WatchItem.TYPE_CONTINUE, 1, 96, 100);
        WatchItem fresh = item("a", "Fresh", WatchItem.TYPE_CONTINUE, 59, 94, 100);
        List<WatchItem> out = WatchNext.filter(Arrays.asList(stale, finished, fresh), NOW);
        assertEquals(1, out.size());
        assertEquals("Fresh", out.get(0).title);
    }

    @Test
    public void keepsFinishedLookingRowsThatAreNotContinueRows() {
        // A "next episode" row can carry the previous episode's position; only continue rows are judged on progress.
        WatchItem next = item("a", "Next", WatchItem.TYPE_NEXT, 1, 100, 100);
        assertEquals(1, WatchNext.filter(Arrays.asList(next), NOW).size());
    }

    @Test
    public void keepsNewestRowPerTitleAndApp() {
        WatchItem older = item("a", "Show", WatchItem.TYPE_CONTINUE, 5, 10, 100);
        WatchItem newer = item("a", "show ", WatchItem.TYPE_CONTINUE, 1, 50, 100);
        WatchItem otherApp = item("b", "Show", WatchItem.TYPE_CONTINUE, 3, 20, 100);
        List<WatchItem> out = WatchNext.filter(Arrays.asList(older, newer, otherApp), NOW);
        assertEquals(2, out.size());
        assertEquals(50, out.get(0).positionMs);
        assertEquals("b", out.get(1).pkg);
    }

    @Test
    public void ordersByLastWatchedThenWatchlistThenNew() {
        WatchItem promo = item("a", "Promo", WatchItem.TYPE_NEW, 0, 0, 0);
        WatchItem list = item("a", "Listed", WatchItem.TYPE_WATCHLIST, 0, 0, 0);
        WatchItem next = item("a", "Next", WatchItem.TYPE_NEXT, 1, 0, 0);
        WatchItem cont = item("a", "Cont", WatchItem.TYPE_CONTINUE, 9, 10, 100);
        List<WatchItem> out = WatchNext.filter(Arrays.asList(promo, list, next, cont), NOW);
        // A next episode watched yesterday comes before something in progress from last week.
        assertEquals(Arrays.asList("Next", "Cont", "Listed", "Promo"),
                Arrays.asList(out.get(0).title, out.get(1).title, out.get(2).title, out.get(3).title));
    }

    @Test
    public void readsSecondsAsSeconds() {
        // Hulu: a 21.5-minute episode, 12.9 minutes in, written in seconds.
        WatchItem hulu = item("h", "Abbott", WatchItem.TYPE_CONTINUE, 1, 774, 1290);
        WatchNext.normalizeUnits(hulu);
        assertEquals(1_290_000, hulu.durationMs);
        assertEquals(9, hulu.minutesLeft());
        // Netflix already uses milliseconds.
        WatchItem netflix = item("n", "Show", WatchItem.TYPE_CONTINUE, 1, 102_000, 3_415_000);
        WatchNext.normalizeUnits(netflix);
        assertEquals(3_415_000, netflix.durationMs);
    }

    @Test
    public void capsTheRow() {
        List<WatchItem> many = new ArrayList<>();
        for (int i = 0; i < 50; i++) many.add(item("a", "Show " + i, WatchItem.TYPE_CONTINUE, 1, 10, 100));
        assertEquals(WatchNext.MAX_ITEMS, WatchNext.filter(many, NOW).size());
    }

    @Test
    public void describesProgress() {
        WatchItem it = item("a", "Show", WatchItem.TYPE_CONTINUE, 1, 29 * 60_000L + 1, 60 * 60_000L);
        assertEquals(31, it.minutesLeft());
        assertEquals(0.483f, it.progress(), 0.01f);
        it.season = "2";
        it.episode = "4";
        assertEquals("S2 · E4", it.episodeLabel());
        it.season = null;
        assertEquals("E4", it.episodeLabel());
        it.durationMs = 0;
        assertEquals(-1, it.minutesLeft());
        assertEquals(0f, it.progress(), 0f);
    }
}
