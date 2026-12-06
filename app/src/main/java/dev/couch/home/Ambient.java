package dev.couch.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The ambient screen shown when nobody is using the TV: the whole screen becomes a painting from The Met. Each
 * work fills the screen and pans slowly across the part that does not fit, so its whole canvas is seen while it
 * hangs. Its label and the time show for the first seconds, then fade so only the painting remains.
 *
 * <p>Works are a hand-picked list of landscape-shaped paintings and prints bundled in assets/met (public domain,
 * CC0), so it runs offline and never waits on a network.
 */
final class Ambient extends FrameLayout {
    static final class Work {
        final String file, title, artist, date;

        Work(JSONObject j) {
            file = j.optString("file");
            title = j.optString("title");
            artist = j.optString("artist");
            date = j.optString("date");
        }
    }

    private static final long DWELL_MS = 40_000, FADE_MS = 1_800, INFO_MS = 10_000;
    private final List<Work> works = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    /** The painting on show, and the one the next work is prepared on. */
    private ImageView front, back;
    private ValueAnimator pan;
    private final View shade, night;
    private final LinearLayout info;
    private final TextView title, byline, clock, day;
    private int position, generation, shown;
    private boolean running;
    private final Runnable advance = this::advance;
    private final Runnable hideInfo = () -> fadeInfo(false);

