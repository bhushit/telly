package dev.couch.home;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TasteTest {
    @Test public void readsSeasonNumbersFromContinueWatching() {
        assertEquals(2, Taste.season("2"));
        assertEquals(2, Taste.season("Season 2"));
        assertEquals(12, Taste.season("S12"));
        assertEquals(-1, Taste.season(null));
        assertEquals(-1, Taste.season(""));
        assertEquals(-1, Taste.season("Specials"));
        // A year or an ID, not a season.
        assertEquals(-1, Taste.season("2024"));
    }
}
