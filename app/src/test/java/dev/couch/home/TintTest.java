package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class TintTest {
    private static int[] fill(int color, int count) {
        int[] px = new int[count];
        Arrays.fill(px, color);
        return px;
    }

    @Test
    public void findsTheColourOfAWordOnAWhiteBanner() {
        // Mostly white with some red, like a red wordmark on a white tile.
        int[] px = fill(0xFFFFFFFF, 400);
        for (int i = 0; i < 60; i++) px[i] = 0xFFE50914;
        int c = Tint.dominant(px);
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        assertTrue("red should dominate, got " + Integer.toHexString(c), r > 200 && g < 60 && b < 60);
    }

    @Test
    public void liftsDarkColoursToAnEvenBrightness() {
        int c = Tint.dominant(fill(0xFF102040, 100));
        assertEquals(230, c & 0xFF);
    }

    @Test
    public void fallsBackWhenThereIsNoColour() {
        assertEquals(Tint.NEUTRAL, Tint.dominant(fill(0xFF000000, 100)));
        assertEquals(Tint.NEUTRAL, Tint.dominant(fill(0xFFFFFFFF, 100)));
        assertEquals(Tint.NEUTRAL, Tint.dominant(fill(0xFF808080, 100)));
    }
}
