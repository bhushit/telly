package dev.couch.home;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Search, after the Apple TV app: a large prompt line, an alphabetical keyboard on the left, and results on the
 * right that update as you type. Titles on our apps come first; choosing one brings it into the Home hero.
 * Rules are in couch/DESIGN.md → Search.
 */
final class SearchPage extends FrameLayout {
    /** What the page needs from the rest of Home; HomeScreen supplies it. */
    interface Owner {
        Set<String> installedApps();

        /** This week's picks on our apps, shown before anything is typed. */
        List<Discovery.Pick> thisWeek();

        /** Brings a chosen title into the Home hero. */
        void openFromSearch(Discovery.Pick pick);

        /** Starts voice typing; the words come back through {@link #voiceResult}. */
        void listen();

        void flash(String message);
    }

    private static final String TAG = "CouchSearch";
    private static final String[] LETTERS = {"abcdef", "ghijkl", "mnopqr", "stuvwx", "yz"};
    private static final String[] DIGITS = {"123456", "7890&'", "-:.,!?"};
    private static final String PLACEHOLDER = "Movies, Shows and People";
    /** Top of the keyboard and the results; the divider sits just above. */
    private static final int BODY_TOP = 92;
    private static final int KEYBOARD = 6 * Tv.KEY + 5 * Tv.KEY_GAP;
    private static final int RESULTS_X = Tv.INSET + KEYBOARD + 36;
    /** Room a lifted card needs around its face: the ring plus the lift. */
    private static final int ROOM = Tv.RING + Tv.LIFT;

    private final Owner owner;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private final TextView prompt;
    private final LinearLayout letters;
    private final LinearLayout results;
    private final ScrollView scroll;
    private TextView abc, digitsKey;
    private View firstKey;

    private final StringBuilder query = new StringBuilder();
    private boolean digits;
    /** Set while showing one person's titles. */
    private Search.Result person;
    private Search.Found found;
    private String foundFor = "";
    private int generation;
    private Future<?> running;
    private boolean opening, focusResults;
    /** The result chosen last, so Back from the hero returns to it. */
    private String chosenKey;

    private final Runnable search = this::runSearch;

