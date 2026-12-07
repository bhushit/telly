package dev.couch.home;

import android.content.Context;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * A context menu, as tvOS shows when OK is held on an app: a small panel beside the tile with its name and a few
 * actions. Up and Down choose, OK acts, Back or Left/Right closes. The rest of the screen dims slightly.
 */
final class TvMenu extends FrameLayout {
    static final class Item {
        final String label;
        final Runnable action;
        /** Whether the row has a check column, and whether choosing it keeps the menu open (multi-select). */
        final boolean checkable, stays;
        /** Ticked; a multi-select's action may change other items' ticks too. */
        boolean on;
        /**
         * A thumbs row (Like and Dislike): the title's mark (1, -1 or 0), what to do with a choice (1, -1, or 0 for the
         * label), the words beside the thumbs (at rest, on the up thumb, on the down), and whether the label is itself a
         * choice. Null for an ordinary row.
         */
        int mark;
        java.util.function.IntConsumer pick;
        String[] says;
        boolean labelPicks;

        Item(String label, Runnable action) {
            this(label, action, false, false, false);
        }

        private Item(String label, Runnable action, boolean checkable, boolean stays, boolean on) {
            this.label = label;
            this.action = action;
            this.checkable = checkable;
            this.stays = stays;
            this.on = on;
        }

        /** One of several: ticked when it's the current choice; choosing it closes the menu. */
        static Item choice(String label, boolean on, Runnable action) {
            return new Item(label, action, true, false, on);
        }

        /**
         * Two thumbs in one row. {@code says} are the words beside them: at rest, with the up thumb focused, with the
         * down one. With {@code labelPicks} the words are a choice of their own ({@code pick} gets 0).
         */
        static Item thumbs(int mark, String[] says, boolean labelPicks, java.util.function.IntConsumer pick) {
            Item i = new Item(says[0], null, false, false, false);
            i.mark = mark;
            i.says = says;
            i.labelPicks = labelPicks;
            i.pick = pick;
            return i;
        }

        /** Part of a multi-select: OK ticks or unticks it and the menu stays open. */
        static Item toggle(String label, boolean on, Runnable action) {
            return new Item(label, action, true, true, on);
        }
    }

    private final List<Item> shown = new java.util.ArrayList<>();
    private final List<Runnable> repaints = new java.util.ArrayList<>();

    private final LinearLayout panel;
    private Runnable onClose;
    private View anchor;

