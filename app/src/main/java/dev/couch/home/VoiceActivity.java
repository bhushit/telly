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
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Translucent voice overlay opened by the remote's Mic button (WEB_SEARCH / ASSIST / TellyVoiceService).
 * Telly's shiny face ({@link FaceView}) sits at the bar's left and shows what it's doing: listening (moving with the
 * live mic level), thinking, found it, or didn't catch it. The transcript shows as soon as Whistle finishes, then the
 * routed action + engine/latency badge clearly before launching.
 */
public final class VoiceActivity extends Activity {
    private static final String TAG = "CouchVoice";
    private static final int SAMPLE_RATE = 16000;
    private static final int MAX_RECORD_MS = 6500;
    private static final int SILENCE_STOP_MS = 950;
    private static final int REQ_AUDIO = 41;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private volatile boolean stopRecording, cancelled;

    private FaceView face;
    private TextView primary, secondary, badge;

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
        int hPad = Tv.dp(this, 20), vPad = Tv.dp(this, 16);
        bar.setPadding(hPad, vPad, hPad, vPad);

        // Room at the left for Telly's face, which stands in front of the bar and rises above it.
        View faceSpace = new View(this);
        LinearLayout.LayoutParams spaceAt = new LinearLayout.LayoutParams(Tv.dp(this, Tv.VOICE_FACE_ROOM), 1);
        spaceAt.rightMargin = Tv.dp(this, 14);
        bar.addView(faceSpace, spaceAt);

        // Two-line text stack: spoken transcript on top, status/action underneath.
        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        primary = Tv.text(this, Tv.Type.ROW);
        primary.setText("Listening — speak now");
        primary.setSingleLine(true);
        primary.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(primary, new LinearLayout.LayoutParams(-1, -2));