    SearchPage(Context ctx, Owner owner) {
        super(ctx);
        this.owner = owner;
        setBackground(Tv.pageBackground());

        // The prompt is the page's title: what you're typing, or what you can search for.
        LinearLayout promptRow = new LinearLayout(ctx);
        promptRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView glass = new ImageView(ctx);
        glass.setImageResource(R.drawable.ic_search);
        glass.setImageTintList(android.content.res.ColorStateList.valueOf(0x99FFFFFF));
        promptRow.addView(glass, new LinearLayout.LayoutParams(dp(26), dp(26)));
        prompt = Tv.text(ctx, Tv.Type.PAGE);
        prompt.setSingleLine(true);
        prompt.setEllipsize(TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams promptParams = new LinearLayout.LayoutParams(0, -2, 1f);
        promptParams.leftMargin = dp(10);
        promptRow.addView(prompt, promptParams);
        LayoutParams rowParams = new LayoutParams(-1, -2, Gravity.TOP);
        rowParams.setMargins(dp(Tv.INSET), dp(Tv.PAGE_TOP), dp(Tv.INSET), 0);
        addView(promptRow, rowParams);

        // The keyboard.
        LinearLayout keyboard = new LinearLayout(ctx);
        keyboard.setOrientation(LinearLayout.VERTICAL);
        keyboard.addView(modeRow(), new LinearLayout.LayoutParams(dp(KEYBOARD), dp(Tv.KEY)));
        letters = new LinearLayout(ctx);
        letters.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lettersParams =
                new LinearLayout.LayoutParams(dp(KEYBOARD), dp(LETTERS.length * (Tv.KEY + Tv.KEY_GAP)));
        lettersParams.topMargin = dp(12);
        keyboard.addView(letters, lettersParams);
        LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(dp(KEYBOARD), dp(Tv.KEY));
        editParams.topMargin = dp(6);
        keyboard.addView(editRow(), editParams);
        LayoutParams keyboardParams = new LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        keyboardParams.setMargins(dp(Tv.INSET), dp(BODY_TOP), 0, 0);
        addView(keyboard, keyboardParams);
        fillLetters();

        // A hairline over the results, as on Apple TV.
        View rule = new View(ctx);
        rule.setBackgroundColor(0x1FFFFFFF);
        LayoutParams ruleParams = new LayoutParams(-1, Math.max(1, dp(.75f)), Gravity.TOP);
        ruleParams.setMargins(dp(RESULTS_X), dp(BODY_TOP - 14), dp(Tv.INSET), 0);
        addView(rule, ruleParams);

        // Results.
        // Rows snap into place as focus moves between them (see snapTo), so the list never rests mid-row.
        scroll = new ScrollView(ctx) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                return 0;
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        results = new LinearLayout(ctx);
        results.setOrientation(LinearLayout.VERTICAL);
        results.setPadding(0, 0, 0, dp(Tv.SAFE_BOTTOM));
        results.setClipChildren(false);
        scroll.addView(results, new ViewGroup.LayoutParams(-1, -2));
        LayoutParams scrollParams = new LayoutParams(-1, -1);
        scrollParams.leftMargin = dp(RESULTS_X - ROOM);
        scrollParams.topMargin = dp(BODY_TOP - 4);
        addView(scroll, scrollParams);

        renderPrompt();
    }

    // ---------------------------------------------------------------- opening and leaving

    /** Opens the page. Fresh starts empty on the keyboard; otherwise returns to the result chosen last. */
    void open(boolean fresh) {
        if (fresh) {
            query.setLength(0);
            person = null;
            found = null;
            foundFor = "";
            chosenKey = null;
            generation++;
            renderPrompt();
            showStart();
            if (digits) toggleDigits(false);
            firstKey.requestFocus();
            return;
        }
        View back = chosenKey == null ? null : results.findViewWithTag(chosenKey);
        if (back != null) back.requestFocus();
        else firstKey.requestFocus();
    }

    /** True while one person's titles show; Back then returns to the search. */
    boolean inPerson() {
        return person != null;
    }

    void leavePerson() {
        String key = person == null ? null : person.key;
        person = null;
        renderPrompt();
        if (found != null) render(found, foundFor);
        View card = key == null ? null : results.findViewWithTag(key);
        if (card != null) card.requestFocus();
        else firstKey.requestFocus();
    }

    void focusDefault() {
        if (!hasFocus()) firstKey.requestFocus();
    }

    /** Set while showing a person opened from elsewhere: not one of our searches, so not kept as a recent one. */
    private boolean fromElsewhere;

    /** Opened on one person (a face in Watch History): their name as the query, and their titles. */
    void showPerson(int id, String name, String photo) {
        query.setLength(0);
        query.append(name.toLowerCase(java.util.Locale.US));
        renderPrompt();
        fromElsewhere = true;
        whenAppsKnown(() -> openPerson(new Search.Result("person/" + id, name, photo, null, null, id)), 20);
    }

    /**
     * Runs once Telly knows which apps are installed (right after a start it may not yet), so titles are sorted into
     * On Your Apps correctly. Gives up waiting after a few seconds and runs anyway.
     */
    private void whenAppsKnown(Runnable then, int triesLeft) {
        if (!owner.installedApps().isEmpty() || triesLeft <= 0) then.run();
        else main.postDelayed(() -> whenAppsKnown(then, triesLeft - 1), 200);
    }

    /** Words from voice typing replace the query, and focus moves to what they found. */
    void voiceResult(String words) {
        if (words == null || words.trim().isEmpty()) return;
        person = null;
        query.setLength(0);
        query.append(words.trim().toLowerCase(java.util.Locale.US));
        focusResults = true;
        changed(true);
    }

    /** Typing from a hardware or phone keyboard. Returns true when the key was used. */
    boolean type(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) return isTyping(e);
        if (e.getKeyCode() == KeyEvent.KEYCODE_DEL) {
            backspace();
            return true;
        }
        if (!isTyping(e)) return false;
        append(String.valueOf((char) e.getUnicodeChar()).toLowerCase(java.util.Locale.US));
        return true;
    }

