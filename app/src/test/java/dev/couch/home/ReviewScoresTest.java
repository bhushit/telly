package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class ReviewScoresTest {
    private static final long DAY = 86_400_000L;
    private static final long FETCHED = 20 * DAY;

    @Test public void mapsMovieAndShowIdsToSeparateProviderPaths() {
        assertEquals("tmdb/movie/123/", ReviewScores.providerPath("movie/123"));
        assertEquals("tmdb/show/123/", ReviewScores.providerPath("tv/123"));
        assertNull(ReviewScores.providerPath("tv/0"));
        assertNull(ReviewScores.providerPath("clip/123"));
    }

    @Test public void usesPopcornScoreAndKeepsZeroPercent() throws Exception {
        ReviewScores.Cached scores = ReviewScores.parse(new JSONObject("""
                {"ratings":[
                    {"source":"tomatoesaudience","value":93},
                    {"source":"popcorn","value":0},
                    {"source":"tomatoes","value":84},
                    {"source":"imdb","value":8.6}
                ]}
                """), FETCHED);
        assertEquals(8.6, scores.imdb, 0);
        assertEquals(0, scores.audience);
        ReviewScores.Cached restored = ReviewScores.Cached.read(scores.encode());
        assertEquals(scores.imdb, restored.imdb, 0);
        assertEquals(scores.audience, restored.audience);
        assertTrue(restored.isFresh(FETCHED + 10 * DAY - 1));
        assertFalse(restored.isFresh(FETCHED + 10 * DAY));
    }

    @Test public void supportsLegacyAudienceFieldWhenImdbIsMissing() throws Exception {
        ReviewScores.Cached scores = ReviewScores.parse(new JSONObject("""
                {"ratings":[{"source":"imdb","value":null},{"source":"tomatoesaudience","value":95}]}
                """), FETCHED);
        assertEquals(-1, scores.imdb, 0);
        assertEquals(95, scores.audience);
        assertTrue(scores.isFresh(FETCHED + DAY));
    }

    @Test public void aTitleWithoutScoresIsCheckedAfterOneDay() throws Exception {
        ReviewScores.Cached scores = ReviewScores.parse(new JSONObject("""
                {"ratings":[{"source":"popcorn","value":101},{"source":"tomatoes","value":95},
                            {"source":"imdb","value":0}]}
                """), FETCHED);
        assertEquals(-1, scores.imdb, 0);
        assertEquals(-1, scores.audience);
        assertTrue(scores.isFresh(FETCHED + DAY - 1));
        assertFalse(scores.isFresh(FETCHED + DAY));
        assertFalse(scores.isFresh(FETCHED - 1));
        assertNull(ReviewScores.Cached.read("invalid cache entry"));
    }

    @Test public void legacyDiskEntryKeepsImdbAndRefreshesForAudience() {
        ReviewScores.Cached scores = ReviewScores.Cached.read("""
                {"at":1728000000,"imdb":7.6,"tomatometer":84}
                """);
        assertEquals(7.6, scores.imdb, 0);
        assertEquals(-1, scores.audience);
        assertFalse(scores.isFresh(FETCHED + 1));
    }
}
