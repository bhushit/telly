package dev.couch.home;

import android.app.AppOpsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;

import java.util.HashMap;
import java.util.Map;

/**
 * Which apps actually get used on this TV. Android will not say which apps you are signed in to, so "you opened
 * it and stayed a while" is the stand-in for "this is one of yours".
 */
final class Usage {
    private static final long WINDOW_MS = 30L * 24 * 60 * 60 * 1000;
    /** Shorter visits do not count: an app opened by mistake should not earn a place on Home. */
    private static final long MIN_FOREGROUND_MS = 60_000;

    private Usage() {}

    static boolean allowed(Context ctx) {
        AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
        if (ops == null) return false;
        int mode;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
        } else {
            mode = legacyCheck(ops, ctx);
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    /** Android 8 and 9 (the Portal devices) only have the older call. */
    @SuppressWarnings("deprecation")
    private static int legacyCheck(AppOpsManager ops, Context ctx) {
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.getPackageName());
    }

    /**
     * Package name to when it was last used, for apps used for at least a minute in the last 30 days. Null when
     * usage access has not been granted, which callers treat as "show everything".
     */
    static Map<String, Long> recentlyUsed(Context ctx) {
        if (!allowed(ctx)) return null;
        UsageStatsManager usm = (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return null;
        long now = System.currentTimeMillis();
        Map<String, Long> out = new HashMap<>();
        for (Map.Entry<String, UsageStats> e : usm.queryAndAggregateUsageStats(now - WINDOW_MS, now).entrySet()) {
            UsageStats s = e.getValue();
            if (s.getTotalTimeInForeground() >= MIN_FOREGROUND_MS) out.put(e.getKey(), s.getLastTimeUsed());
        }
        // Time spent in Settings or in another home screen is not "an app of yours"; both stay reachable by hand.
        PackageManager pm = ctx.getPackageManager();
        for (Intent chrome : new Intent[] {
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                new Intent(Settings.ACTION_SETTINGS)}) {
            for (ResolveInfo ri : pm.queryIntentActivities(chrome, 0)) {
                if (ri.activityInfo != null) out.remove(ri.activityInfo.packageName);
            }
        }
        return out;
    }
}
