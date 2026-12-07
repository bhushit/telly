package dev.couch.home;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Watch History: what this TV has watched, a row per month, newest first (see DESIGN.md, "Watch History"). Each card
 * is a show or film that month, with its poster; OK opens the list of viewings behind it, where a wrong one can be
 * removed. Opened from Apps → Telly.
 */
public final class HistoryActivity extends Activity {
    private static final String TAG = "CouchHistoryPage";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final TimeZone tz = TimeZone.getDefault();

    private FrameLayout stage, root, sheet;
    private ScrollView scroll;
    private LinearLayout column, months;
    private TextView empty;
    private TvMenu menu;
    private TvMenu.Toast toast;
    /** Month blocks in order, for moving between rows. */
    private final List<LinearLayout> rows = new ArrayList<>();
    /** Poster views waiting for TMDB art, by lookup key. */
    private final Map<String, List<ImageView>> waitingArt = new HashMap<>();
    /** The card to focus after the page is rebuilt (after a removal). */
    private String refocus;
    /** Coming back from Search (a face in the panel): open this card's panel again once the page is built. */
    private boolean reopen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Back from Search, opened on a face in a card's panel: return to that card with its panel open.
        String back = getIntent().getStringExtra("open_card");
        if (back != null) {
            refocus = back + "@" + getIntent().getIntExtra("open_year", 0) + getIntent().getIntExtra("open_month", 0);
            reopen = true;
        }
        build();
        setContentView(stage);
        load();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (menu.isShowing()) menu.dismiss();
        else if (sheet != null) {
            if (!backToQuick()) closeSheet();
        } else super.onBackPressed();
    }

    private int dp(float v) {
        return Tv.dp(this, v);
    }

    // ---------------------------------------------------------------- the page

    private void build() {
        stage = new FrameLayout(this);
        root = new FrameLayout(this);
        root.setBackground(Tv.pageBackground());
        stage.addView(root, new FrameLayout.LayoutParams(-1, -1));

        scroll = new ScrollView(this) {
            // The page scrolls itself, a month at a time, as focus moves (see onCardFocus).
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                return 0;
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        // Rows scrolled off the top fade into the page, as on the Apps page.
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xFF17252F, 0xCC17252F, 0x0017252F}));
        root.addView(fade, new FrameLayout.LayoutParams(-1, dp(40), Gravity.TOP));

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        column.setPadding(0, dp(Tv.PAGE_TOP), 0, dp(Tv.SAFE_BOTTOM));
        scroll.addView(column, new ViewGroup.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.BOTTOM);
        titleRow.setPadding(dp(Tv.INSET), 0, dp(Tv.INSET), 0);
        TextView title = Tv.text(this, Tv.Type.PAGE);
        title.setText("Watch History");
        titleRow.addView(title);
        titleRow.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1f));
        TextView hint = Tv.text(this, Tv.Type.LABEL);
        hint.setText("Press OK for details");
        titleRow.addView(hint);
        column.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        empty = Tv.text(this, Tv.Type.BODY);
        empty.setText("Nothing yet. Shows, films and videos watched on this TV appear here a minute after they end.");
        empty.setVisibility(View.GONE);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-2, -2);
        ep.leftMargin = dp(Tv.INSET);
        ep.topMargin = dp(Tv.GAP);
        column.addView(empty, ep);

        months = new LinearLayout(this);
        months.setOrientation(LinearLayout.VERTICAL);
        months.setClipChildren(false);
        months.setClipToPadding(false);
        column.addView(months, new LinearLayout.LayoutParams(-1, -2));

        menu = new TvMenu(this);
        stage.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        toast = new TvMenu.Toast(this);
        stage.addView(toast, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Reads the history off the main thread, then lays out the months. */
    private void load() {
        io.execute(() -> {
            List<JSONObject> read = History.read(this);
            List<WatchShelf.Month> found = WatchShelf.build(read, tz);
            main.post(() -> {
                if (isDestroyed()) return;
                history = read;
                show(found);
            });
        });
    }

    private void show(List<WatchShelf.Month> found) {
        months.removeAllViews();
        rows.clear();
        waitingArt.clear();
        long now = System.currentTimeMillis();
        int thisYear = java.util.Calendar.getInstance(tz, Locale.US).get(java.util.Calendar.YEAR);
        empty.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
        View focus = null;
        for (WatchShelf.Month m : found) {
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            block.setClipChildren(false);
            block.setClipToPadding(false);

            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.BOTTOM);
            TextView name = Tv.text(this, Tv.Type.HEADER);
            name.setText(m.label(thisYear));
            head.addView(name);
            TextView total = Tv.text(this, Tv.Type.DETAIL);
            total.setText(m.playedMs > 0 ? "  ·  " + WatchShelf.duration(m.playedMs) : "");
            head.addView(total);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
            hp.leftMargin = dp(Tv.INSET);
            hp.topMargin = dp(Tv.SECTION + 10);
            // 12 dp to the faces: the cards' own padding and ring make up the rest.
            hp.bottomMargin = dp(12 - Tv.LIFT - Tv.RING);
            block.addView(head, hp);

            LinearLayout cards = new LinearLayout(this);
            cards.setClipChildren(false);
            cards.setClipToPadding(false);
            cards.setPadding(dp(Tv.INSET - Tv.RING), dp(Tv.LIFT), dp(Tv.INSET), dp(Tv.LIFT));
            if (m.playedMs > 0) cards.addView(monthCard(m, block, thisYear));
            for (WatchShelf.Card c : m.cards) {
                View card = card(c, block, now);
                cards.addView(card);
                if (refocus != null && refocus.equals(c.key + "@" + m.year + m.month)) {
                    focus = ringOf(card);
                    if (reopen) {
                        reopen = false;
                        View at = focus;
                        main.post(() -> openSheet(c, at, block));
                    }
                }
            }
            HorizontalScrollView h = new HorizontalScrollView(this) {
                // Keep the focused card inside the side margins, with a poster's width spare on the right for its
                // caption (which runs twice the poster's width) and the next poster peeking.
                @Override
                protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                    Rect padded = new Rect(rect);
                    padded.left -= dp(Tv.INSET);
                    padded.right += dp(Tv.INSET + Tv.POSTER);
                    return super.computeScrollDeltaToGetChildRectOnScreen(padded);
                }
            };
            h.setHorizontalScrollBarEnabled(false);
            h.setFocusable(false);
            h.setClipChildren(false);
            h.setClipToPadding(false);
            h.addView(cards);
            block.addView(h, new LinearLayout.LayoutParams(-1, -2));
            months.addView(block, new LinearLayout.LayoutParams(-1, -2));
            rows.add(cards);
        }
        refocus = null;
        if (focus == null && !rows.isEmpty() && rows.get(0).getChildCount() > 0) focus = ringOf(rows.get(0).getChildAt(0));
        if (focus != null) focus.requestFocus();
        findArt();
    }

    // ---------------------------------------------------------------- cards

    /**
     * A poster, artwork only, as in Search; its name and what was watched show beneath it while focused, in space the
     * row reserves. YouTube and unnamed viewing show the app's own mark instead of a poster.
     */
    private View card(WatchShelf.Card c, LinearLayout block, long now) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        Tiles.Ring ring = Tiles.ring(this);
        ring.lift = 1.08f;
        RoundFrame face = new RoundFrame(this, dp(Tv.CORNER), 0xFF273443, 0, 0);
        ring.addView(face, new FrameLayout.LayoutParams(dp(Tv.POSTER), dp(Tv.POSTER * 3 / 2)));
        boolean titled = WatchShelf.SHOW.equals(c.kind) || WatchShelf.FILM.equals(c.kind)
                || WatchShelf.MARKED.equals(c.kind);
        if (titled) {
            TextView fallback = Tv.text(this, Tv.Type.CARD_TITLE);
            fallback.setText(c.title);
            fallback.setGravity(Gravity.CENTER);
            fallback.setPadding(dp(10), 0, dp(10), 0);
            fallback.setMaxLines(4);
            face.addView(fallback, new FrameLayout.LayoutParams(-1, -1));
            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(cover, new FrameLayout.LayoutParams(-1, -1));
            waitingArt.computeIfAbsent(artKey(c), k -> new ArrayList<>()).add(cover);
            cover.setTag(R.id.history_art, c.art);
        } else {
            brand(face, c.pkg);
        }
        if (c.progress >= 0) {
            // Left partway: the inset bar over a short shade, as on Continue Watching cards.
            View shade = new View(this);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[] {0x99000000, 0x00000000}));
            face.addView(shade, new FrameLayout.LayoutParams(-1, dp(28), Gravity.BOTTOM));
            BarProgressView bar = new BarProgressView(this);
            bar.setProgress(c.progress);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM);
            bp.setMargins(dp(10), 0, dp(10), dp(10));
            face.addView(bar, bp);
        }
        col.addView(ring, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(Tv.RING), dp(Tv.CAPTION_GAP), 0, 0);
        TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
        name.setText(c.title);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(name, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(5), 0, 0);
        Drawable markIcon = markOf(c.pkg);
        if (markIcon != null) {
            ImageView mark = new ImageView(this);
            mark.setImageDrawable(markIcon);
            mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable round = new GradientDrawable();
            round.setCornerRadius(dp(7));
            round.setColor(0xE515171D);
            mark.setBackground(round);
            mark.setClipToOutline(true);
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(14), dp(14));
            mp.rightMargin = dp(6);
            line.addView(mark, mp);
        }
        TextView detail = Tv.text(this, Tv.Type.DETAIL);
        String what = WatchShelf.caption(c, tz, now);
        detail.setText(what);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(detail);
        caption.addView(line);
        caption.setAlpha(0f);
        // Twice the poster's width, measured as the poster's, so the next card keeps its place.
        int wide = 2 * Tv.POSTER;
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(wide), -2);
        cp.rightMargin = -dp(wide - Tv.POSTER - 2 * Tv.RING);
        col.addView(caption, cp);

        ring.setContentDescription(c.title + ", " + what);
        ring.setOnFocusChangeListener((v, has) -> {
            Tiles.lift(ring, has);
            if (has) {
                onCardFocus(block);
                // The row has already scrolled the card into place; stop the caption at the right margin.
                int[] at = new int[2];
                ring.getLocationOnScreen(at);
                int room = getResources().getDisplayMetrics().widthPixels - dp(Tv.INSET) - at[0] - dp(Tv.RING);
                int max = Math.max(dp(Tv.POSTER), Math.min(dp(wide), room));
                name.setMaxWidth(max);
                detail.setMaxWidth(max - (markIcon != null ? dp(20) : 0));
            }
            if (caption.isAttachedToWindow() && Tv.motion())
                caption.animate().alpha(has ? 1f : 0f).setDuration(Tv.QUICK + 40).start();
            else caption.setAlpha(has ? 1f : 0f);
        });
        ring.setOnClickListener(v -> openSheet(c, ring, block));
        ring.setOnKeyListener(this::rowKey);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(Tv.GAP - 2 * Tv.RING);
        col.setLayoutParams(lp);
        col.setTag(c.key);
        return col;
    }

    /**
     * YouTube and unnamed viewing: the app's TV banner (the art its Home tile shows) across the card, on the banner's
     * own edge colour so banner and card read as one. An app without a banner gets its icon, larger, the same way.
     */
    private void brand(RoundFrame face, String pkg) {
        if (pkg == null) return;
        Drawable art = null;
        boolean banner = true;
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            art = ai.loadBanner(getPackageManager());
            if (art == null) art = getPackageManager().getApplicationBanner(pkg);
        } catch (Exception ignored) {
            // Uninstalled since: fall through to nothing.
        }
        if (art == null) {
            art = AppsRepo.iconOf(this, pkg);
            banner = false;
        }
        if (art == null) return;
        art = Tiles.copyOf(this, art);
        int top = edgeColor(art, true), bottom = edgeColor(art, false);
        // Above the banner, its top edge's colour; below it, its bottom edge's, so each side meets the banner
        // exactly. Recolour the face's rounded shape rather than replacing it, which would square the corners.
        if (face.getBackground() instanceof GradientDrawable)
            ((GradientDrawable) face.getBackground().mutate()).setColor(top);
        View lower = new View(this);
        lower.setBackgroundColor(bottom);
        face.addView(lower, new FrameLayout.LayoutParams(-1, dp(Tv.POSTER * 3 / 4), Gravity.BOTTOM));
        ImageView view = new ImageView(this);
        view.setImageDrawable(art);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int w = banner ? dp(Tv.POSTER) : dp(Tv.POSTER * 0.75f);
        int h = banner ? w * 9 / 16 : w;
        FrameLayout box = new FrameLayout(this);
        box.addView(view, new FrameLayout.LayoutParams(-1, -1));
        if (banner) {
            // Soften the banner's top and bottom edges into the card, hiding any thin rim the banner has.
            int fade = h / 6;
            View up = new View(this);
            up.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {top, top & 0x00FFFFFF}));
            box.addView(up, new FrameLayout.LayoutParams(-1, fade, Gravity.TOP));
            View down = new View(this);
            down.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[] {bottom, bottom & 0x00FFFFFF}));
            box.addView(down, new FrameLayout.LayoutParams(-1, fade, Gravity.BOTTOM));
        }
        face.addView(box, new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
    }

    /** The colour along the art's top or bottom edge, so the card above or below a banner continues it. */
    private static int edgeColor(Drawable art, boolean topEdge) {
        android.graphics.Bitmap small = android.graphics.Bitmap.createBitmap(32, 18,
                android.graphics.Bitmap.Config.ARGB_8888);
        Drawable copy = art.getConstantState() == null ? art : art.getConstantState().newDrawable().mutate();
        copy.setBounds(0, 0, 32, 18);
        copy.draw(new android.graphics.Canvas(small));
        long r = 0, g = 0, b = 0;
        int n = 0;
        int y = topEdge ? 0 : 17;
        {
            for (int x = 0; x < 32; x++) {
                int p = small.getPixel(x, y);
                if (android.graphics.Color.alpha(p) < 200) continue;
                r += android.graphics.Color.red(p);
                g += android.graphics.Color.green(p);
                b += android.graphics.Color.blue(p);
                n++;
            }
        }
        small.recycle();
        if (n == 0) return 0xFF273443;
        return android.graphics.Color.rgb((int) (r / n), (int) (g / n), (int) (b / n));
    }

    /**
     * The month's first card, The Telly Awards: a small curtained stage, opening the month's awards night
     * (MonthActivity). Like Pick Tonight's card on Home, it's a door rather than a title.
     */
    private View monthCard(WatchShelf.Month m, LinearLayout block, int thisYear) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        Tiles.Ring ring = Tiles.ring(this);
        ring.lift = 1.08f;
        // A little stage: the awards' curtain and valance, and the gold lettering.
        RoundFrame face = new RoundFrame(this, dp(Tv.CORNER), Curtain.BODY, 0, 0);
        face.addView(new Curtain(this, true, 22), new FrameLayout.LayoutParams(-1, -1));
        face.addView(new Curtain.Valance(this), new FrameLayout.LayoutParams(-1, dp(26), Gravity.TOP));
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        TextView the = Curtain.gold(this, "THE TELLY", 12, .12f);
        the.setPadding(0, 0, 0, dp(2));
        inner.addView(the);
        inner.addView(Curtain.gold(this, "AWARDS", 18, .1f));
        TextView month = Curtain.gold(this, new java.text.DateFormatSymbols(Locale.US).getMonths()[m.month]
                .toUpperCase(Locale.US), 10, .3f);
        month.setPadding(0, dp(8), 0, 0);
        inner.addView(month);
        face.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        ring.addView(face, new FrameLayout.LayoutParams(dp(Tv.POSTER), dp(Tv.POSTER * 3 / 2)));
        col.addView(ring, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(Tv.RING), dp(Tv.CAPTION_GAP), 0, 0);
        TextView name = Tv.text(this, Tv.Type.CARD_TITLE);
        name.setText("The Telly Awards");
        caption.addView(name);
        TextView detail = Tv.text(this, Tv.Type.DETAIL);
        detail.setText(m.label(thisYear) + " · " + WatchShelf.duration(m.playedMs));
        detail.setPadding(0, dp(5), 0, 0);
        caption.addView(detail);
        caption.setAlpha(0f);
        int wide = 2 * Tv.POSTER;
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(wide), -2);
        cp.rightMargin = -dp(wide - Tv.POSTER - 2 * Tv.RING);
        col.addView(caption, cp);

        ring.setContentDescription("The Telly Awards, " + m.label(thisYear));
        ring.setOnFocusChangeListener((v, has) -> {
            Tiles.lift(ring, has);
            if (has) onCardFocus(block);
            if (caption.isAttachedToWindow() && Tv.motion())
                caption.animate().alpha(has ? 1f : 0f).setDuration(Tv.QUICK + 40).start();
            else caption.setAlpha(has ? 1f : 0f);
        });
        ring.setOnClickListener(v -> startActivity(MonthActivity.intent(this, m.year, m.month)));
        ring.setOnKeyListener(this::rowKey);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(Tv.GAP - 2 * Tv.RING);
        col.setLayoutParams(lp);
        col.setTag("month");
        return col;
    }

    private static View ringOf(View card) {
        return ((ViewGroup) card).getChildAt(0);
    }

    /** The service's mark when it's one of ours, otherwise the app's icon. */
    private Drawable markOf(String pkg) {
        if (pkg == null) return null;
        Service s = Service.ofPackage(pkg);
        return s != null ? getDrawable(s.icon) : AppsRepo.iconOf(this, pkg);
    }

    /** The page scrolls a month at a time: the focused month's header sits at the top, the title above the first. */
    private void onCardFocus(LinearLayout block) {
        int index = months.indexOfChild(block);
        int y = index <= 0 ? 0 : block.getTop() + months.getTop() - dp(Tv.PAGE_TOP);
        if (Tv.motion()) scroll.smoothScrollTo(0, y);
        else scroll.scrollTo(0, y);
    }

    /** Up and Down go to the nearest card in the next month; the end of a row stops Right. */
    private boolean rowKey(View v, int k, KeyEvent e) {
        View card = (View) v.getParent();
        LinearLayout cards = (LinearLayout) card.getParent();
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) return cards.indexOfChild(card) == cards.getChildCount() - 1;
        if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int at = rows.indexOf(cards) + (k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
        if (at < 0 || at >= rows.size()) return true;
        LinearLayout next = rows.get(at);
        int x = centerX(v);
        View best = null;
        int gap = Integer.MAX_VALUE;
        for (int i = 0; i < next.getChildCount(); i++) {
            View r = ringOf(next.getChildAt(i));
            int d = Math.abs(centerX(r) - x);
            if (d < gap) {
                gap = d;
                best = r;
            }
        }
        if (best != null) best.requestFocus();
        return true;
    }

    private static int centerX(View v) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return at[0] + v.getWidth() / 2;
    }

    // ---------------------------------------------------------------- posters from TMDB

    private static String artKey(WatchShelf.Card c) {
        String type = WatchShelf.SHOW.equals(c.kind) ? "tv" : "multi";
        return type + "|" + c.title.trim().toLowerCase(Locale.ROOT);
    }

    /** Posters we've looked up, remembered so the page never asks twice ("" when TMDB had none). */
    private SharedPreferences art() {
        return getSharedPreferences("history_art", Context.MODE_PRIVATE);
    }

    private void findArt() {
        Map<String, List<ImageView>> todo = new HashMap<>(waitingArt);
        for (Map.Entry<String, List<ImageView>> e : todo.entrySet()) {
            String known = art().getString(e.getKey(), null);
            if (known != null) {
                paint(e.getValue(), known);
                continue;
            }
            io.execute(() -> {
                String url = lookUp(e.getKey());
                art().edit().putString(e.getKey(), url).apply();
                main.post(() -> {
                    if (!isDestroyed()) paint(e.getValue(), url);
                });
            });
        }
    }

    /** TMDB's poster for a title (the same match the side panel uses), or "" when it has none or can't be reached. */
    private static String lookUp(String key) {
        int bar = key.indexOf('|');
        TitleLookup.Match m = TitleLookup.match(key.substring(0, bar).equals("tv"), key.substring(bar + 1));
        return m == null ? "" : m.poster;
    }

    /** TMDB's poster, or else the art the app gave us, or the title stays typeset. */
    private void paint(List<ImageView> covers, String url) {
        for (ImageView cover : covers) {
            Object appArt = cover.getTag(R.id.history_art);
            String use = url != null && !url.isEmpty() ? url : appArt instanceof String ? (String) appArt : null;
            if (use != null && !use.isEmpty()) ImageLoader.shared(this).into(cover, use, dp(Tv.POSTER), null);
        }
    }

    // ---------------------------------------------------------------- the viewings behind a card

    /** One focusable row of the side panel, and the parts its focus repaints. */
    private static final class SheetRow {
        LinearLayout view;
        TextView name, detail;
        EpisodeDots dots;
        ImageView badge;
    }

    /** The open side panel: its card, the views TMDB fills in, and the viewings list behind its last row. */
    private final class Quick {
        WatchShelf.Card c;
        boolean show, film;
        java.util.TreeMap<Integer, java.util.TreeMap<Integer, Integer>> watched;
        TitleLookup.Details known;
        boolean asked;
        /** Every entry for this title, across all months: progress and what's next come from these, not one month's. */
        List<JSONObject> all;
        View likeRow, backPage;
        LinearLayout facesRow;
        /** The face that last had focus, for coming back up to the cast. */
        View lastFace;
        ImageView poster, mark;
        TextView title, meta, where, next, story;
        ReviewScoreLine scores;
        LinearLayout buttons, items, viewingsList, faces, seasonsList;
        TextView viewingsLabel;
        View anchor;
        SheetRow progress;
        TextView rateWords;
        ImageView rateUp, rateDown;
        TextView primaryLabel;

        ScrollView front, back;
    }

    /** Everything History holds, as last read, for a title's whole story across months. */
    private List<JSONObject> history = new ArrayList<>();

    /** Every entry for a card's title, newest first. */
    private List<JSONObject> allFor(WatchShelf.Card c) {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject e : history) if (c.key.equals(WatchShelf.cardKey(e))) out.add(e);
        out.sort((x, y) -> Long.compare(WatchShelf.when(y), WatchShelf.when(x)));
        return out;
    }

    private Quick quick;

    /**
     * A side panel at the right: a quick look at one show or film, to glance at and move on. Its poster, title and
     * facts, where it's on and where it came from; Resume and rating beside the poster; news, the story and the cast;
     * Progress (the latest season's episodes, opening every season and the viewings); More Like This. An app's card
     * just lists its viewings. Built to take more later, like a detailed rating.
     */
    private void openSheet(WatchShelf.Card c, View anchor, LinearLayout block) {
        if (sheet != null) return;
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        sheet = new FrameLayout(this);
        sheet.setBackgroundColor(Tv.SHEET_SCRIM);
        sheet.setClickable(true);
        Quick q = new Quick();
        quick = q;
        q.c = c;
        q.show = WatchShelf.SHOW.equals(c.kind);
        q.film = WatchShelf.FILM.equals(c.kind);
        q.all = allFor(c);
        q.watched = TitleFacts.watched(q.all);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        // Solid, so the page behind doesn't read through it.
        GradientDrawable pbg = new GradientDrawable();
        pbg.setCornerRadius(dp(18));
        pbg.setColor(Tv.SHEET_FILL);
        pbg.setStroke(Math.max(1, dp(.75f)), Tv.GLASS_EDGE);
        panel.setBackground(pbg);
        panel.setElevation(dp(16));
        panel.setPadding(dp(18), dp(18), dp(18), dp(14));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(Tv.SHEET), -1, Gravity.END);
        pp.setMargins(0, dp(Tv.SAFE_BOTTOM), dp(Tv.INSET), dp(Tv.SAFE_BOTTOM));
        sheet.addView(panel, pp);
        FrameLayout pages = new FrameLayout(this);
        panel.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));

        // The quick look.
        q.front = new ScrollView(this);
        q.front.setVerticalScrollBarEnabled(false);
        q.front.setFocusable(false);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        q.front.addView(body, new ViewGroup.LayoutParams(-1, -2));
        pages.addView(q.front, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(head);
        boolean art = q.show || q.film;
        if (art) {
            q.poster = new ImageView(this);
            q.poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable pb = new GradientDrawable();
            pb.setCornerRadius(dp(10));
            pb.setColor(Tv.GLASS);
            q.poster.setBackground(pb);
            q.poster.setClipToOutline(true);
            LinearLayout.LayoutParams posterAt = new LinearLayout.LayoutParams(dp(POSTER_W), dp(POSTER_W * 3 / 2));
            posterAt.rightMargin = dp(14);
            head.addView(q.poster, posterAt);
            // The poster the page already shows (TMDB's, or else the app's own art) until TMDB answers.
            String cached = art().getString(artKey(c), null);
            if (cached == null || cached.isEmpty()) cached = latestWatch(q.all) == null ? "" : latestWatch(q.all).optString("poster", "");
            if (!cached.isEmpty()) ImageLoader.shared(this).into(q.poster, cached, dp(POSTER_W), null);
        }
        LinearLayout facts = new LinearLayout(this);
        facts.setOrientation(LinearLayout.VERTICAL);
        head.addView(facts, new LinearLayout.LayoutParams(0, -2, 1f));
        q.title = Tv.text(this, Tv.Type.HEADER);
        q.title.setText(c.title);
        q.title.setMaxLines(2);
        q.title.setEllipsize(TextUtils.TruncateAt.END);
        facts.addView(q.title);
        q.meta = line(facts, Tv.Type.DETAIL, 4);
        if (art) {
            q.scores = new ReviewScoreLine(this);
            LinearLayout.LayoutParams scoresAt = new LinearLayout.LayoutParams(-2, -2);
            scoresAt.topMargin = dp(Tv.CAPTION_GAP);
            facts.addView(q.scores, scoresAt);
        }
        LinearLayout whereRow = new LinearLayout(this);
        whereRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams wa = new LinearLayout.LayoutParams(-1, -2);
        wa.topMargin = dp(8);
        facts.addView(whereRow, wa);
        q.mark = new ImageView(this);
        q.mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable mb = new GradientDrawable();
        mb.setCornerRadius(dp(4));
        mb.setColor(0xFF141A22);
        q.mark.setBackground(mb);
        q.mark.setClipToOutline(true);
        q.mark.setVisibility(View.GONE);
        LinearLayout.LayoutParams ma = new LinearLayout.LayoutParams(dp(16), dp(16));
        ma.rightMargin = dp(6);
        whereRow.addView(q.mark, ma);
        q.where = Tv.text(this, Tv.Type.DETAIL);
        q.where.setSingleLine(true);
        whereRow.addView(q.where);
        JSONObject latest = latestWatch(q.all);
        String app = latest == null ? "" : latest.optString("app", "");
        q.where.setText(app.isEmpty() ? "" : "Watched on " + app);
        // An app's card is named after the app already.
        if (!art) whereRow.setVisibility(View.GONE);
        String from = cameFrom(q.all);
        if (from != null) line(facts, Tv.Type.DETAIL, 4).setText(from);
        // Before TMDB answers: what we know ourselves.
        q.meta.setText(localMeta(c));
        if (!art) q.meta.setVisibility(View.GONE);

        // The buttons sit beside the poster, under the facts, in order of use: the main one, then rating the show.
        q.buttons = new LinearLayout(this);
        q.buttons.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ba = new LinearLayout.LayoutParams(-1, -2);
        ba.topMargin = dp(12);
        facts.addView(q.buttons, ba);
        LinearLayout first = new LinearLayout(this);
        first.setGravity(Gravity.CENTER_VERTICAL);
        q.buttons.addView(first, new LinearLayout.LayoutParams(-1, dp(Tv.BUTTON)));
        View primary = pill(first, R.drawable.ic_play, primaryWords(q, null), () -> watch(q));
        q.primaryLabel = (TextView) primary.getTag();
        if (art) {
            // Then rating the whole show (or film); seasons are rated on the progress page.
            LinearLayout second = new LinearLayout(this);
            second.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams sa = new LinearLayout.LayoutParams(-1, dp(Tv.BUTTON));
            sa.topMargin = dp(8);
            q.buttons.addView(second, sa);
            q.rateUp = thumb(q, second, Taste.LIKE);
            q.rateDown = thumb(q, second, Taste.DISLIKE);
            q.rateWords = Tv.text(this, Tv.Type.DETAIL);
            q.rateWords.setSingleLine(true);
            q.rateWords.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams rw = new LinearLayout.LayoutParams(0, -2, 1f);
            rw.leftMargin = dp(8);
            second.addView(q.rateWords, rw);
            paintRating(q);
        }

        q.next = line(body, Tv.Type.ROW, 14);
        q.next.setVisibility(View.GONE);
        q.story = line(body, Tv.Type.DETAIL, 10);
        q.story.setMaxLines(3);
        q.story.setSingleLine(false);
        q.story.setVisibility(View.GONE);
        // The cast as small faces in a row that scrolls; OK on one opens Search on their titles.
        HorizontalScrollView facesScroll = new HorizontalScrollView(this);
        facesScroll.setHorizontalScrollBarEnabled(false);
        facesScroll.setFocusable(false);
        facesScroll.setVisibility(View.GONE);
        q.faces = new LinearLayout(this);
        q.faces.setOrientation(LinearLayout.HORIZONTAL);
        facesScroll.addView(q.faces);
        LinearLayout.LayoutParams fa = new LinearLayout.LayoutParams(-1, -2);
        fa.topMargin = dp(12);
        body.addView(facesScroll, fa);
        q.facesRow = q.faces;

        q.items = new LinearLayout(this);
        q.items.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ia = new LinearLayout.LayoutParams(-1, -2);
        ia.topMargin = dp(12);
        body.addView(q.items, ia);
        q.anchor = anchor;
        if (art) {
            q.progress = progressRow(q, anchor);
            q.items.addView(q.progress.view);
            // More Like This is a deliberate step, so it's a row down here rather than a button up top.
            SheetRow like = sheetRow("More Like This", "Similar trailers in Pick Tonight", q.items);
            chevron(like);
            like.view.setOnClickListener(v -> {
                if (q.known != null && q.known.pick != null) startActivity(PickerActivity.like(this, q.known.pick.key));
                else toast.flash("Still looking it up…");
            });
            q.likeRow = like.view;
            q.items.addView(like.view);
            // Last: take the card off Watch History (it was wrong, or we'd rather not keep it). One viewing at a time
            // lives in the progress page's list.
            int n = c.entries.size();
            SheetRow gone = sheetRow("Remove from Watch History",
                    (n == 1 ? "1 viewing" : n + " viewings") + " in " + monthName(c), q.items);
            gone.view.setOnClickListener(v -> {
                List<TvMenu.Item> choices = new ArrayList<>();
                choices.add(new TvMenu.Item(n == 1 ? "Remove 1 viewing" : "Remove " + n + " viewings", () -> removeCard(c)));
                choices.add(new TvMenu.Item("Keep", () -> {}));
                menu.show(gone.view, c.title + " · " + monthName(c), choices, null);
            });
            q.items.addView(gone.view);
        } else {
            // An app's card: its viewings, right here.
            q.items.addView(sectionLabel("Viewings"));
            for (JSONObject e : c.entries) q.items.addView(viewing(e, c, q.items, anchor));
        }
        wireButtons(q);

        // Progress, one level down: every season (OK rates it or marks what we watched before Telly), then this
        // month's viewings. Its heading stays put while the seasons scroll.
        LinearLayout backPage = new LinearLayout(this);
        backPage.setOrientation(LinearLayout.VERTICAL);
        backPage.setVisibility(View.GONE);
        q.backPage = backPage;
        TextView vh = Tv.text(this, Tv.Type.HEADER);
        vh.setText(q.show ? c.title : "Viewings");
        vh.setSingleLine(true);
        vh.setEllipsize(TextUtils.TruncateAt.END);
        vh.setPadding(dp(10), 0, dp(10), dp(4));
        backPage.addView(vh);
        TextView vs = Tv.text(this, Tv.Type.DETAIL);
        vs.setText(q.show ? "Seasons and viewings" : c.title);
        vs.setPadding(dp(10), 0, dp(10), dp(10));
        backPage.addView(vs);
        q.back = new ScrollView(this);
        q.back.setVerticalScrollBarEnabled(false);
        q.back.setFocusable(false);
        backPage.addView(q.back, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout backBody = new LinearLayout(this);
        backBody.setOrientation(LinearLayout.VERTICAL);
        q.seasonsList = new LinearLayout(this);
        q.seasonsList.setOrientation(LinearLayout.VERTICAL);
        backBody.addView(q.seasonsList);
        q.viewingsLabel = sectionLabel("Viewings");
        backBody.addView(q.viewingsLabel);
        q.viewingsList = new LinearLayout(this);
        q.viewingsList.setOrientation(LinearLayout.VERTICAL);
        backBody.addView(q.viewingsList);
        q.back.addView(backBody, new ViewGroup.LayoutParams(-1, -2));
        pages.addView(backPage, new FrameLayout.LayoutParams(-1, -1));
        if (art) for (JSONObject e : c.entries) q.viewingsList.addView(viewing(e, c, q.viewingsList, anchor));

        stage.addView(sheet, stage.indexOfChild(menu), new FrameLayout.LayoutParams(-1, -1));
        if (Tv.motion()) {
            sheet.setAlpha(0f);
            sheet.animate().alpha(1f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
            panel.setTranslationX(dp(24));
            panel.animate().translationX(0).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
        }
        primary.requestFocus();
        sheet.setTag(anchor);
        if (art) learn(q);
    }

    private TextView sectionLabel(String text) {
        TextView t = Tv.text(this, Tv.Type.LABEL);
        t.setText(text);
        t.setPadding(dp(10), dp(16), dp(10), dp(4));
        return t;
    }

    /** The newest real viewing in a newest-first list (marks have no app or progress), or null. */
    private static JSONObject latestWatch(List<JSONObject> entries) {
        for (JSONObject e : entries) if ("watch".equals(e.optString("type"))) return e;
        return null;
    }

    /** The poster's width in the side panel. */
    private static final int POSTER_W = 110;

    private TextView line(LinearLayout parent, Tv.Type type, int topDp) {
        TextView t = Tv.text(this, type);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        parent.addView(t, lp);
        return t;
    }

    /** "TV show" or "Film" from our own viewings, until TMDB gives the year and genres; nothing when unsure. */
    private static String localMeta(WatchShelf.Card c) {
        if (WatchShelf.SHOW.equals(c.kind)) return "TV show";
        JSONObject latest = latestWatch(c.entries);
        if (WatchShelf.FILM.equals(c.kind) && latest != null && "movie".equals(latest.optString("kind"))) return "Film";
        return "";
    }

    /** The main button's words: pick up where we are, or just watch. */
    private static String primaryWords(Quick q, TitleFacts.Next next) {
        if (next != null && next.out && next.line.startsWith("Finish ")) return "Resume " + next.line.substring(7);
        if (next != null && next.out && next.line.startsWith("Next: ")) return "Play " + next.line.substring(6);
        if (!q.show && !q.film) {
            String app = latestWatch(q.all) == null ? "" : latestWatch(q.all).optString("app", "");
            return app.isEmpty() ? "Open" : "Open " + app;
        }
        return q.film && latestWatch(q.all) != null && !latestWatch(q.all).optBoolean("finished") ? "Resume" : "Watch";
    }

    /** A button in the panel's row: glass at rest, white when focused. Its label is its tag. */
    private View pill(LinearLayout row, int icon, String label, Runnable click) {
        FrameLayout b = new FrameLayout(this);
        b.setFocusable(true);
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        b.setContentDescription(label);
        LinearLayout inner = new LinearLayout(this);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(dp(14), 0, dp(16), 0);
        inner.addView(glyph, new LinearLayout.LayoutParams(dp(13), dp(13)));
        TextView name = Tv.text(this, Tv.Type.BUTTON);
        name.setText(label);
        name.setSingleLine(true);
        LinearLayout.LayoutParams na = new LinearLayout.LayoutParams(-2, -2);
        na.leftMargin = dp(7);
        inner.addView(name, na);
        b.addView(inner, new FrameLayout.LayoutParams(-2, -1, Gravity.CENTER));
        b.setTag(name);
        Tv.FocusPaint paint = Tv.buttonPaint(b, glyph, name);
        paint.apply(0f);
        b.setOnFocusChangeListener((v, has) -> Tv.focus(b, has, paint));
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(Tv.BUTTON));
        lp.rightMargin = dp(8);
        row.addView(b, lp);
        return b;
    }

    /**
     * The buttons' lines: Left and Right along a line (Left off its first closes the panel), Up and Down between the
     * lines, and Down from the last on to the rows below.
     */
    private void wireButtons(Quick q) {
        List<LinearLayout> lines = new ArrayList<>();
        for (int i = 0; i < q.buttons.getChildCount(); i++) lines.add((LinearLayout) q.buttons.getChildAt(i));
        for (int li = 0; li < lines.size(); li++) {
            LinearLayout line = lines.get(li);
            int index = li;
            for (int i = 0; i < line.getChildCount(); i++) {
                line.getChildAt(i).setOnKeyListener((v, k, ev) -> {
                    boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
                    List<View> shown = visible(line);
                    int at = shown.indexOf(v);
                    if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                        if (down) {
                            if (at <= 0) closeSheet();
                            else shown.get(at - 1).requestFocus();
                        }
                        return true;
                    }
                    if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (down && at < shown.size() - 1) shown.get(at + 1).requestFocus();
                        return true;
                    }
                    if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                        if (down) step(q, v, k == KeyEvent.KEYCODE_DPAD_DOWN);
                        return true;
                    }
                    return false;
                });
            }
        }
    }

    /**
     * Up and Down in the quick look, one line at a time, in reading order: the main button, the rating, the cast,
     * then each row. Explicit, so focus never jumps somewhere unexpected.
     */
    private void step(Quick q, View from, boolean downward) {
        List<View> lines = new ArrayList<>();
        for (int i = 0; i < q.buttons.getChildCount(); i++) lines.add(q.buttons.getChildAt(i));
        if (q.facesRow != null && q.facesRow.getChildCount() > 0 && ((View) q.facesRow.getParent()).getVisibility() == View.VISIBLE)
            lines.add(q.facesRow);
        for (int i = 0; i < q.items.getChildCount(); i++) {
            View row = q.items.getChildAt(i);
            if (row.isFocusable() && row.getVisibility() == View.VISIBLE) lines.add(row);
        }
        int at = -1;
        for (int i = 0; i < lines.size() && at < 0; i++) {
            View line = lines.get(i);
            if (line == from || (line instanceof ViewGroup && isInside(from, (ViewGroup) line))) at = i;
        }
        int to = at + (downward ? 1 : -1);
        if (at < 0 || to < 0 || to >= lines.size()) return;
        View target = lines.get(to);
        if (target == q.facesRow && q.lastFace != null && q.lastFace.getParent() == q.facesRow) q.lastFace.requestFocus();
        else if (target.isFocusable()) target.requestFocus();
        else if (target instanceof LinearLayout && !visible((LinearLayout) target).isEmpty())
            visible((LinearLayout) target).get(0).requestFocus();
    }

    private static boolean isInside(View v, ViewGroup group) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == group) return true;
        return false;
    }

    private static List<View> visible(LinearLayout line) {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < line.getChildCount(); i++)
            if (line.getChildAt(i).getVisibility() == View.VISIBLE) out.add(line.getChildAt(i));
        return out;
    }

    /** Opens the title in its app: the title's own page when TMDB has a link, else the app we watched it in. */
    private void watch(Quick q) {
        JSONObject latest = latestWatch(q.all);
        String pkg = latest == null ? "" : latest.optString("pkg", "");
        Discovery.Pick p = q.known == null ? null : q.known.pick;
        if (p != null && p.service != null && pkg.equals(p.service.pkg)) {
            History.launched(this, p, "watch_history");
            io.execute(() -> {
                String link = "";
                try {
                    link = Discovery.resolveLink(this, p);
                } catch (Exception e) {
                    Log.i(TAG, "Title link unavailable");
                }
                String found = link;
                main.post(() -> {
                    android.content.Intent target = found.isEmpty() ? null
                            : new android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(found)).setPackage(pkg);
                    if (target == null || target.resolveActivity(getPackageManager()) == null)
                        target = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
                    open(target, latest);
                });
            });
            return;
        }
        open(pkg.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(pkg), latest);
    }

    private void open(android.content.Intent target, JSONObject latest) {
        if (target == null) {
            toast.flash("Couldn't open " + (latest == null ? "it" : latest.optString("app", "the app")));
            return;
        }
        try {
            startActivity(target);
        } catch (RuntimeException e) {
            toast.flash("Couldn't open " + (latest == null ? "it" : latest.optString("app", "the app")));
        }
    }

    /** Where the latest viewing came from, when Telly opened it: "Picked in Pick Tonight". */
    private static String cameFrom(List<JSONObject> all) {
        JSONObject latest = latestWatch(all);
        String from = latest == null ? "" : latest.optString("from", "");
        if ("pick_tonight".equals(from)) return "Picked in Pick Tonight";
        if ("home".equals(from)) return "Opened from Home";
        if ("watch_history".equals(from)) return "Opened from Watch History";
        return null;
    }

    /** Asks TMDB about the title (shared with the page's posters, kept 12 hours), then fills the panel as answers come. */
    private void learn(Quick q) {
        TitleLookup.details(this, q.show, q.c.title, d -> fill(q, d));
    }

    /** Puts what TMDB said into the open panel: poster, facts, where it's on, buttons, what's next, story, cast, seasons. */
    private void fill(Quick q, TitleLookup.Details k) {
        if (quick != q || sheet == null || isDestroyed()) return;
        q.asked = true;
        q.known = k;
        // Nothing to match on TMDB: no More Like This to offer.
        if (k == null && q.likeRow != null) {
            if (q.likeRow.hasFocus()) q.progress.view.requestFocus();
            q.likeRow.setVisibility(View.GONE);
        }
        if (k != null && k.match.show && !q.show) q.film = false;
        if (k != null) {
            q.scores.show(ReviewScores.load(this, k.match.key, updated -> {
                if (quick == q && sheet != null && !isDestroyed()) q.scores.show(updated);
            }));
        }
        Discovery.Pick p = k == null ? null : k.pick;
        if (p != null) {
            if (!p.poster.isEmpty()) ImageLoader.shared(this).into(q.poster, p.poster, dp(POSTER_W), null);
            List<String> bits = new ArrayList<>();
            if (p.since.length() >= 4) bits.add(p.since.substring(0, 4));
            if (k.facts != null && !k.facts.seasons.isEmpty())
                bits.add(k.facts.seasons.size() + (k.facts.seasons.size() == 1 ? " season" : " seasons"));
            if (!p.genres.isEmpty()) bits.add(p.genres.split("·")[0].trim());
            if (!bits.isEmpty()) q.meta.setText(TextUtils.join(" · ", bits));
            // Where we watch it comes first (TMDB may list another of our apps first), then where else it's on.
            JSONObject last = latestWatch(q.all);
            Service ours = last == null ? null : Service.ofPackage(last.optString("pkg", ""));
            Service shown = ours != null ? ours : p.service;
            if (shown != null) {
                q.mark.setImageResource(shown.icon);
                q.mark.setVisibility(View.VISIBLE);
                boolean also = p.service != null && p.service != shown;
                q.where.setText("On " + shown.label + (also ? " · also on " + p.service.label : ""));
            } else if (p.rent) {
                q.where.setText("Rent or buy");
            }
            if (!p.description.isEmpty()) {
                q.story.setText(p.description);
                q.story.setVisibility(View.VISIBLE);
            }
        }
        if (k != null && k.castDone && !k.people.isEmpty() && q.faces.getChildCount() == 0) showFaces(q, k.people);
        updateProgress(q);
        showNext(q);
        paintRating(q);
        // The progress page, if it's open, gets the seasons' facts too, keeping its place.
        if (q.backPage.getVisibility() == View.VISIBLE) buildSeasons(q, focusedSeason(q));
    }

    /** The season whose line has focus on the progress page, or -1. */
    private static int focusedSeason(Quick q) {
        List<Integer> seasons = allSeasons(q);
        for (int i = 0; i < q.seasonsList.getChildCount() && i < seasons.size(); i++)
            if (q.seasonsList.getChildAt(i).hasFocus()) return seasons.get(i);
        return -1;
    }

    /** The main button's words and the news line, from what we've watched (or marked) and TMDB's seasons. */
    private void showNext(Quick q) {
        if (!q.show) return;
        JSONObject latest = latestWatch(q.all);
        TitleFacts f = q.known == null ? null : q.known.facts;
        TitleFacts.Next next = TitleFacts.next(f, q.watched, latest == null ? "" : latest.optString("app", ""),
                System.currentTimeMillis());
        q.primaryLabel.setText(primaryWords(q, next));
        // The button already says "Resume S1 E3"; the line adds only news (a season out, one coming, the end).
        boolean news = next != null && !(next.out && !next.detail.startsWith("Season"));
        q.next.setVisibility(news ? View.VISIBLE : View.GONE);
        if (news) q.next.setText(next.out ? next.detail.replace(" · ", " on ") : next.line);
    }

    // ---------------------------------------------------------------- progress: seasons and marks

    /** Every season TMDB knows (else the ones we watched), in order. */
    private static List<Integer> allSeasons(Quick q) {
        java.util.TreeSet<Integer> out = new java.util.TreeSet<>(q.watched.keySet());
        if (q.known != null && q.known.facts != null) out.addAll(q.known.facts.seasons.keySet());
        out.remove(0);
        return new ArrayList<>(out);
    }

    /** Every episode of the season that's out is watched (or marked). */
    private boolean allWatched(Quick q, int season) {
        TitleFacts f = q.known == null ? null : q.known.facts;
        int[] states = TitleFacts.states(f, q.watched, season);
        if (states.length == 0) return TitleFacts.whole(q.watched, season);
        int out = TitleFacts.outSoFar(f, season, states.length);
        for (int i = 0; i < out; i++) if (states[i] != TitleFacts.DONE) return false;
        return out > 0;
    }

    /** Whether any of the season is out yet (an announced season can't be marked as watched). */
    private static boolean isOut(Quick q, int season) {
        TitleFacts f = q.known == null ? null : q.known.facts;
        return TitleFacts.outSoFar(f, season, 1) > 0;
    }

    /** The progress page's season lines, rebuilt after a mark; focus returns to {@code focus} if given. */
    private void buildSeasons(Quick q, int focus) {
        q.seasonsList.removeAllViews();
        if (!q.show) return;
        TitleFacts f = q.known == null ? null : q.known.facts;
        for (int season : allSeasons(q)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            GradientDrawable bg = Tv.rowSurface(this, false, 0x00000000);
            row.setBackground(bg);
            // Left: the season and when it aired and how long it is. Right: our rating, then a check when it's
            // watched or "1 of 7" when we're partway. No bars or dots: a long show is mostly whole seasons.
            LinearLayout words = new LinearLayout(this);
            words.setOrientation(LinearLayout.VERTICAL);
            row.addView(words, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView name = Tv.text(this, Tv.Type.ROW);
            name.setText("Season " + season);
            name.setSingleLine(true);
            words.addView(name);
            TextView when = Tv.text(this, Tv.Type.DETAIL);
            when.setText(TitleFacts.seasonLine(f, season, System.currentTimeMillis()));
            when.setSingleLine(true);
            when.setPadding(0, dp(3), 0, 0);
            when.setVisibility(when.getText().length() == 0 ? View.GONE : View.VISIBLE);
            words.addView(when);
            int[] states = TitleFacts.states(f, q.watched, season);
            int done = 0;
            for (int st : states) if (st == TitleFacts.DONE) done++;
            boolean all = allWatched(q, season);
            int mark = Taste.of(this, q.c.title, season);
            ImageView thumb = new ImageView(this);
            thumb.setImageResource(mark == Taste.DISLIKE ? R.drawable.ic_thumb_down_filled : R.drawable.ic_thumb_up_filled);
            thumb.setVisibility(mark == Taste.NONE ? View.GONE : View.VISIBLE);
            thumb.setContentDescription(mark == Taste.LIKE ? "Liked" : mark == Taste.DISLIKE ? "Disliked" : null);
            LinearLayout.LayoutParams ta = new LinearLayout.LayoutParams(dp(15), dp(15));
            ta.rightMargin = dp(12);
            row.addView(thumb, ta);
            TextView count = Tv.text(this, Tv.Type.DETAIL);
            count.setText(done > 0 && !all ? done + " of " + TitleFacts.outSoFar(f, season, states.length) : "");
            count.setVisibility(done > 0 && !all ? View.VISIBLE : View.GONE);
            row.addView(count, new LinearLayout.LayoutParams(-2, -2));
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setVisibility(all ? View.VISIBLE : View.GONE);
            check.setContentDescription(all ? "Watched" : null);
            row.addView(check, new LinearLayout.LayoutParams(dp(16), dp(16)));
            Tv.FocusPaint paint = fr -> {
                bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, fr));
                name.setTextColor(Tv.blend(Tv.Type.ROW.color, Tv.FOCUS_INK, fr));
                when.setTextColor(Tv.blend(Tv.Type.DETAIL.color, Tv.FOCUS_INK, fr));
                count.setTextColor(Tv.blend(Tv.Type.DETAIL.color, Tv.FOCUS_INK, fr));
                int ink = Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, fr);
                thumb.setColorFilter(ink);
                check.setColorFilter(ink);
            };
            paint.apply(0f);
            row.setOnFocusChangeListener((v, has) -> Tv.focus(row, has, paint));
            rowKeys(row, q.seasonsList, q);
            row.setOnClickListener(v -> markMenu(q, season, row));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(2);
            q.seasonsList.addView(row, lp);
            if (season == focus) row.post(row::requestFocus);
        }
    }

    /**
     * What we can say about a season: watched all of it, watched everything up to it (one press for "we've seen
     * 22 seasons of this"), or take a mark back off.
     */
    private void markMenu(Quick q, int season, View row) {
        List<TvMenu.Item> choices = new ArrayList<>();
        String key = q.known == null || q.known.pick == null ? null : q.known.pick.key;
        choices.add(Taste.rate(this, q.c.title, season, key, null, "watch_history", said -> {
            toast.flash(said);
            buildSeasons(q, season);
            paintRating(q);
        }));
        List<Integer> upTo = new ArrayList<>();
        for (int s : allSeasons(q)) if (s <= season && isOut(q, s) && !allWatched(q, s)) upTo.add(s);
        if (isOut(q, season) && !allWatched(q, season))
            choices.add(new TvMenu.Item("Watched all of season " + season, () -> mark(q, List.of(season), season)));
        if (season > 1 && isOut(q, season) && (upTo.size() > 1 || (upTo.size() == 1 && upTo.get(0) != season)))
            choices.add(new TvMenu.Item("Watched seasons 1–" + season, () -> mark(q, upTo, season)));
        if (TitleFacts.whole(q.watched, season))
            choices.add(new TvMenu.Item("Unmark season " + season, () -> unmark(q, season)));
        menu.show(row, q.c.title + " · Season " + season, choices, null);
    }

    private void mark(Quick q, List<Integer> seasons, int focus) {
        String key = q.known == null || q.known.pick == null ? null : q.known.pick.key;
        List<JSONObject> marks = History.markSeasons(this, q.c.title, key, seasons, "watch_history", this::reloadWhenWritten);
        q.all.addAll(0, marks);
        toast.flash(seasons.size() == 1 ? "Marked season " + seasons.get(0) + " as watched"
                : "Marked seasons " + seasons.get(0) + "–" + seasons.get(seasons.size() - 1) + " as watched");
        changed(q, focus);
    }

    private void unmark(Quick q, int season) {
        for (JSONObject e : new ArrayList<>(q.all)) {
            if (!"marked".equals(e.optString("type")) || !e.optBoolean("whole_season") || e.optInt("season") != season)
                continue;
            History.remove(this, e.optString("id"), this::reloadWhenWritten);
            q.all.remove(e);
        }
        toast.flash("Unmarked season " + season);
        changed(q, season);
    }

    /** After a mark or a removal: the panel's progress, button and news, the season lines and the viewings. */
    private void changed(Quick q, int focus) {
        q.watched = TitleFacts.watched(q.all);
        updateProgress(q);
        showNext(q);
        buildSeasons(q, focus);
    }

    /** A change is on disk: rebuild the page behind now if the panel is shut, else when it shuts. */
    private void reloadWhenWritten() {
        main.post(() -> {
            if (isDestroyed()) return;
            if (sheet == null) load();
            else pendingReload = true;
        });
    }

    /** The cast as small round faces with first names, in a row that scrolls. OK opens Search on that person's titles. */
    private void showFaces(Quick q, List<String[]> people) {
        q.faces.removeAllViews();
        for (String[] who : people) {
            LinearLayout face = new LinearLayout(this);
            face.setOrientation(LinearLayout.VERTICAL);
            face.setGravity(Gravity.CENTER_HORIZONTAL);
            face.setFocusable(true);
            face.setFocusableInTouchMode(true);
            face.setContentDescription(who[1]);
            FrameLayout ring = new FrameLayout(this);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setShape(GradientDrawable.OVAL);
            ring.setBackground(ringBg);
            int pad = dp(3);
            ring.setPadding(pad, pad, pad, pad);
            ImageView photo = new ImageView(this);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable photoBg = new GradientDrawable();
            photoBg.setShape(GradientDrawable.OVAL);
            photoBg.setColor(Tv.GLASS);
            photo.setBackground(photoBg);
            photo.setClipToOutline(true);
            ring.addView(photo, new FrameLayout.LayoutParams(-1, -1));
            face.addView(ring, new LinearLayout.LayoutParams(dp(FACE + 6), dp(FACE + 6)));
            if (!who[2].isEmpty()) ImageLoader.shared(this).into(photo, who[2], dp(FACE), null);
            TextView name = Tv.text(this, Tv.Type.DETAIL);
            String[] parts = who[1].split(" ");
            // A first name, unless it's an initial ("J. D. Pardo"): then the whole name.
            name.setText(parts[0].length() <= 2 ? who[1] : parts[0]);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams na = new LinearLayout.LayoutParams(-1, -2);
            na.topMargin = dp(5);
            face.addView(name, na);
            Tv.FocusPaint paint = f -> {
                ringBg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
                name.setTextColor(Tv.blend(Tv.Type.DETAIL.color, 0xFFFFFFFF, f));
            };
            paint.apply(0f);
            face.setOnFocusChangeListener((v, has) -> {
                Tv.focus(face, has, paint);
                if (has) q.lastFace = face;
            });
            int id = Integer.parseInt(who[0]);
            face.setOnClickListener(v -> startActivity(HomeActivity.person(this, id, who[1], who[2])
                    .putExtra("back_card", q.c.key).putExtra("back_year", yearOf(q.c)).putExtra("back_month", monthOf(q.c))));
            alongRow(face, q.faces, q);
            q.faces.addView(face, new LinearLayout.LayoutParams(dp(FACE + 24), -2));
        }
        ((View) q.faces.getParent()).setVisibility(View.VISIBLE);
    }

    /** A face's photo size. */
    private static final int FACE = 40;

    private int yearOf(WatchShelf.Card c) {
        java.util.Calendar cal = java.util.Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(c.last);
        return cal.get(java.util.Calendar.YEAR);
    }

    private int monthOf(WatchShelf.Card c) {
        java.util.Calendar cal = java.util.Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(c.last);
        return cal.get(java.util.Calendar.MONTH);
    }

    /** Left and Right along a row of choices (Left off the first closes the panel); Up and Down move between rows. */
    private void alongRow(View item, LinearLayout row, Quick q) {
        item.setOnKeyListener((v, k, ev) -> {
            boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
            List<View> all = new ArrayList<>();
            for (int i = 0; i < row.getChildCount(); i++) if (row.getChildAt(i).isFocusable()) all.add(row.getChildAt(i));
            int at = all.indexOf(v);
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) {
                    if (at <= 0) closeSheet();
                    else all.get(at - 1).requestFocus();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && at < all.size() - 1) all.get(at + 1).requestFocus();
                return true;
            }
            if (q != null && (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down) step(q, v, k == KeyEvent.KEYCODE_DPAD_DOWN);
                return true;
            }
            return false;
        });
    }

    /** Progress: how far we are (a show's latest season as episode dots), and the way into the viewings. */
    private SheetRow progressRow(Quick q, View anchor) {
        SheetRow r = sheetRow("Progress", "", q.items);
        chevron(r);
        if (q.show) {
            r.dots = new EpisodeDots(this);
            LinearLayout.LayoutParams da = new LinearLayout.LayoutParams(-1, -2);
            da.topMargin = dp(8);
            r.view.addView(r.dots, 1, da);
        }
        r.view.setOnClickListener(v -> showViewings(q, anchor));
        q.progress = r;
        updateProgress(q);
        return r;
    }

    /** A chevron at the end of a row's name: the row opens something. */
    private void chevron(SheetRow r) {
        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_chevron_down);
        chevron.setRotation(-90);
        LinearLayout top = (LinearLayout) r.view.getChildAt(0);
        top.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(chevron, new LinearLayout.LayoutParams(dp(14), dp(14)));
        r.badge = chevron;
    }

    /** "Season 23 · 1 of 7 watched · 3 viewings", a film's "Watched 62%", or just the viewings. */
    private void updateProgress(Quick q) {
        SheetRow r = q.progress;
        if (r == null) return;
        int n = 0;
        for (JSONObject e : q.all) if ("watch".equals(e.optString("type"))) n++;
        String views = n == 1 ? "1 viewing" : n + " viewings";
        JSONObject latest = latestWatch(q.all);
        String line;
        if (q.show && !q.watched.isEmpty()) {
            int season = q.watched.lastKey();
            int[] states = TitleFacts.states(q.known == null ? null : q.known.facts, q.watched, season);
            int done = 0;
            for (int st : states) if (st == TitleFacts.DONE) done++;
            r.dots.setStates(states);
            // Every earlier season watched (often marked): say so instead of the count of viewings.
            boolean before = season > 1;
            for (int s = 1; s < season && before; s++) before = allWatched(q, s);
            int out = TitleFacts.outSoFar(q.known == null ? null : q.known.facts, season, states.length);
            line = "Season " + season + " · " + done + " of " + out
                    + (before ? " · seasons 1–" + (season - 1) + " watched" : " watched · " + views);
        } else if (q.film && latest != null) {
            long to = latest.optLong("to_ms", -1), length = latest.optLong("duration_ms", -1);
            boolean done = latest.optBoolean("finished") || (to > 0 && length > 0 && to >= length * TitleFacts.NEARLY_DONE);
            line = (done ? "Finished" : to > 0 && length > 0 ? "Watched " + Math.round(100.0 * to / length) + "%" : "Started")
                    + " · " + views;
        } else {
            line = views + (q.c.playedMs > 0 ? " · " + WatchShelf.duration(q.c.playedMs) : "");
        }
        r.detail.setText(line);
    }

    /** What the top rating rates: the whole show or film (seasons are rated on the progress page). */
    private static int ratedSeason(Quick q) {
        return -1;
    }

    private ImageView thumb(Quick q, LinearLayout row, int mark) {
        ImageView t = new ImageView(this);
        int pad = dp(8);
        t.setPadding(pad, pad, pad, pad);
        t.setFocusable(true);
        t.setFocusableInTouchMode(true);
        t.setContentDescription(mark == Taste.LIKE ? "Like" : "Dislike");
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(Math.max(1, dp(.75f)), Tv.GLASS_EDGE);
        t.setBackground(bg);
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(Tv.GLASS, Tv.FOCUS_FILL, f));
            bg.setStroke(Math.max(1, dp(.75f)), Tv.blend(Tv.GLASS_EDGE, Tv.FOCUS_FILL, f));
            t.setColorFilter(Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f));
        };
        paint.apply(0f);
        // Focused, the words say what the thumb will do; at rest, what we thought.
        t.setOnFocusChangeListener((v, has) -> {
            Tv.focus(t, has, paint);
            if (has) {
                int now = Taste.of(this, q.c.title, ratedSeason(q));
                q.rateWords.setText(now == mark ? (mark == Taste.LIKE ? "Clear your like" : "Clear your dislike")
                        : mark == Taste.LIKE ? "Liked it" : "Didn't like it");
                q.rateWords.setTextColor(0xFFFFFFFF);
            } else {
                paintRating(q);
            }
        });
        t.setOnClickListener(v -> {
            String key = q.known == null || q.known.pick == null ? null : q.known.pick.key;
            String said = Taste.set(this, q.c.title, ratedSeason(q), key, null, mark, "watch_history");
            if (said != null) toast.flash(said);
            paintRating(q);
            if (t.hasFocus()) t.getOnFocusChangeListener().onFocusChange(t, true);
        });
        alongRow(t, row, q);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(Tv.BUTTON), dp(Tv.BUTTON));
        tp.rightMargin = dp(6);
        row.addView(t, tp);
        return t;
    }

    /** The rating line's words and which thumb is filled. */
    private void paintRating(Quick q) {
        if (q.rateWords == null) return;
        int mark = Taste.of(this, q.c.title, ratedSeason(q));
        boolean show = q.show || (q.known != null && q.known.match.show);
        q.rateWords.setText(mark == Taste.LIKE ? "Liked it" : mark == Taste.DISLIKE ? "Didn't like it"
                : show ? "Rate the show" : "Rate it");
        q.rateWords.setTextColor(mark == Taste.NONE ? Tv.Type.DETAIL.color : 0xFFFFFFFF);
        q.rateUp.setImageResource(mark == Taste.LIKE ? R.drawable.ic_thumb_up_filled : R.drawable.ic_thumb_up);
        q.rateDown.setImageResource(mark == Taste.DISLIKE ? R.drawable.ic_thumb_down_filled : R.drawable.ic_thumb_down);
    }

    /** The viewings, one level down; Back or Left returns to the quick look. */
    private void showViewings(Quick q, View anchor) {
        buildSeasons(q, -1);
        q.front.setVisibility(View.GONE);
        q.backPage.setVisibility(View.VISIBLE);
        q.back.scrollTo(0, 0);
        // A show starts on its latest season; anything else on its newest viewing.
        View first = null;
        if (q.show && !q.watched.isEmpty()) {
            int at = allSeasons(q).indexOf(q.watched.lastKey());
            if (at >= 0 && at < q.seasonsList.getChildCount()) first = q.seasonsList.getChildAt(at);
        }
        if (first == null) first = firstFocusable(q.viewingsList);
        if (first != null) first.requestFocus();
    }

    /** Back from the viewings to the quick look, on its last row. */
    private boolean backToQuick() {
        if (quick == null || quick.backPage == null || quick.backPage.getVisibility() != View.VISIBLE) return false;
        quick.backPage.setVisibility(View.GONE);
        quick.front.setVisibility(View.VISIBLE);
        if (quick.progress != null) quick.progress.view.requestFocus();
        return true;
    }



    /** Up from the first row goes back to the buttons; Left closes (or, in the viewings, goes back). */
    private void rowKeys(View row, LinearLayout items, Quick q) {
        row.setOnKeyListener((v, k, ev) -> {
            boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && !backToQuick()) closeSheet();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            // On the progress page, stop at its ends (its seasons run on into its viewings); in the quick look, Up and
            // Down move between its rows.
            if (q != null && (items == q.seasonsList || items == q.viewingsList)) {
                View top = firstFocusable(q.seasonsList) != null ? firstFocusable(q.seasonsList) : firstFocusable(q.viewingsList);
                View bottom = lastFocusable(q.viewingsList) != null ? lastFocusable(q.viewingsList) : lastFocusable(q.seasonsList);
                if (k == KeyEvent.KEYCODE_DPAD_UP && v == top) return true;
                return k == KeyEvent.KEYCODE_DPAD_DOWN && v == bottom;
            }
            if (q == null || items != q.items) {
                if (k == KeyEvent.KEYCODE_DPAD_UP && v == firstFocusable(items)) return true;
                return k == KeyEvent.KEYCODE_DPAD_DOWN && v == lastFocusable(items);
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) step(q, v, k == KeyEvent.KEYCODE_DPAD_DOWN);
                return true;
            }
            return false;
        });
    }

    /** A focusable row in the panel: a name (with room for a mark beside it) over a detail line. */
    private SheetRow sheetRow(String line, String detailText, LinearLayout items) {
        SheetRow r = new SheetRow();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        GradientDrawable bg = Tv.rowSurface(this, false, 0x00000000);
        row.setBackground(bg);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Tv.text(this, Tv.Type.ROW);
        name.setText(line);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(-2, -2));
        row.addView(top);
        TextView detail = Tv.text(this, Tv.Type.DETAIL);
        detail.setText(detailText);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0, dp(4), 0, 0);
        row.addView(detail);
        r.view = row;
        r.name = name;
        r.detail = detail;
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
            name.setTextColor(Tv.blend(Tv.Type.ROW.color, Tv.FOCUS_INK, f));
            detail.setTextColor(Tv.blend(Tv.Type.DETAIL.color, Tv.FOCUS_INK, f));
            if (r.badge != null) r.badge.setColorFilter(Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f));
        };
        paint.apply(0f);
        row.setOnFocusChangeListener((v, has) -> Tv.focus(row, has, paint));
        rowKeys(row, items, quick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(2);
        row.setLayoutParams(lp);
        return r;
    }

    private static View firstFocusable(LinearLayout items) {
        for (int i = 0; i < items.getChildCount(); i++) if (items.getChildAt(i).isFocusable()) return items.getChildAt(i);
        return null;
    }

    private static View lastFocusable(LinearLayout items) {
        for (int i = items.getChildCount() - 1; i >= 0; i--)
            if (items.getChildAt(i).isFocusable()) return items.getChildAt(i);
        return null;
    }

    private void closeSheet() {
        if (sheet == null) return;
        quick = null;
        if (pendingReload) {
            pendingReload = false;
            load();
        }
        View anchor = (View) sheet.getTag();
        View gone = sheet;
        sheet = null;
        root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (anchor != null && anchor.isAttachedToWindow()) anchor.requestFocus();
        if (Tv.motion()) {
            gone.animate().alpha(0f).setDuration(Tv.QUICK).setInterpolator(Tv.EXIT)
                    .withEndAction(() -> stage.removeView(gone)).start();
        } else {
            stage.removeView(gone);
        }
    }

    /** One viewing: what it was on one line, when, how long and how far on the next. OK offers to remove it. */
    private View viewing(JSONObject e, WatchShelf.Card c, LinearLayout items, View anchor) {
        String name = WatchShelf.entryName(e), detail = WatchShelf.entryDetail(e, tz);
        // An app's unnamed viewing would be called after the app, like the card: let the day and time name it.
        if (WatchShelf.APP.equals(c.kind)) {
            String[] parts = detail.split(" · ");
            if (parts.length >= 2) {
                name = parts[0] + " · " + parts[1];
                List<String> rest = new ArrayList<>(java.util.Arrays.asList(parts).subList(2, parts.length));
                rest.remove(e.optString("app", ""));
                detail = TextUtils.join(" · ", rest);
            }
        }
        SheetRow r = sheetRow(name, detail, items);
        r.view.setOnClickListener(v -> {
            List<TvMenu.Item> choices = new ArrayList<>();
            choices.add(new TvMenu.Item("Remove from Watch History", () -> remove(e, c, r.view, items)));
            menu.show(r.view, r.name.getText().toString(), choices, null);
        });
        return r.view;
    }

    private String monthName(WatchShelf.Card c) {
        return new java.text.DateFormatSymbols(Locale.US).getMonths()[monthOf(c)];
    }

    /** Takes all of a card's viewings out of the history, closes the panel and rebuilds the page once it's written. */
    private void removeCard(WatchShelf.Card c) {
        List<JSONObject> all = new ArrayList<>(c.entries);
        for (int i = 0; i < all.size(); i++)
            History.remove(this, all.get(i).optString("id"), i == all.size() - 1 ? this::reloadWhenWritten : null);
        toast.flash("Removed " + c.title + " from Watch History");
        closeSheet();
    }

    /** Takes a wrong entry out: off the list now, out of the history for good, and the page rebuilt behind. */
    private void remove(JSONObject e, WatchShelf.Card c, View row, LinearLayout items) {
        int at = items.indexOfChild(row);
        items.removeView(row);
        c.entries.remove(e);
        toast.flash("Removed from Watch History");
        java.util.Calendar cal = java.util.Calendar.getInstance(tz, Locale.US);
        cal.setTimeInMillis(c.last);
        refocus = c.key + "@" + cal.get(java.util.Calendar.YEAR) + cal.get(java.util.Calendar.MONTH);
        boolean last = c.entries.isEmpty();
        Quick q = quick;
        if (q != null && q.c == c) {
            q.all.remove(e);
            q.watched = TitleFacts.watched(q.all);
            updateProgress(q);
            showNext(q);
            buildSeasons(q, -1);
        }
        if (!last) {
            View next = at < items.getChildCount() ? items.getChildAt(at) : null;
            if (next == null || !next.isFocusable()) next = lastFocusable(items);
            if (next != null) next.requestFocus();
        }
        // Rebuild the page behind once the removal is written: now if the sheet closes, else when it does.
        History.remove(this, e.optString("id"), () -> main.post(() -> {
            if (isDestroyed()) return;
            if (sheet == null) load();
            else pendingReload = true;
        }));
        if (last) closeSheet();
    }

    /** A removal made while the sheet was open: rebuild the page when it closes. */
    private boolean pendingReload;
}
