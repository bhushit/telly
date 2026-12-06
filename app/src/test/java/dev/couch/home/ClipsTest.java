package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class ClipsTest {
    @Test public void parsesLegacyYouTubeItemsAndReelsTogether() throws Exception {
        List<Discovery.Pick> picks = Clips.parse("{\"items\":["
                + "{\"key\":\"movie/1\",\"clip\":{\"id\":\"youtube\",\"long\":true}},"
                + "{\"key\":\"tv/2\",\"instagram_reel\":\"Real-Reel_2\"},"
                + "{\"key\":\"movie/3\",\"instagram_reel\":\"../../account\"}]}", Collections.emptySet());

        assertEquals("youtube", picks.get(0).clip);
        assertTrue(picks.get(0).clipLong);
        assertEquals("", picks.get(0).reel);
        assertTrue(picks.get(1).isClip());
        assertEquals("Real-Reel_2", Discovery.Pick.parse(picks.get(1).json()).reel);
        assertFalse(picks.get(2).isClip());
    }
}
