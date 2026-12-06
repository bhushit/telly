package dev.couch.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.View;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Debug-only helpers, driven over ADB:
 *
 *   am broadcast -n dev.couch.home/.DebugReceiver -a dump
 *       logs how many Watch Next rows each app shares with us (counts only, no titles)
 *   am broadcast -n dev.couch.home/.DebugReceiver -a render [--es view home|apps|settings|idle]
 *           [--es focus c0] [--ei edit 2] [--ef hour 18.5] [--ez sample true] [--es wx 61,CLEAR]
 *       lays the home screen out off-screen and writes files/render.png, without waking the TV
 */
public final class DebugReceiver extends BroadcastReceiver {
    private static final String TAG = "CouchDebug";

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction() == null ? "" : intent.getAction();
        if (action.equals("dump")) dump(context);
        else if (action.equals("rows")) rows(context);
        else if (action.equals("render")) render(context, intent, goAsync());
        else Log.i(TAG, "unknown action " + action);
    }

    private static void dump(Context ctx) {
        boolean allowed = WatchNextRepo.hasPermission(ctx);
        List<WatchItem> all = WatchNextRepo.readAll(ctx);
        List<WatchItem> shown = WatchNext.filter(all, System.currentTimeMillis());
        Map<String, int[]> perApp = new TreeMap<>();
        for (WatchItem it : all) perApp.computeIfAbsent(String.valueOf(it.pkg), k -> new int[2])[0]++;
        for (WatchItem it : shown) perApp.computeIfAbsent(String.valueOf(it.pkg), k -> new int[2])[1]++;
        Log.i(TAG, "DUMP permission=" + allowed + " rows=" + all.size() + " shown=" + shown.size());
        for (Map.Entry<String, int[]> e : perApp.entrySet()) {
            Log.i(TAG, "DUMP " + e.getKey() + " rows=" + e.getValue()[0] + " shown=" + e.getValue()[1]);
        }
        int posters = 0;
        for (WatchItem it : shown) if (it.posterUri != null && !it.posterUri.isEmpty()) posters++;
        Log.i(TAG, "DUMP shown-with-poster=" + posters);
        Log.i(TAG, "DUMP apps=" + AppsRepo.load(ctx).size());
    }

    /** Logs every non-empty column of every Watch Next row we can see, to learn what identifiers apps provide. */
    private static void rows(Context ctx) {
        try (android.database.Cursor c = ctx.getContentResolver().query(
                android.media.tv.TvContract.WatchNextPrograms.CONTENT_URI, null, null, null, null)) {
            if (c == null) {
                Log.i(TAG, "ROWS no cursor");
                return;
            }
            Log.i(TAG, "ROWS count=" + c.getCount() + " columns=" + c.getColumnCount());
            int row = 0;
            while (c.moveToNext()) {
                for (int i = 0; i < c.getColumnCount(); i++) {
                    if (c.isNull(i) || c.getType(i) == android.database.Cursor.FIELD_TYPE_BLOB) continue;
                    String v = c.getString(i);
                    if (v == null || v.isEmpty()) continue;
                    Log.i(TAG, "ROWS " + row + " " + c.getColumnName(i) + " = " + (v.length() > 220 ? v.substring(0, 220) + "…" : v));
                }
                row++;
            }
        } catch (RuntimeException e) {
            Log.i(TAG, "ROWS failed: " + e);
        }
    }

    private static void render(Context ctx, Intent intent, PendingResult pending) {
        Context themed = new ContextThemeWrapper(ctx.getApplicationContext(), R.style.Theme_Couch);
        HomeScreen screen = new HomeScreen(themed, new HomeScreen.Host() {
            @Override public void start(Intent i) {}
            @Override public void launchPick(Discovery.Pick pick) {}
            @Override public void requestListingsPermission() {}
            @Override public void requestLocationPermission() {}
            @Override public void listen() {}
        });

        boolean sample = intent.getBooleanExtra("sample", false);
        screen.setApps(AppsRepo.load(ctx), Usage.recentlyUsed(ctx));
        String fixture = intent.getStringExtra("fixture");
        if ("empty".equals(fixture) || "denied".equals(fixture)) {
            screen.setWatchItems(java.util.Collections.emptyList(), "empty".equals(fixture));
        } else if ("missing-art".equals(fixture)) {
            List<WatchItem> rows = sampleItems(ctx);
            for (WatchItem row : rows) row.posterUri = null;
            screen.setWatchItems(rows, true);
        } else {
            screen.setWatchItems(sample ? sampleItems(ctx) : WatchNextRepo.read(ctx), sample || WatchNextRepo.hasPermission(ctx));
        }
        String wx = intent.getStringExtra("wx");
        if (wx != null && wx.contains(",")) {
            String[] parts = wx.split(",");
            screen.setWeather(new Weather.Now(Integer.parseInt(parts[0].trim()), true, Weather.Kind.valueOf(parts[1].trim())));
        }
        String view = intent.getStringExtra("view") == null ? "home" : intent.getStringExtra("view");
        String focus = intent.getStringExtra("focus");
        int w = intent.getIntExtra("w", 1920);
        int h = intent.getIntExtra("h", 1080);

        layout(screen.root, w, h);
        screen.show(view.equals("settings") ? HomeScreen.Page.SETTINGS
                : view.equals("apps") ? HomeScreen.Page.APPS : HomeScreen.Page.HOME, focus);
        layout(screen.root, w, h);
        if (view.equals("idle")) screen.setIdle(true);

        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            try {
                layout(screen.root, w, h);
                Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                screen.root.draw(new Canvas(bmp));
                File out = new File(ctx.getFilesDir(), "render.png");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
                Log.i(TAG, "RENDER done " + out);
            } catch (Exception e) {
                Log.e(TAG, "RENDER failed", e);
            } finally {
                pending.finish();
            }
        });
    }

    private static void layout(View root, int w, int h) {
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
    }

    /** Invented titles with placeholder photos, for checking the layout; nothing is written to the TV's tables. */
    private static List<WatchItem> sampleItems(Context ctx) {
        String[][] rows = {
                {"The Long Night Shift", "2", "4", "Closing Time", "29", "60", "0", "lantern"},
                {"Harbor Lights", "1", "2", "", "12", "48", "0", "harbor"},
                {"Glass Orchard", "", "", "", "88", "110", "0", "orchard"},
                {"Trail Diaries", "3", "1", "Switchbacks", "0", "42", "1", "trail"},
                {"Studio Sessions", "", "", "", "5", "52", "0", "studio"},
                {"Paper Lanterns", "", "", "", "0", "112", "3", "paper"},
        };
        List<WatchItem> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < rows.length; i++) {
            String[] r = rows[i];
            WatchItem it = new WatchItem();
            it.id = i;
            it.pkg = ctx.getPackageName();
            it.title = r[0];
            it.season = r[1];
            it.episode = r[2];
            it.episodeTitle = r[3];
            it.positionMs = Long.parseLong(r[4]) * 60_000L;
            it.durationMs = Long.parseLong(r[5]) * 60_000L;
            it.type = Integer.parseInt(r[6]);
            it.posterUri = "https://picsum.photos/seed/" + r[7] + "/1280/720";
            it.intentUri = new Intent(ctx, HomeActivity.class).toUri(Intent.URI_INTENT_SCHEME);
            it.lastEngagementMs = now - i * 3_600_000L;
            out.add(it);
        }
        return WatchNext.filter(out, now);
    }
}
