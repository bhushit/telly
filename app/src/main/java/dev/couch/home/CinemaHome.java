package dev.couch.home;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The app dock stays in place while the viewer moves up to browse a service's featured titles. */
final class CinemaHome extends FrameLayout {
    private static final int MATCH = -1, WRAP = -2;
    private static final int HOME_INSET_DP = Tv.INSET;
    private static final int VISIBLE_TILES = 6;
    /** Space between neighbouring tile faces, and the focus ring's inset around each face. */
    private static final int GAP_DP = Tv.GAP, RING_DP = Tv.RING, LIFT_DP = Tv.LIFT;
    /** How much of the next row shows below the app row, as tvOS does. */
    private static final int PEEK_DP = Tv.PEEK;
    private int stamp;
    private static final int ROW_COUNT = 4;
    /** Per row (1 Continue Watching, 2 Watch Later, 3 In Theatres, 4 Coming Soon): section, cards, content stamp. */
    private final LinearLayout[] sections = new LinearLayout[ROW_COUNT + 1], rows = new LinearLayout[ROW_COUNT + 1];
    private final int[] rowStamp = {-1, -1, -1, -1, -1};
    /** The title the hero text shows, and which way the viewer last stepped (for the slide). */
    private String boundKey = "";
    private int lastStep = 1;
    private boolean detailsOn;
    /** The Home app being moved, or null. */
    private String moving;
    private float stackTarget;
    private final HomeScreen owner;
    private final HorizontalScrollView dockScroll;
    private int firstVisible;
    private final ImageView art, previousArt;
    private final View textShade;
    private final LinearLayout details, dock;
    private final TextView badge, title, genres, rating, overview;
    private final ImageView titleLogo, serviceMark;
    private String logoId = "";
    private final LinearLayout actions, dots, stack;
    private final FrameLayout open, trailer, save;
    private FrameLayout more;
    private TextView watchLabel;
    /** Titles from saved YouTube clips (tools/clips), for Watch Later. */
    private List<Discovery.Pick> clips = new ArrayList<>();
    private List<Discovery.Pick> theatres = java.util.Collections.emptyList(), comingSoon = java.util.Collections.emptyList();
    private final ImageView saveIcon;
    private final List<View> tiles = new ArrayList<>();
    private List<Discovery.Pick> edition, picks = new ArrayList<>(), saved;
    private List<WatchItem> resume = new ArrayList<>();
    private final java.util.Set<String> available = new java.util.HashSet<>();
    private int pick, shelfMode;
    private boolean running, browsing;
    private String selected, artId = "", preloadId = "";
    private int rotationGeneration;
    private Discovery.Pick fromList;
    private final Runnable rotate = this::rotateWhenReady;

    private void rotateWhenReady() {
        if (picks.size() < 2 || browsing || !running || !isShown()) return;
        Discovery.Pick next = picks.get((pick + 1) % picks.size());
        if (next.art.isEmpty()) {
            step(1);
            return;
        }
        int generation = rotationGeneration;
        loadArt(
                next,
                bitmap -> {
                    if (generation != rotationGeneration) return;
                    if (bitmap != null) step(1);
                    else scheduleSlide();
                });
    }

