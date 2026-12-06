package dev.couch.home;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the playback updates other apps publish into viewing sessions: one per thing watched, with when, for how long,
 * from where to where in it, and whatever name the app gave. Plain Java, fed explicit times, so the tests and the
 * backfill from the old now-playing log replay it exactly as the live listener does. {@link History} names what the
 * apps leave unnamed and writes the result.
 *
 * <p>What the apps send was measured on the onn on 2026-12-06 (docs/IDEAS.md, "Tested app by app"). Netflix flickers
 * between stopped and playing for a few seconds as an episode starts; Hulu says position 0 at the start of a resume;
 * Disney+ reports position 0 at the start and "unknown" when it stops; YouTube sends a fresh session for each Short.
 */
final class Viewing {
    /** PlaybackState values. */
    static final int STATE_NONE = 0, STATE_STOPPED = 1, STATE_PAUSED = 2, STATE_PLAYING = 3, STATE_ERROR = 7;

    /** A stop that isn't followed by playing again within this long ends the session (Netflix flickers at the start). */
    static final long STOP_GRACE_MS = 30_000;
    /** Paused longer than this, the next play starts a new session. */
    static final long PAUSE_LIMIT_MS = 30 * 60_000;
    /** Playing with no word from the app for this long: close it (the app went quiet without saying it stopped). */
    static final long SILENT_LIMIT_MS = 6 * 60 * 60_000;
    /** A new item starting this soon after the last one ended counts as rolling into it (autoplay, next episode). */
    static final long ROLL_MS = 30_000;

    /** One callback's worth of what an app says it's doing. Position and duration are -1 when unknown. */
    static final class Update {
        String pkg;
        long t;
        int state;
        long position = -1;
        long duration = -1;
        String title, subtitle, artist, mediaId;
        /** A playback session this listener hadn't seen before (YouTube makes one per Short, Disney+ one per item). */
        boolean newSession;
    }

    /** One stretch of watching one thing in one app. */
    static final class Session {
        String pkg;
        long start, end;
        long playedMs;
        /** Where in the item it started and where it got to; -1 when the app never said. */
        long fromMs = -1, toMs = -1;
        long durationMs = -1;
        String title, subtitle, artist, mediaId;
        /** Read from the app's screen (Apple TV), when the app itself names nothing. */
        String screenShow, screenEpisodeTitle;
        int screenSeason = -1, screenEpisode = -1;
        /** The next session in the same app, if it started within {@link #ROLL_MS} of this one ending. */
        Session next;
        /** The session this one followed closely, if any. */
        Session prev;
        /** When {@link #next} started; 0 if none. */
        long nextStart;
        boolean closed;

        int state = STATE_NONE;
        long lastAt;
        long lastPos = -1, lastPosAt;

        /** The item's identity as the app reports it, or "" when it says nothing. */
        String identity() {
            if (mediaId != null && !mediaId.isEmpty()) return mediaId;
            return title == null ? "" : title;
        }

        /** Best guess at the position now: the last reported one, plus time spent playing since. */
        long positionAt(long t) {
            if (lastPos < 0) return -1;
            return lastPos + (state == STATE_PLAYING ? Math.max(0, t - lastPosAt) : 0);
        }

        /**
         * Rolled straight on into the next item: the next session followed within seconds and began at the start (by
         * where it really started, since Hulu says 0 for a moment even as it resumes mid-episode).
         */
        boolean rolledIntoNext() {
            return next != null && nextStart - end <= ROLL_MS && next.fromMs >= 0 && next.fromMs < 15_000;
        }
    }

    interface Sink {
        void closed(Session s);
    }

    private final Map<String, Session> open = new HashMap<>();
    private final Map<String, Session> lastClosed = new HashMap<>();
    private final Sink sink;

    Viewing(Sink sink) {
        this.sink = sink;
    }

