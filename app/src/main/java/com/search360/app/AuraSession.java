package com.search360.app;

import android.app.assist.AssistContent;
import android.app.assist.AssistStructure;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.service.voice.VoiceInteractionSession;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/**
 * The AURA popup. Built from plain views with its own colours because the app's Ui and Store
 * statics are set up by MainActivity, which may not be running when the assistant is invoked.
 */
public class AuraSession extends VoiceInteractionSession {
    private static final int BG = Color.rgb(20, 20, 30), TXT = Color.rgb(241, 245, 249), MUT = Color.rgb(148, 163, 184), ACC = Color.rgb(59, 130, 246);

    private final Context c;
    private final float d;
    private Bitmap shot;
    private TextView status, title, body;
    private ProgressBar spin;
    private EditText input;
    private LinearLayout out;
    private SpeechRecognizer rec;
    private MediaPlayer player;
    private int req;

    AuraSession(Context ctx) { super(ctx); c = ctx; d = ctx.getResources().getDisplayMetrics().density; }

    private int dp(int v) { return Math.round(v * d); }

    private GradientDrawable shape(int color, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    private TextView btn(String label, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(label); t.setTextSize(14); t.setTextColor(primary ? Color.WHITE : TXT); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        t.setBackground(shape(primary ? ACC : Color.rgb(36, 36, 52), 20));
        t.setClickable(true); t.setOnClickListener(l);
        return t;
    }

    @Override public View onCreateContentView() {
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(Color.argb(110, 0, 0, 0));
        root.setOnClickListener(v -> hide());

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(BG, 24));
        panel.setPadding(dp(18), dp(16), dp(18), dp(18));
        panel.setClickable(true);   // taps inside do not dismiss

        TextView brand = new TextView(c);
        brand.setText("AURA"); brand.setTextColor(ACC); brand.setTextSize(13); brand.setLetterSpacing(0.2f); brand.setTypeface(null, android.graphics.Typeface.BOLD);
        panel.addView(brand);
        status = new TextView(c); status.setTextColor(MUT); status.setTextSize(13);
        panel.addView(status);

        LinearLayout chips = new LinearLayout(c);
        chips.addView(btn("Scan this", true, v -> run(null, "identify")), chipLp());
        chips.addView(btn("What is this?", false, v -> run("What is this? Answer in one or two sentences.", "identify")), chipLp());
        chips.addView(btn("Translate", false, v -> run(null, "translate")), chipLp());
        chips.addView(btn("Homework", false, v -> run(null, "homework")), chipLp());
        chips.addView(btn("Shop it", false, v -> run(null, "shopping")), chipLp());
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false); hs.addView(chips);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2); hl.topMargin = dp(10);
        panel.addView(hs, hl);

        out = new LinearLayout(c); out.setOrientation(LinearLayout.VERTICAL);
        spin = new ProgressBar(c); spin.setVisibility(View.GONE);
        out.addView(spin, new LinearLayout.LayoutParams(dp(28), dp(28)));
        title = new TextView(c); title.setTextColor(TXT); title.setTextSize(20); title.setTypeface(null, android.graphics.Typeface.BOLD);
        body = new TextView(c); body.setTextColor(TXT); body.setTextSize(15); body.setLineSpacing(0, 1.15f);
        out.addView(title); out.addView(body);
        ScrollView sv = new ScrollView(c); sv.addView(out);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(10);
        panel.addView(sv, sl);

        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(c);
        input.setHint("Ask a quick question"); input.setHintTextColor(MUT); input.setTextColor(TXT); input.setTextSize(15);
        input.setSingleLine(true); input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        input.setBackground(shape(Color.rgb(36, 36, 52), 16)); input.setPadding(dp(14), dp(10), dp(14), dp(10));
        input.setOnEditorActionListener((v, a, e) -> { ask(); return true; });
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2); bl.leftMargin = dp(8);
        row.addView(btn("Mic", false, v -> listen()), bl);
        row.addView(btn("Send", true, v -> ask()), bl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); rl.topMargin = dp(12);
        panel.addView(row, rl);

        LinearLayout.LayoutParams more = new LinearLayout.LayoutParams(-2, -2); more.topMargin = dp(10);
        panel.addView(btn("Open camera in AURA", false, v -> openApp(null)), more);

        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        pl.setMargins(dp(8), dp(8), dp(8), dp(8));
        root.addView(panel, pl);
        return root;
    }

    private LinearLayout.LayoutParams chipLp() { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2); l.rightMargin = dp(8); return l; }

    @Override public void onShow(Bundle args, int flags) {
        super.onShow(args, flags);
        shot = null; req++;
        status.setText("Looking at your screen…");
        title.setText(""); body.setText(""); spin.setVisibility(View.GONE);
        // If the system never sends a screenshot, say so after a moment.
        status.postDelayed(() -> { if (shot == null && isShown()) status.setText("No screenshot available. Turn on \"Use screenshot\" in your assistant settings, or open the camera."); }, 1500);
    }

    private boolean isShown() { return status != null && status.isAttachedToWindow(); }

    @Override public void onHandleScreenshot(Bitmap screenshot) {
        super.onHandleScreenshot(screenshot);
        if (screenshot == null) return;
        shot = screenshot;
        if (status != null) status.setText("Screen captured. Pick what to do, or ask below.");
    }

    @Override public void onHandleAssist(AssistState state) { /* screenshot path is enough */ }

    @Override public void onHide() {
        req++;
        if (player != null) { try { player.release(); } catch (Exception e) { /* ignore */ } player = null; }
        if (rec != null) { try { rec.destroy(); } catch (Exception e) { /* ignore */ } rec = null; }
        super.onHide();
    }

    private void ask() {
        String q = input.getText().toString().trim();
        if (q.isEmpty()) return;
        input.setText("");
        run(q, "identify");
    }

    private void run(final String question, final String mode) {
        if (shot == null) {
            // No pixels to look at: hand the request to the in-app camera.
            openApp(mode);
            return;
        }
        final int my = ++req;
        spin.setVisibility(View.VISIBLE); title.setText(""); body.setText(""); status.setText("Thinking…");
        final Bitmap b = shot;
        new Thread(() -> {
            JSONObject j = null; String err = null;
            try { j = AuraCore.identify(b, question, mode); } catch (Exception e) { err = e.getMessage() == null ? "Something went wrong." : e.getMessage(); }
            final JSONObject fj = j; final String fe = err;
            status.post(() -> {
                if (my != req) return;
                spin.setVisibility(View.GONE);
                if (fj == null) { status.setText(fe); return; }
                status.setText("");
                show(fj);
            });
        }, "aura-assist").start();
    }

    private void show(JSONObject j) {
        title.setText(j.optString("title", ""));
        StringBuilder sb = new StringBuilder();
        String tr = j.optString("translation", ""), an = j.optString("answer", ""), sum = j.optString("summary", "");
        if (!tr.isEmpty()) sb.append(tr).append("\n\n");
        if (!an.isEmpty()) sb.append("Answer: ").append(an).append("\n\n");
        JSONArray st = j.optJSONArray("steps");
        for (int i = 0; st != null && i < st.length(); i++) sb.append(i + 1).append(". ").append(st.optString(i)).append("\n");
        if (st != null && st.length() > 0) sb.append("\n");
        if (!sum.isEmpty()) sb.append(sum);
        body.setText(sb.toString().trim());
        speak(AuraCore.line(j));
    }

    /** Cartesia voice first, the phone's own voice as the fallback. */
    private void speak(final String text) {
        if (text == null || text.isEmpty()) return;
        final int my = req;
        new Thread(() -> {
            byte[] mp3 = AuraCore.tts(text);
            if (my != req) return;
            if (mp3 == null) { status.post(() -> phoneVoice(text)); return; }
            try {
                File f = new File(c.getCacheDir(), "aura-say.mp3");
                FileOutputStream fo = new FileOutputStream(f); fo.write(mp3); fo.close();
                status.post(() -> {
                    if (my != req) return;
                    try {
                        if (player != null) player.release();
                        player = new MediaPlayer(); player.setDataSource(f.getAbsolutePath());
                        player.setOnPreparedListener(MediaPlayer::start);
                        player.setOnErrorListener((mp, w, x) -> { phoneVoice(text); return true; });
                        player.prepareAsync();
                    } catch (Exception e) { phoneVoice(text); }
                });
            } catch (Exception e) { status.post(() -> phoneVoice(text)); }
        }, "aura-say").start();
    }

    private android.speech.tts.TextToSpeech tts;
    private void phoneVoice(final String text) {
        if (tts == null) { tts = new android.speech.tts.TextToSpeech(c, st -> { if (st == 0) tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "aura"); }); }
        else tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "aura");
    }

    private void listen() {
        if (c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            status.setText("Allow the microphone for 360 in Settings to talk to AURA."); return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(c)) { status.setText("This phone has no speech recogniser. Type instead."); return; }
        try {
            if (rec != null) rec.destroy();
            rec = SpeechRecognizer.createSpeechRecognizer(c);
            rec.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle p) { status.setText("Listening…"); }
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float v) {}
                public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() {}
                public void onError(int e) { status.setText("Didn't catch that. Try again."); }
                public void onPartialResults(Bundle b) {}
                public void onEvent(int t, Bundle b) {}
                public void onResults(Bundle r) {
                    ArrayList<String> l = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (l != null && !l.isEmpty()) command(l.get(0));
                }
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            rec.startListening(i);
        } catch (Exception e) { status.setText("Couldn't start the microphone."); }
    }

    /** "Scan this", "translate this", "help with this homework" or any other question. */
    private void command(String said) {
        String s = said.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("translate")) run(null, "translate");
        else if (s.contains("homework") || s.contains("solve")) run(null, "homework");
        else if (s.contains("buy") || s.contains("shop") || s.contains("price")) run(null, "shopping");
        else if (s.startsWith("scan")) run(null, "identify");
        else run(said, "identify");
    }

    private void openApp(String mode) {
        Intent i = new Intent(c, MainActivity.class);
        i.putExtra("open", "aura");
        if (mode != null) i.putExtra("mode", mode);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { startAssistantActivity(i); } catch (Exception e) { c.startActivity(i); }
        hide();
    }
}
