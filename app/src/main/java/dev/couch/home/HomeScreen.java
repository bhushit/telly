package dev.couch.home;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The launcher's screens and how they connect: Home (the hero, the app row and Continue Watching), the Apps page,
 * Settings, the app menu with move mode, and the idle clock. Built in code so it needs only a Context.
 *
 * <p>Look and spacing come from {@link Tv}; the rules are in couch/DESIGN.md.
 */
final class HomeScreen implements HomeApps.Listener, SettingsPage.State, SearchPage.Owner {
    interface Host {
        void start(Intent intent);

        void launchPick(Discovery.Pick pick);

        void requestListingsPermission();

        void requestLocationPermission();

        /** Voice typing for Search; the words come back through {@link HomeScreen#voiceResult}. */
        void listen();
    }

    enum Page { HOME, APPS, SETTINGS, SEARCH }

    final FrameLayout root;
    private final Context ctx;
    private final Host host;
    private final HomeApps apps;
    private final CinemaHome cinema;
    private final AppsPage appsPage;
    private final SettingsPage settings;
    private final SearchPage search;
    /** Where Search was opened from, so Back returns there. */
    private Page searchFrom = Page.HOME;
    /** The title Search put in the hero; Back from it returns to Search. */
    private Discovery.Pick fromSearch;
    private final TvMenu menu;
    private final TvMenu.Toast toast;
    private final Ambient ambient;
    private String clockText = "";
    private View beforeIdle;

    private Page page = Page.HOME;
    private boolean active, idleOn;
    private boolean listingsAllowed, locationAllowed = true;
    private Weather.Now weather;
    private List<WatchItem> items = Collections.emptyList();
    /** What the apps reported, before entries the viewer removed are left out. */
    private List<WatchItem> rawWatch = Collections.emptyList();
    private boolean rawAllowed;
    private String watchSignature;
    /** The app being moved, and on which page. */
    private String moving;
    private Page movingOn;

    HomeScreen(Context ctx, Host host) {
        this.ctx = ctx;
        this.host = host;
        apps = new HomeApps(ctx);
        apps.setListener(this);

        root = new FrameLayout(ctx);
        root.setBackgroundColor(0xFF05060D);

        cinema = new CinemaHome(ctx, this);
        root.addView(cinema, new FrameLayout.LayoutParams(-1, -1));
        appsPage = new AppsPage(ctx, this);
        appsPage.setVisibility(View.GONE);
        root.addView(appsPage, new FrameLayout.LayoutParams(-1, -1));
        settings = new SettingsPage(ctx, this);
        settings.setVisibility(View.GONE);
        root.addView(settings, new FrameLayout.LayoutParams(-1, -1));
        search = new SearchPage(ctx, this);
        search.setVisibility(View.GONE);
        root.addView(search, new FrameLayout.LayoutParams(-1, -1));

        // Shown when nobody is using the TV: paintings from The Met with the time.
        ambient = new Ambient(ctx);
        ambient.setVisibility(View.GONE);
        root.addView(ambient, new FrameLayout.LayoutParams(-1, -1));

        menu = new TvMenu(ctx);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        toast = new TvMenu.Toast(ctx);
        root.addView(toast, new FrameLayout.LayoutParams(-1, -1));

        show(Page.HOME, null);
        tickClock();
    }

    // ------------------------------------------------------------------ data in

    void setWatchItems(List<WatchItem> list, boolean allowed) {
        rawWatch = list == null ? Collections.emptyList() : new ArrayList<>(list);
        rawAllowed = allowed;
        list = HiddenWatch.filter(HiddenWatch.load(ctx), rawWatch);
        List<WatchItem> next = new ArrayList<>();
        if (list != null)
            for (WatchItem item : list)
                if (item.type == WatchItem.TYPE_CONTINUE || item.type == WatchItem.TYPE_NEXT) next.add(item);
        StringBuilder sig = new StringBuilder(allowed ? "y" : "n");
        for (WatchItem it : next)
            sig.append('|').append(it.pkg).append(':').append(it.id).append(':').append(it.title)
                    .append(':').append(it.positionMs).append(':').append(it.durationMs)
                    .append(':').append(it.intentUri).append(':').append(it.episodeLabel());
        listingsAllowed = allowed;
        if (sig.toString().equals(watchSignature)) return;
        watchSignature = sig.toString();
        items = next;
        cinema.setWatchItems(next);
        updateIdleText();
    }

