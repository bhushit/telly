package dev.couch.home;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.util.Collections;

/** Full-screen YouTube embed, opened only by an explicit remote press. */
public final class TrailerActivity extends Activity {
    private WebView player;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String id = getIntent().getStringExtra("video");
        if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) {
            finish();
            return;
        }
        player = new WebView(this);
        player.setBackgroundColor(0xff000000);
        WebSettings settings = player.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        player.setWebViewClient(new WebViewClient());
        player.setWebChromeClient(new WebChromeClient());
        setContentView(player);
        player.requestFocus();
        player.loadUrl("https://www.youtube.com/embed/" + id + "?autoplay=1&playsinline=1&fs=0"
                        + (DumpReceiver.quiet(this) ? "&mute=1" : ""),
                Collections.singletonMap("Referer", "https://" + getPackageName() + "/"));
    }

    @Override protected void onPause() {
        if (player != null) player.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (player != null) player.onResume();
    }

    @Override protected void onDestroy() {
        if (player != null) {
            ((FrameLayout) player.getParent()).removeView(player);
            player.destroy();
        }
        super.onDestroy();
    }
}
