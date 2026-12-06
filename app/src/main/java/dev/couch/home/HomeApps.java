package dev.couch.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which apps are on Home, and every other installed app. Until the person edits Home it follows the apps this TV
 * uses; the first add, remove or move freezes the row as it stands, and from then on it is exactly their list.
 */
final class HomeApps {
    interface Listener {
        void onAppsChanged();
    }

    /** Shown in the library as Couch's own tiles (Get More Apps, Settings) rather than as plain apps. */
    static final Set<String> REPRESENTED =
            new HashSet<>(Arrays.asList("com.android.vending", "com.android.tv.settings"));

    private final SharedPreferences prefs;
    private List<String> placed = new ArrayList<>();
    private final Set<String> hidden = new HashSet<>();
    private boolean manual;
    private final Map<String, AppsRepo.App> byPkg = new LinkedHashMap<>();
    private Map<String, Long> used;
    private List<String> shown = Collections.emptyList();
    private String signature = "";
    private Listener listener;

    HomeApps(Context ctx) {
        prefs = ctx.getSharedPreferences("apps", Context.MODE_PRIVATE);
        String saved = prefs.getString("placed", "");
        if (!saved.isEmpty()) placed = new ArrayList<>(Arrays.asList(saved.split("\n")));
        hidden.addAll(prefs.getStringSet("removed", Collections.emptySet()));
        // Earlier builds kept a placed list without the flag; a non-empty list meant the person arranged it.
        manual = prefs.getBoolean("manual", !placed.isEmpty());
    }

    void setListener(Listener l) {
        listener = l;
    }

    /** @return true when what Home or the library shows changed. */
    boolean setInstalled(List<AppsRepo.App> apps, Map<String, Long> lastUsed) {
        byPkg.clear();
        for (AppsRepo.App app : apps) byPkg.put(app.pkg, app);
        used = lastUsed;
        return recompute();
    }

    List<String> shown() {
        return shown;
    }

    AppsRepo.App app(String pkg) {
        return byPkg.get(pkg);
    }

    Map<String, AppsRepo.App> all() {
        return byPkg;
    }

    Set<String> hidden() {
        return hidden;
    }

    boolean onHome(String pkg) {
        return shown.contains(pkg);
    }

    /** Installed apps not on Home, alphabetical, without those Couch represents with its own tiles. */
    List<AppsRepo.App> library() {
        List<AppsRepo.App> out = new ArrayList<>();
        for (AppsRepo.App app : byPkg.values())
            if (!shown.contains(app.pkg) && !REPRESENTED.contains(app.pkg)) out.add(app);
        return out;
    }

    /** Adds to the end of Home. */
    void add(String pkg) {
        List<String> next = new ArrayList<>(shown);
        next.remove(pkg);
        next.add(pkg);
        hidden.remove(pkg);
        commit(next);
    }

    void remove(String pkg) {
        List<String> next = new ArrayList<>(shown);
        next.remove(pkg);
        hidden.add(pkg);
        commit(next);
    }

    /** Moves an app {@code delta} places along Home, stopping at either end. */
    void move(String pkg, int delta) {
        commit(AppOrder.move(shown, pkg, delta));
    }

    /** Back to following the apps this TV uses. */
    void reset() {
        placed = new ArrayList<>();
        hidden.clear();
        manual = false;
        save();
        if (recompute() && listener != null) listener.onAppsChanged();
    }

    boolean isManual() {
        return manual;
    }

    private void commit(List<String> next) {
        placed = next;
        manual = true;
        save();
        if (recompute() && listener != null) listener.onAppsChanged();
    }

    private void save() {
        prefs.edit()
                .putString("placed", TextUtils.join("\n", placed))
                .putStringSet("removed", new HashSet<>(hidden))
                .putBoolean("manual", manual)
                .apply();
    }

    private boolean recompute() {
        shown = AppOrder.arrange(new ArrayList<>(byPkg.keySet()), placed, hidden, used, manual);
        String sig = TextUtils.join("|", byPkg.keySet()) + "#" + TextUtils.join("|", shown);
        if (sig.equals(signature)) return false;
        signature = sig;
        return true;
    }

}
