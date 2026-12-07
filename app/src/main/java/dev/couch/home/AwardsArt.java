package dev.couch.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TimeZone;

/**
 * The drawn pieces of The Telly Awards' cards: the day's clock ring, the binge timeline, the night sky and its clock,
 * the genre mix and numbers that count up. Each plays its entrance when {@code play()} is called and sits still when
 * animations are off.
 */
final class AwardsArt {
    private AwardsArt() {}

    static float dp(Context ctx, float v) {
        return ctx.getResources().getDisplayMetrics().density * v;
    }

    /** One 0..1 animation, started by play(). */
    private static ValueAnimator run(View v, long ms, long delay) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(Tv.motion() ? ms : 0);
        a.setStartDelay(Tv.motion() ? delay : 0);
        a.setInterpolator(Tv.ENTER);
        a.addUpdateListener(x -> v.invalidate());
        return a;
    }

    // ---------------------------------------------------------------- the day as a clock

    /**
     * The 24 hours as a ring, midnight at the top: each hour's segment lit by how much we watched in it, the prime two
     * hours in gold, labels at midnight, 6 am, noon and 6 pm. Sweeps round as it appears.
     */
    static final class ClockRing extends View {
        private final long[] hours;
        private final int prime;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), seg = new Paint(Paint.ANTI_ALIAS_FLAG),
                label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator sweep;

        ClockRing(Context ctx, long[] hours, int prime) {
            super(ctx);
            this.hours = hours;
            this.prime = prime;
            float w = dp(ctx, 12);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(w);
            track.setColor(0x14FFFFFF);
            seg.setStyle(Paint.Style.STROKE);
            seg.setStrokeWidth(w);
            seg.setStrokeCap(Paint.Cap.ROUND);
            label.setTypeface(ctx.getResources().getFont(R.font.inter_semibold));
            label.setTextSize(dp(ctx, 11));
            label.setColor(0x80FFFFFF);
            label.setTextAlign(Paint.Align.CENTER);
        }

        void play() {
            if (sweep != null) sweep.cancel();
            sweep = run(this, 1600, 300);
            sweep.start();
        }

        @Override protected void onDraw(Canvas c) {
            float pad = dp(getContext(), 34), size = Math.min(getWidth(), getHeight()) - 2 * pad;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            RectF box = new RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
            c.drawOval(box, track);
            long max = 1;
            for (long h : hours) max = Math.max(max, h);
            float shown = sweep == null ? 1f : (float) sweep.getAnimatedValue();
            for (int h = 0; h < 24; h++) {
                if (h / 24f > shown || hours[h] <= 0) continue;
                float f = (float) hours[h] / max;
                boolean gold = prime >= 0 && (h == prime || h == (prime + 1) % 24);
                int base = gold ? Curtain.GOLD : 0xFFFFFFFF;
                seg.setColor(Color.argb((int) (60 + 195 * f), Color.red(base), Color.green(base), Color.blue(base)));
                // Round-capped dashes, a little apart: hours of light rather than chart wedges.
                c.drawArc(box, -90 + h * 15 + 3.5f, 15 - 7f, false, seg);
            }
            float r = size / 2 + dp(getContext(), 22);
            String[] names = {"midnight", "6 am", "noon", "6 pm"};
            for (int i = 0; i < 4; i++) {
                double a = Math.toRadians(-90 + i * 90);
                c.drawText(names[i], cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r + dp(getContext(), 4), label);
            }
        }
    }

    // ---------------------------------------------------------------- a binge as a timeline

    /**
     * A binge laid out in time: night hours (11 pm to 7 am) shaded across the strip, each viewing a pill in its real
     * time slot labelled with its episode, appearing one after another; the start and end times beneath.
     */
    static final class BingeLine extends View {
        private final List<long[]> viewings;
        private final long start, end;
        private final TimeZone tz;
        private final Paint night = new Paint(), pill = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), axis = new Paint(Paint.ANTI_ALIAS_FLAG),
                tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator grow;

        BingeLine(Context ctx, MonthStats.Binge b, TimeZone tz) {
            super(ctx);
            viewings = b.viewings;
            this.tz = tz;
            long span = Math.max(1, b.end - b.start);
            start = b.start - span / 20;
            end = b.end + span / 20;
            night.setColor(0x4D3D5A8C);
            pill.setColor(0xFFFFFFFF);
            text.setTypeface(ctx.getResources().getFont(R.font.inter_semibold));
            text.setTextSize(dp(ctx, 11));
            text.setTextAlign(Paint.Align.CENTER);
            axis.setColor(0x40FFFFFF);
            axis.setStrokeWidth(Math.max(1, dp(ctx, 1)));
            tick.setTypeface(ctx.getResources().getFont(R.font.inter_medium));
            tick.setTextSize(dp(ctx, 11));
            tick.setColor(0xB3FFFFFF);
        }

        void play() {
            if (grow != null) grow.cancel();
            grow = run(this, 300L * viewings.size() + 400, 400);
            grow.setInterpolator(new android.view.animation.LinearInterpolator());
            grow.start();
        }

        private float x(long t) {
            return (float) (t - start) / (end - start) * getWidth();
        }

        @Override protected void onDraw(Canvas c) {
            Context ctx = getContext();
            float top = dp(ctx, 4), h = dp(ctx, 30), mid = top + h / 2;
            // Night bands: 11 pm to 7 am.
            Calendar cal = Calendar.getInstance(tz, Locale.US);
            cal.setTimeInMillis(start);
            cal.set(Calendar.HOUR_OF_DAY, 23);
            cal.set(Calendar.MINUTE, 0);
            cal.add(Calendar.DAY_OF_MONTH, -1);
            while (cal.getTimeInMillis() < end) {
                long a = cal.getTimeInMillis(), b = a + 8 * 3_600_000L;
                if (b > start) {
                    float l = Math.max(0, x(a)), r = Math.min(getWidth(), x(b));
                    c.drawRect(l, 0, r, top + h + dp(ctx, 4), night);
                    if (r - l > dp(ctx, 60)) {
                        tick.setTextAlign(Paint.Align.CENTER);
                        int was = tick.getAlpha();
                        tick.setAlpha(150);
                        c.drawText("overnight", (l + r) / 2, top + h + dp(ctx, 22), tick);
                        tick.setAlpha(was);
                    }
                }
                cal.add(Calendar.DAY_OF_MONTH, 1);
            }
            c.drawLine(0, mid, getWidth(), mid, axis);
            float shown = grow == null ? 1f : (float) grow.getAnimatedValue();
            // Each pill at least wide enough for its label; a pill that would overlap the one before moves along
            // after it, so close episodes stay legible and in order.
            float minW = dp(ctx, 32), gapW = dp(ctx, 3), prevRight = -gapW;
            float[][] spots = new float[viewings.size()][];
            for (int i = 0; i < viewings.size(); i++) {
                long[] v = viewings.get(i);
                float l = Math.max(x(v[0]), prevRight + gapW);
                float r = Math.max(l + minW, x(v[1]));
                spots[i] = new float[] {l, r};
                prevRight = r;
            }
            float over = prevRight - getWidth();
            if (over > 0) for (float[] sp : spots) {
                sp[0] *= getWidth() / prevRight;
                sp[1] *= getWidth() / prevRight;
            }
            for (int i = 0; i < viewings.size(); i++) {
                float appear = Math.max(0f, Math.min(1f, shown * viewings.size() - i));
                if (appear <= 0) break;
                long[] v = viewings.get(i);
                float l = spots[i][0], r = spots[i][1];
                pill.setAlpha((int) (255 * appear));
                float lift = (1 - appear) * dp(ctx, 8);
                c.drawRoundRect(l, top + lift, r, top + h + lift, h / 2, h / 2, pill);
                text.setColor(Color.argb((int) (255 * appear), 0x15, 0x18, 0x1D));
                c.drawText("E" + v[2], (l + r) / 2, mid + lift + dp(ctx, 4), text);
            }
            float below = top + h + dp(ctx, 22);
            tick.setTextAlign(Paint.Align.LEFT);
            c.drawText(when(viewings.get(0)[0]), x(viewings.get(0)[0]), below, tick);
            tick.setTextAlign(Paint.Align.RIGHT);
            c.drawText(when(viewings.get(viewings.size() - 1)[1]), x(viewings.get(viewings.size() - 1)[1]), below, tick);
        }

        private String when(long t) {
            return MonthStats.weekday(t, tz).substring(0, 3) + " " + MonthStats.clock(t, tz);
        }
    }

    // ---------------------------------------------------------------- the night sky

    /** Stars twinkling over deep blue, and a crescent moon. */
    static final class NightSky extends View {
        private final float[][] stars;
        private final Paint star = new Paint(Paint.ANTI_ALIAS_FLAG), moon = new Paint(Paint.ANTI_ALIAS_FLAG),
                glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path crescent = new Path();
        private boolean running;
        private final long born = System.nanoTime();

        NightSky(Context ctx) {
            super(ctx);
            Random r = new Random(7);
            stars = new float[140][];
            for (int i = 0; i < stars.length; i++)
                stars[i] = new float[] {r.nextFloat(), r.nextFloat() * .85f, .6f + r.nextFloat() * 1.6f, r.nextFloat() * 6.28f};
            star.setColor(0xFFFFFFFF);
            moon.setColor(0xFFF6EBC8);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {0xFF050A1C, 0xFF0B1636, 0xFF16234A}));
            float r = dp(getContext(), 34), cx = w - dp(getContext(), 150), cy = dp(getContext(), 92);
            Path full = new Path();
            full.addCircle(cx, cy, r, Path.Direction.CW);
            Path bite = new Path();
            bite.addCircle(cx + r * .45f, cy - r * .2f, r * .92f, Path.Direction.CW);
            crescent.reset();
            crescent.op(full, bite, Path.Op.DIFFERENCE);
            glow.setShader(new android.graphics.RadialGradient(cx, cy, r * 3.2f, 0x33F6EBC8, 0x00F6EBC8, Shader.TileMode.CLAMP));
        }

        void setRunning(boolean on) {
            running = on && Tv.motion();
            if (running) postInvalidateOnAnimation();
        }

        @Override protected void onDraw(Canvas c) {
            float t = (System.nanoTime() - born) / 1e9f;
            for (float[] s : stars) {
                float twinkle = running ? .55f + .45f * (float) Math.sin(t * 1.3 + s[3]) : .8f;
                star.setAlpha((int) (255 * twinkle * .9f));
                c.drawCircle(s[0] * getWidth(), s[1] * getHeight(), dp(getContext(), s[2] * .6f), star);
            }
            c.drawPaint(glow);
            c.drawPath(crescent, moon);
            if (running) postInvalidateOnAnimation();
        }

        @Override protected void onDetachedFromWindow() {
            running = false;
            super.onDetachedFromWindow();
        }
    }

    /** A clock face whose hands sweep from 11 pm round to the latest time we finished. */
    static final class NightClock extends View {
        private final int hour, minute;
        private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
                hand = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator sweep;

        NightClock(Context ctx, long when, TimeZone tz) {
            super(ctx);
            Calendar cal = Calendar.getInstance(tz, Locale.US);
            cal.setTimeInMillis(when);
            hour = cal.get(Calendar.HOUR_OF_DAY);
            minute = cal.get(Calendar.MINUTE);
            face.setColor(0x26FFFFFF);
            rim.setStyle(Paint.Style.STROKE);
            rim.setStrokeWidth(dp(ctx, 2));
            rim.setColor(Curtain.GOLD);
            hand.setStrokeCap(Paint.Cap.ROUND);
            hand.setColor(0xFFFFFFFF);
            mark.setColor(0xB3FFFFFF);
        }

        void play() {
            if (sweep != null) sweep.cancel();
            sweep = run(this, 1800, 500);
            sweep.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
            sweep.start();
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - dp(getContext(), 4);
            c.drawCircle(cx, cy, r, face);
            c.drawCircle(cx, cy, r, rim);
            for (int i = 0; i < 12; i++) {
                double a = Math.toRadians(i * 30);
                c.drawCircle(cx + (float) Math.sin(a) * r * .84f, cy - (float) Math.cos(a) * r * .84f,
                        dp(getContext(), i % 3 == 0 ? 2.6f : 1.4f), mark);
            }
            // From 11:00 pm to the latest time, in minutes past 11.
            int target = ((hour - 23 + 24) % 24) * 60 + minute;
            float f = sweep == null ? 1f : (float) sweep.getAnimatedValue();
            float now = 23 * 60 + target * f;
            float minuteAngle = (now % 60) * 6, hourAngle = ((now / 60) % 12) * 30;
            hand.setStrokeWidth(dp(getContext(), 5));
            line(c, cx, cy, hourAngle, r * .5f);
            hand.setStrokeWidth(dp(getContext(), 3));
            line(c, cx, cy, minuteAngle, r * .76f);
            c.drawCircle(cx, cy, dp(getContext(), 5), rim);
        }

        private void line(Canvas c, float cx, float cy, float deg, float len) {
            double a = Math.toRadians(deg);
            c.drawLine(cx, cy, cx + (float) Math.sin(a) * len, cy - (float) Math.cos(a) * len, hand);
        }
    }
}