    /** @param used package to last-used time for apps in regular use, or null when usage access is not granted */
    void setApps(List<AppsRepo.App> installed, Map<String, Long> used) {
        if (apps.setInstalled(installed, used)) onAppsChanged();
    }

    @Override
    public void onAppsChanged() {
        java.util.Map<Object, int[]> before = Reflow.capture(cinema.dock(), appsPage.homeGrid(), appsPage.libraryGrid());
        cinema.setApps(apps.all(), apps.shown(), apps.hidden());
        appsPage.setApps(apps);
        Reflow.play(root, before, cinema.dock(), appsPage.homeGrid(), appsPage.libraryGrid());
    }

    void setWeather(Weather.Now now) {
        weather = now;
        updateIdleText();
    }

    void setLocationAllowed(boolean allowed) {
        locationAllowed = allowed;
    }

    void setEdition(List<Discovery.Pick> picks) {
        cinema.setEdition(picks);
    }

    /** Titles from the household's saved YouTube clips, for Watch Later. */
    void setClips(List<Discovery.Pick> picks) {
        cinema.setClips(picks);
    }

    void setTheatres(List<Discovery.Pick> picks) {
        cinema.setTheatres(picks);
    }

    void setComingSoon(List<Discovery.Pick> picks) {
        cinema.setComingSoon(picks);
    }

    void tickClock() {
        Calendar now = Calendar.getInstance();
        String pattern = DateFormat.is24HourFormat(ctx) ? "HH:mm" : "h:mm";
        clockText = new SimpleDateFormat(pattern, Locale.getDefault()).format(now.getTime());
        updateIdleText();
    }

    /** Whether the screen is actually showing; the slideshow only runs while it is. */
    void setActive(boolean on) {
        active = on;
        cinema.setRunning(on && !idleOn);
    }

    // ------------------------------------------------------------------ pages

    /** Shows a page and puts focus on {@code focusKey} there (an app package or a Couch tile), or its default. */
    void show(Page next, String focusKey) {
        if (moving != null) stopMoving();
        menu.dismiss();
        ViewGroup from = currentPage();
        page = next;
        ViewGroup to = currentPage();
        transition(from, to, next.ordinal() > pageOf(from).ordinal());
        cinema.setRunning(active && !idleOn && next == Page.HOME);
        if (next == Page.HOME) {
            if (CinemaHome.SEARCH.equals(focusKey)) cinema.focusSearchTile();
            else if (!HERO.equals(focusKey)) cinema.focusTile();
        } else if (next == Page.APPS) {
            if (focusKey != null) appsPage.focusKey(focusKey);
            else appsPage.focusFirst();
        } else if (next == Page.SEARCH) search.open(!RETURN.equals(focusKey));
        else settings.refresh(focusKey);
    }

    /** Focus keys for {@link #show}: keep the hero as it is, or return to Search where it was left. */
    private static final String HERO = "couch:hero", RETURN = "couch:return";

    private Page pageOf(ViewGroup v) {
        return v == cinema ? Page.HOME : v == appsPage ? Page.APPS : v == search ? Page.SEARCH : Page.SETTINGS;
    }

