package dev.couch.home;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * The numbers behind a month's Telly Awards (MonthActivity): what we really watched, the binges, the nominees, the
 * latest night and where we watched. Plain Java over the history entries, for tests.
 *
 * <p>Only real viewing makes a title: at least ten minutes, and at least 40% of a film or half an episode (or finished).
 * Trailers, a few minutes of something abandoned and tests never appear. Every minute still counts toward the hours.
 */
final class MonthStats {
    /** Viewings closer together than this, in any app, are one sitting (for the latest night). */
    static final long SITTING_GAP_MS = 45 * 60_000;
    /** Episodes of one show with no more than this between them are one binge. */
    static final long BINGE_GAP_MS = 24 * 3_600_000L;
    static final long MIN_VIEW_MS = 10 * 60_000;

    static final class Title {
        String title, kind, pkg, app;
        long playedMs, last;
        final Set<String> episodes = new HashSet<>();

        boolean isShow() {
            return "show".equals(kind);
        }
    }

    static final class Binge {
        String title, pkg, app;
        int episodes;
        long start, end;
        /** Each viewing in the binge: {start, end, episode number}, in order. */
        final List<long[]> viewings = new ArrayList<>();
    }

    static final class Sitting {
        long start, end, playedMs;
        final List<JSONObject> entries = new ArrayList<>();
    }

    int year, month;
    long playedMs;
    int nights, videos, shorts;
    /** Titles we really watched, most watched first; and the same split into series and films. */
    final List<Title> titles = new ArrayList<>();
    final List<Title> series = new ArrayList<>(), films = new ArrayList<>();
    /** Most episodes first. */
    final List<Binge> binges = new ArrayList<>();
    final List<Sitting> sittings = new ArrayList<>();
    /** App label → time, most first; and each label's package, for its banner. */
    final LinkedHashMap<String, Long> apps = new LinkedHashMap<>();
    final Map<String, String> appPackages = new HashMap<>();
    /** The sitting that ended latest in the night (after midnight counts as later than 11 pm). */
    Sitting latest;
    /** Late night favorites: titles we really watched with time between 11 pm and 4 am, most late time first. */
    final List<Late> late = new ArrayList<>();
    /** Episodes really watched, across all series. */
    int episodes;
    /** The night (by its evening, a night running to 4 am) with the most watching, and how much. */
    long busiestNight, busiestNightMs;
    /** The two-hour window, by starting hour, holding the most watching: 21 means 9 to 11 pm. */
    int primeHour = -1;
    /** Shows and films (not YouTube or music) watched on Saturdays and Sundays; a night runs to 4 am. */
    long weekendMs;
    /** A waking day, for "how much of our weekend": an assumption, noted in DESIGN.md. */
    static final long WAKING_DAY_MS = 16 * 3_600_000L;

    /** Time watched in each hour of the day, 0 to 23. */
    final long[] hourMs = new long[24];
    /** Time watched each night (keyed by noon of the evening it began), and the title watched most that night. */
    final Map<Long, Long> nightMs = new HashMap<>();
    final Map<Long, String> nightTitle = new HashMap<>();

    /** At least this much after 11 pm makes a title a late-night favorite. */
    static final long LATE_MIN_MS = 20 * 60_000;
    /** Late night starts at 11 pm and runs to 4 am. */
    static final int LATE_FROM_HOUR = 23;

    static final class Late {
        Title title;
        long lateMs;
    }

    /** Real viewing: ten minutes or more, and 40% of a film or half an episode, or finished. */
    static boolean counts(JSONObject e) {
        long played = e.optLong("played_ms");
        if (played < MIN_VIEW_MS) return false;
        if (e.optBoolean("finished")) return true;
        boolean episode = "episode".equals(e.optString("kind"));
        long dur = e.optLong("duration_ms", -1), to = e.optLong("to_ms", -1);
        if (dur > 0 && to >= 0) return (double) to / dur >= (episode ? 0.5 : 0.4);
        // No length known: judge by time spent.
        return played >= (episode ? 15 : 40) * 60_000L;
    }

