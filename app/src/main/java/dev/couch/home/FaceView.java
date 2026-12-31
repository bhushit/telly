package dev.couch.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import org.json.JSONObject;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Telly's shiny face, played from ready-made frames (assets/face, made by tools/face). Drawing it live in 3D was
 * too slow on the TV, so each pose is a short set of frames on one sheet. Shown only when Telly is alive: listening,
 * thinking (something is really loading), found it, or missed it.
 *
 * While listening, the frame is chosen from the live mic level through a springy follower, so the eyes squash with
 * each word and bounce back after it. It blinks now and then when it's quiet.
 */
final class FaceView extends View {
    enum Pose { LISTEN, THINK, FOUND, MISSED }

    private enum Sheet { LISTEN, THINK_IN, THINK, FOUND, MISSED }

    private static final String TAG = "CouchFace";
    private static final long FRAME_MS = 1000 / 30, FADE_MS = 140;

    private final Map<Sheet, Bitmap> sheets = new EnumMap<>(Sheet.class);
    private final Map<Sheet, Integer> counts = new EnumMap<>(Sheet.class);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decode = Executors.newSingleThreadExecutor();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect src = new Rect(), dst = new Rect(), fadeSrc = new Rect();
    private final Random random = new Random();
    private final boolean motion = Tv.motion();

    private int w = 300, h = 380, columns = 8, levels = 20, blinkFrames = 7;
    private Bitmap still;
    private Pose pose = Pose.LISTEN;
    private long poseAt;
    private float level, levelVelocity, levelTarget;
    private long lastTick, blinkAt;
    private Bitmap fadeFrom;
    private long fadeAt;
    private Sheet shownSheet;
    private int shownIndex = -1;
    private boolean running;