    /**
     * Going deeper, the new page settles in from slightly larger while the old one recedes; going back, the
     * reverse. Focus moves at once, so a quick press is never lost to the animation.
     */
    private void transition(ViewGroup from, ViewGroup to, boolean deeper) {
        for (ViewGroup v : new ViewGroup[] {cinema, appsPage, settings, search})
            if (v != from && v != to) {
                v.setVisibility(View.GONE);
                v.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            }
        // The page we leave blocks focus while it fades and unblocks when the fade ends. A quick Back cancels that
        // fade, so the page coming in must unblock itself here, or it stays deaf to the remote.
        to.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (from == to || !Tv.motion() || !root.isAttachedToWindow()) {
            from.setVisibility(from == to ? View.VISIBLE : View.GONE);
            to.setVisibility(View.VISIBLE);
            to.setAlpha(1f);
            to.setScaleX(1f);
            to.setScaleY(1f);
            return;
        }
        float in = deeper ? 1.03f : .98f, out = deeper ? .98f : 1.03f;
        from.animate().cancel();
        to.animate().cancel();
        from.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        from.animate().alpha(0f).scaleX(out).scaleY(out).setDuration(180).setInterpolator(Tv.EXIT).withLayer()
                .withEndAction(() -> {
                    from.setVisibility(View.GONE);
                    from.setAlpha(1f);
                    from.setScaleX(1f);
                    from.setScaleY(1f);
                    from.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                }).start();
        to.setVisibility(View.VISIBLE);
        to.bringToFront();
        menu.bringToFront();
        toast.bringToFront();
        to.setAlpha(0f);
        to.setScaleX(in);
        to.setScaleY(in);
        to.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(Tv.ENTER).withLayer().start();
    }

    void openApps() {
        show(Page.APPS, null);
    }

    /** The Home button: back to Home at rest, whatever page, menu or move was open. */
    void goHome() {
        fromSearch = null;
        if (idleOn) setIdle(false);
        show(Page.HOME, null);
    }

    /** Search, from Home's Search tile or the Apps page. */
    void openSearch() {
        backFromPerson = null;
        searchFrom = page == Page.APPS ? Page.APPS : Page.HOME;
        fromSearch = null;
        show(Page.SEARCH, null);
    }

    /** Where Back from Search goes when it was opened on a person from elsewhere (Watch History's panel). */
    private Intent backFromPerson;

    /** Search, opened on one person's titles (from a face in Watch History); {@code back} is where Back returns. */
    void searchPerson(int id, String name, String photo, Intent back) {
        searchFrom = Page.HOME;
        fromSearch = null;
        backFromPerson = back;
        show(Page.SEARCH, null);
        search.showPerson(id, name, photo);
    }

    void voiceResult(String words) {
        if (page == Page.SEARCH) search.voiceResult(words);
    }

    void voiceSearch(String query) {
        backFromPerson = null;
        searchFrom = Page.HOME;
        fromSearch = null;
        show(Page.SEARCH, null);
        search.voiceResult(query);
    }

    void voiceSection(String section) {
        if ("settings".equals(section)) {
            show(Page.SETTINGS, null);
        } else {
            show(Page.HOME, null);
        }
    }

    // ------------------------------------------------------------------ SearchPage.Owner

    @Override
    public java.util.Set<String> installedApps() {
        return new java.util.HashSet<>(apps.all().keySet());
    }

    @Override
    public List<Discovery.Pick> thisWeek() {
        return cinema.picks();
    }

    @Override
    public void openFromSearch(Discovery.Pick pick) {
        fromSearch = pick;
        show(Page.HOME, HERO);
        cinema.showChosen(pick);
    }

    @Override
    public void listen() {
        host.listen();
    }

    @Override
    public void flash(String message) {
        toast.flash(message);
    }

    void reloadSaved() {
        cinema.reloadSaved();
    }

    /** Couch's own tiles on the Apps page. */
    /** Pick Tonight opened on one Watch Later title: its trailer first, the rest of Watch Later after it. */
    void openPicker(Discovery.Pick p) {
        host.start(PickerActivity.startingWith(ctx, p.key));
    }

    void openTheatresPicker(Discovery.Pick p) {
        host.start(PickerActivity.startingSource(ctx, "theatres", p.key));
    }

    void openComingSoonPicker(Discovery.Pick p) {
        host.start(PickerActivity.startingSource(ctx, "coming", p.key));
    }

    void openCouch(String key) {
        switch (key) {
            case AppsPage.SETTINGS:
                show(Page.SETTINGS, null);
                break;
            case AppsPage.SEARCH:
                openSearch();
                break;
            case AppsPage.PICK:
                host.start(new Intent(ctx, PickerActivity.class));
                break;
            case AppsPage.HISTORY:
                host.start(new Intent(ctx, HistoryActivity.class));
                break;
            case AppsPage.STORE:
                Intent store = ctx.getPackageManager().getLeanbackLaunchIntentForPackage("com.android.vending");
                if (store == null)
                    store = new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=apps&c=apps"));
                startIfHandled(store);
                break;
            default:
                break;
        }
    }

