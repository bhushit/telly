package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/** Replays playback traces captured on the onn on 2026-12-06 (times in seconds from the start of each). */
public class ViewingTest {
    private static final long T0 = 1_796_576_576_000L;
    private final List<Viewing.Session> closed = new ArrayList<>();
    private final Viewing v = new Viewing(closed::add);

    private Viewing.Update u(String pkg, double sec, int state, long pos) {
        Viewing.Update u = new Viewing.Update();
        u.pkg = pkg;
        u.t = T0 + (long) (sec * 1000);
        u.state = state;
        u.position = pos;
        return u;
    }

    private void feed(Viewing.Update u) {
        v.tick(u.t);
        v.feed(u);
    }

    private void end(double sec) {
        v.tick(T0 + (long) (sec * 1000));
    }

    private static WatchItem row(String pkg, String title, String season, String episode, double engagedSec, long pos, long dur) {
        WatchItem it = new WatchItem();
        it.pkg = pkg;
        it.title = title;
        it.season = season;
        it.episode = episode;
        it.lastEngagementMs = T0 + (long) (engagedSec * 1000);
        it.positionMs = pos;
        it.durationMs = dur;
        return it;
    }

    private static final String NETFLIX = "com.netflix.ninja";

    @Test
    public void netflixEpisodeThatRollsIntoTheNextIsNamedFromIt() {
        Viewing.Update seen = u(NETFLIX, 0, 0, -1);
        seen.newSession = true;
        feed(seen);
        // Netflix flickers between stopped and playing as the episode starts.
        double[][] trace = {{0, 3, 2}, {3, 2, 33}, {4, 1, 0}, {6, 3, 9}, {7, 1, 0}, {7.5, 3, 7}, {13, 2, 4590},
                {13.2, 1, 0}, {14, 3, 14}, {32, 2, 15472}, {36, 3, 15476}, {55, 2, 163088}, {57, 3, 163091},
                {62, 2, 297521}, {88, 3, 297524}, {111, 2, 2521682}, {111.2, 1, 0}, {117, 3, 7}, {300, 1, 0}};
        for (double[] p : trace) feed(u(NETFLIX, p[0], (int) p[1], (long) p[2]));
        end(400);

        assertEquals(2, closed.size());
        Viewing.Session e1 = closed.get(0), e2 = closed.get(1);
        assertEquals(T0, e1.start);
        assertEquals(2_521_682, e1.toMs);
        assertTrue(e1.rolledIntoNext());
        assertTrue(Viewing.finished(e1, -1));
        assertTrue(Viewing.worthKeeping(e1));

        // Continue Watching lists only the episode now playing, touched as it starts.
        List<WatchItem> rows = Collections.singletonList(
                row(NETFLIX, "Mistletoe Murders", "1", "2", 122, 0, 2_522_000));
        assertEquals("none", Viewing.name(e1, rows).by);
        Viewing.Named n2 = Viewing.name(e2, rows);
        assertEquals("continue_watching", n2.by);
        assertEquals(2, n2.episode);
        Viewing.Named n1 = Viewing.before(n2);
        assertEquals("Mistletoe Murders", n1.title);
        assertEquals(1, n1.episode);
        assertEquals("inferred", n1.by);

        // As measured: Netflix stamped the row at 9:03:08, during E1, though it shows E2. Still E2's, not E1's.
        List<WatchItem> stampedEarly = Collections.singletonList(
                row(NETFLIX, "Mistletoe Murders", "1", "2", 12, 0, 2_522_000));
        assertEquals("none", Viewing.name(e1, stampedEarly).by);
        assertEquals(2, Viewing.name(e2, stampedEarly).episode);
    }

    private static final String HULU = "com.hulu.livingroomplus";

    @Test
    public void huluResumeIsPlacedAndMatchedByWhereItStopped() {
        double[][] trace = {{0, 0, 0}, {0.4, 3, 0}, {70, 2, 1_576_640}, {72, 3, 1_585_502}, {77, 2, 1_590_357},
                {79, 3, 1_593_508}, {81, 2, 1_594_880}, {82, 3, 1_601_516}, {87, 2, 0}};
        for (double[] p : trace) feed(u(HULU, p[0], (int) p[1], (long) p[2]));
        end(87 + 31 * 60);

        assertEquals(1, closed.size());
        Viewing.Session s = closed.get(0);
        assertEquals(1_506_640, s.fromMs, 1_000);
        assertEquals(1_606_516, s.toMs, 1_000);
        assertEquals(T0 + 87_000, s.end);
        List<WatchItem> rows = Arrays.asList(
                row(HULU, "Grey's Anatomy", "23", "3", 120, 1_600_220, 2_581_000),
                row(HULU, "Abbott Elementary", "1", "7", -200_000, 0, 1_290_000));
        Viewing.Named n = Viewing.name(s, rows);
        assertEquals("Grey's Anatomy", n.title);
        assertEquals(3, n.episode);
        assertFalse(Viewing.finished(s, n.durationMs));
    }

