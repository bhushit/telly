package dev.couch.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.widget.TextView;

/**
 * Couch's design tokens, taken from the Apple TV hero and tvOS rows. The rules and their reasons
 * are in couch/DESIGN.md. Values are dp on the onn's 960 × 540 dp (1080p) surface.
 *
 * <p>Build new screens from these. If a screen needs a value that is not here, add it here and to
 * DESIGN.md rather than inlining a one-off number.
 */
final class Tv {
    private Tv() {}

    // ---------------------------------------------------------------- layout

    /** Left and right margin. Every text block and every row's first face starts here. */
    static final int INSET = 44;
    /** Between neighbouring faces in any row, app tiles and cards alike. */
    static final int GAP = 16;
    /** The focus ring's inset around a face. Rings sit outside the alignment line. */
    static final int RING = 4;
    /** Extra room at row ends for a lifted tile. */
    static final int LIFT = 7;
    /** How much of the next row shows at the bottom of the screen. */
    static final int PEEK = 26;
    /** Above a section header, beyond the row's own padding. */
    static final int SECTION = 12;
    /** Bottom margin when a row is fully open. */
    static final int SAFE_BOTTOM = 28;
    /** Between a card's face and its caption. */
    static final int CAPTION_GAP = 8;
    /** Review score marks and the gap between a mark and its number. */
    static final int IMDB_SCORE_ICON = 12, AUDIENCE_SCORE_ICON = 14, SCORE_ICON_GAP = 4;
    /** Top of a page's title. */
    static final int PAGE_TOP = 30;
    /** Corner radius of tile faces and cards. */
    static final int CORNER = 14;
    /** Height of round and pill buttons. */
    static final int BUTTON = 34;
    /** A key on the Search keyboard, square. Keys sit {@code KEY + KEY_GAP} apart. */
    static final int KEY = 30, KEY_GAP = 4;
    /** Poster width in Search (2:3, so 168 tall), and a person's round photo. */
    static final int POSTER = 112, AVATAR = 88;
    /** Space for Instagram's player chrome, and the size of a phone handoff code. */
    static final int REEL_CHROME = 80, REEL_QR = 144;
    static final int PLAYER_BACKGROUND = 0xFF000000;
    /** Pick Tonight: the trailer box's width (16:9), and the text column beside it. */
    static final int PREVIEW = 496, PREVIEW_COPY = 320;
    /** A side sheet listing a card's items, such as Watch History's viewings of one show. */
    /** The app icon's ground: Telly's flat face is black on white. */
    static final int TELLY_ICON_FILL = 0xFFFFFFFF;
    /** Telly Voice: room in the bar for Telly's face, and how far the face's frame reaches below the bar. */
    static final int VOICE_FACE_ROOM = 92, VOICE_FACE_DROP = 24;
    /** Test mode's banner: a dark pill and a small red dot (see TestMode). */
    static final int TESTING_FILL = 0xB3000000, TESTING_DOT = 0xFFE5484D;
    static final int SHEET = 380;
    /** A side sheet's fill (solid, so the page doesn't read through) and the dim over the page behind it. */
    static final int SHEET_FILL = 0xFA1B2028, SHEET_SCRIM = 0x8C000000;
    /** A title logo on a Telly Awards card: bigger than the hero's, since it's the card's one subject. */
    static final int STORY_LOGO_W = 360, STORY_LOGO_H = 110;

    /** Face width when {@code count} faces exactly span the column between the insets. */
    static int faceWidth(int screenWidthDp, int count) {
        return (screenWidthDp - 2 * INSET - (count - 1) * GAP) / count;
    }

    // ---------------------------------------------------------------- type