    static MonthStats of(List<JSONObject> entries, long now, TimeZone tz) {
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(now);
        return of(entries, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), tz);
    }

    static MonthStats of(List<JSONObject> entries, int year, int month, TimeZone tz) {
        MonthStats m = new MonthStats();
        m.year = year;
        m.month = month;
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        List<JSONObject> watches = new ArrayList<>();
        for (JSONObject e : entries) {
            if (!"watch".equals(e.optString("type"))) continue;
            cal.setTimeInMillis(e.optLong("start"));
            if (cal.get(Calendar.YEAR) == year && cal.get(Calendar.MONTH) == month) watches.add(e);
        }
        watches.sort((a, b) -> Long.compare(a.optLong("start"), b.optLong("start")));

        Map<String, Title> titles = new LinkedHashMap<>();
        Map<String, Long> titleTime = new HashMap<>();
        Map<String, Long> apps = new HashMap<>();
        Set<String> days = new HashSet<>();
        Sitting sitting = null;
        for (JSONObject e : watches) {
            long played = e.optLong("played_ms");
            long start = e.optLong("start");
            m.playedMs += played;
            String app = e.optString("app", e.optString("pkg"));
            apps.merge(app, played, Long::sum);
            m.appPackages.putIfAbsent(app, e.optString("pkg"));
            String kind = e.optString("kind");
            if ("short".equals(kind)) m.shorts++;
            if ("video".equals(kind)) m.videos++;
            // A night runs to 4 am: watching at 1 am belongs to the evening before.
            cal.setTimeInMillis(start - 4 * 3_600_000L);
            days.add(cal.get(Calendar.YEAR) + "-" + cal.get(Calendar.DAY_OF_YEAR));

            String title = e.optString("title", "");
            boolean named = !title.isEmpty() && !"video".equals(kind) && !"short".equals(kind);
            if (named) {
                String k = title.toLowerCase(Locale.ROOT);
                titleTime.merge(k, played, Long::sum);
                if (counts(e)) {
                    Title t = titles.computeIfAbsent(k, x -> new Title());
                    t.title = title;
                    t.kind = "episode".equals(kind) ? "show" : t.kind == null ? "film" : t.kind;
                    t.pkg = e.optString("pkg");
                    t.app = app;
                    t.last = start;
                    if (e.has("episode")) t.episodes.add(e.optInt("season", -1) + "x" + e.optInt("episode"));
                }
            }

            long end = Math.max(e.optLong("end"), start + played);
            if (sitting == null || start - sitting.end > SITTING_GAP_MS) {
                sitting = new Sitting();
                sitting.start = start;
                m.sittings.add(sitting);
            }
            sitting.entries.add(e);
            sitting.end = Math.max(sitting.end, end);
            sitting.playedMs += played;
        }
        m.nights = days.size();
        // A really-watched title's time includes its shorter viewings too (a resumed episode).
        for (Map.Entry<String, Title> x : titles.entrySet()) x.getValue().playedMs = titleTime.get(x.getKey());
        m.titles.addAll(titles.values());
        m.titles.sort((a, b) -> Long.compare(b.playedMs, a.playedMs));
        for (Title t : m.titles) (t.isShow() ? m.series : m.films).add(t);
        apps.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(x -> m.apps.put(x.getKey(), x.getValue()));
        m.binges.addAll(binges(watches));
        m.latest = latestNight(m.sittings, tz);
        Map<String, Long> lateTime = new HashMap<>();
        for (JSONObject e : watches) {
            String t = e.optString("title", "");
            if (t.isEmpty()) continue;
            long ms = lateMs(e.optLong("start"), end(e), Math.min(e.optLong("played_ms"), end(e) - e.optLong("start")), tz);
            if (ms > 0) lateTime.merge(t.toLowerCase(Locale.ROOT), ms, Long::sum);
        }
        for (Title t : m.titles) {
            Long ms = lateTime.get(t.title.toLowerCase(Locale.ROOT));
            if (ms == null || ms < LATE_MIN_MS) continue;
            Late l = new Late();
            l.title = t;
            l.lateMs = ms;
            m.late.add(l);
        }
        m.late.sort((a, b) -> Long.compare(b.lateMs, a.lateMs));
        for (Title t : m.series) m.episodes += t.episodes.size();
        numbers(m, watches, tz);
        return m;
    }

    /** The busiest night and the prime two hours. */
    private static void numbers(MonthStats m, List<JSONObject> watches, TimeZone tz) {
        Map<Long, Long> byNight = m.nightMs;
        long[] byHour = m.hourMs;
        Map<Long, Map<String, Long>> titlesByNight = new HashMap<>();
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        for (JSONObject e : watches) {
            long start = e.optLong("start"), played = e.optLong("played_ms");
            cal.setTimeInMillis(start - 4 * 3_600_000L);
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            if ((dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) && isShowOrFilm(e)) m.weekendMs += played;
            cal.set(Calendar.HOUR_OF_DAY, 12);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            byNight.merge(cal.getTimeInMillis(), played, Long::sum);
            String title = e.optString("title", "");
            if (!title.isEmpty() && !"short".equals(e.optString("kind")))
                titlesByNight.computeIfAbsent(cal.getTimeInMillis(), k -> new HashMap<>()).merge(title, played, Long::sum);
            // Spread the viewing over the hours it ran through.
            long end = Math.max(end(e), start + 1), span = end - start;
            for (long t = start; t < end; ) {
                cal.setTimeInMillis(t);
                long next = t - (cal.get(Calendar.MINUTE) * 60_000L + cal.get(Calendar.SECOND) * 1000L
                        + cal.get(Calendar.MILLISECOND)) + 3_600_000L;
                long slice = Math.min(end, next) - t;
                byHour[cal.get(Calendar.HOUR_OF_DAY)] += played * slice / span;
                t = next;
            }
        }
        for (Map.Entry<Long, Map<String, Long>> n : titlesByNight.entrySet()) {
            String best = null;
            long top = 0;
            for (Map.Entry<String, Long> t : n.getValue().entrySet())
                if (t.getValue() > top) {
                    top = t.getValue();
                    best = t.getKey();
                }
            m.nightTitle.put(n.getKey(), best);
        }
        for (Map.Entry<Long, Long> n : byNight.entrySet()) {
            if (n.getValue() > m.busiestNightMs) {
                m.busiestNightMs = n.getValue();
                m.busiestNight = n.getKey();
            }
        }
        long best = 0;
        for (int h = 0; h < 24; h++) {
            long pair = byHour[h] + byHour[(h + 1) % 24];
            if (pair > best) {
                best = pair;
                m.primeHour = h;
            }
        }
    }

    /** Apps whose time is videos or music, not shows and films. */
    private static final java.util.Set<String> NOT_SHOWS = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.google.android.youtube.tv", "com.google.android.youtube.tvmusic", "com.spotify.tv.android",
            "com.google.android.youtube.tvunplugged"));

    /** A show or a film: anything but YouTube videos, Shorts and music (named or not). */
    static boolean isShowOrFilm(JSONObject e) {
        String kind = e.optString("kind");
        return !"video".equals(kind) && !"short".equals(kind) && !NOT_SHOWS.contains(e.optString("pkg"));
    }

    /** Saturdays and Sundays in the month, up to and including {@code now}'s day if it's this month. */
    static int weekendDays(int year, int month, long now, TimeZone tz) {
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(now);
        boolean current = cal.get(Calendar.YEAR) == year && cal.get(Calendar.MONTH) == month;
        int today = cal.get(Calendar.DAY_OF_MONTH);
        cal.set(year, month, 1, 12, 0, 0);
        int days = cal.getActualMaximum(Calendar.DAY_OF_MONTH), n = 0;
        for (int d = 1; d <= days && (!current || d <= today); d++) {
            cal.set(Calendar.DAY_OF_MONTH, d);
            int dow = cal.get(Calendar.DAY_OF_WEEK);
            if (dow == Calendar.SATURDAY || dow == Calendar.SUNDAY) n++;
        }
        return n;
    }

    /** A share in words, gently: "a little", "about a tenth", "about a fifth", "about a third", "about half", "most". */
    static String share(double f) {
        if (f < .07) return "a little";
        if (f < .12) return "about a tenth";
        if (f < .18) return "about a sixth";
        if (f < .23) return "about a fifth";
        if (f < .29) return "about a quarter";
        if (f < .42) return "about a third";
        if (f < .6) return "about half";
        return "most";
    }

    /** Things everyone knows the length of, for putting hours in human terms. {minutes, words for one}. */
    private static final Object[][] LIKE = {
            {194, "watching Titanic"},
            {558, "the Lord of the Rings trilogy"},
            {330, "flying from LA to New York"},
            {660, "flying from LA to London"},
            {6_000, "watching every episode of Friends"},
    };

    /**
     * The month's time in human terms: "About as long as watching Titanic 5 times." Picks the comparison that comes
     * out nearest a whole number between 2 and 12; "" when nothing fits (under two Titanics).
     */
    static String like(long ms) {
        double minutes = ms / 60_000.0;
        String best = "";
        double bestOff = Double.MAX_VALUE;
        long bestWhole = Long.MAX_VALUE;
        for (Object[] l : LIKE) {
            double times = minutes / (Integer) l[0];
            long whole = Math.round(times);
            if (whole < 2 || whole > 12) continue;
            double off = Math.abs(times - whole) / whole;
            // Nearest a whole number wins; on a tie, the smaller number reads better.
            if (off < bestOff - 1e-9 || (Math.abs(off - bestOff) < 1e-9 && whole < bestWhole)) {
                bestOff = off;
                bestWhole = whole;
                best = "About as long as " + l[1] + " " + (whole == 2 ? "twice" : whole + " times") + ".";
            }
        }
        return best;
    }

    /** "9 to 11 pm", "11 pm to 1 am", "noon to 2 pm". */
    static String primeTime(int hour) {
        return hourName(hour, false) + " to " + hourName((hour + 2) % 24, true);
    }

    private static String hourName(int h, boolean suffix) {
        if (h == 12) return "noon";
        if (h == 0) return "midnight";
        int twelve = h % 12;
        return twelve + (suffix || (h < 12) != ((h + 2) % 24 < 12) ? (h < 12 ? " am" : " pm") : "");
    }

    /**
     * How much of a viewing fell between 11 pm and 4 am: the overlap of its span with those hours, scaled down if
     * it was paused part of the time (played less than its span).
     */
    static long lateMs(long start, long end, long played, TimeZone tz) {
        if (end <= start) return 0;
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        // The night windows that could touch this viewing: the one beginning the evening before, and that evening.
        cal.setTimeInMillis(start - 4 * 3_600_000L);
        cal.set(Calendar.HOUR_OF_DAY, LATE_FROM_HOUR);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long overlap = 0;
        for (int i = 0; i < 2; i++) {
            long from = cal.getTimeInMillis(), to = from + (24 + 4 - LATE_FROM_HOUR) * 3_600_000L;
            overlap += Math.max(0, Math.min(end, to) - Math.max(start, from));
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        long span = end - start;
        return played >= span ? overlap : overlap * Math.max(0, played) / span;
    }

    /** Runs of three or more episodes of one show, each within a day of the last. */
    static List<Binge> binges(List<JSONObject> watches) {
        Map<String, List<JSONObject>> byShow = new LinkedHashMap<>();
        for (JSONObject e : watches) {
            if (!e.has("episode") || e.optString("title", "").isEmpty() || !counts(e)) continue;
            byShow.computeIfAbsent(e.optString("title").toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(e);
        }
        List<Binge> out = new ArrayList<>();
        for (List<JSONObject> eps : byShow.values()) {
            List<JSONObject> run = new ArrayList<>();
            long lastEnd = 0;
            for (JSONObject e : eps) {
                if (!run.isEmpty() && e.optLong("start") - lastEnd > BINGE_GAP_MS) {
                    addRun(out, run);
                    run = new ArrayList<>();
                }
                run.add(e);
                lastEnd = Math.max(lastEnd, end(e));
            }
            addRun(out, run);
        }
        out.sort((a, b) -> a.episodes != b.episodes ? b.episodes - a.episodes
                : Long.compare(a.end - a.start, b.end - b.start));
        return out;
    }

    private static long end(JSONObject e) {
        return Math.max(e.optLong("end"), e.optLong("start") + e.optLong("played_ms"));
    }

    private static void addRun(List<Binge> out, List<JSONObject> run) {
        Set<String> eps = new HashSet<>();
        for (JSONObject e : run) eps.add(e.optInt("season", -1) + "x" + e.optInt("episode"));
        if (eps.size() < 3) return;
        Binge b = new Binge();
        JSONObject first = run.get(0);
        b.title = first.optString("title");
        b.pkg = first.optString("pkg");
        b.app = first.optString("app");
        b.episodes = eps.size();
        b.start = first.optLong("start");
        for (JSONObject e : run) {
            b.end = Math.max(b.end, end(e));
            b.viewings.add(new long[] {e.optLong("start"), end(e), e.optInt("episode")});
        }
        out.add(b);
    }

    /** "in one night", "in 19 hours", "over 3 days". */
    static String span(Binge b) {
        long hours = Math.round((b.end - b.start) / 3_600_000.0);
        if (hours <= 6) return "in one night";
        if (hours < 36) return "in " + hours + " hours";
        return "over " + Math.round(hours / 24.0) + " days";
    }

    /** The sitting whose end came latest in the night, counting the small hours as later than the evening. */
    private static Sitting latestNight(List<Sitting> sittings, TimeZone tz) {
        Sitting best = null;
        int bestMinute = -1;
        Calendar cal = Calendar.getInstance(tz, Locale.US);
        for (Sitting s : sittings) {
            cal.setTimeInMillis(s.end);
            int minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            // Measure from 4 am, so 1 am (21 h after) beats 11 pm (19 h after).
            int sinceFour = (minute - 240 + 1440) % 1440;
            if (sinceFour > bestMinute) {
                bestMinute = sinceFour;
                best = s;
            }
        }
        return best;
    }

    /** The title watched last in the latest sitting, for its artwork. */
    String latestTitle() {
        if (latest == null) return null;
        for (int i = latest.entries.size() - 1; i >= 0; i--) {
            String t = latest.entries.get(i).optString("title", "");
            if (!t.isEmpty() && !"video".equals(latest.entries.get(i).optString("kind"))) return t;
        }
        return null;
    }

    // ---- The mood ----

    /** TMDB genre → the month's mood, playfully. The first genre listed wins a tie. */
    private static final String[][] MOODS = {
            {"Romance", "A month in love"},
            {"Horror", "Spooky season"},
            {"Mystery", "A month of mysteries"},
            {"Crime", "A month of mysteries"},
            {"Thriller", "Edge of the sofa"},
            {"Action & Adventure", "Edge of the sofa"},
            {"Action", "Edge of the sofa"},
            {"Adventure", "Edge of the sofa"},
            {"Sci-Fi & Fantasy", "Other worlds"},
            {"Science Fiction", "Other worlds"},
            {"Fantasy", "Other worlds"},
            {"Comedy", "Comfort and laughs"},
            {"Animation", "Cartoon hours"},
            {"Family", "Cartoon hours"},
            {"Documentary", "Curious minds"},
            {"Reality", "Reality check"},
            {"Drama", "Big feelings"},
    };

    /**
     * The month's mood from its genres: {name, line, genre}. Each title's minutes count for every genre it has, and
     * the genre with the most minutes names the month; drama, which is on nearly everything, counts half.
     */
    static String[] mood(Map<String, Long> genreMinutes, long namedMs) {
        String best = null;
        long top = -1;
        for (String[] m : MOODS) {
            Long ms = genreMinutes.get(m[0]);
            if (ms == null) continue;
            long weight = "Drama".equals(m[0]) ? ms / 2 : ms;
            if (weight > top) {
                top = weight;
                best = m[0];
            }
        }
        if (best == null || namedMs <= 0) return null;
        String name = null;
        for (String[] m : MOODS) if (m[0].equals(best)) name = m[1];
        int share = (int) Math.round(100.0 * genreMinutes.get(best) / namedMs);
        // [3] says it in words, for cards that also show the genre mix in percentages.
        return new String[] {name, label(best) + " filled " + Math.min(100, share) + "% of what we watched.", best,
                label(best) + " ran through " + share(Math.min(1.0, share / 100.0)) + " of what we watched."};
    }

    private static String label(String genre) {
        switch (genre) {
            case "Action & Adventure":
                return "Action and adventure";
            case "Sci-Fi & Fantasy":
                return "Sci-fi and fantasy";
            default:
                return genre;
        }
    }

    /** "8:43 pm". */
    static String clock(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("h:mm a", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms)).replace("AM", "am").replace("PM", "pm");
    }

    /** "Thursday". */
    static String weekday(long ms, TimeZone tz) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("EEEE", Locale.US);
        f.setTimeZone(tz);
        return f.format(new java.util.Date(ms));
    }

    /** "December". */
    String monthName() {
        return new java.text.DateFormatSymbols(Locale.US).getMonths()[month];
    }
}
