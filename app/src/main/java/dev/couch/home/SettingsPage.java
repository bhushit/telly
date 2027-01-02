package dev.couch.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

/**
 * Settings in the tvOS layout: the page title, Couch's mark on the left, and grouped rows on the right. Each row
 * shows its current value; focus fills it white.
 */
final class SettingsPage extends FrameLayout {
    /** What the page shows and does; HomeScreen supplies it. */
    interface State {
        boolean listingsAllowed();

        boolean locationAllowed();

        Weather.Now weather();

        boolean homeArranged();

        /** Whether the Home button opens Couch (HomeRedirect is on). */
        boolean couchIsHome();

        /** Whether Telly is set as the TV's default Assistant (remote Mic button). */
        boolean voiceIsAssistant();

        String voiceSummary();

        void chooseVoiceMode(View row);

        boolean pickerFullScreen();

        void togglePickerFullScreen();

        /** How many Continue Watching entries the viewer removed from Home. */
        int hiddenWatchCount();

        void restoreWatch();

        /** How many titles were marked Not Interested or Already Watched in Pick Tonight. */
        int pickerHiddenCount();

        void restorePicker();

        void allowListings();

        void allowLocation();

        void resetHome(View row);

        void open(Intent intent);
    }

    private final State state;
    private final LinearLayout list;
    private final ScrollView scroll;

