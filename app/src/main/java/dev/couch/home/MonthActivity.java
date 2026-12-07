package dev.couch.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The Telly Awards: a month's watching presented as an awards night (DESIGN.md, "The Telly Awards"). The curtain
 * rises on everything we watched, then time on the sofa, our nights, our top five, the binge, the cast, the mood, late night favorites and where we watched,
 * and the credits roll before the curtain falls. Right or OK moves on, Left goes back, Back leaves. Opened from the
 * month's first card in Watch History.
 */
public final class MonthActivity extends Activity {
    private static final String TAG = "CouchAwards";

    static Intent intent(Context ctx, int year, int month) {
        return new Intent(ctx, MonthActivity.class).putExtra("year", year).putExtra("month", month);
    }

    /** TMDB answers, kept while Telly runs so a second visit opens at once. */
    private static final Map<String, Discovery.Pick> PICKS = new ConcurrentHashMap<>();
    private static final Map<String, String> KEYS = new ConcurrentHashMap<>();
    private static final Map<String, List<Person>> CAST = new ConcurrentHashMap<>();
    /** Genres TMDB's keyword tags imply that its genre list can't say: TV has no "Romance" genre at all. */
    private static final Map<String, List<String>> TAGGED = new ConcurrentHashMap<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final TimeZone tz = TimeZone.getDefault();

    private FrameLayout stage, cardsLayer;
    private Curtain.Stage curtain;
    private LinearLayout dots;
    private final List<Card> cards = new ArrayList<>();
    private int at = -1;
    private boolean ready, ended;
    private long openedAt;
    private MonthStats stats;

    /**
     * One card: its view, what to start and stop as it shows and leaves, and what to pick up again (without replaying
     * its entrance) when Telly comes back to the front.
     */
    private static final class Card {
        final View view;
        Runnable onShow, onHide, onResume;

        Card(View view) {
            this.view = view;
        }
    }

    static final class Person {
        String name, character, photo, title;
        int order;
        long playedMs;
        int shows = 1;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        openedAt = SystemClock.uptimeMillis();
        stage = new FrameLayout(this);
        stage.setBackgroundColor(0xFF07080C);
        cardsLayer = new FrameLayout(this);
        stage.addView(cardsLayer, new FrameLayout.LayoutParams(-1, -1));
        int year = getIntent().getIntExtra("year", -1), month = getIntent().getIntExtra("month", -1);
        java.util.Calendar now = java.util.Calendar.getInstance(tz, Locale.US);
        if (year < 0) {
            year = now.get(java.util.Calendar.YEAR);
            month = now.get(java.util.Calendar.MONTH);
        }
        String under = new java.text.DateFormatSymbols(Locale.US).getMonths()[month] + " " + year;
        curtain = new Curtain.Stage(this, under);
        curtain.setHint("Gathering the nominees…");
        stage.addView(curtain, new FrameLayout.LayoutParams(-1, -1));
        setContentView(stage);
        int y = year, mo = month;
        io.execute(() -> {
            MonthStats m = MonthStats.of(History.read(this), y, mo, tz);
            gather(m);
            main.post(() -> {
                if (isDestroyed()) return;
                stats = m;
                build();
                ready = true;
                curtain.setHint(m.playedMs > 0 ? "Press OK to raise the curtain" : "Nothing watched yet this month");
            });
        });
    }

    // The drifting wall and the night sky loop forever: stop them while another app is in front.
    @Override protected void onStop() {
        super.onStop();
        if (at >= 0 && at < cards.size() && cards.get(at).onHide != null) cards.get(at).onHide.run();
    }

    @Override protected void onRestart() {
        super.onRestart();
        if (at >= 0 && at < cards.size() && cards.get(at).onResume != null) cards.get(at).onResume.run();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private int dp(float v) {
        return Tv.dp(this, v);
    }

    // ---------------------------------------------------------------- TMDB

    private static String norm(String title) {
        return title.toLowerCase(Locale.ROOT);
    }

    /** Details (art, logo, poster, genres) for every title we watched, and the cast of the top few. */
    private void gather(MonthStats m) {
        List<Future<?>> jobs = new ArrayList<>();
        for (MonthStats.Title t : m.titles.subList(0, Math.min(16, m.titles.size()))) {
            if (PICKS.containsKey(norm(t.title))) continue;
            jobs.add(io.submit(() -> {
                String key = KEYS.computeIfAbsent(norm(t.title), k -> {
                    String found = find(t.title, t.isShow());
                    return found == null ? "" : found;
                });
                if (key.isEmpty()) return;
                try {
                    PICKS.put(norm(t.title), Discovery.details(key, Collections.emptySet()));
                } catch (Exception e) {
                    Log.i(TAG, "No details for " + t.title + ": " + e.getClass().getSimpleName());
                }
                if (!TAGGED.containsKey(key)) TAGGED.put(key, taggedGenres(key));
            }));
        }
        await(jobs);
        jobs.clear();
        for (MonthStats.Title t : m.titles.subList(0, Math.min(4, m.titles.size()))) {
            String key = KEYS.get(norm(t.title));
            if (key == null || key.isEmpty() || CAST.containsKey(key)) continue;
            jobs.add(io.submit(() -> CAST.put(key, castOf(key))));
        }
        await(jobs);
    }

    private static void await(List<Future<?>> jobs) {
        for (Future<?> f : jobs) {
            try {
                f.get();
            } catch (Exception ignored) {
                // A title without details just shows without art.
            }
        }
    }

    /** TMDB's key for a title ("tv/123"), searching shows first for a series. */
    private static String find(String title, boolean show) {
        try {
            JSONObject page = Discovery.tmdb("search/" + (show ? "tv" : "multi")
                    + "?include_adult=false&language=en-US&page=1&query=" + Uri.encode(title));
            JSONArray rows = page.optJSONArray("results");
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject r = rows.getJSONObject(i);
                String type = r.optString("media_type", show ? "tv" : "");
                if (type.equals("tv") || type.equals("movie")) return type + "/" + r.getInt("id");
            }
        } catch (Exception e) {
            Log.i(TAG, "No TMDB match for " + title + ": " + e.getClass().getSimpleName());
        }
        return null;
    }

    /** Keyword tags that mean a genre: a show tagged "romance" or "love triangle" is a romance. */
    private static final String[][] TAGS = {
            {"Romance", "romance", "love", "romantic", "dating", "marriage", "wedding", "love triangle"},
            {"Horror", "horror", "haunted", "ghost", "supernatural horror", "slasher"},
            {"Comedy", "sitcom", "workplace comedy", "mockumentary"},
    };