    private static final String PRIME = "com.amazon.amazonvideo.livingroom";

    @Test
    public void primeFilmLeftPartwayIsNamedAfterItStops() {
        String id = "amzn1.dv.gti.f0b88ad7";
        double[][] trace = {{0, 0, 0}, {18, 0, 0}, {19, 6, 0}, {23, 3, 282_203}, {24, 6, 283_405}, {25, 2, 293_405},
                {30, 6, 293_730}, {34, 2, 810_405}, {34.4, 3, 810_685}, {43, 6, 819_431}, {44, 3, 829_421}};
        for (double[] p : trace) {
            Viewing.Update x = u(PRIME, p[0], (int) p[1], (long) p[2]);
            if (p[0] >= 18) x.mediaId = id;
            feed(x);
        }
        feed(u(PRIME, 47, 0, 0));
        end(100);

        assertEquals(1, closed.size());
        Viewing.Session s = closed.get(0);
        assertEquals(282_203, s.fromMs);
        assertEquals(832_000, s.toMs, 2_000);
        List<WatchItem> rows = Collections.singletonList(
                row(PRIME, "The Ron Clark Story", null, null, 90, 831_000, 5_437_000));
        Viewing.Named n = Viewing.name(s, rows);
        assertEquals("The Ron Clark Story", n.title);
        assertEquals("title", n.kind);
        assertEquals(5_437_000, n.durationMs);
    }

    private static final String DISNEY = "com.disney.disneyplus";

    @Test
    public void disneyNamesTheEpisodeAndPositionComesFromTimePlayed() {
        Viewing.Update[] trace = {u(DISNEY, 0, 8, -1), u(DISNEY, 1, 2, 0), u(DISNEY, 2, 3, 0), u(DISNEY, 5, 6, 0),
                u(DISNEY, 5.1, 3, 238), u(DISNEY, 109, 1, -1)};
        trace[0].newSession = true;
        for (Viewing.Update x : trace) {
            x.title = "Percy Jackson and the Olympians";
            x.subtitle = "S1:E1 I Accidentally Vaporize My Pre-Algebra Teacher";
            x.duration = 2_286_000;
            feed(x);
        }
        end(200);

        Viewing.Session s = closed.get(0);
        assertEquals(104_000, s.toMs, 1_000);
        Viewing.Named n = Viewing.name(s, null);
        assertEquals("app", n.by);
        assertEquals("episode", n.kind);
        assertEquals(1, n.season);
        assertEquals(1, n.episode);
        assertEquals("I Accidentally Vaporize My Pre-Algebra Teacher", n.episodeTitle);
    }

    @Test
    public void disneyTrailersAreNotKept() {
        Viewing.Update x = u(DISNEY, 0, 3, 0);
        x.title = "The Remarried Empress - Trailer";
        feed(x);
        feed(u(DISNEY, 71, 1, -1));
        end(200);
        assertFalse(Viewing.worthKeeping(closed.get(0)));
    }

    @Test
    public void youtubeVideoThenShortsAreSeparate() {
        Viewing.Update video = u(Viewing.YOUTUBE, 0, 3, 1_250);
        video.title = "This AI Company Is Ripping Us Off";
        video.artist = "Kurzgesagt – In a Nutshell";
        video.duration = 394_401;
        feed(video);
        feed(u(Viewing.YOUTUBE, 30, 3, 120_494));
        Viewing.Update s1 = u(Viewing.YOUTUBE, 36, 3, 39);
        s1.newSession = true;
        s1.duration = 63_041;
        feed(s1);
        Viewing.Update s2 = u(Viewing.YOUTUBE, 94, 3, 2);
        s2.newSession = true;
        s2.duration = 72_021;
        feed(s2);
        Viewing.Update s3 = u(Viewing.YOUTUBE, 101, 2, 1_248);
        s3.duration = 164_521;
        feed(s3);
        Viewing.Update s3play = u(Viewing.YOUTUBE, 102, 3, 1_300);
        s3play.duration = 164_521;
        feed(s3play);
        feed(u(Viewing.YOUTUBE, 140, 1, -1));
        end(200);

        assertEquals(4, closed.size());
        Viewing.Named n = Viewing.name(closed.get(0), null);
        assertEquals("video", n.kind);
        assertEquals("Kurzgesagt – In a Nutshell", n.channel);
        for (int i = 1; i < 4; i++) {
            assertTrue(Viewing.isShort(closed.get(i)));
            assertEquals("short", Viewing.name(closed.get(i), null).kind);
            assertTrue(Viewing.worthKeeping(closed.get(i)));
        }
    }

