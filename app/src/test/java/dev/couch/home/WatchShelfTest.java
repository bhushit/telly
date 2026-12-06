package dev.couch.home;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import org.json.JSONObject;
import org.junit.Test;

public class WatchShelfTest {
    private static final TimeZone LA = TimeZone.getTimeZone("America/Los_Angeles");
    /** Dec 3 2026, 20:43 in Los Angeles. */
    private static final long DEC3 = 1_796_359_398_285L;
    private static final long MIN = 60_000L, DAY = 24 * 60 * MIN;

    private static JSONObject watch(String pkg, String app, long start, String title, int episode, long playedMin)
            throws Exception {
        JSONObject j = new JSONObject().put("type", "watch").put("id", pkg + "@" + start).put("pkg", pkg)
                .put("app", app).put("start", start).put("played_ms", playedMin * MIN).put("finished", true)
                .put("kind", episode > 0 ? "episode" : title == null ? "title" : "title");
        if (title != null) j.put("title", title);
        if (episode > 0) j.put("season", 1).put("episode", episode);
        return j;
    }

    @Test
    public void aBingeIsOneCardAndMonthsRunNewestFirst() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        for (int e = 1; e <= 6; e++)
            all.add(watch("com.hulu.livingroomplus", "Hulu", DEC3 + (e - 1) * 21 * MIN, "Abbott Elementary", e, 21));
        all.add(watch("com.netflix.ninja", "Netflix", DEC3 - DAY, null, 0, 51));
        all.add(watch("com.netflix.ninja", "Netflix", DEC3 - DAY + 60 * MIN, null, 0, 36));
        all.add(watch("com.disney.disneyplus", "Disney+", DEC3 - 40 * DAY, "Andor", 3, 40));

        List<WatchShelf.Month> months = WatchShelf.build(all, LA);
        assertEquals(2, months.size());
        assertEquals("December", months.get(0).label(2026));
        assertEquals("October", months.get(1).label(2026));
        assertEquals("October 2026", months.get(1).label(2027));

        List<WatchShelf.Card> dec = months.get(0).cards;
        assertEquals(2, dec.size());
        WatchShelf.Card abbott = dec.get(0);
        assertEquals("Abbott Elementary", abbott.title);
        assertEquals(WatchShelf.SHOW, abbott.kind);
        assertEquals(6, abbott.episodes);
        assertEquals("6 episodes · Dec 3", WatchShelf.caption(abbott, LA, DEC3));
        WatchShelf.Card netflix = dec.get(1);
        assertEquals(WatchShelf.APP, netflix.kind);
        assertEquals("Netflix", netflix.title);
        assertEquals("2 viewings, not named · Dec 2", WatchShelf.caption(netflix, LA, DEC3));
        assertEquals(6 * 21 * MIN + 87 * MIN, months.get(0).playedMs);
    }

    @Test
    public void youtubeIsOneCardOfVideosAndShorts() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        JSONObject video = watch(Viewing.YOUTUBE, "YouTube", DEC3, "Portrait of God", 0, 7).put("kind", "video")
                .put("channel", "Dylan Clark");
        all.add(video);
        for (int i = 0; i < 3; i++)
            all.add(watch(Viewing.YOUTUBE, "YouTube", DEC3 + i * MIN, null, 0, 1).put("kind", "short"));
        WatchShelf.Card yt = WatchShelf.build(all, LA).get(0).cards.get(0);
        assertEquals(WatchShelf.YOUTUBE, yt.kind);
        assertEquals("1 video · 3 Shorts · Dec 3", WatchShelf.caption(yt, LA, DEC3));
        assertEquals("Portrait of God · Dylan Clark", WatchShelf.entryName(video));
    }

    @Test
    public void aFilmLeftPartwayShowsHowFar() throws Exception {
        JSONObject film = watch("com.amazon.amazonvideo.livingroom", "Prime Video", DEC3, "The Ron Clark Story", 0, 9)
                .put("finished", false).put("to_ms", 832_000).put("duration_ms", 5_437_000);
        List<JSONObject> all = new ArrayList<>();
        all.add(film);
        WatchShelf.Card c = WatchShelf.build(all, LA).get(0).cards.get(0);
        assertEquals(WatchShelf.FILM, c.kind);
        assertEquals(0.153f, c.progress, 0.001f);
        assertEquals("15% watched · Dec 3", WatchShelf.caption(c, LA, DEC3));
        assertEquals("Thu, Dec 3 · 8:43 pm · 9 min · 15% · Prime Video", WatchShelf.entryDetail(film, LA));
    }

    @Test
    public void wordsForEpisodesAndTime() throws Exception {
        JSONObject generic = watch("p", "Disney+", DEC3, "The Remarried Empress", 10, 30).put("episode_title", "Chapter 10");
        assertEquals("S1 E10", WatchShelf.entryName(generic));
        JSONObject named = watch("p", "Hulu", DEC3, "Grey's Anatomy", 3, 30).put("episode_title", "It's All Wrong");
        assertEquals("S1 E3 · It's All Wrong", WatchShelf.entryName(named));
        assertEquals("45 min", WatchShelf.duration(45 * MIN));
        assertEquals("2 h 15 min", WatchShelf.duration(135 * MIN));
        assertEquals("31 h", WatchShelf.duration(31 * 60 * MIN + 10 * MIN));
    }
}
