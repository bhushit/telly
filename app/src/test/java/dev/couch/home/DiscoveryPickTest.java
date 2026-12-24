package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;

import org.junit.Test;

public class DiscoveryPickTest {
    private static final LocalDate MON = LocalDate.of(2026, 11, 30);

    private static Discovery.Pick show(String since, String next, String last, boolean premiere) {
        return new Discovery.Pick("tv/1", "Show", "Crime · Thriller", "", "", "", "",
                Service.APPLE, "", "TV-MA", since, next, last, premiere);
    }

    @Test public void nextEpisodeThisWeekNamesTheDay() {
        assertEquals("New Episode Friday", show("2024-01-01", "2026-12-04", "2026-11-27", false).badge(MON));
        assertEquals("New Season Wednesday", show("2024-01-01", "2026-12-02", "2025-05-01", true).badge(MON));
        assertEquals("New Episode Today", show("2024-01-01", "2026-11-30", "", false).badge(MON));
        assertEquals("New Episode Tomorrow", show("2024-01-01", "2026-12-01", "", false).badge(MON));
    }

    @Test public void distantPremiereShowsDateButDistantEpisodeDoesNot() {
        assertEquals("New Season Dec 18", show("2024-01-01", "2026-12-18", "2025-05-01", true).badge(MON));
        assertEquals("", show("2024-01-01", "2026-12-18", "2025-05-01", false).badge(MON));
    }

    @Test public void recentSeriesAndEpisodes() {
        assertEquals("New Series", show("2026-11-14", "", "2026-11-14", false).badge(MON));
        assertEquals("New Episode", show("2020-01-01", "", "2026-11-26", false).badge(MON));
        assertEquals("", show("2020-01-01", "", "2026-10-01", false).badge(MON));
    }

    @Test public void moviesAreNewForSixWeeks() {
        Discovery.Pick fresh = new Discovery.Pick("movie/2", "Film", "Drama", "", "", "", "",
                Service.NETFLIX, "", "PG-13", "2026-11-01", "", "", false);
        Discovery.Pick old = new Discovery.Pick("movie/3", "Film", "", "", "", "", "",
                Service.NETFLIX, "", "", "2025-11-01", "", "", false);
        assertEquals("New Release", fresh.badge(MON));
        assertEquals("", old.badge(MON));
        assertEquals("Movie · Drama", fresh.kindAndGenres());
        assertEquals("Movie", old.kindAndGenres());
    }

    @Test public void loglineFillsTwoLinesWithWholeSentences() {
        assertEquals("Paris, 1830. A bell-ringer hides from the world in Notre-Dame.",
                Discovery.logline("Paris, 1830. A bell-ringer hides from the world in Notre-Dame. "
                        + "When a festival brings Esmeralda to the square, everything changes for him."));
        String one = "In the aftermath of Pearl Harbor, four college football stars enlist in the US Marines.";
        assertEquals(one, Discovery.logline(one + " They fight on Guadalcanal and Okinawa."));
        assertEquals("", Discovery.logline(""));
    }

    @Test public void logoInkFlagsDarkWordmarks() {
        assertTrue(LogoInk.isDark(new int[] {0xFF101010, 0xFF202020, 0x00FFFFFF}));
        assertFalse(LogoInk.isDark(new int[] {0xFFFFFFFF, 0xFFE0C060, 0x00000000}));
        assertFalse(LogoInk.isDark(new int[] {0x00000000}));
    }

    @Test public void theatreAndComingLabelsFormatDates() {
        Discovery.Pick theatre = new Discovery.Pick("movie/10", "Film", "Action", "", "", "", "",
                null, "", "PG-13", "2026-11-20", "", "", false);
        assertEquals("In theatres · Nov 20", theatre.theatreLabel(MON));

        Discovery.Pick upcomingSameYear = new Discovery.Pick("movie/11", "Next", "Drama", "", "", "", "",
                null, "", "PG-13", "2026-12-25", "", "", false);
        assertEquals("Coming Dec 25", upcomingSameYear.comingLabel(MON));

        Discovery.Pick upcomingNextYear = new Discovery.Pick("movie/12", "Future", "Sci-Fi", "", "", "", "",
                null, "", "PG-13", "2027-01-15", "", "", false);
        assertEquals("Coming Jan 15, 2027", upcomingNextYear.comingLabel(MON));

        assertEquals("New Season Wednesday", show("2024-01-01", "2026-12-02", "", true).comingLabel(MON));
        assertEquals("New Season · Jan 20, 2027", show("2024-01-01", "2027-01-20", "", true).comingLabel(MON));
    }

    @Test public void genreWeightsRankPreferredGenresHigher() {
        java.util.Map<String, Integer> weights = new java.util.HashMap<>();
        Discovery.addGenreWeights(weights, "Sci-Fi · Thriller", 3);
        Discovery.addGenreWeights(weights, "Thriller · Drama", 2);
        assertTrue(Discovery.genreScore("Sci-Fi · Thriller", weights) > Discovery.genreScore("Comedy", weights));
        assertEquals(8, Discovery.genreScore("Sci-Fi · Thriller", weights));
    }
}
