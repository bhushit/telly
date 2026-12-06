package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.json.JSONObject;
import org.junit.Test;

/** Where Search says a title streams: our installed apps first, then a short note about elsewhere. */
public class DiscoveryWhereTest {
    private static final Set<String> MAX_AND_NETFLIX =
            new HashSet<>(java.util.Arrays.asList("com.wbd.stream", "com.netflix.ninja"));

    private static JSONObject us(String json) throws Exception {
        return new JSONObject("{\"results\":{\"US\":" + json + "}}");
    }

    private static String flat(String... names) {
        StringBuilder b = new StringBuilder("{\"flatrate\":[");
        for (int i = 0; i < names.length; i++) {
            String[] p = names[i].split("=");
            if (i > 0) b.append(',');
            b.append("{\"provider_id\":").append(p[1]).append(",\"provider_name\":\"").append(p[0]).append("\"}");
        }
        return b.append("]}").toString();
    }

    @Test public void installedServiceWins() throws Exception {
        Discovery.Where w = Discovery.where(us(flat("Paramount Plus=531", "HBO Max=1899")), MAX_AND_NETFLIX);
        assertEquals(Discovery.Service.MAX, w.service);
        assertEquals("", w.note);
    }

    @Test public void ourServiceNotInstalledIsNamed() throws Exception {
        Discovery.Where w = Discovery.where(us(flat("Peacock Premium=386")), MAX_AND_NETFLIX);
        assertNull(w.service);
        assertEquals("On Peacock", w.note);
    }

    @Test public void storeChannelsAreNamedByTheService() throws Exception {
        Discovery.Where w = Discovery.where(us(flat("Cinemax Apple TV channel=2000")), Collections.emptySet());
        assertEquals("On Cinemax", w.note);
        w = Discovery.where(us(flat("Starz Amazon Channel=43", "Starz=1794")), Collections.emptySet());
        assertEquals("On Starz", w.note);
        w = Discovery.where(us(flat("Paramount+ with Ads=2001")), Collections.emptySet());
        assertEquals("On Paramount+", w.note);
    }

    @Test public void freeThenRentThenNowhere() throws Exception {
        Discovery.Where free = Discovery.where(
                us("{\"ads\":[{\"provider_id\":73,\"provider_name\":\"Tubi TV\"}]}"), MAX_AND_NETFLIX);
        assertEquals("Free on Tubi TV", free.note);
        Discovery.Where rent = Discovery.where(us("{\"rent\":[{\"provider_id\":2}]}"), MAX_AND_NETFLIX);
        assertEquals("Rent or buy", rent.note);
        assertTrue(rent.rent());
        assertNull(Discovery.where(us("{}"), MAX_AND_NETFLIX));
        assertNull(Discovery.where(new JSONObject("{\"results\":{}}"), MAX_AND_NETFLIX));
    }
}
