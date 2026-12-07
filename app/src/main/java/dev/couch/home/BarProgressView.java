package dev.couch.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A slim rounded progress bar: a faint track with the watched part filled in. */
final class BarProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress;
    /** The fill's colour; the track is the same colour, faint. Follows a focused row's ink. */
    private int ink = 0xFFFFFFFF;

    BarProgressView(Context ctx) {
        super(ctx);
    }

    void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    void setInk(int color) {
        if (ink == color) return;
        ink = color;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        paint.setColor((ink & 0x00FFFFFF) | 0x38000000);
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        if (progress <= 0f) return;
        paint.setColor(ink);
        canvas.drawRoundRect(0, 0, Math.max(h, w * progress), h, r, r, paint);
    }
}
