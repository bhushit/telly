package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * On-device + hybrid voice engine for Telly:
 * - Whistle (16.9 MB, Cactus Compute) transcribes 16 kHz mono WAV speech on-device.
 * - Needle 3 (35.3 MB, Cactus Compute) routes transcripts to Telly tool calls on-device via a warm local server.
 * - Gemini Flash (cloud) handles low-confidence Hybrid fallbacks or Cloud mode when GEMINI_API_KEY is configured.
 */
final class VoiceEngine {
    private static final String TAG = "CouchVoice";
    private static final int PORT = 18765;
    static final double HYBRID_THRESHOLD = 0.50;

    private static final String WHISTLE_URL =
            "https://huggingface.co/Cactus-Compute/whistle/resolve/main/whistle.cact";
    private static final String NEEDLE_URL =
            "https://huggingface.co/Cactus-Compute/needle3/resolve/main/needle3.cact";

    enum Mode {
        HYBRID("hybrid", "Hybrid · Needle → Gemini"),
        ON_DEVICE("on_device", "On-device · Whistle + Needle"),
        CLOUD("cloud", "Cloud · Whistle + Gemini");

        final String id, label;
        Mode(String id, String label) {
            this.id = id;
            this.label = label;
        }

        static Mode of(String id) {
            for (Mode m : values()) if (m.id.equals(id)) return m;
            return HYBRID;
        }
    }

    static final class Call {
        final String name;
        final JSONObject args;
        final double confidence;
        final String engine;
        final long ms;

        Call(String name, JSONObject args, double confidence, String engine, long ms) {
            this.name = name;
            this.args = args == null ? new JSONObject() : args;
            this.confidence = confidence;
            this.engine = engine;
            this.ms = ms;
        }
    }

    static final class Result {
        final String transcript;
        final long sttMs;
        final Call call;

        Result(String transcript, long sttMs, Call call) {
            this.transcript = transcript;
            this.sttMs = sttMs;
            this.call = call;
        }

        String badge() {
            if (call == null) return String.format(java.util.Locale.US, "Whistle %.1fs", sttMs / 1000.0);
            String base = call.engine + " · " + String.format(java.util.Locale.US, "%.1fs", (sttMs + call.ms) / 1000.0);
            if ("Needle".equals(call.engine) && call.confidence > 0)
                base += " · " + Math.round(call.confidence * 100) + "%";
            return base;
        }
    }

    interface Status {
        void onStatus(String message);
    }

    private static Process server;
    private static String serverToolsHash = "";

