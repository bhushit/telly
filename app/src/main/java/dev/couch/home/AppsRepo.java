package dev.couch.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The TV apps installed on this device, with the banner each app ships for a TV home screen. */
final class AppsRepo {
    static final class App {
        String pkg;
        String label;
        /** The app's own 16:9 TV banner; null when it only has a square icon. */
        Drawable banner;
        Drawable icon;
        Intent launch;
    }

    private AppsRepo() {}

    static List<App> load(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        List<App> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(query, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || ai.packageName.equals(ctx.getPackageName()) || !seen.add(ai.packageName)) continue;
            App app = new App();
            app.pkg = ai.packageName;
            CharSequence label = ri.loadLabel(pm);
            app.label = label == null ? ai.packageName : label.toString();
            app.banner = ai.loadBanner(pm);
            if (app.banner == null) {
                try {
                    app.banner = pm.getApplicationBanner(ai.packageName);
                } catch (PackageManager.NameNotFoundException ignored) {
                    // Uninstalled between the query and here; the icon fallback below still applies.
                }
            }
            app.icon = ri.loadIcon(pm);
            app.launch = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                    .setClassName(ai.packageName, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            out.add(app);
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    /** The app's own icon, for the corner of a Continue watching card; null when the app is gone. */
    static Drawable iconOf(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** The name to show for a package; the package name when the app is gone. */
    static String labelOf(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }
}
