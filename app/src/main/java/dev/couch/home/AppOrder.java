package dev.couch.home;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Which apps sit in the Home row and in what order. Pure Java, so it runs in unit tests. */
final class AppOrder {
    private AppOrder() {}

    /**
     * The Home row.
     *
     * First come the apps the person placed themselves, in their order. Then come the apps this TV actually
     * uses, most recent first. Anything they removed stays off. When usage is unknown (null), or would leave
     * the row empty, every installed app is shown instead, so Home is never blank.
     *
     * @param installed every installed app, in the order to fall back on
     * @param placed    apps the person added or arranged, in their order
     * @param hidden    apps the person removed from Home
     * @param lastUsed  package to last-used time for apps in regular use, or null when unknown
     */
    static List<String> arrange(List<String> installed, List<String> placed, Collection<String> hidden,
                                Map<String, Long> lastUsed) {
        return arrange(installed, placed, hidden, lastUsed, false);
    }

    /**
     * As above; once the person has edited the row ({@code manual}), it is exactly their list: nothing is added
     * because it was used, so what they arranged stays put.
     */
    static List<String> arrange(List<String> installed, List<String> placed, Collection<String> hidden,
                                Map<String, Long> lastUsed, boolean manual) {
        if (manual) {
            List<String> out = new ArrayList<>();
            for (String pkg : placed)
                if (installed.contains(pkg) && !hidden.contains(pkg) && !out.contains(pkg)) out.add(pkg);
            return out;
        }
        List<String> out = new ArrayList<>();
        for (String pkg : placed) {
            if (installed.contains(pkg) && !hidden.contains(pkg) && !out.contains(pkg)) out.add(pkg);
        }
        List<String> rest = new ArrayList<>();
        for (String pkg : installed) {
            if (hidden.contains(pkg) || out.contains(pkg)) continue;
            if (lastUsed == null || lastUsed.containsKey(pkg)) rest.add(pkg);
        }
        if (lastUsed != null) rest.sort((a, b) -> Long.compare(lastUsed.get(b), lastUsed.get(a)));
        out.addAll(rest);
        if (out.isEmpty() && lastUsed != null) return arrange(installed, placed, hidden, null);
        return out;
    }

    /** A copy of shown with pkg moved delta places, stopping at either end. */
    static List<String> move(List<String> shown, String pkg, int delta) {
        List<String> out = new ArrayList<>(shown);
        int from = out.indexOf(pkg);
        if (from < 0) return out;
        int to = Math.max(0, Math.min(out.size() - 1, from + delta));
        out.remove(from);
        out.add(to, pkg);
        return out;
    }
}