    FaceView(Context ctx) {
        super(ctx);
        try (InputStream in = ctx.getAssets().open("face/face.json")) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) bytes.write(buf, 0, n);
            JSONObject m = new JSONObject(bytes.toString("UTF-8"));
            w = m.getInt("width");
            h = m.getInt("height");
            columns = m.getInt("columns");
            JSONObject listen = m.getJSONObject("listen");
            levels = listen.getInt("levels");
            blinkFrames = listen.getInt("blink");
            for (Sheet s : Sheet.values()) counts.put(s, m.getJSONObject(name(s)).getInt("frames"));
        } catch (Exception e) {
            Log.w(TAG, "No face frames", e);
        }
        // One small still is decoded right away, so the bar opens as fast as before; the sheets follow in the order
        // they're needed.
        still = load("face/still.webp", false);
        poseAt = SystemClock.uptimeMillis();
        blinkAt = poseAt + 1800 + random.nextInt(1500);
        decode.execute(() -> {
            // Thinking and missing it can come before listening ends; the thinking lead-in is the least needed.
            for (Sheet s : new Sheet[] {Sheet.LISTEN, Sheet.THINK, Sheet.MISSED, Sheet.FOUND, Sheet.THINK_IN}) {
                Bitmap b = load("face/" + name(s) + ".webp", true);
                if (b != null) main.post(() -> {
                    sheets.put(s, b);
                    invalidate();
                });
            }
        });
    }

    /** The face's natural size in pixels: drawn 1:1 on a 1080p TV. */
    int frameWidth() { return w; }
    int frameHeight() { return h; }

    void listen() { setPose(Pose.LISTEN); }
    void think() { setPose(Pose.THINK); }
    void found() { setPose(Pose.FOUND); }
    void missed() { setPose(Pose.MISSED); }

    /** The live mic level, 0 (quiet) to 1 (loud). Only listening uses it. */
    void setLevel(float norm) {
        levelTarget = (float) Math.pow(Math.max(0f, Math.min(1f, norm)), .7);
    }

    private void setPose(Pose p) {
        if (p == pose) return;
        Bitmap from = currentSheetBitmap();
        if (from != null && motion) {
            fadeFrom = from;
            fadeSrc.set(src);
            fadeAt = SystemClock.uptimeMillis();
        }
        pose = p;
        poseAt = SystemClock.uptimeMillis();
        levelTarget = 0f;
        invalidate();
    }

    private Bitmap currentSheetBitmap() {
        return shownSheet == null ? null : sheets.get(shownSheet);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        lastTick = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        decode.shutdownNow();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(.05f, (now - lastTick) / 1000f);
        lastTick = now;
        pick(now, dt);

        int dw = Math.min(getWidth(), getHeight() * w / h), dh = dw * h / w;
        int left = (getWidth() - dw) / 2, top = getHeight() - dh;
        dst.set(left, top, left + dw, top + dh);

        Bitmap sheet = currentSheetBitmap();
        long fade = now - fadeAt;
        float in = fadeFrom != null && fade < FADE_MS ? fade / (float) FADE_MS : 1f;
        if (in < 1f) {
            paint.setAlpha(Math.round(255 * (1f - in)));
            canvas.drawBitmap(fadeFrom, fadeSrc, dst, paint);
        } else {
            fadeFrom = null;
        }
        paint.setAlpha(Math.round(255 * in));
        if (sheet != null) canvas.drawBitmap(sheet, src, dst, paint);
        else if (still != null) canvas.drawBitmap(still, null, dst, paint);
        paint.setAlpha(255);

        if (running && motion) postInvalidateOnAnimation();
    }

    /** Chooses the sheet and frame to show now. Holds the last frame shown until a sheet has been decoded. */
    private void pick(long now, float dt) {
        int frame = (int) ((now - poseAt) / FRAME_MS);
        Sheet s;
        int i;
        switch (pose) {
            case THINK: {
                int in = counts.getOrDefault(Sheet.THINK_IN, 0), loop = Math.max(1, counts.getOrDefault(Sheet.THINK, 1));
                if (!motion) { s = Sheet.THINK; i = 0; }
                else if (frame < in && sheets.containsKey(Sheet.THINK_IN)) { s = Sheet.THINK_IN; i = frame; }
                else { s = Sheet.THINK; i = Math.max(0, frame - in) % loop; }
                break;
            }
            case FOUND:
            case MISSED: {
                s = pose == Pose.FOUND ? Sheet.FOUND : Sheet.MISSED;
                int n = Math.max(1, counts.getOrDefault(s, 1));
                i = motion ? Math.min(frame, n - 1) : n - 1;
                break;
            }
            case LISTEN:
            default: {
                s = Sheet.LISTEN;
                // A spring that follows the voice: it squashes with each word and overshoots a little after it.
                float a = (levelTarget - level) * 260f - levelVelocity * 13f;
                levelVelocity += a * dt;
                level += levelVelocity * dt;
                float lo = -.3f, x = Math.max(lo, Math.min(1f, motion ? level : 0f));
                i = Math.round((x - lo) / (1f - lo) * (levels - 1));
                // A blink when it's quiet.
                if (motion && now >= blinkAt) {
                    int b = (int) ((now - blinkAt) / FRAME_MS);
                    if (b < blinkFrames && levelTarget < .08f) i = levels + b;
                    else if (b >= blinkFrames || levelTarget >= .08f) blinkAt = now + 2400 + random.nextInt(2600);
                }
                break;
            }
        }
        if (!sheets.containsKey(s)) {
            if (shownSheet == null) return;    // still on the first still
            s = shownSheet;
            i = shownIndex;
        }
        shownSheet = s;
        shownIndex = i;
        int x = (i % columns) * w, y = (i / columns) * h;
        src.set(x, y, x + w, y + h);
    }

    private Bitmap load(String path, boolean hardware) {
        try (InputStream in = getContext().getAssets().open(path)) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            if (hardware) o.inPreferredConfig = Bitmap.Config.HARDWARE;
            return BitmapFactory.decodeStream(in, null, o);
        } catch (Exception e) {
            Log.w(TAG, "Couldn't read " + path, e);
            return null;
        }
    }

    private static String name(Sheet s) {
        return s.name().toLowerCase(java.util.Locale.US);
    }
}
