package dev.couch.home;

import android.content.Context;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * What we do with titles in Telly, one JSON line per event in {@code files/signals.jsonl}, for personal picks later:
 * which trailers we watched or skipped and how far, what we saved, removed or said no to, and where each title came
 * from. It stays on the TV; {@link DumpReceiver} prints a summary. Never holds anything but titles and choices.
 */
final class Signals {
    private Signals() {}

    private static final String FILE = "signals.jsonl";
    /** Past this the oldest half is dropped, so the log never grows without bound (about a year of evenings). */
    private static final long MAX_BYTES = 2_000_000;

    /** One event about a title. {@code extra} may be null. */
    static void log(Context ctx, String event, Discovery.Pick p, String source, JSONObject extra) {
        try {
            JSONObject o = extra == null ? new JSONObject() : extra;
            o.put("t", System.currentTimeMillis());
            o.put("event", event);
            if (p != null) {
                o.put("key", p.key);
                o.put("title", p.title);
                o.put("kind", p.isShow() ? "show" : "movie");
                if (!p.genres.isEmpty()) o.put("genres", p.genres);
                if (p.service != null) o.put("service", p.service.name());
            }
            if (source != null) o.put("source", source);
            append(ctx.getApplicationContext(), o.toString());
        } catch (JSONException e) {
            Log.w("CouchSignals", "unloggable event " + event);
        }
    }

    static JSONObject with(Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException ignored) {
            // Keys are literals; this doesn't happen.
        }
        return o;
    }

    private static synchronized void append(Context ctx, String line) {
        File f = new File(ctx.getFilesDir(), FILE);
        try {
            if (f.length() > MAX_BYTES) trim(f);
            try (FileWriter w = new FileWriter(f, true)) {
                w.write(line);
                w.write('\n');
            }
        } catch (IOException e) {
            Log.w("CouchSignals", "could not write: " + e.getMessage());
        }
    }

    /** Keeps the newer half of the file, from the start of a line. */
    private static void trim(File f) throws IOException {
        byte[] keep;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long from = r.length() / 2;
            r.seek(from);
            r.readLine();
            keep = new byte[(int) (r.length() - r.getFilePointer())];
            r.readFully(keep);
        }
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f, false)) {
            out.write(keep);
        }
    }

    static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE);
    }
}
