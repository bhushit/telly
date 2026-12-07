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

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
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
        else if (sheet != null) closeSheet();
        else super.onBackPressed();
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
        hint.setText("Press OK for each viewing");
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
            List<WatchShelf.Month> found = WatchShelf.build(History.read(this), tz);
            main.post(() -> {
                if (!isDestroyed()) show(found);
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
                if (refocus != null && refocus.equals(c.key + "@" + m.year + m.month)) focus = ringOf(card);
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

    /** TMDB's poster for a title, or "" when it has none or can't be reached. */
    private static String lookUp(String key) {
        int bar = key.indexOf('|');
        String type = key.substring(0, bar), title = key.substring(bar + 1);
        try {
            JSONObject page = Discovery.tmdb("search/" + type + "?include_adult=false&language=en-US&page=1&query="
                    + Uri.encode(title));
            JSONArray results = page.optJSONArray("results");
            for (int i = 0; results != null && i < results.length(); i++) {
                JSONObject r = results.getJSONObject(i);
                String media = r.optString("media_type", type);
                if (!media.equals("tv") && !media.equals("movie")) continue;
                if (!r.isNull("poster_path")) return Discovery.POSTER + r.getString("poster_path");
            }
        } catch (Exception e) {
            Log.i(TAG, "No poster for " + title + ": " + e.getClass().getSimpleName());
            return "";
        }
        return "";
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

    /** A sheet at the right listing the card's viewings, newest first. OK on one offers to remove it. */
    private void openSheet(WatchShelf.Card c, View anchor, LinearLayout block) {
        if (sheet != null) return;
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        sheet = new FrameLayout(this);
        sheet.setBackgroundColor(0x59000000);
        sheet.setClickable(true);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Tv.panel(this, 18));
        panel.setElevation(dp(16));
        panel.setPadding(dp(14), dp(18), dp(14), dp(14));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(dp(Tv.SHEET), -1, Gravity.END);
        pp.setMargins(0, dp(Tv.SAFE_BOTTOM), dp(Tv.INSET), dp(Tv.SAFE_BOTTOM));
        sheet.addView(panel, pp);

        TextView title = Tv.text(this, Tv.Type.HEADER);
        title.setText(c.title);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(10), 0, dp(10), 0);
        panel.addView(title);
        TextView sub = Tv.text(this, Tv.Type.DETAIL);
        List<String> bits = new ArrayList<>();
        bits.add(c.entries.size() + (c.entries.size() == 1 ? " viewing" : " viewings"));
        if (c.playedMs > 0) bits.add(WatchShelf.duration(c.playedMs) + " watched");
        sub.setText(TextUtils.join(" · ", bits));
        sub.setPadding(dp(10), dp(5), dp(10), dp(12));
        panel.addView(sub);

        ScrollView list = new ScrollView(this);
        list.setVerticalScrollBarEnabled(false);
        list.setFocusable(false);
        list.setClipToPadding(false);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        list.addView(items, new ViewGroup.LayoutParams(-1, -2));
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        for (JSONObject e : c.entries) items.addView(viewing(e, c, items, anchor));

        stage.addView(sheet, stage.indexOfChild(menu), new FrameLayout.LayoutParams(-1, -1));
        if (Tv.motion()) {
            sheet.setAlpha(0f);
            sheet.animate().alpha(1f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
            panel.setTranslationX(dp(24));
            panel.animate().translationX(0).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
        }
        if (items.getChildCount() > 0) items.getChildAt(0).requestFocus();
        sheet.setTag(anchor);
    }

    private void closeSheet() {
        if (sheet == null) return;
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

    /** One viewing: what it was on one line, when, how long and how far on the next. */
    private View viewing(JSONObject e, WatchShelf.Card c, LinearLayout items, View anchor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        GradientDrawable bg = Tv.rowSurface(this, false, 0x00000000);
        row.setBackground(bg);
        TextView name = Tv.text(this, Tv.Type.ROW);
        name.setText(WatchShelf.entryName(e));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name);
        TextView detail = Tv.text(this, Tv.Type.DETAIL);
        detail.setText(WatchShelf.entryDetail(e, tz));
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0, dp(4), 0, 0);
        row.addView(detail);
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
            name.setTextColor(Tv.blend(Tv.Type.ROW.color, Tv.FOCUS_INK, f));
            detail.setTextColor(Tv.blend(Tv.Type.DETAIL.color, Tv.FOCUS_INK, f));
        };
        paint.apply(0f);
        row.setOnFocusChangeListener((v, has) -> Tv.focus(row, has, paint));
        row.setOnKeyListener((v, k, ev) -> {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (ev.getAction() == KeyEvent.ACTION_DOWN) closeSheet();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            int i = items.indexOfChild(v);
            if (k == KeyEvent.KEYCODE_DPAD_UP && i == 0) return true;
            return k == KeyEvent.KEYCODE_DPAD_DOWN && i == items.getChildCount() - 1;
        });
        row.setOnClickListener(v -> {
            List<TvMenu.Item> choices = new ArrayList<>();
            // Rate the film, or this viewing's season of a show (seasons differ); never the one episode. YouTube and app
            // time have nothing to rate.
            boolean show = WatchShelf.SHOW.equals(c.kind);
            int season = show ? e.optInt("season", -1) : -1;
            if (show || WatchShelf.FILM.equals(c.kind))
                choices.add(Taste.rate(this, c.title, season, null, null, "watch_history", toast::flash));
            choices.add(new TvMenu.Item("Remove from Watch History", () -> remove(e, c, row, items)));
            // The heading names what the thumbs rate: the show's season (or the show, if its season isn't known).
            String one = WatchShelf.entryName(e);
            menu.show(row, show ? c.title + (season >= 0 ? " · Season " + season : "") : one, choices, null);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(2);
        row.setLayoutParams(lp);
        return row;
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
        boolean last = items.getChildCount() == 0;
        if (!last) items.getChildAt(Math.min(at, items.getChildCount() - 1)).requestFocus();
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
