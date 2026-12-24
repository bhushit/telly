package dev.couch.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.junit.Test;

import java.io.File;
import java.util.Arrays;

public class VoiceEngineTest {
    @Test public void parsesNeedleToolCall() throws Exception {
        String sample = "{\"type\":\"call\",\"success\":true,\"function_calls\":["
                + "{\"name\":\"open_pick_tonight\",\"arguments\":{\"source\":\"watch_later\",\"genre\":\"Comedy\"}}"
                + "],\"confidence\":0.82}";
        VoiceEngine.Call call = VoiceEngine.parseNeedleResponse(sample, 1450);
        assertNotNull(call);
        assertEquals("open_pick_tonight", call.name);
        assertEquals("watch_later", call.args.getString("source"));
        assertEquals("Comedy", call.args.getString("genre"));
        assertEquals("Needle", call.engine);
        assertEquals(0.82, call.confidence, 0.001);

        VoiceEngine.Result res = new VoiceEngine.Result("Show me comedy trailers", 450, call);
        assertEquals("Needle · 1.9s · 82%", res.badge());
    }

    @Test public void parsesGeminiFunctionCall() throws Exception {
        String sample = "{\"candidates\":[{\"content\":{\"parts\":[{\"functionCall\":"
                + "{\"name\":\"open_app\",\"args\":{\"app_name\":\"Netflix\"}}}]}}]}";
        VoiceEngine.Call call = VoiceEngine.parseGeminiResponse(sample, 620);
        assertNotNull(call);
        assertEquals("open_app", call.name);
        assertEquals("Netflix", call.args.getString("app_name"));
        assertEquals("Gemini", call.engine);
    }

    @Test public void buildsFixedEnumTools() throws Exception {
        JSONArray tools = VoiceEngine.buildToolsJson(Arrays.asList("Netflix", "Hulu"));
        assertEquals(4, tools.length());
        assertEquals("open_app", tools.getJSONObject(0).getString("name"));
    }

    @Test public void writesValidRiffWavHeader() throws Exception {
        File tmp = File.createTempFile("telly-voice", ".wav");
        try {
            short[] pcm = new short[160];
            VoiceEngine.writeWav(tmp, pcm, pcm.length, 16000);
            assertEquals(44 + 320, tmp.length());
            assertTrue(tmp.length() > 44);
        } finally {
            tmp.delete();
        }
    }
}