    private static boolean isTyping(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_DEL) return true;
        int c = e.getUnicodeChar();
        return c > 0 && (Character.isLetterOrDigit(c) || c == ' ' || "&'-:.,!?".indexOf(c) >= 0);
    }

    // ---------------------------------------------------------------- the keyboard

    /** The mic, then abc and 123. */
    private View modeRow() {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout mic = new FrameLayout(ctx);
        mic.setFocusable(true);
        mic.setContentDescription("Voice search");
        ImageView glyph = new ImageView(ctx);
        glyph.setImageResource(R.drawable.ic_mic);
        mic.addView(glyph, new LayoutParams(dp(16), dp(16), Gravity.CENTER));
        Tv.FocusPaint micPaint = Tv.buttonPaint(mic, glyph, null);
        micPaint.apply(0f);
        mic.setOnFocusChangeListener((v, has) -> Tv.focus(mic, has, micPaint));
        mic.setOnClickListener(v -> owner.listen());
        row.addView(mic, new LinearLayout.LayoutParams(dp(Tv.KEY), dp(Tv.KEY)));

        LinearLayout track = new LinearLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(Tv.KEY / 2f));
        trackBg.setColor(0x14FFFFFF);
        track.setBackground(trackBg);
        track.setPadding(dp(2), dp(2), dp(2), dp(2));
        abc = segment("abc", false);
        digitsKey = segment("123", true);
        track.addView(abc, new LinearLayout.LayoutParams(0, -1, 1f));
        track.addView(digitsKey, new LinearLayout.LayoutParams(0, -1, 1f));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(0, -1, 1f);
        trackParams.leftMargin = dp(10);
        row.addView(track, trackParams);
        return row;
    }

    private TextView segment(String label, boolean forDigits) {
        TextView t = Tv.text(getContext(), Tv.Type.BUTTON);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(Tv.KEY / 2f));
        t.setBackground(bg);
        Tv.FocusPaint paint = f -> {
            int rest = digits == forDigits ? 0x38FFFFFF : 0x00FFFFFF;
            bg.setColor(Tv.blend(rest, Tv.FOCUS_FILL, f));
            t.setTextColor(Tv.blend(digits == forDigits ? 0xFFFFFFFF : 0x99FFFFFF, Tv.FOCUS_INK, f));
        };
        t.setTag(R.id.tv_paint, paint);
        paint.apply(0f);
        t.setOnFocusChangeListener((v, has) -> Tv.focus(t, has, paint));
        t.setOnClickListener(v -> toggleDigits(forDigits));
        t.setOnKeyListener((v, k, e) -> k == KeyEvent.KEYCODE_DPAD_UP);
        return t;
    }

    private void toggleDigits(boolean on) {
        if (digits == on) return;
        digits = on;
        fillLetters();
        for (TextView seg : new TextView[] {abc, digitsKey}) {
            Object f = seg.getTag(R.id.tv_focus);
            ((Tv.FocusPaint) seg.getTag(R.id.tv_paint)).apply(f instanceof Float ? (Float) f : 0f);
        }
    }

    private void fillLetters() {
        letters.removeAllViews();
        String[] rows = digits ? DIGITS : LETTERS;
        for (String chars : rows) {
            LinearLayout row = new LinearLayout(getContext());
            for (int i = 0; i < chars.length(); i++) {
                String c = String.valueOf(chars.charAt(i));
                View key = key(c, null, () -> append(c));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(Tv.KEY), dp(Tv.KEY));
                if (i > 0) lp.leftMargin = dp(Tv.KEY_GAP);
                row.addView(key, lp);
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-2, -2);
            rowParams.bottomMargin = dp(Tv.KEY_GAP);
            letters.addView(row, rowParams);
        }
        firstKey = ((ViewGroup) letters.getChildAt(0)).getChildAt(0);
    }

    /** SPACE, delete and CLEAR, two keys wide each. */
    private View editRow() {
        LinearLayout row = new LinearLayout(getContext());
        int wide = 2 * Tv.KEY + Tv.KEY_GAP;
        View space = key("SPACE", null, () -> append(" "));
        View delete = key(null, R.drawable.ic_backspace, this::backspace);
        delete.setContentDescription("Delete");
        View clear = key("CLEAR", null, this::clear);
        View[] keys = {space, delete, clear};
        for (int i = 0; i < keys.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wide), dp(Tv.KEY));
            if (i > 0) lp.leftMargin = dp(Tv.KEY_GAP);
            row.addView(keys[i], lp);
        }
        return row;
    }

    /** A key: a letter, a word or an icon. Focus fills it white with dark ink; its size never changes. */
    private View key(String label, Integer icon, Runnable press) {
        Context ctx = getContext();
        FrameLayout key = new FrameLayout(ctx);
        key.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        key.setBackground(bg);
        TextView text = null;
        ImageView glyph = null;
        if (label != null) {
            boolean word = label.length() > 1;
            text = Tv.text(ctx, word ? Tv.Type.BUTTON : Tv.Type.KEY);
            text.setText(label);
            text.setGravity(Gravity.CENTER);
            if (word) text.setLetterSpacing(.04f);
            key.addView(text, new LayoutParams(-1, -1));
            key.setContentDescription(word ? label.toLowerCase(java.util.Locale.US) : label);
        } else {
            glyph = new ImageView(ctx);
            glyph.setImageResource(icon);
            key.addView(glyph, new LayoutParams(dp(18), dp(18), Gravity.CENTER));
        }
        final TextView t = text;
        final ImageView g = glyph;
        int rest = t != null ? t.getCurrentTextColor() : 0xEBFFFFFF;
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(0x00FFFFFF, Tv.FOCUS_FILL, f));
            int ink = Tv.blend(rest, Tv.FOCUS_INK, f);
            if (t != null) t.setTextColor(ink);
            if (g != null) g.setImageTintList(android.content.res.ColorStateList.valueOf(ink));
        };
        paint.apply(0f);
        key.setOnFocusChangeListener((v, has) -> Tv.focus(key, has, paint));
        key.setOnClickListener(v -> press.run());
        return key;
    }

    // ---------------------------------------------------------------- editing

    private void append(String c) {
        if (person != null) person = null;
        if (query.length() >= 60) return;
        if (c.equals(" ") && (query.length() == 0 || query.charAt(query.length() - 1) == ' ')) return;
        query.append(c);
        changed(false);
    }

    private void backspace() {
        if (person != null) person = null;
        if (query.length() > 0) query.setLength(query.length() - 1);
        changed(false);
    }

    private void clear() {
        person = null;
        query.setLength(0);
        changed(true);
    }

    /** Re-renders the prompt and searches once typing pauses. */
    private void changed(boolean now) {
        renderPrompt();
        main.removeCallbacks(search);
        main.postDelayed(search, now ? 0 : 320);
    }

    private void renderPrompt() {
        String text = person != null ? person.title : query.toString();
        boolean empty = text.isEmpty();
        prompt.setText(empty ? PLACEHOLDER : text);
        prompt.setTextColor(empty ? 0x66FFFFFF : 0xFFFFFFFF);
    }

    // ---------------------------------------------------------------- searching

    private void runSearch() {
        String q = query.toString().trim();
        int gen = ++generation;
        if (running != null) running.cancel(true);
        if (q.length() < 2) {
            found = null;
            foundFor = "";
            showStart();
            return;
        }
        if (q.equalsIgnoreCase(foundFor) && found != null) {
            render(found, foundFor);
            return;
        }
        if (found == null) message("Searching…", Tv.Type.LABEL);
        Set<String> installed = owner.installedApps();
        running = io.submit(() -> {
            try {
                Search.Found f = Search.query(q, installed, pool);
                main.post(() -> {
                    if (gen != generation) return;
                    found = f;
                    foundFor = q;
                    render(f, q);
                });
            } catch (InterruptedException e) {
                // A newer search replaced this one.
            } catch (Exception e) {
                Log.w(TAG, "search failed: " + e.getClass().getSimpleName());
                main.post(() -> {
                    if (gen == generation) message("Search isn't available right now.", Tv.Type.BODY);
                });
            }
        });
    }

    /** One person's titles, after their photo is chosen. The search stays underneath for Back. */
    private void openPerson(Search.Result who) {
        if (opening) return;
        opening = true;
        int gen = ++generation;
        Set<String> installed = owner.installedApps();
        running = io.submit(() -> {
            try {
                Search.Found f = Search.credits(who.person, installed, pool);
                main.post(() -> {
                    opening = false;
                    if (gen != generation || !isShown()) return;
                    if (!fromElsewhere) Search.remember(getContext(), query.toString());
                    fromElsewhere = false;
                    person = who;
                    renderPrompt();
                    render(f, who.title);
                    focusFirstResult();
                });
            } catch (Exception e) {
                main.post(() -> {
                    opening = false;
                    if (!(e instanceof InterruptedException)) owner.flash("Couldn't load " + who.title);
                });
            }
        });
    }

    /** Fetches the title's details, then hands it to the hero. */
    private void openTitle(Search.Result r) {
        if (opening) return;
        opening = true;
        chosenKey = r.key;
        Set<String> installed = owner.installedApps();
        String remembered = person != null ? person.title : query.toString();
        io.execute(() -> {
            try {
                Discovery.Pick p = Discovery.details(r.key, installed);
                main.post(() -> {
                    opening = false;
                    if (!isShown()) return;
                    Search.remember(getContext(), remembered);
                    owner.openFromSearch(p);
                });
            } catch (Exception e) {
                Log.w(TAG, "details failed: " + e.getClass().getSimpleName());
                main.post(() -> {
                    opening = false;
                    owner.flash("Couldn't load " + r.title);
                });
            }
        });
    }

    // ---------------------------------------------------------------- results

    /** Before typing: recent searches, then this week's picks. */
    private void showStart() {
        results.removeAllViews();
        List<String> recent = Search.recent(getContext());
        if (!recent.isEmpty()) {
            header("Recent Searches");
            LinearLayout pills = new LinearLayout(getContext());
            pills.setPadding(dp(ROOM), dp(Tv.LIFT), dp(Tv.INSET), dp(Tv.LIFT));
            for (String q : recent) {
                View pill = pill(q, () -> {
                    query.setLength(0);
                    query.append(q);
                    focusResults = true;
                    changed(true);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(Tv.BUTTON));
                lp.rightMargin = dp(10);
                pills.addView(pill, lp);
            }
            View clear = pill("Clear", () -> {
                Search.forget(getContext());
                showStart();
                firstKey.requestFocus();
            });
            clear.setContentDescription("Clear recent searches");
            pills.addView(clear, new LinearLayout.LayoutParams(-2, dp(Tv.BUTTON)));
            results.addView(row(pills, 0), new LinearLayout.LayoutParams(-1, -2));
        }
        List<Discovery.Pick> week = owner.thisWeek();
        if (!week.isEmpty()) {
            header("This Week");
            LinearLayout cards = cardsRow();
            int section = results.getChildCount();
            for (Discovery.Pick p : week)
                cards.addView(poster(p.key, p.title, p.poster, p.service, "", section, () -> {
                    chosenKey = p.key;
                    owner.openFromSearch(p);
                }));
            results.addView(row(cards, section), new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.scrollTo(0, 0);
    }

    private void render(Search.Found f, String q) {
        boolean hadFocus = results.hasFocus();
        results.removeAllViews();
        scroll.scrollTo(0, 0);
        if (f.isEmpty() || (person != null && f.ours.isEmpty() && f.elsewhere.isEmpty())) {
            message("Nothing to watch matches “" + q + "”.", Tv.Type.BODY);
            if (hadFocus) firstKey.requestFocus();
            return;
        }
        titles("On Your Apps", f.ours);
        titles("Not on Your Apps", f.elsewhere);
        if (person == null && !f.people.isEmpty()) {
            header("People");
            LinearLayout cards = cardsRow();
            int section = results.getChildCount();
            for (Search.Result r : f.people) cards.addView(face(r, section));
            results.addView(row(cards, section), new LinearLayout.LayoutParams(-1, -2));
        }
        if (focusResults || hadFocus) focusFirstResult();
    }

    private void titles(String label, List<Search.Result> list) {
        if (list.isEmpty()) return;
        header(label);
        LinearLayout cards = cardsRow();
        int section = results.getChildCount();
        for (Search.Result r : list)
            cards.addView(poster(r.key, r.title, r.image, r.service, r.note, section, () -> openTitle(r)));
        results.addView(row(cards, section), new LinearLayout.LayoutParams(-1, -2));
    }

    private void focusFirstResult() {
        focusResults = false;
        View first = firstFocusable(results);
        if (first != null) first.requestFocus();
        else firstKey.requestFocus();
    }

    private static View firstFocusable(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.isFocusable() && c.getVisibility() == VISIBLE) return c;
            if (c instanceof ViewGroup) {
                View inner = firstFocusable((ViewGroup) c);
                if (inner != null) return inner;
            }
        }
        return null;
    }

    private void message(String text, Tv.Type type) {
        results.removeAllViews();
        TextView t = Tv.text(getContext(), type);
        t.setText(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(ROOM);
        lp.topMargin = dp(4);
        results.addView(t, lp);
    }

    /** A section header. Headers sit closer to their row than to the row above. */
    private void header(String label) {
        TextView t = Tv.text(getContext(), Tv.Type.HEADER);
        t.setText(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(ROOM);
        lp.topMargin = results.getChildCount() == 0 ? 0 : dp(Tv.SECTION);
        // 12 dp to the faces: the row's own padding and the ring make up the rest.
        lp.bottomMargin = dp(12 - ROOM);
        results.addView(t, lp);
    }

    private LinearLayout cardsRow() {
        LinearLayout cards = new LinearLayout(getContext());
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        cards.setPadding(dp(Tv.LIFT), dp(Tv.LIFT), dp(Tv.INSET), dp(Tv.LIFT));
        return cards;
    }

    /** A sideways-scrolling row that keeps the focused card inside the side margins. */
    private View row(LinearLayout content, int section) {
        HorizontalScrollView h = new HorizontalScrollView(getContext()) {
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                Rect padded = new Rect(rect);
                int room = dp(Tv.INSET);
                padded.left -= room;
                padded.right += room;
                return super.computeScrollDeltaToGetChildRectOnScreen(padded);
            }
        };
        h.setHorizontalScrollBarEnabled(false);
        // Posters scrolled past the left edge fade out before the keyboard rather than being cut.
        h.setHorizontalFadingEdgeEnabled(true);
        h.setFadingEdgeLength(dp(ROOM + 16));
        h.setFocusable(false);
        h.setClipToPadding(false);
        h.setClipChildren(false);
        h.setTag(R.id.search_section, section);
        h.addView(content);
        return h;
    }

    /**
     * Up and Down move between result rows to the nearest card, never out to the keyboard. Up from the first row
     * and Down from the last stay put.
     */
    private boolean edgeKey(View v, int k, KeyEvent e) {
        View row = v;
        while (row != null && !(row instanceof HorizontalScrollView))
            row = row.getParent() instanceof View ? (View) row.getParent() : null;
        if (row == null) return false;
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            // The end of a row is the end: Right never drops into the row below.
            ViewGroup cards = (ViewGroup) ((ViewGroup) row).getChildAt(0);
            View last = cards.getChildAt(cards.getChildCount() - 1);
            return last == v || (last instanceof ViewGroup && firstFocusable((ViewGroup) last) == v);
        }
        if (k != KeyEvent.KEYCODE_DPAD_UP && k != KeyEvent.KEYCODE_DPAD_DOWN) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int at = results.indexOfChild(row);
        int step = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;
        for (int i = at + step; i >= 0 && i < results.getChildCount(); i += step) {
            View next = results.getChildAt(i);
            if (!(next instanceof HorizontalScrollView)) continue;
            View target = nearest((ViewGroup) ((ViewGroup) next).getChildAt(0), centerX(v));
            if (target != null) target.requestFocus();
            break;
        }
        return true;
    }

    /** The focusable card in {@code cards} whose centre is closest to {@code x} on screen. */
    private static View nearest(ViewGroup cards, int x) {
        View best = null;
        int bestGap = Integer.MAX_VALUE;
        for (int i = 0; i < cards.getChildCount(); i++) {
            View c = cards.getChildAt(i);
            View f = c.isFocusable() ? c : firstFocusable((ViewGroup) c);
            if (f == null) continue;
            int gap = Math.abs(centerX(f) - x);
            if (gap < bestGap) {
                best = f;
                bestGap = gap;
            }
        }
        return best;
    }

    private static int centerX(View v) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return at[0] + v.getWidth() / 2;
    }

    /**
     * A poster, artwork only. Its title and where it streams appear beneath it while focused, in space the row
     * reserves, so nothing shifts. The caption may run wider than the poster: only one shows at a time.
     */
    private View poster(String key, String title, String image, Service service, String note,
                        int section, Runnable press) {
        Context ctx = getContext();
        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        Tiles.Ring ring = Tiles.ring(ctx);
        ring.lift = 1.08f;
        ring.setTag(key);
        RoundFrame face = new RoundFrame(ctx, dp(Tv.CORNER), 0xFF273443, 0, 0);
        ring.addView(face, new LayoutParams(dp(Tv.POSTER), dp(Tv.POSTER * 3 / 2)));
        if (image != null && !image.isEmpty()) {
            ImageView cover = new ImageView(ctx);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            face.addView(cover, new LayoutParams(-1, -1));
            ImageLoader.shared(ctx).into(cover, image, dp(Tv.POSTER), null);
        } else {
            TextView fallback = Tv.text(ctx, Tv.Type.CARD_TITLE);
            fallback.setText(title);
            fallback.setGravity(Gravity.CENTER);
            fallback.setPadding(dp(10), 0, dp(10), 0);
            fallback.setMaxLines(3);
            face.addView(fallback, new LayoutParams(-1, -1));
        }
        column.addView(ring, new LinearLayout.LayoutParams(-2, -2));

        LinearLayout caption = new LinearLayout(ctx);
        caption.setOrientation(LinearLayout.VERTICAL);
        caption.setPadding(dp(Tv.RING), dp(Tv.CAPTION_GAP), 0, 0);
        TextView name = Tv.text(ctx, Tv.Type.CARD_TITLE);
        name.setText(title);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(name, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout line = new LinearLayout(ctx);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(5), 0, 0);
        if (service != null) {
            ImageView mark = new ImageView(ctx);
            mark.setImageResource(service.icon);
            mark.setScaleType(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable round = new GradientDrawable();
            round.setCornerRadius(dp(7));
            round.setColor(0xE515171D);
            mark.setBackground(round);
            mark.setClipToOutline(true);
            LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(14), dp(14));
            markParams.rightMargin = dp(6);
            line.addView(mark, markParams);
        }
        TextView detail = Tv.text(ctx, Tv.Type.DETAIL);
        String where = service != null ? service.label : note;
        detail.setText(where);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        line.addView(detail);
        caption.addView(line);
        caption.setAlpha(0f);
        // Twice the poster's width, but measured as the poster's, so the next card keeps its place.
        int wide = 2 * Tv.POSTER;
        LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(dp(wide), -2);
        captionParams.rightMargin = -dp(wide - Tv.POSTER - 2 * Tv.RING);
        column.addView(caption, captionParams);

        ring.setContentDescription(where.isEmpty() ? title : title + ", " + where);
        ring.setOnFocusChangeListener((v, has) -> {
            Tiles.lift(ring, has);
            if (has) {
                snapTo(ring);
                // The row has already scrolled the card into place; stop the caption at the right margin.
                int[] at = new int[2];
                ring.getLocationOnScreen(at);
                int room = getResources().getDisplayMetrics().widthPixels - dp(Tv.INSET) - at[0] - dp(Tv.RING);
                int max = Math.max(dp(Tv.POSTER), Math.min(dp(wide), room));
                name.setMaxWidth(max);
                detail.setMaxWidth(max - (service != null ? dp(20) : 0));
            }
            if (caption.isAttachedToWindow()) caption.animate().alpha(has ? 1f : 0f).setDuration(160).start();
            else caption.setAlpha(has ? 1f : 0f);
        });
        ring.setOnClickListener(v -> press.run());
        ring.setOnKeyListener(this::edgeKey);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(Tv.GAP - 2 * Tv.RING);
        column.setLayoutParams(lp);
        return column;
    }

    /** A person: a round photo with their name beneath, always shown since photos carry no name. */
    private View face(Search.Result r, int section) {
        Context ctx = getContext();
        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setClipChildren(false);
        Tiles.Ring ring = Tiles.ring(ctx);
        ring.lift = 1.1f;
        ring.setTag(r.key);
        RoundFrame photo = new RoundFrame(ctx, dp(Tv.AVATAR / 2f), 0xFF273443, 0, 0);
        ring.addView(photo, new LayoutParams(dp(Tv.AVATAR), dp(Tv.AVATAR)));
        ImageView image = new ImageView(ctx);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.addView(image, new LayoutParams(-1, -1));
        ImageLoader.shared(ctx).into(image, r.image, dp(Tv.AVATAR), null);
        column.addView(ring, new LinearLayout.LayoutParams(-2, -2));
        TextView name = Tv.text(ctx, Tv.Type.DETAIL);
        name.setText(r.title);
        name.setGravity(Gravity.CENTER_HORIZONTAL);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(dp(Tv.AVATAR + 12), -2);
        nameParams.topMargin = dp(Tv.CAPTION_GAP - Tv.RING);
        column.addView(name, nameParams);
        ring.setContentDescription(r.title);
        ring.setOnFocusChangeListener((v, has) -> {
            Tiles.lift(ring, has);
            if (has) snapTo(ring);
            name.setTextColor(has ? 0xFFFFFFFF : Tv.Type.DETAIL.color);
        });
        ring.setOnClickListener(v -> openPerson(r));
        ring.setOnKeyListener(this::edgeKey);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(Tv.GAP - 2 * Tv.RING);
        column.setLayoutParams(lp);
        return column;
    }

    /** Scrolls so the focused row's header sits at the top of the results, as tvOS rows do. */
    private void snapTo(View v) {
        View row = v;
        while (row != null && row.getParent() != results)
            row = row.getParent() instanceof View ? (View) row.getParent() : null;
        if (row == null) return;
        int at = results.indexOfChild(row);
        View header = at > 0 ? results.getChildAt(at - 1) : row;
        int y = at <= 1 ? 0 : header.getTop() - ((LinearLayout.LayoutParams) header.getLayoutParams()).topMargin;
        if (Tv.motion() && scroll.isAttachedToWindow()) scroll.smoothScrollTo(0, y);
        else scroll.scrollTo(0, y);
    }

    /** A recent search: a pill like the hero's buttons. */
    private View pill(String label, Runnable press) {
        FrameLayout pill = new FrameLayout(getContext());
        pill.setFocusable(true);
        TextView t = Tv.text(getContext(), Tv.Type.BUTTON);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(16), 0, dp(16), 0);
        pill.addView(t, new LayoutParams(-2, -1, Gravity.CENTER));
        Tv.FocusPaint paint = Tv.buttonPaint(pill, null, t);
        paint.apply(0f);
        pill.setOnFocusChangeListener((v, has) -> {
            Tv.focus(pill, has, paint);
            if (has) snapTo(pill);
        });
        pill.setOnClickListener(v -> press.run());
        pill.setOnKeyListener(this::edgeKey);
        pill.setContentDescription("Search for " + label);
        return pill;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        main.removeCallbacks(search);
    }

    private int dp(float v) {
        return Tv.dp(getContext(), v);
    }
}
