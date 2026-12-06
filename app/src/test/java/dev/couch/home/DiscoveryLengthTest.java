package dev.couch.home;

import static org.junit.Assert.assertEquals;

import org.json.JSONObject;
import org.junit.Test;

public class DiscoveryLengthTest {
    private static String movie(String json) throws Exception {
        return Discovery.length(new JSONObject(json), false);
    }

    private static String show(String json) throws Exception {
        return Discovery.length(new JSONObject(json), true);
    }

    @Test public void movieRuntimeInHoursAndMinutes() throws Exception {
        assertEquals("1h 52m", movie("{\"runtime\":112}"));
        assertEquals("2h", movie("{\"runtime\":120}"));
        assertEquals("48m", movie("{\"runtime\":48}"));
        assertEquals("", movie("{\"runtime\":0}"));
        assertEquals("", movie("{}"));
    }

    @Test public void showSeasonsOrEpisodesWithEpisodeLength() throws Exception {
        assertEquals("3 Seasons · 45m", show("{\"number_of_seasons\":3,\"episode_run_time\":[45]}"));
        assertEquals("8 Episodes · 52m",
                show("{\"number_of_seasons\":1,\"number_of_episodes\":8,\"episode_run_time\":[],"
                        + "\"last_episode_to_air\":{\"runtime\":52}}"));
        assertEquals("2 Seasons", show("{\"number_of_seasons\":2,\"number_of_episodes\":16}"));
        assertEquals("", show("{}"));
    }

    @Test public void yearFromReleaseOrFirstAirDate() throws Exception {
        assertEquals("2024", Discovery.year(new JSONObject("{\"release_date\":\"2024-03-01\"}"), false));
        assertEquals("2019", Discovery.year(new JSONObject("{\"first_air_date\":\"2019-09-26\"}"), true));
        assertEquals("", Discovery.year(new JSONObject("{\"release_date\":\"\"}"), false));
        assertEquals("", Discovery.year(new JSONObject("{}"), true));
    }
}