    private VoiceEngine() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("voice", Context.MODE_PRIVATE);
    }

    static Mode mode(Context ctx) {
        return Mode.of(prefs(ctx).getString("mode", Mode.HYBRID.id));
    }

    static void setMode(Context ctx, Mode mode) {
        prefs(ctx).edit().putString("mode", mode.id).apply();
    }

    static boolean hasGeminiKey() {
        return !BuildConfig.GEMINI_KEY.isEmpty();
    }

    /** True when Telly is set as the TV's default Assistant (remote Mic button). */
    static boolean isAssistant(Context ctx) {
        String a = Settings.Secure.getString(ctx.getContentResolver(), "assistant");
        String v = Settings.Secure.getString(ctx.getContentResolver(), "voice_interaction_service");
        String pkg = ctx.getPackageName();
        return (a != null && a.contains(pkg)) || (v != null && v.contains(pkg));
    }

    static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "voice");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File binary(Context ctx) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, "libcactus_bin.so");
    }

    static boolean modelsReady(Context ctx, Mode m) {
        File d = dir(ctx);
        boolean whistle = new File(d, "whistle.cact").length() > 1_000_000;
        if (m == Mode.CLOUD) return whistle;
        return whistle && new File(d, "needle3.cact").length() > 1_000_000;
    }

    /** Downloads missing Cactus model files into app-private storage. Blocking; call off main thread. */
    static synchronized void ensureModels(Context ctx, Mode m, Status status) throws IOException {
        File d = dir(ctx);
        File whistle = new File(d, "whistle.cact");
        if (whistle.length() < 1_000_000) {
            if (status != null) status.onStatus("Downloading Whistle (17 MB)…");
            download(WHISTLE_URL, whistle);
        }
        if (m != Mode.CLOUD) {
            File needle = new File(d, "needle3.cact");
            if (needle.length() < 1_000_000) {
                if (status != null) status.onStatus("Downloading Needle 3 (35 MB)…");
                download(NEEDLE_URL, needle);
            }
        }
    }

    private static void download(String url, File dest) throws IOException {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(60_000);
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        } finally {
            c.disconnect();
        }
        if (!tmp.renameTo(dest)) throw new IOException("Could not move " + tmp + " to " + dest);
    }

    /** Writes Telly's fixed-enum tool schema and vocabulary-boost keywords for Whistle. */
    static String writeToolsAndKeywords(Context ctx) throws IOException, JSONException {
        File d = dir(ctx);
        List<String> appNames = new ArrayList<>();
        Set<String> seenApps = new LinkedHashSet<>();
        for (AppsRepo.App a : AppsRepo.load(ctx)) {
            if (a.label != null && !a.label.trim().isEmpty() && seenApps.add(a.label.trim()))
                appNames.add(a.label.trim());
        }
        if (appNames.isEmpty()) {
            appNames.add("Netflix");
            appNames.add("Prime Video");
            appNames.add("Hulu");
            appNames.add("Disney+");
            appNames.add("HBO Max");
            appNames.add("Apple TV");
            appNames.add("YouTube");
        }
        String toolsJson = buildToolsJson(appNames).toString();
        writeString(new File(d, "tools.json"), toolsJson);

        StringBuilder kw = new StringBuilder();
        for (String fixed : new String[] {
                "Watch Later", "Pick Tonight", "In Theatres", "Coming Soon", "Watch History", "Continue Watching"
        }) kw.append(fixed).append('\n');
        for (String app : appNames) kw.append(app).append('\n');
        int added = 0;
        for (Discovery.Pick p : Discovery.stored(ctx, "saved")) {
            if (added++ >= 30) break;
            kw.append(p.title).append('\n');
        }
        for (Discovery.Pick p : Clips.cached(ctx)) {
            if (added++ >= 50) break;
            kw.append(p.title).append('\n');
        }
        writeString(new File(d, "keywords.txt"), kw.toString());
        return toolsJson;
    }

    static JSONArray buildToolsJson(List<String> appNames) throws JSONException {
        JSONArray tools = new JSONArray();

        tools.put(new JSONObject()
                .put("name", "open_app")
                .put("description", "Open a streaming app on the TV.")
                .put("parameters", new JSONObject()
                        .put("type", "object")
                        .put("properties", new JSONObject()
                                .put("app_name", new JSONObject()
                                        .put("type", "string")
                                        .put("enum", new JSONArray(appNames))))
                        .put("required", new JSONArray().put("app_name"))));

        tools.put(new JSONObject()
                .put("name", "search_title")
                .put("description", "Search for a specific movie, TV show, or actor by name.")
                .put("parameters", new JSONObject()
                        .put("type", "object")
                        .put("properties", new JSONObject()
                                .put("query", new JSONObject()
                                        .put("type", "string")
                                        .put("description", "Movie, show, or person name")))
                        .put("required", new JSONArray().put("query"))));

        tools.put(new JSONObject()
                .put("name", "open_pick_tonight")
                .put("description", "Open Pick Tonight to watch trailers, optionally filtered by source, kind, or genre.")
                .put("parameters", new JSONObject()
                        .put("type", "object")
                        .put("properties", new JSONObject()
                                .put("source", new JSONObject()
                                        .put("type", "string")
                                        .put("enum", new JSONArray()
                                                .put("everything").put("watch_later").put("new_and_popular")
                                                .put("in_theatres").put("coming_soon")))
                                .put("kind", new JSONObject()
                                        .put("type", "string")
                                        .put("enum", new JSONArray().put("both").put("movies").put("shows")))
                                .put("genre", new JSONObject()
                                        .put("type", "string")
                                        .put("enum", new JSONArray()
                                                .put("Action & Adventure").put("Comedy").put("Drama")
                                                .put("Crime & Thriller").put("Horror").put("Sci-Fi & Fantasy")
                                                .put("Romance").put("Animation & Family").put("Documentary"))))));

        tools.put(new JSONObject()
                .put("name", "open_section")
                .put("description", "Open a Telly page or home row: watch_history, settings, home, continue_watching, watch_later, in_theatres, or coming_soon.")
                .put("parameters", new JSONObject()
                        .put("type", "object")
                        .put("properties", new JSONObject()
                                .put("section", new JSONObject()
                                        .put("type", "string")
                                        .put("enum", new JSONArray()
                                                .put("home").put("continue_watching").put("watch_later")
                                                .put("in_theatres").put("coming_soon")
                                                .put("watch_history").put("settings"))))
                        .put("required", new JSONArray().put("section"))));

        return tools;
    }

    /** Starts the warm local Needle 3 server if needed. Blocking; call off main thread. */
    static synchronized void warmNeedle(Context ctx, String toolsJson) throws IOException {
        File bin = binary(ctx);
        if (!bin.exists()) throw new IOException("Cactus binary missing: " + bin);
        File d = dir(ctx);
        File needle = new File(d, "needle3.cact");
        if (needle.length() < 1_000_000) return;

        String hash = Integer.toHexString(toolsJson.hashCode());
        if (server != null && server.isAlive() && hash.equals(serverToolsHash)) return;
        if (server != null) {
            server.destroy();
            server = null;
        }
        ProcessBuilder pb = new ProcessBuilder(
                bin.getAbsolutePath(),
                "--model", needle.getAbsolutePath(),
                "--tools", new File(d, "tools.json").getAbsolutePath(),
                "--tool-index", new File(d, "tools.idx").getAbsolutePath(),
                "--serve",
                "--port", String.valueOf(PORT));
        pb.directory(d);
        pb.redirectErrorStream(true);
        server = pb.start();
        serverToolsHash = hash;
        // Wait up to 8s for the local HTTP server to accept connections.
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline && server.isAlive()) {
            try {
                postJson("http://127.0.0.1:" + PORT + "/reset", "{}");
                Log.i(TAG, "Needle 3 server warm on port " + PORT);
                return;
            } catch (IOException waiting) {
                try { Thread.sleep(200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        }
    }

    /** Transcribes a 16 kHz mono WAV file using Whistle on-device. */
    static String transcribe(Context ctx, File wav) throws IOException, JSONException {
        File bin = binary(ctx);
        File d = dir(ctx);
        ProcessBuilder pb = new ProcessBuilder(
                bin.getAbsolutePath(),
                "--model", new File(d, "whistle.cact").getAbsolutePath(),
                "--audio", wav.getAbsolutePath(),
                "--audio-language", "en",
                "--audio-keywords", new File(d, "keywords.txt").getAbsolutePath());
        pb.directory(d);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = readAll(p.getInputStream());
        try { p.waitFor(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        int brace = out.indexOf('{');
        if (brace < 0) throw new IOException("Whistle output: " + out);
        JSONObject json = new JSONObject(out.substring(brace));
        return json.optString("text", "").trim();
    }

    /** Routes a spoken transcript according to the chosen Mode (Hybrid, On-device, Cloud). */
    static Result route(Context ctx, String transcript, long sttMs, Mode mode, String toolsJson) {
        if (transcript == null || transcript.trim().isEmpty()) return new Result("", sttMs, null);
        String text = transcript.trim();

        Call needleCall = null;
        if (mode == Mode.ON_DEVICE || mode == Mode.HYBRID) {
            try {
                warmNeedle(ctx, toolsJson);
                long t0 = System.currentTimeMillis();
                postJson("http://127.0.0.1:" + PORT + "/reset", "{}");
                String resp = postJson("http://127.0.0.1:" + PORT + "/complete",
                        new JSONObject().put("input", text).toString());
                needleCall = parseNeedleResponse(resp, System.currentTimeMillis() - t0);
            } catch (Exception e) {
                Log.w(TAG, "Needle routing failed: " + e.getMessage());
            }
        }

        if (mode == Mode.ON_DEVICE) {
            return new Result(text, sttMs, needleCall != null ? needleCall : searchFallback(text));
        }
        if (mode == Mode.HYBRID && needleCall != null && needleCall.confidence >= HYBRID_THRESHOLD) {
            return new Result(text, sttMs, needleCall);
        }

        // Cloud mode or Hybrid low-confidence fallback -> Gemini Flash when API key is present.
        if (hasGeminiKey()) {
            try {
                long t0 = System.currentTimeMillis();
                Call geminiCall = queryGemini(text, new JSONArray(toolsJson), System.currentTimeMillis() - t0);
                if (geminiCall != null) return new Result(text, sttMs, geminiCall);
            } catch (Exception e) {
                Log.w(TAG, "Gemini routing failed: " + e.getMessage());
            }
        }
        return new Result(text, sttMs, needleCall != null ? needleCall : searchFallback(text));
    }

    private static Call searchFallback(String text) {
        try {
            return new Call("search_title", new JSONObject().put("query", text), 1.0, "Search", 0);
        } catch (JSONException e) {
            return null;
        }
    }

    static Call parseNeedleResponse(String json, long ms) throws JSONException {
        JSONObject obj = new JSONObject(json);
        JSONArray calls = obj.optJSONArray("function_calls");
        if (calls == null || calls.length() == 0) return null;
        JSONObject first = calls.getJSONObject(0);
        String name = first.optString("name", "");
        if (name.isEmpty()) return null;
        return new Call(name, first.optJSONObject("arguments"), obj.optDouble("confidence", 0.0), "Needle", ms);
    }

    private static Call queryGemini(String prompt, JSONArray tools, long ignored) throws Exception {
        long t0 = System.currentTimeMillis();
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject()
                        .put("role", "user")
                        .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))))
                .put("tools", new JSONArray().put(new JSONObject().put("function_declarations", tools)))
                .put("tool_config", new JSONObject().put("function_calling_config",
                        new JSONObject().put("mode", "ANY")));
        String url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key="
                + BuildConfig.GEMINI_KEY;
        String resp = postJson(url, body.toString());
        return parseGeminiResponse(resp, System.currentTimeMillis() - t0);
    }

    static Call parseGeminiResponse(String json, long ms) throws JSONException {
        JSONObject obj = new JSONObject(json);
        JSONArray candidates = obj.optJSONArray("candidates");
        if (candidates == null || candidates.length() == 0) return null;
        JSONObject content = candidates.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts == null) return null;
        for (int i = 0; i < parts.length(); i++) {
            JSONObject fc = parts.getJSONObject(i).optJSONObject("functionCall");
            if (fc != null && !fc.optString("name").isEmpty()) {
                return new Call(fc.getString("name"), fc.optJSONObject("args"), 1.0, "Gemini", ms);
            }
        }
        return null;
    }

    /** Writes 16-bit mono PCM samples as a standard RIFF WAV file for Whistle. */
    static void writeWav(File file, short[] pcm, int length, int sampleRate) throws IOException {
        int dataBytes = length * 2;
        int byteRate = sampleRate * 2;
        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        putIntLE(header, 4, 36 + dataBytes);
        header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
        header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
        putIntLE(header, 16, 16);
        putShortLE(header, 20, 1);
        putShortLE(header, 22, 1);
        putIntLE(header, 24, sampleRate);
        putIntLE(header, 28, byteRate);
        putShortLE(header, 32, 2);
        putShortLE(header, 34, 16);
        header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
        putIntLE(header, 40, dataBytes);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(header);
            byte[] buf = new byte[4096];
            int p = 0;
            for (int i = 0; i < length; i++) {
                buf[p++] = (byte) (pcm[i] & 0xFF);
                buf[p++] = (byte) ((pcm[i] >> 8) & 0xFF);
                if (p == buf.length) {
                    out.write(buf);
                    p = 0;
                }
            }
            if (p > 0) out.write(buf, 0, p);
        }
    }

    private static void putIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }

    private static void putShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static void writeString(File file, String content) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String postJson(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(6000);
        c.setReadTimeout(15000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        try {
            String resp = readAll(in);
            if (c.getResponseCode() >= 400) throw new IOException("HTTP " + c.getResponseCode() + ": " + resp);
            return resp;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }
}
