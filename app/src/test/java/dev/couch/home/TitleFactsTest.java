package dev.couch.home;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import org.json.JSONObject;
import org.junit.Test;

public class TitleFactsTest {
    private static final long NOW = 1796544000000L; // Dec 6, 2026

    private static JSONObject ep(int s, int e, boolean finished) throws Exception {
        return new JSONObject().put("season", s).put("episode", e).put("finished", finished);
    }

    private static TitleFacts show(String json) throws Exception {
        return TitleFacts.parse(new JSONObject(json));
    }

    private static final String TWO_SEASONS = "{\"status\":\"Returning Series\",\"seasons\":["
            + "{\"season_number\":0,\"episode_count\":3},{\"season_number\":1,\"episode_count\":8},"
            + "{\"season_number\":2,\"episode_count\":10}],"
            + "\"last_episode_to_air\":{\"season_number\":2,\"episode_number\":4},"
            + "\"next_episode_to_air\":{\"season_number\":2,\"episode_number\":5,\"air_date\":\"2026-12-11\"}}";

    @Test public void finishedEpisodeLeadsToTheNextOne() throws Exception {
        List<JSONObject> seen = Arrays.asList(ep(1, 2, true), ep(1, 3, true));
        TitleFacts.Next n = TitleFacts.next(show(TWO_SEASONS), TitleFacts.watched(seen), "Netflix", NOW);
        assertEquals("Next: S1 E4", n.line);
        assertEquals("On Netflix", n.detail);
    }

    @Test public void unfinishedEpisodeComesFirst() throws Exception {
        List<JSONObject> seen = Arrays.asList(ep(1, 2, true), ep(1, 3, false));
        TitleFacts.Next n = TitleFacts.next(null, TitleFacts.watched(seen), "Hulu", NOW);
        assertEquals("Finish S1 E3", n.line);
    }

    @Test public void endOfASeasonPointsAtTheNextSeason() throws Exception {
        TitleFacts.Next n = TitleFacts.next(show(TWO_SEASONS), TitleFacts.watched(List.of(ep(1, 8, true))), "Netflix", NOW);
        assertEquals("Next: S2 E1", n.line);
        assertEquals("Season 2 is out · Netflix", n.detail);
    }

    @Test public void caughtUpWaitsForTheAnnouncedEpisode() throws Exception {
        TitleFacts.Next n = TitleFacts.next(show(TWO_SEASONS), TitleFacts.watched(List.of(ep(2, 4, true))), "Netflix", NOW);
        assertEquals("S2 E5 arrives Dec 11", n.line);
    }

    @Test public void endedSeriesSaysSo() throws Exception {
        TitleFacts f = show("{\"status\":\"Ended\",\"seasons\":[{\"season_number\":1,\"episode_count\":6}],"
                + "\"last_episode_to_air\":{\"season_number\":1,\"episode_number\":6}}");
        assertEquals("You've seen it all", TitleFacts.next(f, TitleFacts.watched(List.of(ep(1, 6, true))), "", NOW).line);
    }

    @Test public void nearlyFinishedCountsAsWatched() throws Exception {
        JSONObject e = ep(1, 2, false).put("to_ms", 88_000).put("duration_ms", 100_000);
        assertEquals(TitleFacts.DONE, (int) TitleFacts.watched(List.of(e)).get(1).get(2));
    }

    private static JSONObject marked(int season) throws Exception {
        return new JSONObject().put("type", "marked").put("season", season).put("whole_season", true);
    }

    @Test public void markedSeasonsCountAsWatched() throws Exception {
        TreeMap<Integer, TreeMap<Integer, Integer>> w = TitleFacts.watched(Arrays.asList(marked(1)));
        assertArrayEquals(new int[] {2, 2, 2, 2, 2, 2, 2, 2}, TitleFacts.states(show(TWO_SEASONS), w, 1));
        // Season 1 marked: next is season 2's first episode.
        TitleFacts.Next n = TitleFacts.next(show(TWO_SEASONS), w, "Hulu", NOW);
        assertEquals("Next: S2 E1", n.line);
    }

    @Test public void seasonLineSaysWhenAndHowLong() throws Exception {
        TitleFacts f = show("{\"seasons\":[{\"season_number\":1,\"episode_count\":24,\"air_date\":\"2015-09-24\"},"
                + "{\"season_number\":2,\"episode_count\":8,\"air_date\":\"2027-03-01\"}]}");
        assertEquals("2015 · 24 episodes", TitleFacts.seasonLine(f, 1, NOW));
        assertEquals("Coming 2027", TitleFacts.seasonLine(f, 2, NOW));
        assertEquals("", TitleFacts.seasonLine(null, 1, NOW));
    }

    @Test public void markingAnAiringSeasonLeavesWhatsToCome() throws Exception {
        // Season 2 has 10 episodes, 4 out so far.
        TreeMap<Integer, TreeMap<Integer, Integer>> w = TitleFacts.watched(Arrays.asList(marked(2)));
        assertArrayEquals(new int[] {2, 2, 2, 2, 0, 0, 0, 0, 0, 0}, TitleFacts.states(show(TWO_SEASONS), w, 2));
        assertEquals("S2 E5 arrives Dec 11", TitleFacts.next(show(TWO_SEASONS), w, "Netflix", NOW).line);
        assertEquals(0, TitleFacts.outSoFar(show(TWO_SEASONS), 3, 10));
    }

    @Test public void noEpisodesNothingToSay() {
        assertNull(TitleFacts.next(null, TitleFacts.watched(new ArrayList<>()), "", NOW));
    }

    @Test public void dotsCoverTheSeasonWithOurProgress() throws Exception {
        TreeMap<Integer, TreeMap<Integer, Integer>> w = TitleFacts.watched(Arrays.asList(ep(1, 1, true), ep(1, 3, false)));
        assertArrayEquals(new int[] {2, 0, 1, 0, 0, 0, 0, 0}, TitleFacts.states(show(TWO_SEASONS), w, 1));
        // Without TMDB: as far as we got.
        assertArrayEquals(new int[] {2, 0, 1}, TitleFacts.states(null, w, 1));
    }
}