    void openApp(AppsRepo.App app) {
        host.start(app.launch);
    }

    boolean viewing(Discovery.Pick pick) {
        return page == Page.HOME && cinema.viewing(pick);
    }

    void openFeatured(Discovery.Pick pick) {
        host.launchPick(pick);
    }

    void openFeaturedTrailer(Discovery.Pick pick) {
        host.start(PickerActivity.fromHero(ctx, pick));
    }

    void openTrailer(Discovery.Pick pick) {
        if (!pick.trailer.isEmpty())
            host.start(new Intent(ctx, TrailerActivity.class).putExtra("video", pick.trailer));
    }

    void launchWatchItem(WatchItem item) {
        Intent intent = WatchNextRepo.launchIntent(ctx, item);
        if (intent != null) host.start(intent);
        else toast.flash(ctx.getString(R.string.cannot_play));
    }

    /**
     * Safety net for a remote press that would go nowhere: with no menu open and nothing focused, the page is
     * unblocked and focus goes back to its first thing. Returns whether it had to.
     */
    boolean recoverFocus() {
        if (menu.isShowing() || moving != null || root.findFocus() != null) return false;
        ViewGroup current = currentPage();
        current.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        focusFirst();
        android.util.Log.w("CouchHome", "Focus was lost on " + page + "; put it back");
        return true;
    }

    /** Puts the remote on the first thing worth pressing on the current page. */
    void focusFirst() {
        if (page == Page.HOME) {
            if (!cinema.hasFocus()) cinema.focusTile();
        } else if (page == Page.APPS) {
            if (!appsPage.hasFocus()) appsPage.focusFirst();
        } else if (page == Page.SEARCH) search.focusDefault();
        else if (!settings.hasFocus()) settings.refresh(null);
    }

    // ------------------------------------------------------------------ app menu and move mode

