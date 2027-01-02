package dev.couch.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

/** Plays Instagram's public embed on TV, with a phone handoff when the embed is unavailable. */
public final class ReelActivity extends Activity {
    private static final String EXTRA_REEL = "reel";
    private static final long PLAYER_TIMEOUT_MS = 20_000, CHECK_INTERVAL_MS = 500;
    private static final String INSTAGRAM = "https://www.instagram.com";

    private FrameLayout root;
    private TextView loading;
    /** Telly thinking above the words while the Reel really is loading. */
    private FaceView loadingFace;
    private WebView player;
    private String permalink, embedPath;
    private long deadline;
    private boolean resumed, ready;

    private final Runnable checkPlayer = this::checkPlayer;

    static Intent intent(Context context, String reel) {
        return new Intent(context, ReelActivity.class).putExtra(EXTRA_REEL, reel);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String reel = getIntent().getStringExtra(EXTRA_REEL);
        if (reel == null || !reel.matches("[A-Za-z0-9_-]{1,64}")) {
            finish();
            return;
        }
        String reelPath = "/reel/" + reel + "/";
        permalink = INSTAGRAM + reelPath;
        embedPath = reelPath + "embed/";

        root = new FrameLayout(this);
        root.setBackgroundColor(Tv.PLAYER_BACKGROUND);
        player = new WebView(this);
        player.setBackgroundColor(Tv.PLAYER_BACKGROUND);
        player.setFocusable(false);
        player.setVerticalScrollBarEnabled(false);
        player.getSettings().setJavaScriptEnabled(true);
        player.getSettings().setDomStorageEnabled(true);
        player.getSettings().setAllowFileAccess(false);
        player.getSettings().setAllowContentAccess(false);
        player.getSettings().setMediaPlaybackRequiresUserGesture(false);
        player.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri address = request.getUrl();
                if ("https".equals(address.getScheme()) && "www.instagram.com".equals(address.getHost())
                        && embedPath.equals(address.getPath())) return false;
                root.post(ReelActivity.this::showPhoneHandoff);
                return true;
            }

            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) root.post(ReelActivity.this::showPhoneHandoff);
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request,
                    WebResourceResponse error) {
                if (request.isForMainFrame()) root.post(ReelActivity.this::showPhoneHandoff);
            }
        });
        root.addView(player, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));

        loading = Tv.text(this, Tv.Type.HEADER);
        loading.setText("Loading Reel…");
        loading.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(loading, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        loadingFace = new FaceView(this);
        loadingFace.think();
        int faceW = Tv.dp(this, loadingFace.frameWidth() / 2), faceH = Tv.dp(this, loadingFace.frameHeight() / 2);
        FrameLayout.LayoutParams faceAt = new FrameLayout.LayoutParams(faceW, faceH, Gravity.CENTER);
        root.addView(loadingFace, faceAt);
        loadingFace.setTranslationY(-faceH / 2f - Tv.dp(this, Tv.GAP));
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (player == null) return;
            int height = Math.max(1, root.getHeight() - 2 * Tv.dp(this, Tv.GAP));
            int availableWidth = Math.max(1, root.getWidth() - 2 * Tv.dp(this, Tv.INSET));
            int width = Math.min(availableWidth, Math.max(1, (height - Tv.dp(this, Tv.REEL_CHROME)) * 9 / 16));
            if (player.getLayoutParams().width != width || player.getLayoutParams().height != height)
                player.setLayoutParams(new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        });
        setContentView(root);
        player.setAlpha(0f);
        player.loadUrl(INSTAGRAM + embedPath);
        deadline = SystemClock.uptimeMillis() + PLAYER_TIMEOUT_MS;
    }

    private void checkPlayer() {
        if (!resumed || player == null || isFinishing()) return;
        player.evaluateJavascript("(() => { const v = document.querySelector('video');"
                + "if (!v) return false; if (v.paused && !v.error) v.play().catch(() => {});"
                + "return v.readyState >= 2 && v.videoWidth > 0; })()", result -> {
            if (!resumed || player == null || isFinishing()) return;
            if ("true".equals(result)) {
                ready = true;
                Tv.leave(loading, Tv.QUICK);
                Tv.leave(loadingFace, Tv.QUICK);
                if (Tv.motion()) player.animate().alpha(1f).setDuration(Tv.STANDARD).start();
                else player.setAlpha(1f);
            } else if (SystemClock.uptimeMillis() < deadline) {
                root.postDelayed(checkPlayer, CHECK_INTERVAL_MS);
            } else showPhoneHandoff();
        });
    }

    private void showPhoneHandoff() {
        if (player == null || isFinishing()) return;
        disposePlayer();
        loading.setVisibility(View.GONE);
        loadingFace.setVisibility(View.GONE);
        LinearLayout handoff = new LinearLayout(this);
        handoff.setGravity(Gravity.CENTER);
        handoff.setOrientation(LinearLayout.VERTICAL);
        TextView title = Tv.text(this, Tv.Type.PAGE);
        title.setText("Open Reel on your phone");
        title.setGravity(Gravity.CENTER);
        handoff.addView(title, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        int size = Tv.dp(this, Tv.REEL_QR);
        ImageView code = new ImageView(this);
        code.setContentDescription("QR code for the original Instagram Reel");
        code.setImageBitmap(qrCode(size));
        LinearLayout.LayoutParams codeSize = new LinearLayout.LayoutParams(size, size);
        codeSize.topMargin = Tv.dp(this, Tv.GAP);
        handoff.addView(code, codeSize);
        TextView help = Tv.text(this, Tv.Type.BODY);
        help.setText("Scan with your phone’s camera.");
        LinearLayout.LayoutParams helpSize = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT);
        helpSize.topMargin = Tv.dp(this, Tv.GAP);
        handoff.addView(help, helpSize);
        root.addView(handoff, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
    }

    private Bitmap qrCode(int size) {
        try {
            BitMatrix code = new QRCodeWriter().encode(permalink, BarcodeFormat.QR_CODE, size, size);
            Bitmap bitmap = Bitmap.createBitmap(code.getWidth(), code.getHeight(), Bitmap.Config.ARGB_8888);
            int[] pixels = new int[code.getWidth() * code.getHeight()];
            for (int y = 0; y < code.getHeight(); y++) {
                for (int x = 0; x < code.getWidth(); x++) {
                    pixels[y * code.getWidth() + x] = code.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            bitmap.setPixels(pixels, 0, code.getWidth(), 0, 0, code.getWidth(), code.getHeight());
            return bitmap;
        } catch (WriterException e) {
            throw new IllegalStateException("Could not encode the validated Instagram link", e);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (player != null && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            if (event.getAction() == KeyEvent.ACTION_UP) player.evaluateJavascript(
                    "(() => { const v = document.querySelector('video');"
                    + "if (v) { if (v.paused) v.play().catch(() => {}); else v.pause(); } })()", null);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override protected void onPause() {
        resumed = false;
        if (player != null) {
            root.removeCallbacks(checkPlayer);
            player.evaluateJavascript("document.querySelector('video')?.pause()", null);
            player.onPause();
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (player != null) {
            player.onResume();
            if (!ready) root.postDelayed(checkPlayer, CHECK_INTERVAL_MS);
        }
    }

    private void disposePlayer() {
        if (player == null) return;
        root.removeCallbacks(checkPlayer);
        WebView old = player;
        player = null;
        root.removeView(old);
        old.destroy();
    }

    @Override protected void onDestroy() {
        disposePlayer();
        super.onDestroy();
    }
}
