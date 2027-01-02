package dev.couch.home;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shows the home screen and feeds it: apps, Continue watching rows, weather and the clock. */
public final class HomeActivity extends Activity implements HomeScreen.Host {
    private static final String TAG = "CouchHome";
    private static final long IDLE_AFTER_MS = 3L * 60 * 1000;
    private static final int REQ_LISTINGS = 1;
    private static final int REQ_LOCATION = 2;
    private static final int REQ_VOICE = 3;
    /** Sent by HomeRedirect when the Home button (or anything else) would have shown Google TV's home screen. */
    static final String ACTION_HOME = "dev.couch.home.HOME";
    /** Whether Couch is the screen in front, for HomeRedirect. */
    static volatile boolean inFront;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Runnable goIdle = this::goIdle;
    private final BroadcastReceiver ticker = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            screen.tickClock();
            refreshDiscovery();
            refreshClips();
            refreshTheatresAndComing();
        }
    };

    private HomeScreen screen;
    private boolean wakingKey;
    /** Until the first key press, focus follows the data as it arrives, so Resume is ready when the titles arrive. */
    private boolean userMoved;
    private boolean chartLoading;
    private long nextAttempt;
    private final ExecutorService feedIO = Executors.newSingleThreadExecutor();
    private boolean resumed;

    private void refreshDiscovery() {
        if (chartLoading || !Discovery.due(this) || android.os.SystemClock.elapsedRealtime() < nextAttempt) return;
        chartLoading = true;
        feedIO.execute(() -> {
            try {
                List<Discovery.Pick> picks = Discovery.refresh(this);
                main.post(() -> { if (!isDestroyed()) screen.setEdition(picks); });
            } catch (Exception e) {
                Log.w("CouchDiscovery", "Keeping previous edition: " + e.getClass().getSimpleName());
            } finally {
                main.post(() -> {
                    chartLoading = false;
                    nextAttempt = android.os.SystemClock.elapsedRealtime() + 15 * 60_000L;
                });
            }
        });
    }

    @Override public void launchPick(Discovery.Pick pick) {
        if (pick.service == null) {
            rentOrBuy(pick);
            return;
        }
        final int request = ++launchRequest;
        History.launched(this, pick, "home");
        io.execute(() -> {
            String link = "";
            try { link = Discovery.resolveLink(this, pick); }
            catch (Exception e) { Log.i("CouchDiscovery", "Title link unavailable"); }
            final String result = link;
            main.post(() -> {
                if (!resumed || isDestroyed() || request != launchRequest || !screen.viewing(pick)) return;
                Intent target = result.isEmpty() ? null : new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(result))
                        .setPackage(pick.service.pkg);
                if (target == null || target.resolveActivity(getPackageManager()) == null) {
                    target = getPackageManager().getLeanbackLaunchIntentForPackage(pick.service.pkg);
                    android.widget.Toast.makeText(this, "Title link unavailable · " + pick.service.label,
                            android.widget.Toast.LENGTH_SHORT).show();
                }
                if (target != null) start(target);
            });
        });
    }
    private int launchRequest;

    /** A title none of our services carry: search for it, so Google TV can show where to rent or buy it. */
    private void rentOrBuy(Discovery.Pick pick) {
        start(whereToWatch(this, pick));
    }

    static Intent whereToWatch(Context ctx, Discovery.Pick pick) {
        Intent search = new Intent("android.search.action.GLOBAL_SEARCH")
                .putExtra(android.app.SearchManager.QUERY, pick.title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (search.resolveActivity(ctx.getPackageManager()) == null)
            search = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                    "market://search?c=movies&q=" + android.net.Uri.encode(pick.title)));
        return search;
    }

    private boolean clipsLoading, releasesLoading;

    /** Pulls In Theatres and Coming Soon from TMDB, at most daily. */
    private void refreshTheatresAndComing() {
        if (releasesLoading || (!Discovery.theatresDue(this) && !Discovery.comingDue(this))) return;
        releasesLoading = true;
        feedIO.execute(() -> {
            try {
                if (Discovery.theatresDue(this)) {
                    List<Discovery.Pick> t = Discovery.refreshInTheatres(this);
                    main.post(() -> { if (!isDestroyed()) screen.setTheatres(t); });
                }
                if (Discovery.comingDue(this)) {
                    List<Discovery.Pick> c = Discovery.refreshComingSoon(this);
                    main.post(() -> { if (!isDestroyed()) screen.setComingSoon(c); });
                }
            } catch (Exception e) {
                Log.i("CouchDiscovery", "Keeping previous releases: " + e.getClass().getSimpleName());
            } finally {
                main.post(() -> releasesLoading = false);
            }
        });
    }

    /** Pulls Watch Later titles from a Mac at home (tools/clips), at most every half hour. */
    private void refreshClips() {
        if (clipsLoading || !Clips.due(this)) return;
        clipsLoading = true;
        feedIO.execute(() -> {
            try {
                List<Discovery.Pick> picks = Clips.refresh(this);
                main.post(() -> { if (!isDestroyed()) screen.setClips(picks); });
            } catch (Exception e) {
                Log.i("CouchClips", "Keeping previous Watch Later: " + e.getClass().getSimpleName());
            } finally {
                main.post(() -> clipsLoading = false);
            }
        });
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen = new HomeScreen(this, this);
        setContentView(screen.root);
        screen.setClips(Clips.cached(this));
        screen.setTheatres(Discovery.inTheatres(this));
        screen.setComingSoon(Discovery.comingSoon(this));
        debugShow(getIntent());
        searchPerson(getIntent());
        handleVoiceIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (ACTION_HOME.equals(intent.getAction())) screen.goHome();
        debugShow(intent);
        searchPerson(intent);
        handleVoiceIntent(intent);
    }

    static final String ACTION_PERSON = "dev.couch.home.PERSON";
    static final String ACTION_VOICE_SEARCH = "dev.couch.home.VOICE_SEARCH";
    static final String ACTION_VOICE_SECTION = "dev.couch.home.VOICE_SECTION";

    static Intent voiceSearch(Context ctx, String query) {
        return new Intent(ctx, HomeActivity.class)
                .setAction(ACTION_VOICE_SEARCH)
                .putExtra("query", query)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    static Intent voiceSection(Context ctx, String section) {
        return new Intent(ctx, HomeActivity.class)
                .setAction(ACTION_VOICE_SECTION)
                .putExtra("section", section)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private void handleVoiceIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (ACTION_VOICE_SEARCH.equals(action)) {
            String q = intent.getStringExtra("query");
            if (q != null && !q.isEmpty()) screen.voiceSearch(q);
        } else if (ACTION_VOICE_SECTION.equals(action)) {
            String sec = intent.getStringExtra("section");
            if (sec != null && !sec.isEmpty()) screen.voiceSection(sec);
        }
    }

    /** Search opened on one person's titles: a face chosen in Watch History's side panel. */
    static Intent person(android.content.Context ctx, int id, String name, String photo) {
        return new Intent(ctx, HomeActivity.class).setAction(ACTION_PERSON).putExtra("person", id)
                .putExtra("name", name).putExtra("photo", photo == null ? "" : photo)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private void searchPerson(Intent intent) {
        if (intent == null || !ACTION_PERSON.equals(intent.getAction())) return;
        int id = intent.getIntExtra("person", 0);
        String name = intent.getStringExtra("name");
        if (id <= 0 || name == null) return;
        String photo = intent.getStringExtra("photo");
        // Opened from a card's panel in Watch History: Back goes there again, with the panel open.
        Intent back = null;
        String card = intent.getStringExtra("back_card");
        if (card != null)
            back = new Intent(this, HistoryActivity.class).putExtra("open_card", card)
                    .putExtra("open_year", intent.getIntExtra("back_year", 0))
                    .putExtra("open_month", intent.getIntExtra("back_month", 0));
        Intent backTo = back;
        main.post(() -> screen.searchPerson(id, name, photo == null || photo.isEmpty() ? null : photo, backTo));
    }

    /** Debug builds only: `am start ... --es show settings|apps|home` opens a screen without pressing keys. */
    private void debugShow(Intent intent) {
        if (!BuildConfig.DEBUG || intent == null || !intent.hasExtra("show")) return;
        String show = intent.getStringExtra("show");
        main.postDelayed(() -> screen.show("settings".equals(show) ? HomeScreen.Page.SETTINGS
                : "apps".equals(show) ? HomeScreen.Page.APPS : HomeScreen.Page.HOME, null), 1500);
    }

    @Override protected void onResume() {
        super.onResume();
        inFront = true;
        IntentFilter filter = new IntentFilter(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(ticker, filter);
        screen.tickClock();
        screen.setActive(true);
        loadApps();
        loadWatchItems();
        screen.reloadSaved();
        resumed = true;
        refreshDiscovery();
        refreshClips();
        loadWeather();
        restartIdleTimer();
    }

    @Override protected void onPause() {
        super.onPause();
        inFront = false;
        resumed = false;
        launchRequest++;
        unregisterReceiver(ticker);
        main.removeCallbacks(goIdle);
        main.removeCallbacks(releaseScreen);
        releaseScreen.run();
        screen.setActive(false);
        screen.setIdle(false);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        feedIO.shutdownNow();
        io.shutdownNow();
    }

    // ----- loading -----

    private void loadApps() {
        io.execute(() -> {
            List<AppsRepo.App> apps = AppsRepo.load(this);
            java.util.Map<String, Long> used = Usage.recentlyUsed(this);
            main.post(() -> {
                screen.setApps(apps, used);
                if (!userMoved) screen.focusFirst();
            });
        });
    }

    private void loadWatchItems() {
        boolean allowed = WatchNextRepo.hasPermission(this);
        io.execute(() -> {
            List<WatchItem> items = allowed ? WatchNextRepo.read(this) : java.util.Collections.emptyList();
            main.post(() -> {
                screen.setWatchItems(items, allowed);
                screen.refreshSettings();
                if (!userMoved) screen.focusFirst();
            });
        });
    }

    private void loadWeather() {
        boolean allowed = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        screen.setLocationAllowed(allowed);
        screen.refreshSettings();
        if (!allowed) return;
        io.execute(() -> {
            Weather.Now now = Weather.fetch(this);
            main.post(() -> {
                screen.setWeather(now);
                screen.refreshSettings();
            });
        });
    }

    // ----- HomeScreen.Host -----

    @Override public void start(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            // The target went away, or refuses to be started from outside; the screen simply stays.
            Log.w(TAG, "could not start " + intent + ": " + e);
        }
    }

    @Override public void requestListingsPermission() {
        requestPermissions(new String[] {WatchNextRepo.READ_TV_LISTINGS}, REQ_LISTINGS);
    }

    @Override public void requestLocationPermission() {
        requestPermissions(new String[] {Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
    }

    /** Google's voice typing (on Google TV, the Google app's), with its own listening screen. */
    @Override public void listen() {
        Intent voice = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a title or a name")
                .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        // Straight to the Google app's listening screen, without Android asking which app to use.
        Intent google = new Intent(voice).setPackage("com.google.android.katniss");
        if (google.resolveActivity(getPackageManager()) != null) voice = google;
        try {
            startActivityForResult(voice, REQ_VOICE);
        } catch (RuntimeException e) {
            Log.w(TAG, "voice typing unavailable: " + e);
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_VOICE || result != RESULT_OK || data == null) return;
        java.util.ArrayList<String> words =
                data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        if (words != null && !words.isEmpty()) screen.voiceResult(words.get(0));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQ_LISTINGS) loadWatchItems();
        if (code == REQ_LOCATION) loadWeather();
    }

    // ----- keys -----

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        restartIdleTimer();
        if (screen.isIdle()) {
            // The first press only brings the screen back; it is not also delivered to whatever has focus.
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                wakingKey = true;
                screen.setIdle(false);
                screen.focusFirst();
            }
            return true;
        }
        if (wakingKey) {
            if (event.getAction() == KeyEvent.ACTION_UP) wakingKey = false;
            return true;
        }
        userMoved = true;
        if (event.getAction() == KeyEvent.ACTION_DOWN && isNavigationKey(event.getKeyCode()) && screen.recoverFocus())
            return true;
        if (screen.handleKey(event)) return true;
        boolean handled = super.dispatchKeyEvent(event);
        if (BuildConfig.DEBUG && event.getAction() == KeyEvent.ACTION_UP) {
            Log.d(TAG, "key " + KeyEvent.keyCodeToString(event.getKeyCode()) + " -> " + screen.focusName());
        }
        return handled;
    }

    private static boolean isNavigationKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return true;
            default:
                return false;
        }
    }

    @Override public void onBackPressed() {
        if (screen.onBack()) return;
        // As the home screen there is nowhere to go back to; as an ordinary app, Back leaves.
        if (!isDefaultHome() && !HomeRedirect.enabled(this)) super.onBackPressed();
    }

    private void goIdle() {
        screen.setIdle(true);
        // Keep the ambient screen up instead of Google's screensaver, but only until the TV's own sleep time:
        // then let go, and the TV sleeps as the person set it to.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        long sleep = android.provider.Settings.Secure.getLong(getContentResolver(), "sleep_timeout", -1);
        long hold = sleep > 0 ? Math.max(60_000, sleep - IDLE_AFTER_MS) : 60L * 60 * 1000;
        main.removeCallbacks(releaseScreen);
        main.postDelayed(releaseScreen, hold);
    }

    private final Runnable releaseScreen =
            () -> getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    private void restartIdleTimer() {
        main.removeCallbacks(goIdle);
        main.removeCallbacks(releaseScreen);
        releaseScreen.run();
        main.postDelayed(goIdle, IDLE_AFTER_MS);
    }

    private boolean isDefaultHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }
}