    SettingsPage(Context ctx, State state) {
        super(ctx);
        this.state = state;
        setBackground(Tv.pageBackground());

        TextView title = Tv.text(ctx, Tv.Type.PAGE);
        title.setText("Settings");
        LayoutParams titleParams = new LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
        titleParams.setMargins(Tv.dp(ctx, Tv.INSET), Tv.dp(ctx, Tv.PAGE_TOP), 0, 0);
        addView(title, titleParams);

        // Left: the mark, as tvOS shows the setting's icon beside its list.
        LinearLayout brand = new LinearLayout(ctx);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER);
        // The app icon: Telly's flat face, black on white.
        ImageView mark = new ImageView(ctx);
        mark.setImageResource(R.drawable.telly_face);
        android.graphics.drawable.GradientDrawable tile = new android.graphics.drawable.GradientDrawable();
        tile.setColor(Tv.TELLY_ICON_FILL);
        tile.setCornerRadius(Tv.dp(ctx, 136) * .225f);
        mark.setBackground(tile);
        int pad = Tv.dp(ctx, 136) * 22 / 100;
        mark.setPadding(pad, pad, pad, pad);
        brand.addView(mark, new LinearLayout.LayoutParams(Tv.dp(ctx, 136), Tv.dp(ctx, 136)));
        TextView name = Tv.text(ctx, Tv.Type.HEADER);
        name.setText("Telly");
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-2, -2);
        nameParams.topMargin = Tv.dp(ctx, 18);
        brand.addView(name, nameParams);
        TextView version = Tv.text(ctx, Tv.Type.LABEL);
        version.setText("Version " + BuildConfig.VERSION_NAME);
        LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(-2, -2);
        versionParams.topMargin = Tv.dp(ctx, 5);
        brand.addView(version, versionParams);
        int screen = ctx.getResources().getConfiguration().screenWidthDp;
        addView(brand, new LayoutParams(Tv.dp(ctx, screen * .42f), -1, Gravity.LEFT));

        // Right: the list.
        scroll =
                new ScrollView(ctx) {
                    @Override
                    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                        Rect padded = new Rect(rect);
                        int room = Tv.dp(getContext(), 40);
                        padded.top -= room;
                        padded.bottom += room;
                        return super.computeScrollDeltaToGetChildRectOnScreen(padded);
                    }
                };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.setClipToPadding(false);
        list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Tv.dp(ctx, 84), 0, Tv.dp(ctx, 40));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        LayoutParams listParams = new LayoutParams(-1, -1);
        listParams.leftMargin = Tv.dp(ctx, screen * .44f);
        listParams.rightMargin = Tv.dp(ctx, Tv.INSET);
        addView(scroll, listParams);
    }

    /** Rebuilds the rows with current values and focuses the first, or the row named {@code focus}. */
    void refresh(String focus) {
        Context ctx = getContext();
        list.removeAllViews();
        group("Home");
        row("Continue Watching", state.listingsAllowed() ? "On" : "Off · Allow", null,
                state.listingsAllowed() ? appDetails() : null, state::allowListings);
        Weather.Now now = state.weather();
        if (!state.locationAllowed()) row("Local Weather", "Off · Allow", null, null, state::allowLocation);
        else row("Local Weather", now != null ? now.tempLabel() + "  |  " + cap(now.word()) : "On", null,
                appDetails(), null);
        int hiddenWatch = state.hiddenWatchCount();
        if (hiddenWatch > 0)
            row("Removed from Continue Watching", hiddenWatch + " · Show again", null, null, state::restoreWatch);
        int hiddenPicks = state.pickerHiddenCount();
        if (hiddenPicks > 0)
            row("Hidden from Pick Tonight", hiddenPicks + " · Show again", null, null, state::restorePicker);
        row("Home Apps", state.homeArranged() ? "Your arrangement" : "Most used", null, null,
                state.homeArranged() ? () -> state.resetHome(list.findViewWithTag("Home Apps")) : null);
        row("Voice", state.voiceSummary(), null, null,
                () -> state.chooseVoiceMode(list.findViewWithTag("Voice")));
        row("Full-Screen Trailers", state.pickerFullScreen() ? "On · After 12s" : "Off", null, null,
                state::togglePickerFullScreen);

        group("TV");
        row("Home Button", state.couchIsHome() ? "Opens Telly" : "Opens Google TV",
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), null, null);
        row("Voice Button", state.voiceIsAssistant() ? "Opens Telly Voice" : "Opens Google Assistant",
                new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), null, null);
        row("Network", network(ctx), new Intent(Settings.ACTION_WIFI_SETTINGS), null, null);
        row("Inputs", null, new Intent("com.android.tv.action.VIEW_INPUTS"), null, null);
        row("Quick Settings", null, new Intent("android.app.action.OPEN_NOTIFICATION_HANDLER_PANEL"), null, null);
        row("Android Settings", null, new Intent(Settings.ACTION_SETTINGS), null, null);

        // Credits, as the TMDB and JustWatch terms ask.
        LinearLayout credits = new LinearLayout(ctx);
        credits.setOrientation(LinearLayout.VERTICAL);
        credits.setPadding(Tv.dp(ctx, 14), Tv.dp(ctx, 28), Tv.dp(ctx, 14), 0);
        ImageView tmdb = new ImageView(ctx);
        tmdb.setImageResource(R.drawable.tmdb_credit);
        tmdb.setScaleType(ImageView.ScaleType.FIT_START);
        credits.addView(tmdb, new LinearLayout.LayoutParams(Tv.dp(ctx, 64), Tv.dp(ctx, 14)));
        TextView text = Tv.text(ctx, Tv.Type.LABEL);
        text.setText("Recommendations use the TMDB API but are not endorsed or certified by TMDB. "
                + "US streaming availability by JustWatch.");
        text.setLineSpacing(Tv.dp(ctx, 3), 1f);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-1, -2);
        textParams.topMargin = Tv.dp(ctx, 8);
        credits.addView(text, textParams);
        list.addView(credits);

        View target = focus == null ? null : list.findViewWithTag(focus);
        if (target == null) target = firstRow();
        scroll.scrollTo(0, 0);
        if (target != null) target.requestFocus();
    }

    private View firstRow() {
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).isFocusable()) return list.getChildAt(i);
        return null;
    }

    private void group(String label) {
        TextView t = Tv.text(getContext(), Tv.Type.LABEL);
        t.setText(label);
        t.setPadding(Tv.dp(getContext(), 14), 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = list.getChildCount() == 0 ? 0 : Tv.dp(getContext(), 24);
        lp.bottomMargin = Tv.dp(getContext(), 8);
        list.addView(t, lp);
    }

    /**
     * A row: name on the left, value and a chevron on the right. A row whose system screen this TV lacks is
     * left out. {@code action} runs instead of opening {@code intent} when given.
     */
    private void row(String name, String value, Intent intent, Intent fallback, Runnable action) {
        Context ctx = getContext();
        if (action == null && intent == null) intent = fallback;
        if (action == null && intent != null && intent.resolveActivity(ctx.getPackageManager()) == null) return;
        LinearLayout row = new LinearLayout(ctx);
        row.setTag(name);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Tv.dp(ctx, 14), 0, Tv.dp(ctx, 14), 0);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        TextView label = Tv.text(ctx, Tv.Type.ROW);
        label.setText(name);
        row.addView(label);
        row.addView(new Space(ctx), new LinearLayout.LayoutParams(0, 0, 1f));
        TextView val = Tv.text(ctx, Tv.Type.BODY);
        if (value != null) val.setText(value);
        row.addView(val);
        boolean goes = action != null || intent != null;
        TextView chevron = Tv.text(ctx, Tv.Type.ROW);
        chevron.setText(goes ? "›" : "");
        chevron.setTextColor(0x80FFFFFF);
        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(Tv.dp(ctx, 16), -2);
        chevronParams.leftMargin = Tv.dp(ctx, 8);
        chevron.setGravity(Gravity.RIGHT);
        row.addView(chevron, chevronParams);
        android.graphics.drawable.GradientDrawable bg = Tv.rowSurface(ctx, false, 0x12FFFFFF);
        row.setBackground(bg);
        Tv.FocusPaint paint = f -> {
            bg.setColor(Tv.blend(0x12FFFFFF, Tv.FOCUS_FILL, f));
            label.setTextColor(Tv.blend(0xFFFFFFFF, Tv.FOCUS_INK, f));
            val.setTextColor(Tv.blend(Tv.Type.BODY.color, 0xFF5B6069, f));
            chevron.setTextColor(Tv.blend(0x80FFFFFF, 0xFF5B6069, f));
        };
        paint.apply(0f);
        row.setOnFocusChangeListener((v, has) -> Tv.focus(row, has, paint));
        final Intent target = intent;
        row.setOnClickListener(
                v -> {
                    if (action != null) action.run();
                    else if (target != null) state.open(target);
                });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Tv.dp(ctx, 44));
        lp.bottomMargin = Tv.dp(ctx, 6);
        list.addView(row, lp);
    }

    private Intent appDetails() {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getContext().getPackageName()));
    }

    private static String network(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        if (caps == null) return "Offline";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
        return "Connected";
    }

    private static String cap(String word) {
        String w = word.toLowerCase(java.util.Locale.US);
        return w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1);
    }
}
