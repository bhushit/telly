package dev.couch.home;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Translucent voice overlay opened by the remote's Mic button (or adb for testing).
 * Records from the remote mic, transcribes on-device with Whistle, routes via Needle 3 / Gemini
 * according to Settings → Voice, shows which engine answered + latency, and runs the command.
 */
public final class VoiceActivity extends Activity {
    private static final String TAG = "CouchVoice";
    private static final int SAMPLE_RATE = 16000;
    private static final int MAX_RECORD_MS = 6500;
    private static final int SILENCE_STOP_MS = 1200;
    private static final int REQ_AUDIO = 41;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean stopRecording, cancelled;

    private ImageView micIcon;
    private TextView primary, badge;
    private android.animation.ObjectAnimator pulse;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        buildUi();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x66000000);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(Tv.panel(this, 24));
        int hPad = Tv.dp(this, 22), vPad = Tv.dp(this, 16);
        bar.setPadding(hPad, vPad, hPad, vPad);

        micIcon = new ImageView(this);
        micIcon.setImageResource(R.drawable.ic_mic);
        micIcon.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        LinearLayout.LayoutParams micAt = new LinearLayout.LayoutParams(Tv.dp(this, 20), Tv.dp(this, 20));
        micAt.rightMargin = Tv.dp(this, 14);
        bar.addView(micIcon, micAt);

        primary = Tv.text(this, Tv.Type.ROW);
        primary.setText("Listening…");
        primary.setSingleLine(true);
        primary.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(primary, new LinearLayout.LayoutParams(0, -2, 1f));

        badge = Tv.text(this, Tv.Type.LABEL);
        badge.setText(VoiceEngine.mode(this).label);
        badge.setSingleLine(true);
        LinearLayout.LayoutParams badgeAt = new LinearLayout.LayoutParams(-2, -2);
        badgeAt.leftMargin = Tv.dp(this, 16);
        bar.addView(badge, badgeAt);

        FrameLayout.LayoutParams barAt = new FrameLayout.LayoutParams(Tv.dp(this, 640), -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barAt.bottomMargin = Tv.dp(this, Tv.SAFE_BOTTOM + 12);
        root.addView(bar, barAt);
        setContentView(root);
    }

    private void handleIntent(Intent intent) {
        cancelled = false;
        stopRecording = false;
        String prompt = intent == null ? null : intent.getStringExtra("prompt");
        String wavPath = intent == null ? null : intent.getStringExtra("wav");
        if (prompt != null && !prompt.trim().isEmpty()) {
            runPromptOnly(prompt.trim());
            return;
        }
        if (wavPath != null && !wavPath.trim().isEmpty()) {
            runWavFile(new File(wavPath.trim()));
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        startListening();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        if (req == REQ_AUDIO && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            showError("Microphone permission is needed for Telly Voice");
        }
    }

    private void startPulse() {
        stopPulse();
        if (!Tv.motion()) return;
        pulse = android.animation.ObjectAnimator.ofFloat(micIcon, "alpha", 0.35f, 1f);
        pulse.setDuration(550);
        pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        pulse.start();
    }

    private void stopPulse() {
        if (pulse != null) pulse.cancel();
        pulse = null;
        if (micIcon != null) micIcon.setAlpha(1f);
    }

    private void startListening() {
        VoiceEngine.Mode mode = VoiceEngine.mode(this);
        primary.setText("Listening…");
        badge.setText(mode.label);
        startPulse();
        io.execute(() -> {
            try {
                if (!VoiceEngine.modelsReady(this, mode)) {
                    VoiceEngine.ensureModels(this, mode, msg -> main.post(() -> primary.setText(msg)));
                }
                String toolsJson = VoiceEngine.writeToolsAndKeywords(this);
                // Warm Needle 3 in parallel while we record if needed.
                if (mode != VoiceEngine.Mode.CLOUD) {
                    new Thread(() -> {
                        try { VoiceEngine.warmNeedle(this, toolsJson); } catch (Exception ignored) { }
                    }, "needle-warm").start();
                }
                main.post(() -> primary.setText("Listening…"));
                File wav = recordAudio();
                if (cancelled || wav == null) {
                    main.post(this::finish);
                    return;
                }
                main.post(() -> {
                    stopPulse();
                    primary.setText("Thinking…");
                });
                long t0 = System.currentTimeMillis();
                String text = VoiceEngine.transcribe(this, wav);
                long sttMs = System.currentTimeMillis() - t0;
                if (cancelled) return;
                if (text.isEmpty()) {
                    main.post(() -> showError("Didn't catch that"));
                    return;
                }
                main.post(() -> primary.setText("“" + text + "”"));
                VoiceEngine.Result res = VoiceEngine.route(this, text, sttMs, mode, toolsJson);
                if (!cancelled) main.post(() -> finishWith(res));
            } catch (Exception e) {
                Log.w(TAG, "Voice failed", e);
                main.post(() -> showError("Voice error: " + e.getMessage()));
            }
        });
    }

    private void runWavFile(File wav) {
        VoiceEngine.Mode mode = VoiceEngine.mode(this);
        primary.setText("Transcribing…");
        badge.setText(mode.label);
        io.execute(() -> {
            try {
                VoiceEngine.ensureModels(this, mode, msg -> main.post(() -> primary.setText(msg)));
                String toolsJson = VoiceEngine.writeToolsAndKeywords(this);
                long t0 = System.currentTimeMillis();
                String text = VoiceEngine.transcribe(this, wav);
                long sttMs = System.currentTimeMillis() - t0;
                main.post(() -> primary.setText("“" + text + "”"));
                VoiceEngine.Result res = VoiceEngine.route(this, text, sttMs, mode, toolsJson);
                if (!cancelled) main.post(() -> finishWith(res));
            } catch (Exception e) {
                Log.w(TAG, "Voice wav test failed", e);
                main.post(() -> showError("Voice error: " + e.getMessage()));
            }
        });
    }

    private void runPromptOnly(String prompt) {
        VoiceEngine.Mode mode = VoiceEngine.mode(this);
        primary.setText("“" + prompt + "”");
        badge.setText(mode.label);
        io.execute(() -> {
            try {
                VoiceEngine.ensureModels(this, mode, msg -> main.post(() -> primary.setText(msg)));
                String toolsJson = VoiceEngine.writeToolsAndKeywords(this);
                VoiceEngine.Result res = VoiceEngine.route(this, prompt, 0, mode, toolsJson);
                if (!cancelled) main.post(() -> finishWith(res));
            } catch (Exception e) {
                Log.w(TAG, "Voice prompt test failed", e);
                main.post(() -> showError("Voice error: " + e.getMessage()));
            }
        });
    }

    private File recordAudio() throws Exception {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf * 2, SAMPLE_RATE / 2);
        AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            throw new IllegalStateException("Microphone unavailable");
        }
        int maxSamples = SAMPLE_RATE * MAX_RECORD_MS / 1000;
        short[] all = new short[maxSamples];
        short[] chunk = new short[1600]; // 100 ms
        int total = 0;
        boolean heardSpeech = false;
        long lastVoiceAt = System.currentTimeMillis();
        long startAt = lastVoiceAt;
        try {
            rec.startRecording();
            while (!stopRecording && !cancelled && total < maxSamples) {
                int n = rec.read(chunk, 0, Math.min(chunk.length, maxSamples - total));
                if (n <= 0) break;
                System.arraycopy(chunk, 0, all, total, n);
                total += n;
                double rms = rms(chunk, n);
                long now = System.currentTimeMillis();
                if (rms > 600) {
                    heardSpeech = true;
                    lastVoiceAt = now;
                } else if (heardSpeech && now - lastVoiceAt >= SILENCE_STOP_MS) {
                    break;
                } else if (!heardSpeech && now - startAt >= 4500) {
                    break;
                }
            }
        } finally {
            try { rec.stop(); } catch (Exception ignored) { }
            rec.release();
        }
        if (cancelled || total < SAMPLE_RATE / 4) return null;
        File wav = new File(getCacheDir(), "voice_clip.wav");
        VoiceEngine.writeWav(wav, all, total, SAMPLE_RATE);
        return wav;
    }

    private static double rms(short[] samples, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) sum += (long) samples[i] * samples[i];
        return Math.sqrt(sum / (double) Math.max(1, n));
    }

    private void finishWith(VoiceEngine.Result res) {
        stopPulse();
        badge.setText(res.badge());
        if (res.call == null) {
            showError("Didn't catch that");
            return;
        }
        primary.setText("“" + res.transcript + "”");
        Log.i(TAG, "Result: " + res.transcript + " -> " + res.call.name + " " + res.call.args
                + " (" + res.badge() + ")");
        main.postDelayed(() -> {
            if (!isDestroyed() && !cancelled) {
                dispatch(res.call);
                finish();
            }
        }, 900);
    }

    private void dispatch(VoiceEngine.Call call) {
        JSONObject args = call.args;
        switch (call.name) {
            case "open_app": {
                String wanted = args.optString("app_name", "").trim();
                List<AppsRepo.App> installed = AppsRepo.load(this);
                AppsRepo.App match = null;
                for (AppsRepo.App a : installed) {
                    if (a.label != null && a.label.equalsIgnoreCase(wanted)) { match = a; break; }
                }
                if (match == null) {
                    String low = wanted.toLowerCase(Locale.US);
                    for (AppsRepo.App a : installed) {
                        if (a.label != null && a.label.toLowerCase(Locale.US).contains(low)) { match = a; break; }
                    }
                }
                if (match != null) {
                    try { startActivity(match.launch); return; } catch (Exception ignored) { }
                }
                startActivity(HomeActivity.voiceSearch(this, wanted));
                break;
            }
            case "open_pick_tonight": {
                String src = args.optString("source", "");
                String kind = args.optString("kind", "");
                String genre = args.optString("genre", "");
                startActivity(PickerActivity.fromVoice(this, src, kind, genre));
                break;
            }
            case "open_section": {
                String sec = args.optString("section", "");
                if ("watch_history".equals(sec)) {
                    startActivity(new Intent(this, HistoryActivity.class));
                } else if ("in_theatres".equals(sec)) {
                    startActivity(PickerActivity.fromVoice(this, "in_theatres", "", ""));
                } else if ("coming_soon".equals(sec)) {
                    startActivity(PickerActivity.fromVoice(this, "coming_soon", "", ""));
                } else {
                    startActivity(HomeActivity.voiceSection(this, sec));
                }
                break;
            }
            case "search_title":
            default: {
                String q = args.optString("query", "").trim();
                if (!q.isEmpty()) startActivity(HomeActivity.voiceSearch(this, q));
                break;
            }
        }
    }

    private void showError(String msg) {
        stopPulse();
        primary.setText(msg);
        main.postDelayed(this::finish, 1800);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            int k = e.getKeyCode();
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                cancelled = true;
                stopRecording = true;
                finish();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
                stopRecording = true;
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onDestroy() {
        cancelled = true;
        stopRecording = true;
        stopPulse();
        io.shutdownNow();
        super.onDestroy();
    }
}
