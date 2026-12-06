package dev.couch.home;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.HashMap;
import java.util.Map;

/**
 * Lets tiles glide to their new places when a row or grid is rebuilt (an app moved, added or removed) instead of
 * jumping. Tiles are matched by tag across the rebuild, even between sections, so an app added to Home travels
 * from More Apps up into On Home.
 */
final class Reflow {
    private Reflow() {}

    /** Where each tagged tile is on screen now. */
    static Map<Object, int[]> capture(ViewGroup... groups) {
        Map<Object, int[]> where = new HashMap<>();
        for (ViewGroup g : groups) {
            if (g == null || !g.isShown()) continue;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c.getTag() == null) continue;
                int[] p = new int[2];
                c.getLocationOnScreen(p);
                where.put(c.getTag(), p);
            }
        }
        return where;
    }

    /** After the next layout, moves each tile from where it was to where it now is; new tiles fade in. */
    static void play(View root, Map<Object, int[]> before, ViewGroup... groups) {
        if (before.isEmpty() || !Tv.motion()) return;
        ViewTreeObserver vto = root.getViewTreeObserver();
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                for (ViewGroup g : groups) {
                    if (g == null || !g.isShown()) continue;
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (c.getTag() == null) continue;
                        int[] was = before.get(c.getTag());
                        if (was == null) {
                            c.setAlpha(0f);
                            c.animate().alpha(1f).setDuration(Tv.STANDARD).setInterpolator(Tv.ENTER).start();
                            continue;
                        }
                        int[] now = new int[2];
                        c.getLocationOnScreen(now);
                        float dx = was[0] - now[0], dy = was[1] - now[1];
                        if (Math.abs(dx) < 1 && Math.abs(dy) < 1) continue;
                        c.setTranslationX(dx);
                        c.setTranslationY(dy);
                        c.animate().translationX(0f).translationY(0f).setDuration(260).setInterpolator(Tv.ENTER)
                                .start();
                    }
                }
                return true;
            }
        });
    }
}
