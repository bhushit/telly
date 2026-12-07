package dev.couch.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything we watched, as a wall of posters drifting past: a few rows, tilted a little, each sliding slowly the
 * opposite way to the one above it, so the month's titles keep coming round. Posters repeat to fill the rows.
 * Still when animations are off.
 */
final class DriftWall extends FrameLayout {
    /** {title, poster url or null}. */
    private final List<String[]> items;
    private final List<ValueAnimator> drifts = new ArrayList<>();
    private final LinearLayout rows;
    private static final int ROWS = 3;
    /** How fast the rows move, dp a second: brisk enough to read as motion, not as a shimmering pan. */
    private static final float SPEED_DP = 22;

    DriftWall(Context ctx, List<String[]> items) {
        super(ctx);
        this.items = items;
        setClipChildren(true);
        rows = new LinearLayout(ctx);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setRotation(-7f);
        // Rows start off the left edge and run far past the right, so the tilt still covers the corners.
        LayoutParams lp = new LayoutParams(-2, -2, Gravity.START | Gravity.CENTER_VERTICAL);
        lp.leftMargin = -Tv.dp(ctx, 60);
        addView(rows, lp);
    }

    /** Rows are as wide as their posters, far wider than the screen: measure them without the screen's limit. */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        rows.measure(any, any);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w == 0 || rows.getChildCount() > 0) return;
        post(this::fill);
    }

    private void fill() {
        Context ctx = getContext();
        int pw = Tv.dp(ctx, Tv.POSTER * 1.15f), ph = pw * 3 / 2, gap = Tv.dp(ctx, Tv.GAP);
        // Each row is wider than two screens, so sliding it by one set of posters loops seamlessly.
        int perSet = Math.max(items.size(), (int) Math.ceil((getWidth() * 1.4) / (pw + gap)));
        for (int r = 0; r < ROWS; r++) {
            LinearLayout row = new LinearLayout(ctx);
            for (int copy = 0; copy < 2; copy++) {
                for (int i = 0; i < perSet; i++) {
                    String[] it = items.get((i + r * 2) % items.size());
                    row.addView(poster(it, pw, ph), params(pw, ph, gap));
                }
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
            rp.bottomMargin = gap;
            rp.leftMargin = -Tv.dp(ctx, 140) - r * pw / 2;
            rows.addView(row, rp);
            row.setLayerType(LAYER_TYPE_HARDWARE, null);
            float setWidth = perSet * (pw + gap);
            if (!Tv.motion()) continue;
            boolean leftward = r % 2 == 0;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration((long) (setWidth / Tv.dp(ctx, SPEED_DP) * 1000));
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setInterpolator(new LinearInterpolator());
            a.addUpdateListener(v -> {
                float f = (float) v.getAnimatedValue();
                row.setTranslationX(leftward ? -f * setWidth : (f - 1f) * setWidth);
            });
            drifts.add(a);
            a.start();
        }
        // Tilt around the screen's middle, not the middle of rows several screens wide.
        rows.post(() -> {
            rows.setPivotX(getWidth() / 2f - rows.getLeft());
            rows.setPivotY(rows.getHeight() / 2f);
        });
    }

    private LinearLayout.LayoutParams params(int w, int h, int gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.rightMargin = gap;
        return lp;
    }

    private View poster(String[] it, int w, int h) {
        Context ctx = getContext();
        RoundFrame face = new RoundFrame(ctx, Tv.dp(ctx, Tv.CORNER), 0xFF273443, 0, 0);
        TextView name = Tv.text(ctx, Tv.Type.CARD_TITLE);
        name.setText(it[0]);
        name.setGravity(Gravity.CENTER);
        name.setPadding(Tv.dp(ctx, 8), 0, Tv.dp(ctx, 8), 0);
        face.addView(name, new LayoutParams(-1, -1));
        if (it[1] != null) {
            ImageView img = new ImageView(ctx);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(img, new LayoutParams(-1, -1));
            ImageLoader.shared(ctx).into(img, it[1], w, null);
        }
        return face;
    }

    /** Stops the rows (when the card leaves) or starts them again. */
    void setRunning(boolean on) {
        for (ValueAnimator a : drifts) {
            if (on && a.isPaused()) a.resume();
            else if (!on && a.isRunning()) a.pause();
        }
    }

    @Override protected void onDetachedFromWindow() {
        for (ValueAnimator a : drifts) a.cancel();
        super.onDetachedFromWindow();
    }
}
