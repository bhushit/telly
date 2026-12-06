package dev.couch.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;

/**
 * A frame whose children are clipped to its rounded shape. On screen the GPU does this from the outline;
 * a software canvas (the debug render) ignores outlines, so there the same corners are clipped with a path.
 */
final class RoundFrame extends FrameLayout {
    private final Path clip = new Path();
    private final float radius;

    RoundFrame(Context ctx, float radiusPx, int fill, int stroke, int strokePx) {
        super(ctx);
        radius = radiusPx;
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radiusPx);
        if (strokePx > 0) shape.setStroke(strokePx, stroke);
        setBackground(shape);
        setClipToOutline(true);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        clip.reset();
        clip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (canvas.isHardwareAccelerated()) {
            super.dispatchDraw(canvas);
            return;
        }
        int save = canvas.save();
        canvas.clipPath(clip);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }
}