    void feed(Update u) {
        if (u == null || u.pkg == null) return;
        Session s = open.get(u.pkg);
        int category = category(u.state);
        if (s != null && startsNewItem(s, u, category)) {
            close(s, s.state == STATE_PLAYING ? u.t : s.lastAt);
            s = null;
        }
        if (s == null) {
            if (category != STATE_PLAYING) return;
            s = new Session();
            s.pkg = u.pkg;
            s.start = u.t;
            s.lastAt = u.t;
            Session prev = lastClosed.get(u.pkg);
            if (prev != null && u.t - prev.end <= ROLL_MS) {
                prev.next = s;
                prev.nextStart = u.t;
                s.prev = prev;
            }
            open.put(u.pkg, s);
        }
        advance(s, u.t);
        if (category != -1) s.state = category;
        // Netflix says 0 as it stops and Hulu as you leave: that's not where we got to.
        boolean reset = category != STATE_PLAYING && u.position < 1_000 && s.lastPos > 60_000;
        if (u.position >= 0 && !reset) {
            // Played time before the first real position says where it started (Hulu says 0 as it resumes).
            if (s.fromMs < 0 && u.position > 0) s.fromMs = Math.max(0, u.position - s.playedMs);
            s.lastPos = u.position;
            s.lastPosAt = u.t;
        }
        if (u.duration > 0) s.durationMs = u.duration;
        if (notEmpty(u.title)) s.title = u.title.trim();
        if (notEmpty(u.subtitle)) s.subtitle = u.subtitle.trim();
        if (notEmpty(u.artist)) s.artist = u.artist.trim();
        if (notEmpty(u.mediaId)) s.mediaId = u.mediaId;
    }

    /** Closes sessions whose app stopped, paused too long, or went silent. Call now and then. */
    void tick(long now) {
        for (Session s : new ArrayList<>(open.values())) {
            long quiet = now - s.lastAt;
            if (s.state == STATE_STOPPED && quiet >= STOP_GRACE_MS) close(s, s.lastAt);
            else if (s.state == STATE_PAUSED && quiet >= PAUSE_LIMIT_MS) close(s, s.lastAt);
            else if (s.state == STATE_PLAYING && quiet >= SILENT_LIMIT_MS) close(s, s.lastAt + remaining(s));
        }
    }

    /** How much of the item was left at the last word from the app; 0 if unknown. */
    private static long remaining(Session s) {
        return s.durationMs > 0 && s.lastPos >= 0 ? Math.max(0, s.durationMs - s.lastPos) : 0;
    }

    /** Closes everything still open, as of {@code now} (end of a backfill), except in apps still playing now. */
    void closeAll(long now, java.util.Set<String> stillPlaying) {
        for (Session s : new ArrayList<>(open.values()))
            if (!stillPlaying.contains(s.pkg)) close(s, s.state == STATE_PLAYING ? now : s.lastAt);
    }

    List<Session> openSessions() {
        return new ArrayList<>(open.values());
    }

    boolean idle() {
        return open.isEmpty();
    }

    /** A name read off the app's screen, for the session now open in that app. */
    void screenTitle(String pkg, String show, int season, int episode, String episodeTitle) {
        Session s = open.get(pkg);
        if (s == null || show == null) return;
        s.screenShow = show;
        s.screenSeason = season;
        s.screenEpisode = episode;
        s.screenEpisodeTitle = episodeTitle;
    }

    private void close(Session s, long end) {
        advance(s, end);
        s.end = Math.max(s.start, end);
        s.toMs = s.positionAt(end);
        if (s.toMs < 0 && s.fromMs >= 0) s.toMs = s.fromMs + s.playedMs;
        if (s.durationMs > 0 && s.toMs > s.durationMs) s.toMs = s.durationMs;
        s.closed = true;
        open.remove(s.pkg);
        lastClosed.put(s.pkg, s);
        sink.closed(s);
    }

    /** Counts time spent playing up to {@code t}. */
    private static void advance(Session s, long t) {
        if (t <= s.lastAt) return;
        long credit = t - s.lastAt;
        // Past the end of the item is an end screen saying "playing" (YouTube does), not watching.
        if (s.durationMs > 0 && s.lastPos >= 0) credit = Math.min(credit, Math.max(0, s.durationMs - s.lastPos));
        if (s.lastPos >= 0) {
            s.lastPos = s.positionAt(t);
            s.lastPosAt = t;
        }
        if (s.state == STATE_PLAYING) s.playedMs += credit;
        s.lastAt = t;
    }

    /**
     * Whether a play update is a different item from the open session: the app names something else, it starts again
     * near the beginning after getting well into the last one (the next episode), or it comes back after a long pause.
     */
    private static boolean startsNewItem(Session s, Update u, int category) {
        if (category == STATE_PLAYING) {
            if (s.state == STATE_PAUSED && u.t - s.lastAt > PAUSE_LIMIT_MS) return true;
            if (s.state == STATE_STOPPED && u.t - s.lastAt > STOP_GRACE_MS) return true;
        }
        // A different length is a different item (YouTube names no Short, but each has its own length).
        if (u.duration > 0 && s.durationMs > 0 && Math.abs(u.duration - s.durationMs) > 2_000) return true;
        if (category != STATE_PLAYING) return false;
        String id = notEmpty(u.mediaId) ? u.mediaId : notEmpty(u.title) ? u.title.trim() : "";
        if (!id.isEmpty() && !s.identity().isEmpty() && !id.equals(s.identity())) return true;
        boolean nearStart = u.position >= 0 && u.position < 15_000;
        if (nearStart && s.positionAt(u.t) > 60_000) return true;
        // A fresh playback session at the start, and the app names nothing different: a new Short or a replay.
        return u.newSession && nearStart && s.playedMs > 5_000;
    }