    @Test
    public void appleTvTitleComesFromItsScreen() {
        String apple = Service.APPLE.pkg;
        Viewing.Update x = u(apple, 0, 3, 6);
        x.duration = 3_322_000;
        feed(x);
        Object[] t = Viewing.parseApplePlayer("S4, E10 · Being Alive, Ted Lasso");
        v.screenTitle(apple, (String) t[0], (Integer) t[1], (Integer) t[2], (String) t[3]);
        Viewing.Update skip = u(apple, 120, 3, 3_322_000);
        skip.duration = 3_322_000;
        feed(skip);
        feed(u(apple, 130, 1, -1));
        end(200);

        Viewing.Session s = closed.get(0);
        Viewing.Named n = Viewing.name(s, null);
        assertEquals("screen", n.by);
        assertEquals("Ted Lasso", n.title);
        assertEquals(10, n.episode);
        assertEquals("Being Alive", n.episodeTitle);
        assertTrue(Viewing.finished(s, n.durationMs));
    }

    @Test
    public void parsesLabelsAndRejectsOthers() {
        assertNull(Viewing.parseApplePlayer("Continue Watching"));
        assertNull(Viewing.parseSubtitle("Fireship"));
        assertEquals(10, Viewing.parseSubtitle("S1:E10 Chapter 10")[1]);
    }

    @Test
    public void resumingTheSameEpisodeIsNotRollingOn() {
        feed(u(HULU, 0, 3, 1_500_000));
        feed(u(HULU, 100, 1, 1_600_000));
        feed(u(HULU, 120, 3, 1_610_000)); // back 20 s later, further into the same episode
        feed(u(HULU, 300, 1, 1_790_000));
        end(400);
        assertFalse(closed.get(0).rolledIntoNext());
        assertFalse(Viewing.finished(closed.get(0), 2_581_000));
    }

    @Test
    public void anUpNextRowNamesTheEpisodeBeforeItAsFinished() {
        feed(u(HULU, 0, 3, 0));
        feed(u(HULU, 1260, 1, 1_260_000));
        end(1400);
        WatchItem upNext = row(HULU, "Abbott Elementary", "1", "7", 1290, 0, 1_290_000);
        upNext.type = WatchItem.TYPE_NEXT;
        Viewing.Named n = Viewing.name(closed.get(0), Collections.singletonList(upNext));
        assertEquals("Abbott Elementary", n.title);
        assertEquals(6, n.episode);
        assertTrue(n.finished);
    }

    @Test
    public void anUpNextRowStillNamesTheEpisodeWhenTheNextOneHasBegun() {
        feed(u(HULU, 0, 3, 0));
        feed(u(HULU, 600, 3, 600_000));
        feed(u(HULU, 1270, 1, 1_270_000));
        feed(u(HULU, 1272, 3, 0)); // E7 autoplays for a few seconds
        feed(u(HULU, 1280, 1, 0));
        end(1400);
        WatchItem upNext = row(HULU, "Abbott Elementary", "1", "7", 1270, 0, 1_290_000);
        upNext.type = WatchItem.TYPE_NEXT;
        Viewing.Named n = Viewing.name(closed.get(0), Collections.singletonList(upNext));
        assertEquals(6, n.episode);
    }

    @Test
    public void aRolledEpisodeIsNotNamedAfterTheOneNowPlaying() {
        feed(u(NETFLIX, 0, 3, 0));
        feed(u(NETFLIX, 2500, 1, 2_500_000));
        feed(u(NETFLIX, 2505, 3, 5));
        end(3000);
        // Netflix's engagement time can predate the switch; the row's position (0) says it's the new episode.
        WatchItem e2 = row(NETFLIX, "Mistletoe Murders", "1", "2", 2000, 0, 2_522_000);
        assertEquals("none", Viewing.name(closed.get(0), Collections.singletonList(e2)).by);
    }

    @Test
    public void anEndScreenThatSaysPlayingDoesNotCountAsWatching() {
        Viewing.Update x = u(Viewing.YOUTUBE, 0, 3, 0);
        x.title = "Portrait of God (Short Horror Film)";
        x.duration = 450_021;
        feed(x);
        end(8 * 60 * 60); // YouTube said "playing" for hours on its end screen
        Viewing.Session s = closed.get(0);
        assertEquals(450_021, s.playedMs);
        assertEquals(T0 + 450_021, s.end);
    }

    @Test
    public void aLongPauseStartsANewSession() {
        feed(u(HULU, 0, 3, 100_000));
        feed(u(HULU, 120, 2, 220_000));
        feed(u(HULU, 120 + 40 * 60, 3, 220_000));
        assertEquals(1, closed.size());
        assertEquals(120_000, closed.get(0).playedMs);
    }
}
