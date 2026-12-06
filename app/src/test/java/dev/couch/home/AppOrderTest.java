package dev.couch.home;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class AppOrderTest {
    private static final List<String> INSTALLED = Arrays.asList("a", "b", "c", "d");

    private static Map<String, Long> used(Object... pairs) {
        Map<String, Long> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], ((Integer) pairs[i + 1]).longValue());
        return m;
    }

    @Test
    public void showsEverythingWhenUsageIsUnknown() {
        assertEquals(INSTALLED, AppOrder.arrange(INSTALLED, Collections.emptyList(), Collections.emptySet(), null));
    }

    @Test
    public void showsOnlyAppsInUseMostRecentFirst() {
        assertEquals(Arrays.asList("d", "b"),
                AppOrder.arrange(INSTALLED, Collections.emptyList(), Collections.emptySet(), used("b", 10, "d", 20)));
    }

    @Test
    public void keepsPlacedAppsFirstEvenWhenUnused() {
        assertEquals(Arrays.asList("c", "a", "d", "b"),
                AppOrder.arrange(INSTALLED, Arrays.asList("c", "a"), Collections.emptySet(), used("b", 10, "d", 20)));
    }

    @Test
    public void dropsRemovedAndUninstalledApps() {
        assertEquals(Arrays.asList("c", "a"),
                AppOrder.arrange(INSTALLED, Arrays.asList("c", "gone", "b", "a", "c"), Collections.singleton("b"),
                        used("b", 10)));
    }

    @Test
    public void neverLeavesHomeEmpty() {
        assertEquals(INSTALLED,
                AppOrder.arrange(INSTALLED, Collections.emptyList(), Collections.emptySet(), used()));
        assertEquals(Arrays.asList("a", "c", "d"),
                AppOrder.arrange(INSTALLED, Collections.emptyList(), Collections.singleton("b"), used("b", 10)));
    }

    @Test
    public void anEditedRowIsExactlyThePersonsList() {
        assertEquals(Arrays.asList("c", "a"),
                AppOrder.arrange(INSTALLED, Arrays.asList("c", "gone", "a"), Collections.emptySet(),
                        used("b", 10, "d", 20), true));
        assertEquals(Collections.emptyList(),
                AppOrder.arrange(INSTALLED, Collections.emptyList(), Collections.emptySet(), used("b", 10), true));
    }

    @Test
    public void movesWithinTheRowAndStopsAtTheEnds() {
        assertEquals(Arrays.asList("b", "a", "c", "d"), AppOrder.move(INSTALLED, "a", 1));
        assertEquals(Arrays.asList("a", "c", "b", "d"), AppOrder.move(INSTALLED, "c", -1));
        assertEquals(INSTALLED, AppOrder.move(INSTALLED, "a", -1));
        assertEquals(INSTALLED, AppOrder.move(INSTALLED, "d", 1));
        assertEquals(INSTALLED, AppOrder.move(INSTALLED, "missing", 1));
    }
}
