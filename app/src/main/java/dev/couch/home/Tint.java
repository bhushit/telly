package dev.couch.home;

/** Finds the colour a picture is "about", so the screen can glow in it. Pure Java, so it runs in unit tests. */
final class Tint {
    /** Used when a picture has no colour to speak of (black, white or grey). */
    static final int NEUTRAL = 0xFF6F86C9;

    private Tint() {}

    /**
     * The average of the pixels, each weighted by how colourful and how bright it is, so a red word on a white
     * banner comes out red rather than pink. The result is lifted to a fixed brightness so glows are even.
     */
    static int dominant(int[] pixels) {
        double r = 0, g = 0, b = 0, total = 0;
        for (int p : pixels) {
            int pr = (p >> 16) & 0xFF, pg = (p >> 8) & 0xFF, pb = p & 0xFF;
            int max = Math.max(pr, Math.max(pg, pb));
            int min = Math.min(pr, Math.min(pg, pb));
            if (max == 0) continue;
            double saturation = (max - min) / (double) max;
            double weight = saturation * saturation * (max / 255.0);
            r += pr * weight;
            g += pg * weight;
            b += pb * weight;
            total += weight;
        }
        if (total < pixels.length * 0.004) return NEUTRAL;
        double max = Math.max(r, Math.max(g, b)) / total;
        double lift = max <= 0 ? 1 : 230.0 / max;
        return 0xFF000000 | (clamp(r / total * lift) << 16) | (clamp(g / total * lift) << 8) | clamp(b / total * lift);
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