    /** Playing, paused or stopped; -1 for in-between states (buffering, connecting, seeking) that change nothing. */
    static int category(int state) {
        switch (state) {
            case STATE_PLAYING:
                return STATE_PLAYING;
            case STATE_PAUSED:
                return STATE_PAUSED;
            case STATE_NONE:
            case STATE_STOPPED:
            case STATE_ERROR:
                return STATE_STOPPED;
            default:
                return -1;
        }
    }

    // ---- Reading what a session was ----

    /** Disney+ puts the episode in the subtitle: "S1:E1 I Accidentally Vaporize My Pre-Algebra Teacher". */
    private static final Pattern DISNEY_EPISODE = Pattern.compile("^S(\\d+):E(\\d+)\\s*(.*)$");
    /** Apple TV's player, read off the screen: "S4, E10 · Being Alive, Ted Lasso". */
    private static final Pattern APPLE_PLAYER = Pattern.compile("^S(\\d+), E(\\d+) · (.+)$");

    /** {season, episode} and the episode's name from a Disney+-style subtitle, or null. */
    static Object[] parseSubtitle(String subtitle) {
        if (subtitle == null) return null;
        Matcher m = DISNEY_EPISODE.matcher(subtitle.trim());
        if (!m.matches()) return null;
        return new Object[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), m.group(3).trim()};
    }

    /** {show, season, episode, episode name} from Apple TV's player label, or null. */
    static Object[] parseApplePlayer(String label) {
        if (label == null) return null;
        Matcher m = APPLE_PLAYER.matcher(label.trim());
        if (!m.matches()) return null;
        String rest = m.group(3);
        // The show comes last; an episode name may hold a comma, a show name rarely does.
        int cut = rest.lastIndexOf(", ");
        if (cut <= 0) return null;
        return new Object[]{rest.substring(cut + 2).trim(), Integer.parseInt(m.group(1)),
                Integer.parseInt(m.group(2)), rest.substring(0, cut).trim()};
    }

    /** A trailer the app plays on its own pages (Disney+ titles these "… - Trailer"). */
    static boolean isTrailer(Session s) {
        return s.title != null && s.title.toLowerCase(java.util.Locale.ROOT).endsWith("- trailer");
    }

    static final String YOUTUBE = "com.google.android.youtube.tv";

    /** A YouTube Short: YouTube names nothing and the item is three minutes or less. */
    static boolean isShort(Session s) {
        return YOUTUBE.equals(s.pkg) && !notEmpty(s.title) && s.durationMs > 0 && s.durationMs <= 180_000;
    }

    /** Worth keeping: a minute of watching, or a Short watched for a few seconds. Trailers never. */
    static boolean worthKeeping(Session s) {
        if (isTrailer(s)) return false;
        if (isShort(s)) return s.playedMs >= 5_000;
        return s.playedMs >= 60_000;
    }

    /**
     * Watched to the end: it rolled into the next item, or got into the last few minutes (the credits). Unknown
     * length and no roll means we can't say, which reads as not finished.
     */
    static boolean finished(Session s, long durationMs) {
        if (s.rolledIntoNext() && s.toMs > 60_000) return true;
        if (durationMs <= 0 || s.toMs < 0) return false;
        return s.toMs >= durationMs - Math.max(180_000, durationMs / 20);
    }

    /**
     * The Continue Watching row this session most likely was, from the same app: one the app touched while it played
     * or just after, preferring one whose saved position is where the session stopped. A row first touched as the
     * next session started belongs to that one (Netflix lists the episode now playing, not the one before).
     */
    static WatchItem match(Session s, List<WatchItem> rows) {
        WatchItem best = null;
        long bestScore = Long.MAX_VALUE;
        // Netflix changes which episode its row shows without touching the row's time, so a run of episodes that
        // rolled one into the next is looked at as a whole: a row touched any time since the run began counts.
        long from = s.start;
        for (Session p = s.prev; p != null && p.rolledIntoNext(); p = p.prev) from = p.start;
        for (WatchItem it : rows) {
            if (it == null || !s.pkg.equals(it.pkg) || !notEmpty(it.title)) continue;
            long t = it.lastEngagementMs;
            if (t < from - 60_000 || t > s.end + 120_000) continue;
            boolean samePlace = s.toMs >= 0 && it.positionMs >= 0 && Math.abs(it.positionMs - s.toMs) <= 90_000;
            boolean upNext = it.type == WatchItem.TYPE_NEXT;
            // "Up next" is about the episode just finished, even when the next one has already begun to play.
            if (!upNext && s.nextStart > 0 && t >= s.nextStart - 15_000) continue;
            // After rolling on, the app's row is usually already the next item; only one saved where we stopped counts,
            // or an "Up next" row, which is published for the episode after the one just finished.
            if (s.rolledIntoNext() && !samePlace && !upNext) continue;
            long score;
            if (samePlace) score = Math.abs(it.positionMs - s.toMs);
            else if (upNext) score = 500_000_000L - t / 1000; // "Up next" rows come right after finishing one
            else score = 1_000_000_000L - t / 1000; // newest touch next
            if (score < bestScore) {
                bestScore = score;
                best = it;
            }
        }
        return best;
    }

    /** What a session was, as best we can tell. */
    static final class Named {
        String title, episodeTitle, channel, poster;
        int season = -1, episode = -1;
        long durationMs = -1;
        /** app, screen, continue_watching, inferred, or none. */
        String by = "none";
        String kind = "title";
        /** The name itself says it was finished (an "Up next" row for the episode after). */
        boolean finished;
    }

    /** Names a closed session from what the app said, its screen, or its Continue Watching rows. */
    static Named name(Session s, List<WatchItem> rows) {
        Named n = new Named();
        n.durationMs = s.durationMs;
        if (notEmpty(s.title)) {
            n.by = "app";
            n.title = s.title;
            Object[] ep = parseSubtitle(s.subtitle);
            if (ep != null) {
                n.season = (Integer) ep[0];
                n.episode = (Integer) ep[1];
                n.episodeTitle = notEmpty((String) ep[2]) ? (String) ep[2] : null;
            }
            if (YOUTUBE.equals(s.pkg)) {
                n.kind = "video";
                n.channel = notEmpty(s.artist) ? s.artist : null;
            }
        } else if (notEmpty(s.screenShow)) {
            n.by = "screen";
            n.title = s.screenShow;
            n.season = s.screenSeason;
            n.episode = s.screenEpisode;
            n.episodeTitle = s.screenEpisodeTitle;
        } else if (isShort(s)) {
            n.kind = "short";
        } else if (rows != null) {
            WatchItem it = match(s, rows);
            if (it != null && it.type == WatchItem.TYPE_NEXT) {
                // "Up next: E7" is published once E6 is finished, so this session was E6. Its name we don't know.
                int next = number(it.episode);
                if (next > 1) {
                    n.by = "continue_watching";
                    n.title = it.title.trim();
                    n.season = number(it.season);
                    n.episode = next - 1;
                    n.poster = it.posterUri;
                    n.finished = true;
                }
            } else if (it != null) {
                n.by = "continue_watching";
                n.title = it.title.trim();
                n.season = number(it.season);
                n.episode = number(it.episode);
                n.episodeTitle = notEmpty(it.episodeTitle) ? it.episodeTitle.trim() : null;
                n.poster = it.posterUri;
                if (n.durationMs <= 0 && it.durationMs > 0) n.durationMs = it.durationMs;
            }
        }
        if (n.episode > 0 && !"short".equals(n.kind)) n.kind = "episode";
        return n;
    }

    /**
     * The episode before a named one, for an unnamed session that rolled straight into it: Netflix, Hulu and Prime
     * only list the episode now playing, so a binge's earlier episodes are worked out from the one after. Null when it
     * can't be (no episode number, or it was the first).
     */
    static Named before(Named next) {
        if (next == null || next.title == null || next.episode <= 1 || "none".equals(next.by)) return null;
        Named n = new Named();
        n.by = "inferred";
        n.kind = "episode";
        n.title = next.title;
        n.season = next.season;
        n.episode = next.episode - 1;
        n.poster = next.poster;
        return n;
    }

    private static int number(String s) {
        if (s == null) return -1;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static boolean notEmpty(String s) {
        return s != null && !s.trim().isEmpty() && !"null".equals(s);
    }
}
