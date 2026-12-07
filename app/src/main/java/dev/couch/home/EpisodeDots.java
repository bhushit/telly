package dev.couch.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A season as a row of dots, one per episode, wrapping onto more rows if needed: filled for an episode we finished,
 * half filled for one we stopped partway through, an outline for one we haven't watched. Drawn in one ink, which
 * follows the row's focus (white at rest, dark on the white focused row).
 */
final class EpisodeDots extends View {
    private int[] states = new int[0];
    private int ink = 0xFFFFFFFF;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float size, gap;
    private final RectF oval = new RectF();

    EpisodeDots(Context ctx) {
        super(ctx);
        size = Tv.dp(ctx, 7);
        gap = Tv.dp(ctx, 5);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Tv.dp(ctx, 1.2f));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setStates(int[] s) {
        states = s == null ? new int[0] : s;
        requestLayout();
        invalidate();
    }

    void setInk(int color) {
        if (ink == color) return;
        ink = color;
        invalidate();
    }

    private int perRow(int width) {
        return Math.max(1, (int) ((width + gap) / (size + gap)));
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int rows = states.length == 0 ? 0 : (states.length + perRow(w) - 1) / perRow(w);
        setMeasuredDimension(w, rows == 0 ? 0 : (int) (rows * size + (rows - 1) * gap + ring.getStrokeWidth()));
    }

    @Override protected void onDraw(Canvas c) {
        int per = perRow(getWidth());
        float half = ring.getStrokeWidth() / 2;
        fill.setColor(ink);
        for (int i = 0; i < states.length; i++) {
            float x = half + (i % per) * (size + gap), y = half + (i / per) * (size + gap);
            oval.set(x, y, x + size, y + size);
            int state = states[i];
            ring.setColor(state == TitleFacts.NONE ? (ink & 0x00FFFFFF) | 0x59000000 : ink);
            if (state == TitleFacts.DONE) c.drawOval(oval, fill);
            else if (state == TitleFacts.PART) c.drawArc(oval, 90, 180, true, fill);
            c.drawOval(oval, ring);
        }
    }
}