    private static List<String> taggedGenres(String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONObject page = Discovery.tmdb(key + "/keywords");
            JSONArray tags = page.optJSONArray(key.startsWith("tv/") ? "results" : "keywords");
            for (String[] g : TAGS) {
                boolean hit = false;
                for (int i = 0; tags != null && i < tags.length() && !hit; i++) {
                    String name = tags.getJSONObject(i).optString("name").toLowerCase(Locale.ROOT);
                    for (int k = 1; k < g.length && !hit; k++) hit = name.equals(g[k]) || name.contains(g[k] + " ");
                }
                if (hit) out.add(g[0]);
            }
        } catch (Exception e) {
            Log.i(TAG, "No keywords for " + key + ": " + e.getClass().getSimpleName());
        }
        return out;
    }

    /** A title's genres: TMDB's list, plus what its keyword tags add. */
    private List<String> genresOf(String title) {
        List<String> out = new ArrayList<>();
        Discovery.Pick p = pick(title);
        if (p != null && p.genres != null)
            for (String g : p.genres.split("·")) if (!g.trim().isEmpty()) out.add(g.trim());
        String key = KEYS.get(norm(title));
        List<String> tagged = key == null ? null : TAGGED.get(key);
        if (tagged != null) for (String g : tagged) if (!out.contains(g)) out.add(g);
        return out;
    }

    /** The top-billed cast with photos, in billing order. */
    private static List<Person> castOf(String key) {
        List<Person> out = new ArrayList<>();
        try {
            boolean show = key.startsWith("tv/");
            JSONObject credits = Discovery.tmdb(key + (show ? "/aggregate_credits" : "/credits") + "?language=en-US");
            JSONArray cast = credits.optJSONArray("cast");
            for (int i = 0; cast != null && i < cast.length() && out.size() < 4; i++) {
                JSONObject c = cast.getJSONObject(i);
                if (c.isNull("profile_path")) continue;
                Person p = new Person();
                p.name = c.optString("name");
                p.photo = "https://image.tmdb.org/t/p/w342" + c.getString("profile_path");
                JSONArray roles = c.optJSONArray("roles");
                p.character = show && roles != null && roles.length() > 0
                        ? roles.optJSONObject(0).optString("character") : c.optString("character");
                p.order = i;
                out.add(p);
            }
        } catch (Exception e) {
            Log.i(TAG, "No cast for " + key + ": " + e.getClass().getSimpleName());
        }
        return out;
    }

    private Discovery.Pick pick(String title) {
        return title == null ? null : PICKS.get(norm(title));
    }

    /**
     * The month's cast: the leads of what we watched most, the top show's first-billed lead first. An actor in two
     * of our titles is noted.
     */
    private List<Person> cast(MonthStats m) {
        Map<String, Person> byName = new LinkedHashMap<>();
        for (MonthStats.Title t : m.titles.subList(0, Math.min(4, m.titles.size()))) {
            String key = KEYS.get(norm(t.title));
            List<Person> people = key == null ? null : CAST.get(key);
            if (people == null) continue;
            int take = byName.isEmpty() ? 3 : 2;
            for (Person p : people.subList(0, Math.min(take, people.size()))) {
                Person known = byName.get(p.name);
                if (known != null) {
                    known.shows++;
                    known.playedMs += t.playedMs;
                    continue;
                }
                Person copy = new Person();
                copy.name = p.name;
                copy.character = p.character;
                copy.photo = p.photo;
                copy.order = p.order;
                copy.title = t.title;
                copy.playedMs = t.playedMs;
                byName.put(p.name, copy);
            }
        }
        return new ArrayList<>(byName.values());
    }

    // ---------------------------------------------------------------- the show

    private void build() {
        MonthStats m = stats;
        if (m.playedMs <= 0) return;
        if (!m.titles.isEmpty()) cards.add(wall(m));
        cards.add(time(m));
        if (m.nights > 0) cards.add(nights(m));
        if (!m.titles.isEmpty()) cards.add(top(m));
        if (!m.binges.isEmpty()) cards.add(binge(m));
        List<Person> cast = cast(m);
        if (!cast.isEmpty()) cards.add(cast(cast));
        Card mood = mood(m);
        if (mood != null) cards.add(mood);
        Card late = latest(m);
        if (late != null) cards.add(late);
        if (!m.apps.isEmpty()) cards.add(apps(m));
        cards.add(credits(m, cast));
        for (Card c : cards) {
            c.view.setVisibility(View.GONE);
            cardsLayer.addView(c.view, new FrameLayout.LayoutParams(-1, -1));
        }
        dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < cards.size(); i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0xFFFFFFFF);
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(6), dp(6));
            lp.setMargins(dp(4), 0, dp(4), 0);
            dots.addView(d, lp);
        }
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        dl.bottomMargin = dp(Tv.SAFE_BOTTOM);
        cardsLayer.addView(dots, dl);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (event.getDownTime() < openedAt) return true;
        return super.onKeyUp(keyCode, event);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        // The OK that opened this screen isn't a press inside it.
        if (event.getDownTime() < openedAt && keyCode != KeyEvent.KEYCODE_BACK) return true;
        boolean forward = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER;
        if (forward) {
            if (!ready || cards.isEmpty()) return true;
            if (ended) {
                if (keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) finish();
                return true;
            }
            if (!curtain.isOpen()) {
                curtain.open(null);
                go(0, 1);
                return true;
            }
            if (at < cards.size() - 1) go(at + 1, 1);
            else endShow();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (!ready || cards.isEmpty()) return true;
            if (ended) {
                ended = false;
                curtain.open(null);
                go(at, -1);
            } else if (curtain.isOpen() && at > 0) {
                go(at - 1, -1);
            } else if (curtain.isOpen()) {
                hide(cards.get(at));
                curtain.close(monthLine(), "Press OK to raise the curtain");
                at = -1;
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) return true;
        return super.onKeyDown(keyCode, event);
    }

    private String monthLine() {
        return stats.monthName() + " " + stats.year;
    }

    /** Moves to card {@code to}: the old one slips away the way we're going while the new one settles in. */
    private void go(int to, int direction) {
        Card old = at >= 0 && at != to ? cards.get(at) : null;
        Card next = cards.get(to);
        at = to;
        for (int i = 0; i < dots.getChildCount(); i++) dots.getChildAt(i).setAlpha(i == to ? 1f : .3f);
        dots.setVisibility(to == cards.size() - 1 ? View.GONE : View.VISIBLE);
        next.view.setVisibility(View.VISIBLE);
        next.view.bringToFront();
        dots.bringToFront();
        if (next.onShow != null) next.onShow.run();
        if (old != null) hide(old);
        if (!Tv.motion() || old == null) {
            next.view.setAlpha(1f);
            next.view.setTranslationX(0);
            if (old != null) old.view.setVisibility(View.GONE);
            return;
        }
        float shift = dp(24) * direction;
        View ov = old.view;
        ov.animate().cancel();
        ov.animate().alpha(0f).translationX(-shift).setDuration(Tv.QUICK + 60).setInterpolator(Tv.EXIT)
                .withEndAction(() -> {
                    ov.setVisibility(View.GONE);
                    ov.setTranslationX(0);
                    ov.setAlpha(1f);
                }).start();
        next.view.setAlpha(0f);
        next.view.setTranslationX(shift);
        next.view.animate().alpha(1f).translationX(0).setDuration(Tv.SLOW).setInterpolator(Tv.ENTER).start();
    }

    private void hide(Card c) {
        if (c.onHide != null) c.onHide.run();
    }

    /** The credits have rolled: the curtain falls with the sign-off on it. */
    private void endShow() {
        if (ended) return;
        ended = true;
        java.util.Calendar now = java.util.Calendar.getInstance(tz, Locale.US);
        boolean current = now.get(java.util.Calendar.YEAR) == stats.year && now.get(java.util.Calendar.MONTH) == stats.month;
        String next = new java.text.DateFormatSymbols(Locale.US).getMonths()[(stats.month + 1) % 12];
        curtain.close(current ? "To be continued" : "See you in " + next, "OK to leave · ← to look again");
    }

    // ---------------------------------------------------------------- frames and words

    /** A card's frame: a title's backdrop full-bleed under the hero's shades, or the page colour. */
    private FrameLayout frame(Discovery.Pick art, float dim) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Tv.pageBackground());
        if (art != null && art.art != null && !art.art.isEmpty()) {
            ImageView back = new ImageView(this);
            back.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(back, new FrameLayout.LayoutParams(-1, -1));
            ImageLoader.shared(this).into(back, art.art, getResources().getDisplayMetrics().widthPixels, null);
            View left = new View(this);
            left.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[] {0xF2090D14, 0x99090D14, 0x00090D14}));
            f.addView(left, new FrameLayout.LayoutParams(-1, -1));
            View bottom = new View(this);
            bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[] {0xCC090D14, 0x00090D14}));
            f.addView(bottom, new FrameLayout.LayoutParams(-1, dp(160), Gravity.BOTTOM));
            if (dim > 0) {
                View veil = new View(this);
                veil.setBackgroundColor(Tv.blend(0x00090D14, 0xD9090D14, dim));
                f.addView(veil, new FrameLayout.LayoutParams(-1, -1));
            }
        }
        return f;
    }

    /** The text column at the inset, resting low as the hero's does. */
    private LinearLayout column(FrameLayout f, float widthShare) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int width = (int) (getResources().getDisplayMetrics().widthPixels * widthShare);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, -2, Gravity.BOTTOM | Gravity.START);
        lp.leftMargin = dp(Tv.INSET);
        lp.bottomMargin = dp(Tv.SAFE_BOTTOM + 40);
        f.addView(col, lp);
        return col;
    }

    /**
     * The card's one line, as a host would say it, in the awards lettering: the fact between asterisks picked out in
     * gold ("*17 hours* on the sofa."). A soft shadow keeps it legible over artwork.
     */
    private TextView say(LinearLayout col, String marked) {
        TextView t = Tv.text(this, Tv.Type.LINE);
        t.setText(gold(marked));
        t.setLineSpacing(dp(4), 1f);
        t.setShadowLayer(dp(12), 0, dp(2), 0xB3000000);
        col.addView(t, new LinearLayout.LayoutParams(-2, -2));
        return t;
    }

    /** "*17 hours* on the sofa." with the starred part in solid gold. */
    private static CharSequence gold(String marked) {
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        boolean on = false;
        for (String part : marked.split("\\*", -1)) {
            int from = b.length();
            b.append(part);
            if (on) b.setSpan(new android.text.style.ForegroundColorSpan(Curtain.GOLD), from, b.length(), 0);
            on = !on;
        }
        return b;
    }

    /** The sentence beneath the line. */
    private TextView aside(LinearLayout col, String text, int topDp) {
        TextView t = Tv.text(this, Tv.Type.ASIDE);
        t.setText(text);
        t.setLineSpacing(dp(3), 1f);
        t.setShadowLayer(dp(8), 0, dp(1), 0x99000000);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        col.addView(t, lp);
        return t;
    }

    private static final String[] WORDS = {"no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
            "twenty"};

    /** Small numbers in words, as they'd be said: "ten episodes"; bigger ones in figures. */
    static String said(long n) {
        return n >= 0 && n < WORDS.length ? WORDS[(int) n] : String.valueOf(n);
    }

    static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private TextView line(LinearLayout col, Tv.Type type, String text, int topDp) {
        TextView t = Tv.text(this, type);
        t.setText(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        col.addView(t, lp);
        return t;
    }

    /** The title's logo, as large as a card's subject deserves, or its name typeset. */
    private void titleBlock(LinearLayout col, Discovery.Pick p, String title) {
        if (p != null && p.logo != null && !p.logo.isEmpty()) {
            ImageView logo = new ImageView(this);
            logo.setScaleType(ImageView.ScaleType.FIT_START);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(Tv.STORY_LOGO_W), dp(Tv.STORY_LOGO_H));
            lp.topMargin = dp(12);
            col.addView(logo, lp);
            ImageLoader.shared(this).into(logo, p.logo, dp(Tv.STORY_LOGO_W), null);
        } else {
            TextView t = line(col, Tv.Type.TITLE, title, 10);
            t.setMaxLines(2);
        }
    }

    /** A poster: TMDB's, or the title typeset. */
    private View poster(String title, int w) {
        RoundFrame face = new RoundFrame(this, dp(Tv.CORNER), 0xFF273443, 0, 0);
        TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
        name.setText(title);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(8), 0, dp(8), 0);
        face.addView(name, new FrameLayout.LayoutParams(-1, -1));
        Discovery.Pick p = pick(title);
        if (p != null && p.poster != null && !p.poster.isEmpty()) {
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(img, new FrameLayout.LayoutParams(-1, -1));
            ImageLoader.shared(this).into(img, p.poster, w, null);
        }
        face.setElevation(dp(10));
        return face;
    }

    private static String hours(long ms) {
        long min = Math.round(ms / 60_000.0);
        if (min < 60) return min + (min == 1 ? " minute" : " minutes");
        long h = Math.round(min / 60.0);
        return h + (h == 1 ? " hour" : " hours");
    }

    private static String plural(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    /** "Friday 7:15 pm to Saturday 2:35 pm", or "Thursday 8:43 to 11:00 pm" within one day. */
    private String when(long start, long end) {
        String a = MonthStats.weekday(start, tz), b = MonthStats.weekday(end - 4 * 3_600_000L, tz);
        String first = MonthStats.weekday(start - 4 * 3_600_000L, tz);
        if (first.equals(b)) return a + ", " + MonthStats.clock(start, tz) + " to " + MonthStats.clock(end, tz);
        return a + " " + MonthStats.clock(start, tz) + " to " + MonthStats.weekday(end, tz) + " "
                + MonthStats.clock(end, tz);
    }

    // ---------------------------------------------------------------- the cards

    /** The curtain rises on everything we watched, drifting past. */
    private Card wall(MonthStats m) {
        List<String[]> items = new ArrayList<>();
        for (MonthStats.Title t : m.titles) {
            Discovery.Pick p = pick(t.title);
            items.add(new String[] {t.title, p != null && p.poster != null && !p.poster.isEmpty() ? p.poster : null});
        }
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF07080C);
        DriftWall wall = new DriftWall(this, items);
        f.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {0xF207080C, 0xB307080C, 0x0007080C}));
        f.addView(shade, new FrameLayout.LayoutParams(-1, dp(300), Gravity.BOTTOM));
        LinearLayout col = column(f, .8f);
        int shows = m.series.size(), films = m.films.size();
        String what = shows > 0 && films > 0
                ? said(shows) + (shows == 1 ? " show" : " shows") + " and " + said(films) + (films == 1 ? " film" : " films")
                : shows > 0 ? said(shows) + (shows == 1 ? " show" : " shows") : said(films) + (films == 1 ? " film" : " films");
        say(col, "*" + capital(what) + "* kept us company.");
        String yt = m.videos + m.shorts > 0 ? ", plus " + youtube(m) + " on YouTube we won't talk about" : "";
        aside(col, hours(m.playedMs) + " across " + said(m.nights) + (m.nights == 1 ? " night" : " nights") + yt + ".", 12);
        Card c = new Card(f);
        c.onShow = () -> wall.setRunning(true);
        c.onHide = () -> wall.setRunning(false);
        c.onResume = c.onShow;
        return c;
    }

    private static String youtube(MonthStats m) {
        List<String> parts = new ArrayList<>();
        if (m.videos > 0) parts.add(plural(m.videos, "video", "videos"));
        if (m.shorts > 0) parts.add(plural(m.shorts, "Short", "Shorts"));
        return TextUtils.join(" and ", parts);
    }

    // ---------------------------------------------------------------- time and nights

    /** The line's number counting up inside it, gold: "*0 hours* on the sofa." to "*17 hours* on the sofa." */
    private void countUp(TextView t, long to, String unit, String rest, long delay) {
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(Tv.motion() ? 1400 : 0);
        a.setStartDelay(Tv.motion() ? delay : 0);
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(2.2f));
        a.addUpdateListener(x -> t.setText(gold("*" + Math.round(to * (float) x.getAnimatedValue()) + unit + "*" + rest)));
        a.start();
    }

    private List<String[]> wallItems(MonthStats m) {
        List<String[]> items = new ArrayList<>();
        for (MonthStats.Title t : m.titles) {
            Discovery.Pick p = pick(t.title);
            items.add(new String[] {t.title, p != null && p.poster != null && !p.poster.isEmpty() ? p.poster : null});
        }
        return items;
    }

    /**
     * Time on the sofa: the hours counting up, huge, put in human terms, over the month's posters drifting faintly;
     * beside it the day as a ring, lit where we watch, prime time in gold.
     */
    private Card time(MonthStats m) {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF07080C);
        DriftWall wall = null;
        if (!m.titles.isEmpty()) {
            wall = new DriftWall(this, wallItems(m));
            wall.setAlpha(.18f);
            f.addView(wall, new FrameLayout.LayoutParams(-1, -1));
        }
        View veil = new View(this);
        veil.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xF207080C, 0xB307080C, 0x6607080C}));
        f.addView(veil, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                (int) (getResources().getDisplayMetrics().widthPixels * .52f), -2, Gravity.CENTER_VERTICAL);
        cp.leftMargin = dp(Tv.INSET);
        f.addView(col, cp);
        boolean hoursWorth = m.playedMs >= 3_600_000L;
        long value = hoursWorth ? Math.round(m.playedMs / 3_600_000.0) : Math.round(m.playedMs / 60_000.0);
        String unit = hoursWorth ? (value == 1 ? " hour" : " hours") : " minutes";
        TextView big = say(col, "*" + value + unit + "* on the sofa.");
        String like = MonthStats.like(m.playedMs);
        if (!like.isEmpty()) aside(col, like, 14);
        // How much of our weekend went to shows and films, against the waking hours, gently in words.
        int weekendDays = MonthStats.weekendDays(m.year, m.month, System.currentTimeMillis(), tz);
        if (m.weekendMs > 0 && weekendDays > 0) {
            boolean one = weekendDays <= 2;
            double part = (double) m.weekendMs / (weekendDays * MonthStats.WAKING_DAY_MS);
            aside(col, capital(one ? "this weekend, " : "on weekends, ") + "shows and films took "
                    + MonthStats.share(part) + " of our waking hours.", 10);
        }

        FrameLayout clock = new FrameLayout(this);
        AwardsArt.ClockRing ring = new AwardsArt.ClockRing(this, m.hourMs, m.primeHour);
        clock.addView(ring, new FrameLayout.LayoutParams(-1, -1));
        if (m.primeHour >= 0) {
            LinearLayout centre = new LinearLayout(this);
            centre.setOrientation(LinearLayout.VERTICAL);
            centre.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView pl = Tv.text(this, Tv.Type.LABEL);
            pl.setText("PRIME TIME");
            pl.setLetterSpacing(.14f);
            pl.setTextColor(Curtain.GOLD);
            centre.addView(pl);
            TextView pt = Tv.text(this, Tv.Type.CARD_TITLE);
            pt.setText(MonthStats.primeTime(m.primeHour));
            pt.setPadding(0, dp(6), 0, 0);
            centre.addView(pt);
            clock.addView(centre, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        }
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(330), dp(330), Gravity.CENTER_VERTICAL | Gravity.END);
        rp.rightMargin = dp(Tv.INSET);
        f.addView(clock, rp);

        Card c = new Card(f);
        DriftWall w = wall;
        c.onShow = () -> {
            if (w != null) w.setRunning(true);
            countUp(big, value, unit, " on the sofa.", 250);
            ring.play();
        };
        c.onHide = () -> {
            if (w != null) w.setRunning(false);
        };
        c.onResume = () -> {
            if (w != null) w.setRunning(true);
        };
        return c;
    }

    /**
     * Our nights: the month as a calendar, each day lighting up by how much we watched, the busiest in gold, beside
     * how many nights, the average and what the busiest night was.
     */
    private Card nights(MonthStats m) {
        String busyTitle = m.nightTitle.get(m.busiestNight);
        FrameLayout f = frame(pick(busyTitle), .82f);
        java.util.Calendar cal = java.util.Calendar.getInstance(tz, Locale.US);
        Map<Integer, Long> byDay = new HashMap<>();
        for (Map.Entry<Long, Long> n : m.nightMs.entrySet()) {
            cal.setTimeInMillis(n.getKey());
            if (cal.get(java.util.Calendar.MONTH) == m.month) byDay.merge(cal.get(java.util.Calendar.DAY_OF_MONTH), n.getValue(), Long::sum);
        }
        cal.setTimeInMillis(m.busiestNight);
        int busiestDay = cal.get(java.util.Calendar.DAY_OF_MONTH);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                (int) (getResources().getDisplayMetrics().widthPixels * .4f), -2, Gravity.CENTER_VERTICAL);
        cp.leftMargin = dp(Tv.INSET);
        f.addView(col, cp);
        say(col, "*" + capital(said(m.nights)) + (m.nights == 1 ? " night" : " nights") + "* in front of the TV.");
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("EEEE", Locale.US);
        day.setTimeZone(tz);
        cal.setTimeInMillis(m.busiestNight);
        String big = day.format(new java.util.Date(m.busiestNight)) + " the " + ordinal(cal.get(java.util.Calendar.DAY_OF_MONTH));
        aside(col, big + " was the big one: " + WatchShelf.duration(m.busiestNightMs)
                + (busyTitle == null ? "." : ", mostly " + busyTitle + "."), 14);
        aside(col, "On an average night, " + WatchShelf.duration(m.playedMs / Math.max(1, m.nights)) + ".", 8);

        // The calendar.
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int cell = dp(46), gap = dp(8);
        LinearLayout head = new LinearLayout(this);
        for (String d : new String[] {"S", "M", "T", "W", "T", "F", "S"}) {
            TextView t = Tv.text(this, Tv.Type.LABEL);
            t.setText(d);
            t.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, -2);
            lp.rightMargin = head.getChildCount() == 6 ? 0 : gap;
            head.addView(t, lp);
        }
        grid.addView(head);
        cal.set(m.year, m.month, 1, 12, 0, 0);
        int offset = cal.get(java.util.Calendar.DAY_OF_WEEK) - 1;
        int days = cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH);
        java.util.Calendar today = java.util.Calendar.getInstance(tz, Locale.US);
        boolean current = today.get(java.util.Calendar.YEAR) == m.year && today.get(java.util.Calendar.MONTH) == m.month;
        long most = 1;
        for (long v : byDay.values()) most = Math.max(most, v);
        List<View> cells = new ArrayList<>();
        LinearLayout week = null;
        for (int i = 0; i < offset + days; i++) {
            if (i % 7 == 0) {
                week = new LinearLayout(this);
                LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
                wp.topMargin = gap;
                grid.addView(week, wp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, cell);
            lp.rightMargin = i % 7 == 6 ? 0 : gap;
            if (i < offset) {
                week.addView(new View(this), lp);
                continue;
            }
            int d = i - offset + 1;
            Long ms = byDay.get(d);
            TextView c = Tv.text(this, Tv.Type.DETAIL);
            c.setText(String.valueOf(d));
            c.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            if (ms != null) {
                // One accent: a night we watched is ringed in gold; the busiest is solid gold. (Gold dimmed over
                // the dark goes muddy, so it's never used faint.)
                if (d == busiestDay) {
                    bg.setColor(Curtain.GOLD);
                    c.setTextColor(Tv.FOCUS_INK);
                } else {
                    bg.setColor(0x14E3C26A);
                    bg.setStroke(Math.max(2, dp(1.5f)), Curtain.GOLD);
                    c.setTextColor(Curtain.GOLD);
                }
            } else if (current && d > today.get(java.util.Calendar.DAY_OF_MONTH)) {
                bg.setStroke(Math.max(1, dp(1)), 0x1AFFFFFF);
                c.setTextColor(0x40FFFFFF);
            } else {
                bg.setColor(0x14FFFFFF);
                c.setTextColor(0x80FFFFFF);
            }
            c.setBackground(bg);
            week.addView(c, lp);
            cells.add(c);
        }
        FrameLayout.LayoutParams gp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.END);
        gp.rightMargin = dp(Tv.INSET);
        f.addView(grid, gp);

        Card c = new Card(f);
        c.onShow = () -> {
            for (int i = 0; i < cells.size(); i++) {
                View v = cells.get(i);
                if (!Tv.motion()) continue;
                v.setAlpha(0f);
                v.setScaleX(.6f);
                v.setScaleY(.6f);
                v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(200 + 28L * i).setDuration(Tv.STANDARD)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
            }
        };
        return c;
    }

    /** "4th", "21st". */
    private static String ordinal(int d) {
        String suffix = d % 100 >= 11 && d % 100 <= 13 ? "th" : d % 10 == 1 ? "st" : d % 10 == 2 ? "nd" : d % 10 == 3 ? "rd" : "th";
        return d + suffix;
    }

    // ---------------------------------------------------------------- the top five

    /** Our top five, chart-show style: tall outlined numbers beside the posters, revealed from fifth up to first. */
    private Card top(MonthStats m) {
        FrameLayout f = frame(pick(m.titles.get(0).title), .78f);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        int n = Math.min(5, m.titles.size());
        say(head, n == 1 ? "The one we *couldn't stop* watching." : "The ones we *couldn't stop* watching.");
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        hp.leftMargin = dp(Tv.INSET);
        hp.topMargin = dp(Tv.PAGE_TOP + 16);
        f.addView(head, hp);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.BOTTOM);
        int pw = dp(Tv.POSTER * .95f);
        List<View> items = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            MonthStats.Title t = m.titles.get(i);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            FrameLayout art = new FrameLayout(this);
            art.setClipChildren(false);
            TextView rank = new TextView(this);
            rank.setText(String.valueOf(i + 1));
            rank.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 150);
            rank.setTypeface(getResources().getFont(R.font.inter_display_bold));
            rank.setIncludeFontPadding(false);
            rank.getPaint().setStyle(android.graphics.Paint.Style.STROKE);
            rank.getPaint().setStrokeWidth(dp(3));
            rank.setTextColor(i == 0 ? Curtain.GOLD : 0xB3FFFFFF);
            rank.setLetterSpacing(-.05f);
            art.addView(rank, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START));
            FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(pw, pw * 3 / 2, Gravity.BOTTOM | Gravity.END);
            art.addView(poster(t.title, pw), pp);
            item.addView(art, new LinearLayout.LayoutParams(pw + dp(i == 0 ? 50 : 62), pw * 3 / 2 + dp(10)));
            TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
            name.setText(t.title);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(dp(i == 0 ? 50 : 62), dp(Tv.CAPTION_GAP + 2), 0, 0);
            item.addView(name, new LinearLayout.LayoutParams(pw + dp(62), -2));
            TextView detail = Tv.text(this, Tv.Type.DETAIL);
            detail.setText(WatchShelf.duration(t.playedMs) + (t.episodes.size() > 1 ? " · " + t.episodes.size() + " eps" : ""));
            detail.setPadding(dp(i == 0 ? 50 : 62), dp(4), 0, 0);
            item.addView(detail);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(Tv.GAP);
            row.addView(item, lp);
            items.add(item);
        }
        // Five fill the width from the inset; fewer sit centred rather than leaving the right side empty.
        boolean full = n >= 5;
        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.CENTER_VERTICAL | (full ? Gravity.START : Gravity.CENTER_HORIZONTAL));
        if (full) rp.leftMargin = dp(Tv.INSET - 8);
        rp.topMargin = dp(30);
        f.addView(row, rp);

        Card c = new Card(f);
        c.onShow = () -> {
            for (int i = 0; i < items.size(); i++) {
                View v = items.get(i);
                if (!Tv.motion()) continue;
                v.setAlpha(0f);
                v.setTranslationY(dp(36));
                // Fifth first, first last: the countdown.
                v.animate().alpha(1f).translationY(0).setStartDelay(250 + 380L * (items.size() - 1 - i))
                        .setDuration(Tv.SLOW).setInterpolator(Tv.ENTER).start();
            }
        };
        return c;
    }

    // ---------------------------------------------------------------- the binge

    /** One more episode: the biggest binge laid out in time, each episode sliding into its real slot. */
    private Card binge(MonthStats m) {
        MonthStats.Binge top = m.binges.get(0);
        FrameLayout f = frame(pick(top.title), .35f);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        cp.leftMargin = dp(Tv.INSET);
        cp.rightMargin = dp(Tv.INSET);
        cp.bottomMargin = dp(Tv.SAFE_BOTTOM + 34);
        f.addView(col, cp);
        String span = MonthStats.span(top);
        String spoken = span.startsWith("in ") && span.endsWith(" hours")
                ? "in " + said(Long.parseLong(span.substring(3, span.length() - 6))) + " hours" : span;
        say(col, "*" + capital(said(top.episodes)) + " episodes* " + spoken + ".");
        aside(col, top.title + ", " + when(top.start, top.end) + "."
                + (span.equals("in one night") ? "" : " Sleep happened somewhere in there."), 10);
        AwardsArt.BingeLine timeline = new AwardsArt.BingeLine(this, top, tz);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, dp(66));
        tl.topMargin = dp(22);
        col.addView(timeline, tl);
        if (m.binges.size() > 1) {
            List<String> more = new ArrayList<>();
            for (MonthStats.Binge b : m.binges.subList(1, Math.min(3, m.binges.size())))
                more.add(b.title + ", " + said(b.episodes) + " episodes " + MonthStats.span(b));
            aside(col, "And " + TextUtils.join("; ", more) + ".", 6).setAlpha(.8f);
        }
        Card c = new Card(f);
        c.onShow = timeline::play;
        return c;
    }

    // ---------------------------------------------------------------- the cast

    /** The faces of the month: Polaroids dropping onto the table, the lead's the largest. */
    private Card cast(List<Person> people) {
        Person lead = people.get(0);
        FrameLayout f = frame(pick(lead.title), .72f);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        say(head, stats.monthName() + ", starring *" + lead.name + "*.");
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        hp.leftMargin = dp(Tv.INSET);
        hp.topMargin = dp(Tv.PAGE_TOP + 16);
        f.addView(head, hp);

        List<View> photos = new ArrayList<>();
        View big = polaroid(lead, 196, "Leading role");
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        bp.leftMargin = dp(Tv.INSET + 10);
        bp.topMargin = dp(122);
        big.setRotation(-3f);
        f.addView(big, bp);
        photos.add(big);
        int[][] spots = {{340, 112}, {500, 138}, {660, 110}, {420, 316}, {590, 316}};
        float[] tilt = {4f, -2.5f, 3f, -4f, 2f};
        for (int i = 1; i < Math.min(6, people.size()); i++) {
            View p = polaroid(people.get(i), 112, null);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
            lp.leftMargin = dp(spots[i - 1][0]);
            lp.topMargin = dp(spots[i - 1][1]);
            p.setRotation(tilt[i - 1]);
            f.addView(p, lp);
            photos.add(p);
        }
        Card c = new Card(f);
        c.onShow = () -> {
            for (int i = 0; i < photos.size(); i++) {
                View v = photos.get(i);
                if (!Tv.motion()) continue;
                float settle = v.getRotation();
                v.setAlpha(0f);
                v.setTranslationY(-dp(70));
                v.setRotation(settle + (i % 2 == 0 ? 9 : -9));
                v.animate().alpha(1f).translationY(0).rotation(settle).setStartDelay(200 + 170L * i)
                        .setDuration(520).setInterpolator(new android.view.animation.OvershootInterpolator(1.1f)).start();
            }
        };
        return c;
    }

    /** A Polaroid: the photo in a white frame, the name and part written beneath. */
    private View polaroid(Person p, int photoDp, String badge) {
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable paper = new GradientDrawable();
        paper.setColor(0xFFF7F4EC);
        paper.setCornerRadius(dp(4));
        frame.setBackground(paper);
        int pad = dp(photoDp > 150 ? 12 : 8);
        frame.setPadding(pad, pad, pad, pad);
        frame.setElevation(dp(18));
        ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setBackgroundColor(0xFF273443);
        ImageLoader.shared(this).into(photo, p.photo, dp(photoDp), null);
        frame.addView(photo, new LinearLayout.LayoutParams(dp(photoDp), dp(photoDp)));
        TextView name = Tv.text(this, photoDp > 150 ? Tv.Type.HEADER : Tv.Type.ROW);
        name.setText(p.name);
        name.setTextColor(Tv.FOCUS_INK);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(0, dp(photoDp > 150 ? 12 : 8), 0, 0);
        frame.addView(name, new LinearLayout.LayoutParams(dp(photoDp), -2));
        TextView part = Tv.text(this, Tv.Type.DETAIL);
        String role = p.shows > 1 ? "in " + p.shows + " of our shows"
                : p.character == null || p.character.isEmpty() ? p.title : "as " + p.character.split(" ")[0] + " · " + p.title;
        part.setText(badge != null ? badge + " · " + role : role);
        part.setTextColor(0xB315181D);
        part.setSingleLine(true);
        part.setEllipsize(TextUtils.TruncateAt.END);
        part.setPadding(0, dp(3), 0, 0);
        frame.addView(part, new LinearLayout.LayoutParams(dp(photoDp), -2));
        return frame;
    }

    // ---------------------------------------------------------------- the mood

    /** "December felt like… A Month in Love", the genres as a mix growing into place. */
    private Card mood(MonthStats m) {
        Map<String, Long> genres = new HashMap<>();
        long named = 0;
        for (MonthStats.Title t : m.titles) {
            named += t.playedMs;
            for (String g : genresOf(t.title)) genres.merge(g, t.playedMs, Long::sum);
        }
        String[] mood = MonthStats.mood(genres, named);
        if (mood == null) return null;
        String artTitle = null;
        for (MonthStats.Title t : m.titles) {
            if (genresOf(t.title).contains(mood[2])) {
                artTitle = t.title;
                break;
            }
        }
        FrameLayout f = frame(pick(artTitle), .45f);
        LinearLayout col = column(f, .92f);
        String moodWords = mood[0].substring(0, 1).toLowerCase(Locale.ROOT) + mood[0].substring(1);
        say(col, m.monthName() + " felt like *" + moodWords + "*.");
        aside(col, mood[3], 10);
        // The genres as words, leading one first in gold, the rest after it quieter. No chart.
        List<Map.Entry<String, Long>> top = new ArrayList<>(genres.entrySet());
        top.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        // The mood's own genre leads, even where drama has more minutes.
        top.sort((a, b) -> a.getKey().equals(mood[2]) ? -1 : b.getKey().equals(mood[2]) ? 1 : 0);
        LinearLayout words = new LinearLayout(this);
        words.setBaselineAligned(true);
        for (int k = 0; k < Math.min(4, top.size()); k++) {
            TextView g = Tv.text(this, k == 0 ? Tv.Type.TITLE : Tv.Type.ASIDE);
            g.setText(genreName(top.get(k).getKey()) + (k < Math.min(4, top.size()) - 1 ? "   ·   " : ""));
            if (k == 0) g.setTextColor(Curtain.GOLD);
            g.setShadowLayer(dp(8), 0, dp(1), 0x99000000);
            words.addView(g);
        }
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-2, -2);
        wp.topMargin = dp(22);
        col.addView(words, wp);
        return new Card(f);
    }


    /** "Sci-Fi & Fantasy" reads "Sci-fi and fantasy" in a sentence-like row. */
    private static String genreName(String g) {
        return g.replace(" & ", " and ").replace("Sci-Fi", "Sci-fi");
    }

    // ---------------------------------------------------------------- late night

    /**
     * Late Night Favorites under a starry sky: what we watched after 11 pm, and a clock whose hands sweep round to
     * the latest we finished.
     */
    private Card latest(MonthStats m) {
        if (m.late.isEmpty()) return null;
        FrameLayout f = new FrameLayout(this);
        AwardsArt.NightSky sky = new AwardsArt.NightSky(this);
        f.addView(sky, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.START);
        cp.leftMargin = dp(Tv.INSET);
        f.addView(col, cp);
        say(col, "Our *late night* favorites.");
        aside(col, "What we put on after 11, when we should have been asleep.", 8);
        View spacer = new View(this);
        col.addView(spacer, new LinearLayout.LayoutParams(1, dp(20)));
        LinearLayout row = new LinearLayout(this);
        // One or two late favourites get bigger posters, so the sky isn't empty around them.
        int w = dp(m.late.size() == 1 ? Tv.POSTER * 1.6f : m.late.size() == 2 ? Tv.POSTER * 1.3f : Tv.POSTER);
        List<View> posters = new ArrayList<>();
        for (MonthStats.Late l : m.late.subList(0, Math.min(3, m.late.size()))) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.addView(poster(l.title.title, w), new LinearLayout.LayoutParams(w, w * 3 / 2));
            TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
            name.setText(l.title.title);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(0, dp(Tv.CAPTION_GAP), 0, 0);
            cell.addView(name, new LinearLayout.LayoutParams(w + dp(24), -2));
            TextView time = Tv.text(this, Tv.Type.DETAIL);
            time.setText(WatchShelf.duration(l.lateMs) + " after 11 pm");
            time.setPadding(0, dp(4), 0, 0);
            cell.addView(time);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(Tv.GAP);
            row.addView(cell, lp);
            posters.add(cell);
        }
        col.addView(row);

        AwardsArt.NightClock clock = null;
        if (m.latest != null) {
            java.util.Calendar cal = java.util.Calendar.getInstance(tz, Locale.US);
            cal.setTimeInMillis(m.latest.end);
            int hour = cal.get(java.util.Calendar.HOUR_OF_DAY);
            if (hour >= MonthStats.LATE_FROM_HOUR || hour < 4) {
                LinearLayout right = new LinearLayout(this);
                right.setOrientation(LinearLayout.VERTICAL);
                right.setGravity(Gravity.CENTER_HORIZONTAL);
                clock = new AwardsArt.NightClock(this, m.latest.end, tz);
                right.addView(clock, new LinearLayout.LayoutParams(dp(190), dp(190)));
                TextView latest = Tv.text(this, Tv.Type.TITLE);
                latest.setText(MonthStats.clock(m.latest.end, tz));
                latest.setPadding(0, dp(16), 0, 0);
                right.addView(latest);
                TextView when = Tv.text(this, Tv.Type.DETAIL);
                // The title is already on the poster; say only whose night it was.
                when.setText("our latest, on " + MonthStats.weekday(m.latest.end - 4 * 3_600_000L, tz) + " night");
                when.setGravity(Gravity.CENTER_HORIZONTAL);
                when.setPadding(0, dp(6), 0, 0);
                right.addView(when);
                FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL | Gravity.END);
                rp.rightMargin = dp(Tv.INSET + 40);
                rp.topMargin = dp(60);
                f.addView(right, rp);
            }
        }
        Card c = new Card(f);
        AwardsArt.NightClock hands = clock;
        c.onShow = () -> {
            sky.setRunning(true);
            if (hands != null) hands.play();
            for (int i = 0; i < posters.size(); i++) {
                View v = posters.get(i);
                if (!Tv.motion()) continue;
                v.setAlpha(0f);
                v.setTranslationY(dp(20));
                v.animate().alpha(1f).translationY(0).setStartDelay(300 + 200L * i).setDuration(Tv.SLOW)
                        .setInterpolator(Tv.ENTER).start();
            }
        };
        c.onHide = () -> sky.setRunning(false);
        c.onResume = () -> sky.setRunning(true);
        return c;
    }

    /**
     * Where we watched: the month's favourite app centre stage with a gold crown set on it, its time beneath, and the
     * runners-up smaller in a row below. Apps with a few minutes (a test, a peek) aren't counted.
     */
    private Card apps(MonthStats m) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Tv.pageBackground());
        List<Map.Entry<String, Long>> apps = new ArrayList<>();
        for (Map.Entry<String, Long> e : m.apps.entrySet())
            if (e.getValue() >= 10 * 60_000L && e.getValue() * 50 >= m.playedMs) apps.add(e);
        if (apps.isEmpty()) apps.add(m.apps.entrySet().iterator().next());
        Map.Entry<String, Long> first = apps.get(0);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams colp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        colp.topMargin = dp(Tv.PAGE_TOP + 10);
        f.addView(col, colp);
        TextView line = say(col, "*" + first.getKey() + "* had us most of the month.");
        line.setGravity(Gravity.CENTER_HORIZONTAL);

        // The favourite, crowned.
        FrameLayout stage = new FrameLayout(this);
        stage.setClipChildren(false);
        int w = dp(250), h = w * 9 / 16, crown = dp(56);
        RoundFrame tile = appTile(m.appPackages.get(first.getKey()), first.getKey());
        tile.setElevation(dp(18));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(w, h, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        stage.addView(tile, tp);
        ImageView crownView = new ImageView(this);
        crownView.setImageResource(R.drawable.ic_crown);
        crownView.setImageTintList(android.content.res.ColorStateList.valueOf(Curtain.GOLD));
        crownView.setElevation(dp(20));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(crown, crown, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        stage.addView(crownView, cp);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(w, h + crown - dp(12));
        sp.topMargin = dp(18);
        col.addView(stage, sp);
        TextView time = Tv.text(this, Tv.Type.TITLE);
        time.setText(WatchShelf.duration(first.getValue()));
        time.setGravity(Gravity.CENTER_HORIZONTAL);
        time.setPadding(0, dp(14), 0, 0);
        col.addView(time);
        TextView share = Tv.text(this, Tv.Type.ASIDE);
        share.setText(capital(MonthStats.share((double) first.getValue() / m.playedMs)) + " of our watching");
        share.setGravity(Gravity.CENTER_HORIZONTAL);
        share.setPadding(0, dp(4), 0, 0);
        col.addView(share);

        // The runners-up.
        LinearLayout rest = new LinearLayout(this);
        rest.setGravity(Gravity.CENTER_HORIZONTAL);
        int rw = dp(118), rh = rw * 9 / 16;
        for (Map.Entry<String, Long> e : apps.subList(1, Math.min(5, apps.size()))) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            RoundFrame small = appTile(m.appPackages.get(e.getKey()), e.getKey());
            small.setAlpha(.9f);
            cell.addView(small, new LinearLayout.LayoutParams(rw, rh));
            TextView t = Tv.text(this, Tv.Type.DETAIL);
            t.setText(WatchShelf.duration(e.getValue()));
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, dp(8), 0, 0);
            cell.addView(t, new LinearLayout.LayoutParams(rw, -2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(dp(Tv.GAP / 2f), 0, dp(Tv.GAP / 2f), 0);
            rest.addView(cell, lp);
        }
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.topMargin = dp(22);
        if (rest.getChildCount() > 0) col.addView(rest, rp);

        Card c = new Card(f);
        c.onShow = () -> {
            if (!Tv.motion()) return;
            tile.setAlpha(0f);
            tile.setScaleX(.92f);
            tile.setScaleY(.92f);
            tile.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(200).setDuration(Tv.SLOW)
                    .setInterpolator(Tv.ENTER).start();
            // The crown is set on it: dropping in and settling with a little bounce.
            crownView.setAlpha(0f);
            crownView.setTranslationY(-dp(60));
            crownView.setRotation(-12f);
            crownView.animate().alpha(1f).translationY(0).rotation(0).setStartDelay(750).setDuration(650)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
            rest.setAlpha(0f);
            rest.animate().alpha(1f).setStartDelay(1200).setDuration(Tv.SLOW).start();
        };
        return c;
    }

    /** An app's Home tile art: its TV banner, or its name typeset. */
    private RoundFrame appTile(String pkg, String label) {
        RoundFrame tile = new RoundFrame(this, dp(Tv.CORNER), 0xFF273443, 0, 0);
        Drawable banner = bannerOf(pkg);
        if (banner != null) {
            ImageView b = new ImageView(this);
            b.setScaleType(ImageView.ScaleType.CENTER_CROP);
            b.setImageDrawable(banner);
            tile.addView(b, new FrameLayout.LayoutParams(-1, -1));
        } else {
            TextView t = Tv.text(this, Tv.Type.CARD_TITLE);
            t.setText(label);
            t.setGravity(Gravity.CENTER);
            tile.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
        return tile;
    }

    private Drawable bannerOf(String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            Drawable d = ai.loadBanner(getPackageManager());
            if (d == null) d = getPackageManager().getApplicationBanner(pkg);
            return d == null ? null : Tiles.copyOf(this, d);
        } catch (Exception e) {
            return null;
        }
    }

    /** The credits roll, slowly, like a film's; then the curtain falls. Right skips to the end. */
    private Card credits(MonthStats m, List<Person> cast) {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(0xFF050608);
        LinearLayout roll = new LinearLayout(this);
        roll.setOrientation(LinearLayout.VERTICAL);
        roll.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView head = Curtain.gold(this, "THE TELLY AWARDS", 28, .08f);
        roll.addView(head);
        TextView sub = Tv.text(this, Tv.Type.LABEL);
        sub.setText(monthLine().toUpperCase(Locale.US));
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        sub.setLetterSpacing(.3f);
        sub.setPadding(0, dp(10), 0, dp(30));
        roll.addView(sub);
        if (!m.series.isEmpty()) {
            List<String> rows = new ArrayList<>();
            for (MonthStats.Title t : m.series)
                rows.add(t.title + (t.episodes.size() > 0 ? "  ·  " + plural(t.episodes.size(), "episode", "episodes") : ""));
            section(roll, "Series", rows);
        }
        if (!m.films.isEmpty()) {
            List<String> rows = new ArrayList<>();
            for (MonthStats.Title t : m.films) rows.add(t.title);
            section(roll, "Films", rows);
        }
        if (!cast.isEmpty()) {
            List<String> rows = new ArrayList<>();
            for (Person p : cast)
                rows.add(p.name + (p.character == null || p.character.isEmpty() ? "" : "  ·  " + p.character));
            section(roll, "Starring", rows);
        }
        if (!m.binges.isEmpty()) {
            List<String> rows = new ArrayList<>();
            for (MonthStats.Binge b : m.binges) rows.add(b.title + "  ·  " + b.episodes + " episodes " + MonthStats.span(b));
            section(roll, "Binges", rows);
        }
        List<String> where = new ArrayList<>();
        for (Map.Entry<String, Long> e : m.apps.entrySet()) where.add(e.getKey() + "  ·  " + WatchShelf.duration(e.getValue()));
        section(roll, "Watched on", where);
        if (m.videos + m.shorts > 0) section(roll, "Also on YouTube", Collections.singletonList(youtube(m)));
        section(roll, "Filmed on location", Collections.singletonList("Our sofa"));
        section(roll, "Running time", Collections.singletonList(hours(m.playedMs)));
        f.addView(roll, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        Card c = new Card(f);
        android.animation.ValueAnimator[] rolling = new android.animation.ValueAnimator[1];
        c.onShow = () -> f.post(() -> {
            float from = f.getHeight(), to = -roll.getHeight();
            roll.setTranslationY(from);
            if (!Tv.motion()) {
                roll.setTranslationY(dp(Tv.PAGE_TOP));
                return;
            }
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(from, to);
            a.setDuration((long) ((from - to) / dp(42) * 1000));
            a.setInterpolator(new android.view.animation.LinearInterpolator());
            a.addUpdateListener(v -> roll.setTranslationY((float) v.getAnimatedValue()));
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                private boolean cancelled;

                @Override public void onAnimationCancel(android.animation.Animator animation) {
                    cancelled = true;
                }

                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (!cancelled && at == cards.size() - 1) endShow();
                }
            });
            rolling[0] = a;
            a.start();
        });
        c.onHide = () -> {
            if (rolling[0] != null) rolling[0].cancel();
        };
        return c;
    }

    private void section(LinearLayout roll, String title, List<String> rows) {
        TextView h = Tv.text(this, Tv.Type.LABEL);
        h.setText(title.toUpperCase(Locale.US));
        h.setGravity(Gravity.CENTER_HORIZONTAL);
        h.setLetterSpacing(.2f);
        h.setTextColor(Curtain.GOLD);
        h.setPadding(0, dp(26), 0, dp(10));
        roll.addView(h);
        for (String r : rows) {
            TextView t = Tv.text(this, Tv.Type.ROW);
            t.setText(r);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, dp(4), 0, dp(4));
            roll.addView(t);
        }
    }
}