    TvMenu(Context ctx) {
        super(ctx);
        setBackgroundColor(0x59000000);
        setVisibility(GONE);
        setClickable(true);
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Tv.panel(ctx, 18));
        int pad = Tv.dp(ctx, 6);
        panel.setPadding(pad, Tv.dp(ctx, 10), pad, pad);
        panel.setElevation(Tv.dp(ctx, 16));
        addView(panel, new LayoutParams(Tv.dp(ctx, 220), ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private boolean open, dropDown, dims = true;

    /**
     * Whether the page dims behind the menu. Off over a playing video: a translucent layer over the player makes the
     * TV composite the video differently, which shows as a flicker.
     */
    void setDims(boolean on) {
        dims = on;
        setBackgroundColor(on ? 0x59000000 : 0x00000000);
    }

    boolean isShowing() {
        return open;
    }

    /**
     * @param anchor  the tile the menu belongs to; focus returns there when it closes
     * @param onClose runs after the menu closes, whether or not an item was chosen
     */
    void show(View anchor, String title, List<Item> items, Runnable onClose) {
        show(anchor, title, items, onClose, false);
    }

    /** With {@code below}, drops down from the anchor's left edge, as a menu button's list does. */
    void show(View anchor, String title, List<Item> items, Runnable onClose, boolean below) {
        dropDown = below;
        this.anchor = anchor;
        this.onClose = onClose;
        panel.removeAllViews();
        shown.clear();
        repaints.clear();
        shown.addAll(items);
        TextView heading = Tv.text(getContext(), Tv.Type.LABEL);
        heading.setText(title);
        heading.setSingleLine(true);
        heading.setPadding(Tv.dp(getContext(), 12), 0, Tv.dp(getContext(), 12), Tv.dp(getContext(), 8));
        panel.addView(heading);
        boolean wide = false;
        for (Item item : items) {
            panel.addView(item.pick != null ? thumbsRow(item) : row(item));
            wide |= item.pick != null;
        }
        // Room for the thumbs and their words beside them.
        panel.getLayoutParams().width = Tv.dp(getContext(), wide ? 252 : 220);
        open = true;
        animate().cancel();
        panel.animate().cancel();
        panel.setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        // Start the dim from clear, or it shows at full strength for a frame before fading in.
        if (Tv.motion() && dims) getBackground().setAlpha(0);
        setVisibility(VISIBLE);
        setAlpha(1f);
        // Place the panel once both it and the anchor have been measured, then let it grow out of the tile.
        panel.setVisibility(INVISIBLE);
        post(
                () -> {
                    if (!open) return;
                    boolean right = place(anchor);
                    panel.setPivotX(right ? 0 : panel.getWidth());
                    panel.setPivotY(dropDown ? 0 : Tv.dp(getContext(), 24));
                    panel.setVisibility(VISIBLE);
                    if (panel.getChildCount() > 1) panel.getChildAt(1).requestFocus();
                    if (Tv.motion()) {
                        android.animation.ValueAnimator dim = android.animation.ValueAnimator.ofInt(0, 255);
                        dim.setDuration(Tv.STANDARD);
                        dim.addUpdateListener(a -> getBackground().setAlpha((int) a.getAnimatedValue()));
                        dim.start();
                        panel.setAlpha(0f);
                        panel.setScaleX(.92f);
                        panel.setScaleY(.92f);
                        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200)
                                .setInterpolator(Tv.ENTER).withLayer().start();
                    }
                });
    }

    void dismiss() {
        if (!open) return;
        open = false;
        // Fade out without holding anyone up: focus and the chosen action move on at once.
        panel.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        if (Tv.motion() && isAttachedToWindow()) {
            panel.animate().alpha(0f).scaleX(.96f).scaleY(.96f).setDuration(Tv.QUICK).setInterpolator(Tv.EXIT)
                    .withLayer().start();
            animate().alpha(0f).setDuration(160).setInterpolator(Tv.EXIT)
                    .withEndAction(() -> {
                        if (!open) setVisibility(GONE);
                    }).start();
        } else {
            setVisibility(GONE);
        }
        View back = anchor;
        anchor = null;
        Runnable done = onClose;
        onClose = null;
        // Restore the page's focus first: it was blocked while the menu was open.
        if (done != null) done.run();
        if (back != null && back.isAttachedToWindow()) back.requestFocus();
    }

    private View row(Item item) {
        Context ctx = getContext();
        TextView row = Tv.text(ctx, Tv.Type.BUTTON);
        row.setText(item.label);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Tv.dp(ctx, 12), 0, Tv.dp(ctx, 12), 0);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        android.graphics.drawable.GradientDrawable bg = Tv.rowSurface(ctx, false, 0x00000000);
        row.setBackground(bg);
        android.graphics.drawable.Drawable check = item.checkable ? ctx.getDrawable(R.drawable.ic_check).mutate() : null;
        if (check != null) {
            int size = Tv.dp(ctx, 15);
            check.setBounds(0, 0, size, size);
            row.setCompoundDrawablePadding(Tv.dp(ctx, 8));
        }
        float[] focus = {0f};
        Runnable repaint = () -> {
            int ink = Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, focus[0]);
            row.setTextColor(ink);
            if (check != null) {
                check.setTint(ink);
                check.setAlpha(item.on ? 255 : 0);
                row.setCompoundDrawables(null, null, check, null);
            }
        };
        repaints.add(repaint);
        Tv.FocusPaint paint = f -> {
            focus[0] = f;
            bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
            repaint.run();
        };
        paint.apply(0f);
        row.setOnFocusChangeListener((v, has) -> Tv.focus(row, has, paint));
        row.setOnClickListener(
                v -> {
                    Runnable action = item.action;
                    if (item.stays) {
                        item.on = !item.on;
                        action.run();
                        for (Runnable r : repaints) r.run();
                        return;
                    }
                    dismiss();
                    action.run();
                });
        row.setOnKeyListener(
                (v, k, e) -> {
                    if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        if (e.getAction() == KeyEvent.ACTION_DOWN) dismiss();
                        return true;
                    }
                    int index = panel.indexOfChild(v);
                    if (k == KeyEvent.KEYCODE_DPAD_UP && index <= 1) return true;
                    return k == KeyEvent.KEYCODE_DPAD_DOWN && index == panel.getChildCount() - 1;
                });
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Tv.dp(ctx, 36));
        lp.topMargin = Tv.dp(ctx, 2);
        row.setLayoutParams(lp);
        return row;
    }

    /**
     * Like and Dislike in one row: words on the left, the two thumbs on the right. Left and Right move between them;
     * the words say what the focused thumb means. The title's mark is a filled thumb.
     */
    private View thumbsRow(Item item) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView words = Tv.text(ctx, Tv.Type.BUTTON);
        words.setSingleLine(true);
        words.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.setGravity(Gravity.CENTER_VERTICAL);
        words.setPadding(Tv.dp(ctx, 12), 0, Tv.dp(ctx, 8), 0);
        words.setText(item.says[0]);
        row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        int[] focused = {-1};
        List<View> segments = new java.util.ArrayList<>();
        Runnable say = () -> words.setText(item.says[Math.max(0, focused[0])]);
        // The words: a choice of their own (Already Watched), or a caption that follows the thumbs.
        android.graphics.drawable.GradientDrawable wordsBg = Tv.rowSurface(ctx, false, 0x00000000);
        words.setBackground(wordsBg);
        if (item.labelPicks) {
            words.setFocusable(true);
            words.setFocusableInTouchMode(true);
            segments.add(words);
            Tv.FocusPaint paint = f -> {
                wordsBg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
                words.setTextColor(Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f));
            };
            paint.apply(0f);
            words.setOnFocusChangeListener((v, has) -> {
                if (has) focused[0] = 0;
                say.run();
                Tv.focus(words, has, paint);
            });
        } else {
            words.setTextColor(Tv.Type.LABEL.color);
        }
        int size = Tv.dp(ctx, 34), pad = Tv.dp(ctx, 8);
        for (int up = 1; up >= -1; up -= 2) {
            int mark = up, index = up == 1 ? 1 : 2;
            boolean chosen = item.mark == mark;
            ImageView thumb = new ImageView(ctx);
            thumb.setImageResource(mark == 1 ? (chosen ? R.drawable.ic_thumb_up_filled : R.drawable.ic_thumb_up)
                    : (chosen ? R.drawable.ic_thumb_down_filled : R.drawable.ic_thumb_down));
            thumb.setPadding(pad, pad, pad, pad);
            thumb.setFocusable(true);
            thumb.setFocusableInTouchMode(true);
            thumb.setContentDescription(item.says[index] + (chosen ? ", chosen" : ""));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            thumb.setBackground(bg);
            Tv.FocusPaint paint = f -> {
                bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
                thumb.setColorFilter(Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f));
            };
            paint.apply(0f);
            thumb.setOnFocusChangeListener((v, has) -> {
                if (has) focused[0] = index;
                else if (focused[0] == index) focused[0] = -1;
                say.run();
                if (!item.labelPicks) words.setTextColor(has ? 0xFFFFFFFF : Tv.Type.LABEL.color);
                Tv.focus(thumb, has, paint);
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(size, size);
            tp.leftMargin = Tv.dp(ctx, 4);
            row.addView(thumb, tp);
            segments.add(thumb);
        }
        for (View seg : segments) {
            seg.setOnClickListener(v -> {
                int choice = v == words ? 0 : segments.indexOf(v) == segments.size() - 2 ? 1 : -1;
                dismiss();
                item.pick.accept(choice);
            });
            seg.setOnKeyListener((v, k, e) -> {
                int at = segments.indexOf(v);
                if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    int to = at + (k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    if (e.getAction() == KeyEvent.ACTION_DOWN && to >= 0 && to < segments.size())
                        segments.get(to).requestFocus();
                    return true;
                }
                int index = panel.indexOfChild(row);
                if (k == KeyEvent.KEYCODE_DPAD_UP && index <= 1) return true;
                return k == KeyEvent.KEYCODE_DPAD_DOWN && index == panel.getChildCount() - 1;
            });
        }
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Tv.dp(ctx, 36));
        lp.topMargin = Tv.dp(ctx, 2);
        row.setLayoutParams(lp);
        return row;
    }

    /** Beside a tile, preferring its right, or under a wide row; flipped or clamped to stay on screen. */
    /** @return true when the panel opened to the anchor's right (or below a wide row). */
    private boolean place(View anchor) {
        int[] a = new int[2], me = new int[2];
        anchor.getLocationInWindow(a);
        getLocationInWindow(me);
        Rect r = new Rect(a[0] - me[0], a[1] - me[1], a[0] - me[0] + anchor.getWidth(), a[1] - me[1] + anchor.getHeight());
        int gap = Tv.dp(getContext(), 14);
        int w = panel.getWidth(), h = panel.getHeight();
        int margin = Tv.dp(getContext(), Tv.INSET);
        int x, y;
        boolean right = true;
        if (dropDown) {
            // A menu button: just under it, left edges aligned, flipped to its right edge near the screen's.
            x = r.left;
            if (x + w > getWidth() - margin) {
                x = r.right - w;
                right = false;
            }
            y = r.bottom + gap / 2;
        } else if (r.width() > w * 3 / 2) {
            // A wide anchor such as a settings row: just below it, aligned to its right edge.
            x = r.right - w;
            y = r.bottom + gap / 2;
            if (y + h > getHeight() - margin) y = r.top - gap / 2 - h;
        } else {
            x = r.right + gap;
            if (x + w > getWidth() - margin) {
                x = r.left - gap - w;
                right = false;
            }
            y = r.top;
        }
        x = Math.max(margin, Math.min(x, getWidth() - margin - w));
        y = Math.max(margin, Math.min(y, getHeight() - margin - h));
        LayoutParams lp = (LayoutParams) panel.getLayoutParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = x;
        lp.topMargin = y;
        panel.setLayoutParams(lp);
        return right;
    }

    /** A short confirmation at the top of the screen, such as "Added Hulu to Home". */
    static final class Toast extends FrameLayout {
        private final TextView text;
        private final Runnable hide = this::hideNow;

        Toast(Context ctx) {
            super(ctx);
            text = Tv.text(ctx, Tv.Type.BUTTON);
            text.setBackground(Tv.panel(ctx, 24));
            text.setPadding(Tv.dp(ctx, 20), Tv.dp(ctx, 11), Tv.dp(ctx, 20), Tv.dp(ctx, 11));
            text.setElevation(Tv.dp(ctx, 10));
            // Top centre: clear of the title on the left, the hint on the right and every row of tiles.
            LayoutParams lp = new LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            lp.topMargin = Tv.dp(ctx, 24);
            addView(text, lp);
            setVisibility(GONE);
        }

        /** Moves the toast to the bottom centre, for screens whose top is busy (Pick Tonight's menus). */
        void atBottom(int marginPx) {
            LayoutParams lp = (LayoutParams) text.getLayoutParams();
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.topMargin = 0;
            lp.bottomMargin = marginPx;
            text.setLayoutParams(lp);
        }

        /** Shows briefly. */
        void flash(String message) {
            show(message);
            postDelayed(hide, 2200);
        }

        /** Shows until {@link #hideNow()}; used for the controls while an app is being moved. */
        void show(String message) {
            removeCallbacks(hide);
            text.setText(message);
            if (getVisibility() != VISIBLE) {
                setVisibility(VISIBLE);
                setAlpha(0f);
                setTranslationY(-Tv.dp(getContext(), 8));
                animate().alpha(1f).translationY(0).setDuration(180).start();
            }
        }

        void hideNow() {
            removeCallbacks(hide);
            if (getVisibility() != VISIBLE) return;
            animate().alpha(0f).setDuration(180).withEndAction(() -> setVisibility(GONE)).start();
        }
    }
}
