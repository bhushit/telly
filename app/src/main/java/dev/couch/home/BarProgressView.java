package dev.couch.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A slim rounded progress bar: a faint track with the watched part filled in. */
final class BarProgressView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress;

    BarProgressView(Context ctx) {
        super(ctx);
    }

    void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float r = h / 2f;
        paint.setColor(0x38FFFFFF);
        canvas.drawRoundRect(0, 0, w, h, r, r, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(0, 0, Math.max(h, w * progress), h, r, r, paint);
    }
}