    /**
     * The type ladder. Each step down is quieter by size, weight or opacity, never by size alone.
     * Three weights: display bold for titles, semibold for labels, medium for reading text.
     */
    enum Type {
        /** Page title such as "Apps" or "Settings". */
        PAGE(26, R.font.inter_display_bold, 0xFFFFFFFF),
        /** Typeset title when there is no title logo. */
        TITLE(30, R.font.inter_display_bold, 0xFFFFFFFF),
        /** A host's line on a Telly Awards card, in the awards lettering: "17 hours on the sofa." */
        LINE(44, R.font.limelight, 0xFFFFFFFF),
        /** The sentence beneath a host's line: what it means, warmly. */
        ASIDE(17, R.font.inter_medium, 0xD9FFFFFF),
        /** A letter on the Search keyboard. */
        KEY(17, R.font.inter_medium, 0xEBFFFFFF),
        /** Section header such as "Continue Watching". */
        HEADER(16, R.font.inter_semibold, 0xFFFFFFFF),
        /** Card title, shown beneath the focused card. */
        CARD_TITLE(14, R.font.inter_semibold, 0xFFFFFFFF),
        /** A settings row's name. Its value uses BODY. */
        ROW(14, R.font.inter_semibold, 0xFFFFFFFF),
        /** "TV Show · Crime · Thriller": brighter and bolder than the description below it. */
        META(13, R.font.inter_semibold, 0xEBFFFFFF),
        /** Button label. Colour flips to dark ink on focus. */
        BUTTON(13, R.font.inter_semibold, 0xFFFFFFFF),
        /** Description and logline, at most two lines. */
        BODY(13, R.font.inter_medium, 0xC7FFFFFF),
        /** Card detail such as "S1 · E9 · 27m left", beneath the card title. */
        DETAIL(12, R.font.inter_medium, 0xC7FFFFFF),
        /** Quiet label: settings group names, menu titles, hints. */
        LABEL(12, R.font.inter_semibold, 0x99FFFFFF),
        /** Timely badge such as "New Episode Friday". */
        BADGE(11, R.font.inter_semibold, 0xFFFFFFFF),
        /** Outlined rating box such as TV-MA. */
        RATING(9, R.font.inter_semibold, 0xD9FFFFFF);

        final float size;
        final int font, color;

        Type(float size, int font, int color) {
            this.size = size;
            this.font = font;
            this.color = color;
        }
    }

