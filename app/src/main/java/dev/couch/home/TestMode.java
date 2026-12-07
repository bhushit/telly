package dev.couch.home;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Test mode, switched on over adb while an agent tests on the TV, so nobody at home is caught out: Telly's own
 * trailers play muted, and a small pill in the bottom-right corner says the TV is being tested. The pill is drawn by
 * the Home Button helper ({@link HomeRedirect}) as an accessibility overlay, so it shows over other apps too. The
 * remote's mute key can't do the muting: with the TV awake it toggles the TV's own mute over HDMI-CEC, which can't be
 * read back. Test mode switches itself off after two hours, so a forgotten test never leaves trailers silent.
 */
final class TestMode {
    private static final long MAX_MS = 2 * 60 * 60 * 1000L;
    private static final String PREFS = "testing", UNTIL = "until";

    private TestMode() {}

    static boolean on(Context ctx) {
        return System.currentTimeMillis() < until(ctx);
    }

    /** When it switches itself off (0 when off). */
    static long until(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(UNTIL, 0);
    }

    static void set(Context ctx, boolean on) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(UNTIL, on ? System.currentTimeMillis() + MAX_MS : 0).commit();
        HomeRedirect.testModeChanged();
    }

    /** The pill: a small red dot and "Telly is being tested", quiet enough to sit over any screen. */
    static View banner(Context ctx) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Tv.dp(ctx, 12));
        bg.setColor(Tv.TESTING_FILL);
        pill.setBackground(bg);
        pill.setPadding(Tv.dp(ctx, 9), Tv.dp(ctx, 4), Tv.dp(ctx, 10), Tv.dp(ctx, 4));
        View dot = new View(ctx);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Tv.TESTING_DOT);
        dot.setBackground(d);
        int size = Tv.dp(ctx, 6);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(size, size);
        dp.rightMargin = Tv.dp(ctx, 6);
        pill.addView(dot, dp);
        TextView words = Tv.text(ctx, Tv.Type.LABEL);
        words.setText("Telly is being tested");
        words.setSingleLine(true);
        pill.addView(words);
        return pill;
    }
}
