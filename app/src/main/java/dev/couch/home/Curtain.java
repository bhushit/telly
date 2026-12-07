package dev.couch.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The Telly Awards' stage curtain, drawn rather than pictured: red velvet folds with light along each fold, darker at
 * the top and the floor, under a scalloped valance with a gold trim. {@link Stage} holds two panels that part to open
 * and meet to close, with the gold wordmark on them while closed.
 */
final class Curtain extends View {
    /** Velvet: the shadow in a fold, its body and the light along its crest. */
    static final int SHADOW = 0xFF3E060C, BODY = 0xFF8E1520, CREST = 0xFFC4303B;
    /** The trim and the wordmark. */
    static final int GOLD = 0xFFE3C26A, GOLD_LIGHT = 0xFFFBEBB5, GOLD_DEEP = 0xFFA87A2A;

    private final Paint folds = new Paint(), shade = new Paint(), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Which side the panel hangs from: the edge facing the middle gets a soft shadow. */
    private final boolean left;
    private final float foldPx;

    Curtain(Context ctx, boolean left, float foldDp) {
        super(ctx);
        this.left = left;
        foldPx = Tv.dp(ctx, foldDp);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        folds.setShader(new LinearGradient(0, 0, foldPx, 0, new int[] {SHADOW, BODY, CREST, BODY, SHADOW},
                new float[] {0f, .3f, .5f, .7f, 1f}, Shader.TileMode.REPEAT));
        shade.setShader(new LinearGradient(0, 0, 0, h, new int[] {0x99000000, 0x00000000, 0x00000000, 0x80000000},
                new float[] {0f, .25f, .75f, 1f}, Shader.TileMode.CLAMP));
        float inner = left ? w : 0;
        edge.setShader(new LinearGradient(inner, 0, left ? w - Tv.dp(getContext(), 30) : Tv.dp(getContext(), 30), 0,
                0x88000000, 0x00000000, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        c.drawRect(0, 0, getWidth(), getHeight(), folds);
        c.drawRect(0, 0, getWidth(), getHeight(), shade);
        c.drawRect(0, 0, getWidth(), getHeight(), edge);
    }

    /** The scalloped pelmet across the top, with a gold line along its hem. */
    static final class Valance extends View {
        private final Paint cloth = new Paint(Paint.ANTI_ALIAS_FLAG), trim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path hem = new Path();

        Valance(Context ctx) {
            super(ctx);
            trim.setStyle(Paint.Style.STROKE);
            trim.setStrokeWidth(Tv.dp(ctx, 2));
            trim.setColor(GOLD);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            cloth.setShader(new LinearGradient(0, 0, 0, h, new int[] {0xFF2A0307, BODY, SHADOW},
                    new float[] {0f, .6f, 1f}, Shader.TileMode.CLAMP));
            hem.reset();
            float scallop = Tv.dp(getContext(), 80), depth = Tv.dp(getContext(), 14), base = h - depth;
            hem.moveTo(0, 0);
            hem.lineTo(0, base);
            for (float x = 0; x < w; x += scallop) hem.quadTo(x + scallop / 2, h + depth * .4f, x + scallop, base);
            hem.lineTo(w, 0);
            hem.close();
        }

        @Override protected void onDraw(Canvas c) {
            c.drawPath(hem, cloth);
            c.save();
            c.translate(0, -Tv.dp(getContext(), 5));
            c.drawPath(hem, trim);
            c.restore();
        }
    }

    /** Gold lettering: Limelight with a light-to-deep gold run down each line. */
    static TextView gold(Context ctx, String text, float sizeDp, float spacing) {
        TextView t = new TextView(ctx) {
            @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
                super.onSizeChanged(w, h, ow, oh);
                getPaint().setShader(new LinearGradient(0, 0, 0, h, new int[] {GOLD_LIGHT, GOLD, GOLD_DEEP},
                        new float[] {0f, .55f, 1f}, Shader.TileMode.CLAMP));
            }
        };
        t.setText(text);
        t.setSingleLine(true);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        t.setTypeface(ctx.getResources().getFont(R.font.limelight));
        t.setTextColor(GOLD);
        t.setLetterSpacing(spacing);
        t.setIncludeFontPadding(false);
        t.setShadowLayer(Tv.dp(ctx, 10), 0, Tv.dp(ctx, 2), 0x99000000);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** "THE TELLY AWARDS" with Telly above it and a line beneath (the month, or a sign-off). */
    static LinearLayout wordmark(Context ctx, String under, float scale) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView telly = new ImageView(ctx);
        telly.setImageResource(R.drawable.telly);
        int size = Tv.dp(ctx, 70 * scale);
        box.addView(telly, new LinearLayout.LayoutParams(size, size));
        TextView the = gold(ctx, "THE", 16 * scale, .5f);
        the.setPadding(0, Tv.dp(ctx, 12 * scale), 0, Tv.dp(ctx, 4 * scale));
        // Each line sized to its own lettering, never squeezed to the narrowest line's width.
        box.addView(the, new LinearLayout.LayoutParams(-2, -2));
        box.addView(gold(ctx, "TELLY AWARDS", 50 * scale, .08f), new LinearLayout.LayoutParams(-2, -2));
        View rule = new View(ctx);
        rule.setBackgroundColor(GOLD);
        rule.setAlpha(.7f);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Tv.dp(ctx, 180 * scale), Math.max(1, Tv.dp(ctx, 1)));
        rp.setMargins(0, Tv.dp(ctx, 14 * scale), 0, Tv.dp(ctx, 12 * scale));
        box.addView(rule, rp);
        TextView month = gold(ctx, under.toUpperCase(java.util.Locale.US), 18 * scale, .35f);
        box.addView(month, new LinearLayout.LayoutParams(-2, -2));
        return box;
    }

