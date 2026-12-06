package dev.couch.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * App tiles, shared by the Home row and the Apps page so both look and behave the same. A tile is a focus ring
 * (padding {@link Tv#RING}) around a 16:9 face. The face shows the app's TV banner, or its icon and name.
 */
final class Tiles {
    private Tiles() {}

    private static final int FACE = 0xFF1A1C28;
    private static final Map<String, Integer> TINTS = new HashMap<>();
    private static final int TAG_JIGGLE = R.id.tile_jiggle, TAG_MOVING = R.id.tile_moving;

    /** @param faceWidthPx the face's width; its height follows at 16:9 */
    static FrameLayout app(Context ctx, AppsRepo.App app, int faceWidthPx, View.OnFocusChangeListener extra) {
        FrameLayout ring = ring(ctx);
        RoundFrame face = face(ctx, faceWidthPx);
        ring.addView(face);
        if (app.banner != null) {
            ImageView banner = new ImageView(ctx);
            banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
            banner.setImageDrawable(copyOf(ctx, app.banner));
            face.addView(banner, new FrameLayout.LayoutParams(-1, -1));
        } else {
            face.addView(iconAndName(ctx, copyOf(ctx, app.icon), app.label), new FrameLayout.LayoutParams(-1, -1));
        }
        View shade = new View(ctx);
        shade.setBackgroundColor(0x2006070F);
        face.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int tint = tintOf(ctx, app);
            face.setOutlineSpotShadowColor(tint);
            face.setOutlineAmbientShadowColor(tint);
        }
        ring.setContentDescription(app.label);
        ring.setTag(app.pkg);
        ring.setOnFocusChangeListener(
                (v, has) -> {
                    if (!isMoving(ring)) lift(ring, has);
                    fadeTo(shade, has ? 0f : 1f);
                    if (extra != null) extra.onFocusChange(v, has);
                });
        return ring;
    }

    /** One of Couch's own tiles (Get More Apps, Settings): an icon and a label on glass. */
    static FrameLayout utility(
            Context ctx, Drawable icon, String label, int faceWidthPx, View.OnFocusChangeListener extra) {
        return utility(ctx, icon, label, faceWidthPx, extra, false);
    }

    /**
     * With {@code iconOnly}, a larger icon and no word, for an icon everyone reads (Search's magnifier). The
     * label still names the tile for screen readers.
     */
    static FrameLayout utility(Context ctx, Drawable icon, String label, int faceWidthPx,
                               View.OnFocusChangeListener extra, boolean iconOnly) {
        FrameLayout ring = ring(ctx);
        RoundFrame face = new RoundFrame(ctx, Tv.dp(ctx, Tv.CORNER), 0xFF22303C, 0x33FFFFFF, Tv.dp(ctx, 1));
        face.setLayoutParams(new FrameLayout.LayoutParams(faceWidthPx, Math.round(faceWidthPx * 9f / 16)));
        ring.addView(face);
        if (iconOnly) {
            ImageView image = new ImageView(ctx);
            image.setImageDrawable(icon);
            int size = Tv.dp(ctx, 34);
            face.addView(image, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        } else {
            face.addView(iconAndName(ctx, icon, label), new FrameLayout.LayoutParams(-1, -1));
        }
        ring.setContentDescription(label);
        ring.setOnFocusChangeListener(
                (v, has) -> {
                    lift(ring, has);
                    if (extra != null) extra.onFocusChange(v, has);
                });
        return ring;
    }

    /** Move mode, like tvOS: the tile stays lifted and wiggles until it is put down. */
    static void setMoving(FrameLayout ring, boolean moving) {
        ObjectAnimator jiggle = (ObjectAnimator) ring.getTag(TAG_JIGGLE);
        if (jiggle != null) jiggle.cancel();
        ring.setTag(TAG_JIGGLE, null);
        ring.setTag(TAG_MOVING, moving ? Boolean.TRUE : null);
        ring.setRotation(0f);
        if (!moving) {
            lift(ring, ring.hasFocus());
            return;
        }
        ring.animate().cancel();
        ring.setScaleX(1.12f);
        ring.setScaleY(1.12f);
        if (ValueAnimator.areAnimatorsEnabled()) {
            ObjectAnimator a = ObjectAnimator.ofFloat(ring, View.ROTATION, -1.4f, 1.4f);
            a.setDuration(150);
            a.setRepeatMode(ValueAnimator.REVERSE);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.start();
            ring.setTag(TAG_JIGGLE, a);
        }
    }

    static boolean isMoving(View ring) {
        return ring.getTag(TAG_MOVING) != null;
    }

    static RoundFrame faceOf(View ring) {
        return (RoundFrame) ((FrameLayout) ring).getChildAt(0);
    }

    // ---------------------------------------------------------------- parts

    /**
     * The focusable frame around a face. It lifts by {@link #lift} when focused and dips briefly while OK is held
     * down, the "click" tvOS gives a press.
     */
    static final class Ring extends FrameLayout {
        float lift = 1.1f;

        Ring(Context ctx) {
            super(ctx);
        }

        @Override
        public void setPressed(boolean pressed) {
            boolean was = isPressed();
            super.setPressed(pressed);
            if (was == pressed || isMoving(this) || !hasFocus() || !Tv.motion()) return;
            float s = pressed ? lift * .95f : lift;
            animate().scaleX(s).scaleY(s).setDuration(pressed ? 70 : 160)
                    .setInterpolator(pressed ? Tv.EXIT : Tv.ENTER).start();
        }
    }

    static Ring ring(Context ctx) {
        Ring ring = new Ring(ctx);
        // No ring: focus is the tile growing and rising on a deeper shadow, as on Apple TV. The padding stays as
        // room for the lift.
        int pad = Tv.dp(ctx, Tv.RING);
        ring.setPadding(pad, pad, pad, pad);
        ring.setClipChildren(false);
        ring.setClipToPadding(false);
        ring.setFocusable(true);
        ring.setFocusableInTouchMode(true);
        return ring;
    }

    private static RoundFrame face(Context ctx, int widthPx) {
        RoundFrame face = new RoundFrame(ctx, Tv.dp(ctx, Tv.CORNER), FACE, 0x33FFFFFF, Tv.dp(ctx, 1));
        face.setLayoutParams(new FrameLayout.LayoutParams(widthPx, Math.round(widthPx * 9f / 16)));
        return face;
    }

    private static View iconAndName(Context ctx, Drawable icon, String label) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = Tv.dp(ctx, 8);
        box.setPadding(pad, pad, pad, pad);
        if (icon != null) {
            ImageView image = new ImageView(ctx);
            image.setImageDrawable(icon);
            box.addView(image, new LinearLayout.LayoutParams(Tv.dp(ctx, 26), Tv.dp(ctx, 26)));
        }
        TextView name = Tv.text(ctx, Tv.Type.DETAIL);
        name.setTextColor(0xF2FFFFFF);
        name.setText(label);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Tv.dp(ctx, 6);
        box.addView(name, lp);
        return box;
    }

    /** Focus as depth: the tile grows a little and rises, which casts a shadow in its own colour. */
    static void lift(View ring, boolean up) {
        float s = up ? (ring instanceof Ring ? ((Ring) ring).lift : 1.1f) : 1f;
        View face = ((FrameLayout) ring).getChildAt(0);
        float z = up ? Tv.dp(ring.getContext(), 18) : 0f;
        if (ring.isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled()) {
            ring.animate().scaleX(s).scaleY(s).setDuration(160).setInterpolator(up ? Tv.ENTER : Tv.EXIT).start();
            face.animate().translationZ(z).setDuration(160).start();
        } else {
            ring.setScaleX(s);
            ring.setScaleY(s);
            face.setTranslationZ(z);
        }
    }

    private static void fadeTo(View v, float alpha) {
        if (v.isAttachedToWindow()) v.animate().alpha(alpha).setDuration(160).start();
        else v.setAlpha(alpha);
    }

    /** Drawables from the package manager are shared; each view that shows one needs its own copy. */
    static Drawable copyOf(Context ctx, Drawable d) {
        if (d == null) return null;
        Drawable.ConstantState state = d.getConstantState();
        return state == null ? d : state.newDrawable(ctx.getResources()).mutate();
    }

    private static int tintOf(Context ctx, AppsRepo.App app) {
        Integer cached = TINTS.get(app.pkg);
        if (cached != null) return cached;
        Drawable source = app.banner != null ? app.banner : app.icon;
        int tint = Tint.NEUTRAL;
        if (source != null) {
            Bitmap small = Bitmap.createBitmap(24, 14, Bitmap.Config.ARGB_8888);
            Drawable copy = copyOf(ctx, source);
            copy.setBounds(0, 0, 24, 14);
            copy.draw(new Canvas(small));
            int[] px = new int[24 * 14];
            small.getPixels(px, 0, 24, 0, 0, 24, 14);
            tint = Tint.dominant(px);
        }
        TINTS.put(app.pkg, tint);
        return tint;
    }
}