    /** The menu for an app tile, opened by holding OK on it on Home or the Apps page. */
    void showAppMenu(View tile, String pkg) {
        AppsRepo.App app = apps.app(pkg);
        if (app == null) return;
        List<TvMenu.Item> choices = new ArrayList<>();
        Page on = page;
        if (apps.onHome(pkg)) {
            choices.add(new TvMenu.Item("Move", () -> startMoving(pkg)));
            choices.add(new TvMenu.Item("Remove from Home", () -> remove(pkg, on)));
        } else {
            choices.add(new TvMenu.Item("Add to Home", () -> {
                apps.add(pkg);
                toast.flash("Added " + app.label + " to Home");
            }));
        }
        choices.add(new TvMenu.Item("App Info", () -> startIfHandled(
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)))));
        ViewGroup current = currentPage();
        current.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        menu.show(tile, app.label, choices, () -> current.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS));
    }

    /**
     * The menu for a Watch Later title, from the hero's More button or by holding OK on its card. From the row it
     * also offers Watch, so a title can be opened without visiting the hero.
     */
    void showPickMenu(View anchor, Discovery.Pick p, boolean fromRow) {
        List<TvMenu.Item> choices = new ArrayList<>();
        if (fromRow)
            choices.add(new TvMenu.Item(p.service == null ? CinemaHome.watchLabel(p) : "Watch on " + p.service.label, () -> {
                cinema.showInHero(p);
                openFeatured(p);
            }));
        if (fromRow && !p.trailer.isEmpty()) choices.add(new TvMenu.Item("Trailer", () -> openTrailer(p)));
        if (!p.clip.isEmpty())
            choices.add(new TvMenu.Item(p.clipLong ? "Your Saved Recap" : "Your Saved Clip", () -> openClip(p)));
        String reel = cinema.savedReel(p);
        if (!reel.isEmpty()) choices.add(new TvMenu.Item("Your Saved Reel", () ->
                host.start(ReelActivity.intent(ctx, reel))));
        // Thumbs alone once we've watched it (Watch History or Continue Watching); before that, with Already Watched.
        if (Taste.watched(ctx, p.title) || inContinueWatching(p.title))
            choices.add(Taste.rate(ctx, p.title, -1, p.key, p, "home", toast::flash));
        else choices.add(Taste.seen(ctx, p.title, p.key, p, "home", mark -> {
            Signals.log(ctx, "already_watched", p, "home", null);
            History.mark(ctx, p, "home");
            PickerActivity.markWatched(ctx, p.key);
            cinema.removeFromWatchLater(p);
            toast.flash(Taste.seenSaid(p.title, mark));
        }));
        choices.add(new TvMenu.Item("Remove from Watch Later", () -> {
            cinema.removeFromWatchLater(p);
            toast.flash("Removed " + p.title + " from Watch Later");
        }));
        cinema.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        menu.show(anchor, p.title, choices, () -> cinema.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS));
    }

    private boolean inContinueWatching(String title) {
        String want = PickerActivity.norm(title);
        for (WatchItem w : items) if (w.title != null && PickerActivity.norm(w.title).equals(want)) return true;
        return false;
    }

    /** The menu for a Continue Watching card, opened by holding OK on it. */
    void showWatchMenu(View anchor, WatchItem item) {
        String app = AppsRepo.labelOf(ctx, item.pkg);
        List<TvMenu.Item> choices = new ArrayList<>();
        choices.add(new TvMenu.Item((item.type == WatchItem.TYPE_CONTINUE ? "Resume in " : "Play in ") + app,
                () -> launchWatchItem(item)));
        if (item.title != null && !item.title.isEmpty())
            choices.add(Taste.rate(ctx, item.title, Taste.season(item.season), null, null, "continue_watching",
                    toast::flash));
        choices.add(new TvMenu.Item("Remove from Continue Watching", () -> {
            int at = items.indexOf(item);
            HiddenWatch.hide(ctx, item);
            watchSignature = null;
            setWatchItems(rawWatch, rawAllowed);
            cinema.focusResume(at);
            toast.flash("Removed " + item.title + " from Continue Watching");
        }));
        cinema.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        // A show's season is what the thumbs rate, so the heading names it.
        int season = Taste.season(item.season);
        menu.show(anchor, season >= 0 ? item.title + " · Season " + season : item.title, choices,
                () -> cinema.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS));
    }

    /** The saved clip itself, in the YouTube app: a reminder of why the title was saved. */
    void openClip(Discovery.Pick p) {
        Uri video = Uri.parse("https://www.youtube.com/watch?v=" + p.clip);
        Intent youtube = new Intent(Intent.ACTION_VIEW, video).setPackage("com.google.android.youtube.tv");
        if (youtube.resolveActivity(ctx.getPackageManager()) == null) youtube = new Intent(Intent.ACTION_VIEW, video);
        startIfHandled(youtube);
    }

    private void remove(String pkg, Page on) {
        AppsRepo.App app = apps.app(pkg);
        int index = apps.shown().indexOf(pkg);
        apps.remove(pkg);
        toast.flash("Removed " + (app == null ? "app" : app.label) + " from Home");
        // Land on the neighbour that took its place.
        List<String> shown = apps.shown();
        String next = shown.isEmpty() ? null : shown.get(Math.min(index, shown.size() - 1));
        if (on == Page.HOME) {
            View tile = next == null ? null : cinema.findViewWithTag(next);
            if (tile != null) tile.requestFocus();
            else cinema.focusTile();
        } else if (next != null) appsPage.focusKey(next);
        else appsPage.focusFirst();
    }

    private void startMoving(String pkg) {
        moving = pkg;
        movingOn = page;
        if (page == Page.HOME) cinema.setMoving(pkg);
        else appsPage.setMoving(pkg);
        toast.show(page == Page.HOME ? "Move with ◀ ▶   ·   OK when done" : "Move with the arrows   ·   OK when done");
    }

    private void stopMoving() {
        String pkg = moving;
        Page on = movingOn;
        moving = null;
        movingOn = null;
        if (on == Page.HOME) cinema.setMoving(null);
        else appsPage.setMoving(null);
        toast.hideNow();
        View tile = pkg == null ? null : currentPage().findViewWithTag(pkg);
        if (tile != null) tile.requestFocus();
    }

    /** Keys while an app is being moved. Returns true when the key was used up here. */
    boolean handleKey(KeyEvent event) {
        if (page == Page.SEARCH && !menu.isShowing()) return search.type(event);
        if (moving == null) return false;
        // The OK press that opened the menu may still be held; its repeats and release are not commands.
        if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
        int code = event.getKeyCode();
        boolean grid = movingOn == Page.APPS;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                apps.move(moving, -1);
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                apps.move(moving, 1);
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (grid) apps.move(moving, -AppsPage.columns());
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (grid) apps.move(moving, AppsPage.columns());
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (event.getRepeatCount() == 0) stopMoving();
                break;
            default:
                break;
        }
        return true;
    }

    // ------------------------------------------------------------------ back, idle

    /** True when Back was used up here. */
    boolean onBack() {
        if (menu.isShowing()) {
            menu.dismiss();
            return true;
        }
        if (page == Page.SETTINGS) {
            show(Page.APPS, AppsPage.SETTINGS);
            return true;
        }
        if (page == Page.APPS) {
            show(Page.HOME, null);
            return true;
        }
        if (page == Page.SEARCH) {
            if (backFromPerson != null) {
                Intent back = backFromPerson;
                backFromPerson = null;
                show(Page.HOME, null);
                host.start(back);
                return true;
            }
            if (search.inPerson()) search.leavePerson();
            else if (searchFrom == Page.APPS) show(Page.APPS, AppsPage.SEARCH);
            else show(Page.HOME, CinemaHome.SEARCH);
            return true;
        }
        if (fromSearch != null && cinema.viewing(fromSearch)) {
            fromSearch = null;
            show(Page.SEARCH, RETURN);
            return true;
        }
        fromSearch = null;
        return cinema.backToApps();
    }

    boolean isIdle() {
        return idleOn;
    }

    void setIdle(boolean on) {
        if (idleOn == on) return;
        idleOn = on;
        if (on && moving != null) stopMoving();
        if (on) menu.dismiss();
        cinema.setRunning(active && !on && page == Page.HOME);
        if (on) beforeIdle = root.findFocus();
        fade(currentPage(), !on);
        // Waking returns the remote to exactly where it was, not to whatever Android picks first.
        if (!on && beforeIdle != null && beforeIdle.isAttachedToWindow()) beforeIdle.requestFocus();
        if (on) {
            updateIdleText();
            ambient.bringToFront();
            ambient.start();
            fade(ambient, true);
        } else {
            fade(ambient, false);
            ambient.postDelayed(() -> {
                if (!idleOn) ambient.stop();
            }, 450);
        }
    }

    private void updateIdleText() {
        String line = new SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(new Date());
        if (weather != null)
            line += "  |  " + weather.tempLabel() + " " + weather.word().toLowerCase(Locale.getDefault());
        ambient.setTime(clockText, line);
    }

    // ------------------------------------------------------------------ SettingsPage.State

    @Override public boolean listingsAllowed() { return listingsAllowed; }

    @Override public boolean locationAllowed() { return locationAllowed; }

    @Override public Weather.Now weather() { return weather; }

    @Override public boolean homeArranged() { return apps.isManual(); }

    @Override public int hiddenWatchCount() { return HiddenWatch.count(ctx); }

    @Override public boolean couchIsHome() { return HomeRedirect.enabled(ctx); }

    @Override public boolean voiceIsAssistant() { return VoiceEngine.isAssistant(ctx); }

    @Override public String voiceSummary() {
        VoiceEngine.Mode m = VoiceEngine.mode(ctx);
        if (m != VoiceEngine.Mode.ON_DEVICE && !VoiceEngine.hasGeminiKey())
            return m.label + " (no Gemini key)";
        return m.label;
    }

    @Override public void chooseVoiceMode(View row) {
        VoiceEngine.Mode cur = VoiceEngine.mode(ctx);
        List<TvMenu.Item> choices = new ArrayList<>();
        for (VoiceEngine.Mode m : VoiceEngine.Mode.values()) {
            choices.add(TvMenu.Item.choice(m.label, m == cur, () -> {
                VoiceEngine.setMode(ctx, m);
                toast.flash("Voice: " + m.label);
                settings.refresh("Voice");
            }));
        }
        choices.add(new TvMenu.Item("Test Telly Voice", () ->
                host.start(new Intent(ctx, VoiceActivity.class))));
        settings.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        menu.show(row, "Telly Voice", choices,
                () -> settings.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS));
    }

    @Override public boolean pickerFullScreen() { return PickerActivity.idleFullScreen(ctx); }

    @Override public void togglePickerFullScreen() {
        boolean next = !PickerActivity.idleFullScreen(ctx);
        PickerActivity.setIdleFullScreen(ctx, next);
        toast.flash(next ? "Trailers go full screen after 12s" : "Full-screen trailers off");
        settings.refresh("Full-Screen Trailers");
    }

    @Override
    public void restoreWatch() {
        HiddenWatch.clear(ctx);
        watchSignature = null;
        setWatchItems(rawWatch, rawAllowed);
        toast.flash("Continue Watching shows everything again");
        settings.refresh("Continue Watching");
    }

    @Override public int pickerHiddenCount() { return PickerActivity.hiddenCount(ctx); }

    @Override
    public void restorePicker() {
        PickerActivity.showAgain(ctx);
        toast.flash("Pick Tonight shows everything again");
        settings.refresh("Home Apps");
    }

    @Override public void allowListings() { host.requestListingsPermission(); }

    @Override public void allowLocation() { host.requestLocationPermission(); }

    @Override
    public void resetHome(View row) {
        List<TvMenu.Item> choices = new ArrayList<>();
        choices.add(new TvMenu.Item("Reset to Most Used", () -> {
            apps.reset();
            toast.flash("Home apps follow what you use");
            settings.refresh("Home Apps");
        }));
        choices.add(new TvMenu.Item("Cancel", () -> {}));
        settings.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        menu.show(row, "Home Apps", choices,
                () -> settings.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS));
    }

    @Override public void open(Intent intent) { startIfHandled(intent); }

    /** Called when a permission answer arrives, so Settings shows the new value. */
    void refreshSettings() {
        if (page == Page.SETTINGS) {
            View f = settings.findFocus();
            settings.refresh(f != null && f.getTag() instanceof String ? (String) f.getTag() : null);
        }
    }

    // ------------------------------------------------------------------ debug

    boolean settingsOpen() {
        return page == Page.SETTINGS;
    }

    /** What the remote is on, in words, for the debug log. */
    String focusName() {
        View v = root.findFocus();
        if (v == null) return "nothing";
        CharSequence d = v.getContentDescription();
        return page.name().toLowerCase(Locale.US) + " " + (d != null ? d : v.getClass().getSimpleName());
    }

    // ------------------------------------------------------------------ helpers

    static int kindLabel(int type) {
        switch (type) {
            case WatchItem.TYPE_NEXT: return R.string.kind_next;
            case WatchItem.TYPE_NEW: return R.string.kind_new;
            case WatchItem.TYPE_WATCHLIST: return R.string.kind_watchlist;
            default: return R.string.kind_continue;
        }
    }

    private ViewGroup currentPage() {
        return page == Page.HOME ? cinema : page == Page.APPS ? appsPage : page == Page.SEARCH ? search : settings;
    }

    private void startIfHandled(Intent intent) {
        if (intent == null) return;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (intent.resolveActivity(ctx.getPackageManager()) != null) host.start(intent);
    }

    private static void fade(View v, boolean in) {
        if (!v.isAttachedToWindow()) {
            v.setVisibility(in ? View.VISIBLE : View.GONE);
            v.setAlpha(in ? 1f : 0f);
            return;
        }
        if (in) {
            v.setAlpha(0f);
            v.setVisibility(View.VISIBLE);
            v.animate().alpha(1f).setDuration(400).withEndAction(null).start();
        } else {
            v.animate().alpha(0f).setDuration(400).withEndAction(() -> v.setVisibility(View.GONE)).start();
        }
    }
}
