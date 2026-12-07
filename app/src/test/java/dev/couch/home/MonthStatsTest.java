package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import org.json.JSONObject;
import org.junit.Test;

/** Modelled on what the onn recorded, Dec 1 to 6 2026, in Los Angeles. */
public class MonthStatsTest {
    private static final TimeZone LA = TimeZone.getTimeZone("America/Los_Angeles");
    private static final long MIN = 60_000L, HOUR = 60 * MIN;
    /** Thu Dec 3 2026, 8:43 pm in Los Angeles. */
    private static final long DEC3_2043 = 1_796_359_398_285L;

    private static JSONObject watch(String app, String pkg, long start, long playedMin, String title, int episode)
            throws Exception {
        JSONObject j = new JSONObject().put("type", "watch").put("app", app).put("pkg", pkg).put("start", start)
                .put("end", start + playedMin * MIN).put("played_ms", playedMin * MIN).put("finished", true)
                .put("kind", episode > 0 ? "episode" : "title");
        if (title != null) j.put("title", title);
        if (episode > 0) j.put("season", 1).put("episode", episode);
        return j;
    }

    private static List<JSONObject> week() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        // Thu Dec 3: six Abbott Elementary episodes back to back from 8:43 pm.
        for (int e = 1; e <= 6; e++)
            all.add(watch("Hulu", "hulu", DEC3_2043 + (e - 1) * 22 * MIN, 21, "Abbott Elementary", e));
        // Fri Dec 4 7:15 pm to Sat about 2:30 pm: ten episodes of The Remarried Empress, overnight in between.
        long fri = DEC3_2043 + 24 * HOUR - 88 * MIN;
        for (int e = 1; e <= 5; e++)
            all.add(watch("Disney+", "disney", fri + (e - 1) * 75 * MIN, 47, "The Remarried Empress", e));
        long sat = fri + 14 * HOUR + 21 * MIN;
        for (int e = 6; e <= 10; e++)
            all.add(watch("Disney+", "disney", sat + (e - 6) * 60 * MIN, 45, "The Remarried Empress", e));
        all.add(watch("Netflix", "netflix", DEC3_2043 - 24 * HOUR, 51, null, 0));
        // Tests and starts: under ten minutes, or not far enough in. None of these is a title we watched.
        all.add(watch("Disney+", "disney", DEC3_2043 + 60 * HOUR, 2, "Percy Jackson and the Olympians", 1)
                .put("finished", false));
        all.add(watch("Prime Video", "prime", DEC3_2043 + 61 * HOUR, 12, "The Ron Clark Story", 0)
                .put("finished", false).put("to_ms", 15 * MIN).put("duration_ms", 90 * MIN));
        all.add(watch("Disney+", "disney", DEC3_2043 + 62 * HOUR, 1, "The Remarried Empress - Trailer", 0));
        // November doesn't count.
        all.add(watch("Hulu", "hulu", DEC3_2043 - 10 * 24 * HOUR, 40, "The Circle", 1));
        return all;
    }

    @Test
    public void onlyRealViewingMakesATitle() throws Exception {
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        assertEquals(2, m.titles.size());
        assertEquals("The Remarried Empress", m.titles.get(0).title);
        assertEquals(10, m.titles.get(0).episodes.size());
        assertEquals("Abbott Elementary", m.series.get(1).title);
        assertTrue(m.films.isEmpty());
        // Every minute still counts toward the hours.
        assertEquals((6 * 21 + 5 * 47 + 5 * 45 + 51 + 2 + 12 + 1) * MIN, m.playedMs);
    }

    @Test
    public void realViewingRule() throws Exception {
        JSONObject film = watch("p", "p", 0, 50, "Film", 0).put("finished", false);
        assertTrue(MonthStats.counts(film.put("to_ms", 40 * MIN).put("duration_ms", 100 * MIN)));
        assertFalse(MonthStats.counts(film.put("to_ms", 39 * MIN)));
        JSONObject ep = watch("p", "p", 0, 20, "Show", 1).put("finished", false);
        assertTrue(MonthStats.counts(ep.put("to_ms", 22 * MIN).put("duration_ms", 44 * MIN)));
        assertFalse(MonthStats.counts(ep.put("to_ms", 21 * MIN)));
        assertFalse(MonthStats.counts(watch("p", "p", 0, 9, "Short one", 1)));
        // Without a length, time spent decides: 40 minutes of a film, 15 of an episode.
        assertTrue(MonthStats.counts(watch("p", "p", 0, 40, "Film", 0).put("finished", false)));
        assertFalse(MonthStats.counts(watch("p", "p", 0, 39, "Film", 0).put("finished", false)));
    }

    @Test
    public void bingesRunOverDaysAndThereCanBeSeveral() throws Exception {
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        assertEquals(2, m.binges.size());
        MonthStats.Binge empress = m.binges.get(0);
        assertEquals("The Remarried Empress", empress.title);
        assertEquals(10, empress.episodes);
        assertEquals("in 19 hours", MonthStats.span(empress));
        MonthStats.Binge abbott = m.binges.get(1);
        assertEquals(6, abbott.episodes);
        assertEquals("in one night", MonthStats.span(abbott));
        assertEquals("8:43 pm", MonthStats.clock(abbott.start, LA));
    }

    @Test
    public void aDayApartIsTwoBinges() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        for (int e = 1; e <= 3; e++) all.add(watch("Hulu", "hulu", DEC3_2043 + e * 30 * MIN, 25, "Show", e));
        for (int e = 4; e <= 6; e++)
            all.add(watch("Hulu", "hulu", DEC3_2043 + 3 * 24 * HOUR + e * 30 * MIN, 25, "Show", e));
        assertEquals(2, MonthStats.binges(all).size());
    }

    @Test
    public void theLatestNightCountsTheSmallHoursAsLater() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        all.add(watch("Hulu", "hulu", DEC3_2043, 120, "A", 0)); // ends 10:43 pm
        all.add(watch("Hulu", "hulu", DEC3_2043 + 26 * HOUR, 60, "B", 0)); // Fri 10:43 pm, ends 11:43 pm
        all.add(watch("Hulu", "hulu", DEC3_2043 + 51 * HOUR, 60, "C", 0)); // Sat 11:43 pm, ends 12:43 am
        MonthStats m = MonthStats.of(all, DEC3_2043, LA);
        assertEquals("12:43 am", MonthStats.clock(m.latest.end, LA));
        assertEquals("C", m.latestTitle());
    }

    @Test
    public void lateNightFavoritesAreWhatWeWatchedAfterEleven() throws Exception {
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        // Empress ran Friday 7:15 pm to after midnight; Abbott finished at 10:54 pm, before late night began.
        assertEquals(1, m.late.size());
        assertEquals("The Remarried Empress", m.late.get(0).title.title);
        assertTrue(m.late.get(0).lateMs > HOUR);
    }

    @Test
    public void lateTimeIsTheOverlapWithElevenToFour() {
        long elevenThirty = DEC3_2043 + 167 * MIN; // Thu 11:30 pm
        assertEquals(60 * MIN, MonthStats.lateMs(elevenThirty, elevenThirty + 60 * MIN, 60 * MIN, LA), MIN);
        long ten = DEC3_2043 + 77 * MIN; // 10:00 pm, running to midnight: one hour after eleven
        assertEquals(60 * MIN, MonthStats.lateMs(ten, ten + 2 * HOUR, 2 * HOUR, LA), MIN);
        long oneAm = elevenThirty + 90 * MIN; // Fri 1:00 am, to 5:00 am: three hours before four
        assertEquals(3 * HOUR, MonthStats.lateMs(oneAm, oneAm + 4 * HOUR, 4 * HOUR, LA), MIN);
        // Half of it paused: half the late time.
        assertEquals(30 * MIN, MonthStats.lateMs(elevenThirty, elevenThirty + 60 * MIN, 30 * MIN, LA), MIN);
        assertEquals(0, MonthStats.lateMs(DEC3_2043, DEC3_2043 + 2 * HOUR, 2 * HOUR, LA), MIN);
    }

    @Test
    public void theMonthInNumbers() throws Exception {
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        assertEquals(16, m.episodes);
        // Friday's evening and the small hours after it are one night: five Empress episodes.
        assertEquals("Friday", MonthStats.weekday(m.busiestNight, LA));
        assertEquals(5 * 47 * MIN, m.busiestNightMs);
        assertEquals(21, m.primeHour);
        assertEquals("9 to 11 pm", MonthStats.primeTime(21));
        assertEquals("11 pm to 1 am", MonthStats.primeTime(23));
        assertEquals("11 am to 1 pm", MonthStats.primeTime(11));
        assertEquals("noon to 2 pm", MonthStats.primeTime(12));
    }

    @Test
    public void hoursInHumanTerms() throws Exception {
        assertEquals("About as long as watching Titanic 5 times.", MonthStats.like(970 * MIN));
        assertEquals("About as long as flying from LA to London twice.", MonthStats.like(22 * HOUR));
        assertEquals("", MonthStats.like(3 * HOUR));
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        MonthStats.Binge b = m.binges.get(0);
        assertEquals(10, b.viewings.size());
        assertEquals(1, b.viewings.get(0)[2]);
        assertEquals(5, m.nightMs.size());
        assertEquals("The Remarried Empress", m.nightTitle.get(m.busiestNight));
        long sum = 0;
        for (long h : m.hourMs) sum += h;
        assertEquals(m.playedMs, sum, 2 * MIN);
    }

    @Test
    public void howMuchOfOurWeekend() throws Exception {
        MonthStats m = MonthStats.of(week(), DEC3_2043, LA);
        // Saturday's five Empress episodes (45 min each) plus Saturday evening's 15 minutes of starts and a
        // trailer; Friday night's after-midnight episode stays Friday's.
        assertEquals((5 * 45 + 15) * MIN, m.weekendMs);
        // Dec 2026: Sat 5 and Sun 6 by the 6th; all nine weekend days in the month seen from January.
        assertEquals(2, MonthStats.weekendDays(2026, 11, DEC3_2043 + 3 * 24 * HOUR, LA));
        assertEquals(8, MonthStats.weekendDays(2026, 11, DEC3_2043 + 40 * 24 * HOUR, LA));
        assertEquals("about a fifth", MonthStats.share(6.0 / 32));
        assertEquals("a little", MonthStats.share(.03));
        assertEquals("about half", MonthStats.share(.5));
        JSONObject yt = watch("YouTube", Viewing.YOUTUBE, 0, 30, "A video", 0).put("kind", "video");
        assertFalse(MonthStats.isShowOrFilm(yt));
        assertTrue(MonthStats.isShowOrFilm(watch("Netflix", "netflix", 0, 30, null, 0)));
    }

    @Test
    public void theMoodComesFromGenres() {
        Map<String, Long> g = new HashMap<>();
        g.put("Drama", 600 * MIN);
        g.put("Romance", 456 * MIN);
        g.put("Comedy", 126 * MIN);
        String[] mood = MonthStats.mood(g, 600 * MIN);
        assertEquals("A month in love", mood[0]);
        assertEquals("Romance filled 76% of what we watched.", mood[1]);
        Map<String, Long> drama = new HashMap<>();
        drama.put("Drama", 300 * MIN);
        drama.put("Comedy", 100 * MIN);
        assertEquals("Big feelings", MonthStats.mood(drama, 300 * MIN)[0]);
        assertNull(MonthStats.mood(new HashMap<>(), 0));
    }
}
