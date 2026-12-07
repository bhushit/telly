package dev.couch.home;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.graphics.PixelFormat;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.View;
import android.os.Looper;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Makes Couch the TV's home screen while Google TV's own launcher stays installed and enabled. Whenever Google's
 * home screen comes to the front (the Home button, Back out of an app, after a restart), Couch opens in its place.
 *
 * <p>It never filters keys, so held buttons and volume behave exactly as before. Google's voice and text search
 * results open in a different screen of the same app (Gemini's ChatActivity), so they are left alone. Disabling
 * Google's launcher instead would break voice search on the onn (see docs/TROUBLESHOOTING.md upstream).
 *
 * <p>Enable once over adb (see couch/AGENTS.md); turn off in Android Settings → Accessibility.
 */
public final class HomeRedirect extends AccessibilityService {
    private static final String TAG = "CouchHome";
    /** Google TV's home screen; only this window is replaced. */
    static final String GOOGLE_HOME = "com.google.android.apps.tv.launcherx.home.HomeActivity";
    /**
     * Google's launcher restarts its own home screen when it has been in the background a while, just after the Home
     * key brings it up; that start can land after ours with no new window event. Look once more after this long.
     */
    private static final long RECHECK_MS = 1200;

    private final Handler main = new Handler(Looper.getMainLooper());
    private String lastWindow = "";
    /** The running helper, for {@link #readTitle}; null while it is off. Touched on the main thread only. */
    private static HomeRedirect running;
    /** Test mode's banner while it shows, and the check that takes it down when test mode runs out. */
    private View banner;
    private final Runnable expire = this::refreshBanner;
    private final Runnable recheck = () -> {
        if (GOOGLE_HOME.equals(lastWindow) && !HomeActivity.inFront) openCouch("again");
    };

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cls = event.getClassName();
        if (cls == null) return;
        lastWindow = cls.toString();
        if (!GOOGLE_HOME.equals(lastWindow)) return;
        openCouch("google home");
        main.removeCallbacks(recheck);
        main.postDelayed(recheck, RECHECK_MS);
    }

    private void openCouch(String why) {
        UserManager users = getSystemService(UserManager.class);
        if (users != null && !users.isUserUnlocked()) return;
        try {
            startActivity(new Intent(this, HomeActivity.class)
                    .setAction(HomeActivity.ACTION_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Log.i(TAG, "home: " + why);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not open Couch: " + e);
        }
    }

    /**
     * Connected (after a restart, or after Couch was updated, which closes it and leaves Google's home in front with no
     * new window event to react to): if Google's home is what's showing, replace it now. App usage events say which
     * screen came to the front last, without reading the screen.
     */
    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = this;
        refreshBanner();
        main.postDelayed(() -> {
            if (!HomeActivity.inFront && GOOGLE_HOME.equals(frontScreen())) openCouch("connected");
        }, 1500);
    }

    /** Test mode was switched on or off: show or take down the banner. Safe to call from any thread. */
    static void testModeChanged() {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (running != null) running.refreshBanner();
        });
    }

    /**
     * Shows test mode's banner over every app (an accessibility overlay needs no other permission) in the bottom-right
     * corner, in the margin TV screens keep clear, or takes it down; and takes it down by itself when test mode runs out.
     */
    private void refreshBanner() {
        main.removeCallbacks(expire);
        WindowManager wm = getSystemService(WindowManager.class);
        boolean on = TestMode.on(this);
        try {
            if (on && banner == null) {
                banner = TestMode.banner(this);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.END;
                lp.x = Tv.dp(this, 14);
                lp.y = Tv.dp(this, 10);
                wm.addView(banner, lp);
            } else if (!on && banner != null) {
                wm.removeView(banner);
                banner = null;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "test banner: " + e);
            banner = null;
        }
        if (on) main.postDelayed(expire, Math.max(1000, TestMode.until(this) - System.currentTimeMillis() + 500));
    }

    /** The activity that last came to the front in the past ten minutes, or "" if unknown. */
    private String frontScreen() {
        android.app.usage.UsageStatsManager usage = getSystemService(android.app.usage.UsageStatsManager.class);
        if (usage == null) return "";
        long now = System.currentTimeMillis();
        String last = "";
        try {
            android.app.usage.UsageEvents events = usage.queryEvents(now - 10 * 60_000, now);
            android.app.usage.UsageEvents.Event e = new android.app.usage.UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(e);
                if (e.getEventType() == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED && e.getClassName() != null)
                    last = e.getClassName();
            }
        } catch (RuntimeException ignored) {
            // No usage access: leave it to the next window change.
        }
        return last;
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        main.removeCallbacks(recheck);
        main.removeCallbacks(expire);
        if (banner != null) {
            try {
                getSystemService(WindowManager.class).removeView(banner);
            } catch (RuntimeException ignored) {
                // Already gone with the service.
            }
            banner = null;
        }
        super.onDestroy();
    }

    /**
     * For the watch history: reads what an app's player labels itself, for apps that name nothing in their playback
     * session (Apple TV shows "S4, E10 · Being Alive, Ted Lasso"). Called by {@link NowPlayingListener} only when that
     * app starts, pauses or changes item, and only reads the screen if that app is the one in front. Main thread.
     */
    static void readTitle(String pkg) {
        HomeRedirect me = running;
        if (me == null) return;
        android.view.accessibility.AccessibilityNodeInfo root;
        try {
            root = me.getRootInActiveWindow();
        } catch (RuntimeException e) {
            return;
        }
        if (root == null || root.getPackageName() == null || !pkg.contentEquals(root.getPackageName())) return;
        java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int seen = 0;
        String hint = null;
        while (!queue.isEmpty() && seen++ < 600) {
            android.view.accessibility.AccessibilityNodeInfo n = queue.poll();
            for (CharSequence label : new CharSequence[]{n.getContentDescription(), n.getText()}) {
                if (label == null) continue;
                Object[] t = Viewing.parseApplePlayer(label.toString());
                if (t != null) {
                    Log.i(TAG, "screen title: " + label);
                    History.get(me).screenTitle(pkg, (String) t[0], (Integer) t[1], (Integer) t[2], (String) t[3]);
                    return;
                }
                if (hint == null && label.toString().contains(" · ")) hint = label.toString();
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                android.view.accessibility.AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) queue.add(c);
            }
        }
        // Titles aren't logged unless they match; a near miss shows its shape so a new label format can be added.
        Log.i(TAG, "screen title: none in " + seen + " elements" + (hint == null ? "" : ", nearest: " + hint));
    }

    /** Whether the helper is turned on in Android's accessibility settings. */
    static boolean enabled(Context ctx) {
        String list = Settings.Secure.getString(ctx.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(list)) return false;
        ComponentName me = new ComponentName(ctx, HomeRedirect.class);
        for (String s : list.split(":")) {
            ComponentName c = ComponentName.unflattenFromString(s);
            if (me.equals(c)) return true;
        }
        return false;
    }
}