    static TextView text(Context ctx, Type type) {
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, type.size);
        t.setTextColor(type.color);
        t.setTypeface(ctx.getResources().getFont(type.font));
        t.setIncludeFontPadding(false);
        return t;
    }

    // ---------------------------------------------------------------- motion

    /**
     * Motion, as tvOS uses it: quick for focus, standard for things appearing, slow for artwork. Entering eases
     * out (fast, then settling); leaving eases in and is a little quicker, so the next thing never waits.
     */
    static final long QUICK = 120, STANDARD = 240, SLOW = 420, CALM = 800;

    static final android.view.animation.Interpolator ENTER =
            new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f);
    static final android.view.animation.Interpolator EXIT =
            new android.view.animation.PathInterpolator(.4f, 0f, 1f, 1f);

    /** False when the person has turned animations off; then every change is immediate. */
    static boolean motion() {
        return android.animation.ValueAnimator.areAnimatorsEnabled();
    }

    /** Fades a view in, rising {@code riseDp} into place. */
    static void enter(android.view.View v, float riseDp, long duration) {
        v.animate().cancel();
        v.setVisibility(android.view.View.VISIBLE);
        if (!motion() || !v.isAttachedToWindow()) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), riseDp));
        v.animate().alpha(1f).translationY(0f).setDuration(duration).setInterpolator(ENTER).withLayer().start();
    }

    /** Fades a view out, then removes it from layout. */
    static void leave(android.view.View v, long duration) {
        v.animate().cancel();
        if (!motion() || !v.isAttachedToWindow() || v.getVisibility() != android.view.View.VISIBLE) {
            v.setVisibility(android.view.View.GONE);
            return;
        }
        v.animate().alpha(0f).setDuration(duration).setInterpolator(EXIT).withLayer()
                .withEndAction(() -> {
                    v.setVisibility(android.view.View.GONE);
                    v.setAlpha(1f);
                }).start();
    }

    /** Paints a control between rest (0) and focused (1). */
    interface FocusPaint {
        void apply(float focus);
    }

    /**
     * Animates a control's focus colours from wherever they are now, so a quick pass across a row never
     * flashes. Colours only: focus never changes a control's size.
     */
    static void focus(android.view.View v, boolean focused, FocusPaint paint) {
        Object tag = v.getTag(R.id.tv_focus);
        float from = tag instanceof Float ? (Float) tag : (focused ? 0f : 1f);
        float to = focused ? 1f : 0f;
        Object running = v.getTag(R.id.tv_focus_anim);
        if (running instanceof android.animation.ValueAnimator) ((android.animation.ValueAnimator) running).cancel();
        if (!motion() || !v.isAttachedToWindow()) {
            v.setTag(R.id.tv_focus, to);
            paint.apply(to);
            return;
        }
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(from, to);
        a.setDuration(QUICK);
        a.setInterpolator(focused ? ENTER : EXIT);
        a.addUpdateListener(an -> {
            float f = (float) an.getAnimatedValue();
            v.setTag(R.id.tv_focus, f);
            paint.apply(f);
        });
        v.setTag(R.id.tv_focus_anim, a);
        a.start();
    }

    /** The colour {@code f} of the way from {@code a} to {@code b}. */
    static int blend(int a, int b, float f) {
        return (int) new android.animation.ArgbEvaluator().evaluate(f, a, b);
    }

    // ---------------------------------------------------------------- surfaces and focus

    /** Translucent glass behind a resting button or badge. */
    static final int GLASS = 0x400B0E13, GLASS_EDGE = 0x4DFFFFFF;
    /** A focused button: solid near-white with dark ink. */
    static final int FOCUS_FILL = 0xFFF5F5F7, FOCUS_INK = 0xFF15181D;
    /** A chosen option at rest, such as a Pick Tonight shelf: a soft white wash. */
    static final int CHOSEN = 0x33FFFFFF;

    /**
     * A button's background. Focus changes colour only, never size, so a focused button never
     * spills outside the space it occupies.
     */
    static GradientDrawable buttonSurface(Context ctx, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 24));
        bg.setColor(focused ? FOCUS_FILL : GLASS);
        if (!focused) bg.setStroke(Math.max(1, dp(ctx, .75f)), GLASS_EDGE);
        return bg;
    }

    /** Pick Tonight's card: a royal purple deepening into night. */
    static GradientDrawable pickSurface(Context ctx) {
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[] {0xFF7B4FD0, 0xFF4A2A96, 0xFF221447});
        bg.setCornerRadius(dp(ctx, CORNER));
        return bg;
    }

    /** Background of full-screen pages (Apps, Settings): Home's deep blue, a step darker. */
    static GradientDrawable pageBackground() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[] {0xFF1B2C37, 0xFF0F1823, 0xFF090D14});
    }

    /** A floating panel: context menus and toasts. */
    static GradientDrawable panel(Context ctx, float radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, radiusDp));
        bg.setColor(0xF51B222C);
        bg.setStroke(Math.max(1, dp(ctx, .75f)), 0x26FFFFFF);
        return bg;
    }

    /** A list row or menu item: transparent at rest, solid white when focused. */
    static GradientDrawable rowSurface(Context ctx, boolean focused, int restColor) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 12));
        bg.setColor(focused ? FOCUS_FILL : restColor);
        return bg;
    }

    /** Focus paint for a pill or round button: glass at rest, solid white with dark ink when focused. */
    static FocusPaint buttonPaint(android.view.View button, android.widget.ImageView glyph,
                                  android.widget.TextView label) {
        Context ctx = button.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 24));
        button.setBackground(bg);
        int edge = Math.max(1, dp(ctx, .75f));
        return f -> {
            bg.setColor(blend(GLASS, FOCUS_FILL, f));
            bg.setStroke(edge, blend(GLASS_EDGE, GLASS_EDGE & 0x00FFFFFF, f));
            int ink = blend(0xFFFFFFFF, FOCUS_INK, f);
            if (glyph != null) glyph.setImageTintList(android.content.res.ColorStateList.valueOf(ink));
            if (label != null) label.setTextColor(ink);
        };
    }

    static int ink(boolean focused) {
        return focused ? FOCUS_INK : 0xFFFFFFFF;
    }

    static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
