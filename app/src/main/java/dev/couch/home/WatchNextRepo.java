package dev.couch.home;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/** Reads the system Watch Next table. See docs/watch-next.md for what a sideloaded reader can and cannot see. */
final class WatchNextRepo {
    private static final String TAG = "CouchWatchNext";

    // Columns are named, not null: some TV providers' default projection includes a column their table lacks.
    private static final String[] COLUMNS = {
            TvContract.WatchNextPrograms._ID,
            TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME,
            TvContract.WatchNextPrograms.COLUMN_TITLE,
            TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE,
            TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI,
            TvContract.WatchNextPrograms.COLUMN_INTENT_URI,
            TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
            TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
            TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS,
    };

    /** A runtime permission the public SDK does not name; `pm grant` or the usual dialog grants it. */
    static final String READ_TV_LISTINGS = "android.permission.READ_TV_LISTINGS";

    private WatchNextRepo() {}

    static boolean hasPermission(Context ctx) {
        return ctx.checkSelfPermission(READ_TV_LISTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Every row this app may see, unfiltered. Never throws: a provider that refuses just yields no rows. */
    static List<WatchItem> readAll(Context ctx) {
        List<WatchItem> out = new ArrayList<>();
        // No selection: a caller without ACCESS_ALL_EPG_DATA gets a SecurityException when it passes one.
        try (Cursor c = ctx.getContentResolver().query(
                TvContract.WatchNextPrograms.CONTENT_URI, COLUMNS, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                WatchItem it = new WatchItem();
                it.id = c.getLong(0);
                it.pkg = c.getString(1);
                it.title = c.getString(2);
                it.episodeTitle = c.getString(3);
                it.season = c.getString(4);
                it.episode = c.getString(5);
                it.posterUri = c.getString(6);
                it.intentUri = c.getString(7);
                it.type = c.isNull(8) ? WatchItem.TYPE_CONTINUE : c.getInt(8);
                it.lastEngagementMs = c.isNull(9) ? 0 : c.getLong(9);
                it.positionMs = c.isNull(10) ? -1 : c.getLong(10);
                it.durationMs = c.isNull(11) ? 0 : c.getLong(11);
                WatchNext.normalizeUnits(it);
                out.add(it);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Watch Next query failed: " + e);
        }
        return out;
    }

    static List<WatchItem> read(Context ctx) {
        return WatchNext.filter(readAll(ctx), System.currentTimeMillis());
    }

    /**
     * Turns a row's intent_uri into an intent we are willing to start. The URI is another app's data, so it is
     * not trusted: it may only open the app that published it, and carries no URI grants or selector.
     */
    static Intent launchIntent(Context ctx, WatchItem it) {
        if (it == null || it.intentUri == null || it.pkg == null) return null;
        Intent intent;
        try {
            intent = Intent.parseUri(it.intentUri, Intent.URI_INTENT_SCHEME);
        } catch (Exception e) {
            return null;
        }
        intent.setSelector(null);
        intent.setClipData(null);
        intent.setFlags(intent.getFlags()
                & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
        ComponentName target = intent.getComponent();
        if (target != null && !it.pkg.equals(target.getPackageName())) return null;
        if (intent.getPackage() != null && !it.pkg.equals(intent.getPackage())) return null;
        if (target == null) {
            // A plain link (https://www.netflix.com/...): keep it inside the publishing app when that app takes it.
            Intent scoped = new Intent(intent).setPackage(it.pkg);
            if (scoped.resolveActivity(ctx.getPackageManager()) != null) intent = scoped;
            else return null;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }
}
