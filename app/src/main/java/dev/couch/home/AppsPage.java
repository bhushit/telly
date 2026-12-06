package dev.couch.home;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

/**
 * Every app, in three sections: On Home (in Home's order), More Apps (alphabetical, ending with Get More Apps) and
 * Couch's own screens. Hold OK on an app for its menu; Move rearranges On Home in place.
 */
final class AppsPage extends FrameLayout {
    private static final int COLUMNS = 6;
    static final String STORE = "couch:store", SETTINGS = "couch:settings", SEARCH = "couch:search-page",
            PICK = "couch:pick-tonight", HISTORY = "couch:watch-history";

    private final HomeScreen owner;
    private final ScrollView scroll;
    private final LinearLayout column;
    private final GridLayout homeGrid, libraryGrid, couchGrid;
    private final TextView homeEmpty;
    private final int face;
    private String moving;

    AppsPage(Context ctx, HomeScreen owner) {
        super(ctx);
        this.owner = owner;
        setBackground(Tv.pageBackground());
        face = Tv.dp(ctx, Tv.faceWidth(ctx.getResources().getConfiguration().screenWidthDp, COLUMNS));

        scroll =
                new ScrollView(ctx) {
                    // Keep the focused row clear of the screen edges, with room for its lift.
                    @Override
                    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                        Rect padded = new Rect(rect);
                        int room = Tv.dp(getContext(), 56);
                        padded.top -= room;
                        padded.bottom += room;
                        return super.computeScrollDeltaToGetChildRectOnScreen(padded);
                    }
                };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        scroll.setClipChildren(false);
        addView(scroll, new LayoutParams(-1, -1));
        // Rows scrolled off the top fade into the page instead of being cut by the screen edge.
        View fade = new View(ctx);
        fade.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xFF17252F, 0xCC17252F, 0x0017252F}));
        addView(fade, new LayoutParams(-1, Tv.dp(ctx, 40), Gravity.TOP));

        column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(Tv.dp(ctx, Tv.INSET), Tv.dp(ctx, Tv.PAGE_TOP), Tv.dp(ctx, Tv.INSET), Tv.dp(ctx, 48));
        scroll.addView(column, new ViewGroup.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setGravity(Gravity.BOTTOM);
        TextView title = Tv.text(ctx, Tv.Type.PAGE);
        title.setText("Apps");
        titleRow.addView(title);
        titleRow.addView(new Space(ctx), new LinearLayout.LayoutParams(0, 0, 1f));
        TextView hint = Tv.text(ctx, Tv.Type.LABEL);
        hint.setText("Hold OK on an app for options");
        titleRow.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        column.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        column.addView(header("On Home", 22));
        homeEmpty = Tv.text(ctx, Tv.Type.BODY);
        homeEmpty.setText("Nothing on Home yet. Hold OK on an app below and choose Add to Home.");
        column.addView(homeEmpty, gridParams(4));
        homeGrid = grid();
        column.addView(homeGrid, gridParams(12 - Tv.RING));
        column.addView(header("More Apps", 20));
        libraryGrid = grid();
        column.addView(libraryGrid, gridParams(12 - Tv.RING));
        column.addView(header("Telly", 20));
        couchGrid = grid();
        column.addView(couchGrid, gridParams(12 - Tv.RING));
        couchGrid.addView(utility(R.drawable.ic_search, "Search", SEARCH, 0), 0);
        couchGrid.addView(utility(R.drawable.ic_pick, "Pick Tonight", PICK, 1), 1);
        couchGrid.addView(utility(R.drawable.ic_history, "Watch History", HISTORY, 2), 2);
        couchGrid.addView(utility(R.drawable.ic_gear, "Settings", SETTINGS, 3), 3);
    }

    // ---------------------------------------------------------------- content

    void setApps(HomeApps apps) {
        String focused = focusedKey();
        int libraryIndex = focused == null ? -1 : indexOf(libraryGrid, focused);
        homeGrid.removeAllViews();
        for (String pkg : apps.shown()) {
            AppsRepo.App app = apps.app(pkg);
            if (app != null) homeGrid.addView(appTile(app, homeGrid.getChildCount()));
        }
        homeEmpty.setVisibility(homeGrid.getChildCount() == 0 ? VISIBLE : GONE);
        homeGrid.setVisibility(homeGrid.getChildCount() == 0 ? GONE : VISIBLE);
        libraryGrid.removeAllViews();
        for (AppsRepo.App app : apps.library()) libraryGrid.addView(appTile(app, libraryGrid.getChildCount()));
        Drawable store = AppsRepo.iconOf(getContext(), "com.android.vending");
        View get = Tiles.utility(getContext(), store, "Get More Apps", face, null);
        finishUtility(get, STORE, libraryGrid.getChildCount());
        libraryGrid.addView(get);

        if (moving != null) {
            View tile = homeGrid.findViewWithTag(moving);
            if (tile != null) {
                Tiles.setMoving((FrameLayout) tile, true);
                tile.requestFocus();
                return;
            }
            moving = null;
        }
        if (focused == null || !isShown()) return;
        View again = findViewWithTag(focused);
        if (libraryIndex >= 0 && (again == null || again.getParent() != libraryGrid)) {
            // The app went to Home: stay where it was in the list, so several can be added in a row.
            again = libraryGrid.getChildAt(Math.min(libraryIndex, libraryGrid.getChildCount() - 1));
        }
        if (again != null) again.requestFocus();
        else focusFirst();
    }

    void focusFirst() {
        scroll.scrollTo(0, 0);
        View first = homeGrid.getChildCount() > 0 ? homeGrid.getChildAt(0) : libraryGrid.getChildAt(0);
        if (first != null) first.requestFocus();
    }

    void focusKey(String key) {
        View v = findViewWithTag(key);
        if (v != null) v.requestFocus();
        else focusFirst();
    }

    /** Puts the On Home tile for {@code pkg} into move mode, or ends move mode when null. */
    void setMoving(String pkg) {
        String was = moving;
        moving = pkg;
        if (was != null) {
            View old = homeGrid.findViewWithTag(was);
            if (old != null) Tiles.setMoving((FrameLayout) old, false);
        }
        if (pkg != null) {
            View tile = homeGrid.findViewWithTag(pkg);
            if (tile != null) {
                tile.requestFocus();
                Tiles.setMoving((FrameLayout) tile, true);
            }
        }
    }

    GridLayout homeGrid() {
        return homeGrid;
    }

    GridLayout libraryGrid() {
        return libraryGrid;
    }

    /** Tiles per row, so Up and Down can move an app a whole row. */
    static int columns() {
        return COLUMNS;
    }

    // ---------------------------------------------------------------- parts

    private View appTile(AppsRepo.App app, int index) {
        FrameLayout tile =
                Tiles.app(getContext(), app, face, (v, has) -> {
                    if (has && v.getParent() == homeGrid && homeGrid.indexOfChild(v) < COLUMNS)
                        scroll.smoothScrollTo(0, 0);
                });
        tile.setOnClickListener(v -> owner.openApp(app));
        tile.setOnLongClickListener(
                v -> {
                    v.setPressed(false);
                    owner.showAppMenu(v, app.pkg);
                    return true;
                });
        tile.setLayoutParams(cell(index));
        return tile;
    }

    private View utility(int icon, String label, String key, int index) {
        Drawable d = getContext().getDrawable(icon).mutate();
        d.setTint(0xFFFFFFFF);
        View tile = Tiles.utility(getContext(), d, label, face, null);
        finishUtility(tile, key, index);
        return tile;
    }

    private void finishUtility(View tile, String key, int index) {
        tile.setTag(key);
        tile.setOnClickListener(v -> owner.openCouch(key));
        tile.setLayoutParams(cell(index));
    }

    private GridLayout.LayoutParams cell(int index) {
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        int gap = Tv.dp(getContext(), Tv.GAP - 2 * Tv.RING);
        lp.setMargins(0, 0, index % COLUMNS == COLUMNS - 1 ? 0 : gap, gap);
        return lp;
    }

    private GridLayout grid() {
        GridLayout g = new GridLayout(getContext());
        g.setColumnCount(COLUMNS);
        g.setClipChildren(false);
        g.setClipToPadding(false);
        return g;
    }

    private LinearLayout.LayoutParams gridParams(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Tv.dp(getContext(), topDp);
        lp.leftMargin = -Tv.dp(getContext(), Tv.RING);
        return lp;
    }

    private TextView header(String label, int topDp) {
        TextView t = Tv.text(getContext(), Tv.Type.HEADER);
        t.setText(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Tv.dp(getContext(), topDp);
        t.setLayoutParams(lp);
        return t;
    }

    private String focusedKey() {
        View f = findFocus();
        while (f != null && f != this && !(f.getTag() instanceof String)) {
            f = f.getParent() instanceof View ? (View) f.getParent() : null;
        }
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private static int indexOf(ViewGroup group, String key) {
        for (int i = 0; i < group.getChildCount(); i++) if (key.equals(group.getChildAt(i).getTag())) return i;
        return -1;
    }
}