    /**
     * The whole curtain: two panels, the valance and, while closed, the wordmark and a hint. Starts closed; open() parts
     * it, close() draws it shut again with new words.
     */
    static final class Stage extends FrameLayout {
        private final Curtain leftPanel, rightPanel;
        private final FrameLayout words;
        private final TextView hint;
        private boolean open;

        Stage(Context ctx, String under) {
            super(ctx);
            setClipChildren(true);
            leftPanel = new Curtain(ctx, true, 46);
            rightPanel = new Curtain(ctx, false, 46);
            addView(leftPanel, new LayoutParams(0, -1, Gravity.START));
            addView(rightPanel, new LayoutParams(0, -1, Gravity.END));
            addView(new Valance(ctx), new LayoutParams(-1, Tv.dp(ctx, 64), Gravity.TOP));
            words = new FrameLayout(ctx);
            addView(words, new LayoutParams(-1, -1));
            setWords(under);
            hint = Tv.text(ctx, Tv.Type.LABEL);
            hint.setTextColor(0xCCFBEBB5);
            hint.setLetterSpacing(.12f);
            LayoutParams hp = new LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            hp.bottomMargin = Tv.dp(ctx, Tv.SAFE_BOTTOM + 8);
            addView(hint, hp);
        }

        void setWords(String under) {
            words.removeAllViews();
            words.addView(wordmark(getContext(), under, 1f),
                    new LayoutParams(-2, -2, Gravity.CENTER));
        }

        void setHint(String text) {
            hint.setText(text == null ? "" : text.toUpperCase(java.util.Locale.US));
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            // Each panel a little over half, so they overlap in the middle when shut.
            int half = w / 2 + Tv.dp(getContext(), 20);
            leftPanel.getLayoutParams().width = half;
            rightPanel.getLayoutParams().width = half;
            leftPanel.requestLayout();
            rightPanel.requestLayout();
        }

        boolean isOpen() {
            return open;
        }

        /** Parts the curtain; {@code done} runs once it's out of the way. */
        void open(Runnable done) {
            open = true;
            setClickable(false);
            float w = getWidth() / 2f + Tv.dp(getContext(), 40);
            // A beat for the words to fade, then the panels part slowly, gathering speed and easing to a stop.
            long ms = Tv.motion() ? 2600 : 0, beat = Tv.motion() ? 450 : 0;
            android.view.animation.Interpolator part = new android.view.animation.AccelerateDecelerateInterpolator();
            words.animate().alpha(0f).setDuration(Math.min(ms, 500)).start();
            hint.animate().alpha(0f).setDuration(Math.min(ms, 400)).start();
            leftPanel.animate().translationX(-w).setStartDelay(beat).setDuration(ms).setInterpolator(part).start();
            rightPanel.animate().translationX(w).setStartDelay(beat).setDuration(ms).setInterpolator(part)
                    .withEndAction(() -> {
                        if (open) setVisibility(INVISIBLE);
                        if (done != null) done.run();
                    }).start();
        }

        /** Draws the curtain shut with new words on it. */
        void close(String under, String hintText) {
            open = false;
            setVisibility(VISIBLE);
            bringToFront();
            setWords(under);
            setHint(hintText);
            words.setAlpha(0f);
            hint.setAlpha(0f);
            long ms = Tv.motion() ? 1100 : 0;
            leftPanel.animate().translationX(0).setStartDelay(0).setDuration(ms).setInterpolator(Tv.EXIT).start();
            rightPanel.animate().translationX(0).setStartDelay(0).setDuration(ms).setInterpolator(Tv.EXIT)
                    .withEndAction(() -> {
                        words.animate().alpha(1f).setDuration(Tv.motion() ? Tv.SLOW : 0).start();
                        hint.animate().alpha(1f).setDuration(Tv.motion() ? Tv.SLOW : 0).start();
                    }).start();
        }

        /** Shows the closed curtain at once (the first thing on screen). */
        void showClosed() {
            open = false;
            setVisibility(VISIBLE);
            leftPanel.setTranslationX(0);
            rightPanel.setTranslationX(0);
            words.setAlpha(1f);
            hint.setAlpha(1f);
        }
    }
}