        secondary = Tv.text(this, Tv.Type.LABEL);
        secondary.setText("Press Select when done · Back to cancel");
        secondary.setSingleLine(true);
        secondary.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams secAt = new LinearLayout.LayoutParams(-1, -2);
        secAt.topMargin = Tv.dp(this, 4);
        textCol.addView(secondary, secAt);
        bar.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));

        badge = Tv.text(this, Tv.Type.LABEL);
        badge.setText(VoiceEngine.mode(this).label);
        badge.setSingleLine(true);
        LinearLayout.LayoutParams badgeAt = new LinearLayout.LayoutParams(-2, -2);
        badgeAt.leftMargin = Tv.dp(this, 16);
        bar.addView(badge, badgeAt);

        FrameLayout.LayoutParams barAt = new FrameLayout.LayoutParams(Tv.dp(this, 700), -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barAt.bottomMargin = Tv.dp(this, Tv.SAFE_BOTTOM + 12);
        root.addView(bar, barAt);

        face = new FaceView(this);
        int faceW = Tv.dp(this, face.frameWidth() / 2), faceH = Tv.dp(this, face.frameHeight() / 2);
        root.addView(face, new FrameLayout.LayoutParams(faceW, faceH, Gravity.TOP | Gravity.LEFT));
        // Centre the face on its space, its feet a little below the bar's bottom edge so the smile sits in the bar.
        faceSpace.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            face.setTranslationX(bar.getLeft() + (l + r) / 2f - faceW / 2f);
            face.setTranslationY(bar.getBottom() + Tv.dp(this, Tv.VOICE_FACE_DROP) - faceH);
        });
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

    private void setMeterLevel(float norm) {
        face.setLevel(norm);
    }

    private void startListening() {
        VoiceEngine.Mode mode = VoiceEngine.mode(this);
        primary.setText("Listening — speak now");
        secondary.setText("Press Select when done · Back to cancel");
        badge.setText(mode.label);
        face.listen();
        io.execute(() -> {
            try {
                if (!VoiceEngine.modelsReady(this, mode)) {
                    VoiceEngine.ensureModels(this, mode, msg -> main.post(() -> {
                        face.think();
                        primary.setText(msg);
                        secondary.setText("First-time setup");
                    }));
                }
                String toolsJson = VoiceEngine.writeToolsAndKeywords(this);
                if (mode != VoiceEngine.Mode.CLOUD) {
                    new Thread(() -> {
                        try { VoiceEngine.warmNeedle(this, toolsJson); } catch (Exception ignored) { }
                    }, "needle-warm").start();
                }
                main.post(() -> {
                    primary.setText("Listening — speak now");
                    secondary.setText("Press Select when done · Back to cancel");
                    face.listen();
                });
                File wav = recordAudio();
                if (cancelled || wav == null) {
                    main.post(() -> showError("Didn't hear anything"));
                    return;
                }
                main.post(() -> {
                    face.think();
                    primary.setText("Transcribing…");
                    secondary.setText("Whistle on-device");
                });
                long t0 = System.currentTimeMillis();
                String text = VoiceEngine.transcribe(this, wav);
                long sttMs = System.currentTimeMillis() - t0;
                if (cancelled) return;
                if (text.isEmpty()) {
                    main.post(() -> showError("Didn't catch that"));
                    return;
                }
                main.post(() -> {
                    primary.setText("“" + text + "”");
                    secondary.setText("Routing command…");
                });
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
        face.think();
        primary.setText("Transcribing…");
        secondary.setText("Whistle on-device");
        badge.setText(mode.label);
        io.execute(() -> {
            try {
                VoiceEngine.ensureModels(this, mode, msg -> main.post(() -> primary.setText(msg)));
                String toolsJson = VoiceEngine.writeToolsAndKeywords(this);
                long t0 = System.currentTimeMillis();
                String text = VoiceEngine.transcribe(this, wav);
                long sttMs = System.currentTimeMillis() - t0;
                main.post(() -> {
                    primary.setText("“" + text + "”");
                    secondary.setText("Routing command…");
                });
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
        face.think();
        primary.setText("“" + prompt + "”");
        secondary.setText("Routing command…");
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
                float level = (float) Math.min(1.0, Math.max(0.0, (rms - 120.0) / 2400.0));
                long now = System.currentTimeMillis();
                boolean loud = rms > 380;
                if (loud) {
                    if (!heardSpeech) {
                        heardSpeech = true;
                        main.post(() -> primary.setText("Hearing you…"));
                    }
                    lastVoiceAt = now;
                }
                main.post(() -> setMeterLevel(level));
                if (heardSpeech && now - lastVoiceAt >= SILENCE_STOP_MS) {
                    break;
                } else if (!heardSpeech && now - startAt >= 5000) {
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
        badge.setText(res.badge());
        if (res.call == null) {
            showError("Didn't catch that");
            return;
        }
        face.found();
        primary.setText("“" + res.transcript + "”");
        secondary.setText(describeAction(res.call));
        Log.i(TAG, "Result: " + res.transcript + " -> " + res.call.name + " " + res.call.args
                + " (" + res.badge() + ")");
        main.postDelayed(() -> {
            if (!isDestroyed() && !cancelled) {
                dispatch(res.call);
                finish();
            }
        }, 1600);
    }

    private static String describeAction(VoiceEngine.Call call) {
        JSONObject a = call.args;
        switch (call.name) {
            case "open_app":
                return "Opening " + a.optString("app_name", "app");
            case "open_pick_tonight": {
                StringBuilder sb = new StringBuilder("Opening Pick Tonight");
                String src = a.optString("source", "");
                String genre = a.optString("genre", "");
                if (!src.isEmpty()) sb.append(" · ").append(src.replace('_', ' '));
                if (!genre.isEmpty()) sb.append(" · ").append(genre);
                return sb.toString();
            }
            case "open_section":
                return "Opening " + a.optString("section", "Home").replace('_', ' ');
            case "search_title":
            default:
                return "Searching “" + a.optString("query", "") + "”";
        }
    }

    /**
     * The bar runs in a task of its own, so each Mic press starts it fresh over whatever is on screen. What it opens
     * goes to Telly's own task (or the other app's).
     */
    @Override public void startActivity(Intent intent) {
        super.startActivity(new Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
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
        face.missed();
        primary.setText(msg);
        secondary.setText("");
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
        io.shutdownNow();
        super.onDestroy();
    }
}