    Ambient(Context ctx) {
        super(ctx);
        prefs = ctx.getSharedPreferences("ambient", Context.MODE_PRIVATE);
        setBackgroundColor(0xFF000000);
        back = painting(ctx);
        front = painting(ctx);
        addView(back, new LayoutParams(-1, -1));
        addView(front, new LayoutParams(-1, -1));

        // The label and the time sit on a soft shade at the bottom, only while they show.
        shade = new View(ctx);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {0xB3000000, 0x59000000, 0x00000000}));
        addView(shade, new LayoutParams(-1, Math.round(getResources().getDisplayMetrics().heightPixels * .34f),
                Gravity.BOTTOM));

        info = new LinearLayout(ctx);
        info.setGravity(Gravity.BOTTOM);
        int pad = Tv.dp(ctx, Tv.INSET);
        info.setPadding(pad, 0, pad, Tv.dp(ctx, 34));
        LinearLayout label = new LinearLayout(ctx);
        label.setOrientation(LinearLayout.VERTICAL);
        title = Tv.text(ctx, Tv.Type.CARD_TITLE);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        label.addView(title);
        byline = Tv.text(ctx, Tv.Type.DETAIL);
        byline.setMaxLines(1);
        byline.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.topMargin = Tv.dp(ctx, 5);
        label.addView(byline, bl);
        TextView credit = Tv.text(ctx, Tv.Type.LABEL);
        credit.setText("The Metropolitan Museum of Art");
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        cl.topMargin = Tv.dp(ctx, 7);
        label.addView(credit, cl);
        info.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout time = new LinearLayout(ctx);
        time.setOrientation(LinearLayout.VERTICAL);
        time.setGravity(Gravity.RIGHT);
        clock = Tv.text(ctx, Tv.Type.TITLE);
        clock.setTypeface(ctx.getResources().getFont(R.font.inter_medium));
        clock.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 32);
        clock.setTextColor(0xF2FFFFFF);
        time.addView(clock);
        day = Tv.text(ctx, Tv.Type.DETAIL);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = Tv.dp(ctx, 6);
        time.addView(day, dl);
        info.addView(time, new LinearLayout.LayoutParams(-2, -2));
        addView(info, new LayoutParams(-1, -2, Gravity.BOTTOM));

        // Late at night the whole picture steps down so it does not light the room.
        night = new View(ctx);
        night.setBackgroundColor(0x66000000);
        night.setVisibility(GONE);
        addView(night, new LayoutParams(-1, -1));

        load(ctx);
    }

    private static ImageView painting(Context ctx) {
        ImageView v = new ImageView(ctx);
        v.setScaleType(ImageView.ScaleType.MATRIX);
        v.setAlpha(0f);
        return v;
    }

    private void load(Context ctx) {
        try (InputStream in = ctx.getAssets().open("met/met.json")) {
            byte[] bytes = new byte[in.available()];
            int read = 0;
            while (read < bytes.length) read += in.read(bytes, read, bytes.length - read);
            JSONArray arr = new JSONArray(new String(bytes, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) works.add(new Work(arr.getJSONObject(i)));
        } catch (Exception e) {
            android.util.Log.w("CouchAmbient", "No artworks: " + e);
        }
        // A fixed shuffle, kept between sessions, so every work comes round before any repeats.
        long seed = prefs.getLong("seed", 0);
        if (seed == 0) {
            seed = System.currentTimeMillis();
            prefs.edit().putLong("seed", seed).apply();
        }
        Collections.shuffle(works, new java.util.Random(seed));
        position = prefs.getInt("position", 0);
    }

    /** Clock and the line under it, such as "Tuesday 1 December · 55° cloudy". */
    void setTime(String time, String line) {
        clock.setText(time);
        day.setText(line);
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        night.setVisibility(hour >= 22 || hour < 6 ? VISIBLE : GONE);
    }

    void start() {
        if (running || works.isEmpty()) return;
        running = true;
        front.setAlpha(0f);
        back.setAlpha(0f);
        showNext();
    }

    void stop() {
        running = false;
        generation++;
        main.removeCallbacks(advance);
        main.removeCallbacks(hideInfo);
        if (pan != null) pan.cancel();
        front.animate().cancel();
        back.animate().cancel();
        front.setImageDrawable(null);
        back.setImageDrawable(null);
    }

    private void advance() {
        if (running) showNext();
    }

    private void showNext() {
        Work w = works.get(Math.floorMod(position, works.size()));
        position = (position + 1) % works.size();
        prefs.edit().putInt("position", position).apply();
        int gen = ++generation;
        decoder.execute(() -> {
            Bitmap bmp = null;
            try (InputStream in = getContext().getAssets().open("met/" + w.file)) {
                bmp = BitmapFactory.decodeStream(in);
            } catch (Exception e) {
                android.util.Log.w("CouchAmbient", "Could not open " + w.file);
            }
            Bitmap result = bmp;
            main.post(() -> {
                if (gen != generation || !running) return;
                if (result == null) main.postDelayed(advance, 500);
                else present(w, result);
            });
        });
    }

    private void present(Work w, Bitmap bmp) {
        ImageView incoming = back, outgoing = front;
        incoming.setImageBitmap(bmp);
        front = incoming;
        back = outgoing;
        bringChildToFront(incoming);
        bringChildToFront(shade);
        bringChildToFront(info);
        bringChildToFront(night);
        startPan(incoming, bmp);
        incoming.setAlpha(0f);
        incoming.animate().alpha(1f).setDuration(FADE_MS).withEndAction(() -> {
            outgoing.setAlpha(0f);
            outgoing.setImageDrawable(null);
        }).start();

        title.setText(w.title);
        byline.setText(w.artist.isEmpty() ? w.date : w.date.isEmpty() ? w.artist : w.artist + "  ·  " + w.date);
        fadeInfo(true);
        main.removeCallbacks(hideInfo);
        main.postDelayed(hideInfo, INFO_MS);
        main.removeCallbacks(advance);
        main.postDelayed(advance, DWELL_MS);
    }

    /**
     * Fills the screen with the painting and pans across the part that does not fit, from one end to the other
     * over its whole stay. Alternate works pan in opposite directions.
     *
     * <p>The pan moves in whole pixels. It is slow (a few pixels a second), so a smooth pan would spend most frames
     * between pixels, where the painting is drawn blended across two and softens; the whole picture would pulse
     * between sharp and soft several times a second and read as flicker. Whole pixels keep every frame equally sharp,
     * and the matrix changes only when the painting moves.
     */
    private void startPan(ImageView view, Bitmap bmp) {
        if (pan != null) pan.cancel();
        float vw = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        float vh = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels;
        float s = Math.max(vw / bmp.getWidth(), vh / bmp.getHeight());
        int dx = Math.round(bmp.getWidth() * s - vw), dy = Math.round(bmp.getHeight() * s - vh);
        boolean forward = (shown++ % 2) == 0;
        boolean across = dx > dy;
        int travel = across ? dx : dy, fixed = across ? dy / 2 : dx / 2;
        Matrix m = new Matrix();
        int[] at = {-1};
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(DWELL_MS + FADE_MS);
        a.setInterpolator(new LinearInterpolator());
        a.addUpdateListener(an -> {
            float t = (float) an.getAnimatedValue();
            int o = Math.round(travel * (forward ? t : 1f - t));
            if (o == at[0]) return;
            at[0] = o;
            m.setScale(s, s);
            m.postTranslate(-(across ? o : fixed), -(across ? fixed : o));
            view.setImageMatrix(m);
        });
        m.setScale(s, s);
        m.postTranslate(-(across ? (forward ? 0 : travel) : fixed), -(across ? fixed : (forward ? 0 : travel)));
        view.setImageMatrix(m);
        // A painting that already fits the screen hangs still.
        if (travel > 0 && ValueAnimator.areAnimatorsEnabled()) a.start();
        pan = a;
    }

    private void fadeInfo(boolean in) {
        for (View v : new View[] {shade, info}) {
            v.animate().cancel();
            v.animate().alpha(in ? 1f : 0f).setDuration(in ? 700 : 1400).start();
        }
    }
}
