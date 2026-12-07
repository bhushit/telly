package dev.couch.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Small poster loader: memory cache, capped disk cache, downsampled decode. Posters are other apps' URLs. */
final class ImageLoader {
    private static final String TAG = "CouchImages";
    /** Room for Home's backdrops and Watch History's posters, so they aren't evicted and fetched again. */
    private static final long DISK_BUDGET = 256L * 1024 * 1024;
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    private final Context app;
    private final File dir;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger pending = new AtomicInteger();
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private static ImageLoader shared;

    static synchronized ImageLoader shared(Context ctx) {
        if (shared == null) shared = new ImageLoader(ctx);
        return shared;
    }

    ImageLoader(Context ctx) {
        app = ctx.getApplicationContext();
        dir = new File(app.getCacheDir(), "posters");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
    }

    /** Loads still running; lets a headless render wait for posters. */
    int pending() {
        return pending.get();
    }

    /** Shows uri in view at about widthPx wide. A view reused for another uri ignores the stale result. */
    void into(ImageView view, String uri, int widthPx, Runnable onShown) {
        view.setTag(uri);
        if (uri == null || uri.isEmpty()) return;
        String key = uri + "@" + widthPx;
        Bitmap hit = memory.get(key);
        if (hit != null) {
            view.setImageBitmap(hit);
            if (onShown != null) onShown.run();
            return;
        }
        pending.incrementAndGet();
        pool.execute(() -> {
            Bitmap bmp = null;
            try {
                bmp = load(uri, widthPx);
            } catch (Exception e) {
                Log.w(TAG, "poster failed: " + e);
            }
            final Bitmap result = bmp;
            main.post(() -> {
                pending.decrementAndGet();
                if (result == null) return;
                memory.put(key, result);
                if (uri.equals(view.getTag())) {
                    view.setImageBitmap(result);
                    if (onShown != null) onShown.run();
                }
            });
        });
    }

    /** Loads uri at about widthPx wide and hands the bitmap (or null) to the callback on the main thread. */
    void fetch(String uri, int widthPx, java.util.function.Consumer<Bitmap> callback) {
        String key = uri + "@" + widthPx;
        Bitmap hit = memory.get(key);
        if (hit != null) {
            callback.accept(hit);
            return;
        }
        pending.incrementAndGet();
        pool.execute(() -> {
            Bitmap bmp = null;
            try {
                bmp = load(uri, widthPx);
            } catch (Exception e) {
                Log.w(TAG, "art failed: " + e);
            }
            final Bitmap result = bmp;
            main.post(() -> {
                pending.decrementAndGet();
                if (result != null) memory.put(key, result);
                callback.accept(result);
            });
        });
    }

    private Bitmap load(String uri, int widthPx) throws Exception {
        byte[] bytes;
        Uri parsed = Uri.parse(uri);
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme();
        if (scheme.equals("https") || scheme.equals("http")) {
            File cached = new File(dir, sha(uri));
            if (cached.isFile()) {
                bytes = readAll(new java.io.FileInputStream(cached));
                //noinspection ResultOfMethodCallIgnored
                cached.setLastModified(System.currentTimeMillis());
            } else {
                bytes = fetch(uri);
                // A slideshow preload and a focus change can request the same file concurrently.
                File temporary = File.createTempFile("image-", ".part", dir);
                try {
                    try (FileOutputStream out = new FileOutputStream(temporary)) {
                        out.write(bytes);
                    }
                    if (!temporary.renameTo(cached) && !cached.isFile()) {
                        Log.w(TAG, "Image cache write failed");
                    }
                } finally {
                    if (temporary.exists()) temporary.delete();
                }
                trimDisk();
            }
        } else if (scheme.equals("content") || scheme.equals("android.resource") || scheme.equals("file")) {
            try (InputStream in = app.getContentResolver().openInputStream(parsed)) {
                if (in == null) return null;
                bytes = readAll(in);
            }
        } else {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 1;
        while (bounds.outWidth / (opts.inSampleSize * 2) >= widthPx) opts.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static byte[] fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setInstanceFollowRedirects(true);
        try (InputStream in = c.getInputStream()) {
            return readAll(in);
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try (InputStream src = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = src.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new java.io.IOException("image larger than " + MAX_BYTES + " bytes");
            }
            return out.toByteArray();
        }
    }

    /** Keeps the disk cache under its budget by deleting the least recently used files. */
    private void trimDisk() {
        File[] files = dir.listFiles((ignored, name) -> !name.endsWith(".part"));
        if (files == null) return;
        long total = 0;
        for (File f : files) total += f.length();
        if (total <= DISK_BUDGET) return;
        java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : files) {
            if (total <= DISK_BUDGET) break;
            total -= f.length();
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static String sha(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) sb.append(String.format("%02x", d[i]));
        return sb.toString();
    }
}
