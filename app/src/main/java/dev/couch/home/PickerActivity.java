package dev.couch.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pick Tonight: trailers play one after another, with the title beside them and what's next below, so two people
 * can find something to watch and save the rest for later (DESIGN.md → Pick Tonight). Trailers play in YouTube's
 * embedded player; nothing is ever drawn over it.
 */
public final class PickerActivity extends Activity {
    private static final String TAG = "CouchPicker";
    private static final int WRAP = -2;
    /** Where the trailer sits on the 960 × 540 dp screen: right of the text column, Up Next below. */
    private static final int BOX_W = Tv.PREVIEW, BOX_TOP = 76;
    private static final int COPY_W = Tv.PREVIEW_COPY;
    private static final int UP_NEXT = 12, EARLIER = 8;
    /** How long YouTube's opening overlay lasts; a trailer stays hidden that long before it's shown. */
    private static final int WARM_MS = 3500;
    /** Trailers end on credits, a date or YouTube's suggestions; move on this many seconds early. */
    private static final int TRIM_END_S = 6;
    /** How strongly the title's artwork shows behind the page. */
    private static final float BACKDROP = .5f;
    /** Trailers keep the screen awake, but stop after this long without a key press, so the TV can still sleep. */
    private static final long IDLE_MS = 20L * 60 * 1000;
    /** After this long with no key press while a trailer plays (when enabled in Settings), it fills the screen. */
    private static final long FULLSCREEN_MS = 12_000;

    /** Where titles come from, inside the Filter menu. */
    private enum Source {
        EVERYTHING("Everything"), LATER("Watch Later"), POPULAR("New & Popular"),
        THEATRES("In Theatres"), COMING("Coming Soon");
        final String label;
        Source(String label) { this.label = label; }
    }

    /** What kind of title, the second menu. */
    private enum Kind {
        BOTH("Movies & Shows"), MOVIES("Movies"), SHOWS("Shows");
        final String label;
        Kind(String label) { this.label = label; }
    }

    /**
     * The genre menu, several at once. Each groups TMDB's movie and TV genre names, which differ ("Science Fiction"
     * for movies, "Sci-Fi & Fantasy" for shows).
     */
    private static final Map<String, List<String>> GENRES = new LinkedHashMap<>();
    static {
        GENRES.put("Action & Adventure", java.util.Arrays.asList("Action", "Adventure", "Action & Adventure"));
        GENRES.put("Comedy", java.util.Arrays.asList("Comedy"));
        GENRES.put("Drama", java.util.Arrays.asList("Drama"));
        GENRES.put("Crime & Thriller", java.util.Arrays.asList("Crime", "Thriller", "Mystery"));
        GENRES.put("Horror", java.util.Arrays.asList("Horror"));
        GENRES.put("Sci-Fi & Fantasy", java.util.Arrays.asList("Science Fiction", "Fantasy", "Sci-Fi & Fantasy"));
        GENRES.put("Romance", java.util.Arrays.asList("Romance"));
        GENRES.put("Animation & Family", java.util.Arrays.asList("Animation", "Family", "Kids"));
        GENRES.put("Documentary", java.util.Arrays.asList("Documentary"));
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Discovery.Pick> queue = new ArrayList<>();
    /** Titles already played, oldest first, so Up Next can scroll back to them. */
    private final List<Discovery.Pick> played = new ArrayList<>();
    private final java.util.Set<String> picked = new java.util.LinkedHashSet<>();
    private TextView filterSummary;
    private View shuffleButton, filterButton, heading, upNextRow;
    private int boxX, boxH;
    private boolean fullScreen, consumeUp;
    private List<Discovery.Pick> saved;
    /** Titles from saved YouTube clips and Instagram Reels (tools/clips), by key. */
    private final Map<String, Discovery.Pick> clips = new LinkedHashMap<>();
    private final java.util.Random random = new java.util.Random();
    /** Runtime or seasons per title, fetched from TMDB as titles come up. */
    private final Map<String, String> lengths = new java.util.HashMap<>();
    private TextView sourceText;
    private FrameLayout more;
    private TvMenu menu;
    private TvMenu.Toast toast;
    /** Titles we said we're not interested in; Pick Tonight never shows them again. */
    private java.util.Set<String> unwanted;
    /** Titles we've marked as already watched; left out like unwanted ones, but kept apart for a rewatch list. */
    private java.util.Set<String> seen;
    /** Titles already started (in Continue Watching), by normalised name; Pick Tonight leaves them out. */
    private final java.util.Set<String> started = new java.util.HashSet<>();
    /** Titles brought in by More Like This, and the title each came from. */
    private final Map<String, String> likeOf = new java.util.HashMap<>();
    private ImageView sourceIcon, kindIcon;
    private Source source = Source.EVERYTHING;
    /** A Watch Later title to play first (opened from its card on Home), until the first fill places it. */
    private String startKey;
    /** The title opened from the hero leads New & Popular until the filters change or the title is dropped. */
    private Discovery.Pick featured;
    /** A title (from Watch History) whose look-alikes to play, once, after the first fill. */
    private String likeKey;
    private Kind kind = Kind.BOTH;
    /** Popular titles on our services (Discovery.pool), behind New & Popular and Everything. */
    private List<Discovery.Pick> pool = new ArrayList<>();
    private List<Discovery.Pick> theatres = java.util.Collections.emptyList(), coming = java.util.Collections.emptyList();
    private final ExecutorService poolIO = Executors.newSingleThreadExecutor();
    private int at;
    private int failures;
    private boolean resumed;

    /** {@code root} holds the page; {@code stage} holds the page with the menu and toasts above it. */
    private FrameLayout root, stage;
    private RoundFrame box;
    private ImageView backdrop, backdropBelow, still, titleLogo, serviceMark, saveIcon;
    private TextView title, genres, overview, empty;
    private ReviewScoreLine scores;
    private LinearLayout copy, cards;
    private HorizontalScrollView cardScroll;
    private FrameLayout watch, save, next;
    private TextView watchLabel;
    private BarProgressView progress;
    private Slot playing, preload;
    private TextView noTrailer;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startKey = getIntent().getStringExtra(EXTRA_START);
        likeKey = getIntent().getStringExtra(EXTRA_LIKE);
        String srcExtra = getIntent().getStringExtra(EXTRA_SOURCE);
        String hero = getIntent().getStringExtra(EXTRA_HERO);
        if (hero != null) {
            try {
                featured = Discovery.Pick.parse(new org.json.JSONObject(hero));
            } catch (org.json.JSONException | IllegalArgumentException e) {
                Log.w(TAG, "Couldn't read the featured title", e);
            }
            source = Source.POPULAR;
        } else if ("theatres".equals(srcExtra) || "in_theatres".equals(srcExtra)) {
            source = Source.THEATRES;
        } else if ("coming".equals(srcExtra) || "coming_soon".equals(srcExtra)) {
            source = Source.COMING;
        } else if ("watch_later".equals(srcExtra)) {
            source = Source.LATER;
        } else if ("new_and_popular".equals(srcExtra)) {
            source = Source.POPULAR;
        } else if ("everything".equals(srcExtra)) {
            source = Source.EVERYTHING;
        } else if (startKey != null) {
            source = Source.LATER;
        }
        String kindExtra = getIntent().getStringExtra(EXTRA_KIND);
        if ("movies".equals(kindExtra)) kind = Kind.MOVIES;
        else if ("shows".equals(kindExtra)) kind = Kind.SHOWS;
        String genreExtra = getIntent().getStringExtra(EXTRA_GENRE);
        if (genreExtra != null && GENRES.containsKey(genreExtra)) picked.add(genreExtra);
        theatres = Discovery.inTheatres(this);
        coming = Discovery.comingSoon(this);
        saved = new ArrayList<>(Discovery.stored(this, "saved"));
        unwanted = new java.util.HashSet<>(prefs().getStringSet("not_interested", java.util.Collections.emptySet()));
        seen = new java.util.HashSet<>(prefs().getStringSet("watched", java.util.Collections.emptySet()));
        build();
        setContentView(stage);
        watch.requestFocus();
        // Leave out what we've already started; read Continue Watching first, then fill.
        io.execute(() -> {
            java.util.Set<String> names = new java.util.HashSet<>();
            if (WatchNextRepo.hasPermission(this))
                for (WatchItem w : WatchNextRepo.read(this)) if (w.title != null) names.add(norm(w.title));
            List<Discovery.Pick> stored = Discovery.pool(this);
            main.post(() -> {
                if (isDestroyed()) return;
                started.addAll(names);
                pool = stored;
                fill();
                if (likeKey != null) likeFromElsewhere(likeKey);
                likeKey = null;
                refreshPool();
            });
        });
    }

