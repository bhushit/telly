package dev.couch.home;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Two compact scores with spoken source names for accessibility. */
final class ReviewScoreLine extends LinearLayout {
    private final TextView imdb;
    private final TextView audience;
    private final Drawable hotPopcorn;
    private final Drawable stalePopcorn;

    ReviewScoreLine(Context context) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        imdb = score(Tv.GAP);
        imdb.setCompoundDrawablesRelative(mark("imdb.png", R.drawable.ic_pick, Tv.IMDB_SCORE_ICON),
                null, null, null);
        audience = score(0);
        hotPopcorn = mark("popcorn-hot.png", R.drawable.ic_popcorn, Tv.AUDIENCE_SCORE_ICON);
        stalePopcorn = mark("popcorn-stale.png", R.drawable.ic_popcorn, Tv.AUDIENCE_SCORE_ICON);
        setVisibility(GONE);
    }

    private Drawable mark(String filename, int fallback, int sizeDp) {
        Context context = getContext();
        Drawable mark = null;
        try (InputStream asset = context.getAssets().open("score_marks/" + filename)) {
            mark = Drawable.createFromStream(asset, filename);
        } catch (IOException ignored) {
            // The personal artwork is optional.
        }
        if (mark == null) {
            mark = context.getDrawable(fallback).mutate();
            mark.setTint(Tv.Type.META.color);
        }
        int size = Tv.dp(context, sizeDp);
        mark.setBounds(0, 0, size, size);
        return mark;
    }

    private TextView score(int endGap) {
        Context context = getContext();
        TextView value = Tv.text(context, Tv.Type.META);
        value.setSingleLine(true);
        value.setCompoundDrawablePadding(Tv.dp(context, Tv.SCORE_ICON_GAP));
        LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(Tv.dp(context, endGap));
        addView(value, params);
        return value;
    }

    void show(ReviewScores.Cached scores) {
        boolean hasImdb = scores != null && scores.imdb >= 0;
        boolean hasAudience = scores != null && scores.audience >= 0;
        imdb.setVisibility(hasImdb ? VISIBLE : GONE);
        audience.setVisibility(hasAudience ? VISIBLE : GONE);
        if (hasImdb) {
            String value = String.format(Locale.US, "%.1f", scores.imdb);
            imdb.setText(value + "/10");
            imdb.setContentDescription("IMDb " + value + " out of 10");
        }
        if (hasAudience) {
            audience.setCompoundDrawablesRelative(scores.audience >= 60 ? hotPopcorn : stalePopcorn,
                    null, null, null);
            audience.setText(scores.audience + "%");
            audience.setContentDescription("Rotten Tomatoes audience score " + scores.audience + " percent");
        }
        setVisibility(hasImdb || hasAudience ? VISIBLE : GONE);
    }
}
