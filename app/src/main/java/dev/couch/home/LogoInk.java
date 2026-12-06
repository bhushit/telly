package dev.couch.home;

import android.graphics.Bitmap;

/** Decides whether a title treatment is too dark to read over the hero scrim. */
final class LogoInk {
    private LogoInk() {}

    static boolean isDark(Bitmap logo) {
        Bitmap small = Bitmap.createScaledBitmap(logo, 48, Math.max(1, 48 * logo.getHeight() / Math.max(1, logo.getWidth())), true);
        int[] px = new int[small.getWidth() * small.getHeight()];
        small.getPixels(px, 0, small.getWidth(), 0, 0, small.getWidth(), small.getHeight());
        if (small != logo) small.recycle();
        return isDark(px);
    }

    /** Alpha-weighted mean luminance of the visible pixels, below a third of full white. */
    static boolean isDark(int[] argb) {
        double sum = 0, weight = 0;
        for (int c : argb) {
            int a = c >>> 24;
            if (a < 32) continue;
            double r = (c >> 16 & 255) / 255.0, g = (c >> 8 & 255) / 255.0, b = (c & 255) / 255.0;
            double w = a / 255.0;
            sum += w * (0.2126 * r + 0.7152 * g + 0.0722 * b);
            weight += w;
        }
        return weight > 0 && sum / weight < 0.34;
    }
}