    /** Rebuilds the popular pool in the background when it's a day old, then adds it without interrupting. */
    private void refreshPool() {
        if (!Discovery.poolDue(this)) return;
        poolIO.execute(() -> {
            try {
                List<Discovery.Pick> fresh = Discovery.refreshPool(this);
                main.post(() -> {
                    if (isDestroyed()) return;
                    pool = fresh;
                    fill();
                });
            } catch (Exception e) {
                Log.i(TAG, "Keeping the previous pool: " + e.getClass().getSimpleName());
            }
        });
    }

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences("picker", MODE_PRIVATE);
    }

    private static final String EXTRA_START = "start", EXTRA_LIKE = "like", EXTRA_HERO = "hero",
            EXTRA_SOURCE = "source", EXTRA_KIND = "kind", EXTRA_GENRE = "genre";

    /** Pick Tonight playing trailers of titles like this one (More Like This in Watch History). */
    static Intent like(android.content.Context ctx, String key) {
        return new Intent(ctx, PickerActivity.class).putExtra(EXTRA_LIKE, key);
    }

    /** Looks the title up, then brings its look-alikes in and plays the first. */
    private void likeFromElsewhere(String key) {
        io.execute(() -> {
            Discovery.Pick p = null;
            try {
                java.util.Set<String> installed = new java.util.HashSet<>();
                for (AppsRepo.App a : AppsRepo.load(this)) installed.add(a.pkg);
                p = Discovery.details(key, installed);
            } catch (Exception e) {
                Log.i(TAG, "No details for " + key + ": " + e.getClass().getSimpleName());
            }
            Discovery.Pick found = p;
            main.post(() -> {
                if (isDestroyed()) return;
                if (found == null) toast.flash("Couldn't find titles like that");
                else moreLike(found, true);
            });
        });
    }

    /** Pick Tonight showing Watch Later, starting with this title's trailer. */
    static Intent startingWith(android.content.Context ctx, String key) {
        return new Intent(ctx, PickerActivity.class).putExtra(EXTRA_START, key);
    }

    /** Pick Tonight showing a specific source (such as "theatres" or "coming"), starting with {@code key}. */
    static Intent startingSource(android.content.Context ctx, String sourceName, String key) {
        return new Intent(ctx, PickerActivity.class)
                .putExtra(EXTRA_SOURCE, sourceName)
                .putExtra(EXTRA_START, key);
    }

    /** Pick Tonight opened by Telly Voice with optional source, kind and genre filters. */
    static Intent fromVoice(android.content.Context ctx, String sourceName, String kindName, String genreName) {
        Intent i = new Intent(ctx, PickerActivity.class);
        if (sourceName != null && !sourceName.isEmpty()) i.putExtra(EXTRA_SOURCE, sourceName);
        if (kindName != null && !kindName.isEmpty()) i.putExtra(EXTRA_KIND, kindName);
        if (genreName != null && !genreName.isEmpty()) i.putExtra(EXTRA_GENRE, genreName);
        return i;
    }

    /** Pick Tonight showing New & Popular, with the selected hero title even if the edition refreshes. */
    static Intent fromHero(android.content.Context ctx, Discovery.Pick pick) {
        Intent intent = new Intent(ctx, PickerActivity.class);
        try {
            intent.putExtra(EXTRA_HERO, pick.json().toString());
        } catch (org.json.JSONException e) {
            throw new IllegalStateException("Couldn't write the featured title", e);
        }
        return intent;
    }

    /** Whether Pick Tonight expands trailers to full screen when idle (off by default; toggled in Settings). */
    static boolean idleFullScreen(android.content.Context ctx) {
        return ctx.getSharedPreferences("picker", MODE_PRIVATE).getBoolean("idle_fullscreen", false);
    }

    static void setIdleFullScreen(android.content.Context ctx, boolean on) {
        ctx.getSharedPreferences("picker", MODE_PRIVATE).edit().putBoolean("idle_fullscreen", on).apply();
    }

    /** Titles marked Not Interested or Already Watched, for Settings. */
    static int hiddenCount(android.content.Context ctx) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("picker", MODE_PRIVATE);
        java.util.Set<String> all = new java.util.HashSet<>(p.getStringSet("not_interested", java.util.Collections.emptySet()));
        all.addAll(p.getStringSet("watched", java.util.Collections.emptySet()));
        return all.size();
    }

    /**
     * Settings → Hidden from Pick Tonight → Show again: lets every hidden title come back. Titles that also left
     * Watch Later stay off it; the activity log keeps what was marked, so the taste signal isn't lost.
     */
    static void showAgain(android.content.Context ctx) {
        ctx.getSharedPreferences("picker", MODE_PRIVATE).edit().remove("not_interested").remove("watched").apply();
        Signals.log(ctx, "show_again", null, "settings", null);
    }

    /** A title reduced to letters and digits, to match Continue Watching's names against ours. */
    static String norm(String title) {
        return title.toLowerCase(java.util.Locale.US).replaceAll("[^a-z0-9]", "");
    }

    // ---------------------------------------------------------------- layout

    private int dp(float v) {
        return Tv.dp(this, v);
    }

    private FrameLayout.LayoutParams at(int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
        lp.leftMargin = dp(x);
        lp.topMargin = dp(y);
        return lp;
    }

    private void build() {
        int screen = 960;
        boxH = BOX_W * 9 / 16;
        boxX = screen - Tv.INSET - BOX_W;
        root = new FrameLayout(this);
        root.setBackground(Tv.pageBackground());
        root.setClipChildren(false);

        // The title's own artwork, far back and dim, so each pick colours the page.
        backdropBelow = new ImageView(this);
        backdropBelow.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdropBelow.setAlpha(0f);
        root.addView(backdropBelow, new FrameLayout.LayoutParams(-1, -1));
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0f);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xB3090D14, 0x80090D14, 0xF2090D14}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout headingRow = new LinearLayout(this);
        headingRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView sparkle = new ImageView(this);
        sparkle.setImageResource(R.drawable.ic_pick);
        LinearLayout.LayoutParams sparkleAt = new LinearLayout.LayoutParams(dp(24), dp(24));
        sparkleAt.rightMargin = dp(10);
        headingRow.addView(sparkle, sparkleAt);
        TextView page = Tv.text(this, Tv.Type.PAGE);
        page.setText("Pick Tonight");
        headingRow.addView(page);
        heading = headingRow;
        root.addView(headingRow, at(Tv.INSET, Tv.PAGE_TOP, WRAP, WRAP));

        // The trailer. The still holds the place until the trailer is actually playing.
        box = new RoundFrame(this, dp(Tv.CORNER), 0xFF141B24, 0, 0);
        root.addView(box, at(boxX, BOX_TOP, BOX_W, boxH));
        still = new ImageView(this);
        still.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.addView(still, new FrameLayout.LayoutParams(-1, -1));
        // A title chosen on Home with neither trailer nor artwork: say so, so the empty box doesn't read as loading.
        noTrailer = Tv.text(this, Tv.Type.LABEL);
        noTrailer.setText("No trailer");
        noTrailer.setGravity(Gravity.CENTER);
        noTrailer.setVisibility(View.GONE);
        box.addView(noTrailer, new FrameLayout.LayoutParams(-1, -1));
        empty = Tv.text(this, Tv.Type.BODY);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        root.addView(empty, at(boxX, BOX_TOP, BOX_W, boxH));
        progress = new BarProgressView(this);
        progress.setAlpha(0f);
        root.addView(progress, at(boxX, BOX_TOP + boxH + 8, BOX_W, 3));

        // The title beside it, in the hero's order, resting on the trailer's bottom edge.
        copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.BOTTOM);
        copy.setClipChildren(false);
        copy.setClipToPadding(false);
        root.addView(copy, at(Tv.INSET, BOX_TOP, COPY_W + 40, boxH));
        // Where the title came from: a small mark and a word, quiet so it never competes with the title.
        LinearLayout sourceRow = new LinearLayout(this);
        sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        sourceIcon = new ImageView(this);
        sourceIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconAt = new LinearLayout.LayoutParams(dp(14), dp(14));
        iconAt.rightMargin = dp(6);
        sourceRow.addView(sourceIcon, iconAt);
        sourceText = Tv.text(this, Tv.Type.LABEL);
        sourceText.setSingleLine(true);
        sourceText.setEllipsize(TextUtils.TruncateAt.END);
        sourceText.setMaxWidth(dp(COPY_W - 20));
        sourceRow.addView(sourceText);
        LinearLayout.LayoutParams sourceAt = new LinearLayout.LayoutParams(WRAP, WRAP);
        sourceAt.bottomMargin = dp(12);
        copy.addView(sourceRow, sourceAt);
        titleLogo = new ImageView(this);
        titleLogo.setAdjustViewBounds(true);
        titleLogo.setMaxWidth(dp(240));
        titleLogo.setMaxHeight(dp(76));
        titleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        copy.addView(titleLogo, new LinearLayout.LayoutParams(WRAP, WRAP));
        title = Tv.text(this, Tv.Type.TITLE);
        title.setLetterSpacing(-.012f);
        title.setLineSpacing(0, .96f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        copy.addView(title, new LinearLayout.LayoutParams(dp(COPY_W), WRAP));

        LinearLayout meta = new LinearLayout(this);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaAt = new LinearLayout.LayoutParams(dp(COPY_W + 30), WRAP);
        metaAt.topMargin = dp(12);
        copy.addView(meta, metaAt);
        serviceMark = new ImageView(this);
        serviceMark.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable markBg = new GradientDrawable();
        markBg.setCornerRadius(dp(5));
        markBg.setColor(0xFF141A22);
        serviceMark.setBackground(markBg);
        serviceMark.setClipToOutline(true);
        LinearLayout.LayoutParams markAt = new LinearLayout.LayoutParams(dp(18), dp(18));
        markAt.rightMargin = dp(7);
        meta.addView(serviceMark, markAt);
        kindIcon = new ImageView(this);
        kindIcon.setImageTintList(android.content.res.ColorStateList.valueOf(Tv.Type.META.color));
        LinearLayout.LayoutParams kindAt = new LinearLayout.LayoutParams(dp(15), dp(15));
        kindAt.rightMargin = dp(6);
        meta.addView(kindIcon, kindAt);
        genres = Tv.text(this, Tv.Type.META);
        genres.setSingleLine(true);
        genres.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(genres, new LinearLayout.LayoutParams(0, WRAP, 1f));

        scores = new ReviewScoreLine(this);
        LinearLayout.LayoutParams scoresAt = new LinearLayout.LayoutParams(WRAP, WRAP);
        scoresAt.topMargin = dp(Tv.CAPTION_GAP);
        copy.addView(scores, scoresAt);

        overview = Tv.text(this, Tv.Type.BODY);
        overview.setLineSpacing(dp(3.5f), 1f);
        overview.setMaxLines(3);
        overview.setEllipsize(TextUtils.TruncateAt.END);
        overview.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        LinearLayout.LayoutParams overviewAt = new LinearLayout.LayoutParams(dp(COPY_W), WRAP);
        overviewAt.topMargin = dp(11);
        copy.addView(overview, overviewAt);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setClipChildren(false);
        LinearLayout.LayoutParams actionsAt = new LinearLayout.LayoutParams(WRAP, WRAP);
        actionsAt.topMargin = dp(18);
        copy.addView(actions, actionsAt);
        watch = button(actions, R.drawable.ic_play, "Watch", () -> watch(current()));
        save = button(actions, R.drawable.ic_bookmark, null, this::toggleSave);
        saveIcon = (ImageView) save.getChildAt(0);
        next = button(actions, R.drawable.ic_next, null, () -> show(at + 1));
        next.setContentDescription("Next trailer");
        more = button(actions, R.drawable.ic_more, null, this::showMore);
        more.setContentDescription("More");

        // Up Next.
        int headerY = BOX_TOP + boxH + 26;
        LinearLayout upNextHeader = new LinearLayout(this);
        upNextHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView upNext = Tv.text(this, Tv.Type.HEADER);
        upNext.setText("Up Next");
        upNextHeader.addView(upNext);
        shuffleButton = upNextIcon(R.drawable.ic_shuffle, "Shuffle Up Next", 12, this::shuffleUpNext, true);
        shuffleButton.setVisibility(View.GONE);
        upNextHeader.addView(shuffleButton);
        filterButton = upNextIcon(R.drawable.ic_filter, "Filter Up Next", 8, this::openFilters, false);
        upNextHeader.addView(filterButton);
        filterSummary = Tv.text(this, Tv.Type.LABEL);
        filterSummary.setSingleLine(true);
        filterSummary.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams summaryAt = new LinearLayout.LayoutParams(WRAP, WRAP);
        summaryAt.leftMargin = dp(10);
        upNextHeader.addView(filterSummary, summaryAt);
        labelMenus();
        upNextRow = upNextHeader;
        root.addView(upNextHeader, at(Tv.INSET, headerY - 6, WRAP, WRAP));
        cardScroll = new HorizontalScrollView(this) {
            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                Rect padded = new Rect(rect);
                padded.left -= dp(Tv.INSET);
                padded.right += dp(Tv.INSET);
                return super.computeScrollDeltaToGetChildRectOnScreen(padded);
            }
        };
        cardScroll.setHorizontalScrollBarEnabled(false);
        cardScroll.setFocusable(false);
        cardScroll.setClipToPadding(false);
        cardScroll.setClipChildren(false);
        cards = new LinearLayout(this);
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        cards.setPadding(dp(Tv.INSET - Tv.RING), dp(Tv.LIFT), dp(Tv.INSET), dp(Tv.LIFT));
        cardScroll.addView(cards);
        root.addView(cardScroll, at(0, headerY + 16 + 12 - Tv.LIFT - Tv.RING, -1, WRAP));

        stage = new FrameLayout(this);
        stage.addView(root, new FrameLayout.LayoutParams(-1, -1));
        menu = new TvMenu(this);
        menu.setDims(false);
        stage.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        toast = new TvMenu.Toast(this);
        toast.atBottom(dp(Tv.SAFE_BOTTOM));
        stage.addView(toast, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Opens a menu with the page locked behind it, so the arrows stay in the menu (as on Home). */
    private void openMenu(View anchor, String title, List<TvMenu.Item> items, Runnable onClose, boolean below) {
        main.removeCallbacks(goFullScreen);
        root.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        menu.show(anchor, title, items, () -> {
            root.setDescendantFocusability(android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (onClose != null) onClose.run();
            scheduleFullScreen();
        }, below);
    }

    @Override public void onBackPressed() {
        if (menu.isShowing()) menu.dismiss();
        else super.onBackPressed();
    }

    /** More: what to do with this title beyond watching or saving it. */
    private void showMore() {
        Discovery.Pick p = current();
        if (p == null) return;
        List<TvMenu.Item> items = new ArrayList<>();
        // A rating is about the title, not its trailer: thumbs on their own only once we've watched it here;
        // otherwise they come with Already Watched ("we've seen it, and liked it").
        boolean watched = Taste.watched(this, p.title);
        if (watched) items.add(Taste.rate(this, p.title, -1, p.key, p, "pick_tonight", toast::flash));
        items.add(new TvMenu.Item("More Like This", () -> moreLike(p)));
        if (watched) items.add(new TvMenu.Item("Watched", () -> alreadyWatched(p, Taste.NONE)));
        else items.add(Taste.seen(this, p.title, p.key, p, "pick_tonight", mark -> alreadyWatched(p, mark)));
        items.add(new TvMenu.Item("Not Interested", () -> notInterested(p)));
        openMenu(more, p.title, items, null, false);
    }

    /**
     * Already watched: like Not Interested (the next trailer plays, the title leaves Pick Tonight and Watch Later), but
     * remembered as seen, which says something different about our taste and is the start of a rewatch list.
     */
    private void alreadyWatched(Discovery.Pick p, int mark) {
        signal("already_watched", p);
        History.mark(this, p, "pick_tonight");
        seen.add(p.key);
        prefs().edit().putStringSet("watched", new java.util.HashSet<>(seen)).apply();
        drop(p, Taste.seenSaid(p.title, mark));
    }

    /** Already Watched from elsewhere (Home): the title stays out of Pick Tonight, as if marked here. */
    static void markWatched(android.content.Context ctx, String key) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("picker", MODE_PRIVATE);
        java.util.Set<String> all = new java.util.HashSet<>(p.getStringSet("watched", java.util.Collections.emptySet()));
        all.add(key);
        p.edit().putStringSet("watched", all).apply();
    }

    /**
     * Not interested: the trailer stops and the next one plays, and the title never comes up in Pick Tonight again.
     * If it was on Watch Later it comes off there too.
     */
    private void notInterested(Discovery.Pick p) {
        signal("not_interested", p);
        unwanted.add(p.key);
        prefs().edit().putStringSet("not_interested", new java.util.HashSet<>(unwanted)).apply();
        drop(p, "Won't show " + p.title + " again");
    }

    /** Takes a title out of Pick Tonight for good (and off Watch Later), and plays the next one. */
    private void drop(Discovery.Pick p, String message) {
        if (featured != null && featured.key.equals(p.key)) featured = null;
        if (inWatchLater(p)) {
            int i = indexOf(saved, p.key);
            if (i >= 0) saved.remove(i);
            if (clips.remove(p.key) != null) Clips.hide(this, p.key);
            Discovery.saveList(this, saved);
        }
        int i = indexOf(played, p.key);
        if (i >= 0) played.remove(i);
        toast.flash(message);
        int where = indexOf(queue, p.key);
        if (where < 0) return;
        if (where != at) {
            // The trailer moved on while the menu was open: just take this title out of the list.
            queue.remove(where);
            if (where < at) at--;
            renderUpNext();
            return;
        }
        int at0 = at;
        queue.remove(at0);
        if (queue.isEmpty()) {
            fill();
            return;
        }
        if (preload != null && preload.pick != queue.get(at0 % queue.size())) {
            preload.destroy();
            preload = null;
        }
        show(at0 % queue.size());
    }

    /** More like this: up to five similar titles on our apps, with trailers, play next. */
    private void moreLike(Discovery.Pick p) {
        moreLike(p, false);
    }

    /** With {@code playNow}, the first look-alike starts playing (opened from Watch History for just this). */
    private void moreLike(Discovery.Pick p, boolean playNow) {
        signal("more_like_this", p);
        toast.flash("Finding titles like " + p.title + "…");
        io.execute(() -> {
            List<Discovery.Pick> found = new ArrayList<>();
            try {
                java.util.Set<String> installed = new java.util.HashSet<>();
                for (AppsRepo.App a : AppsRepo.load(this)) installed.add(a.pkg);
                org.json.JSONArray recs = Discovery.tmdb(p.key + "/recommendations?language=en-US")
                        .optJSONArray("results");
                String kind = p.isShow() ? "tv/" : "movie/";
                for (int i = 0; recs != null && i < recs.length() && found.size() < 5 && i < 15; i++) {
                    org.json.JSONObject r = recs.getJSONObject(i);
                    String type = r.optString("media_type", p.isShow() ? "tv" : "movie");
                    String key = (type.equals("tv") ? "tv/" : type.equals("movie") ? "movie/" : kind) + r.optInt("id");
                    if (unwanted.contains(key) || seen.contains(key)) continue;
                    Discovery.Pick d = Discovery.details(key, installed);
                    if (d != null && d.service != null && !d.trailer.isEmpty() && !started.contains(norm(d.title)))
                        found.add(d);
                }
            } catch (Exception e) {
                Log.i(TAG, "More like this failed: " + e.getClass().getSimpleName());
            }
            main.post(() -> {
                if (isDestroyed()) return;
                if (found.isEmpty()) {
                    toast.flash("Nothing like " + p.title + " on your apps");
                    return;
                }
                int insert = indexOf(queue, p.key);
                if (insert < 0) insert = at;
                List<Discovery.Pick> adding = new ArrayList<>();
                for (Discovery.Pick d : found) {
                    int there = indexOf(queue, d.key);
                    if (there >= 0) {
                        if (there == at) continue;
                        Discovery.Pick existing = queue.remove(there);
                        if (there < at) at--;
                        if (there < insert) insert--;
                        adding.add(existing);
                    } else {
                        adding.add(d);
                    }
                    likeOf.put(d.key, p.title);
                }
                insert = Math.min(insert, queue.size() - 1);
                queue.addAll(insert + 1, adding);
                if (preload != null) {
                    preload.destroy();
                    preload = null;
                }
                if (playing != null && playing.shown && queue.size() > 1)
                    preload = slot(queue.get((at + 1) % queue.size()));
                renderUpNext();
                if (playNow && adding.isEmpty()) {
                    toast.flash("Nothing new like " + p.title + " on your apps");
                } else if (playNow) {
                    show(insert + 1);
                    toast.flash("Titles like " + p.title);
                } else
                        toast.flash(adding.size() + (adding.size() == 1 ? " title" : " titles") + " like " + p.title + " up next");
            });
        });
    }

    /** Quiet active-filter summary beside the Up Next icons; hidden when everything is unfiltered. */
    private void labelMenus() {
        List<String> parts = new ArrayList<>();
        if (source != Source.EVERYTHING) parts.add(source.label);
        if (kind != Kind.BOTH) parts.add(kind.label);
        if (!picked.isEmpty())
            parts.add(picked.size() == 1 ? picked.iterator().next() : picked.size() + " Genres");
        String text = String.join(" · ", parts);
        filterSummary.setText(text);
        filterSummary.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        filterButton.setContentDescription(text.isEmpty() ? "Filter Up Next" : "Filter Up Next: " + text);
    }

    /** Filter menu opened upward from the Filter icon beside Up Next. */
    private void openFilters() {
        String genreText = picked.isEmpty() ? "Any"
                : picked.size() == 1 ? picked.iterator().next() : picked.size() + " Genres";
        List<TvMenu.Item> items = new ArrayList<>();
        items.add(new TvMenu.Item("From · " + source.label, this::chooseSource));
        items.add(new TvMenu.Item("Show · " + kind.label, this::chooseKind));
        items.add(new TvMenu.Item("Genres · " + genreText, this::chooseGenres));
        if (source != Source.EVERYTHING || kind != Kind.BOTH || !picked.isEmpty()) {
            items.add(new TvMenu.Item("Reset filters", () -> {
                source = Source.EVERYTHING;
                kind = Kind.BOTH;
                picked.clear();
                labelMenus();
                refilter();
            }));
        }
        openMenu(filterButton, "Filter Up Next", items, null, false);
    }

    private void chooseSource() {
        List<TvMenu.Item> items = new ArrayList<>();
        for (Source s : Source.values())
            items.add(TvMenu.Item.choice(s.label, s == source, () -> {
                if (source == s) return;
                source = s;
                labelMenus();
                refilter();
            }));
        openMenu(filterButton, "From", items, null, false);
    }

    private void chooseKind() {
        List<TvMenu.Item> items = new ArrayList<>();
        for (Kind k : Kind.values())
            items.add(TvMenu.Item.choice(k.label, k == kind, () -> {
                if (kind == k) return;
                kind = k;
                labelMenus();
                refilter();
            }));
        openMenu(filterButton, "Show", items, null, false);
    }

    /** Genres, several at once. "Any Genre" clears them; the list refills when the menu closes. */
    private void chooseGenres() {
        java.util.Set<String> before = new java.util.LinkedHashSet<>(picked);
        List<TvMenu.Item> items = new ArrayList<>();
        TvMenu.Item[] any = new TvMenu.Item[1];
        List<TvMenu.Item> each = new ArrayList<>();
        any[0] = TvMenu.Item.toggle("Any Genre", picked.isEmpty(), () -> {
            picked.clear();
            any[0].on = true;
            for (TvMenu.Item i : each) i.on = false;
            labelMenus();
        });
        items.add(any[0]);
        for (String name : GENRES.keySet()) {
            TvMenu.Item[] me = new TvMenu.Item[1];
            me[0] = TvMenu.Item.toggle(name, picked.contains(name), () -> {
                if (me[0].on) picked.add(name);
                else picked.remove(name);
                any[0].on = picked.isEmpty();
                labelMenus();
            });
            each.add(me[0]);
            items.add(me[0]);
        }
        openMenu(filterButton, "Genres", items, () -> {
            if (!picked.equals(before)) refilter();
        }, false);
    }

    /**
     * After a menu change: refill, and say what's on now. The trailer playing carries on if it still fits;
     * otherwise the first match plays.
     */
    private void refilter() {
        featured = null;
        fill();
        dealUpNext();
        toast.flash(queue.isEmpty() ? "Nothing matches" : "Up Next updated");
    }

    /** After the menus change, the Up Next cards slide in afresh, one after another, so the change is plain to see. */
    private void dealUpNext() {
        if (!Tv.motion()) return;
        int delay = 0;
        for (int i = 0; i < cards.getChildCount(); i++) {
            View c = cards.getChildAt(i);
            if (Boolean.TRUE.equals(c.getTag())) continue;
            c.setAlpha(0f);
            c.setTranslationX(dp(14));
            c.animate().alpha(1f).translationX(0f).setStartDelay(delay).setDuration(Tv.SLOW)
                    .setInterpolator(Tv.ENTER).start();
            delay += 70;
        }
    }

    /** Whether a title has any of the chosen genres (always, when none are chosen). */
    private boolean genreMatches(Discovery.Pick p) {
        if (picked.isEmpty()) return true;
        List<String> its = java.util.Arrays.asList(p.genres.split(" · "));
        for (String g : picked) for (String name : GENRES.get(g)) if (its.contains(name)) return true;
        return false;
    }

    /** A compact round icon button beside Up Next (Shuffle or Filter). */
    private View upNextIcon(int icon, String description, int marginLeftDp, Runnable click, boolean isShuffle) {
        FrameLayout b = new FrameLayout(this);
        b.setFocusable(true);
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        b.addView(glyph, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        b.setBackground(bg);
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(Tv.CHOSEN, Tv.FOCUS_FILL, f));
            glyph.setImageTintList(android.content.res.ColorStateList.valueOf(
                    Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f)));
        };
        paint.apply(0f);
        b.setContentDescription(description);
        b.setOnFocusChangeListener((v, has) -> Tv.focus(b, has, paint));
        b.setOnClickListener(v -> click.run());
        b.setOnKeyListener((v, k, e) -> {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down && copy.getVisibility() == View.VISIBLE) watch.requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                View target = firstUpNext();
                if (down && target != null) target.requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && isShuffle) filterButton.requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && !isShuffle && shuffleButton.getVisibility() == View.VISIBLE) shuffleButton.requestFocus();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
        lp.leftMargin = dp(marginLeftDp);
        b.setLayoutParams(lp);
        return b;
    }

    /** Re-deals everything ahead in the queue without interrupting the trailer playing now. */
    private void shuffleUpNext() {
        if (queue.size() <= 2) return;
        Discovery.Pick now = current();
        List<Discovery.Pick> upcoming = new ArrayList<>(queue.size() - 1);
        for (int n = 1; n < queue.size(); n++) upcoming.add(queue.get((at + n) % queue.size()));
        java.util.Collections.shuffle(upcoming, random);
        queue.clear();
        queue.add(now);
        queue.addAll(upcoming);
        at = 0;
        if (preload != null) { preload.destroy(); preload = null; }
        if (playing == null || playing.shown) preload = slot(queue.get(1));
        renderUpNext();
        dealUpNext();
        toast.flash("Up Next shuffled");
    }

    /** Glass at rest, white with dark ink when focused, as in the hero. */
    private FrameLayout button(LinearLayout row, int icon, String label, Runnable click) {
        FrameLayout b = new FrameLayout(this);
        b.setFocusable(true);
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        TextView name = null;
        if (label != null) {
            b.setContentDescription(label);
            LinearLayout inner = new LinearLayout(this);
            inner.setGravity(Gravity.CENTER);
            inner.setPadding(dp(18), 0, dp(22), 0);
            inner.addView(glyph, new LinearLayout.LayoutParams(dp(13), dp(13)));
            name = Tv.text(this, Tv.Type.BUTTON);
            name.setText(label);
            watchLabel = name;
            LinearLayout.LayoutParams nameAt = new LinearLayout.LayoutParams(WRAP, WRAP);
            nameAt.leftMargin = dp(7);
            inner.addView(name, nameAt);
            b.addView(inner, new FrameLayout.LayoutParams(WRAP, -1, Gravity.CENTER));
        } else {
            b.addView(glyph, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        }
        Tv.FocusPaint paint = Tv.buttonPaint(b, glyph, name);
        paint.apply(0f);
        b.setOnFocusChangeListener((v, has) -> Tv.focus(b, has, paint));
        b.setOnClickListener(v -> click.run());
        b.setOnKeyListener((v, k, e) -> {
            boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                View target = shuffleButton.getVisibility() == View.VISIBLE ? shuffleButton : filterButton;
                if (down && target != null) target.requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) return true;
            return (k == KeyEvent.KEYCODE_DPAD_LEFT && v == watch) || (k == KeyEvent.KEYCODE_DPAD_RIGHT && v == more);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(label != null ? WRAP : dp(Tv.BUTTON), dp(Tv.BUTTON));
        lp.rightMargin = dp(10);
        row.addView(b, lp);
        return b;
    }


    // ---------------------------------------------------------------- content

    /**
     * Every title the menus allow, each once, in natural order: Everything takes turns between this week's trending
     * titles, Watch Later (as saved) and popular titles on our apps (by rank).
     */
    private void fill() {
        clips.clear();
        for (Discovery.Pick p : Clips.cached(this)) clips.put(p.key, p);
        Map<String, Discovery.Pick> laterMap = new LinkedHashMap<>();
        for (Discovery.Pick p : saved) laterMap.put(p.key, p);
        for (Discovery.Pick p : clips.values()) laterMap.putIfAbsent(p.key, p);
        Map<String, Discovery.Pick> all = new LinkedHashMap<>();
        if (source == Source.THEATRES) {
            for (Discovery.Pick p : theatres) all.putIfAbsent(p.key, p);
        } else if (source == Source.COMING) {
            for (Discovery.Pick p : coming) all.putIfAbsent(p.key, p);
        } else {
            List<Discovery.Pick> later = source == Source.POPULAR ? new ArrayList<>() : new ArrayList<>(laterMap.values());
            List<Discovery.Pick> trending = source == Source.LATER ? new ArrayList<>() : Discovery.cached(this);
            List<Discovery.Pick> popular = source == Source.LATER ? new ArrayList<>() : new ArrayList<>(pool);
            int longest = Math.max(trending.size(), Math.max(later.size(), popular.size()));
            for (int i = 0; i < longest; i++) {
                if (i < trending.size()) all.putIfAbsent(trending.get(i).key, trending.get(i));
                if (i < later.size()) all.putIfAbsent(later.get(i).key, later.get(i));
                if (i < popular.size()) all.putIfAbsent(popular.get(i).key, popular.get(i));
            }
        }
        queue.clear();
        for (Discovery.Pick p : all.values()) {
            if (p.trailer.isEmpty() || unwanted.contains(p.key) || seen.contains(p.key)
                    || started.contains(norm(p.title))) continue;
            if (kind == Kind.MOVIES && p.isShow()) continue;
            if (kind == Kind.SHOWS && !p.isShow()) continue;
            if (!genreMatches(p)) continue;
            queue.add(p);
        }
        // A title chosen on Home goes first, even if we've already started it, and even without a trailer: then its
        // artwork holds the box, and the rest of the shelf plays after it.
        Discovery.Pick first = featured != null ? featured : all.get(startKey);
        if (first != null) {
            int there = indexOf(queue, first.key);
            if (there >= 0) queue.remove(there);
            queue.add(0, first);
        }
        startKey = null;
        Log.i(TAG, source.label + " · " + kind.label + " · " + picked + ": " + queue.size() + " trailers");
        failures = 0;
        shuffleButton.setVisibility(queue.size() > 2 ? View.VISIBLE : View.GONE);
        if (preload != null) { preload.destroy(); preload = null; }
        if (queue.isEmpty()) {
            if (playing != null) { playing.destroy(); playing = null; }
            empty.setText("Nothing matches. Try another genre or Everything.");
            empty.setVisibility(View.VISIBLE);
            copy.setVisibility(View.INVISIBLE);
            still.setImageDrawable(null);
            noTrailer.setVisibility(View.GONE);
            cards.removeAllViews();
            stopPulse();
            progress.animate().cancel();
            progress.setAlpha(0f);
            filterButton.requestFocus();
            return;
        }
        empty.setVisibility(View.GONE);
        copy.setVisibility(View.VISIBLE);
        // The trailer playing carries on when it's on the new shelf too.
        int keep = playing == null ? -1 : indexOf(queue, playing.pick.key);
        if (keep >= 0) {
            queue.set(keep, playing.pick);
            at = keep;
            renderUpNext();
            if (playing.shown && queue.size() > 1) preload = slot(queue.get((at + 1) % queue.size()));
        } else {
            show(0);
        }
    }

    private Discovery.Pick current() {
        return queue.isEmpty() ? null : queue.get(at);
    }

    /** Makes the title at {@code index} the one playing. */
    private void show(int index) {
        if (queue.isEmpty()) return;
        exitFullScreen();
        at = ((index % queue.size()) + queue.size()) % queue.size();
        Discovery.Pick p = queue.get(at);
        int was = indexOf(played, p.key);
        if (was >= 0) played.remove(was);
        played.add(p);
        if (played.size() > EARLIER + 1) played.remove(0);
        bind(p);
        Slot old = playing;
        if (old != null && old.shown && old.pick != p)
            signal(old.ended ? "trailer_finished" : "trailer_skipped", old.pick,
                    "watched", Math.round(old.watched * 100) / 100.0,
                    "seconds", (System.currentTimeMillis() - old.shownAt) / 1000);
        if (preload != null && preload.pick == p) {
            playing = preload;
        } else {
            if (preload != null) preload.destroy();
            playing = slot(p);
        }
        preload = null;
        if (old != null) old.leave();
        progress.setProgress(0f);
        if (playing != null) {
            startPulse();
            if (resumed) playing.play();
        } else {
            // No trailer (only a title chosen on Home gets here): its artwork stays, and the next one warms up.
            stopPulse();
            progress.animate().cancel();
            progress.setAlpha(0f);
            if (queue.size() > 1) preload = slot(queue.get((at + 1) % queue.size()));
        }
        renderUpNext();
    }

    /** A player for this title's trailer; null when it has none. */
    private Slot slot(Discovery.Pick p) {
        return p.trailer.isEmpty() ? null : new Slot(p);
    }

    private android.animation.ObjectAnimator pulse;

    /** While a trailer loads, the empty progress line breathes gently, so a wait reads as loading. */
    private void startPulse() {
        stopPulse();
        if (!Tv.motion()) {
            progress.setAlpha(.5f);
            return;
        }
        pulse = android.animation.ObjectAnimator.ofFloat(progress, View.ALPHA, .2f, .75f);
        pulse.setDuration(700);
        pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) pulse.cancel();
        pulse = null;
        progress.animate().alpha(1f).setDuration(Tv.STANDARD).start();
    }

    private void bind(Discovery.Pick p) {
        title.setText(p.title);
        showLogo(p);
        showSource(p);
        showMeta(p);
        scores.show(ReviewScores.load(this, p.key, updated -> {
            if (!isDestroyed() && current() == p) scores.show(updated);
        }));
        serviceMark.setVisibility(p.service == null ? View.GONE : View.VISIBLE);
        if (p.service != null) serviceMark.setImageResource(p.service.icon);
        overview.setText(Discovery.logline(p.description));
        overview.setVisibility(p.description.isEmpty() ? View.GONE : View.VISIBLE);
        watchLabel.setText(CinemaHome.watchLabel(p));
        watch.setContentDescription(p.service == null ? CinemaHome.watchLabel(p) + ": " + p.title
                : "Open " + p.title + " in " + p.service.label);
        paintSave(p);
        if (Tv.motion() && copy.isAttachedToWindow()) {
            copy.setAlpha(0f);
            copy.setTranslationX(dp(14));
            copy.animate().alpha(1f).translationX(0f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
        }
        still.setImageDrawable(null);
        still.setAlpha(1f);
        noTrailer.setVisibility(p.trailer.isEmpty() && p.art.isEmpty() ? View.VISIBLE : View.GONE);
        String art = p.art;
        int width = getResources().getDisplayMetrics().widthPixels;
        ImageLoader.shared(this).fetch(art, width, bitmap -> {
            if (current() != p || bitmap == null) return;
            still.setImageBitmap(bitmap);
            // Crossfade: the old artwork stays underneath while the new one fades in over it.
            backdropBelow.animate().cancel();
            backdrop.animate().cancel();
            backdropBelow.setImageDrawable(backdrop.getDrawable());
            backdropBelow.setAlpha(backdrop.getAlpha());
            backdrop.setImageBitmap(bitmap);
            if (!Tv.motion()) {
                backdrop.setAlpha(BACKDROP);
                backdropBelow.setAlpha(0f);
                return;
            }
            backdrop.setAlpha(0f);
            backdrop.animate().alpha(BACKDROP).setDuration(Tv.CALM).setInterpolator(Tv.ENTER).start();
            backdropBelow.animate().alpha(0f).setDuration(Tv.CALM).setInterpolator(Tv.EXIT).start();
        });
    }

    /** Where a title came from, as a short code for the activity log. */
    private String sourceCode(Discovery.Pick p) {
        Discovery.Pick clip = clips.get(p.key);
        if (likeOf.containsKey(p.key)) return "like";
        if (clip != null && !clip.reel.isEmpty()) return "reel";
        if (clip != null && !clip.clip.isEmpty()) return "clip";
        if (indexOf(saved, p.key) >= 0) return "saved";
        if (indexOf(pool, p.key) >= 0 && indexOf(Discovery.cached(this), p.key) < 0) return "popular";
        return "trending";
    }

    /** The menus' choices, for the activity log. */
    private org.json.JSONObject filters(Object... more) {
        org.json.JSONObject o = Signals.with(more);
        try {
            o.put("from", source.name().toLowerCase(java.util.Locale.US));
            o.put("show", kind.name().toLowerCase(java.util.Locale.US));
            if (!picked.isEmpty()) o.put("genre_filter", String.join(", ", picked));
        } catch (org.json.JSONException ignored) {
            // Literal keys.
        }
        return o;
    }

    private void signal(String event, Discovery.Pick p, Object... more) {
        if (p != null) Signals.log(this, event, p, sourceCode(p), filters(more));
    }

    /** Where a title came from: the YouTube or Instagram mark (one colour) for a clip or Reel, a bookmark, or trending. */
    private void showSource(Discovery.Pick p) {
        Discovery.Pick clip = clips.get(p.key);
        android.graphics.drawable.Drawable icon;
        String word;
        if (likeOf.containsKey(p.key)) {
            icon = getDrawable(R.drawable.ic_pick);
            word = "Like " + likeOf.get(p.key);
        } else if (clip != null && !clip.reel.isEmpty()) {
            icon = getDrawable(R.drawable.ic_instagram_mono);
            word = "Saved Reel";
        } else if (clip != null && !clip.clip.isEmpty()) {
            icon = getDrawable(R.drawable.ic_youtube_mono);
            word = "Saved Clip";
        } else if (source == Source.THEATRES || indexOf(theatres, p.key) >= 0) {
            icon = getDrawable(R.drawable.ic_movie);
            word = p.theatreLabel(java.time.LocalDate.now());
        } else if (source == Source.COMING || indexOf(coming, p.key) >= 0) {
            icon = getDrawable(R.drawable.ic_trending);
            word = p.comingLabel(java.time.LocalDate.now());
        } else if (indexOf(saved, p.key) >= 0) {
            icon = getDrawable(R.drawable.ic_bookmark_saved);
            word = "Saved";
        } else if (indexOf(pool, p.key) >= 0 && indexOf(Discovery.cached(this), p.key) < 0) {
            icon = getDrawable(R.drawable.ic_trending);
            word = "Popular";
        } else {
            icon = getDrawable(R.drawable.ic_trending);
            word = "Trending";
        }
        // Every mark in one quiet colour, the brands' one-colour versions included.
        icon = icon.mutate();
        icon.setTint(Tv.Type.LABEL.color);
        sourceIcon.setImageDrawable(icon);
        sourceText.setText(word);
    }

    /**
     * The metadata line's text, made to fit: the year and how long it takes, then as many genres as fit whole, so the
     * line is never cut off mid-word.
     */
    private String fitMeta(String facts, String genreList) {
        float room = dp(COPY_W + 30) - dp(18 + 7) - dp(15 + 6);
        android.text.TextPaint paint = genres.getPaint();
        String[] each = genreList.isEmpty() ? new String[0] : genreList.split(" · ");
        for (int n = each.length; n >= 0; n--) {
            String g = String.join(" · ", java.util.Arrays.copyOf(each, n));
            String line = facts + (!facts.isEmpty() && !g.isEmpty() ? " · " : "") + g;
            if (n == 0 || paint.measureText(line) <= room) return line;
        }
        return facts;
    }

    /** [film] 2024 · 1h 52m · Drama · Thriller: a movie or TV mark, year and length (fetched once per title), genres. */
    private void showMeta(Discovery.Pick p) {
        kindIcon.setImageResource(p.isShow() ? R.drawable.ic_tv : R.drawable.ic_movie);
        kindIcon.setContentDescription(p.isShow() ? "TV show" : "Movie");
        String facts = lengths.get(p.key);
        genres.setText(fitMeta(facts == null ? "" : facts, p.genres));
        if (facts != null || BuildConfig.TMDB_TOKEN.isEmpty()) return;
        lengths.put(p.key, "");
        io.execute(() -> {
            try {
                org.json.JSONObject details = Discovery.tmdb(p.key + "?language=en-US");
                String year = Discovery.year(details, p.isShow());
                String length = Discovery.length(details, p.isShow());
                String found = year + (!year.isEmpty() && !length.isEmpty() ? " · " : "") + length;
                main.post(() -> {
                    lengths.put(p.key, found);
                    if (!found.isEmpty() && current() != null && current().key.equals(p.key)) showMeta(p);
                });
            } catch (Exception e) {
                main.post(() -> lengths.remove(p.key));
            }
        });
    }

    private void showLogo(Discovery.Pick p) {
        titleLogo.setImageDrawable(null);
        titleLogo.setVisibility(p.logo.isEmpty() ? View.GONE : View.VISIBLE);
        title.setVisibility(p.logo.isEmpty() ? View.VISIBLE : View.GONE);
        if (p.logo.isEmpty()) return;
        ImageLoader.shared(this).fetch(p.logo, dp(240), bitmap -> {
            if (current() != p) return;
            if (bitmap == null) {
                titleLogo.setVisibility(View.GONE);
                title.setVisibility(View.VISIBLE);
                return;
            }
            titleLogo.setImageBitmap(bitmap);
            titleLogo.setColorFilter(LogoInk.isDark(bitmap)
                    ? new android.graphics.PorterDuffColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN)
                    : null);
        });
    }

    /** On Watch Later: saved here, or a clip or Reel that hasn't been removed. */
    private boolean inWatchLater(Discovery.Pick p) {
        return indexOf(saved, p.key) >= 0 || clips.containsKey(p.key);
    }

    private void paintSave(Discovery.Pick p) {
        boolean on = inWatchLater(p);
        saveIcon.setImageResource(on ? R.drawable.ic_bookmark_saved : R.drawable.ic_bookmark);
        save.setContentDescription(on ? "Remove from Watch Later" : "Save to Watch Later");
    }

    /** Saves the title, or takes it off Watch Later (a clip or Reel is hidden on this TV, as on Home). */
    private void toggleSave() {
        Discovery.Pick p = current();
        if (p == null) return;
        if (inWatchLater(p)) {
            signal("removed", p);
            int i = indexOf(saved, p.key);
            if (i >= 0) saved.remove(i);
            if (clips.remove(p.key) != null) Clips.hide(this, p.key);
        } else {
            signal("saved", p);
            saved.add(0, p);
        }
        Discovery.saveList(this, saved);
        paintSave(p);
        showSource(p);
    }

    private static int indexOf(List<Discovery.Pick> list, String key) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(key)) return i;
        return -1;
    }

    /**
     * Up Next: the titles already played to the left (scrolled just out of view), the one playing, then what comes
     * next. Artwork only; the focused card's title shows beneath it, and the playing one says so.
     */
    private void renderUpNext() {
        View focused = getCurrentFocus();
        boolean hadFocus = focused != null && focused.getParent() != null
                && ((View) focused.getParent()).getParent() == cards;
        cards.removeAllViews();
        int w = Tv.faceWidth(960, 6);
        Discovery.Pick now = current();
        for (Discovery.Pick p : played) if (p != now) cards.addView(card(p, w, false));
        View playingCard = card(now, w, true);
        cards.addView(playingCard);
        nextShown = 0;
        appendUpNext();
        // The playing card sits at the inset; earlier titles wait off to the left.
        cardScroll.post(() -> cardScroll.scrollTo(playingCard.getLeft() - dp(Tv.INSET - Tv.RING), 0));
        if (hadFocus) watch.requestFocus();
    }

    /** How many titles after the playing one have cards. */
    private int nextShown;

    /** Adds the next dozen cards; called again as focus nears the end of the row, until the whole list is there. */
    private void appendUpNext() {
        int w = Tv.faceWidth(960, 6);
        int until = Math.min(nextShown + UP_NEXT, queue.size() - 1);
        for (int n = nextShown + 1; n <= until; n++) cards.addView(card(queue.get((at + n) % queue.size()), w, false));
        nextShown = Math.max(nextShown, until);
    }

    /** The card after the playing one, where Down from the buttons lands. */
    private View firstUpNext() {
        for (int i = 0; i < cards.getChildCount(); i++)
            if (Boolean.TRUE.equals(cards.getChildAt(i).getTag()))
                return cards.getChildAt(Math.min(i + 1, cards.getChildCount() - 1));
        return cards.getChildCount() > 0 ? cards.getChildAt(0) : null;
    }

    private View card(Discovery.Pick p, int w, boolean isPlaying) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setTag(isPlaying);
        Tiles.Ring ring = Tiles.ring(this);
        ring.lift = 1.08f;
        RoundFrame face = new RoundFrame(this, dp(Tv.CORNER), 0xFF273443, 0, 0);
        ring.addView(face, new FrameLayout.LayoutParams(dp(w), dp(w * 9 / 16)));
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        face.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        ImageLoader.shared(this).into(cover, p.art.replace("/original/", "/w780/"), dp(w), null);
        column.addView(ring, new LinearLayout.LayoutParams(WRAP, WRAP));

        if (isPlaying) {
            TextView now = Tv.text(this, Tv.Type.LABEL);
            now.setText("Now Playing");
            now.setSingleLine(true);
            now.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nowAt = new LinearLayout.LayoutParams(dp(w), WRAP);
            nowAt.leftMargin = dp(Tv.RING);
            nowAt.topMargin = dp(Tv.CAPTION_GAP - Tv.RING);
            column.addView(now, nowAt);
        } else {
            // Caption shown only on focus: title on line 1, quiet movie/TV icon + source word on line 2.
            LinearLayout caption = new LinearLayout(this);
            caption.setOrientation(LinearLayout.VERTICAL);
            caption.setAlpha(0f);

            TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
            name.setText(p.title);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            caption.addView(name, new LinearLayout.LayoutParams(dp(w), WRAP));

            LinearLayout tagRow = new LinearLayout(this);
            tagRow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView kindMark = new ImageView(this);
            kindMark.setImageResource(p.isShow() ? R.drawable.ic_tv : R.drawable.ic_movie);
            kindMark.setImageTintList(android.content.res.ColorStateList.valueOf(Tv.Type.LABEL.color));
            LinearLayout.LayoutParams kmAt = new LinearLayout.LayoutParams(dp(11), dp(11));
            kmAt.rightMargin = dp(4);
            tagRow.addView(kindMark, kmAt);
            TextView tag = Tv.text(this, Tv.Type.LABEL);
            tag.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 10.5f);
            tag.setText(cardTag(p));
            tag.setSingleLine(true);
            tag.setEllipsize(TextUtils.TruncateAt.END);
            tagRow.addView(tag, new LinearLayout.LayoutParams(0, WRAP, 1f));
            LinearLayout.LayoutParams tagAt = new LinearLayout.LayoutParams(dp(w), WRAP);
            tagAt.topMargin = dp(2);
            caption.addView(tagRow, tagAt);

            LinearLayout.LayoutParams capAt = new LinearLayout.LayoutParams(dp(w), WRAP);
            capAt.leftMargin = dp(Tv.RING);
            capAt.topMargin = dp(Tv.CAPTION_GAP - Tv.RING);
            column.addView(caption, capAt);

            ring.setTag(caption);
        }

        ring.setContentDescription(isPlaying ? p.title + ", now playing"
                : p.title + ", " + cardTag(p) + (p.isShow() ? " TV show" : " movie"));
        ring.setOnFocusChangeListener((v, has) -> {
            Tiles.lift(ring, has);
            if (has && cards.indexOfChild(column) >= cards.getChildCount() - 3) appendUpNext();
            if (isPlaying) return;
            View cap = (View) ring.getTag();
            if (cap != null) cap.animate().alpha(has ? 1f : 0f).setDuration(Tv.QUICK).start();
        });
        ring.setOnClickListener(v -> {
            if (!isPlaying) play(p);
            watch.requestFocus();
        });
        ring.setOnKeyListener((v, k, e) -> {
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) {
                    (shuffleButton.getVisibility() == View.VISIBLE ? shuffleButton : filterButton).requestFocus();
                }
                return true;
            }
            return k == KeyEvent.KEYCODE_DPAD_DOWN;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.rightMargin = dp(Tv.GAP - 2 * Tv.RING);
        column.setLayoutParams(lp);
        return column;
    }

    /** Quiet single-word source label beside the movie/TV icon under each Up Next card. */
    private String cardTag(Discovery.Pick p) {
        if (likeOf.containsKey(p.key)) return "Similar";
        if (source == Source.THEATRES || indexOf(theatres, p.key) >= 0) return "In Theatres";
        if (source == Source.COMING || indexOf(coming, p.key) >= 0) return "Coming Soon";
        if (inWatchLater(p)) return "Saved";
        if (indexOf(pool, p.key) >= 0 && indexOf(Discovery.cached(this), p.key) < 0) return "Popular";
        return "Trending";
    }

    /** Plays a title from Up Next. One played earlier on another shelf joins this one, right after the current. */
    private void play(Discovery.Pick p) {
        int index = indexOf(queue, p.key);
        if (index < 0) {
            index = Math.min(at + 1, queue.size());
            queue.add(index, p);
        }
        show(index);
    }

    // ---------------------------------------------------------------- opening a title

    private void watch(Discovery.Pick p) {
        if (p == null) return;
        signal("opened", p);
        History.launched(this, p, "pick_tonight");
        if (p.service == null) {
            start(HomeActivity.whereToWatch(this, p));
            return;
        }
        io.execute(() -> {
            String link = "";
            try { link = Discovery.resolveLink(this, p); }
            catch (Exception e) { Log.i(TAG, "Title link unavailable"); }
            String result = link;
            main.post(() -> {
                if (!resumed || isDestroyed() || current() != p) return;
                Intent target = result.isEmpty() ? null
                        : new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(result)).setPackage(p.service.pkg);
                if (target == null || target.resolveActivity(getPackageManager()) == null)
                    target = getPackageManager().getLeanbackLaunchIntentForPackage(p.service.pkg);
                if (target != null) start(target);
            });
        });
    }

    private void start(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not start " + intent + ": " + e);
        }
    }

    // ---------------------------------------------------------------- keys and lifecycle

    private final Runnable goFullScreen = this::enterFullScreen;

    private void scheduleFullScreen() {
        main.removeCallbacks(goFullScreen);
        if (idleFullScreen(this) && resumed && !fullScreen && playing != null && playing.shown && !menu.isShowing())
            main.postDelayed(goFullScreen, FULLSCREEN_MS);
    }

    private void enterFullScreen() {
        if (!resumed || fullScreen || playing == null || !playing.shown || menu.isShowing()) return;
        fullScreen = true;
        for (View v : new View[] {heading, copy, upNextRow, cardScroll, progress}) {
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(Tv.STANDARD).setInterpolator(Tv.EXIT).start();
        }
        box.setRadius(0f);
        box.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        box.bringToFront();
    }

    private void exitFullScreen() {
        main.removeCallbacks(goFullScreen);
        if (!fullScreen) {
            scheduleFullScreen();
            return;
        }
        fullScreen = false;
        box.setRadius(dp(Tv.CORNER));
        box.setLayoutParams(at(boxX, BOX_TOP, BOX_W, boxH));
        for (View v : new View[] {heading, copy, upNextRow, cardScroll}) {
            v.animate().cancel();
            v.animate().alpha(1f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
        }
        if (playing != null) {
            progress.animate().cancel();
            progress.animate().alpha(1f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
        }
        scheduleFullScreen();
    }

    private final Runnable idle = () -> {
        if (playing != null) {
            playing.live = false;
            playing.js("hold()");
        }
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    };

    /** Someone is here: keep the screen awake, and pick up where playback stopped if it went idle. */
    private void awake() {
        main.removeCallbacks(idle);
        main.postDelayed(idle, IDLE_MS);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (playing != null && !playing.live && resumed) {
            playing.hide();
            playing.play();
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) awake();
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    show(at + 1);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    show(at - 1);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (playing != null) playing.js("toggle()");
                    return true;
                default:
                    break;
            }
            if (fullScreen) {
                exitFullScreen();
                consumeUp = true;
                return true;
            }
            scheduleFullScreen();
        } else if (e.getAction() == KeyEvent.ACTION_UP && consumeUp) {
            consumeUp = false;
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (playing != null) playing.web.onResume();
        awake();
    }

    @Override protected void onPause() {
        resumed = false;
        if (playing != null && playing.shown && !playing.ended)
            signal("trailer_stopped", playing.pick, "watched", Math.round(playing.watched * 100) / 100.0,
                    "seconds", (System.currentTimeMillis() - playing.shownAt) / 1000);
        main.removeCallbacks(idle);
        main.removeCallbacks(goFullScreen);
        if (fullScreen) exitFullScreen();
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (playing != null) {
            playing.live = false;
            playing.js("hold()");
            playing.web.onPause();
        }
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (playing != null) playing.destroy();
        if (preload != null) preload.destroy();
        io.shutdownNow();
        poolIO.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- the player

    /**
     * One trailer in its own WebView, using YouTube's IFrame Player API with no controls. It stays invisible until
     * it's actually playing, so YouTube's loading screen never shows, and it fades out a moment before the end so
     * the end screen never does. A preloaded slot buffers the start of its trailer, then waits.
     */
    private final class Slot {
        final Discovery.Pick pick;
        final WebView web;
        volatile boolean live;
        boolean shown, done, ended;
        long shownAt;
        float watched;

        Slot(Discovery.Pick pick) {
            this.pick = pick;
            web = new WebView(PickerActivity.this);
            web.setBackgroundColor(Tv.PLAYER_BACKGROUND);
            web.setFocusable(false);
            web.setAlpha(0f);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setMediaPlaybackRequiresUserGesture(false);
            web.setWebViewClient(new WebViewClient());
            web.setWebChromeClient(new WebChromeClient());
            web.addJavascriptInterface(new Bridge(this), "telly");
            box.addView(web, new FrameLayout.LayoutParams(-1, -1));
            web.loadDataWithBaseURL("https://" + getPackageName() + "/", page(pick.trailer), "text/html", "utf-8", null);
        }

        void js(String code) {
            web.evaluateJavascript(code, null);
        }

        void play() {
            live = true;
            js("go()");
        }

        /** Back to the still while the trailer warms up again (after Telly comes back to the front). */
        void hide() {
            shown = false;
            still.setAlpha(1f);
            web.animate().cancel();
            web.setAlpha(0f);
        }

        void leave() {
            done = true;
            live = false;
            js("hold()");
            web.animate().cancel();
            web.animate().alpha(0f).setDuration(Tv.STANDARD).setInterpolator(Tv.EXIT)
                    .withEndAction(this::destroy).start();
        }

        void destroy() {
            done = true;
            box.removeView(web);
            web.destroy();
        }

        void on(String kind, String value) {
            if (done) return;
            switch (kind) {
                case "playing":
                    failures = 0;
                    if (!shown) {
                        shown = true;
                        shownAt = System.currentTimeMillis();
                        stopPulse();
                        signal("trailer_shown", pick);
                        // Once the trailer covers the box, the still goes: under the video its edge showed as a light
                        // fringe along the rounded corners.
                        web.animate().alpha(1f).setDuration(Tv.SLOW).setInterpolator(Tv.ENTER)
                                .withEndAction(() -> { if (this == playing && shown) still.setAlpha(0f); }).start();
                        // Load the next trailer once this one is safely running, so they don't compete.
                        if (preload == null && queue.size() > 1) preload = slot(queue.get((at + 1) % queue.size()));
                        scheduleFullScreen();
                    }
                    break;
                case "progress":
                    try {
                        watched = Float.parseFloat(value);
                        progress.setProgress(watched);
                    } catch (NumberFormatException ignored) { }
                    break;
                case "ending":
                    ended = true;
                    show(at + 1);
                    break;
                case "error":
                    Log.i(TAG, "trailer unavailable (" + value + "): " + pick.title);
                    if (this == preload) {
                        // It can't play here (the uploader blocks embedding): drop it and warm up the one after.
                        preload = null;
                        destroy();
                        int gone = queue.indexOf(pick);
                        if (gone >= 0 && gone != at && queue.size() > 2) {
                            queue.remove(gone);
                            if (gone < at) at--;
                            renderUpNext();
                            preload = slot(queue.get((at + 1) % queue.size()));
                        }
                    } else if (this == playing && ++failures < queue.size()) {
                        show(at + 1);
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private final class Bridge {
        private final Slot slot;

        Bridge(Slot slot) {
            this.slot = slot;
        }

        /** Whether this trailer should be playing now; the page asks once it's ready, in case go() came early. */
        @JavascriptInterface public boolean live() {
            return slot.live;
        }

        @JavascriptInterface public void event(String kind, String value) {
            main.post(() -> {
                if (slot == playing || slot == preload) slot.on(kind, value);
            });
        }
    }

    /**
     * The player page. YouTube shows its title, a pause button and its logo for the first seconds of any playback,
     * so each trailer warms up muted and hidden until that has passed, then waits at a crawl. {@code go()} carries on
     * from there with sound, and only then is the player shown. Jumping back to the start would bring the overlay back,
     * so trailers open a few seconds in, past the studio cards.
     */
    private String page(String id) {
        String origin = "https://" + getPackageName();
        return "<!doctype html><html><head><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;background:#000;height:100%;overflow:hidden}#p{width:100%;height:100%}</style>"
                + "</head><body><div id=p></div><script>"
                + "var player,ready=false,live=false,warm=false,timer=0,shown=false,ending=false;"
                + "var tag=document.createElement('script');tag.src='https://www.youtube.com/iframe_api';"
                + "document.head.appendChild(tag);"
                + "function nocc(){try{player.unloadModule('captions');player.unloadModule('cc');}catch(x){}}"
                + "function onYouTubeIframeAPIReady(){player=new YT.Player('p',{videoId:'" + id + "',"
                + "playerVars:{autoplay:0,mute:1,controls:0,disablekb:1,fs:0,iv_load_policy:3,rel:0,playsinline:1,"
                + "cc_load_policy:0,origin:'" + origin + "'},"
                + "events:{onReady:function(){ready=true;live=live||telly.live();nocc();player.mute();player.playVideo();},"
                + "onStateChange:function(e){"
                + "if(e.data==1){nocc();if(!warm&&!timer)timer=setTimeout(warmed," + WARM_MS + ");}"
                + "if(e.data==0&&shown&&!ending){ending=true;telly.event('ending','');}},"
                + "onError:function(e){telly.event('error',''+e.data);}}});}"
                + "function warmed(){timer=0;warm=true;if(live)reveal();else player.setPlaybackRate(0.25);}"
                + "function reveal(){shown=true;player.setPlaybackRate(1);"
                + (TestMode.on(this) ? "" : "player.unMute();player.setVolume(100);")
                + "player.playVideo();telly.event('playing','');}"
                + "function go(){live=true;if(warm){reveal();}else if(ready){player.mute();player.playVideo();}}"
                + "function hold(){live=false;if(!ready)return;"
                + "shown=false;warm=false;if(timer){clearTimeout(timer);timer=0;}player.pauseVideo();}"
                + "function toggle(){if(!shown)return;if(player.getPlayerState()==1)player.pauseVideo();else player.playVideo();}"
                + "setInterval(function(){if(!shown||ending)return;var d=player.getDuration(),t=player.getCurrentTime();"
                + "if(d>0){telly.event('progress',''+(t/d));if(d-t<(d>40?" + TRIM_END_S + ":1)){ending=true;telly.event('ending','');}}},250);"
                + "</script></body></html>";
    }
}