    CinemaHome(Context ctx, HomeScreen owner) {
        super(ctx);
        this.owner = owner;
        edition = Discovery.cached(ctx);
        saved = new ArrayList<>(Discovery.stored(ctx, "saved"));
        setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        new int[] {0xFF24434C, 0xFF101B29, 0xFF0A1017}));
        previousArt = new ImageView(ctx);
        previousArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(previousArt, new LayoutParams(MATCH, MATCH));
        art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(art, new LayoutParams(MATCH, MATCH));
        View shadow = new View(ctx);
        shadow.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {0x1805070B, 0x0505070B, 0xB3091018, 0xF5091018}));
        addView(shadow, new LayoutParams(MATCH, MATCH));
        textShade = new View(ctx);
        textShade.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[] {0xDE091017, 0x68091017, 0x00091017}));
        addView(textShade, new LayoutParams(MATCH, MATCH));
        textShade.setVisibility(GONE);

        stack =
                new LinearLayout(ctx) {
                    @Override
                    protected void onMeasure(int w, int h) {
                        // Full content height; the part below the screen is the peeking row.
                        super.onMeasure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    }
                };
        stack.setOrientation(LinearLayout.VERTICAL);
        stack.setPadding(dp(HOME_INSET_DP), 0, 0, dp(Tv.SAFE_BOTTOM));
        stack.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> settle(false));
        stack.setClipToPadding(false);
        // A focused card grows past its row's edge; without this the stack cut it off at the inset.
        stack.setClipChildren(false);
        addView(stack, new LayoutParams(MATCH, WRAP, Gravity.BOTTOM));

        details = new LinearLayout(ctx);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(0, 0, dp(HOME_INSET_DP), 0);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        detailParams.bottomMargin = dp(16);
        stack.addView(details, detailParams);
        // Type follows the Apple TV hero: one badge, the title treatment, a metadata line,
        // a two-line logline and the actions, each a step quieter than the one above.
        int copyWidth = Math.round(getResources().getDisplayMetrics().widthPixels * .31f);
        badge = Tv.text(getContext(), Tv.Type.BADGE);
        badge.setPadding(dp(9), dp(4), dp(9), dp(4));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(24));
        badgeBg.setColor(0x33FFFFFF);
        badgeBg.setStroke(Math.max(1, dp(.75f)), 0x80FFFFFF);
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        badgeParams.bottomMargin = dp(12);
        details.addView(badge, badgeParams);

        titleLogo = new ImageView(ctx);
        titleLogo.setAdjustViewBounds(true);
        titleLogo.setMaxWidth(dp(250));
        titleLogo.setMaxHeight(dp(76));
        titleLogo.setScaleType(ImageView.ScaleType.FIT_START);
        titleLogo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        details.addView(titleLogo, new LinearLayout.LayoutParams(WRAP, WRAP));
        title = Tv.text(getContext(), Tv.Type.TITLE);
        title.setLetterSpacing(-.012f);
        title.setLineSpacing(0, .96f);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        details.addView(title, new LinearLayout.LayoutParams(copyWidth, WRAP));

        LinearLayout meta = new LinearLayout(ctx);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        metaParams.topMargin = dp(12);
        details.addView(meta, metaParams);
        serviceMark = new ImageView(ctx);
        serviceMark.setScaleType(ImageView.ScaleType.CENTER_CROP);
        serviceMark.setBackground(pill(0xFF141A22, false));
        serviceMark.setClipToOutline(true);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(18), dp(18));
        markParams.rightMargin = dp(7);
        meta.addView(serviceMark, markParams);
        genres = Tv.text(getContext(), Tv.Type.META);
        genres.setSingleLine(true);
        meta.addView(genres);
        rating = Tv.text(getContext(), Tv.Type.RATING);
        rating.setPadding(dp(4), dp(1.5f), dp(4), dp(1.5f));
        rating.setLetterSpacing(.04f);
        GradientDrawable ratingBg = new GradientDrawable();
        ratingBg.setCornerRadius(dp(2.5f));
        ratingBg.setStroke(Math.max(1, dp(.75f)), 0xB3FFFFFF);
        rating.setBackground(ratingBg);
        LinearLayout.LayoutParams ratingParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        ratingParams.leftMargin = dp(8);
        meta.addView(rating, ratingParams);

        overview = Tv.text(getContext(), Tv.Type.BODY);
        overview.setLineSpacing(dp(3.5f), 1f);
        overview.setMaxLines(2);
        overview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        overview.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        LinearLayout.LayoutParams overviewParams = new LinearLayout.LayoutParams(copyWidth, WRAP);
        overviewParams.topMargin = dp(11);
        details.addView(overview, overviewParams);
        actions = new LinearLayout(ctx);
        actions.setClipChildren(false);
        actions.setClipToPadding(false);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        actionParams.topMargin = dp(18);
        details.addView(actions, actionParams);
        open = actionButton(R.drawable.ic_play, "Watch", () -> owner.openFeatured(current()));
        trailer = actionButton(R.drawable.ic_trailer, null, () -> {
            Discovery.Pick movie = current();
            if (movie == null) return;
            if (fromList == null) owner.openFeaturedTrailer(movie);
            else owner.openTrailer(movie);
        });
        trailer.setContentDescription("Watch trailer");
        save = actionButton(R.drawable.ic_bookmark, null, this::toggleSave);
        saveIcon = (ImageView) save.getChildAt(0);
        more = actionButton(R.drawable.ic_more, null, () -> {
            if (current() != null) owner.showPickMenu(more, current(), false);
        });
        more.setContentDescription("More");
        more.setVisibility(GONE);
        dots = new LinearLayout(ctx);
        dots.setGravity(Gravity.CENTER);
        dots.setFocusable(true);
        dots.setOnClickListener(
                v -> {
                    Discovery.Pick movie = current();
                    if (movie == null) return;
                    if (fromList == null) owner.openFeaturedTrailer(movie);
                    else owner.openFeatured(movie);
                });
        dots.setOnKeyListener(
                (v, k, e) -> {
                    if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0)
                            step(k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                        return true;
                    }
                    if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN)
                        return false;
                    if (e.getAction() == KeyEvent.ACTION_DOWN) {
                        if (k == KeyEvent.KEYCODE_DPAD_UP) open.requestFocus();
                        else focusTile();
                    }
                    return true;
                });
        dots.setOnFocusChangeListener((v, has) -> drawDots());
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(WRAP, dp(23));
        dotParams.gravity = Gravity.CENTER_HORIZONTAL;
        // Centres the dots on the screen: the stack's left padding is the inset, its right is zero.
        dotParams.rightMargin = dp(HOME_INSET_DP / 2);
        stack.addView(dots, dotParams);
        dock = new LinearLayout(ctx);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setClipToPadding(false);
        dock.setClipChildren(false);
        // The D-pad moves the viewport by whole tiles.
        dockScroll =
                new HorizontalScrollView(ctx) {
                    @Override
                    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                        return 0;
                    }
                };
        dockScroll.setHorizontalScrollBarEnabled(false);
        dockScroll.setHorizontalFadingEdgeEnabled(false);
        dockScroll.setFocusable(false);
        // Leave room for the raised focus ring, including at the two ends of the row.
        dock.setPadding(dp(LIFT_DP), dp(6), dp(LIFT_DP) + dp(HOME_INSET_DP), dp(8));
        dockScroll.addView(dock, new LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(MATCH, WRAP);
        row.topMargin = dp(4);
        // Faces, not focus rings, line up with the text column.
        row.leftMargin = -dp(LIFT_DP + RING_DP);
        stack.addView(dockScroll, row);
        dockScroll.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> scrollToWindow(false));
        // The rows below the apps, one under another, as in the Apple TV app.
        buildRow(1, "Continue Watching");
        buildRow(2, "Watch Later");
        buildRow(3, "In Theatres");
        buildRow(4, "Coming Soon");
        details.setVisibility(GONE);
    }

    /** One row: its header, then cards that scroll sideways and keep the focused one inside the margins. */
    private void buildRow(int mode, String label) {
        Context ctx = getContext();
        LinearLayout section = new LinearLayout(ctx);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setClipChildren(false);
        section.setClipToPadding(false);
        TextView header = Tv.text(ctx, Tv.Type.HEADER);
        header.setText(label);
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        headerParams.topMargin = dp(Tv.SECTION);
        section.addView(header, headerParams);
        HorizontalScrollView scroll =
                new HorizontalScrollView(ctx) {
                    @Override
                    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                        Rect padded = new Rect(rect);
                        int room = dp(HOME_INSET_DP);
                        padded.left -= room;
                        padded.right += room;
                        return super.computeScrollDeltaToGetChildRectOnScreen(padded);
                    }
                };
        scroll.setFocusable(false);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout row = new LinearLayout(ctx);
        // The row runs to the screen's left edge, so a focused first card can grow without being cut, and cards
        // scrolled past show at the edge as in the Apple TV app. Faces still start at the inset.
        row.setPadding(dp(HOME_INSET_DP - RING_DP), dp(RING_DP), dp(HOME_INSET_DP), 0);
        row.setClipToPadding(false);
        row.setClipChildren(false);
        scroll.addView(row);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        scrollParams.topMargin = dp(4);
        scrollParams.leftMargin = -dp(HOME_INSET_DP);
        section.addView(scroll, scrollParams);
        section.setVisibility(GONE);
        stack.addView(section, new LinearLayout.LayoutParams(MATCH, WRAP));
        sections[mode] = section;
        rows[mode] = row;
    }

    private boolean hasRow(int mode) {
        switch (mode) {
            case 1: return !resume.isEmpty();
            case 2: return !watchLater().isEmpty();
            case 3: return !theatres.isEmpty();
            case 4: return !comingSoon.isEmpty();
            default: return false;
        }
    }

    private int nextRow(int after) {
        for (int m = after + 1; m <= ROW_COUNT; m++) if (hasRow(m)) return m;
        return 0;
    }

    private int prevRow(int before) {
        for (int m = before - 1; m >= 1; m--) if (hasRow(m)) return m;
        return 0;
    }

    void setTheatres(List<Discovery.Pick> list) {
        theatres = list == null ? java.util.Collections.emptyList() : new ArrayList<>(list);
        stamp++;
        renderFeature();
    }

    void setComingSoon(List<Discovery.Pick> list) {
        comingSoon = list == null ? java.util.Collections.emptyList() : new ArrayList<>(list);
        stamp++;
        renderFeature();
    }

    void setEdition(List<Discovery.Pick> next) {
        edition = next;
        updatePicks();
    }

    private void updatePicks() {
        Discovery.Pick previous = current();
        List<Discovery.Pick> next = new ArrayList<>();
        for (Discovery.Pick p : edition) if (available.contains(p.service.pkg)) next.add(p);
        pick = 0;
        if (previous != null && !next.isEmpty() && available.contains(previous.service.pkg)) {
            int found = indexOf(next, previous.key);
            if (found >= 0) pick = found;
            else if (browsing && fromList == null) next.add(0, previous);
        }
        picks = next;
        if (browsing && current() == null) focusTile();
        renderFeature();
    }

    private static int indexOf(List<Discovery.Pick> list, String key) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).key.equals(key)) return i;
        return -1;
    }

    void setApps(Map<String, AppsRepo.App> apps, List<String> order, java.util.Set<String> hidden) {
        available.clear();
        available.addAll(apps.keySet());
        available.removeAll(hidden);
        boolean refocus = dock.hasFocus();
        String restore = selected;
        dock.removeAllViews();
        tiles.clear();
        int faceWidth =
                Math.max(1, dp(Tv.faceWidth(getResources().getConfiguration().screenWidthDp, VISIBLE_TILES)));
        // Search leads the row, as on Google TV and in the Apple TV app; focus still starts on the first app.
        android.graphics.drawable.Drawable glass = getContext().getDrawable(R.drawable.ic_search).mutate();
        glass.setTint(0xFFFFFFFF);
        int searchIndex = tiles.size();
        FrameLayout searchTile =
                Tiles.utility(
                        getContext(),
                        glass,
                        "Search",
                        faceWidth,
                        (v, has) -> {
                            if (has) select(SEARCH, searchIndex);
                        },
                        true);
        searchTile.setOnClickListener(v -> owner.openSearch());
        addTile(searchTile, SEARCH, faceWidth);
        for (String pkg : order) {
            AppsRepo.App app = apps.get(pkg);
            if (app == null) continue;
            int index = tiles.size();
            FrameLayout tile =
                    Tiles.app(
                            getContext(),
                            app,
                            faceWidth,
                            (v, has) -> {
                                if (has) select(app.pkg, index);
                            });
            tile.setOnClickListener(v -> owner.openApp(app));
            tile.setOnLongClickListener(
                    v -> {
                        v.setPressed(false);
                        owner.showAppMenu(v, app.pkg);
                        return true;
                    });
            addTile(tile, pkg, faceWidth);
        }
        android.graphics.drawable.Drawable grid = getContext().getDrawable(R.drawable.ic_apps).mutate();
        grid.setTint(0xFFFFFFFF);
        int index = tiles.size();
        FrameLayout ring =
                Tiles.utility(
                        getContext(),
                        grid,
                        "All Apps",
                        faceWidth,
                        (v, has) -> {
                            if (has) select("all", index);
                        });
        ring.setOnClickListener(v -> owner.openApps());
        addTile(ring, "all", faceWidth);
        if (moving != null && dock.findViewWithTag(moving) != null) {
            selected = moving;
            FrameLayout tile = (FrameLayout) dock.findViewWithTag(moving);
            Tiles.setMoving(tile, true);
            tile.requestFocus();
            updatePicks();
            return;
        }
        moving = null;
        selected =
                restore != null && dock.findViewWithTag(restore) != null
                        ? restore
                        : firstApp();
        if (refocus || (isShown() && !browsing && shelfMode == 0)) focusTile();
        updatePicks();
    }

    private void addTile(View tile, String key, int faceWidth) {
        int index = tiles.size();
        tile.setTag(key);
        tile.setOnKeyListener(
                (v, k, e) -> {
                    if (k == KeyEvent.KEYCODE_DPAD_UP) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN && current() != null) {
                            browse();
                        }
                        return true;
                    }
                    if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN) openShelf();
                        return true;
                    }
                    if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        int next = index + (k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                        if (e.getAction() == KeyEvent.ACTION_DOWN
                                && next >= 0
                                && next < tiles.size()) tiles.get(next).requestFocus();
                        return true;
                    }
                    return false;
                });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.leftMargin = index == 0 ? 0 : dp(GAP_DP - 2 * RING_DP);
        dock.addView(tile, lp);
        tiles.add(tile);
    }

    /** The app row, for animating its tiles into new places. */
    LinearLayout dock() {
        return dock;
    }

    /** Puts the Home tile for {@code pkg} into move mode, or ends move mode when null. */
    void setMoving(String pkg) {
        String was = moving;
        moving = pkg;
        if (was != null && dock.findViewWithTag(was) != null)
            Tiles.setMoving((FrameLayout) dock.findViewWithTag(was), false);
        if (pkg != null && dock.findViewWithTag(pkg) != null) {
            FrameLayout tile = (FrameLayout) dock.findViewWithTag(pkg);
            selected = pkg;
            tile.requestFocus();
            Tiles.setMoving(tile, true);
        }
    }

    /** The package of the focused Home tile, or null. */
    String focusedApp() {
        View f = dock.getFocusedChild();
        return f != null && f.getTag() instanceof String && !"all".equals(f.getTag()) && !SEARCH.equals(f.getTag())
                ? (String) f.getTag() : null;
    }

    /** Where focus starts: the first app, not the Search tile before it. */
    private String firstApp() {
        for (View t : tiles) if (!SEARCH.equals(t.getTag())) return (String) t.getTag();
        return (String) tiles.get(0).getTag();
    }

    /** The Home row's Search tile. */
    static final String SEARCH = "couch:search";

    /** Focuses the Search tile, for Back from Search. */
    void focusSearchTile() {
        selected = SEARCH;
        focusTile();
    }

    /** This week's picks on our installed apps, in slideshow order. */
    List<Discovery.Pick> picks() {
        List<Discovery.Pick> out = new ArrayList<>();
        for (Discovery.Pick p : edition == null ? new ArrayList<Discovery.Pick>() : edition)
            if (p.service != null && available.contains(p.service.pkg)) out.add(p);
        return out;
    }

    void focusTile() {
        browsing = false;
        fromList = null;
        shelfMode = 0;
        renderFeature();
        View tile = dock.findViewWithTag(selected);
        if (tile != null) tile.requestFocus();
    }

    private void select(String pkg, int index) {
        selected = pkg;
        firstVisible = Math.min(firstVisible, Math.max(0, tiles.size() - VISIBLE_TILES));
        firstVisible = Math.max(index - VISIBLE_TILES + 1, Math.min(index, firstVisible));
        scrollToWindow(true);
        renderFeature();
    }

    private void scrollToWindow(boolean animate) {
        if (firstVisible < 0 || firstVisible >= tiles.size()) return;
        int x = tiles.get(firstVisible).getLeft() - dock.getPaddingLeft();
        if (animate && !dock.isLayoutRequested()) dockScroll.smoothScrollTo(x, 0);
        else dockScroll.scrollTo(x, 0);
    }

    private Discovery.Pick current() {
        return fromList != null ? fromList : picks.isEmpty() ? null : picks.get(pick);
    }

    boolean viewing(Discovery.Pick p) {
        return browsing && current() != null && current().key.equals(p.key) && isShown();
    }

    private void browse() {
        browsing = true;
        renderFeature();
        dots.requestFocus();
    }

    boolean backToApps() {
        if (!browsing && shelfMode == 0) return false;
        focusTile();
        return true;
    }

    private void step(int direction) {
        if (picks.isEmpty()) return;
        fromList = null;
        pick = Math.floorMod(pick + direction, picks.size());
        lastStep = direction;
        renderFeature();
    }

    void setRunning(boolean active) {
        running = active;
        scheduleSlide();
    }

    @Override
    protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (dots != null) scheduleSlide();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(rotate);
        super.onDetachedFromWindow();
    }

    private void scheduleSlide() {
        rotationGeneration++;
        removeCallbacks(rotate);
        if (running
                && isShown()
                && !browsing
                && shelfMode == 0
                && picks.size() > 1
                && android.animation.ValueAnimator.areAnimatorsEnabled()) postDelayed(rotate, 9000);
    }

    private void renderFeature() {
        if (sections[ROW_COUNT] == null) return;
        Discovery.Pick movie = current();
        showDetails(browsing && movie != null);
        dots.setVisibility(movie != null && shelfMode == 0 ? VISIBLE : GONE);
        for (int m = 1; m <= ROW_COUNT; m++) {
            boolean has = hasRow(m);
            sections[m].setVisibility(has ? VISIBLE : GONE);
            if (has) fillCards(m);
            // Only the row being browsed takes focus; Up and Down between rows are handled by the cards.
            sections[m].setDescendantFocusability(
                    shelfMode == m ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        }
        settle(true);
        if (movie == null) {
            artId = "";
            art.animate().cancel();
            previousArt.setImageDrawable(null);
            art.setImageDrawable(null);
            removeCallbacks(rotate);
            return;
        }
        String id = movie.key + movie.art;
        if (!id.equals(artId)) {
            artId = id;
            if (!movie.art.isEmpty()) {
                loadArt(
                        movie,
                        bitmap -> {
                            if (!id.equals(artId)) return;
                            art.animate().cancel();
                            art.setAlpha(1f);
                            previousArt.setImageDrawable(null);
                            if (bitmap == null) return;
                            previousArt.setImageDrawable(art.getDrawable());
                            art.setImageBitmap(bitmap);
                            if (previousArt.getDrawable() != null
                                    && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                                art.setAlpha(0f);
                                art.animate()
                                        .alpha(1f)
                                        .setDuration(browsing ? Tv.SLOW : Tv.CALM)
                                        .withEndAction(() -> previousArt.setImageDrawable(null))
                                        .start();
                            } else previousArt.setImageDrawable(null);
                            preloadNext();
                        });
            }
        }
        if (detailsOn && !boundKey.isEmpty() && !boundKey.equals(movie.key) && Tv.motion()) {
            // Browsing: the old title slips away the way the viewer is going, the new one slides in after it.
            int dir = lastStep >= 0 ? 1 : -1;
            details.animate().cancel();
            details.animate().alpha(0f).translationX(-dir * dp(14)).setDuration(90).setInterpolator(Tv.EXIT)
                    .withLayer().withEndAction(() -> {
                        Discovery.Pick now = current();
                        if (now == null) return;
                        bindDetails(now);
                        details.setTranslationX(dir * dp(14));
                        details.animate().alpha(1f).translationX(0f).setDuration(200)
                                .setInterpolator(Tv.ENTER).withLayer().start();
                    }).start();
        } else {
            bindDetails(movie);
        }
        dots.setContentDescription(movie.title + ". Left or right to browse, up for actions.");
        drawDots();
        scheduleSlide();
    }

    private void bindDetails(Discovery.Pick movie) {
        boundKey = movie.key;
        title.setText(movie.title);
        showLogo(movie);
        String note = !movie.reel.isEmpty() ? "From a Reel you saved"
                : movie.isClip() ? "From a clip you saved" : movie.badge(java.time.LocalDate.now());
        badge.setText(note);
        badge.setVisibility(note.isEmpty() ? GONE : VISIBLE);
        genres.setText(movie.kindAndGenres());
        rating.setText(movie.rating);
        rating.setVisibility(movie.rating.isEmpty() ? GONE : VISIBLE);
        serviceMark.setVisibility(movie.service == null ? GONE : VISIBLE);
        if (movie.service != null) {
            serviceMark.setImageResource(movie.service.icon);
            serviceMark.setContentDescription(movie.service.label);
        }
        overview.setText(Discovery.logline(movie.description));
        overview.setVisibility(movie.description.isEmpty() ? GONE : VISIBLE);
        open.setContentDescription(movie.service == null ? watchLabel(movie) + ": " + movie.title
                : "Open " + movie.title + " in " + movie.service.label);
        if (watchLabel != null) watchLabel.setText(watchLabel(movie));
        // Titles from a saved clip are already in Watch Later; their extras live under More.
        save.setVisibility(movie.isClip() ? GONE : VISIBLE);
        more.setVisibility(movie.isClip() ? VISIBLE : GONE);
        // Featured hero titles open Pick Tonight on Select, so only titles brought in from Search show a Trailer button.
        trailer.setVisibility(fromList != null && !movie.trailer.isEmpty() ? VISIBLE : GONE);
        boolean bookmarked = indexOf(saved, movie.key) >= 0;
        saveIcon.setImageResource(
                bookmarked ? R.drawable.ic_bookmark_saved : R.drawable.ic_bookmark);
        save.setContentDescription(bookmarked ? "Remove from saved" : "Save to list");
    }

    /** The primary button: Watch on one of our apps, or a search for where to rent, buy or stream it. */
    static String watchLabel(Discovery.Pick movie) {
        return movie.service != null ? "Watch" : movie.rent ? "Rent or Buy" : "Where to Watch";
    }

    /** The hero text rises in when the viewer starts browsing, and fades when they leave. */
    private void showDetails(boolean on) {
        if (on == detailsOn) return;
        detailsOn = on;
        if (on) {
            details.setTranslationX(0f);
            Tv.enter(details, 14, 280);
            Tv.enter(textShade, 0, 360);
        } else {
            Tv.leave(details, Tv.QUICK);
            Tv.leave(textShade, 200);
        }
    }

    private void loadArt(
            Discovery.Pick p, java.util.function.Consumer<android.graphics.Bitmap> callback) {
        int width = getResources().getDisplayMetrics().widthPixels;
        ImageLoader.shared(getContext())
                .fetch(
                        p.art,
                        width,
                        bitmap -> {
                            if (bitmap != null) callback.accept(bitmap);
                            else
                                ImageLoader.shared(getContext())
                                        .fetch(
                                                p.art.replace("/original/", "/w1280/"),
                                                width,
                                                callback);
                        });
    }

    /** Title treatment when TMDB has one; the bold title otherwise. */
    private void showLogo(Discovery.Pick movie) {
        if (movie.logo.isEmpty()) {
            logoId = "";
            titleLogo.setImageDrawable(null);
            titleLogo.setVisibility(GONE);
            title.setVisibility(VISIBLE);
            return;
        }
        if (movie.logo.equals(logoId)) return;
        logoId = movie.logo;
        titleLogo.setImageDrawable(null);
        titleLogo.setVisibility(VISIBLE);
        title.setVisibility(GONE);
        ImageLoader.shared(getContext())
                .fetch(
                        movie.logo,
                        dp(250),
                        bitmap -> {
                            if (!movie.logo.equals(logoId)) return;
                            if (bitmap == null) {
                                titleLogo.setVisibility(GONE);
                                title.setVisibility(VISIBLE);
                                return;
                            }
                            titleLogo.setImageBitmap(bitmap);
                            if (Tv.motion() && titleLogo.isShown()) {
                                titleLogo.setAlpha(0f);
                                titleLogo.animate().alpha(1f).setDuration(200).start();
                            }
                            // Dark wordmarks vanish over a dark scrim; render those in white.
                            titleLogo.setColorFilter(
                                    LogoInk.isDark(bitmap)
                                            ? new android.graphics.PorterDuffColorFilter(
                                                    0xFFFFFFFF,
                                                    android.graphics.PorterDuff.Mode.SRC_IN)
                                            : null);
                        });
    }

    private void preloadNext() {
        if (!running || !isShown() || picks.size() < 2) return;
        Discovery.Pick next = picks.get((pick + 1) % picks.size());
        if (next.art.isEmpty() || next.art.equals(preloadId)) return;
        preloadId = next.art;
        loadArt(next, bitmap -> {});
        if (!next.logo.isEmpty())
            ImageLoader.shared(getContext()).fetch(next.logo, dp(250), bitmap -> {});
    }

    private void drawDots() {
        dots.removeAllViews();
        int count = Math.min(5, picks.size());
        int start = Math.max(0, Math.min(pick - 2, picks.size() - count));
        dots.setBackground(pill(dots.hasFocus() ? 0xAE171C23 : 0x66171C23, dots.hasFocus()));
        dots.setPadding(dp(6), 0, dp(6), 0);
        for (int i = start; i < start + count; i++) {
            View dot = new View(getContext());
            dot.setBackground(pill(i == pick ? 0xFFFFFFFF : 0x99FFFFFF, false));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(dp(i == pick ? 13 : 5), dp(5));
            lp.setMargins(dp(2), 0, dp(2), 0);
            dots.addView(dot, lp);
        }
    }

    private GradientDrawable pill(int color, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(24));
        if (focused) bg.setStroke(dp(2), 0xFFFFFFFF);
        return bg;
    }

    /** Glass at rest; solid white with dark content when focused, like tvOS. */
    private FrameLayout actionButton(int icon, String label, Runnable click) {
        FrameLayout button = new FrameLayout(getContext());
        button.setFocusable(true);
        if (label != null) button.setContentDescription(label);
        ImageView glyph = new ImageView(getContext());
        glyph.setImageResource(icon);
        TextView name = null;
        if (label != null) {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER);
            row.setPadding(dp(18), 0, dp(22), 0);
            row.addView(glyph, new LinearLayout.LayoutParams(dp(13), dp(13)));
            name = Tv.text(getContext(), Tv.Type.BUTTON);
            name.setText(label);
            if (watchLabel == null) watchLabel = name;
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(WRAP, WRAP);
            nameParams.leftMargin = dp(7);
            row.addView(name, nameParams);
            button.addView(row, new LayoutParams(WRAP, MATCH, Gravity.CENTER));
        } else {
            button.addView(glyph, new LayoutParams(dp(16), dp(16), Gravity.CENTER));
        }
        Tv.FocusPaint paint = Tv.buttonPaint(button, glyph, name);
        paint.apply(0f);
        button.setOnFocusChangeListener((v, has) -> Tv.focus(button, has, paint));
        button.setOnClickListener(v -> click.run());
        button.setOnKeyListener(
                (v, k, e) -> {
                    if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN) dots.requestFocus();
                        return true;
                    }
                    if (k == KeyEvent.KEYCODE_DPAD_UP) return true;
                    return (k == KeyEvent.KEYCODE_DPAD_LEFT && v == open)
                            || (k == KeyEvent.KEYCODE_DPAD_RIGHT && v == lastAction());
                });
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(label != null ? WRAP : dp(Tv.BUTTON), dp(Tv.BUTTON));
        lp.rightMargin = dp(10);
        actions.addView(button, lp);
        return button;
    }

    /** The rightmost visible action, where Right stops. */
    private View lastAction() {
        for (int i = actions.getChildCount() - 1; i >= 0; i--)
            if (actions.getChildAt(i).getVisibility() == VISIBLE) return actions.getChildAt(i);
        return open;
    }

    private void toggleSave() {
        Discovery.Pick movie = current();
        int i = indexOf(saved, movie.key);
        Signals.log(getContext(), i < 0 ? "saved" : "removed", movie, "hero", null);
        if (i < 0) saved.add(0, movie);
        else saved.remove(i);
        Discovery.saveList(getContext(), saved);
        stamp++;
        renderFeature();
    }

    /** Titles can be saved or removed elsewhere too (Pick Tonight); pick up the stored lists when Home comes back. */
    void reloadSaved() {
        List<Discovery.Pick> stored = Discovery.stored(getContext(), "saved");
        List<Discovery.Pick> shown = Clips.cached(getContext());
        if (keys(stored).equals(keys(saved)) && keys(shown).equals(keys(clips))) return;
        saved = new ArrayList<>(stored);
        clips = new ArrayList<>(shown);
        stamp++;
        renderFeature();
    }

    private static List<String> keys(List<Discovery.Pick> list) {
        List<String> out = new ArrayList<>();
        for (Discovery.Pick p : list) out.add(p.key);
        return out;
    }

    void setClips(List<Discovery.Pick> list) {
        clips = new ArrayList<>(list);
        stamp++;
        renderFeature();
    }

    /** Watch Later: titles bookmarked on Home, then titles from saved clips (those to rent or buy last). */
    List<Discovery.Pick> watchLater() {
        List<Discovery.Pick> out = new ArrayList<>(saved);
        for (Discovery.Pick c : clips) if (indexOf(out, c.key) < 0) out.add(c);
        return out;
    }

    /** A title bookmarked on Home can also have a Reel in the imported feed. */
    String savedReel(Discovery.Pick pick) {
        if (!pick.reel.isEmpty()) return pick.reel;
        int index = indexOf(clips, pick.key);
        return index < 0 ? "" : clips.get(index).reel;
    }

    /** Takes a title off Watch Later: un-bookmarks it, or hides a clip title on this TV. */
    void removeFromWatchLater(Discovery.Pick p) {
        int at = indexOf(watchLater(), p.key);
        int i = indexOf(saved, p.key);
        if (i >= 0) {
            saved.remove(i);
            Discovery.saveList(getContext(), saved);
        }
        if (p.isClip()) {
            Clips.hide(getContext(), p.key);
            int c = indexOf(clips, p.key);
            if (c >= 0) clips.remove(c);
        }
        stamp++;
        boolean inHero = fromList != null && fromList.key.equals(p.key);
        if (inHero || watchLater().isEmpty()) {
            focusTile();
            return;
        }
        if (shelfMode == 2) {
            renderFeature();
            // The Pick Tonight card comes first, so a title's card is one further along.
            int next = Math.min(Math.max(at, 0) + 1, rows[2].getChildCount() - 1);
            if (next >= 0) rows[2].getChildAt(next).requestFocus();
        } else renderFeature();
    }

    /** After an entry leaves Continue Watching, lands on the card that took its place. */
    void focusResume(int index) {
        if (shelfMode != 1 || resume.isEmpty()) return;
        View target = rows[1].getChildAt(Math.max(0, Math.min(index, rows[1].getChildCount() - 1)));
        if (target != null) target.requestFocus();
    }

    /** Shows a title in the hero, as choosing its card does. */
    void showInHero(Discovery.Pick p) {
        shelfMode = 0;
        fromList = p;
        browse();
    }

    /** Shows a title chosen in Search, ready on Watch: it was chosen on purpose, so OK again opens it. */
    void showChosen(Discovery.Pick p) {
        showInHero(p);
        open.requestFocus();
    }

    void setWatchItems(List<WatchItem> items) {
        resume = new ArrayList<>(items);
        stamp++;
        if (shelfMode == 1) {
            if (items.isEmpty()) focusTile();
            else showShelf(1, null);
        }
        renderFeature();
    }

    private void openShelf() {
        int first = nextRow(0);
        if (first > 0) showShelf(first, null);
        // Nothing below the apps yet: Down stays put.
    }

    /**
     * Moves into a row. Coming from another row, focus lands on the card nearest the one left behind, as tvOS does;
     * from the apps, on the first card.
     */
    private void showShelf(int mode, View from) {
        shelfMode = mode;
        browsing = false;
        renderFeature();
        LinearLayout row = rows[mode];
        if (row.getChildCount() == 0) return;
        View target = row.getChildAt(0);
        if (from != null) {
            int[] at = new int[2];
            from.getLocationOnScreen(at);
            int x = at[0] + from.getWidth() / 2, best = Integer.MAX_VALUE;
            for (int i = 0; i < row.getChildCount(); i++) {
                View c = row.getChildAt(i);
                c.getLocationOnScreen(at);
                int gap = Math.abs(at[0] + c.getWidth() / 2 - x);
                if (gap < best) {
                    best = gap;
                    target = c;
                }
            }
        }
        target.requestFocus();
    }

    /** Rebuilds the row only when its contents change, not on every slide. */
    private void fillCards(int mode) {
        if (stamp == rowStamp[mode]) return;
        rowStamp[mode] = stamp;
        LinearLayout cards = rows[mode];
        cards.removeAllViews();
        if (mode == 1)
            for (WatchItem item : resume) {
                String detail = item.episodeLabel();
                if (item.type == WatchItem.TYPE_NEXT) detail += (detail.isEmpty() ? "" : " · ") + "Up next";
                else if (item.minutesLeft() > 0)
                    detail += (detail.isEmpty() ? "" : " · ") + item.minutesLeft() + "m left";
                View card = addCard(
                        cards,
                        item.title,
                        detail,
                        item.pkg,
                        item.posterUri,
                        item.progress(),
                        () -> owner.launchWatchItem(item));
                card.setOnLongClickListener(v -> {
                    v.setPressed(false);
                    owner.showWatchMenu(v, item);
                    return true;
                });
            }
        else if (mode == 2) {
            pickTonightCard(cards);
            for (Discovery.Pick item : watchLater()) {
                View card = addCard(
                        cards,
                        item.title,
                        item.service != null ? item.service.label : item.rent ? "Rent or buy" : "Not on your apps",
                        item.service == null ? null : item.service.pkg,
                        item.art,
                        0,
                        // Pick Tonight, on this title's trailer (or its artwork, without one), with the rest of Watch
                        // Later up next.
                        () -> owner.openPicker(item));
                card.setOnLongClickListener(v -> {
                    v.setPressed(false);
                    owner.showPickMenu(v, item, true);
                    return true;
                });
            }
        } else if (mode == 3) {
            java.time.LocalDate today = java.time.LocalDate.now();
            for (Discovery.Pick item : theatres) {
                addCard(
                        cards,
                        item.title,
                        item.theatreLabel(today),
                        item.service == null ? null : item.service.pkg,
                        item.art,
                        0,
                        () -> owner.openTheatresPicker(item));
            }
        } else if (mode == 4) {
            java.time.LocalDate today = java.time.LocalDate.now();
            for (Discovery.Pick item : comingSoon) {
                addCard(
                        cards,
                        item.title,
                        item.comingLabel(today),
                        item.service == null ? null : item.service.pkg,
                        item.art,
                        0,
                        () -> owner.openComingSoonPicker(item));
            }
        }
    }

    /** The first card in Watch Later opens Pick Tonight: one star on royal purple. Its name shows beneath on focus. */
    private void pickTonightCard(LinearLayout cards) {
        View ring = addCard(cards, "Pick Tonight", "Watch trailers", null, null, 0,
                () -> owner.openCouch(AppsPage.PICK));
        FrameLayout face = (FrameLayout) ((FrameLayout) ring).getChildAt(0);
        face.removeAllViews();
        face.setBackground(Tv.pickSurface(getContext()));
        ImageView star = new ImageView(getContext());
        star.setImageResource(R.drawable.ic_pick);
        face.addView(star, new LayoutParams(dp(36), dp(36), Gravity.CENTER));
    }

    /**
     * With a row open the stack rests on the bottom margin. Otherwise it slides down until only the
     * row's header and the top of its tiles show, so the page reads as continuing below.
     */
    private void settle(boolean animate) {
        // At rest the cut sits under the first row's header and the top of its cards. In a row, under the next
        // row's header, so the row being browsed sits low on the screen with the next one peeking below it.
        int peekMode = nextRow(shelfMode);
        View peek = peekMode > 0 ? sections[peekMode] : null;
        float target = 0;
        if (peek != null && peek.getVisibility() == VISIBLE && peek.getHeight() > 0) {
            View scroll = ((LinearLayout) peek).getChildAt(1);
            target = stack.getHeight() - (peek.getTop() + scroll.getTop() + dp(RING_DP + RING_DP + PEEK_DP));
        }
        if (Math.abs(target - stackTarget) < 1 && stack.getTranslationY() == target) return;
        stackTarget = target;
        stack.animate().cancel();
        if (animate && stack.isAttachedToWindow() && android.animation.ValueAnimator.areAnimatorsEnabled())
            stack.animate().translationY(target).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        else stack.setTranslationY(target);
    }

    /**
     * A card is artwork and progress only, as in the Apple TV app. Its title, service and time left
     * appear beneath it while it has focus; the space is reserved so the row never shifts.
     */
    /** @return the focusable part of the card */
    private View addCard(LinearLayout cards,
            String name, String detail, String pkg, String uri, float progress, Runnable click) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        Tiles.Ring ring = Tiles.ring(getContext());
        ring.lift = 1.08f;
        int w = Tv.faceWidth(getResources().getConfiguration().screenWidthDp, 4);
        RoundFrame face = new RoundFrame(getContext(), dp(14), 0xFF273443, 0, 0);
        ring.addView(face, new LayoutParams(dp(w), dp(w * 9 / 16)));
        if (uri != null && !uri.isEmpty()) {
            ImageView cover = new ImageView(getContext());
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(cover, new LayoutParams(MATCH, MATCH));
            // A card is a few hundred pixels wide: TMDB's 780-wide backdrop, not the original (several MB at 4K).
            ImageLoader.shared(getContext()).into(cover, uri.replace("/t/p/original/", "/t/p/w780/"), dp(w), null);
        } else {
            // No art: the title is the card.
            TextView fallback = Tv.text(getContext(), Tv.Type.CARD_TITLE);
            fallback.setText(name);
            fallback.setGravity(Gravity.CENTER);
            fallback.setPadding(dp(12), 0, dp(12), 0);
            fallback.setMaxLines(2);
            face.addView(fallback, new LayoutParams(MATCH, MATCH));
        }
        if (progress > 0) {
            View shade = new View(getContext());
            shade.setBackground(
                    new GradientDrawable(
                            GradientDrawable.Orientation.TOP_BOTTOM,
                            new int[] {0x00000000, 0x8C000000}));
            face.addView(shade, new LayoutParams(MATCH, dp(26), Gravity.BOTTOM));
            BarProgressView bar = new BarProgressView(getContext());
            bar.setProgress(progress);
            LayoutParams barParams = new LayoutParams(MATCH, dp(4), Gravity.BOTTOM);
            barParams.setMargins(dp(10), 0, dp(10), dp(9));
            face.addView(bar, barParams);
        }
        column.addView(ring, new LinearLayout.LayoutParams(WRAP, WRAP));

        LinearLayout caption = new LinearLayout(getContext());
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(RING_DP), dp(Tv.CAPTION_GAP), dp(RING_DP), 0);
        TextView nm = Tv.text(getContext(), Tv.Type.CARD_TITLE);
        nm.setText(name);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caption.addView(nm, new LinearLayout.LayoutParams(dp(w), WRAP));
        LinearLayout line = new LinearLayout(getContext());
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(5), 0, 0);
        ImageView mark = new ImageView(getContext());
        if (pkg != null) {
            Service service = Service.ofPackage(pkg);
            if (service != null) mark.setImageResource(service.icon);
            else mark.setImageDrawable(AppsRepo.iconOf(getContext(), pkg));
        } else {
            mark.setVisibility(GONE);
        }
        mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mark.setBackground(pill(0xE515171D, false));
        mark.setClipToOutline(true);
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(14), dp(14));
        markParams.rightMargin = dp(6);
        line.addView(mark, markParams);
        TextView d = Tv.text(getContext(), Tv.Type.DETAIL);
        d.setText(detail);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        line.addView(d);
        caption.addView(line);
        caption.setAlpha(0f);
        column.addView(caption, new LinearLayout.LayoutParams(MATCH, WRAP));

        ring.setContentDescription(detail.isEmpty() ? name : name + ", " + detail);
        ring.setOnFocusChangeListener(
                (v, has) -> {
                    Tiles.lift(ring, has);
                    if (caption.isAttachedToWindow())
                        caption.animate().alpha(has ? 1f : 0f).setDuration(160).start();
                    else caption.setAlpha(has ? 1f : 0f);
                });
        ring.setOnClickListener(v -> click.run());
        ring.setOnKeyListener(
                (v, k, e) -> {
                    if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN)
                        return false;
                    if (e.getAction() == KeyEvent.ACTION_DOWN) {
                        if (k == KeyEvent.KEYCODE_DPAD_UP) {
                            int prev = prevRow(shelfMode);
                            if (prev > 0) showShelf(prev, v);
                            else focusTile();
                        } else {
                            int next = nextRow(shelfMode);
                            if (next > 0) showShelf(next, v);
                        }
                    }
                    return true;
                });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.rightMargin = dp(GAP_DP - 2 * RING_DP);
        cards.addView(column, lp);
        return ring;
    }

    private TextView text(int size) {
        return text(size, R.font.inter_medium, 0xFFF7F6F3);
    }

    private TextView text(float size, int font, int color) {
        TextView t = new TextView(getContext());
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(color);
        t.setTypeface(getResources().getFont(font));
        t.setIncludeFontPadding(false);
        return t;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
