package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class HiddenWatchTest {
    private static WatchItem item(String title, String season, String episode, long engaged) {
        WatchItem it = new WatchItem();
        it.pkg = "com.netflix.ninja";
        it.title = title;
        it.season = season;
        it.episode = episode;
        it.lastEngagementMs = engaged;
        return it;
    }

    @Test public void staysHiddenUntilWatchedAgain() {
        Map<String, Long> hidden = new HashMap<>();
        WatchItem cheat = item("Cheat", "1", "9", 1000);
        hidden.put(HiddenWatch.key(cheat), 2000L);
        assertTrue(HiddenWatch.hidden(hidden, cheat));
        assertFalse(HiddenWatch.hidden(hidden, item("Cheat", "1", "9", 3000)));
    }

    @Test public void aNewEpisodeComesBack() {
        Map<String, Long> hidden = new HashMap<>();
        hidden.put(HiddenWatch.key(item("Cheat", "1", "9", 1000)), 2000L);
        assertFalse(HiddenWatch.hidden(hidden, item("Cheat", "1", "10", 1000)));
    }

    @Test public void filterKeepsOthers() {
        Map<String, Long> hidden = new HashMap<>();
        WatchItem a = item("Cheat", "1", "9", 1000), b = item("Obsession", null, null, 1000);
        hidden.put(HiddenWatch.key(a), 2000L);
        assertEquals(Arrays.asList(b), HiddenWatch.filter(hidden, Arrays.asList(a, b)));
    }
}
